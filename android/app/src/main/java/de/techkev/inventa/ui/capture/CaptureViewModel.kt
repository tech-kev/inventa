package de.techkev.inventa.ui.capture

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.Ids
import de.techkev.inventa.core.TagUrl
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.repo.PhotoFiles
import de.techkev.inventa.nfc.Feedback
import de.techkev.inventa.nfc.TagScan
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

enum class CaptureMode { SelectLocation, Capturing, Summary }

data class CapturedItem(val itemId: String, val photos: List<File>)

/**
 * Capture session. Everything is written to the local database immediately,
 * so the flow works fully offline; sync happens in the background.
 */
@HiltViewModel
class CaptureViewModel @Inject constructor(
    private val repo: InventoryRepository,
    private val files: PhotoFiles,
    private val feedback: Feedback,
) : ViewModel() {
    var mode by mutableStateOf(CaptureMode.SelectLocation)
        private set
    var location by mutableStateOf<LocationEntity?>(null)
        private set
    val captured = mutableStateListOf<CapturedItem>()
    var currentItemId by mutableStateOf<String?>(null)
        private set
    var sheetOpen by mutableStateOf(false)
        private set
    var note by mutableStateOf("")
    var quantity by mutableStateOf(1)
    var pendingSwitch by mutableStateOf<LocationEntity?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    private var started = false

    fun start(locationId: String?) {
        if (started) return
        started = true
        if (locationId != null) viewModelScope.launch { repo.location(locationId)?.let { select(it, silent = true) } }
    }

    private suspend fun resolve(token: String?, uid: String): LocationEntity? =
        token?.let { repo.locationByToken(it) } ?: uid.takeIf { it.isNotBlank() }?.let { repo.locationByNfcUid(it) }

    /** NFC is always on; QR only while choosing a location. */
    fun onScan(scan: TagScan) = viewModelScope.launch {
        val loc = resolve(scan.token, scan.uid)
        if (loc == null) {
            feedback.error()
            message = "Dieser Tag gehört zu keinem Ort."
            return@launch
        }
        when (mode) {
            CaptureMode.SelectLocation -> select(loc)
            CaptureMode.Capturing, CaptureMode.Summary -> if (loc.id != location?.id) {
                feedback.tick()
                pendingSwitch = loc
            }
        }
    }

    fun onQr(value: String) = onScan(TagScan(uid = "", url = value, token = TagUrl.token(value), tag = null))

    fun select(loc: LocationEntity, silent: Boolean = false) = viewModelScope.launch {
        if (!silent) feedback.success()
        location = loc
        mode = CaptureMode.Capturing
        repo.markVisited(loc.id)
    }

    fun selectById(id: String) = viewModelScope.launch { repo.location(id)?.let { select(it) } }

    fun confirmSwitch() = viewModelScope.launch {
        val target = pendingSwitch ?: return@launch
        saveCurrent()
        resetCurrent()
        pendingSwitch = null
        location = target
        mode = CaptureMode.Capturing
        feedback.success()
    }

    fun dismissSwitch() {
        pendingSwitch = null
    }

    /** Called with the file the camera just wrote. */
    fun onPhotoTaken(photoId: String, file: File) = viewModelScope.launch {
        val loc = location ?: return@launch
        busy = true
        try {
            val itemId = currentItemId ?: repo.createItem(loc.id).id.also {
                currentItemId = it
                captured.add(CapturedItem(it, emptyList()))
            }
            repo.addPhoto(itemId, photoId, file)
            val idx = captured.indexOfFirst { it.itemId == itemId }
            if (idx >= 0) captured[idx] = captured[idx].copy(photos = captured[idx].photos + files.original(photoId))
            feedback.tick()
            sheetOpen = true
        } finally {
            busy = false
        }
    }

    fun newPhotoTarget(): Pair<String, File> {
        val id = Ids.uuid7()
        return id to files.original(id)
    }

    /** "+ Foto": another picture of the same item. */
    fun addAnotherPhoto() {
        sheetOpen = false
    }

    fun next() = viewModelScope.launch {
        saveCurrent()
        resetCurrent()
    }

    fun undoLast() = viewModelScope.launch {
        val last = captured.removeLastOrNull() ?: return@launch
        repo.deleteItem(last.itemId)
        if (last.itemId == currentItemId) resetCurrent()
        message = "Letzten Gegenstand entfernt"
    }

    fun finish() = viewModelScope.launch {
        saveCurrent()
        resetCurrent()
        mode = CaptureMode.Summary
    }

    fun continueCapturing() {
        mode = CaptureMode.Capturing
    }

    private suspend fun saveCurrent() {
        val id = currentItemId ?: return
        val item = repo.item(id) ?: return
        val n = note.trim()
        if (n != item.userNote || quantity != item.quantity) repo.updateItem(item.copy(userNote = n, quantity = quantity))
    }

    private fun resetCurrent() {
        currentItemId = null
        note = ""
        quantity = 1
        sheetOpen = false
    }
}
