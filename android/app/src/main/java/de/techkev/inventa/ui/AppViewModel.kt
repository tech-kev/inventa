package de.techkev.inventa.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.repo.CaptureLauncher
import de.techkev.inventa.data.repo.Catalog
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.data.sync.SyncStatus
import de.techkev.inventa.nfc.Feedback
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.nfc.NtagWriter
import de.techkev.inventa.nfc.TagScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface AppEvent {
    data class OpenLocation(val id: String) : AppEvent
    data class Message(val text: String) : AppEvent
}

data class PendingCounts(val changes: Int = 0, val photos: Int = 0) {
    val total get() = changes + photos
}

/** Badges in the bottom navigation. */
data class NavCounts(val inbox: Int = 0, val unplaced: Int = 0, val checkedOut: Int = 0)

@HiltViewModel
class AppViewModel @Inject constructor(
    val prefs: AppPrefs,
    val catalog: Catalog,
    val captureLauncher: CaptureLauncher,
    private val repo: InventoryRepository,
    private val nfc: NfcController,
    private val feedback: Feedback,
    val syncStatus: SyncStatus,
    private val scheduler: SyncScheduler,
) : ViewModel() {
    val session = prefs.session
    private val _events = Channel<AppEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    val pending = combine(repo.observeOutboxCount(), repo.observePendingUploads()) { c, p -> PendingCounts(c, p) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PendingCounts())

    val navCounts = combine(repo.observeSuggested(), repo.observeUnplaced(), repo.observeCheckedOut()) { a, b, c ->
        NavCounts(a.size, b.size, c.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NavCounts())

    init {
        viewModelScope.launch { nfc.scans.collect { handleScan(it) } }
        if (prefs.session.value.loggedIn) scheduler.syncNow()
    }

    fun syncNow() = scheduler.syncNow()

    /** Snackbar that survives leaving the current screen. */
    fun message(text: String) {
        _events.trySend(AppEvent.Message(text))
    }

    /** A tag or QR code outside capture/move mode: open its location. */
    private suspend fun handleScan(scan: TagScan) {
        val loc = scan.token?.let { repo.locationByToken(it) }
            ?: scan.uid.takeIf { it.isNotBlank() }?.let { repo.locationByNfcUid(it) }
        if (loc == null) {
            feedback.error()
            _events.send(AppEvent.Message(if (scan.token != null) "Unbekannter Tag. Vielleicht noch nicht synchronisiert." else "Dieser Tag gehört zu keinem Ort."))
            if (scan.token != null) scheduler.syncNow()
            return
        }
        feedback.success()
        repo.markVisited(loc.id)
        _events.send(AppEvent.OpenLocation(loc.id))
        // Written offline without protection: add it now that the password is known.
        val tag = scan.tag
        if (tag != null && loc.protectPending && loc.nfcPasswordHex != null && loc.nfcPackHex != null &&
            prefs.settings.value.nfcWriteProtect
        ) {
            val ok = withContext(Dispatchers.IO) {
                runCatching { NtagWriter.protect(tag, NtagWriter.hex(loc.nfcPasswordHex), NtagWriter.hex(loc.nfcPackHex)) }
                    .getOrDefault(false)
            }
            if (ok) repo.setProtectPending(loc.id, false)
        }
    }
}
