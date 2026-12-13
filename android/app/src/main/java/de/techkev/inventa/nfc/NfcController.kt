package de.techkev.inventa.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle
import de.techkev.inventa.core.TagUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/** `hasAppRecord`: the tag carries Inventa's Android Application Record (opens the app, not the browser). */
data class TagScan(val uid: String, val url: String?, val token: String?, val tag: Tag?, val hasAppRecord: Boolean = true)

/**
 * NFC is active in every screen (reader mode while the activity is resumed).
 * A scan goes to, in this order: a pending write job, the topmost registered
 * consumer (capture / move mode), otherwise the global "open location" flow.
 */
@Singleton
class NfcController @Inject constructor() {
    // A channel, not a SharedFlow: a tag that cold-starts the app arrives before the
    // UI collects and must wait for it instead of being dropped.
    private val _scans = Channel<TagScan>(capacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Scans nobody consumed; the app opens the location. Each scan is delivered once. */
    val scans: Flow<TagScan> = _scans.receiveAsFlow()

    private val consumers = ArrayDeque<(TagScan) -> Boolean>()
    private var writeJob: CompletableDeferred<Tag>? = null

    var available: Boolean = false
        private set
    var enabled: Boolean = false
        private set

    fun register(consumer: (TagScan) -> Boolean): () -> Unit {
        synchronized(consumers) { consumers.addLast(consumer) }
        return { synchronized(consumers) { consumers.remove(consumer) } }
    }

    /** Suspends until the next tag is held to the phone. */
    suspend fun awaitTagForWrite(): Tag {
        val job = CompletableDeferred<Tag>()
        synchronized(this) { writeJob = job }
        try {
            return job.await()
        } finally {
            synchronized(this) { if (writeJob === job) writeJob = null }
        }
    }

    fun cancelWrite() = synchronized(this) {
        writeJob?.cancel()
        writeJob = null
    }

    fun onTag(tag: Tag) {
        synchronized(this) {
            writeJob?.let {
                writeJob = null
                it.complete(tag)
                return
            }
        }
        val scan = parse(tag)
        val handled = synchronized(consumers) { consumers.lastOrNull() }?.invoke(scan) ?: false
        if (!handled) _scans.trySend(scan)
    }

    /** Tag that launched the app (NDEF_DISCOVERED) or a scanned QR code. */
    fun dispatchUrl(url: String) {
        val scan = TagScan(uid = "", url = url, token = TagUrl.token(url), tag = null)
        val handled = synchronized(consumers) { consumers.lastOrNull() }?.invoke(scan) ?: false
        if (!handled) _scans.trySend(scan)
    }

    fun parse(tag: Tag): TagScan {
        val uid = NtagWriter.uidHex(tag)
        val msg = runCatching {
            val ndef = Ndef.get(tag) ?: return@runCatching null
            ndef.cachedNdefMessage ?: run {
                ndef.connect()
                try { ndef.ndefMessage } finally { runCatching { ndef.close() } }
            }
        }.getOrNull()
        val url = msg?.records?.firstNotNullOfOrNull { r -> runCatching { r.toUri()?.toString() }.getOrNull() }
        return TagScan(uid, url, TagUrl.token(url), tag, hasAppRecord = msg?.let(NtagWriter::hasAppRecord) ?: false)
    }

    fun enable(activity: Activity) {
        val adapter = NfcAdapter.getDefaultAdapter(activity)
        available = adapter != null
        enabled = adapter?.isEnabled == true
        if (adapter == null || !adapter.isEnabled) return
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        val extras = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250) }
        adapter.enableReaderMode(activity, { tag -> onTag(tag) }, flags, extras)
    }

    fun disable(activity: Activity) {
        NfcAdapter.getDefaultAdapter(activity)?.disableReaderMode(activity)
    }
}
