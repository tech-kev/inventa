package de.techkev.inventa.ui.locations

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.db.LocationWithCount
import de.techkev.inventa.data.repo.CatalogSnapshot
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.SearchRow
import de.techkev.inventa.ui.components.TypeTile
import de.techkev.inventa.ui.components.shortPath
import de.techkev.inventa.ui.components.typeInk
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import de.techkev.inventa.ui.theme.ts
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class TreeRow(val loc: LocationWithCount, val depth: Int)

/** The whole location tree, depth-first, fully expanded. */
fun flattenTree(all: List<LocationWithCount>): List<TreeRow> {
    val ids = all.map { it.id }.toSet()
    val children = all.groupBy { if (it.parentId in ids) it.parentId else null }
    val out = ArrayList<TreeRow>()
    val seen = HashSet<String>()
    fun walk(parent: String?, depth: Int) {
        for (l in children[parent].orEmpty()) {
            if (!seen.add(l.id)) continue
            out.add(TreeRow(l, depth))
            walk(l.id, depth + 1)
        }
    }
    walk(null, 0)
    return out
}

/** Rows matching `query` by name or number ("12", "#012"); the full tree when blank. */
fun filterTree(rows: List<TreeRow>, query: String): List<TreeRow> {
    val q = query.trim().removePrefix("#")
    if (q.isBlank()) return rows
    val num = q.toIntOrNull()
    return rows.filter { r ->
        r.loc.name.contains(q, ignoreCase = true) || (num != null && r.loc.number == num) ||
            formatNumber(r.loc.number).contains(q)
    }.map { it.copy(depth = 0) }
}

@HiltViewModel
class LocationTreeViewModel @Inject constructor(repo: InventoryRepository) : ViewModel() {
    val tree = repo.observeTree().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

/** Tree rows for a LazyColumn (picker sheet, move screen). */
fun LazyListScope.locationRows(
    rows: List<TreeRow>,
    catalog: CatalogSnapshot,
    searching: Boolean,
    background: Color = Color.Transparent,
    onPick: (String) -> Unit,
) {
    items(rows, key = { it.loc.id }) { row ->
        val type = catalog.type(row.loc.typeId)
        Row(
            Modifier.fillMaxWidth().background(background).heightIn(min = 56.dp).clickable(role = Role.Button) { onPick(row.loc.id) }
                .padding(start = (16 + row.depth * 20).dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TypeTile(type, 36.dp, 10.dp, 20.dp)
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (row.loc.number != null) Text(formatNumber(row.loc.number), style = ts(16.sp, FontWeight.W800), color = typeInk(type))
                    Text(row.loc.name, style = Type.body, color = Ink.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (searching && row.loc.parentId != null) {
                    Text(catalog.shortPath(row.loc.parentId), style = Type.caption, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** "Oberste Ebene" as a pickable row. */
fun LazyListScope.topLevelRow(background: Color = Color.Transparent, onPick: () -> Unit) {
    item(key = "__top") {
        Row(
            Modifier.fillMaxWidth().background(background).heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onPick).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Ink.chip), contentAlignment = Alignment.Center) {
                Icon(Lucide.icon(Lucide.HOME), contentDescription = null, tint = Ink.ink3, modifier = Modifier.size(20.dp))
            }
            Text("Oberste Ebene", style = Type.bodySemi, color = Ink.ink)
        }
    }
}

/** "Ort aus Liste wählen": searchable tree in a bottom sheet. `onPick(null)` = top level. */
@Composable
fun LocationPickerSheet(
    title: String,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
    allowTopLevel: Boolean = false,
    excluded: Set<String> = emptySet(),
    vm: LocationTreeViewModel = hiltViewModel(),
) {
    val tree by vm.tree.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    var query by remember { mutableStateOf("") }
    InventaSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().background(Ink.card).navigationBarsPadding()) {
            Text(title, style = Type.h1, color = Ink.ink, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp))
            SearchRow(query, { query = it }, "Ort suchen", filterCount = 0, onFilter = {}, showFilter = false,
                modifier = Modifier.padding(horizontal = 16.dp), fieldColor = Ink.field)
            val rows = remember(tree, query, excluded) { filterTree(flattenTree(tree), query).filter { it.loc.id !in excluded } }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                if (allowTopLevel && query.isBlank()) topLevelRow { onPick(null) }
                locationRows(rows, catalog, searching = query.isNotBlank()) { onPick(it) }
                if (rows.isEmpty()) item {
                    Text(if (tree.isEmpty()) "Noch keine Orte." else "Kein Ort gefunden.", style = Type.small, color = Ink.ink2,
                        modifier = Modifier.padding(24.dp))
                }
            }
        }
    }
}
