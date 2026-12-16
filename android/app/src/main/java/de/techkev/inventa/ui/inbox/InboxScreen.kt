package de.techkev.inventa.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.api.InboxStats
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.api.ReanalyzeRequest
import de.techkev.inventa.data.api.apiError
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.SuggestionEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.sync.SyncPhase
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.data.sync.SyncStatus
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.PhotoViewerRoute
import de.techkev.inventa.ui.components.CheckBubble
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.ItemThumb
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.OutlineButton
import de.techkev.inventa.ui.components.PhotoImage
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.TonalButton
import de.techkev.inventa.ui.components.plural
import de.techkev.inventa.ui.items.QuantityStepper
import de.techkev.inventa.ui.items.TagEditor
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

data class InboxEntry(val item: ItemEntity, val suggestion: SuggestionEntity?)

/** Fields the user filled in win over the suggestion (same rule as the server's bulk confirm). */
fun merged(item: ItemEntity, s: SuggestionEntity?): ItemEntity = if (s == null) item else item.copy(
    name = item.name.ifBlank { s.name },
    description = item.description.ifBlank { s.description },
    category = item.category.ifBlank { s.category },
    tags = item.tags.ifEmpty { s.tags },
    synonyms = item.synonyms.ifEmpty { s.synonyms },
)

