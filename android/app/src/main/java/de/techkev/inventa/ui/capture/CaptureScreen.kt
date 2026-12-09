package de.techkev.inventa.ui.capture

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.ui.LocalSnackbar
import de.techkev.inventa.ui.components.CameraPermissionGate
import de.techkev.inventa.ui.components.CameraPreview
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.NumberText
import de.techkev.inventa.ui.components.TypeIcon
import de.techkev.inventa.ui.components.capture
import de.techkev.inventa.ui.components.parseColor
import de.techkev.inventa.ui.components.rememberCamera
import de.techkev.inventa.ui.items.QuantityStepper
import de.techkev.inventa.ui.locations.LocationEditDialog
import de.techkev.inventa.ui.locations.flattenTree
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CaptureDeps @Inject constructor(val nfc: NfcController, repo: InventoryRepository) : ViewModel() {
    val tree = repo.observeTree().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

@Composable
fun CaptureScreen(nav: NavHostController, locationId: String?, vm: CaptureViewModel = hiltViewModel(), deps: CaptureDeps = hiltViewModel()) {
    LaunchedEffect(locationId) { vm.start(locationId) }
    val snackbar = LocalSnackbar.current
    DisposableEffect(Unit) {
        // In capture mode a tag scan selects / switches the location instead of opening it.
        val unregister = deps.nfc.register { scan -> vm.onScan(scan); true }
        onDispose { unregister() }
    }
    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            vm.message = null
        }
    }
    CameraPermissionGate {
        when (vm.mode) {
            CaptureMode.Summary -> Summary(vm, onDone = { nav.popBackStack() })
            else -> CameraStage(vm, deps, onClose = { if (vm.captured.isEmpty()) nav.popBackStack() else vm.finish() })
        }
    }
    vm.pendingSwitch?.let { target ->
        AlertDialog(
            onDismissRequest = vm::dismissSwitch,
            title = { Text("Ort wechseln?") },
            text = { Text("Weiter erfassen in ${formatNumber(target.number)} ${target.name}?") },
            confirmButton = { TextButton(onClick = vm::confirmSwitch) { Text("Wechseln") } },
            dismissButton = { TextButton(onClick = vm::dismissSwitch) { Text("Hierbleiben") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CameraStage(vm: CaptureViewModel, deps: CaptureDeps, onClose: () -> Unit) {
    val selecting = vm.mode == CaptureMode.SelectLocation
    val camera = rememberCamera(onQr = if (selecting) { v -> vm.onQr(v) } else null)
    val scope = rememberCoroutineScope()
    val catalog = LocalCatalog.current
    var pickList by remember { mutableStateOf(false) }
    var newLocation by remember { mutableStateOf(false) }
    var shooting by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CameraPreview(camera, Modifier.fillMaxSize())

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = onClose) { Icon(Icons.Outlined.Close, if (selecting) "Schließen" else "Fertig") }
                Spacer(Modifier.weight(1f))
                if (!selecting) {
                    if (vm.captured.isNotEmpty()) FilledTonalIconButton(onClick = vm::undoLast) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, "Letzten Gegenstand rückgängig machen")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = vm::finish) { Text("Fertig") }
                }
            }
            val loc = vm.location
            if (selecting) {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.Nfc, null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Halte das Handy an den Tag oder scanne den QR-Code", style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { pickList = true }, modifier = Modifier.height(52.dp)) {
                                Icon(Icons.Outlined.List, null); Text("  Aus Liste")
                            }
                            FilledTonalButton(onClick = { newLocation = true }, modifier = Modifier.height(52.dp)) {
                                Icon(Icons.Outlined.Add, null); Text("  Neuer Ort")
                            }
                        }
                    }
                }
            } else if (loc != null) {
                val type = catalog.type(loc.typeId)
                // Location banner in the type colour.
                Surface(shape = RoundedCornerShape(16.dp), color = parseColor(type?.color),
                    modifier = Modifier.semantics { contentDescription = "Ort ${formatNumber(loc.number)} ${loc.name}" }) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TypeIcon(type, 40.dp)
                        Text(formatNumber(loc.number), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
                        Text(loc.name, color = Color.White, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f))
                    }
                }
                if (vm.captured.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.55f)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${vm.captured.size} ${if (vm.captured.size == 1) "Gegenstand" else "Gegenstände"} in ${formatNumber(loc.number)}",
                                color = Color.White, style = MaterialTheme.typography.titleSmall)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(vm.captured.reversed().take(8)) { c ->
                                    AsyncImage(c.photos.firstOrNull(), contentDescription = null, contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!selecting && !vm.sheetOpen) {
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 28.dp)) {
                Box(
                    Modifier.size(84.dp).clip(CircleShape).border(5.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
                        .background(if (shooting || vm.busy) Color.Gray else Color.White)
                        .clickable(enabled = !shooting && !vm.busy) {
                            shooting = true
                            scope.launch {
                                val (id, file) = vm.newPhotoTarget()
                                runCatching { camera.capture(file) }
                                    .onSuccess { vm.onPhotoTaken(id, it) }
                                    .onFailure { vm.message = "Foto fehlgeschlagen: ${it.message}" }
                                shooting = false
                            }
                        }
                        .semantics { contentDescription = if (vm.currentItemId == null) "Foto aufnehmen" else "Weiteres Foto aufnehmen" },
                )
            }
            if (vm.currentItemId != null) {
                Surface(shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.6f),
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 124.dp)) {
                    Text("Weiteres Foto desselben Gegenstands", color = Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                }
            }
        }

        AnimatedVisibility(vm.sheetOpen, modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            ItemSheet(vm)
        }
    }

    if (pickList) LocationPickerSheet(deps, onDismiss = { pickList = false }) { id ->
        pickList = false
        vm.selectById(id)
    }
    if (newLocation) LocationEditDialog(null, defaultParent = null, onDismiss = { newLocation = false }, onCreated = { vm.selectById(it) })
}

