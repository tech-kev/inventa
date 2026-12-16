package de.techkev.inventa.ui.locations

import android.nfc.Tag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.TagUrl
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.nfc.Feedback
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.nfc.NtagWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Writing the tag URL (and the password protection) to an NTAG for one location. */
sealed interface WriteState {
    data object Waiting : WriteState
    data class ConfirmOverwrite(val other: LocationEntity) : WriteState
    data object WaitingAgain : WriteState
    data object Writing : WriteState
    data class Done(val protected: Boolean, val pending: Boolean) : WriteState
    data class Failed(val message: String) : WriteState
}

@HiltViewModel
class WriteTagViewModel @Inject constructor(
    private val nfc: NfcController,
    private val repo: InventoryRepository,
    private val prefs: AppPrefs,
    private val api: InventaApi,
    private val feedback: Feedback,
) : ViewModel() {
    var state by mutableStateOf<WriteState>(WriteState.Waiting)
        private set
    private var job: Job? = null
    private var locationId: String = ""

    fun start(id: String) {
        locationId = id
        state = WriteState.Waiting
        job?.cancel()
        job = viewModelScope.launch {
            val tag = runCatching { nfc.awaitTagForWrite() }.getOrNull() ?: return@launch
            val scan = withContext(Dispatchers.IO) { nfc.parse(tag) }
            val other = scan.token?.let { repo.locationByToken(it) } ?: repo.locationByNfcUid(scan.uid)
            if (other != null && other.id != locationId) {
                feedback.tick()
                state = WriteState.ConfirmOverwrite(other)
            } else {
                write(tag, scan.token)
            }
        }
    }

    fun confirmOverwrite() {
        val other = (state as? WriteState.ConfirmOverwrite)?.other ?: return
        state = WriteState.WaitingAgain
        job = viewModelScope.launch {
            val tag = runCatching { nfc.awaitTagForWrite() }.getOrNull() ?: return@launch
            write(tag, other.tagToken)
        }
    }

    /**
     * Passwords a protected tag may carry, in this order: the server-wide one, then the
     * per-tag one used before it (from the synced location, else asked from the server).
     * Lazy: nothing is fetched unless the tag turns out to be protected.
     */
    private suspend fun currentPasswords(token: String?): Sequence<ByteArray> {
        val server = NtagWriter.serverPassword(prefs.settings.value)?.first
        val legacy = token?.let { repo.locationByToken(it) }?.nfcPasswordHex
        return sequence {
            server?.let { yield(it) }
            token ?: return@sequence
            if (legacy != null) {
                yield(NtagWriter.hex(legacy))
            } else {
                // Consumed on the IO thread while the tag is held, so keep the wait short.
                runBlocking { withTimeoutOrNull(3_000) { runCatching { api.nfcPassword(token) }.getOrNull() } }
                    ?.let { yield(NtagWriter.hex(it.passwordHex)) }
            }
        }
    }

    private suspend fun write(tag: Tag, currentToken: String?) {
        state = WriteState.Writing
        val loc = repo.location(locationId) ?: run { state = WriteState.Failed("Ort nicht gefunden."); return }
        val session = prefs.session.value
        val base = session.baseUrl.ifBlank { session.serverUrl }
        val url = TagUrl.build(base, loc.tagToken)
        val settings = prefs.settings.value
        val protect = settings.nfcWriteProtect
        // Unknown only before the first sync with a server from v0.5.3: then written unprotected, protected later.
        val serverPwd = NtagWriter.serverPassword(settings)
        val newPwd = if (protect) serverPwd else null
        val current = currentPasswords(currentToken)
        try {
            val result = withContext(Dispatchers.IO) {
                NtagWriter.write(tag, url, newPwd?.first, serverPwd?.second, current)
            }
            val pending = protect && !result.protected
            repo.assignNfcUid(loc.id, result.uid, protectPending = pending)
            feedback.success()
            state = WriteState.Done(result.protected, pending)
        } catch (e: Exception) {
            feedback.error()
            state = WriteState.Failed(e.message ?: "Schreiben fehlgeschlagen. Tag ruhig halten und erneut versuchen.")
        }
    }

    fun cancel() {
        job?.cancel()
        nfc.cancelWrite()
        // The view model outlives the sheet; a later sheet must not see this run's result.
        state = WriteState.Waiting
    }

    override fun onCleared() = cancel()
}
