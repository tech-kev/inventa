package de.techkev.inventa.data.repo

import androidx.room.withTransaction
import de.techkev.inventa.core.Ids
import de.techkev.inventa.data.db.CaptureSessionEntity
import de.techkev.inventa.data.db.InventaDatabase
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistent capture sessions (local only). At most one session is open at a
 * time; starting one for another location closes the previous one. Items and
 * photos themselves are regular inventory rows written by [InventoryRepository].
 */
@Singleton
class CaptureSessions(private val db: InventaDatabase, private val clock: () -> Long) {
    @Inject constructor(db: InventaDatabase) : this(db, System::currentTimeMillis)

    private val dao = db.captureSessions()

    fun observeOpen() = dao.observeOpen()
    fun observe(id: String) = dao.observe(id)
    suspend fun open() = dao.open()
    suspend fun get(id: String) = dao.get(id)

    /** Closes every open session and starts a fresh one in `locationId`. */
    suspend fun start(locationId: String): CaptureSessionEntity = db.withTransaction {
        val now = clock()
        closeOpen(now)
        dao.pruneFinished(now - KEEP_FINISHED_MS)
        CaptureSessionEntity(id = Ids.uuid7(now), locationId = locationId, startedAt = now).also { dao.upsert(it) }
    }

    /** Continues the open session if it belongs to `locationId`, otherwise starts a new one. */
    suspend fun resumeOrStart(locationId: String): CaptureSessionEntity =
        dao.open()?.takeIf { it.locationId == locationId } ?: start(locationId)

    /** New item captured: append it and make it the current one. */
    suspend fun addItem(sessionId: String, itemId: String) = update(sessionId) {
        it.copy(itemIds = if (itemId in it.itemIds) it.itemIds else it.itemIds + itemId, currentItemId = itemId)
    }

    suspend fun setCurrent(sessionId: String, itemId: String?) = update(sessionId) { it.copy(currentItemId = itemId) }

    suspend fun removeItem(sessionId: String, itemId: String) = update(sessionId) {
        it.copy(itemIds = it.itemIds - itemId, currentItemId = it.currentItemId.takeUnless { c -> c == itemId })
    }

    suspend fun finish(sessionId: String) = update(sessionId) { it.copy(finishedAt = clock(), currentItemId = null) }

    /** "Weiter erfassen" after finishing: the same session continues. */
    suspend fun reopen(sessionId: String) = db.withTransaction {
        val s = dao.get(sessionId) ?: return@withTransaction null
        dao.allOpen().filter { it.id != sessionId }.forEach { dao.upsert(it.copy(finishedAt = clock(), currentItemId = null)) }
        s.copy(finishedAt = null).also { dao.upsert(it) }
    }

    /** Session without any items: nothing worth keeping. */
    suspend fun discard(sessionId: String) = dao.delete(sessionId)

    private suspend fun closeOpen(now: Long) {
        for (s in dao.allOpen()) {
            if (s.itemIds.isEmpty()) dao.delete(s.id) else dao.upsert(s.copy(finishedAt = now, currentItemId = null))
        }
    }

    private suspend fun update(sessionId: String, block: (CaptureSessionEntity) -> CaptureSessionEntity): CaptureSessionEntity? =
        db.withTransaction { dao.get(sessionId)?.let(block)?.also { dao.upsert(it) } }

    companion object {
        private const val KEEP_FINISHED_MS = 30L * 24 * 60 * 60 * 1000
    }
}
