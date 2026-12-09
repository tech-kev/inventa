package de.techkev.inventa.ui.locations

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.CaptureRoute
import de.techkev.inventa.ui.ItemRoute
import de.techkev.inventa.ui.LocationRoute
import de.techkev.inventa.ui.MoveRoute
import de.techkev.inventa.ui.TopBarActions
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.LocationLabel
import de.techkev.inventa.ui.components.NumberText
import de.techkev.inventa.ui.components.ItemTile
import de.techkev.inventa.ui.components.TypeIcon
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LocationViewModel @Inject constructor(private val repo: InventoryRepository) : ViewModel() {
    private val id = MutableStateFlow("")
    val location = id.flatMapLatest { repo.observeLocation(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val children = id.flatMapLatest { repo.observeChildren(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val items = id.flatMapLatest { repo.observeItemsIn(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun load(locationId: String) {
        id.value = locationId
        viewModelScope.launch { repo.markVisited(locationId) }
    }

    fun delete(done: () -> Unit) = viewModelScope.launch {
        repo.deleteLocation(id.value)
        done()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun LocationScreen(nav: NavHostController, id: String, vm: LocationViewModel = hiltViewModel()) {
    LaunchedEffect(id) { vm.load(id) }
    val loc by vm.location.collectAsStateWithLifecycle()
    val children by vm.children.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var writeTag by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var newChild by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = {},
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") } },
            actions = {
                TopBarActions(nav)
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Weitere Aktionen") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Unterort anlegen") }, onClick = { menu = false; newChild = true })
                    DropdownMenuItem(text = { Text("Verschieben nach …") }, leadingIcon = { Icon(Icons.Outlined.DriveFileMove, null) },
                        onClick = { menu = false; nav.navigate(MoveRoute("location", id)) })
                    DropdownMenuItem(text = { Text("Löschen") }, leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                        onClick = { menu = false; confirmDelete = true })
                }
            },
        )
    }) { padding ->
        val l = loc ?: return@Scaffold
        val type = catalog.type(l.typeId)
        val path = catalog.path(l.id)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (path.size > 1) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            path.dropLast(1).forEach { p ->
                                Text("${p.name.ifBlank { "#" + (p.number ?: "") }} ›", color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { nav.navigate(LocationRoute(p.id)) }.padding(vertical = 4.dp))
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.combinedClickable(onClick = {}, onLongClick = { nav.navigate(MoveRoute("location", id)) })) {
                        TypeIcon(type, 56.dp)
                        Column {
                            NumberText(l.number, 44.sp)
                            Text(type?.name ?: "Ohne Typ", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(l.name.ifBlank { "Ohne Namen" }, style = MaterialTheme.typography.headlineMedium)
                    if (l.note.isNotBlank()) Text(l.note, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "${items.size} Gegenstände" + if (l.nfcUid != null) " · NFC-Tag zugeordnet" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { nav.navigate(CaptureRoute(l.id)) }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                        Icon(Icons.Outlined.AddAPhoto, null)
                        Text("  Gegenstände hinzufügen", fontSize = 17.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { writeTag = true }, modifier = Modifier.weight(1f).height(52.dp)) {
                            Icon(Icons.Outlined.Nfc, null); Text("  Tag beschreiben")
                        }
                        FilledTonalButton(onClick = { edit = true }, modifier = Modifier.weight(1f).height(52.dp)) {
                            Icon(Icons.Outlined.Edit, null); Text("  Bearbeiten")
                        }
                    }
                    if (children.isNotEmpty()) {
                        Text("Unterorte", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                        children.forEach { c ->
                            OutlinedCard(Modifier.fillMaxWidth().combinedClickable(
                                onClick = { nav.navigate(LocationRoute(c.id)) },
                                onLongClick = { nav.navigate(MoveRoute("location", c.id)) },
                            )) {
                                Row(Modifier.padding(12.dp)) { LocationLabel(c, catalog) }
                            }
                        }
                    }
                    Text(if (items.isEmpty()) "Hier liegt noch nichts. Tippe auf „Gegenstände hinzufügen“." else "Gegenstände",
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            items(items, key = { it.id }) { item ->
                ItemTile(item, onClick = { nav.navigate(ItemRoute(item.id)) },
                    onLongClick = { nav.navigate(MoveRoute("item", item.id)) })
            }
        }
        if (edit) LocationEditDialog(l, l.parentId, onDismiss = { edit = false })
        if (newChild) LocationEditDialog(null, l.id, onDismiss = { newChild = false }, onCreated = { nav.navigate(LocationRoute(it)) })
        if (writeTag) WriteTagSheet(l, onDismiss = { writeTag = false })
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Ort löschen?") },
            text = { Text("Unterorte und Gegenstände wandern eine Ebene nach oben.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete { nav.popBackStack() } }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
}
