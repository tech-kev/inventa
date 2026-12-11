package de.techkev.inventa.data.repo

import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.LocationEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class StatusFilter { All, Confirmed, Open }

@Serializable
enum class TimeFilter(val days: Int?) { Any(null), Week(7), Month(30) }

/** Filters of the search sheet. Combined with the search term (AND). */
@Serializable
data class SearchFilter(
    val categories: Set<String> = emptySet(),
    /** Top-level locations ("Bereich"); matches items anywhere below them. */
    val areas: Set<String> = emptySet(),
    val status: StatusFilter = StatusFilter.All,
    val time: TimeFilter = TimeFilter.Any,
) {
    /** Number of active filter groups/values, shown as badge on the filter button. */
    val count: Int
        get() = categories.size + areas.size + (if (status != StatusFilter.All) 1 else 0) + (if (time != TimeFilter.Any) 1 else 0)

    val isEmpty: Boolean get() = count == 0

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val DAY_MS = 24L * 60 * 60 * 1000

        fun decode(value: String?): SearchFilter =
            value?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: SearchFilter()

        /**
         * Pure filter check. `scope` is the set of location ids an item must be in
         * (a subtree), null for no restriction. `rootOf` maps a location id to its
         * top-level ancestor.
         */
        fun matches(item: ItemEntity, filter: SearchFilter, scope: Set<String>?, rootOf: (String?) -> String?, now: Long): Boolean {
            if (scope != null && item.locationId !in scope) return false
            if (filter.categories.isNotEmpty() && item.category !in filter.categories) return false
            if (filter.areas.isNotEmpty() && rootOf(item.locationId) !in filter.areas) return false
            when (filter.status) {
                StatusFilter.All -> Unit
                StatusFilter.Confirmed -> if (item.status != "confirmed") return false
                StatusFilter.Open -> if (item.status == "confirmed") return false
            }
            filter.time.days?.let { days -> if (item.createdAt < now - days * DAY_MS) return false }
            return true
        }

        /** Ids of `rootId` and everything below it. */
        fun subtree(rootId: String, locations: Collection<LocationEntity>): Set<String> {
            val byParent = locations.groupBy { it.parentId }
            val out = LinkedHashSet<String>()
            val stack = ArrayDeque(listOf(rootId))
            while (stack.isNotEmpty()) {
                val id = stack.removeLast()
                if (!out.add(id)) continue
                byParent[id]?.forEach { stack.addLast(it.id) }
            }
            return out
        }

        /** Maps every location id to its top-level ancestor (cycle-safe). */
        fun roots(locations: Collection<LocationEntity>): (String?) -> String? {
            val byId = locations.associateBy { it.id }
            val cache = HashMap<String, String>()
            return { id ->
                if (id == null || id !in byId) null else cache.getOrPut(id) {
                    var cur = byId.getValue(id)
                    val seen = HashSet<String>()
                    while (seen.add(cur.id)) cur = cur.parentId?.let { byId[it] } ?: break
                    cur.id
                }
            }
        }
    }
}
