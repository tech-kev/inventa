package de.techkev.inventa.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.sync.SyncPhase
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.data.sync.SyncStatus
import de.techkev.inventa.ui.ItemRoute
import de.techkev.inventa.ui.LocationRoute
import de.techkev.inventa.ui.MoveRoute
import de.techkev.inventa.ui.ScanRoute
import de.techkev.inventa.ui.TopBarActions
import de.techkev.inventa.ui.components.EmptyState
import de.techkev.inventa.ui.components.ItemRow
import de.techkev.inventa.ui.components.ItemTile
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.LocationLabel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repo: InventoryRepository,
    private val scheduler: SyncScheduler,
    syncStatus: SyncStatus,
) : ViewModel() {
    val query = MutableStateFlow("")
    val recent = repo.observeRecent(24).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val visited = repo.observeRecentlyVisited(8).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val refreshing = syncStatus.state.mapLatest { it.phase == SyncPhase.Running }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // Re-run the search when local data changes (e.g. after a sync).
    val results = combine(query.debounce(120), repo.observeRecent(1)) { q, _ -> q }
        .mapLatest { q -> if (q.isBlank()) null else repo.search(q) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun refresh() = scheduler.syncNow()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(nav: NavHostController, vm: SearchViewModel = hiltViewModel()) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val visited by vm.visited.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val openItem = { item: ItemEntity -> nav.navigate(ItemRoute(item.id)) }
    val moveItem = { item: ItemEntity -> nav.navigate(MoveRoute("item", item.id)) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Inventa") }, actions = { TopBarActions(nav) }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate(ScanRoute) },
                icon = { Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(28.dp)) },
                text = { Text("Scannen", fontSize = 18.sp) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TextField(
                value = query,
                onValueChange = { vm.query.value = it },
                placeholder = { Text("Was suchst du?") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Suche leeren")
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
                val res = results
                if (res != null) {
                    if (res.isEmpty()) {
                        EmptyState("Nichts gefunden. Versuch ein anderes Wort oder einen Teil davon.", Icons.Outlined.Search)
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                            items(res.size, key = { res[it].id }) { i ->
                                ItemRow(res[i], onClick = { openItem(res[i]) }, onLongClick = { moveItem(res[i]) })
                                HorizontalDivider()
                            }
                        }
                    }
                } else if (recent.isEmpty() && visited.isEmpty()) {
                    EmptyState("Noch nichts erfasst. Tippe unten auf „Erfassen“ und fotografiere den ersten Gegenstand.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(110.dp),
                        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (visited.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text("Zuletzt besucht", style = MaterialTheme.typography.titleSmall)
                            }
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    visited.forEach { loc ->
                                        OutlinedCard(Modifier.fillMaxWidth().clickable { nav.navigate(LocationRoute(loc.id)) }) {
                                            Box(Modifier.padding(12.dp)) { LocationLabel(loc, catalog) }
                                        }
                                    }
                                }
                            }
                        }
                        if (recent.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text("Zuletzt hinzugefügt", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                            }
                            items(recent, key = { it.id }) { item ->
                                ItemTile(item, onClick = { openItem(item) }, onLongClick = { moveItem(item) })
                            }
                        }
                    }
                }
            }
        }
    }
}
