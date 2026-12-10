package de.techkev.inventa.ui.capture

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.Ids
import de.techkev.inventa.core.TagUrl
import de.techkev.inventa.data.db.CaptureSessionEntity
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.db.PhotoEntity
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.repo.CaptureLauncher
import de.techkev.inventa.data.repo.CaptureSessions
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.repo.PhotoFiles
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.nfc.Feedback
import de.techkev.inventa.nfc.TagScan
import de.techkev.inventa.ui.components.shortLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

enum class CapturePhase { Start, Camera, Qr, History, Done }

/** One captured item of the session, as shown in the history. */
data class SessionItem(val item: ItemEntity, val photos: List<PhotoEntity>, val uploaded: Boolean)

sealed interface CaptureEvent {
    data class Message(val text: String) : CaptureEvent
    /** Item hidden; the UI offers "Rückgängig" and reports the outcome. */
    data class Deleted(val itemId: String) : CaptureEvent
}

/** Unknown tag on the start screen: create a location for it. */
data class NewFromScan(val parentId: String?)

/**
 * Capture tab. The session (location, items, item with open note sheet) lives in
 * Room, so the flow survives a process death; photos and items are written the
 * moment they are taken, the note is saved debounced, the quantity at once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CaptureViewModel @Inject constructor(
    private val repo: InventoryRepository,
    private val sessions: CaptureSessions,
    private val files: PhotoFiles,
    private val feedback: Feedback,
    private val prefs: AppPrefs,
    private val launcher: CaptureLauncher,
    private val scheduler: SyncScheduler,
) : ViewModel() {
    private val _phase = MutableStateFlow(CapturePhase.Start)
    val phase: StateFlow<CapturePhase> = _phase

    private val doneId = MutableStateFlow<String?>(null)
    private val hidden = MutableStateFlow<Set<String>>(emptySet())

    private val openSession = sessions.observeOpen().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val doneSession = doneId.flatMapLatest { id -> id?.let(sessions::observe) ?: flowOf(null) }

    /** Camera, history and the resume card use the open session; the done screen the finished one. */
    val session: StateFlow<CaptureSessionEntity?> = combine(_phase, openSession, doneSession) { p, open, done ->
        if (p == CapturePhase.Done) done else open
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val location: StateFlow<LocationEntity?> = session.flatMapLatest { s ->
        s?.let { repo.observeLocation(it.locationId) } ?: flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Session items from the database, in capture order, minus deletions waiting for undo. */
    val items: StateFlow<List<SessionItem>> = session.flatMapLatest { s ->
        if (s == null || s.itemIds.isEmpty()) flowOf(emptyList()) else combine(
            repo.observeItems(s.itemIds), repo.observePhotosFor(s.itemIds), repo.observeOutboxKeys(), hidden,
        ) { rows, photos, keys, gone -> sessionItems(s.itemIds, rows, photos, keys.toSet(), gone) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val flash = prefs.flashMode

    // --- note sheet state (survives in the DB via currentItemId) ---
    var sheetOpen by mutableStateOf(false)
        private set
    /** Item the note sheet edits. */
    var editingItemId by mutableStateOf<String?>(null)
        private set
    var note by mutableStateOf("")
        private set
    var quantity by mutableIntStateOf(1)
        private set
    /** "+ Foto": next shot goes to the same item. */
    var sameItem by mutableStateOf(false)
        private set
    /** Last photo, frozen in the viewfinder while the sheet is up. */
    var frozen by mutableStateOf<File?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var pendingSwitch by mutableStateOf<LocationEntity?>(null)
        private set
    var newFromScan by mutableStateOf<NewFromScan?>(null)
        private set

    private val _events = Channel<CaptureEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val writeLock = Mutex()
    private val noteJobs = HashMap<String, Job>()
    private val pendingNotes = HashMap<String, String>()
    private val deleteJobs = HashMap<String, Job>()

    init {
        // "Gegenstände erfassen" / "Jetzt erfassen" from elsewhere.
        viewModelScope.launch {
            launcher.request.filterNotNull().collect { launcher.consume()?.let { id -> enter(id, null) } }
        }
    }

    // --- entering the camera -----------------------------------------------------

    /** Opens the camera in `locationId`: continues its open session or starts a new one. */
    private suspend fun enter(locationId: String, message: String?) {
        flushNotes()
        val s = sessions.resumeOrStart(locationId)
        doneId.value = null
        repo.markVisited(locationId)
        restoreSheet(s)
        _phase.value = CapturePhase.Camera
        message?.let { _events.send(CaptureEvent.Message(it)) }
    }

    /** "Weiter" on the resume card. */
    fun resume() = viewModelScope.launch {
        val s = sessions.open() ?: return@launch
        enter(s.locationId, null)
    }

    fun pickLocation(id: String) = viewModelScope.launch {
        feedback.success()
        enter(id, null)
    }

    /** A location created for an unknown tag ("Jetzt erfassen"). */
    fun captureIn(id: String) = viewModelScope.launch { enter(id, null) }

    private suspend fun restoreSheet(s: CaptureSessionEntity) {
        val item = s.currentItemId?.let { repo.item(it) }
        if (item == null) {
            resetSheet()
            return
        }
        editingItemId = item.id
        note = item.userNote
        quantity = item.quantity
        frozen = lastPhotoFile(item.id)
        sameItem = false
        sheetOpen = true
    }

    private suspend fun lastPhotoFile(itemId: String): File? =
        repo.photosFor(itemId).lastOrNull()?.let { files.original(it.id) }?.takeIf { it.exists() }

    private fun resetSheet() {
        sheetOpen = false
        editingItemId = null
        note = ""
        quantity = 1
        sameItem = false
        frozen = null
    }

    // --- scans ---------------------------------------------------------------------

    private suspend fun resolve(scan: TagScan): LocationEntity? =
        scan.token?.let { repo.locationByToken(it) } ?: scan.uid.takeIf { it.isNotBlank() }?.let { repo.locationByNfcUid(it) }

    /** NFC anywhere in the tab, QR from the QR phase. */
    fun onScan(scan: TagScan) = viewModelScope.launch {
        val loc = resolve(scan)
        when (_phase.value) {
            CapturePhase.Camera, CapturePhase.History -> {
                val current = session.value?.locationId
                when {
                    loc == null -> {
                        feedback.error()
                        _events.send(CaptureEvent.Message("Dieser Tag gehört zu keinem Ort."))
                    }
                    loc.id != current -> {
                        feedback.tick()
                        pendingSwitch = loc
                    }
                }
            }
            CapturePhase.Start, CapturePhase.Qr, CapturePhase.Done -> when {
                loc != null -> {
                    feedback.success()
                    enter(loc.id, (if (scan.tag == null) "QR-Code erkannt: " else "Tag erkannt: ") + shortLabel(loc))
                }
                scan.token != null -> {
                    feedback.error()
                    _events.send(CaptureEvent.Message("Unbekannter Tag. Vielleicht noch nicht synchronisiert."))
                    scheduler.syncNow()
                }
                scan.tag != null -> {
                    // Blank or foreign tag: becomes the tag of a new location.
                    feedback.tick()
                    newFromScan = NewFromScan(repo.lastVisited()?.id)
                }
                else -> {
                    feedback.error()
                    _events.send(CaptureEvent.Message("Das ist kein Inventa-Code."))
                }
            }
        }
    }

    fun onQr(value: String) = onScan(TagScan(uid = "", url = value, token = TagUrl.token(value), tag = null))

    fun dismissNewFromScan() {
        newFromScan = null
    }

    fun confirmSwitch() = viewModelScope.launch {
        val target = pendingSwitch ?: return@launch
        pendingSwitch = null
        flushNotes()
        sessions.start(target.id)
        resetSheet()
        repo.markVisited(target.id)
        feedback.success()
        _phase.value = CapturePhase.Camera
        _events.send(CaptureEvent.Message("Ort gewechselt: ${shortLabel(target)}"))
    }

    fun dismissSwitch() {
        pendingSwitch = null
    }

    // --- shooting ------------------------------------------------------------------

    fun startQr() {
        _phase.value = CapturePhase.Qr
    }

    fun newPhotoTarget(): Pair<String, File> {
        val id = Ids.uuid7()
        return id to files.original(id)
    }

    /** Called with the file the camera just wrote: item (if new) and photo are stored at once. */
    fun onPhotoTaken(photoId: String, file: File) = viewModelScope.launch {
        busy = true
        try {
            val s = sessions.open() ?: return@launch
            val itemId = writeLock.withLock {
                val id = s.currentItemId?.takeIf { repo.item(it) != null } ?: repo.createItem(s.locationId).id.also {
                    sessions.addItem(s.id, it)
                }
                repo.addPhoto(id, photoId, file)
                id
            }
            if (itemId != editingItemId) {
                editingItemId = itemId
                note = repo.item(itemId)?.userNote.orEmpty()
                quantity = repo.item(itemId)?.quantity ?: 1
            }
            frozen = files.original(photoId)
            sameItem = false
            sheetOpen = true
            feedback.tick()
        } finally {
            busy = false
        }
    }

    fun onPhotoFailed(message: String?) {
        _events.trySend(CaptureEvent.Message("Foto fehlgeschlagen: ${message ?: "unbekannter Fehler"}"))
    }

    fun updateNote(value: String) {
        note = value
        editingItemId?.let { scheduleNote(it, value) }
    }

    fun updateQuantity(value: Int) {
        quantity = value
        editingItemId?.let { setQuantity(it, value) }
    }

    /** "+ Foto": the sheet goes down, the next shot belongs to the same item. */
    fun addAnotherPhoto() {
        viewModelScope.launch { flushNotes() }
        sheetOpen = false
        sameItem = true
        frozen = null
    }

    /** "Nächster Gegenstand". */
    fun next() = viewModelScope.launch {
        flushNotes()
        val s = sessions.open()
        val n = s?.itemIds?.indexOf(editingItemId)?.takeIf { it >= 0 }?.plus(1)
        s?.let { sessions.setCurrent(it.id, null) }
        resetSheet()
        if (n != null) _events.send(CaptureEvent.Message("Gegenstand $n auf dem Gerät gesichert"))
    }

    fun toggleFlash() = viewModelScope.launch { prefs.setFlashMode(flash.value.next()) }

    fun bannerHint() {
        _events.trySend(CaptureEvent.Message("Anderen Tag anhalten, um den Ort zu wechseln"))
    }

    /** "Fertig" in the camera: ends the session. */
    fun finish() = viewModelScope.launch {
        flushNotes()
        commitPendingDeletes()
        val s = sessions.open()
        resetSheet()
        if (s == null || s.itemIds.isEmpty()) {
            s?.let { sessions.discard(it.id) }
            _phase.value = CapturePhase.Start
        } else {
            sessions.finish(s.id)
            doneId.value = s.id
            _phase.value = CapturePhase.Done
        }
    }

    /** Back from the camera: the session stays open (resume card). */
    fun leaveCamera() = viewModelScope.launch {
        flushNotes()
        _phase.value = CapturePhase.Start
    }

    fun leaveQr() {
        _phase.value = CapturePhase.Start
    }

    /** "Weiter erfassen" on the done screen: the same session continues. */
    fun continueAfterDone() = viewModelScope.launch {
        doneId.value?.let { sessions.reopen(it) }
        doneId.value = null
        resetSheet()
        _phase.value = CapturePhase.Camera
    }

    /** "Zum Ort": returns the location id; the tab goes back to its start. */
    fun leaveDone(): String? {
        val id = session.value?.locationId
        doneId.value = null
        _phase.value = CapturePhase.Start
        return id
    }

    // --- history -----------------------------------------------------------------

    fun openHistory() {
        viewModelScope.launch { flushNotes() }
        _phase.value = CapturePhase.History
    }

    fun closeHistory() {
        _phase.value = CapturePhase.Camera
    }

    fun scheduleNote(itemId: String, value: String) {
        pendingNotes[itemId] = value
        noteJobs.remove(itemId)?.cancel()
        noteJobs[itemId] = viewModelScope.launch {
            delay(NOTE_DEBOUNCE_MS)
            writeNote(itemId)
        }
    }

    fun setQuantity(itemId: String, value: Int) = viewModelScope.launch {
        withContext(NonCancellable) {
            writeLock.withLock { repo.item(itemId)?.takeIf { it.quantity != value }?.let { repo.updateItem(it.copy(quantity = value)) } }
        }
    }

    suspend fun flushNotes() {
        for (id in pendingNotes.keys.toList()) {
            noteJobs.remove(id)?.cancel()
            writeNote(id)
        }
    }

    private suspend fun writeNote(itemId: String) = withContext(NonCancellable) {
        val text = pendingNotes.remove(itemId)?.trim() ?: return@withContext
        noteJobs.remove(itemId)
        writeLock.withLock { repo.item(itemId)?.takeIf { it.userNote != text }?.let { repo.updateItem(it.copy(userNote = text)) } }
    }

    fun deletePhoto(photoId: String) = viewModelScope.launch { repo.deletePhoto(photoId) }

    /** "+ Foto" from the history edit sheet: camera for exactly this item. */
    fun addPhotoTo(itemId: String) = viewModelScope.launch {
        flushNotes()
        val s = sessions.open() ?: return@launch
        sessions.setCurrent(s.id, itemId)
        val item = repo.item(itemId) ?: return@launch
        editingItemId = item.id
        note = item.userNote
        quantity = item.quantity
        sheetOpen = false
        sameItem = true
        frozen = null
        _phase.value = CapturePhase.Camera
    }

    /** Hides the item at once; it is deleted when the undo snackbar runs out. */
    fun deleteItem(itemId: String) {
        hidden.update { it + itemId }
        if (editingItemId == itemId) resetSheet()
        deleteJobs.remove(itemId)?.cancel()
        deleteJobs[itemId] = viewModelScope.launch {
            delay(UNDO_FALLBACK_MS)
            commitDelete(itemId)
        }
        _events.trySend(CaptureEvent.Deleted(itemId))
    }

    fun undoDelete(itemId: String) {
        deleteJobs.remove(itemId)?.cancel()
        hidden.update { it - itemId }
    }

    /** Snackbar ran out without "Rückgängig". */
    fun confirmDelete(itemId: String) {
        if (deleteJobs.remove(itemId)?.cancel() == null) return
        viewModelScope.launch { commitDelete(itemId) }
    }

    private suspend fun commitPendingDeletes() {
        for (id in deleteJobs.keys.toList()) {
            deleteJobs.remove(id)?.cancel()
            commitDelete(id)
        }
    }

    private suspend fun commitDelete(itemId: String) = withContext(NonCancellable) {
        deleteJobs.remove(itemId)
        val sessionId = session.value?.id ?: sessions.open()?.id
        repo.deleteItem(itemId)
        sessionId?.let { sessions.removeItem(it, itemId) }
        hidden.update { it - itemId }
    }

    override fun onCleared() {
        // Never lose a typed note; pending deletes are simply not executed (safe side).
        val notes = pendingNotes.toMap()
        pendingNotes.clear()
        if (notes.isNotEmpty()) {
            CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                for ((id, text) in notes) repo.item(id)?.takeIf { it.userNote != text.trim() }?.let { repo.updateItem(it.copy(userNote = text.trim())) }
            }
        }
    }

    companion object {
        const val NOTE_DEBOUNCE_MS = 500L
        private const val UNDO_FALLBACK_MS = 8000L

        fun sessionItems(
            order: List<String>,
            rows: List<ItemEntity>,
            photos: List<PhotoEntity>,
            outboxKeys: Set<String>,
            hidden: Set<String>,
        ): List<SessionItem> {
            val byId = rows.associateBy { it.id }
            val byItem = photos.groupBy { it.itemId }
            return order.filter { it !in hidden }.mapNotNull { id ->
                val item = byId[id] ?: return@mapNotNull null
                val ps = byItem[id].orEmpty()
                val uploaded = ps.all { it.uploaded } && "item:$id" !in outboxKeys && ps.none { "photo:${it.id}" in outboxKeys }
                SessionItem(item, ps, uploaded)
            }
        }
    }
}
