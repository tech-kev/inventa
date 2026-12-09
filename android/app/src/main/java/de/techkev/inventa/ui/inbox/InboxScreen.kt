package de.techkev.inventa.ui.inbox

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.api.InboxStats
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.SuggestionEntity
import de.techkev.inventa.data.repo.CatalogSnapshot
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.ui.LocalSnackbar
import de.techkev.inventa.ui.TopBarActions
import de.techkev.inventa.ui.components.EmptyState
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.PhotoImage
import de.techkev.inventa.ui.items.ItemEditSheet
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/** The suggestion is applied on confirm; fields the user already filled in win. */
fun applySuggestion(item: ItemEntity, s: SuggestionEntity?): ItemEntity {
    if (s == null) return item
    return item.copy(
        name = item.name.ifBlank { s.name },
        description = item.description.ifBlank { s.description },
        category = item.category.ifBlank { s.category },
        tags = item.tags.ifEmpty { s.tags },
        synonyms = item.synonyms.ifEmpty { s.synonyms },
    )
}

@HiltViewModel
class InboxViewModel @Inject constructor(
    private val repo: InventoryRepository,
    private val api: InventaApi,
    private val scheduler: SyncScheduler,
) : ViewModel() {
    val items = repo.observeSuggested().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val aiPending = repo.observeAiPendingCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    var stats by mutableStateOf<InboxStats?>(null)
        private set

    fun loadStats() = viewModelScope.launch { stats = runCatching { api.inboxStats() }.getOrNull() }

    fun confirm(item: ItemEntity, catalog: CatalogSnapshot) = viewModelScope.launch {
        repo.confirm(applySuggestion(item, catalog.suggestion(item.id)))
    }

    fun save(item: ItemEntity) = viewModelScope.launch { repo.confirm(item) }

    fun confirmConfident(items: List<ItemEntity>, catalog: CatalogSnapshot, threshold: Double) = viewModelScope.launch {
        items.filter { (catalog.suggestion(it.id)?.confidence ?: 0.0) >= threshold }
            .forEach { repo.confirm(applySuggestion(it, catalog.suggestion(it.id))) }
    }

    fun analyzeNow(done: (String) -> Unit) = viewModelScope.launch {
        val res = runCatching { api.analyzeNow() }
        done(res.getOrNull()?.message ?: if (res.isSuccess) "Analyse gestartet" else "Nur mit Verbindung zum Server möglich.")
        loadStats()
        scheduler.syncNow()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(nav: NavHostController, vm: InboxViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    val aiPending by vm.aiPending.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val snackbar = LocalSnackbar.current
    var editing by remember { mutableStateOf<ItemEntity?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(Unit) { vm.loadStats() }
    val stats = vm.stats
    val threshold = stats?.confirmThreshold ?: 0.85

    Scaffold(topBar = { TopAppBar(title = { Text("Inbox") }, actions = { TopBarActions(nav) }) }) { padding ->
        val list = items ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (stats?.paused == true) item {
                Card { Text(stats.pauseReason ?: "Die KI-Analyse ist pausiert.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            }
            if (stats?.trigger == "manual" && stats.pending > 0) item {
                Button(onClick = { vm.analyzeNow { scope.launch { snackbar.showSnackbar(it) } } }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Icon(Icons.Outlined.AutoAwesome, null)
                    Text("  Jetzt analysieren (${stats.pending}" +
                        (stats.estimatedCostUsd?.let { ", ca. " + String.format(Locale.GERMANY, "%.3f $", it) } ?: "") + ")")
                }
            } else if (aiPending > 0) item {
                Text("$aiPending ${if (aiPending == 1) "Gegenstand wartet" else "Gegenstände warten"} auf die KI-Analyse.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val confident = list.count { (catalog.suggestion(it.id)?.confidence ?: 0.0) >= threshold }
            if (confident > 0) item {
                FilledTonalButton(onClick = { vm.confirmConfident(list, catalog, threshold) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Outlined.DoneAll, null)
                    Text("  Alle mit hoher Sicherheit bestätigen ($confident)")
                }
            }
            if (list.isEmpty()) item {
                EmptyState("Keine offenen Vorschläge. Neue Fotos landen nach der KI-Analyse hier.", Icons.Outlined.Inbox)
            }
            items(list, key = { it.id }) { item ->
                SwipeCard(item, catalog, onConfirm = { vm.confirm(item, catalog) }, onEdit = {
                    editing = applySuggestion(item, catalog.suggestion(item.id))
                })
            }
        }
    }
    editing?.let { item ->
        ItemEditSheet(item, "Vorschlag prüfen", "Bestätigen", onDismiss = { editing = null }) {
            vm.save(it)
            editing = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun SwipeCard(item: ItemEntity, catalog: CatalogSnapshot, onConfirm: () -> Unit, onEdit: () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    val s = catalog.suggestion(item.id)
    SwipeToDismissBox(
        state = state,
        enableDismissFromEndToStart = false,
        onDismiss = { value -> if (value == SwipeToDismissBoxValue.StartToEnd) onConfirm() },
        backgroundContent = {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(24.dp),
                contentAlignment = Alignment.CenterStart) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Check, null)
                    Text("  Bestätigen")
                }
            }
        },
    ) {
        Card(Modifier.fillMaxWidth().clickable(onClickLabel = "Bearbeiten", onClick = onEdit)) {
            PhotoImage(catalog.mainPhoto(item.id), contentDescription = s?.name ?: "Foto",
                modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f))
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.userNote.isNotBlank()) Text(item.userNote, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium)
                Text(s?.name?.ifBlank { null } ?: catalog.title(item), style = MaterialTheme.typography.titleLarge)
                if (s != null && s.category.isNotBlank()) Text(s.category, color = MaterialTheme.colorScheme.primary)
                if (s != null && s.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.tags.take(8).forEach { SuggestionChip(onClick = onEdit, label = { Text(it) }) }
                }
                Row {
                    Text(catalog.pathLabel(item.locationId), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    if (s != null) Text("${(s.confidence * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
