package de.techkev.inventa.data.repo

import androidx.room.withTransaction
import de.techkev.inventa.core.Ids
import de.techkev.inventa.data.db.InventaDatabase
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.ItemSearchEntity
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.db.OutboxEntity
import de.techkev.inventa.data.db.PhotoEntity
import de.techkev.inventa.data.prefs.AppPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

class CycleException : IllegalArgumentException("Ein Ort kann nicht in sich selbst oder einen seiner Unterorte verschoben werden.")

/**
 * All local writes go through here: the Room row changes immediately (the UI
 * never waits for the network) and the change is queued in the outbox.
 */
@Singleton
class InventoryRepository @Inject constructor(
    private val db: InventaDatabase,
    private val prefs: AppPrefs,
    private val files: PhotoFiles,
    private val trigger: SyncTrigger,
) {
    private val locations = db.locations()
    private val items = db.items()
    private val photos = db.photos()
    private val outbox = db.outbox()

    // --- reads ------------------------------------------------------------------

    fun observeLocation(id: String) = locations.observe(id)
    fun observeChildren(id: String) = locations.observeChildren(id)
    fun observeItemsIn(locationId: String) = items.observeByLocation(locationId)
    fun observeItem(id: String) = items.observe(id)
    fun observePhotos(itemId: String) = photos.observeForItem(itemId)
    fun observeRecent(limit: Int = 24) = items.observeRecent(limit)
    fun observeRecentlyVisited(limit: Int = 8) = locations.observeRecentlyVisited(limit)
    fun observeTree() = locations.observeTree()
    fun observeAllLocations() = locations.observeAll()
    fun observeTypes() = db.types().observeAll()
    fun observeAllItemPhotos() = photos.observeAllItemPhotos()
    fun observeCategories() = items.observeCategories()
    fun observeItemChanges() = items.observeChanges()
    fun observeItems(ids: List<String>) = items.observeByIds(ids)
    fun observePhotosFor(itemIds: List<String>) = photos.observeForItems(itemIds)
    fun observeOutboxKeys() = outbox.observeKeys()
    fun observeMaxNumber() = locations.observeMaxNumber()
    fun observeAiPendingCount() = items.observePendingCount()
    fun observeLatestSuggestion(itemId: String) = db.suggestions().observeLatest(itemId)
    fun observeLatestSuggestions() = db.suggestions().observeLatestAll()
    fun observeUsers() = db.users().observeAll()
    fun observeUnplaced() = items.observeUnplaced()
    fun observeCheckedOut() = items.observeCheckedOut()
    fun observeSuggested() = items.observeSuggested()

    suspend fun location(id: String) = locations.get(id)
    suspend fun allLocations() = locations.all()
    suspend fun item(id: String) = items.get(id)
    suspend fun locationByToken(token: String) = locations.byToken(token)
    suspend fun locationByNfcUid(uid: String) = locations.byNfcUid(uid)
    suspend fun markVisited(id: String) = locations.markVisited(id, System.currentTimeMillis())
    suspend fun lastVisited() = locations.lastVisited()
    suspend fun photosFor(itemId: String) = photos.forItem(itemId)

    suspend fun path(locationId: String?): List<LocationEntity> {
        val out = ArrayList<LocationEntity>()
        val seen = HashSet<String>()
        var cur = locationId?.let { locations.get(it) }
        while (cur != null && seen.add(cur.id)) {
            out.add(0, cur)
            cur = cur.parentId?.let { locations.get(it) }
        }
        return out
    }

    // --- outbox -----------------------------------------------------------------

    private suspend fun enqueue(entity: String, id: String, op: String, data: JsonObject, baseSeq: Long?) {
        val key = "$entity:$id"
        val now = System.currentTimeMillis()
        val existing = outbox.get(key)
        if (op == "delete" && existing != null && existing.baseSeq == null && existing.op == "upsert") {
            // Created and deleted before the server ever saw it.
            outbox.delete(key)
            return
        }
        // Optional keys of the pending version (tag token, confirm, checkout) survive a newer edit.
        val merged = if (op == "upsert" && existing?.op == "upsert") {
            val old = runCatching { Json.parseToJsonElement(existing.dataJson).jsonObject }.getOrNull()
            if (old != null) JsonObject(old + data) else data
        } else data
        outbox.put(
            OutboxEntity(
                key = key,
                entity = entity,
                entityId = id,
                op = op,
                dataJson = merged.toString(),
                // The server has not seen the earlier pending version, so keep its base.
                baseSeq = existing?.baseSeq ?: baseSeq,
                opId = Ids.uuid7(),
                clientUpdatedAt = now,
                createdAt = existing?.createdAt ?: now,
            )
        )
    }

    private fun base(seq: Long): Long? = seq.takeIf { it > 0 }

    private fun userId() = prefs.session.value.userId

    // --- locations ----------------------------------------------------------------

    suspend fun createLocation(name: String, typeId: String?, parentId: String?, note: String = ""): LocationEntity {
        val loc = LocationEntity(
            id = Ids.uuid7(), name = name.trim(), typeId = typeId, parentId = parentId, note = note,
            tagToken = Ids.tagToken(), lastVisitedAt = System.currentTimeMillis(),
        )
        db.withTransaction {
            locations.upsert(loc)
            enqueue("location", loc.id, "upsert", Payloads.location(loc, includeToken = true), null)
        }
        trigger.changed()
        return loc
    }

    suspend fun updateLocation(updated: LocationEntity) {
        db.withTransaction {
            val current = locations.get(updated.id) ?: return@withTransaction
            if (updated.parentId != current.parentId) checkParent(updated.id, updated.parentId)
            val row = updated.copy(updatedAt = System.currentTimeMillis())
            locations.upsert(row)
            enqueue("location", row.id, "upsert", Payloads.location(row, includeToken = row.seq == 0L), base(current.seq))
            reindexLocationSubtree(row.id)
        }
        trigger.changed()
    }

    suspend fun moveLocation(id: String, parentId: String?) {
        val loc = locations.get(id) ?: return
        updateLocation(loc.copy(parentId = parentId))
    }

    private suspend fun checkParent(id: String, parentId: String?) {
        var cur = parentId
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur)) {
            if (cur == id) throw CycleException()
            cur = locations.get(cur)?.parentId
        }
    }

    /**
     * Mirrors the server: contents move one level up. If the server never saw this location
     * (created offline), it cannot do that itself: the pending creates of its contents still
     * point here and would be rejected. So the move is queued for them explicitly.
     */
    suspend fun deleteLocation(id: String) {
        db.withTransaction {
            val loc = locations.get(id) ?: return@withTransaction
            val unsynced = loc.seq == 0L
            locations.all().filter { it.parentId == id }.forEach {
                val row = it.copy(parentId = loc.parentId)
                locations.upsert(row)
                if (unsynced) enqueue("location", row.id, "upsert", Payloads.location(row, includeToken = row.seq == 0L), base(it.seq))
            }
            items.byLocation(id).forEach {
                val row = it.copy(locationId = loc.parentId)
                items.upsert(row)
                if (unsynced) enqueue("item", row.id, "upsert", Payloads.item(row), base(it.seq))
                reindex(it.id)
            }
            items.byPreviousLocation(id).forEach {
                val row = it.copy(previousLocationId = loc.parentId)
                items.upsert(row)
                if (unsynced) enqueue("item", row.id, "upsert", Payloads.item(row, checkout = true), base(it.seq))
                reindex(it.id)
            }
            locations.delete(id)
            enqueue("location", id, "delete", JsonObject(emptyMap()), base(loc.seq))
        }
        trigger.changed()
    }

    /** After writing an NFC tag. The UID moves away from any other location. */
    suspend fun assignNfcUid(locationId: String, uid: String, protectPending: Boolean) {
        db.withTransaction {
            locations.byNfcUid(uid)?.takeIf { it.id != locationId }?.let { other ->
                val cleared = other.copy(nfcUid = null)
                locations.upsert(cleared)
                enqueue("location", other.id, "upsert", Payloads.location(cleared, other.seq == 0L), base(other.seq))
            }
            val loc = locations.get(locationId) ?: return@withTransaction
            val row = loc.copy(nfcUid = uid, protectPending = protectPending)
            locations.upsert(row)
            enqueue("location", row.id, "upsert", Payloads.location(row, row.seq == 0L), base(loc.seq))
        }
        trigger.changed()
    }

    suspend fun setProtectPending(locationId: String, pending: Boolean) {
        locations.get(locationId)?.let { locations.upsert(it.copy(protectPending = pending)) }
    }

    // --- items ------------------------------------------------------------------

    suspend fun createItem(locationId: String?, note: String = "", quantity: Int = 1): ItemEntity {
        val item = ItemEntity(
            id = Ids.uuid7(), locationId = locationId, userNote = note.trim(), quantity = quantity.coerceAtLeast(0),
            createdBy = userId(),
        )
        db.withTransaction {
            items.upsert(item)
            enqueue("item", item.id, "upsert", Payloads.item(item), null)
            reindex(item.id)
        }
        trigger.changed()
        return item
    }

    suspend fun updateItem(updated: ItemEntity) {
        db.withTransaction {
            val current = items.get(updated.id) ?: return@withTransaction
            val row = updated.copy(updatedAt = System.currentTimeMillis())
            items.upsert(row)
            enqueue("item", row.id, "upsert", Payloads.item(row), base(current.seq))
            reindex(row.id)
        }
        trigger.changed()
    }

    /** "Entnehmen": the item leaves its location; the old one is remembered for putting it back. */
    suspend fun checkout(id: String, reason: String) {
        db.withTransaction {
            val current = items.get(id) ?: return@withTransaction
            val out = current.checkedOutAt != null
            val row = current.copy(checkedOutAt = current.checkedOutAt ?: System.currentTimeMillis(),
                checkedOutBy = if (out) current.checkedOutBy else userId(),
                checkoutReason = reason.trim().replace(Regex("\\s+"), " ").take(300),
                locationId = null, previousLocationId = if (out) current.previousLocationId else current.locationId,
                updatedAt = System.currentTimeMillis())
            items.upsert(row)
            enqueue("item", row.id, "upsert", Payloads.item(row, checkout = true), base(current.seq))
            reindex(row.id)
        }
        trigger.changed()
    }

    /** "Wieder einlagern" where it was before, or into `locationId` when `move` is set. */
    suspend fun checkin(id: String, locationId: String? = null, move: Boolean = false) {
        db.withTransaction {
            val current = items.get(id) ?: return@withTransaction
            val back = current.previousLocationId?.takeIf { locations.get(it) != null }
            val row = current.copy(checkedOutAt = null, checkedOutBy = null, checkoutReason = "", previousLocationId = null,
                locationId = if (move) locationId else back, updatedAt = System.currentTimeMillis())
            items.upsert(row)
            enqueue("item", row.id, "upsert", Payloads.item(row, checkout = true), base(current.seq))
            reindex(row.id)
        }
        trigger.changed()
    }

    suspend fun moveItem(id: String, locationId: String?) {
        val item = items.get(id) ?: return
        // Moving a taken-out item somewhere puts it back there.
        if (item.checkedOutAt != null && locationId != null) checkin(id, locationId, move = true)
        else updateItem(item.copy(locationId = locationId))
    }

    suspend fun deleteItem(id: String) {
        db.withTransaction {
            val item = items.get(id) ?: return@withTransaction
            photos.forItem(id).forEach {
                photos.delete(it.id)
                outbox.delete("photo:${it.id}")
                files.delete(it.id)
            }
            items.delete(id)
            db.search().delete(id)
            enqueue("item", id, "delete", JsonObject(emptyMap()), base(item.seq))
        }
        trigger.changed()
    }

    /** Takes over the (possibly edited) AI suggestion and confirms the item. */
    suspend fun confirm(item: ItemEntity) = updateItem(item.copy(status = "confirmed"))

    // --- photos -----------------------------------------------------------------

    /** `file` must already be in PhotoFiles.original(photoId) or will be moved there. */
    suspend fun addPhoto(itemId: String, photoId: String, file: File): PhotoEntity {
        val target = files.original(photoId)
        if (file.absolutePath != target.absolutePath) {
            file.copyTo(target, overwrite = true)
            file.delete()
        }
        val position = photos.forItem(itemId).size
        val photo = PhotoEntity(
            id = photoId, itemId = itemId, position = position, sha256 = files.sha256(target),
            needsUpload = true, localPath = target.absolutePath,
        )
        db.withTransaction {
            photos.upsert(photo)
            enqueue("photo", photo.id, "upsert", Payloads.photo(photo), null)
        }
        trigger.changed()
        return photo
    }

    /** Moves a photo to the front; it becomes the item's main photo (also for the AI). */
    suspend fun makeMainPhoto(photoId: String) {
        db.withTransaction {
            val photo = photos.get(photoId) ?: return@withTransaction
            val itemId = photo.itemId ?: return@withTransaction
            val ordered = listOf(photo) + photos.forItem(itemId).filter { it.id != photoId }
            ordered.forEachIndexed { i, p ->
                if (p.position != i) {
                    val row = p.copy(position = i)
                    photos.upsert(row)
                    enqueue("photo", row.id, "upsert", Payloads.photo(row), base(p.seq))
                }
            }
        }
        trigger.changed()
    }

    /** Removes one photo; a photo the server never saw simply disappears from the outbox. */
    suspend fun deletePhoto(photoId: String) {
        db.withTransaction {
            val photo = photos.get(photoId) ?: return@withTransaction
            photos.delete(photoId)
            files.delete(photoId)
            enqueue("photo", photoId, "delete", JsonObject(emptyMap()), base(photo.seq))
            photo.itemId?.let { itemId ->
                photos.forItem(itemId).forEachIndexed { i, p -> if (p.position != i) photos.upsert(p.copy(position = i)) }
            }
        }
        trigger.changed()
    }

    // --- search -----------------------------------------------------------------

    suspend fun reindex(itemId: String) {
        val search = db.search()
        search.delete(itemId)
        val item = items.get(itemId) ?: return
        // Taken-out items stay findable by the place they came from.
        val pathText = path(item.locationId ?: item.previousLocationId).joinToString(" ") { "${it.name} ${de.techkev.inventa.core.formatNumber(it.number)}" }
        val body = listOf(item.description, item.category, item.tags.joinToString(" "), item.synonyms.joinToString(" "),
            item.userNote, pathText).joinToString(" ")
        search.insert(ItemSearchEntity(itemId = itemId, name = item.name, body = body))
    }

    suspend fun reindexLocationSubtree(locationId: String) {
        val all = locations.all()
        val ids = HashSet<String>().apply { add(locationId) }
        var grew = true
        while (grew) {
            grew = false
            for (l in all) if (l.parentId in ids && ids.add(l.id)) grew = true
        }
        for (id in ids) for (it in items.byLocation(id)) reindex(it.id)
    }

    suspend fun reindexAll() {
        db.search().clear()
        items.all().forEach { reindex(it.id) }
    }

    /**
     * Full-text search (name, tags, synonyms, note, path; prefix and substring)
     * combined with the filter sheet and an optional scope (a location subtree).
     * Without a term, all items matching the filters are returned, newest first.
     */
    suspend fun search(
        query: String,
        filter: SearchFilter = SearchFilter(),
        scopeId: String? = null,
        limit: Int = 50,
        now: Long = System.currentTimeMillis(),
    ): List<ItemEntity> {
        val terms = query.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        if (terms.isEmpty() && filter.isEmpty && scopeId == null) return emptyList()
        val candidates = if (terms.isEmpty()) items.all().sortedByDescending { it.createdAt } else textMatches(terms, 1000)
        if (filter.isEmpty && scopeId == null) return candidates.take(limit)
        val all = locations.all()
        val scope = scopeId?.let { SearchFilter.subtree(it, all) }
        val rootOf = SearchFilter.roots(all)
        return candidates.asSequence().filter { SearchFilter.matches(it, filter, scope, rootOf, now) }.take(limit).toList()
    }

    private suspend fun textMatches(terms: List<String>, limit: Int): List<ItemEntity> {
        val search = db.search()
        val fts = runCatching { search.match(terms.joinToString(" ") { "$it*" }, limit) }.getOrDefault(emptyList())
        // Substring fallback for every term (all must match).
        var like: Set<String>? = null
        for (t in terms) {
            val hits = search.like("%$t%", 500).toSet()
            like = like?.intersect(hits) ?: hits
        }
        val ids = LinkedHashSet<String>().apply {
            addAll(fts)
            addAll(like.orEmpty())
        }.take(limit)
        val byId = items.byIds(ids).associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    fun observeOutboxCount(): Flow<Int> = outbox.observeCount()
    fun observePendingUploads(): Flow<Int> = photos.observePendingUploadCount()
}
