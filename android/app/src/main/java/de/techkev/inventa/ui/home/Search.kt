package de.techkev.inventa.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.repo.CatalogSnapshot
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.repo.SearchFilter
import de.techkev.inventa.data.repo.StatusFilter
import de.techkev.inventa.data.repo.TimeFilter
import de.techkev.inventa.ui.components.EmptyState
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.LinkButton
import de.techkev.inventa.ui.components.Overline
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.ResultRow
import de.techkev.inventa.ui.components.SelectChip
import de.techkev.inventa.ui.components.plural
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

/**
 * Search term and filters for one scope (Home or one location). Kept in the
 * SavedStateHandle of the screen, i.e. per scope and not persisted beyond it.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class ScopedSearch(
    private val handle: SavedStateHandle,
    repo: InventoryRepository,
    scopeId: String?,
    scope: CoroutineScope,
) {
    val query: StateFlow<String> = handle.getStateFlow(KEY_QUERY, "")
    val filter: StateFlow<SearchFilter> = handle.getStateFlow(KEY_FILTER, "").map { SearchFilter.decode(it) }
        .stateIn(scope, SharingStarted.Eagerly, SearchFilter.decode(handle[KEY_FILTER]))
    val categories = repo.observeCategories().stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** null = nothing to search (no term, no filter): the screen shows its normal content. */
    val results: StateFlow<List<ItemEntity>?> =
        combine(query.debounce(120), filter, repo.observeItemChanges(), repo.observeAllLocations()) { q, f, _, _ -> q to f }
            .mapLatest { (q, f) -> if (q.isBlank() && f.isEmpty) null else repo.search(q, f, scopeId, limit = 500) }
            .stateIn(scope, SharingStarted.WhileSubscribed(5000), null)

    fun setQuery(value: String) {
        handle[KEY_QUERY] = value
    }

    fun setFilter(value: SearchFilter) {
        handle[KEY_FILTER] = value.encode()
    }

    private companion object {
        const val KEY_QUERY = "search_query"
        const val KEY_FILTER = "search_filter"
    }
}

/** "Filter: Keller, Elektro, Bestätigt, 7 Tage" */
fun filterSummary(filter: SearchFilter, catalog: CatalogSnapshot): String {
    val names = filter.areas.mapNotNull { catalog.locations[it]?.name } + filter.categories.sorted() +
        listOfNotNull(
            when (filter.status) {
                StatusFilter.Confirmed -> "Bestätigt"
                StatusFilter.Open -> "KI offen"
                StatusFilter.All -> null
            },
            filter.time.days?.let { "$it Tage" },
        )
    return if (names.isEmpty()) "" else "Filter: " + names.joinToString(", ")
}

/** "N Treffer" + filter summary + hit list (or the empty hint). */
fun LazyListScope.resultItems(
    results: List<ItemEntity>,
    filter: SearchFilter,
    catalog: CatalogSnapshot,
    onOpen: (ItemEntity) -> Unit,
    onMove: (ItemEntity) -> Unit,
) {
    item(key = "__results_head") {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(plural(results.size, "Treffer", "Treffer"), style = Type.h2, color = Ink.ink)
            Text(filterSummary(filter, catalog), style = Type.small, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
        }
    }
    items(results, key = { it.id }) { item -> ResultRow(item, catalog, { onOpen(item) }, { onMove(item) }) }
    if (results.isEmpty()) item(key = "__results_empty") {
        EmptyState("Nichts gefunden. Versuch einen Teil des Wortes oder lockere die Filter.", Modifier.fillMaxWidth())
    }
}

/**
 * Filter sheet. Changes apply immediately (the list behind updates); the
 * button shows the live count and closes the sheet. `areas` = null hides "Bereich".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(
    filter: SearchFilter,
    onChange: (SearchFilter) -> Unit,
    areas: List<LocationEntity>?,
    categories: List<String>,
    resultCount: Int,
    onDismiss: () -> Unit,
) {
    InventaSheet(onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filter", style = Type.h1, color = Ink.ink, modifier = Modifier.weight(1f))
                LinkButton("Zurücksetzen", { onChange(SearchFilter()) }, height = 48.dp)
            }
            if (!areas.isNullOrEmpty()) Group("Bereich") {
                areas.forEach { a ->
                    SelectChip(a.name.ifBlank { "Ohne Namen" }, a.id in filter.areas) {
                        onChange(filter.copy(areas = filter.areas.toggle(a.id)))
                    }
                }
            }
            if (categories.isNotEmpty()) Group("Kategorie") {
                categories.forEach { c ->
                    SelectChip(c, c in filter.categories) { onChange(filter.copy(categories = filter.categories.toggle(c))) }
                }
            }
            Group("Status") {
                listOf(StatusFilter.All to "Alle", StatusFilter.Confirmed to "Bestätigt", StatusFilter.Open to "KI-Vorschlag offen").forEach { (s, label) ->
                    SelectChip(label, filter.status == s) { onChange(filter.copy(status = s)) }
                }
            }
            Group("Erfasst") {
                listOf(TimeFilter.Any to "Jederzeit", TimeFilter.Week to "Letzte 7 Tage", TimeFilter.Month to "Letzte 30 Tage").forEach { (t, label) ->
                    SelectChip(label, filter.time == t) { onChange(filter.copy(time = t)) }
                }
            }
            PrimaryButton(plural(resultCount, "Gegenstand", "Gegenstände") + " anzeigen", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(title: String, chips: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Overline(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
    }
}

private fun <T> Set<T>.toggle(v: T): Set<T> = if (v in this) this - v else this + v
