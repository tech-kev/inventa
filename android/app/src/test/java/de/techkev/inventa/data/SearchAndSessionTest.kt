package de.techkev.inventa.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.techkev.inventa.data.db.InventaDatabase
import de.techkev.inventa.data.db.PhotoEntity
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.repo.CaptureSessions
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.repo.PhotoFiles
import de.techkev.inventa.data.repo.SearchFilter
import de.techkev.inventa.data.repo.StatusFilter
import de.techkev.inventa.data.repo.TimeFilter
import de.techkev.inventa.ui.capture.CaptureViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchAndSessionTest {
    private lateinit var db: InventaDatabase
    private lateinit var repo: InventoryRepository
    private var now = 1_700_000_000_000L
    private lateinit var sessions: CaptureSessions

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, InventaDatabase::class.java).allowMainThreadQueries().build()
        val prefs = AppPrefs(context)
        prefs.saveLogin("https://inventa.example.org", "token", "d1", "u1", "Admin", "admin", "https://inventa.example.org")
        repo = InventoryRepository(db, prefs, PhotoFiles(context)) {}
        sessions = CaptureSessions(db) { now }
    }

    @After
    fun tearDown() = db.close()

    // --- search with filters and scope ------------------------------------------------

    @Test
    fun searchCombinesTermFiltersAndScope() = runBlocking {
        val keller = repo.createLocation("Keller", null, null)
        val regal = repo.createLocation("Regal 2", null, keller.id)
        val box = repo.createLocation("Elektro", null, regal.id)
        val garage = repo.createLocation("Garage", null, null)
        val charger = repo.createItem(box.id).let { repo.updateItem(it.copy(name = "Bosch Ladegerät", category = "Elektro", tags = listOf("Akku"), status = "confirmed")); it.id }
        val cable = repo.createItem(regal.id).let { repo.updateItem(it.copy(name = "Verlängerungskabel", category = "Elektro")); it.id }
        val drill = repo.createItem(garage.id).let { repo.updateItem(it.copy(name = "Bosch Akkuschrauber", category = "Werkzeug", status = "confirmed")); it.id }

        // Term only: existing logic (tags, path text) still works.
        assertEquals(setOf(charger, drill), repo.search("bosch").map { it.id }.toSet())
        assertEquals(listOf(charger), repo.search("akku keller").map { it.id })

        // Term + filter.
        assertEquals(listOf(charger), repo.search("bosch", SearchFilter(categories = setOf("Elektro"))).map { it.id })
        assertEquals(listOf(drill), repo.search("bosch", SearchFilter(areas = setOf(garage.id))).map { it.id })

        // Filter without term returns all matches.
        assertEquals(setOf(charger, cable), repo.search("", SearchFilter(categories = setOf("Elektro"))).map { it.id }.toSet())
        assertEquals(setOf(cable), repo.search("", SearchFilter(status = StatusFilter.Open)).map { it.id }.toSet())

        // Scope = subtree of a location (Ort-Ebene).
        assertEquals(setOf(charger, cable), repo.search("", scopeId = keller.id).map { it.id }.toSet())
        assertEquals(listOf(charger), repo.search("", scopeId = box.id).map { it.id })
        assertTrue(repo.search("bosch", scopeId = regal.id).map { it.id } == listOf(charger))
        assertTrue(repo.search("schrauber", scopeId = keller.id).isEmpty())

        // Nothing to search.
        assertTrue(repo.search("").isEmpty())
    }

    @Test
    fun timeFilterUsesCreatedAt() = runBlocking {
        val loc = repo.createLocation("Box", null, null)
        val fresh = repo.createItem(loc.id)
        val old = repo.createItem(loc.id)
        db.items().upsert(db.items().get(old.id)!!.copy(createdAt = System.currentTimeMillis() - 40L * 24 * 60 * 60 * 1000))
        assertEquals(listOf(fresh.id), repo.search("", SearchFilter(time = TimeFilter.Month)).map { it.id })
        assertEquals(2, repo.search("", SearchFilter(time = TimeFilter.Any), scopeId = loc.id).size)
    }

    // --- capture sessions --------------------------------------------------------------

    @Test
    fun sessionStartResumeAndFinish() = runBlocking {
        val box = repo.createLocation("Box", null, null)
        val shelf = repo.createLocation("Regal", null, null)

        val s1 = sessions.start(box.id)
        assertEquals(s1.id, sessions.open()!!.id)
        assertNull(s1.finishedAt)

        // Same location: the open session continues.
        assertEquals(s1.id, sessions.resumeOrStart(box.id).id)

        val item = repo.createItem(box.id)
        sessions.addItem(s1.id, item.id)
        sessions.get(s1.id)!!.let {
            assertEquals(listOf(item.id), it.itemIds)
            assertEquals(item.id, it.currentItemId)
        }
        sessions.setCurrent(s1.id, null)
        assertNull(sessions.get(s1.id)!!.currentItemId)

        // Other location: the old session is closed (it has items), a new one starts.
        now += 1000
        val s2 = sessions.resumeOrStart(shelf.id)
        assertNotEquals(s1.id, s2.id)
        assertNotNull(sessions.get(s1.id)!!.finishedAt)
        assertEquals(s2.id, sessions.open()!!.id)

        // An empty session is discarded instead of kept.
        now += 1000
        val s3 = sessions.start(box.id)
        assertNull(sessions.get(s2.id))
        sessions.addItem(s3.id, repo.createItem(box.id).id)

        // "Fertig" ends it; "Weiter erfassen" reopens the same session.
        sessions.finish(s3.id)
        assertNull(sessions.open())
        assertEquals(now, sessions.get(s3.id)!!.finishedAt)
        sessions.reopen(s3.id)
        assertEquals(s3.id, sessions.open()!!.id)
    }

    @Test
    fun openSessionSurvivesProcessDeath() = runBlocking {
        val box = repo.createLocation("Box", null, null)
        val s = sessions.start(box.id)
        val first = repo.createItem(box.id)
        sessions.addItem(s.id, first.id)
        sessions.setCurrent(s.id, null)
        val second = repo.createItem(box.id)
        sessions.addItem(s.id, second.id)
        repo.updateItem(db.items().get(second.id)!!.copy(userNote = "halbe Notiz", quantity = 3))

        // New instance on the same database = app restarted.
        val restored = CaptureSessions(db) { now }.open()!!
        assertEquals(s.id, restored.id)
        assertEquals(box.id, restored.locationId)
        assertEquals(listOf(first.id, second.id), restored.itemIds)
        assertEquals(second.id, restored.currentItemId)
        val open = repo.item(restored.currentItemId!!)!!
        assertEquals("halbe Notiz", open.userNote)
        assertEquals(3, open.quantity)
    }

    @Test
    fun removingAnItemClearsCurrent() = runBlocking {
        val box = repo.createLocation("Box", null, null)
        val s = sessions.start(box.id)
        val a = repo.createItem(box.id)
        val b = repo.createItem(box.id)
        sessions.addItem(s.id, a.id)
        sessions.addItem(s.id, b.id)
        sessions.removeItem(s.id, b.id)
        sessions.get(s.id)!!.let {
            assertEquals(listOf(a.id), it.itemIds)
            assertNull(it.currentItemId)
        }
    }

    @Test
    fun historyUploadStatus() {
        val item = de.techkev.inventa.data.db.ItemEntity(id = "i1")
        val other = de.techkev.inventa.data.db.ItemEntity(id = "i2")
        val uploaded = PhotoEntity(id = "p1", itemId = "i1", uploaded = true)
        val local = PhotoEntity(id = "p2", itemId = "i2", uploaded = false, needsUpload = true)
        val rows = CaptureViewModel.sessionItems(listOf("i1", "i2"), listOf(other, item), listOf(uploaded, local), emptySet(), emptySet())
        assertEquals(listOf("i1", "i2"), rows.map { it.item.id })
        assertTrue(rows[0].uploaded)
        assertTrue(!rows[1].uploaded)
        // A pending outbox entry means "Nur auf dem Gerät" even if the file is up.
        assertTrue(!CaptureViewModel.sessionItems(listOf("i1"), listOf(item), listOf(uploaded), setOf("item:i1"), emptySet())[0].uploaded)
        // Hidden (deleted, waiting for undo) items are not listed.
        assertEquals(listOf("i2"), CaptureViewModel.sessionItems(listOf("i1", "i2"), listOf(item, other), emptyList(), emptySet(), setOf("i1")).map { it.item.id })
    }

    @Test
    fun deletePhotoDropsUnsyncedUpload() = runBlocking {
        val box = repo.createLocation("Box", null, null)
        val item = repo.createItem(box.id)
        val f1 = java.io.File.createTempFile("cap-a", ".jpg").apply { writeBytes(ByteArray(10) { 1 }) }
        val f2 = java.io.File.createTempFile("cap-b", ".jpg").apply { writeBytes(ByteArray(10) { 2 }) }
        val p1 = repo.addPhoto(item.id, de.techkev.inventa.core.Ids.uuid7(), f1)
        val p2 = repo.addPhoto(item.id, de.techkev.inventa.core.Ids.uuid7(), f2)
        repo.deletePhoto(p1.id)
        assertNull(db.outbox().get("photo:${p1.id}"))
        val rest = db.photos().forItem(item.id)
        assertEquals(listOf(p2.id), rest.map { it.id })
        assertEquals(0, rest[0].position)
    }
}
