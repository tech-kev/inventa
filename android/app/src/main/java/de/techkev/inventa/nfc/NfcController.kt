package de.techkev.inventa.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle
import de.techkev.inventa.core.TagUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import javax.inject.Inject
import javax.inject.Singleton

data class TagScan(val uid: String, val url: String?, val token: String?, val tag: Tag?)

/**
 * NFC is active in every screen (reader mode while the activity is resumed).
 * A scan goes to, in this order: a pending write job, the topmost registered
 * consumer (capture / move mode), otherwise the global "open location" flow.
 */
@Singleton
class NfcController @Inject constructor() {
    private val _scans = MutableSharedFlow<TagScan>(extraBufferCapacity = 8)
    /** Scans nobody consumed; MainActivity opens the location. */
    val scans: SharedFlow<TagScan> = _scans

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
        if (!handled) _scans.tryEmit(scan)
    }

    /** Tag that launched the app (NDEF_DISCOVERED) or a scanned QR code. */
    fun dispatchUrl(url: String) {
        val scan = TagScan(uid = "", url = url, token = TagUrl.token(url), tag = null)
        val handled = synchronized(consumers) { consumers.lastOrNull() }?.invoke(scan) ?: false
        if (!handled) _scans.tryEmit(scan)
    }

    fun parse(tag: Tag): TagScan {
        val uid = NtagWriter.uidHex(tag)
        val url = runCatching {
            val ndef = Ndef.get(tag) ?: return@runCatching null
            val msg = ndef.cachedNdefMessage ?: run {
                ndef.connect()
                try { ndef.ndefMessage } finally { runCatching { ndef.close() } }
            }
            msg?.records?.firstNotNullOfOrNull { r -> runCatching { r.toUri()?.toString() }.getOrNull() }
        }.getOrNull()
        return TagScan(uid, url, TagUrl.token(url), tag)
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
