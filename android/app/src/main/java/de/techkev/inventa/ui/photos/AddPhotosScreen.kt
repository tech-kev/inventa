package de.techkev.inventa.ui.photos

import androidx.activity.compose.BackHandler
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.Ids
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.repo.PhotoFiles
import de.techkev.inventa.nfc.Feedback
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.components.CameraPermissionGate
import de.techkev.inventa.ui.components.CameraPreview
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.DarkSystemBars
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.PhotoImage
import de.techkev.inventa.ui.components.RoundIconButton
import de.techkev.inventa.ui.components.capture
import de.techkev.inventa.ui.components.rememberCamera
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AddPhotosViewModel @Inject constructor(
    private val repo: InventoryRepository,
    private val files: PhotoFiles,
    private val feedback: Feedback,
) : ViewModel() {
    private val itemId = MutableStateFlow("")
    val item = itemId.flatMapLatest { repo.observeItem(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val photos = itemId.flatMapLatest { repo.observePhotos(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var added by mutableStateOf(0)
        private set

    fun load(id: String) { itemId.value = id }

    fun newTarget(): Pair<String, File> = Ids.uuid7().let { it to files.original(it) }

    fun onTaken(photoId: String, file: File) = viewModelScope.launch {
        repo.addPhoto(itemId.value, photoId, file)
        added++
        feedback.tick()
    }
}

private val Overlay = Color(0xC712181C)

/** Camera for more photos of an existing item; every shot is stored at once. */
@Composable
fun AddPhotosScreen(nav: NavHostController, itemId: String, vm: AddPhotosViewModel = hiltViewModel()) {
    LaunchedEffect(itemId) { vm.load(itemId) }
    val item by vm.item.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val appVm = LocalAppVm.current
    val scope = rememberCoroutineScope()
    var shooting by remember { mutableStateOf(false) }
    DarkSystemBars()
    val done = {
        if (vm.added > 0) appVm.message(if (vm.added == 1) "1 Foto hinzugefügt" else "${vm.added} Fotos hinzugefügt")
        nav.popBackStack()
    }
    BackHandler { done() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPermissionGate {
            val camera = rememberCamera(onQr = null, flashMode = ImageCapture.FLASH_MODE_AUTO)
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Lucide.icon(Lucide.X), "Schließen", { done() }, bg = Overlay, tint = Color.White)
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text("Fotos hinzufügen", style = Type.bodySemi, color = Color.White)
                        Text(item?.let { catalog.title(it) } ?: "", style = Type.caption, color = Color.White.copy(alpha = 0.75f), maxLines = 1)
                    }
                }
                Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) { CameraPreview(camera, Modifier.fillMaxSize()) }
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Last photo as a small preview with the count.
                    Box(Modifier.size(56.dp)) {
                        if (photos.isNotEmpty()) PhotoImage(photos.last(), contentDescription = "${photos.size} Fotos",
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)), category = item?.category)
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(6.dp).clip(CircleShape)
                            .background(if (shooting) Color.White.copy(alpha = 0.5f) else Color.White)
                            .clickable(enabled = !shooting, role = Role.Button) {
                                shooting = true
                                scope.launch {
                                    val (id, file) = vm.newTarget()
                                    runCatching { camera.capture(file) }
                                        .onSuccess { vm.onTaken(id, it) }
                                        .onFailure { appVm.message("Foto fehlgeschlagen: ${it.message ?: "unbekannter Fehler"}") }
                                    shooting = false
                                }
                            }
                            .semantics { contentDescription = "Foto aufnehmen" },
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.size(width = 72.dp, height = 44.dp).clip(RoundedCornerShape(22.dp)).background(Overlay)
                            .clickable(role = Role.Button) { done() },
                        contentAlignment = Alignment.Center,
                    ) { Text("Fertig", style = Type.smallSemi, color = Color.White) }
                }
            }
        }
    }
}
