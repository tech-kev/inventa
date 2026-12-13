package de.techkev.inventa.ui.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavHostController
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.api.TrashList
import de.techkev.inventa.data.api.apiError
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.LocalServerUrl
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.OutlineButton
import de.techkev.inventa.ui.components.RoundIconButton
import de.techkev.inventa.ui.components.SectionTitle
import de.techkev.inventa.ui.components.TonalButton
import de.techkev.inventa.ui.components.TypeTile
import de.techkev.inventa.ui.components.categoryTint
import de.techkev.inventa.ui.components.plural
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/** Trash lives on the server only (deleted rows are gone from the local database), so this screen needs a connection. */
@HiltViewModel
class TrashViewModel @Inject constructor(private val api: InventaApi, private val scheduler: SyncScheduler) : ViewModel() {
    var trash by mutableStateOf<TrashList?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun load() = viewModelScope.launch {
        runCatching { api.trash() }
            .onSuccess { trash = it; error = null }
            .onFailure { error = apiError(it) }
    }

    private fun act(done: (String) -> Unit, success: String, call: suspend () -> Unit) = viewModelScope.launch {
        busy = true
        runCatching { call() }
            .onSuccess {
                done(success)
                // Restored rows come back through the normal sync.
                scheduler.syncNow()
                load().join()
            }
            .onFailure { done(apiError(it)) }
        busy = false
    }

    fun restore(kind: String, id: String, label: String, done: (String) -> Unit) =
        act(done, "Wiederhergestellt: $label") { api.restoreFromTrash(kind, id) }

    fun purge(kind: String, id: String, label: String, done: (String) -> Unit) =
        act(done, "Endgültig gelöscht: $label") { api.purgeFromTrash(kind, id) }

    fun empty(done: (String) -> Unit) = act(done, "Papierkorb geleert") { api.emptyTrash() }
}

private sealed interface Purge {
    data object All : Purge
    data class One(val kind: String, val id: String, val label: String) : Purge
}

private val dayFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.systemDefault())

private fun parse(iso: String): Instant? = runCatching { Instant.parse(iso) }.getOrNull()

private fun deletedLine(at: String, by: String?): String {
    val day = parse(at)?.atZone(ZoneId.systemDefault())?.toLocalDate()
    val ago = day?.let { ChronoUnit.DAYS.between(it, LocalDate.now()) }
    val whenText = when {
        ago == null -> ""
        ago <= 0 -> " heute"
        ago == 1L -> " gestern"
        else -> " vor $ago Tagen"
    }
    return "Gelöscht$whenText" + (by?.let { " von $it" } ?: "")
}

private fun purgeLine(iso: String) = parse(iso)?.let { "Wird am ${dayFmt.format(it)} endgültig gelöscht" } ?: ""

private fun path(text: String) = text.replace(" > ", " › ")

