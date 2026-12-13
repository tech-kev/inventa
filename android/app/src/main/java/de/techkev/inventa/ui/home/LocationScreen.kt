package de.techkev.inventa.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.HomeRoute
import de.techkev.inventa.ui.ItemRoute
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.LocationRoute
import de.techkev.inventa.ui.MoveRoute
import de.techkev.inventa.ui.components.ContentRow
import de.techkev.inventa.ui.components.EmptyState
import de.techkev.inventa.ui.components.InfoChip
import de.techkev.inventa.ui.components.LocStats
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.PlaceCard
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.RoundIconButton
import de.techkev.inventa.ui.components.SearchRow
import de.techkev.inventa.ui.components.SectionTitle
import de.techkev.inventa.ui.components.TonalButton
import de.techkev.inventa.ui.components.TypeTile
import de.techkev.inventa.ui.components.locationStats
import de.techkev.inventa.ui.components.plural
import de.techkev.inventa.ui.components.shortLabel
import de.techkev.inventa.ui.components.softShadow
import de.techkev.inventa.ui.components.typeInk
import de.techkev.inventa.ui.locations.LabelSheet
import de.techkev.inventa.ui.locations.LocationEditDialog
import de.techkev.inventa.ui.locations.LocationSheet
import de.techkev.inventa.ui.locations.LocationSheetMode
import de.techkev.inventa.ui.openCapture
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import de.techkev.inventa.ui.theme.ts
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LocationViewModel @Inject constructor(handle: SavedStateHandle, private val repo: InventoryRepository) : ViewModel() {
    val id: String = handle.toRoute<LocationRoute>().id
    val search = ScopedSearch(handle, repo, scopeId = id, scope = viewModelScope)
    val location = repo.observeLocation(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val children = repo.observeChildren(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val items = repo.observeItemsIn(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tree = repo.observeTree().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch { repo.markVisited(id) }
    }

    fun delete(done: () -> Unit) = viewModelScope.launch {
        repo.deleteLocation(id)
        done()
    }
}

/** Location level of the Home tab: header card, sub-locations, contents; search limited to the subtree. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun LocationScreen(nav: NavHostController, vm: LocationViewModel = hiltViewModel()) {
    val loc by vm.location.collectAsStateWithLifecycle()
    val children by vm.children.collectAsStateWithLifecycle()
    val items by vm.items.collectAsStateWithLifecycle()
    val tree by vm.tree.collectAsStateWithLifecycle()
    val query by vm.search.query.collectAsStateWithLifecycle()
    val filter by vm.search.filter.collectAsStateWithLifecycle()
    val results by vm.search.results.collectAsStateWithLifecycle()
    val categories by vm.search.categories.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val appVm = LocalAppVm.current
    val launcher = appVm.captureLauncher
    var menu by remember { mutableStateOf(false) }
    var edit by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var newChild by rememberSaveable { mutableStateOf(false) }
    var assignTag by rememberSaveable { mutableStateOf(false) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    var printLabel by rememberSaveable { mutableStateOf(false) }
    val stats = remember(tree) { locationStats(tree) }

    // Deleted elsewhere (sync): leave the level.
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(loc) {
        if (loc != null) seen = true else if (seen) nav.popBackStack()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        val l = loc
        // Top bar: back, breadcrumb, overflow.
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Lucide.icon(Lucide.BACK), "Zurück", dropUnlessResumed { nav.popBackStack() })
            val crumbs = l?.let { catalog.path(it.id).dropLast(1) }.orEmpty()
            val crumbScroll = rememberScrollState()
            LaunchedEffect(crumbs.size) { crumbScroll.scrollTo(crumbScroll.maxValue) }
            Row(Modifier.weight(1f).horizontalScroll(crumbScroll), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Crumb("Home") { nav.popBackStack(HomeRoute, inclusive = false) }
                crumbs.forEach { c ->
                    Text("›", style = Type.small, color = Ink.ink2)
                    Crumb(shortLabel(c)) {
                        if (!nav.popBackStack(LocationRoute(c.id), inclusive = false)) nav.navigate(LocationRoute(c.id))
                    }
                }
            }
            Box {
                RoundIconButton(Lucide.icon(Lucide.MORE, 3f), "Weitere Aktionen", { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Ink.card) {
                    DropdownMenuItem(text = { Text("Bearbeiten", style = Type.body) },
                        leadingIcon = { Icon(Lucide.icon(Lucide.EDIT), null) }, onClick = { menu = false; edit = true })
                    DropdownMenuItem(text = { Text("Verschieben …", style = Type.body) },
                        leadingIcon = { Icon(Lucide.icon(Lucide.MOVE), null) },
                        onClick = { menu = false; nav.navigate(MoveRoute("location", vm.id)) })
                    DropdownMenuItem(text = { Text("Etikett drucken", style = Type.body) },
                        leadingIcon = { Icon(Lucide.icon(Lucide.PRINTER), null) }, onClick = { menu = false; printLabel = true })
                    DropdownMenuItem(text = { Text("Löschen", style = Type.body, color = Ink.dangerInk) },
                        leadingIcon = { Icon(Lucide.icon(Lucide.TRASH), null, tint = Ink.dangerInk) },
                        onClick = { menu = false; confirmDelete = true })
                }
            }
        }
        if (l == null) return@Column
        val label = shortLabel(l)
        SearchRow(query, vm.search::setQuery, "In $label suchen", filter.count, { showFilter = true },
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
            val res = results
            if (res != null) {
                resultItems(res, filter, catalog, onOpen = { nav.navigate(ItemRoute(it.id)) },
                    onMove = { nav.navigate(MoveRoute("item", it.id)) })
                return@LazyColumn
            }
            item(key = "__head") {
                val type = catalog.type(l.typeId)
                val color = typeInk(type)
                val shape = RoundedCornerShape(24.dp)
                Column(
                    Modifier.fillMaxWidth().softShadow(shape).clip(shape).background(Ink.card)
                        .combinedClickable(onClick = {}, onLongClick = { nav.navigate(MoveRoute("location", vm.id)) },
                            onLongClickLabel = "Verschieben")
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TypeTile(type, 56.dp, 16.dp, 28.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (l.number != null) Text(formatNumber(l.number),
                                style = ts(40.sp, FontWeight.W800, lineHeight = 44.sp, letterSpacing = (-1).sp), color = color)
                            Text(l.name.ifBlank { "Ohne Namen" }, style = Type.title, color = Ink.ink)
                        }
                    }
                    if (l.note.isNotBlank()) Text(l.note, style = Type.small, color = Ink.ink2)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoChip(type?.name ?: "Ohne Typ", Ink.chip, Ink.onChip)
                        val tagged = l.nfcUid != null
                        InfoChip(if (tagged) "NFC-Tag zugeordnet" else "Noch kein Tag", if (tagged) Ink.okBg else Ink.warnBg,
                            if (tagged) Ink.okInk else Ink.warnInk, Lucide.icon(Lucide.NFC, 2.25f))
                        InfoChip(plural(items.size, "Gegenstand", "Gegenstände"), Ink.chip, Ink.onChip)
                    }
                    PrimaryButton("Gegenstände erfassen", { nav.openCapture(launcher, l.id) }, Modifier.fillMaxWidth(),
                        icon = Lucide.icon(Lucide.CAMERA), height = 52.dp, shadow = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TonalButton("Unterort", { newChild = true }, Modifier.weight(1f), icon = Lucide.icon(Lucide.PLUS))
                        TonalButton(if (l.nfcUid != null) "Tag ändern" else "Tag zuordnen", { assignTag = true }, Modifier.weight(1f),
                            icon = Lucide.icon(Lucide.NFC))
                    }
                }
            }
            if (children.isNotEmpty()) {
                item(key = "__children_head") { SectionTitle("Unterorte", Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 12.dp)) }
                items(children, key = { it.id }) { c ->
                    PlaceCard(c, stats[c.id] ?: LocStats(), catalog, onClick = { nav.navigate(LocationRoute(c.id)) },
                        onLongClick = { nav.navigate(MoveRoute("location", c.id)) })
                }
            }
            if (items.isNotEmpty()) {
                item(key = "__items_head") { SectionTitle("Inhalt", Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 12.dp)) }
                items(items, key = { it.id }) { item ->
                    ContentRow(item, catalog, onClick = { nav.navigate(ItemRoute(item.id)) },
                        onLongClick = { nav.navigate(MoveRoute("item", item.id)) })
                }
            }
            if (children.isEmpty() && items.isEmpty()) item(key = "__empty") {
                EmptyState("Hier liegt noch nichts. Tippe auf „Gegenstände erfassen“.", Modifier.fillMaxWidth())
            }
        }

        if (edit) LocationEditDialog(l, l.parentId, onDismiss = { edit = false })
        if (printLabel) LabelSheet(l.id, onDismiss = { printLabel = false })
        if (newChild) LocationSheet(LocationSheetMode.child(l.id), onDismiss = { newChild = false },
            onCapture = { nav.openCapture(launcher, it) })
        if (assignTag) LocationSheet(LocationSheetMode.AssignTag(l.id), onDismiss = { assignTag = false },
            onCapture = { nav.openCapture(launcher, it) })
        if (showFilter) FilterSheet(filter, vm.search::setFilter, areas = null, categories = categories,
            resultCount = results?.size ?: (stats[l.id]?.itemsDeep ?: items.size), onDismiss = { showFilter = false })
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Ink.card,
            title = { Text("Ort löschen?", style = Type.h1) },
            text = { Text("Unterorte und Gegenstände wandern eine Ebene nach oben. Der Ort kommt in den Papierkorb.", style = Type.small) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    // Leaving the level happens via the "deleted" check above.
                    vm.delete { appVm.message("$label ist im Papierkorb") }
                }) { Text("Löschen", color = Ink.dangerInk) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun Crumb(label: String, onClick: () -> Unit) {
    Box(Modifier.height(48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center) {
        Text(label, style = Type.smallSemi, color = Ink.link, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
