package de.techkev.inventa.ui.capture

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.techkev.inventa.ui.components.CountBadge
import de.techkev.inventa.ui.components.EmptyState
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.LabeledField
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.OutlineButton
import de.techkev.inventa.ui.components.PhotoImage
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.RoundIconButton
import de.techkev.inventa.ui.components.Stepper
import de.techkev.inventa.ui.components.plural
import de.techkev.inventa.ui.components.shortLabel
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import de.techkev.inventa.ui.theme.ts
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

/** Everything captured in this session, newest first, read from the database. */
@Composable
fun CaptureHistory(vm: CaptureViewModel) {
    val items by vm.items.collectAsStateWithLifecycle()
    val location by vm.location.collectAsStateWithLifecycle()
    var editId by remember { mutableStateOf<String?>(null) }
    BackHandler { vm.closeHistory() }

    Column(Modifier.fillMaxSize().background(Ink.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Lucide.icon(Lucide.BACK), "Zurück zur Kamera", vm::closeHistory)
            Column(Modifier.weight(1f)) {
                Text("Erfasst in ${location?.let(::shortLabel).orEmpty()}", style = Type.h2, color = Ink.ink, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                val waiting = items.count { !it.uploaded }
                Text(plural(items.size, "Gegenstand", "Gegenstände") + if (waiting > 0) " · $waiting warten auf Upload" else " · alles hochgeladen",
                    style = Type.caption, color = Ink.ink2)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "__info") {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(Ink.tonal).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Lucide.icon(Lucide.PHONE), contentDescription = null, tint = Ink.onTonal, modifier = Modifier.size(20.dp))
                    Text("Jedes Foto und jede Notiz wird sofort auf dem Gerät gespeichert, auch wenn die App abstürzt. Der Upload folgt im Hintergrund.",
                        style = ts(12.sp, lineHeight = 16.sp), color = Ink.onTonal)
                }
            }
            items(items.asReversed(), key = { it.item.id }) { s -> HistoryRow(s, onOpen = { editId = s.item.id }, onDelete = { vm.deleteItem(s.item.id) }) }
            if (items.isEmpty()) item(key = "__empty") { EmptyState("Noch nichts erfasst.", Modifier.fillMaxWidth()) }
        }
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp)) {
            PrimaryButton("Weiter fotografieren", vm::closeHistory, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.CAMERA))
        }
    }

    val editing = items.firstOrNull { it.item.id == editId }
    if (editing != null) EditCapturedSheet(editing, vm, onDismiss = { editId = null })
}

@Composable
private fun HistoryRow(s: SessionItem, onOpen: () -> Unit, onDelete: () -> Unit) {
    val item = s.item
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card)
            .clickable(role = Role.Button, onClickLabel = "Bearbeiten", onClick = onOpen).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(64.dp)) {
            PhotoImage(s.photos.firstOrNull(), contentDescription = null, category = item.category,
                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)))
            if (s.photos.size > 1) CountBadge("${s.photos.size}", Modifier.align(Alignment.BottomEnd).padding(4.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val blank = item.userNote.isBlank()
            Text(if (blank) "Ohne Notiz" else item.userNote, style = Type.bodySemi, color = if (blank) Ink.ink2 else Ink.ink,
                fontStyle = if (blank) FontStyle.Italic else FontStyle.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Menge ${item.quantity} · ${plural(s.photos.size, "Foto", "Fotos")} · ${clock.format(Instant.ofEpochMilli(item.createdAt))}",
                style = Type.small, color = Ink.ink2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val color = if (s.uploaded) Ink.success else Ink.warnInk
                Icon(Lucide.icon(if (s.uploaded) Lucide.CLOUD else Lucide.PHONE), contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
                Text(if (s.uploaded) "Hochgeladen" else "Nur auf dem Gerät", style = Type.captionSemi, color = color)
            }
        }
        RoundIconButton(Lucide.icon(Lucide.TRASH), "Gegenstand löschen", onDelete, bg = Ink.dangerBg, tint = Ink.dangerInk, iconSize = 20.dp)
    }
}

/** Edit a captured item: note, quantity, photos (view, delete, add another). */
@Composable
private fun EditCapturedSheet(s: SessionItem, vm: CaptureViewModel, onDismiss: () -> Unit) {
    var note by remember(s.item.id) { mutableStateOf(s.item.userNote) }
    var quantity by remember(s.item.id) { mutableIntStateOf(s.item.quantity) }
    val scope = rememberCoroutineScope()
    val close = {
        scope.launch { vm.flushNotes() }
        onDismiss()
    }
    InventaSheet(onDismiss = close) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Gegenstand bearbeiten", style = Type.h2, color = Ink.ink)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(s.photos, key = { it.id }) { p ->
                    Box(Modifier.size(96.dp)) {
                        PhotoImage(p, contentDescription = "Foto", category = s.item.category,
                            modifier = Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)), preferOriginal = true)
                        if (s.photos.size > 1) Box(
                            Modifier.align(Alignment.TopEnd).size(48.dp).clickable(role = Role.Button) { vm.deletePhoto(p.id) }
                                .semantics { contentDescription = "Foto löschen" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xCC12181C)), contentAlignment = Alignment.Center) {
                                Icon(Lucide.icon(Lucide.X), contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            LabeledField("Notiz (optional, geht an die KI)", note, {
                note = it
                vm.scheduleNote(s.item.id, it)
            }, placeholder = "z. B. Ladegerät für Bosch 18V Akku")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Menge", style = Type.bodySemi, color = Ink.ink, modifier = Modifier.weight(1f))
                Stepper(quantity, {
                    quantity = it
                    vm.setQuantity(s.item.id, it)
                })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlineButton("Foto", {
                    onDismiss()
                    vm.addPhotoTo(s.item.id)
                }, Modifier.width(112.dp), icon = Lucide.icon(Lucide.PLUS))
                PrimaryButton("Fertig", close, Modifier.weight(1f))
            }
        }
    }
}
