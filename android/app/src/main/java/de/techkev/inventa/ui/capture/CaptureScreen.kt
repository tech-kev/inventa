package de.techkev.inventa.ui.capture

import androidx.activity.compose.BackHandler
import androidx.camera.core.ImageCapture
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.prefs.FlashMode
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.ui.LocalImmersive
import de.techkev.inventa.ui.LocalSnackbar
import de.techkev.inventa.ui.TopBarActions
import de.techkev.inventa.ui.components.CameraPermissionGate
import de.techkev.inventa.ui.components.CameraPreview
import de.techkev.inventa.ui.components.CheckBubble
import de.techkev.inventa.ui.components.LabeledField
import de.techkev.inventa.ui.components.LinkButton
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.NfcCircle
import de.techkev.inventa.ui.components.OutlineButton
import de.techkev.inventa.ui.components.PhotoImage
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.SheetHandle
import de.techkev.inventa.ui.components.Stepper
import de.techkev.inventa.ui.components.StrongButton
import de.techkev.inventa.ui.components.TonalButton
import de.techkev.inventa.ui.components.capture
import de.techkev.inventa.ui.components.plural
import de.techkev.inventa.ui.components.readableOnWhiteText
import de.techkev.inventa.ui.components.rememberCamera
import de.techkev.inventa.ui.components.shortLabel
import de.techkev.inventa.ui.components.softShadow
import de.techkev.inventa.ui.components.typeColor
import de.techkev.inventa.ui.components.typeIcon
import de.techkev.inventa.ui.locations.LocationPickerSheet
import de.techkev.inventa.ui.locations.LocationSheet
import de.techkev.inventa.ui.locations.LocationSheetMode
import de.techkev.inventa.ui.locations.TagOption
import de.techkev.inventa.ui.openLocationInHome
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import de.techkev.inventa.ui.theme.ts
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CaptureDeps @Inject constructor(val nfc: NfcController) : ViewModel()

private val CameraBg = Color(0xFF0B0F11)

@Composable
fun CaptureScreen(nav: NavHostController, vm: CaptureViewModel = hiltViewModel(), deps: CaptureDeps = hiltViewModel()) {
    val phase by vm.phase.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val immersive = LocalImmersive.current
    val scope = rememberCoroutineScope()

    DisposableEffect(phase) {
        immersive.value = phase == CapturePhase.Camera || phase == CapturePhase.Qr || phase == CapturePhase.History
        onDispose { immersive.value = false }
    }
    DisposableEffect(Unit) {
        // In the capture tab a tag selects / switches the location instead of opening it.
        val unregister = deps.nfc.register { scan -> vm.onScan(scan); true }
        onDispose { unregister() }
    }
    LaunchedEffect(Unit) {
        vm.events.collect { e ->
            when (e) {
                is CaptureEvent.Message -> scope.launch { snackbar.showSnackbar(e.text) }
                is CaptureEvent.Deleted -> scope.launch {
                    val r = snackbar.showSnackbar("Gegenstand gelöscht", actionLabel = "Rückgängig", duration = SnackbarDuration.Short)
                    if (r == SnackbarResult.ActionPerformed) vm.undoDelete(e.itemId) else vm.confirmDelete(e.itemId)
                }
            }
        }
    }

    when (phase) {
        CapturePhase.Start -> CaptureStart(nav, vm, deps.nfc)
        CapturePhase.Camera -> CameraPermissionGate { CaptureCamera(vm) }
        CapturePhase.Qr -> CameraPermissionGate { QrStage(vm) }
        CapturePhase.History -> CaptureHistory(vm)
        CapturePhase.Done -> CaptureDone(vm, onToLocation = { id -> id?.let(nav::openLocationInHome) })
    }

    vm.pendingSwitch?.let { target ->
        AlertDialog(
            onDismissRequest = vm::dismissSwitch,
            containerColor = Ink.card,
            title = { Text("Ort wechseln?", style = Type.h1) },
            text = { Text("Weiter erfassen in ${shortLabel(target)}? Die bisherige Erfassung wird abgeschlossen.", style = Type.small) },
            confirmButton = { TextButton(onClick = { vm.confirmSwitch() }) { Text("Wechseln") } },
            dismissButton = { TextButton(onClick = vm::dismissSwitch) { Text("Hierbleiben") } },
        )
    }
}

// --- start ------------------------------------------------------------------------

