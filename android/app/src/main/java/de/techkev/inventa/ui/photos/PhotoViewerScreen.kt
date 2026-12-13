package de.techkev.inventa.ui.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.db.PhotoEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.components.LocalServerUrl
import de.techkev.inventa.ui.components.DarkSystemBars
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.RoundIconButton
import de.techkev.inventa.ui.components.photoModel
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PhotoViewerViewModel @Inject constructor(private val repo: InventoryRepository) : ViewModel() {
    private val itemId = MutableStateFlow("")
    val photos = itemId.flatMapLatest { repo.observePhotos(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun load(id: String) { itemId.value = id }
    fun makeMain(photoId: String) = viewModelScope.launch { repo.makeMainPhoto(photoId) }
    fun delete(photoId: String) = viewModelScope.launch { repo.deletePhoto(photoId) }
}

private val Overlay = Color(0xC712181C)

/** Full-screen photos of one item: swipe between them, pinch or double-tap to zoom. */
@Composable
fun PhotoViewerScreen(nav: NavHostController, itemId: String, index: Int, vm: PhotoViewerViewModel = hiltViewModel()) {
    LaunchedEffect(itemId) { vm.load(itemId) }
    val photos by vm.photos.collectAsStateWithLifecycle()
    var zoomed by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<PhotoEntity?>(null) }
    DarkSystemBars()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val list = photos
        if (list != null && list.isEmpty()) LaunchedEffect(Unit) { nav.popBackStack() }
        if (!list.isNullOrEmpty()) {
            val pager = rememberPagerState(initialPage = index.coerceIn(0, list.lastIndex)) { list.size }
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { list[it].id }) { page ->
                ZoomableImage(list[page], "Foto ${page + 1} von ${list.size}", onZoom = { if (page == pager.currentPage) zoomed = it })
            }
            val current = list.getOrNull(pager.currentPage)
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RoundIconButton(Lucide.icon(Lucide.X), "Schließen", dropUnlessResumed { nav.popBackStack() }, bg = Overlay, tint = Color.White)
                Spacer(Modifier.weight(1f))
                if (current != null && pager.currentPage > 0) {
                    RoundIconButton(Lucide.icon(Lucide.STAR), "Als Hauptfoto", { vm.makeMain(current.id) }, bg = Overlay, tint = Color.White)
                }
                if (current != null) RoundIconButton(Lucide.icon(Lucide.TRASH), "Foto löschen", { confirmDelete = current },
                    bg = Overlay, tint = Color.White)
            }
            if (list.size > 1) Box(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp).height(28.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Overlay).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("${pager.currentPage + 1} / ${list.size}", style = Type.captionSemi, color = Color.White)
            }
        }
    }
    confirmDelete?.let { photo ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = Ink.card,
            title = { Text("Foto löschen?", style = Type.h1) },
            text = { Text("Das Foto wird auch auf dem Server gelöscht.", style = Type.small) },
            confirmButton = { TextButton(onClick = { confirmDelete = null; vm.delete(photo.id) }) { Text("Löschen", color = Ink.dangerInk) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Abbrechen") } },
        )
    }
}

/**
 * Pinch to zoom (1–5×), pan while zoomed, double-tap toggles 2.5×. One-finger
 * swipes at 1× are left to the pager.
 */
@Composable
private fun ZoomableImage(photo: PhotoEntity, description: String, onZoom: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun clamp(o: Offset, s: Float): Offset {
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
    LaunchedEffect(scale > 1.01f) { onZoom(scale > 1.01f) }
    Box(
        Modifier.fillMaxSize().onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap ->
                    if (scale > 1.01f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        val s = 2.5f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        scale = s
                        offset = clamp((center - tap) * (s - 1f), s)
                    }
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1 || scale > 1.01f) {
                            val s = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            offset = if (s <= 1.01f) Offset.Zero else clamp(offset + event.calculatePan(), s)
                            scale = s
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = photoModel(photo, LocalServerUrl.current, preferOriginal = true),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}
