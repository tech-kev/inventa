package de.techkev.inventa.data.sync

import androidx.room.withTransaction
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.api.PullChange
import de.techkev.inventa.data.api.PushOp
import de.techkev.inventa.data.api.PushRequest
import de.techkev.inventa.data.api.PushResult
import de.techkev.inventa.data.db.InventaDatabase
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.repo.Payloads
import de.techkev.inventa.data.repo.PhotoFiles
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import retrofit2.HttpException
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class SyncReport(
    val pushed: Int = 0,
    val pulled: Int = 0,
    val uploaded: Int = 0,
    val notices: List<String> = emptyList(),
)

/**
 * One sync round: push outbox → upload photos → pull deltas → fetch thumbnails.
 * Safe to call concurrently (serialised by a mutex) and to retry at any point.
 */
@Singleton
class SyncEngine @Inject constructor(
    private val api: InventaApi,
    private val db: InventaDatabase,
    private val prefs: AppPrefs,
    private val files: PhotoFiles,
    private val repo: InventoryRepository,
    private val json: Json,
) {
    private val mutex = Mutex()

    suspend fun sync(): SyncReport = mutex.withLock {
        val notices = ArrayList<String>()
        refreshProfile()
        val pushed = push(notices)
        val uploaded = uploadPhotos(notices)
        val pulled = pull()
        downloadThumbs()
        prefs.markSynced(System.currentTimeMillis())
        SyncReport(pushed, pulled, uploaded, notices)
    }

    /** Display name, role, base URL and NFC policy can change on the server. */
    private suspend fun refreshProfile() {
        val me = api.me()
        prefs.updateProfile(me.user.displayName, me.user.role, me.baseUrl, me.nfcWriteProtect, me.nfcPasswordHex, me.nfcPackHex)
    }

    // --- push -------------------------------------------------------------------

    suspend fun push(notices: MutableList<String> = ArrayList()): Int {
        var total = 0
        val outbox = db.outbox()
        while (true) {
            val batch = outbox.next(100)
            if (batch.isEmpty()) return total
            val ops = batch.map {
                PushOp(
                    opId = it.opId, entity = it.entity, op = it.op, id = it.entityId,
                    data = json.parseToJsonElement(it.dataJson) as JsonObject, baseSeq = it.baseSeq,
                    clientUpdatedAt = Payloads.iso(it.clientUpdatedAt),
                )
            }
            val results = api.push(PushRequest(ops)).results
            for ((entry, result) in batch.zip(results)) applyPushResult(entry.key, entry.opId, result, notices)
            total += batch.size
            if (batch.size < 100) return total
        }
    }

    internal suspend fun applyPushResult(key: String, sentOpId: String, r: PushResult, notices: MutableList<String>) {
        val outbox = db.outbox()
        db.withTransaction {
            when (r.status) {
                "rejected" -> {
                    outbox.deleteIfOp(key, sentOpId)
                    notices.add("Änderung abgelehnt: ${r.error ?: "unbekannter Fehler"}")
                }
                else -> {
                    if (r.status == "conflict_server_won") {
                        notices.add("Eine Änderung wurde von einer neueren auf dem Server überschrieben.")
                    }
                    val stillPending = outbox.deleteIfOp(key, sentOpId) == 0 && outbox.get(key) != null
                    if (stillPending) {
                        // A newer local edit is waiting; it builds on what the server has now.
                        r.seq?.let { outbox.rebase(key, it) }
                        mergeServerAssigned(r)
                    } else if (r.deleted || (r.data == null && r.seq != null)) {
                        deleteLocal(r.entity, r.id)
                    } else if (r.data != null && r.seq != null) {
                        applyRecord(r.entity, r.id, r.seq, r.data)
                    }
                }
            }
        }
    }

    /** Fields only the server sets (location number) are taken even with pending local edits. */
    private suspend fun mergeServerAssigned(r: PushResult) {
        if (r.entity == "location") {
            val number = Payloads.numberOf(r.data) ?: return
            db.locations().get(r.id)?.let { db.locations().upsert(it.copy(number = number)) }
        }
    }

    // --- photos -----------------------------------------------------------------

    suspend fun uploadPhotos(notices: MutableList<String> = ArrayList()): Int {
        var n = 0
        for (photo in db.photos().pendingUploads()) {
            if (db.outbox().get("photo:${photo.id}") != null) continue // metadata not on the server yet
            val file = photo.localPath?.let(::File)
            if (file == null || !file.exists()) {
                db.photos().upsert(photo.copy(needsUpload = false))
                continue
            }
            try {
                api.uploadPhoto(photo.id, file.asRequestBody("image/jpeg".toMediaType()))
                db.photos().upsert(photo.copy(needsUpload = false, uploaded = true))
                n++
            } catch (e: HttpException) {
                if (e.code() == 404 || e.code() == 409 || e.code() == 422 || e.code() == 413) {
                    db.photos().upsert(photo.copy(needsUpload = false))
                    notices.add("Foto konnte nicht hochgeladen werden (${e.code()}).")
                } else {
                    throw e
                }
            }
        }
        return n
    }

    private suspend fun downloadThumbs() {
        for (photo in db.photos().missingThumbs()) {
            if (photo.localPath != null && File(photo.localPath).exists()) continue
            runCatching {
                val target = files.thumb(photo.id)
                api.downloadPhoto(photo.id, "thumb").byteStream().use { files.save(target, it) }
                db.photos().get(photo.id)?.let { db.photos().upsert(it.copy(thumbPath = target.absolutePath)) }
            }
        }
    }

    /**
     * Originals in the background (PhotoDownloadWorker, optionally Wi-Fi only).
     * A photo the server cannot deliver (e.g. file lost) is skipped, so it does not block the rest;
     * network errors still abort for a retry.
     */
    suspend fun downloadOriginals(): Int {
        var n = 0
        for (photo in db.photos().missingOriginals()) {
            val target = files.original(photo.id)
            try {
                api.downloadPhoto(photo.id, "original").byteStream().use { files.save(target, it) }
            } catch (e: HttpException) {
                if (e.code() in 400..499 && e.code() != 401) continue
                throw e
            }
            db.photos().get(photo.id)?.let { db.photos().upsert(it.copy(localPath = target.absolutePath)) }
            n++
        }
        return n
    }

    /** Local changes or photos that arrived while a round was running. */
    suspend fun hasPendingWork(): Boolean =
        db.outbox().count() > 0 ||
            db.photos().pendingUploads().any { db.outbox().get("photo:${it.id}") == null }

    // --- pull -------------------------------------------------------------------

    suspend fun pull(): Int {
        var since = prefs.lastSeq()
        var count = 0
        while (true) {
            val page = api.pull(since)
            val touchedItems = HashSet<String>()
            val touchedLocations = HashSet<String>()
            db.withTransaction {
                for (c in page.changes) {
                    applyChange(c)
                    if (c.entity == "item") touchedItems.add(c.id)
                    if (c.entity == "location") touchedLocations.add(c.id)
                }
                touchedItems.forEach { repo.reindex(it) }
                touchedLocations.forEach { repo.reindexLocationSubtree(it) }
                prefs.setLastSeq(page.nextSince)
            }
            count += page.changes.size
            since = page.nextSince
            if (!page.hasMore) return count
        }
    }

    internal suspend fun applyChange(c: PullChange) {
        if (db.outbox().get("${c.entity}:${c.id}") != null) {
            // Local edit pending: the push decides who wins. Keep server-assigned fields.
            if (c.entity == "location" && !c.deleted) mergeServerAssigned(PushResult(status = "", entity = c.entity, id = c.id, data = c.data))
            return
        }
        if (c.deleted || c.data == null) deleteLocal(c.entity, c.id) else applyRecord(c.entity, c.id, c.seq, c.data)
    }

    private suspend fun applyRecord(entity: String, id: String, seq: Long, data: JsonObject) {
        when (entity) {
            "location_type" -> db.types().upsert(Payloads.toType(data, seq))
            "location" -> db.locations().upsert(Payloads.toLocation(data, seq, db.locations().get(id)))
            "item" -> db.items().upsert(Payloads.toItem(data, seq))
            "photo" -> db.photos().upsert(Payloads.toPhoto(data, seq, db.photos().get(id)))
            "ai_suggestion" -> db.suggestions().upsert(Payloads.toSuggestion(data, seq))
            "user" -> db.users().upsert(Payloads.toUser(data, seq))
        }
    }

    private suspend fun deleteLocal(entity: String, id: String) {
        when (entity) {
            "location_type" -> db.types().delete(id)
            "location" -> db.locations().delete(id)
            "item" -> {
                db.items().delete(id)
                db.search().delete(id)
            }
            "photo" -> {
                db.photos().delete(id)
                files.delete(id)
            }
            "ai_suggestion" -> db.suggestions().delete(id)
            "user" -> db.users().delete(id)
        }
    }

    /** Wipe the local mirror and start over with a full pull (after restore, for support). */
    suspend fun resetLocal() = mutex.withLock {
        db.clearAllTables()
        files.clearAll()
        prefs.resetSyncCursor()
    }
}