@Composable
private fun CaptureStart(nav: NavHostController, vm: CaptureViewModel, nfc: NfcController) {
    val session by vm.session.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    var pickList by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Erfassen", style = Type.h1, color = Ink.ink, modifier = Modifier.weight(1f))
            TopBarActions(nav)
        }
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val loc = location
            if (session != null && loc != null && items.isNotEmpty()) ResumeCard(loc, items.size, vm::resume)
            Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically)) {
                NfcCircle(outer = 200.dp, inner = 112.dp, icon = 48.dp, ring = 16.dp)
                Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tag anhalten", style = Type.title, color = Ink.ink)
                    Text("Halte das Handy an den NFC-Tag einer Box, eines Regals oder Schranks. Die Kamera startet sofort.",
                        style = ts(14.sp, lineHeight = 20.sp), color = Ink.ink2, textAlign = TextAlign.Center)
                    if (!nfc.available || !nfc.enabled) {
                        Text(if (!nfc.available) "Dieses Gerät hat kein NFC. Nutze den QR-Code oder die Liste."
                        else "NFC ist ausgeschaltet. Schalte es in den Android-Einstellungen ein.",
                            style = Type.captionSemi, color = Ink.warnInk, textAlign = TextAlign.Center)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StrongButton("QR-Code scannen", vm::startQr, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.QR))
                LinkButton("Ort aus Liste wählen", { pickList = true }, Modifier.fillMaxWidth())
            }
        }
    }

    if (pickList) LocationPickerSheet("Ort wählen", onDismiss = { pickList = false }, onPick = { id ->
        pickList = false
        id?.let(vm::pickLocation)
    })
    vm.newFromScan?.let { req ->
        LocationSheet(
            LocationSheetMode.Create(req.parentId, "Box", TagOption.Nfc, fromScan = true),
            onDismiss = vm::dismissNewFromScan,
            onCapture = { id -> vm.dismissNewFromScan(); vm.captureIn(id) },
        )
    }
}

@Composable
private fun ResumeCard(loc: LocationEntity, count: Int, onResume: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().softShadow(shape).clip(shape).background(Ink.card).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Ink.warnBg), contentAlignment = Alignment.Center) {
            Icon(Lucide.icon(Lucide.HISTORY), contentDescription = null, tint = Ink.warnInk, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Erfassung nicht abgeschlossen", style = ts(14.sp, FontWeight.W700), color = Ink.ink)
            Text("${shortLabel(loc)} · ${plural(count, "Gegenstand", "Gegenstände")} gesichert", style = Type.caption, color = Ink.ink2,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.height(48.dp).clickable(role = Role.Button, onClick = onResume), contentAlignment = Alignment.Center) {
            Box(Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(Ink.accent).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center) {
                Text("Weiter", style = Type.smallSemi, color = Color.White)
            }
        }
    }
}

// --- camera -----------------------------------------------------------------------

private fun FlashMode.cameraX() = when (this) {
    FlashMode.Auto -> ImageCapture.FLASH_MODE_AUTO
    FlashMode.On -> ImageCapture.FLASH_MODE_ON
    FlashMode.Off -> ImageCapture.FLASH_MODE_OFF
}