@Composable
fun TrashScreen(nav: NavHostController, vm: TrashViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.load() }
    val appVm = LocalAppVm.current
    val catalog = LocalCatalog.current
    val serverUrl = LocalServerUrl.current
    var purging by remember { mutableStateOf<Purge?>(null) }
    val trash = vm.trash
    val total = (trash?.items?.size ?: 0) + (trash?.locations?.size ?: 0)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Lucide.icon(Lucide.BACK), "Zurück", dropUnlessResumed { nav.popBackStack() })
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text("Papierkorb", style = Type.h1, color = Ink.ink)
                if (trash != null) Text(plural(total, "Eintrag", "Einträge") + " · bleibt " + plural(trash.retentionDays, "Tag", "Tage"),
                    style = Type.caption, color = Ink.ink2)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            vm.error?.let { e ->
                item(key = "__error") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(e, style = Type.small, color = Ink.dangerInk,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.dangerBg).padding(14.dp))
                        OutlineButton("Erneut versuchen", { vm.load() }, Modifier.fillMaxWidth(), height = 48.dp)
                    }
                }
            }
            if (trash == null && vm.error == null) item(key = "__loading") {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = Ink.link, strokeWidth = 2.5.dp)
                }
            }
            if (trash == null) return@LazyColumn
            item(key = "__hint") {
                Text("Gelöschte Gegenstände und Orte lassen sich hier wiederherstellen. Nach Ablauf der Frist werden sie samt Fotos endgültig entfernt.",
                    style = Type.small, color = Ink.ink2, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            }
            if (total == 0) item(key = "__empty") {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(36.dp)).background(Ink.chip), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(Lucide.icon(Lucide.TRASH), contentDescription = null, tint = Ink.ink2,
                            modifier = Modifier.size(32.dp))
                    }
                    Text("Der Papierkorb ist leer.", style = Type.small, color = Ink.ink2)
                }
            } else item(key = "__empty_all") {
                OutlineButton("Papierkorb leeren", { purging = Purge.All }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.TRASH), height = 48.dp)
            }
            if (trash.items.isNotEmpty()) item(key = "__items") { SectionTitle("Gegenstände", Modifier.padding(top = 8.dp, start = 4.dp)) }
            items(trash.items, key = { "i:" + it.id }) { e ->
                val label = e.name.ifBlank { "Gegenstand ohne Namen" }
                TrashRow(
                    title = label,
                    lines = listOf(deletedLine(e.deletedAt, e.deletedByName) + (if (e.location.isNotBlank()) " · war in ${path(e.location)}" else ""),
                        purgeLine(e.purgeAt)),
                    leading = {
                        val (tint, ink) = categoryTint(e.category)
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(tint), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.Icon(Lucide.icon(Lucide.PACKAGE, 1.75f), contentDescription = null, tint = ink,
                                modifier = Modifier.size(24.dp))
                            if (e.photoId != null && serverUrl.isNotBlank()) AsyncImage(
                                model = "${serverUrl.trimEnd('/')}/api/photos/${e.photoId}/thumb", contentDescription = null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                            )
                        }
                    },
                    busy = vm.busy,
                    onRestore = { vm.restore("items", e.id, label) { appVm.message(it) } },
                    onPurge = { purging = Purge.One("items", e.id, label) },
                )
            }
            if (trash.locations.isNotEmpty()) item(key = "__locations") { SectionTitle("Orte", Modifier.padding(top = 8.dp, start = 4.dp)) }
            items(trash.locations, key = { "l:" + it.id }) { l ->
                TrashRow(
                    title = l.label,
                    lines = listOf(deletedLine(l.deletedAt, l.deletedByName) + (if (l.parent.isNotBlank()) " · lag in ${path(l.parent)}" else ""),
                        purgeLine(l.purgeAt)),
                    leading = { TypeTile(catalog.type(l.typeId), size = 56.dp, radius = 12.dp) },
                    busy = vm.busy,
                    onRestore = { vm.restore("locations", l.id, l.label) { appVm.message(it) } },
                    onPurge = { purging = Purge.One("locations", l.id, l.label) },
                )
            }
        }
    }

    purging?.let { p ->
        AlertDialog(
            onDismissRequest = { purging = null },
            containerColor = Ink.card,
            title = { Text(if (p is Purge.One) "Endgültig löschen?" else "Papierkorb leeren?", style = Type.h1) },
            text = {
                Text(when (p) {
                    is Purge.One -> "„${p.label}“ wird samt Fotos endgültig gelöscht. Das lässt sich nicht rückgängig machen."
                    Purge.All -> plural(total, "Eintrag wird", "Einträge werden") + " samt Fotos endgültig gelöscht. Das lässt sich nicht rückgängig machen."
                }, style = Type.small)
            },
            confirmButton = {
                TextButton(onClick = {
                    purging = null
                    when (p) {
                        is Purge.One -> vm.purge(p.kind, p.id, p.label) { appVm.message(it) }
                        Purge.All -> vm.empty { appVm.message(it) }
                    }
                }) { Text("Endgültig löschen", color = Ink.dangerInk) }
            },
            dismissButton = { TextButton(onClick = { purging = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun TrashRow(
    title: String,
    lines: List<String>,
    leading: @Composable () -> Unit,
    busy: Boolean,
    onRestore: () -> Unit,
    onPurge: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            leading()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = Type.bodySemi, color = Ink.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                lines.filter { it.isNotBlank() }.forEachIndexed { i, line ->
                    Text(line, style = if (i == 0) Type.small else Type.caption, color = Ink.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TonalButton("Wiederherstellen", { if (!busy) onRestore() }, Modifier.weight(1f), icon = Lucide.icon(Lucide.PUT_BACK), height = 44.dp)
            RoundIconButton(Lucide.icon(Lucide.TRASH), "Endgültig löschen", onPurge, tint = Ink.dangerInk)
        }
    }
}