/** Small panel after the shutter: note, quantity, more photos, next. Nothing is mandatory. */
@Composable
private fun ItemSheet(vm: CaptureViewModel) {
    Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), tonalElevation = 6.dp) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = vm.note, onValueChange = { vm.note = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Notiz (optional)") },
                placeholder = { Text("z. B. Ladegerät für Bosch 18V Akku") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Menge", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                QuantityStepper(vm.quantity) { vm.quantity = it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::addAnotherPhoto, modifier = Modifier.height(60.dp)) {
                    Icon(Icons.Outlined.AddAPhoto, null); Text("  Foto")
                }
                Button(onClick = vm::next, modifier = Modifier.weight(1f).height(60.dp)) {
                    Text("Nächster Gegenstand", fontSize = 18.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocationPickerSheet(deps: CaptureDeps, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val tree by deps.tree.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        OutlinedTextField(query, { query = it }, label = { Text("Ort suchen") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        val rows = flattenTree(tree, tree.map { it.id }.toSet()).filter {
            query.isBlank() || it.loc.name.contains(query, ignoreCase = true) || formatNumber(it.loc.number).contains(query)
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(rows, key = { it.loc.id }) { row ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(row.loc.id) }.heightIn(min = 56.dp)
                        .padding(start = (16 + row.depth * 20).dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TypeIcon(catalog.type(row.loc.typeId), 28.dp)
                    NumberText(row.loc.number, 17.sp)
                    Text(row.loc.name, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Summary(vm: CaptureViewModel, onDone: () -> Unit) {
    val loc = vm.location
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Fertig!", style = MaterialTheme.typography.headlineMedium)
        Text(
            "${vm.captured.size} ${if (vm.captured.size == 1) "Gegenstand" else "Gegenstände"} erfasst" +
                (loc?.let { " in ${formatNumber(it.number)} ${it.name}" } ?: "") +
                ". Die KI schlägt gleich Namen und Tags vor, du findest sie dann in der Inbox.",
            style = MaterialTheme.typography.bodyLarge,
        )
        LazyVerticalGrid(GridCells.Adaptive(96.dp), modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.captured) { c ->
                AsyncImage(c.photos.firstOrNull(), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = vm::continueCapturing, modifier = Modifier.weight(1f).height(56.dp)) { Text("Weiter erfassen") }
            Button(onClick = onDone, modifier = Modifier.weight(1f).height(56.dp)) { Text("Schließen") }
        }
    }
}
