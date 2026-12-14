package de.techkev.inventa.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.techkev.inventa.core.Ids
import de.techkev.inventa.core.TagUrl
import de.techkev.inventa.data.db.InventaDatabase
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.repo.CycleException
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.repo.PhotoFiles
import de.techkev.inventa.data.sync.SyncEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class SyncTest {
    private lateinit var db: InventaDatabase
    private lateinit var prefs: AppPrefs
    private lateinit var files: PhotoFiles
    private lateinit var repo: InventoryRepository
    private lateinit var server: FakeServer
    private lateinit var engine: SyncEngine
    private var triggered = 0

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, InventaDatabase::class.java).allowMainThreadQueries().build()
        prefs = AppPrefs(context)
        prefs.saveLogin("https://inventa.example.org", "token", "d1", "u1", "Admin", "admin", "https://inventa.example.org")
        prefs.resetSyncCursor()
        files = PhotoFiles(context)
        repo = InventoryRepository(db, prefs, files) { triggered++ }
        server = FakeServer()
        engine = SyncEngine(server, db, prefs, files, repo, Json { ignoreUnknownKeys = true })
    }

    @After
    fun tearDown() = db.close()

    private fun fakeJpeg(): File = File.createTempFile("cap", ".jpg").apply { writeBytes(ByteArray(2048) { it.toByte() }) }

    // --- ids ----------------------------------------------------------------------

    @Test
    fun uuid7AndTagTokenFormat() {
        val u = UUID.fromString(Ids.uuid7())
        assertEquals(7, u.version())
        assertEquals(2, u.variant())
        val t = Ids.tagToken()
        assertEquals(22, t.length)
        assertTrue(Ids.isBase62(t))
        assertEquals(t, TagUrl.token("https://inventa.example.org/t/$t"))
        assertEquals(t, TagUrl.token("https://other.host:8443/sub/t/$t?x=1"))
        assertNull(TagUrl.token("https://example.org/x/$t"))
        assertEquals("https://inventa.example.org", TagUrl.baseUrl("https://inventa.example.org/t/$t"))
        assertEquals("http://192.168.0.204:20017/sub", TagUrl.baseUrl("http://192.168.0.204:20017/sub/t/$t"))
        assertNull(TagUrl.baseUrl("https://example.org/"))
    }

    // --- outbox -------------------------------------------------------------------

    @Test
    fun editsCoalesceIntoOneOp() = runBlocking {
        val item = repo.createItem(null, "erste Notiz")
        repo.updateItem(item.copy(userNote = "zweite"))
        repo.updateItem(item.copy(userNote = "dritte", quantity = 3))
        val ops = db.outbox().next(10)
        assertEquals(1, ops.size)
        assertNull(ops[0].baseSeq)
        assertTrue(ops[0].dataJson.contains("dritte"))
        assertTrue(triggered >= 3)
    }

    @Test
    fun checkoutSurvivesLaterEditsAndCheckinClearsIt() = runBlocking {
        val loc = repo.createLocation("Werkstatt", null, null)
        val item = repo.createItem(loc.id)
        repo.checkout(item.id, "  Ausgeliehen   an Nachbar ")
        val out = repo.item(item.id)!!
        assertNotNull(out.checkedOutAt)
        assertEquals("Ausgeliehen an Nachbar", out.checkoutReason)
        // Out of the location, which is remembered for putting it back.
        assertNull(out.locationId)
        assertEquals(loc.id, out.previousLocationId)
        // A later edit must not drop the pending checkout from the op.
        repo.updateItem(out.copy(name = "Bohrmaschine"))
        val data = Json.parseToJsonElement(db.outbox().get("item:${item.id}")!!.dataJson) as kotlinx.serialization.json.JsonObject
        assertEquals("Bohrmaschine", data["name"]!!.jsonPrimitive.content)
        assertNotNull(data["checked_out_at"]!!.jsonPrimitive.content)
        assertEquals("Ausgeliehen an Nachbar", data["checkout_reason"]!!.jsonPrimitive.content)

        repo.checkin(item.id)
        val back = repo.item(item.id)!!
        assertNull(back.checkedOutAt)
        assertEquals(loc.id, back.locationId)
        assertNull(back.previousLocationId)
        val after = Json.parseToJsonElement(db.outbox().get("item:${item.id}")!!.dataJson) as kotlinx.serialization.json.JsonObject
        assertEquals(kotlinx.serialization.json.JsonNull, after["checked_out_at"])

        val other = repo.createLocation("Keller", null, null)
        repo.checkout(item.id, "")
        repo.checkin(item.id, other.id, move = true)
        assertEquals(other.id, repo.item(item.id)!!.locationId)
    }

    @Test
    fun createThenDeleteBeforeSyncLeavesNothing() = runBlocking {
        val item = repo.createItem(null)
        repo.deleteItem(item.id)
        assertEquals(0, db.outbox().count())
        engine.sync()
        assertTrue(server.pushedOps.isEmpty())
    }

    @Test
    fun locationCycleIsRejectedLocally() = runBlocking {
        val a = repo.createLocation("A", null, null)
        val b = repo.createLocation("B", null, a.id)
        try {
            repo.moveLocation(a.id, b.id)
            error("expected CycleException")
        } catch (_: CycleException) {
        }
        assertNull(repo.location(a.id)!!.parentId)
    }

    // --- the full offline capture flow -------------------------------------------

    @Test
    fun offlineCaptureSyncsCompletelyAfterwards() = runBlocking {
        server.online = false
        val loc = repo.createLocation("Werkzeugkiste", null, null)
        val items = (1..3).map { n ->
            val item = repo.createItem(loc.id)
            val photoId = Ids.uuid7()
            repo.addPhoto(item.id, photoId, fakeJpeg())
            repo.updateItem(repo.item(item.id)!!.copy(userNote = "Teil $n", quantity = n))
            item
        }
        // Everything is usable locally while offline.
        assertNull(repo.location(loc.id)!!.number)
        assertEquals(3, db.items().byLocation(loc.id).size)
        assertEquals(1 + 3 + 3, db.outbox().count())
        runCatching { engine.sync() }.onSuccess { error("sync should fail offline") }
        assertEquals(7, db.outbox().count())

        server.online = true
        engine.sync()

        assertEquals(0, db.outbox().count())
        assertEquals(1, repo.location(loc.id)!!.number)
        assertEquals(3, server.uploads.size)
        // Order on the wire: the location before its items, items before their photos.
        assertEquals("location:upsert", server.pushedOps.first())
        assertTrue(server.pushedOps.indexOf("photo:upsert") > server.pushedOps.indexOf("item:upsert"))
        for ((i, item) in items.withIndex()) {
            val row = server.rows["item:${item.id}"]!!.data!!
            assertEquals("Teil ${i + 1}", row["user_note"]!!.jsonPrimitive.content)
            assertEquals(loc.id, row["location_id"]!!.jsonPrimitive.content)
            assertFalse(db.photos().forItem(item.id).single().needsUpload)
        }
        // Server state round-trips without creating new local changes.
        engine.sync()
        assertEquals(0, db.outbox().count())
        assertEquals(loc.tagToken, repo.location(loc.id)!!.tagToken)
    }

    // --- push results -----------------------------------------------------------

    @Test
    fun newerLocalEditDuringPushIsKeptAndRebased() = runBlocking {
        val item = repo.createItem(null, "A")
        val sent = db.outbox().next(1).single()
        // Simulate: push is in flight, user edits again before the result arrives.
        repo.updateItem(repo.item(item.id)!!.copy(userNote = "B"))
        engine.applyPushResult(sent.key, sent.opId,
            de.techkev.inventa.data.api.PushResult(sent.opId, "applied", "item", item.id, 42,
                kotlinx.serialization.json.JsonObject(mapOf("id" to JsonPrimitive(item.id), "user_note" to JsonPrimitive("A")))),
            ArrayList())
        val pending = db.outbox().get("item:${item.id}")!!
        assertEquals(42L, pending.baseSeq)
        assertEquals("B", repo.item(item.id)!!.userNote)
    }

    @Test
    fun serverWinsConflictUpdatesLocalCopy() = runBlocking {
        val item = repo.createItem(null, "lokal")
        engine.sync()
        server.serverEdit("item", item.id, mapOf("user_note" to JsonPrimitive("server")))
        repo.updateItem(repo.item(item.id)!!.copy(userNote = "lokal alt"))
        val report = engine.sync()
        assertEquals("server", repo.item(item.id)!!.userNote)
        assertTrue(report.notices.any { "überschrieben" in it })
        assertEquals(0, db.outbox().count())
    }

    @Test
    fun locationNumberArrivesEvenWithPendingEdit() = runBlocking {
        val loc = repo.createLocation("Box", null, null)
        val sent = db.outbox().next(1).single()
        repo.updateLocation(repo.location(loc.id)!!.copy(name = "Box neu"))
        engine.applyPushResult(sent.key, sent.opId,
            de.techkev.inventa.data.api.PushResult(sent.opId, "applied", "location", loc.id, 5,
                kotlinx.serialization.json.JsonObject(mapOf("id" to JsonPrimitive(loc.id), "number" to JsonPrimitive(17)))),
            ArrayList())
        val local = repo.location(loc.id)!!
        assertEquals(17, local.number)
        assertEquals("Box neu", local.name)
    }

    // --- pull ---------------------------------------------------------------------

    @Test
    fun pullSkipsRecordsWithPendingChangesAndAppliesTombstones() = runBlocking {
        val a = repo.createItem(null, "a")
        val b = repo.createItem(null, "b")
        engine.sync()
        server.serverEdit("item", a.id, mapOf("user_note" to JsonPrimitive("a vom Server")))
        server.serverDelete("item", b.id)
        repo.updateItem(repo.item(a.id)!!.copy(userNote = "a lokal"))
        engine.pull()
        assertEquals("a lokal", repo.item(a.id)!!.userNote) // pending edit untouched
        assertNull(repo.item(b.id)) // tombstone
        assertTrue(repo.search("b").none { it.id == b.id })
    }

    // --- search -------------------------------------------------------------------

    @Test
    fun searchFindsSubstringsTagsAndPaths() = runBlocking {
        val keller = repo.createLocation("Keller", null, null)
        val box = repo.createLocation("Elektro", null, keller.id)
        val item = repo.createItem(box.id)
        repo.updateItem(repo.item(item.id)!!.copy(name = "Akkuladegerät Bosch", tags = listOf("Werkzeug", "charger")))
        repo.createItem(null, "Lichterkette")
        assertEquals(listOf(item.id), repo.search("ladegerät").map { it.id })
        assertEquals(listOf(item.id), repo.search("Bosch").map { it.id })
        assertEquals(listOf(item.id), repo.search("charger").map { it.id })
        assertEquals(listOf(item.id), repo.search("keller bosch").map { it.id })
        assertTrue(repo.search("nichtvorhanden").isEmpty())
        // Renaming the location updates the indexed path.
        repo.updateLocation(repo.location(keller.id)!!.copy(name = "Dachboden"))
        assertEquals(listOf(item.id), repo.search("dachboden").map { it.id })
    }

    @Test
    fun nfcUidMovesToNewLocation() = runBlocking {
        val a = repo.createLocation("A", null, null)
        val b = repo.createLocation("B", null, null)
        repo.assignNfcUid(a.id, "04AABBCC", protectPending = false)
        repo.assignNfcUid(b.id, "04AABBCC", protectPending = true)
        assertNull(repo.location(a.id)!!.nfcUid)
        assertEquals("04AABBCC", repo.location(b.id)!!.nfcUid)
        assertTrue(repo.location(b.id)!!.protectPending)
        assertNotNull(repo.locationByNfcUid("04AABBCC"))
    }

    @Test
    fun syncKeepsServerWideNfcPassword() = runBlocking {
        engine.sync()
        val settings = withTimeout(5_000) { prefs.settings.first { it.nfcPasswordHex != null } }
        assertEquals("A1B2C3D4", settings.nfcPasswordHex)
        assertEquals("4956", settings.nfcPackHex)
    }
}