@Composable
private fun CaptureCamera(vm: CaptureViewModel) {
    val location by vm.location.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val flash by vm.flash.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val camera = rememberCamera(onQr = null, flashMode = flash.cameraX())
    val scope = rememberCoroutineScope()
    val catalog = LocalCatalog.current
    var shooting by remember { mutableStateOf(false) }

    BackHandler { vm.leaveCamera() }

    Box(Modifier.fillMaxSize().background(CameraBg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // Banner + "Fertig"
            Row(Modifier.fillMaxWidth().height(72.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val loc = location
                val type = loc?.let { catalog.type(it.typeId) }
                Row(
                    Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(16.dp)).background(readableOnWhiteText(typeColor(type)))
                        .clickable(role = Role.Button, onClickLabel = "Ort wechseln", onClick = vm::bannerHint)
                        .semantics { contentDescription = "Ort ${loc?.let(::shortLabel).orEmpty()}" }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(typeIcon(type?.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    if (loc?.number != null) Text(formatNumber(loc.number), style = ts(20.sp, FontWeight.W800), color = Color.White)
                    Text(loc?.name.orEmpty(), style = ts(16.sp, FontWeight.W500), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).clickable(role = Role.Button) { vm.finish() }
                    .padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                    Text("Fertig", style = Type.bodySemi, color = Color(0xFF12181C))
                }
            }
            // 4:3 viewfinder
            Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color(0xFF1C2427))) {
                CameraPreview(camera, Modifier.fillMaxSize())
                val frozenFile = vm.frozen
                if (vm.sheetOpen && frozenFile != null) {
                    AsyncImage(frozenFile, contentDescription = "Aufgenommenes Foto", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                ThirdsGrid()
                Pill("4:3", Color.Black.copy(alpha = 0.5f), Color.White, Modifier.align(Alignment.TopStart).padding(12.dp))
                if (flash == FlashMode.On) Pill("Blitz an", Color(0xFFFDE68A), Color(0xFF12181C), Modifier.align(Alignment.TopEnd).padding(12.dp), bold = true)
                if (vm.sameItem && !vm.sheetOpen) {
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).height(32.dp).clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                        Text("Weiteres Foto desselben Gegenstands", style = Type.small, color = Color.White)
                    }
                }
            }
            // Controls in the thumb zone
            Column(Modifier.fillMaxWidth().weight(1f).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                Text(
                    if (items.isEmpty()) "Fotografiere den ersten Gegenstand"
                    else plural(items.size, "Gegenstand", "Gegenstände") + " erfasst · auf dem Gerät gesichert",
                    style = Type.caption, color = Color.White.copy(alpha = 0.72f), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    HistoryButton(items, vm::openHistory)
                    Shutter(enabled = !shooting && !vm.busy && session != null, label = if (vm.sameItem) "Weiteres Foto aufnehmen" else "Foto aufnehmen") {
                        shooting = true
                        scope.launch {
                            val (id, file) = vm.newPhotoTarget()
                            runCatching { camera.capture(file) }
                                .onSuccess { vm.onPhotoTaken(id, it) }
                                .onFailure { vm.onPhotoFailed(it.message) }
                            shooting = false
                        }
                    }
                    FlashButton(flash, vm::toggleFlash)
                }
            }
        }

        AnimatedVisibility(vm.sheetOpen, modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            NoteSheet(vm, items)
        }
    }
}

@Composable
private fun ThirdsGrid() {
    val line = Color.White.copy(alpha = 0.08f)
    Box(Modifier.fillMaxSize().drawBehind {
        val w = size.width
        val h = size.height
        val px = 1.dp.toPx()
        for (i in 1..2) {
            drawLine(line, Offset(w * i / 3f, 0f), Offset(w * i / 3f, h), px)
            drawLine(line, Offset(0f, h * i / 3f), Offset(w, h * i / 3f), px)
        }
    })
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier, bold: Boolean = false) {
    Box(modifier) {
        Box(Modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(bg).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(text, style = ts(12.sp, if (bold) FontWeight.W700 else FontWeight.W600), color = fg)
        }
    }
}

@Composable
private fun HistoryButton(items: List<SessionItem>, onClick: () -> Unit) {
    val last = items.lastOrNull()
    Box(Modifier.size(56.dp)) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.08f))
                .border(2.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = "Verlauf der erfassten Gegenstände" },
            contentAlignment = Alignment.Center,
        ) {
            if (last != null) {
                PhotoImage(last.photos.firstOrNull(), contentDescription = null, category = last.item.category,
                    modifier = Modifier.fillMaxSize(), placeholderIconSize = 26.dp)
            } else {
                Icon(Lucide.icon(Lucide.HISTORY), contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(26.dp))
            }
        }
        if (items.isNotEmpty()) {
            Box(Modifier.align(Alignment.TopEnd).offset(8.dp, (-8).dp).defaultMinSize(22.dp, 22.dp).clip(CircleShape)
                .background(Color(0xFF0E7490)).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                Text("${items.size}", style = ts(12.sp, FontWeight.W700, lineHeight = 22.sp), color = Color.White)
            }
        }
    }
}

@Composable
private fun Shutter(enabled: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(84.dp).clip(CircleShape).border(5.dp, Color.White, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(11.dp),
    ) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(if (enabled) Color.White else Color.White.copy(alpha = 0.5f)))
    }
}

@Composable
private fun FlashButton(mode: FlashMode, onClick: () -> Unit) {
    val on = mode == FlashMode.On
    val fg = if (on) Color(0xFF12181C) else Color.White
    Column(
        Modifier.size(56.dp).clip(CircleShape).background(if (on) Color(0xFFFDE68A) else Color.White.copy(alpha = 0.14f))
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "Blitz umschalten, ${mode.label}" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Lucide.icon(if (mode == FlashMode.Off) Lucide.ZAP_OFF else Lucide.ZAP), contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        Text(mode.label, style = Type.captionSemi, color = fg)
    }
}

