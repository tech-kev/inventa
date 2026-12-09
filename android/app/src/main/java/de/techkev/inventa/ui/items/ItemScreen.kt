package de.techkev.inventa.ui.items

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.api.HistoryEntry
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.LocationRoute
import de.techkev.inventa.ui.MoveRoute
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.PhotoImage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ItemViewModel @Inject constructor(private val repo: InventoryRepository, private val api: InventaApi) : ViewModel() {
    private val id = MutableStateFlow("")
    val item = id.flatMapLatest { repo.observeItem(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val photos = id.flatMapLatest { repo.observePhotos(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var history by mutableStateOf<List<HistoryEntry>?>(null)
        private set
    var historyError by mutableStateOf<String?>(null)
        private set

    fun load(itemId: String) { id.value = itemId }

    fun save(item: ItemEntity) = viewModelScope.launch { repo.updateItem(item) }

    fun delete(done: () -> Unit) = viewModelScope.launch {
        repo.deleteItem(id.value)
        done()
    }

    fun loadHistory() = viewModelScope.launch {
        historyError = null
        history = runCatching { api.itemHistory(id.value) }.onFailure { historyError = "Der Verlauf ist nur mit Verbindung zum Server verfügbar." }
            .getOrNull()
    }
}

private val timeFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemScreen(nav: NavHostController, id: String, vm: ItemViewModel = hiltViewModel()) {
    LaunchedEffect(id) { vm.load(id) }
    val item by vm.item.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    var edit by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = {},
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") } },
            actions = { IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.DeleteOutline, "Löschen") } },
        )
    }) { padding ->
        val it = item ?: return@Scaffold
        val title = catalog.title(it)
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            if (photos.isNotEmpty()) {
                val pager = rememberPagerState { photos.size }
                Box {
                    HorizontalPager(pager, modifier = Modifier.fillMaxWidth().aspectRatio(1f)) { page ->
                        PhotoImage(photos[page], "$title, Foto ${page + 1} von ${photos.size}", Modifier.fillMaxSize(),
                            preferOriginal = true, contentScale = ContentScale.Fit)
                    }
                    if (photos.size > 1) Text("${pager.currentPage + 1}/${photos.size}", modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                        style = MaterialTheme.typography.labelLarge)
                }
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontStyle = if (it.name.isBlank()) FontStyle.Italic else FontStyle.Normal)
                if (it.name.isBlank() && catalog.suggestion(it.id) != null) {
                    Text("KI-Vorschlag, noch nicht bestätigt", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Menge: ${it.quantity}")
                    if (it.category.isNotBlank()) Text(it.category, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    catalog.pathLabel(it.locationId),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(enabled = it.locationId != null) { it.locationId?.let { l -> nav.navigate(LocationRoute(l)) } }
                        .padding(vertical = 6.dp),
                )
                if (it.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    it.tags.forEach { t -> SuggestionChip(onClick = {}, label = { Text(t) }) }
                }
                if (it.description.isNotBlank()) Text(it.description)
                if (it.userNote.isNotBlank()) Text("Notiz: ${it.userNote}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    FilledTonalButton(onClick = { nav.navigate(MoveRoute("item", it.id)) }, modifier = Modifier.weight(1f).height(52.dp)) {
                        Icon(Icons.Outlined.DriveFileMove, null); Text("  Verschieben")
                    }
                    FilledTonalButton(onClick = { edit = true }, modifier = Modifier.weight(1f).height(52.dp)) {
                        Icon(Icons.Outlined.Edit, null); Text("  Bearbeiten")
                    }
                }
                AssistChip(onClick = { showHistory = true; vm.loadHistory() }, label = { Text("Verlauf") },
                    leadingIcon = { Icon(Icons.Outlined.History, null) })
            }
        }
        if (edit) ItemEditSheet(it, "Bearbeiten", "Speichern", onDismiss = { edit = false }) { updated ->
            vm.save(updated)
            edit = false
        }
        if (showHistory) ModalBottomSheet(onDismissRequest = { showHistory = false }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Verlauf", style = MaterialTheme.typography.titleLarge)
                vm.historyError?.let { e -> Text(e, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                vm.history?.forEach { h ->
                    Column {
                        Text(h.summary.ifBlank { h.action })
                        Text("${h.user ?: "System"} · ${runCatching { timeFmt.format(Instant.parse(h.createdAt)) }.getOrDefault(h.createdAt)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text("", modifier = Modifier.padding(bottom = 24.dp))
            }
        }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Gegenstand löschen?") },
            text = { Text("„$title“ wird mit allen Fotos gelöscht.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete { nav.popBackStack() } }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
}
