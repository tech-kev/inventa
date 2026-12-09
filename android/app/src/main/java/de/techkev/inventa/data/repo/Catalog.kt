package de.techkev.inventa.data.repo

import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.db.LocationTypeEntity
import de.techkev.inventa.data.db.PhotoEntity
import de.techkev.inventa.data.db.SuggestionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory lookup tables for display (paths, types, main photos, suggestions).
 * A household inventory is small enough to keep these in RAM.
 */
data class CatalogSnapshot(
    val locations: Map<String, LocationEntity> = emptyMap(),
    val types: Map<String, LocationTypeEntity> = emptyMap(),
    val photosByItem: Map<String, List<PhotoEntity>> = emptyMap(),
    val suggestions: Map<String, SuggestionEntity> = emptyMap(),
) {
    fun type(typeId: String?) = typeId?.let { types[it] }
    fun mainPhoto(itemId: String) = photosByItem[itemId]?.firstOrNull()
    fun suggestion(itemId: String) = suggestions[itemId]

    fun path(locationId: String?): List<LocationEntity> {
        val out = ArrayList<LocationEntity>()
        val seen = HashSet<String>()
        var cur = locationId?.let { locations[it] }
        while (cur != null && seen.add(cur.id)) {
            out.add(0, cur)
            cur = cur.parentId?.let { locations[it] }
        }
        return out
    }

    /** "Keller › Regal 2 › #012 Elektro" */
    fun pathLabel(locationId: String?): String {
        val p = path(locationId)
        if (p.isEmpty()) return "Ohne Ort"
        return p.mapIndexed { i, l -> if (i == p.lastIndex) "${formatNumber(l.number)} ${l.name}".trim() else l.name.ifBlank { formatNumber(l.number) } }
            .joinToString(" › ")
    }

    fun title(item: ItemEntity): String = when {
        item.name.isNotBlank() -> item.name
        suggestions[item.id]?.name?.isNotBlank() == true -> suggestions[item.id]!!.name
        item.userNote.isNotBlank() -> item.userNote
        item.status == "ai_pending" -> "Wird analysiert …"
        else -> "Ohne Namen"
    }
}

@Singleton
class Catalog @Inject constructor(repo: InventoryRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val snapshot: StateFlow<CatalogSnapshot> = combine(
        repo.observeAllLocations(),
        repo.observeTypes(),
        repo.observeAllItemPhotos(),
        repo.observeLatestSuggestions(),
    ) { locs, types, photos, suggestions ->
        CatalogSnapshot(
            locations = locs.associateBy { it.id },
            types = types.associateBy { it.id },
            photosByItem = photos.groupBy { it.itemId!! },
            suggestions = suggestions.associateBy { it.itemId },
        )
    }.stateIn(scope, SharingStarted.Eagerly, CatalogSnapshot())
}
