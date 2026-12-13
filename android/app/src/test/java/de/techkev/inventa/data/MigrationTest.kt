package de.techkev.inventa.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.techkev.inventa.data.db.InventaDatabase
import de.techkev.inventa.data.db.MIGRATION_1_2
import de.techkev.inventa.data.db.MIGRATION_2_3
import de.techkev.inventa.data.db.MIGRATION_3_4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Builds a database exactly like schema v1 (from the exported JSON), then lets
 * Room open it with all migrations. Room validates the result against the
 * current schema and fails on any mismatch; existing rows must survive.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @Test
    fun migrate1To4KeepsDataAndAddsSessionsAndCheckout() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        val schema = Json.parseToJsonElement(File("schemas/de.techkev.inventa.data.db.InventaDatabase/1.json").readText())
            .jsonObject.getValue("database").jsonObject

        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { raw ->
            for (e in schema.getValue("entities").jsonArray) {
                val o = e.jsonObject
                val table = o.getValue("tableName").jsonPrimitive.content
                raw.execSQL(o.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                o["indices"]?.jsonArray?.forEach { idx ->
                    raw.execSQL(idx.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema["setupQueries"]?.jsonArray?.forEach { raw.execSQL(it.jsonPrimitive.content) }
            raw.execSQL(
                "INSERT INTO locations (id, number, name, typeId, parentId, note, photoId, tagToken, nfcUid, nfcPasswordHex, nfcPackHex, " +
                    "protectPending, seq, createdAt, updatedAt, lastVisitedAt) VALUES ('l1', 12, 'Elektro', NULL, NULL, '', NULL, 'tok', NULL, NULL, NULL, 0, 5, 1, 1, NULL)"
            )
            raw.version = 1
        }

        val db = Room.databaseBuilder(context, InventaDatabase::class.java, name).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).allowMainThreadQueries().build()
        try {
            assertEquals("Elektro", db.locations().get("l1")!!.name)
            assertNull(db.captureSessions().open())
            assertEquals(4, db.openHelper.readableDatabase.version)
            assertEquals(emptyList<Any>(), db.items().all().filter { it.checkedOutAt != null })
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
