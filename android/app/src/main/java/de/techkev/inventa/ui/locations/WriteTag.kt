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
import kotlinx.coroutines.withContext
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

    private suspend fun password(token: String?, local: LocationEntity?): Pair<ByteArray, ByteArray>? {
        local?.nfcPasswordHex?.let { pwd -> local.nfcPackHex?.let { return NtagWriter.hex(pwd) to NtagWriter.hex(it) } }
        token ?: return null
        // Derived from the token on the server, so this also works for locations not yet synced.
        return runCatching { api.nfcPassword(token) }.getOrNull()?.let { NtagWriter.hex(it.passwordHex) to NtagWriter.hex(it.packHex) }
    }

    private suspend fun write(tag: Tag, currentToken: String?) {
        state = WriteState.Writing
        val loc = repo.location(locationId) ?: run { state = WriteState.Failed("Ort nicht gefunden."); return }
        val session = prefs.session.value
        val base = session.baseUrl.ifBlank { session.serverUrl }
        val url = TagUrl.build(base, loc.tagToken)
        val protect = prefs.settings.value.nfcWriteProtect
        val newPwd = if (protect) password(loc.tagToken, loc) else null
        val currentPwd = currentToken?.let { password(it, repo.locationByToken(it)) }
        try {
            val result = withContext(Dispatchers.IO) {
                NtagWriter.write(tag, url, newPwd?.first, newPwd?.second ?: currentPwd?.second, currentPwd?.first)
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
    }

    override fun onCleared() = cancel()
}