@HiltViewModel
class InboxViewModel @Inject constructor(
    private val repo: InventoryRepository,
    private val api: InventaApi,
    private val scheduler: SyncScheduler,
    syncStatus: SyncStatus,
) : ViewModel() {
    val entries = combine(repo.observeSuggested(), repo.observeLatestSuggestions()) { items, sugg ->
        val byItem = sugg.associateBy { it.itemId }
        items.map { InboxEntry(it, byItem[it.id]) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val refreshing = syncStatus.state.map { it.phase == SyncPhase.Running }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** Online only; null while offline. */
    var stats by mutableStateOf<InboxStats?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    private var polling: Job? = null

    fun loadStats() = viewModelScope.launch {
        stats = runCatching { api.inboxStats() }.getOrNull()
        if (stats?.running == true) pollWhileRunning()
    }

    /** While the server analyses, refresh stats and pull new suggestions every few seconds. */
    private fun pollWhileRunning() {
        if (polling?.isActive == true) return
        polling = viewModelScope.launch {
            repeat(200) {
                delay(3000)
                val s = runCatching { api.inboxStats() }.getOrNull() ?: return@repeat
                stats = s
                scheduler.syncNow()
                if (!s.running) return@launch
            }
        }
    }

    fun refresh() {
        scheduler.syncNow()
        loadStats()
    }

    fun confirm(item: ItemEntity) = viewModelScope.launch { repo.confirm(item) }

    fun confirmAll(list: List<InboxEntry>) = viewModelScope.launch { list.forEach { repo.confirm(merged(it.item, it.suggestion)) } }

    fun analyzeNow(done: (String) -> Unit) = viewModelScope.launch {
        busy = true
        runCatching { api.analyzeNow() }
            .onSuccess {
                done(it.message ?: "Analyse gestartet.")
                if (it.queued > 0) {
                    stats = stats?.copy(running = true)
                    pollWhileRunning()
                } else loadStats()
            }
            .onFailure { done(apiError(it)) }
        busy = false
    }

    fun reanalyze(item: ItemEntity, hint: String, done: (String) -> Unit) = viewModelScope.launch {
        runCatching { api.reanalyze(item.id, ReanalyzeRequest(hint.trim())) }
            .onSuccess {
                scheduler.syncNow()
                done("Wird neu analysiert")
            }
            .onFailure { done(apiError(it)) }
    }
}

internal fun percent(c: Double) = "${(c * 100).toInt()} %"

/** Corrections as a hint for the AI, like the web inbox ("Name: …; Kategorie: …"). */
internal fun hintFor(edited: ItemEntity, s: SuggestionEntity?): String = buildList {
    if (s == null) return@buildList
    if (edited.name.isNotBlank() && edited.name != s.name) add("Name: ${edited.name}")
    if (edited.category.isNotBlank() && edited.category != s.category) add("Kategorie: ${edited.category}")
    if (edited.description.isNotBlank() && edited.description != s.description) add("Beschreibung: ${edited.description}")
}.joinToString("; ")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(nav: NavHostController, vm: InboxViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.loadStats() }
    val entries by vm.entries.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val appVm = LocalAppVm.current
    var reviewId by rememberSaveable { mutableStateOf<String?>(null) }
    val stats = vm.stats
    val threshold = stats?.confirmThreshold ?: 0.85
    val list = entries.orEmpty()
    val high = list.filter { (it.suggestion?.confidence ?: 0.0) >= threshold }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Inbox", style = Type.h1, color = Ink.ink)
                Text(if (list.isEmpty()) "Keine offenen Vorschläge" else plural(list.size, "Vorschlag", "Vorschläge") + " zum Prüfen",
                    style = Type.caption, color = Ink.ink2)
            }
        }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (stats?.paused == true) item(key = "__paused") {
                    Text(stats.pauseReason ?: "Die KI-Analyse ist pausiert.", style = Type.small, color = Ink.dangerInk,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.dangerBg).padding(14.dp))
                }
                if (stats != null && !stats.paused && (stats.analyzable > 0 || stats.running)) item(key = "__analyze") {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (stats.running) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CircularProgressIndicator(Modifier.size(22.dp), color = Ink.link, strokeWidth = 2.5.dp)
                                Column(Modifier.weight(1f)) {
                                    Text("Analyse läuft …", style = Type.bodySemi, color = Ink.ink)
                                    Text(if (stats.analyzable > 0) plural(stats.analyzable, "Gegenstand", "Gegenstände") + " noch offen. " +
                                        "Die Vorschläge erscheinen hier nach und nach." else "Gleich fertig.",
                                        style = Type.small, color = Ink.ink2)
                                }
                            }
                        } else {
                            Text(plural(stats.analyzable, "Gegenstand wartet", "Gegenstände warten") + " auf die Analyse." +
                                if (stats.trigger == "manual") " Sie startet nur auf Knopfdruck." else " Sie startet automatisch.",
                                style = Type.small, color = Ink.ink)
                            val cost = stats.estimatedCostUsd?.let { ", ca. " + String.format(Locale.GERMANY, "%.4f $", it) } ?: ""
                            PrimaryButton(if (vm.busy) "Wird gestartet …" else "Jetzt analysieren (${stats.analyzable}$cost)",
                                { if (!vm.busy) vm.analyzeNow { appVm.message(it) } }, Modifier.fillMaxWidth(),
                                icon = Lucide.icon(Lucide.SPARKLES), height = 48.dp, enabled = !vm.busy)
                        }
                    }
                }
                if (stats != null && stats.batchActiveItems > 0) item(key = "__batch") {
                    Text(plural(stats.batchActiveItems, "Gegenstand wird", "Gegenstände werden") + " gerade im Batch-Modus analysiert.",
                        style = Type.small, color = Ink.ink2, modifier = Modifier.padding(horizontal = 4.dp))
                }
                if (high.isNotEmpty()) item(key = "__high") {
                    TonalButton("Alle mit hoher Sicherheit bestätigen (${high.size})", {
                        vm.confirmAll(high)
                        appVm.message(plural(high.size, "Vorschlag", "Vorschläge") + " bestätigt")
                    }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.CHECK))
                }
                if (entries != null && list.isEmpty()) item(key = "__empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CheckBubble(72.dp, 36.dp, 10.dp)
                        Text("Alles erledigt", style = Type.title, color = Ink.ink)
                        Text("Neue Vorschläge erscheinen hier, sobald die KI deine Fotos analysiert hat.", style = Type.small, color = Ink.ink2)
                    }
                }
                items(list, key = { it.item.id }) { e ->
                    val s = e.suggestion
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card)
                            .clickable(role = Role.Button) { reviewId = e.item.id }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ItemThumb(e.item, catalog, 64.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(merged(e.item, s).name.ifBlank { "Ohne Namen" }, style = Type.bodySemi, color = Ink.ink,
                                fontStyle = FontStyle.Italic, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(merged(e.item, s).category.ifBlank { null }, catalog.pathLabel(e.item.locationId)).joinToString(" · "),
                                style = Type.caption, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (s != null) {
                            val ok = s.confidence >= threshold
                            Box(Modifier.height(26.dp).clip(RoundedCornerShape(13.dp)).background(if (ok) Ink.okBg else Ink.warnBg)
                                .padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                Text(percent(s.confidence), style = Type.captionSemi, color = if (ok) Ink.okInk else Ink.warnInk)
                            }
                        }
                    }
                }
            }
        }
    }

    val current = list.firstOrNull { it.item.id == reviewId }
    if (current != null) {
        ReviewSheet(
            entry = current,
            threshold = threshold,
            onDismiss = { reviewId = null },
            onOpenPhoto = { nav.navigate(PhotoViewerRoute(current.item.id)) { launchSingleTop = true } },
            onConfirm = { edited ->
                vm.confirm(edited)
                appVm.message("Bestätigt: ${edited.name.ifBlank { "Gegenstand" }}")
                // Straight on to the next suggestion.
                reviewId = list.getOrNull(list.indexOf(current) + 1)?.item?.id
            },
            onReanalyze = { edited ->
                vm.reanalyze(current.item, hintFor(edited, current.suggestion)) { appVm.message(it) }
                reviewId = null
            },
        )
    } else if (reviewId != null && entries != null) {
        LaunchedEffect(reviewId) { reviewId = null }
    }
}

