package de.techkev.inventa.ui.locations

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import de.techkev.inventa.data.db.LocationWithCount
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.LocationRoute
import de.techkev.inventa.ui.MoveRoute
import de.techkev.inventa.ui.TopBarActions
import de.techkev.inventa.ui.components.EmptyState
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.NumberText
import de.techkev.inventa.ui.components.TypeIcon
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class TreeRow(val loc: LocationWithCount, val depth: Int, val hasChildren: Boolean, val total: Int)

/** Flattens the location tree into visible rows. */
fun flattenTree(all: List<LocationWithCount>, expanded: Set<String>): List<TreeRow> {
    val ids = all.map { it.id }.toSet()
    val children = all.groupBy { if (it.parentId in ids) it.parentId else null }
    val totals = HashMap<String, Int>()
    fun total(l: LocationWithCount, seen: MutableSet<String>): Int {
        if (!seen.add(l.id)) return 0
        return totals.getOrPut(l.id) { l.itemCount + (children[l.id] ?: emptyList()).sumOf { total(it, seen) } }
    }
    val out = ArrayList<TreeRow>()
    fun walk(parent: String?, depth: Int, seen: MutableSet<String>) {
        for (l in children[parent] ?: emptyList()) {
            if (!seen.add(l.id)) continue
            val kids = children[l.id].orEmpty()
            out.add(TreeRow(l, depth, kids.isNotEmpty(), total(l, HashSet())))
            if (l.id in expanded) walk(l.id, depth + 1, seen)
        }
    }
    walk(null, 0, HashSet())
    return out
}

@HiltViewModel
class LocationsViewModel @Inject constructor(repo: InventoryRepository) : ViewModel() {
    val tree = repo.observeTree().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LocationsScreen(nav: NavHostController, vm: LocationsViewModel = hiltViewModel()) {
    val tree by vm.tree.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    var expanded by rememberSaveable { mutableStateOf(setOf<String>()) }
    var showNew by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Orte") }, actions = { TopBarActions(nav) }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showNew = true }) { Icon(Icons.Outlined.Add, contentDescription = "Neuer Ort") }
        },
    ) { padding ->
        val all = tree
        when {
            all == null -> Unit
            all.isEmpty() -> EmptyState("Noch keine Orte. Lege mit + den ersten an, zum Beispiel „Keller“.", Icons.Outlined.Place,
                Modifier.padding(padding))
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 88.dp)) {
                items(flattenTree(all, expanded), key = { it.loc.id }) { row ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .combinedClickable(
                                onClick = { nav.navigate(LocationRoute(row.loc.id)) },
                                onLongClick = { nav.navigate(MoveRoute("location", row.loc.id)) },
                                onLongClickLabel = "Verschieben",
                            )
                            .padding(start = (8 + row.depth * 20).dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (row.hasChildren) {
                            IconButton(onClick = {
                                expanded = if (row.loc.id in expanded) expanded - row.loc.id else expanded + row.loc.id
                            }) {
                                Icon(if (row.loc.id in expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                                    contentDescription = if (row.loc.id in expanded) "Zuklappen" else "Aufklappen")
                            }
                        } else {
                            Spacer(Modifier.width(48.dp))
                        }
                        TypeIcon(catalog.type(row.loc.typeId), 32.dp)
                        NumberText(row.loc.number, 18.sp)
                        Text(row.loc.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge)
                        if (row.total > 0) Text("${row.total}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (showNew) LocationEditDialog(null, defaultParent = null, onDismiss = { showNew = false },
        onCreated = { nav.navigate(LocationRoute(it)) })
}