/** After the shutter: note, quantity, "+ Foto", "Nächster Gegenstand". Nothing is mandatory. */
@Composable
private fun NoteSheet(vm: CaptureViewModel, items: List<SessionItem>) {
    val current = items.firstOrNull { it.item.id == vm.editingItemId }
    val number = items.indexOfFirst { it.item.id == vm.editingItemId }.let { if (it >= 0) it + 1 else items.size + 1 }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(
        Modifier.fillMaxWidth().shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
            .clip(shape).background(Ink.card).imePadding().navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SheetHandle(Modifier.align(Alignment.CenterHorizontally))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Gegenstand $number", style = Type.h2, color = Ink.ink, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                current?.photos?.takeLast(4)?.forEach { p ->
                    PhotoImage(p, contentDescription = null, category = current.item.category,
                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)), placeholderIconSize = 20.dp)
                }
            }
        }
        LabeledField(
            "Notiz (optional, geht an die KI)", vm.note, vm::updateNote, placeholder = "z. B. Ladegerät für Bosch 18V Akku",
            fieldModifier = Modifier.focusRequester(focus),
            trailing = {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Ink.tonal)
                    .clickable(role = Role.Button, onClickLabel = "Diktieren über die Tastatur") {
                        focus.requestFocus()
                        keyboard?.show()
                    }, contentAlignment = Alignment.Center) {
                    Icon(Lucide.icon(Lucide.MIC), contentDescription = "Diktieren: Mikrofon-Taste der Tastatur nutzen", tint = Ink.onTonal,
                        modifier = Modifier.size(18.dp))
                }
            },
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Menge", style = Type.bodySemi, color = Ink.ink, modifier = Modifier.weight(1f))
            Stepper(vm.quantity, vm::updateQuantity)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton("Foto", vm::addAnotherPhoto, Modifier.width(112.dp), icon = Lucide.icon(Lucide.PLUS))
            PrimaryButton("Nächster Gegenstand", { vm.next() }, Modifier.weight(1f))
        }
    }
}

// --- QR ---------------------------------------------------------------------------

@Composable
private fun QrStage(vm: CaptureViewModel) {
    BackHandler { vm.leaveQr() }
    val camera = rememberCamera(onQr = { vm.onQr(it) })
    Box(Modifier.fillMaxSize().background(CameraBg)) {
        CameraPreview(camera, Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.Center).size(240.dp).border(3.dp, Color.White, RoundedCornerShape(24.dp)))
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(32.dp).clip(RoundedCornerShape(24.dp))
            .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 20.dp, vertical = 10.dp)) {
            Text("QR-Code auf dem Etikett anvisieren", style = Type.bodySemi, color = Color.White)
        }
        Box(Modifier.statusBarsPadding().padding(12.dp).size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f))
            .clickable(role = Role.Button) { vm.leaveQr() }.semantics { contentDescription = "Schließen" }, contentAlignment = Alignment.Center) {
            Icon(Lucide.icon(Lucide.X), contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

// --- done -------------------------------------------------------------------------

@Composable
private fun CaptureDone(vm: CaptureViewModel, onToLocation: (String?) -> Unit) {
    val items by vm.items.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 24.dp, end = 24.dp, top = 48.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CheckBubble(88.dp, 44.dp, 12.dp)
            Text("Fertig!", style = Type.h1, color = Ink.ink, modifier = Modifier.padding(top = 8.dp))
            Text("${plural(items.size, "Gegenstand", "Gegenstände")} in ${location?.let(::shortLabel).orEmpty()} erfasst.",
                style = ts(16.sp, lineHeight = 24.sp), color = Ink.ink, textAlign = TextAlign.Center)
            Text("Die KI schlägt nach dem Abgleich Namen und Tags vor. Bestätigen kannst du sie in der Web-Oberfläche.",
                style = ts(14.sp, lineHeight = 20.sp), color = Ink.ink2, textAlign = TextAlign.Center)
        }
        LazyVerticalGrid(GridCells.Fixed(4), modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items, key = { it.item.id }) { s ->
                PhotoImage(s.photos.firstOrNull(), contentDescription = null, category = s.item.category,
                    modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TonalButton("Weiter erfassen", { vm.continueAfterDone() }, Modifier.weight(1f), height = 56.dp, radius = 16.dp, style = Type.bodySemi)
            PrimaryButton("Zum Ort", { onToLocation(vm.leaveDone()) }, Modifier.weight(1f))
        }
    }
}