/** Check a suggestion: edit, confirm or analyse again. Used by the inbox and the item screen. */
@Composable
internal fun ReviewSheet(
    entry: InboxEntry,
    threshold: Double,
    onDismiss: () -> Unit,
    onOpenPhoto: () -> Unit,
    onConfirm: (ItemEntity) -> Unit,
    onReanalyze: (ItemEntity) -> Unit,
) {
    val catalog = LocalCatalog.current
    // Saveable: opening the photo viewer disposes this screen; the edits must survive coming back.
    val base = merged(entry.item, entry.suggestion)
    val editsSaver = remember(entry.item.id) {
        listSaver<ItemEntity, Any>(
            save = { listOf(it.name, it.category, it.quantity, ArrayList(it.tags), it.description) },
            restore = {
                @Suppress("UNCHECKED_CAST")
                base.copy(name = it[0] as String, category = it[1] as String, quantity = it[2] as Int,
                    tags = (it[3] as List<String>).toList(), description = it[4] as String)
            },
        )
    }
    var item by rememberSaveable(entry.item.id, stateSaver = editsSaver) { mutableStateOf(base) }
    InventaSheet(onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("KI-Vorschlag prüfen", style = Type.h1, color = Ink.ink, modifier = Modifier.weight(1f))
                entry.suggestion?.let { s ->
                    Text("${percent(s.confidence)} sicher", style = Type.captionSemi, color = if (s.confidence >= threshold) Ink.okInk else Ink.warnInk)
                }
            }
            Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(20.dp))) {
                PhotoImage(catalog.mainPhoto(entry.item.id), "Foto, tippen für Vollbild",
                    Modifier.fillMaxSize().clickable(role = Role.Image, onClickLabel = "Vollbild", onClick = onOpenPhoto),
                    preferOriginal = true, contentScale = ContentScale.Crop, category = item.category, placeholderIconSize = 72.dp)
                Icon(Lucide.icon(Lucide.SEARCH), contentDescription = null, tint = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(18.dp))
            }
            if (entry.item.userNote.isNotBlank()) Text("Deine Notiz: ${entry.item.userNote}", style = Type.small, color = Ink.ink2)
            Text(catalog.pathLabel(entry.item.locationId), style = Type.captionSemi, color = Ink.ink2)
            OutlinedTextField(item.name, { item = item.copy(name = it) }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(item.category, { item = item.copy(category = it) }, label = { Text("Kategorie") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Menge", style = Type.bodySemi, modifier = Modifier.weight(1f))
                QuantityStepper(item.quantity) { item = item.copy(quantity = it) }
            }
            TagEditor(item.tags, { item = item.copy(tags = it) })
            OutlinedTextField(item.description, { item = item.copy(description = it) }, label = { Text("Beschreibung") },
                modifier = Modifier.fillMaxWidth(), minLines = 2)
            PrimaryButton("Bestätigen", { onConfirm(item) }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.CHECK))
            OutlineButton("Neu analysieren", { onReanalyze(item) }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.SCAN_SEARCH))
        }
    }
}
