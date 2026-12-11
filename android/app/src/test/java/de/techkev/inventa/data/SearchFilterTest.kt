package de.techkev.inventa.data

import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.repo.SearchFilter
import de.techkev.inventa.data.repo.StatusFilter
import de.techkev.inventa.data.repo.TimeFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure filter logic of the search sheet (no database). */
class SearchFilterTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000 * day

    private fun loc(id: String, parent: String? = null) = LocationEntity(id = id, parentId = parent, tagToken = "t$id")

    // Keller > Regal 2 > Box 12; Garage > Schrank
    private val locations = listOf(
        loc("keller"), loc("regal2", "keller"), loc("box12", "regal2"), loc("garage"), loc("schrank", "garage"),
    )
    private val rootOf = SearchFilter.roots(locations)

    private fun item(loc: String?, category: String = "", status: String = "new", ageDays: Long = 0) =
        ItemEntity(id = "i", locationId = loc, category = category, status = status, createdAt = now - ageDays * day)

    private fun matches(item: ItemEntity, filter: SearchFilter, scope: Set<String>? = null) =
        SearchFilter.matches(item, filter, scope, rootOf, now)

    @Test
    fun emptyFilterMatchesEverything() {
        assertTrue(SearchFilter().isEmpty)
        assertTrue(matches(item("box12"), SearchFilter()))
        assertTrue(matches(item(null), SearchFilter()))
    }

    @Test
    fun categoriesAreOred() {
        val f = SearchFilter(categories = setOf("Elektro", "Werkzeug"))
        assertTrue(matches(item("box12", "Elektro"), f))
        assertTrue(matches(item("box12", "Werkzeug"), f))
        assertFalse(matches(item("box12", "Deko"), f))
        assertFalse(matches(item("box12", ""), f))
    }

    @Test
    fun areaMatchesWholeSubtreeOfTopLevelLocation() {
        val f = SearchFilter(areas = setOf("keller"))
        assertTrue(matches(item("keller"), f))
        assertTrue(matches(item("box12"), f))
        assertFalse(matches(item("schrank"), f))
        assertFalse(matches(item(null), f))
        assertEquals("keller", rootOf("box12"))
        assertNull(rootOf("unknown"))
    }

    @Test
    fun statusFilter() {
        val confirmed = item("box12", status = "confirmed")
        val open = item("box12", status = "suggested")
        assertTrue(matches(confirmed, SearchFilter(status = StatusFilter.Confirmed)))
        assertFalse(matches(open, SearchFilter(status = StatusFilter.Confirmed)))
        assertTrue(matches(open, SearchFilter(status = StatusFilter.Open)))
        assertTrue(matches(item("box12", status = "ai_pending"), SearchFilter(status = StatusFilter.Open)))
        assertFalse(matches(confirmed, SearchFilter(status = StatusFilter.Open)))
    }

    @Test
    fun timeFilter() {
        assertTrue(matches(item("box12", ageDays = 6), SearchFilter(time = TimeFilter.Week)))
        assertFalse(matches(item("box12", ageDays = 8), SearchFilter(time = TimeFilter.Week)))
        assertTrue(matches(item("box12", ageDays = 29), SearchFilter(time = TimeFilter.Month)))
        assertFalse(matches(item("box12", ageDays = 31), SearchFilter(time = TimeFilter.Month)))
    }

    @Test
    fun scopeIsTheSubtree() {
        val scope = SearchFilter.subtree("regal2", locations)
        assertEquals(setOf("regal2", "box12"), scope)
        assertTrue(matches(item("box12"), SearchFilter(), scope))
        assertFalse(matches(item("keller"), SearchFilter(), scope))
        assertFalse(matches(item(null), SearchFilter(), scope))
    }

    @Test
    fun groupsAreAnded() {
        val f = SearchFilter(categories = setOf("Elektro"), areas = setOf("keller"), status = StatusFilter.Confirmed)
        assertTrue(matches(item("box12", "Elektro", "confirmed"), f))
        assertFalse(matches(item("schrank", "Elektro", "confirmed"), f))
        assertFalse(matches(item("box12", "Elektro", "new"), f))
    }

    @Test
    fun countAndRoundTrip() {
        val f = SearchFilter(categories = setOf("A", "B"), areas = setOf("keller"), status = StatusFilter.Open, time = TimeFilter.Week)
        assertEquals(5, f.count)
        assertEquals(f, SearchFilter.decode(f.encode()))
        assertEquals(SearchFilter(), SearchFilter.decode(null))
        assertEquals(SearchFilter(), SearchFilter.decode("kaputt"))
    }

    @Test
    fun cyclicTreeDoesNotHang() {
        val cyc = listOf(loc("a", "b"), loc("b", "a"))
        assertEquals(setOf("a", "b"), SearchFilter.subtree("a", cyc))
        SearchFilter.roots(cyc)("a")
    }
}
