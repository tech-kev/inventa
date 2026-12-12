package de.techkev.inventa.ui.home

import androidx.compose.foundation.layout.Arrangement
import de.techkev.inventa.ui.theme.ts
import de.techkev.inventa.ui.components.softShadow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.sync.SyncPhase
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.data.sync.SyncStatus
import de.techkev.inventa.ui.InboxRoute
import de.techkev.inventa.ui.ItemListRoute
import de.techkev.inventa.ui.ItemRoute
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.LocationRoute
import de.techkev.inventa.ui.MoveRoute
import de.techkev.inventa.ui.TopBarActions
import de.techkev.inventa.ui.components.EmptyState
import de.techkev.inventa.ui.components.LinkButton
import de.techkev.inventa.ui.components.LocStats
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.PlaceCard
import de.techkev.inventa.ui.components.SearchRow
import de.techkev.inventa.ui.components.SectionTitle
import de.techkev.inventa.ui.components.locationStats
import de.techkev.inventa.ui.locations.LocationSheet
import de.techkev.inventa.ui.locations.LocationSheetMode
import de.techkev.inventa.ui.openCapture
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    handle: SavedStateHandle,
    repo: InventoryRepository,
    private val scheduler: SyncScheduler,
    syncStatus: SyncStatus,
) : ViewModel() {
    val search = ScopedSearch(handle, repo, scopeId = null, scope = viewModelScope)
    val tree = repo.observeTree().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val itemCount = repo.observeItemChanges().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val refreshing = syncStatus.state.map { it.phase == SyncPhase.Running }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val shortcuts = combine(repo.observeSuggested(), repo.observeUnplaced(), repo.observeCheckedOut()) { a, b, c ->
        Shortcuts(a.size, b.size, c.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Shortcuts())

    fun refresh() = scheduler.syncNow()
}

data class Shortcuts(val inbox: Int = 0, val unplaced: Int = 0, val checkedOut: Int = 0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavHostController, vm: HomeViewModel = hiltViewModel()) {
    val query by vm.search.query.collectAsStateWithLifecycle()
    val filter by vm.search.filter.collectAsStateWithLifecycle()
    val results by vm.search.results.collectAsStateWithLifecycle()
    val categories by vm.search.categories.collectAsStateWithLifecycle()
    val tree by vm.tree.collectAsStateWithLifecycle()
    val itemCount by vm.itemCount.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val shortcuts by vm.shortcuts.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val launcher = LocalAppVm.current.captureLauncher
    var showFilter by rememberSaveable { mutableStateOf(false) }
    var newRoot by rememberSaveable { mutableStateOf(false) }

    val stats = remember(tree) { locationStats(tree.orEmpty()) }
    val roots = remember(tree, catalog) {
        val ids = tree.orEmpty().map { it.id }.toSet()
        tree.orEmpty().filter { it.parentId == null || it.parentId !in ids }.mapNotNull { catalog.locations[it.id] }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Inventa", style = Type.h1, color = Ink.ink, modifier = Modifier.weight(1f))
            TopBarActions(nav)
        }
        SearchRow(query, vm.search::setQuery, "Was suchst du?", filter.count, { showFilter = true },
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
                val res = results
                if (res != null) {
                    resultItems(res, filter, catalog, onOpen = { nav.navigate(ItemRoute(it.id)) },
                        onMove = { nav.navigate(MoveRoute("item", it.id)) })
                } else {
                    item(key = "__shortcuts") {
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ShortcutTile("Inbox", shortcuts.inbox, Lucide.SPARKLES, highlight = shortcuts.inbox > 0, Modifier.weight(1f)) {
                                nav.navigate(InboxRoute)
                            }
                            ShortcutTile("Ohne Ort", shortcuts.unplaced, Lucide.MAP_PIN_OFF, highlight = false, Modifier.weight(1f)) {
                                nav.navigate(ItemListRoute("unplaced"))
                            }
                            ShortcutTile("Entnommen", shortcuts.checkedOut, Lucide.PACKAGE_OPEN, highlight = false, Modifier.weight(1f)) {
                                nav.navigate(ItemListRoute("checked_out"))
                            }
                        }
                    }
                    item(key = "__places_head") {
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("Meine Orte", Modifier.weight(1f))
                            LinkButton("Ort", { newRoot = true }, icon = Lucide.icon(Lucide.PLUS))
                        }
                    }
                    items(roots, key = { it.id }) { loc ->
                        PlaceCard(loc, stats[loc.id] ?: LocStats(), catalog, onClick = { nav.navigate(LocationRoute(loc.id)) },
                            onLongClick = { nav.navigate(MoveRoute("location", loc.id)) })
                    }
                    if (tree != null && roots.isEmpty()) item(key = "__places_empty") {
                        EmptyState("Noch keine Orte. Lege mit „+ Ort“ den ersten an, zum Beispiel „Keller“.", Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    if (showFilter) FilterSheet(
        filter = filter, onChange = vm.search::setFilter, areas = roots, categories = categories,
        resultCount = results?.size ?: itemCount, onDismiss = { showFilter = false },
    )
    if (newRoot) LocationSheet(
        LocationSheetMode.root(), onDismiss = { newRoot = false },
        onCapture = { id -> nav.openCapture(launcher, id) },
    )
}

/** Square-ish card with icon, count and label (Inbox, Ohne Ort, Entnommen). */
@Composable
private fun ShortcutTile(label: String, count: Int, icon: String, highlight: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.softShadow(shape).clip(shape).background(if (highlight) Ink.tonal else Ink.card)
            .clickable(role = Role.Button, onClickLabel = "$label öffnen", onClick = onClick)
            .semantics(mergeDescendants = true) {}.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Lucide.icon(icon), contentDescription = null, tint = if (highlight) Ink.onTonal else Ink.ink2, modifier = Modifier.size(20.dp))
        Text("$count", style = ts(22.sp, FontWeight.W800), color = if (highlight) Ink.onTonal else Ink.ink)
        Text(label, style = Type.captionSemi, color = if (highlight) Ink.onTonal else Ink.ink2, maxLines = 1)
    }
}
