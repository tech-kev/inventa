package de.techkev.inventa.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class LocationWithCount(
    val id: String,
    val number: Int?,
    val name: String,
    val typeId: String?,
    val parentId: String?,
    val itemCount: Int,
)

@Dao
interface LocationTypeDao {
    @Query("SELECT * FROM location_types ORDER BY position, name")
    fun observeAll(): Flow<List<LocationTypeEntity>>

    @Upsert
    suspend fun upsert(e: LocationTypeEntity)

    @Query("DELETE FROM location_types WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface LocationDao {
    @Query(
        """SELECT l.id, l.number, l.name, l.typeId, l.parentId,
           (SELECT COUNT(*) FROM items i WHERE i.locationId = l.id) AS itemCount
           FROM locations l ORDER BY COALESCE(l.number, 999999), l.createdAt"""
    )
    fun observeTree(): Flow<List<LocationWithCount>>

    @Query("SELECT * FROM locations ORDER BY COALESCE(number, 999999), createdAt")
    fun observeAll(): Flow<List<LocationEntity>>

    @Query("SELECT * FROM locations")
    suspend fun all(): List<LocationEntity>

    @Query("SELECT * FROM locations WHERE id = :id")
    fun observe(id: String): Flow<LocationEntity?>

    @Query("SELECT * FROM locations WHERE id = :id")
    suspend fun get(id: String): LocationEntity?

    @Query("SELECT * FROM locations WHERE tagToken = :token")
    suspend fun byToken(token: String): LocationEntity?

    @Query("SELECT * FROM locations WHERE nfcUid = :uid")
    suspend fun byNfcUid(uid: String): LocationEntity?

    @Query("SELECT * FROM locations WHERE parentId = :id ORDER BY COALESCE(number, 999999)")
    fun observeChildren(id: String): Flow<List<LocationEntity>>

    @Query("SELECT * FROM locations WHERE lastVisitedAt IS NOT NULL ORDER BY lastVisitedAt DESC LIMIT :limit")
    fun observeRecentlyVisited(limit: Int): Flow<List<LocationEntity>>

    @Query("SELECT * FROM locations WHERE lastVisitedAt IS NOT NULL ORDER BY lastVisitedAt DESC LIMIT 1")
    suspend fun lastVisited(): LocationEntity?

    @Query("SELECT MAX(number) FROM locations")
    fun observeMaxNumber(): Flow<Int?>

    @Query("UPDATE locations SET lastVisitedAt = :at WHERE id = :id")
    suspend fun markVisited(id: String, at: Long)

    @Upsert
    suspend fun upsert(e: LocationEntity)

    @Query("DELETE FROM locations WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ItemDao {
    @Query("SELECT * FROM items WHERE id = :id")
    fun observe(id: String): Flow<ItemEntity?>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun get(id: String): ItemEntity?

    @Query("SELECT * FROM items WHERE locationId = :locationId ORDER BY createdAt DESC")
    fun observeByLocation(locationId: String): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE locationId = :locationId")
    suspend fun byLocation(locationId: String): List<ItemEntity>

    @Query("SELECT * FROM items WHERE previousLocationId = :locationId")
    suspend fun byPreviousLocation(locationId: String): List<ItemEntity>

    @Query("SELECT * FROM items ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ItemEntity>>

    @Query("SELECT DISTINCT category FROM items WHERE category != '' ORDER BY category COLLATE NOCASE")
    fun observeCategories(): Flow<List<String>>

    /** Emits on every change of the items table (Room invalidates per table). */
    @Query("SELECT COUNT(*) FROM items")
    fun observeChanges(): Flow<Int>

    @Query("SELECT * FROM items WHERE id IN (:ids)")
    fun observeByIds(ids: List<String>): Flow<List<ItemEntity>>

    @Query("SELECT COUNT(*) FROM items WHERE status = 'ai_pending'")
    fun observePendingCount(): Flow<Int>

    /** Without a location and not taken out ("Ohne Ort"). */
    @Query("SELECT * FROM items WHERE locationId IS NULL AND checkedOutAt IS NULL ORDER BY createdAt DESC")
    fun observeUnplaced(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE checkedOutAt IS NOT NULL ORDER BY checkedOutAt DESC")
    fun observeCheckedOut(): Flow<List<ItemEntity>>

    /** AI suggestions waiting for confirmation (inbox), oldest first like the web inbox. */
    @Query("SELECT * FROM items WHERE status = 'suggested' ORDER BY createdAt")
    fun observeSuggested(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<ItemEntity>

    @Query("SELECT * FROM items")
    suspend fun all(): List<ItemEntity>

    @Upsert
    suspend fun upsert(e: ItemEntity)

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos WHERE itemId = :itemId ORDER BY position, createdAt")
    fun observeForItem(itemId: String): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE itemId = :itemId ORDER BY position, createdAt")
    suspend fun forItem(itemId: String): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE itemId IS NOT NULL ORDER BY position, createdAt")
    fun observeAllItemPhotos(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE itemId IN (:itemIds) ORDER BY position, createdAt")
    fun observeForItems(itemIds: List<String>): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE id = :id")
    suspend fun get(id: String): PhotoEntity?

    @Query("SELECT * FROM photos WHERE needsUpload = 1 ORDER BY createdAt")
    suspend fun pendingUploads(): List<PhotoEntity>

    @Query("SELECT COUNT(*) FROM photos WHERE needsUpload = 1")
    fun observePendingUploadCount(): Flow<Int>

    @Query("SELECT * FROM photos WHERE uploaded = 1 AND thumbPath IS NULL")
    suspend fun missingThumbs(): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE uploaded = 1 AND localPath IS NULL")
    suspend fun missingOriginals(): List<PhotoEntity>

    @Upsert
    suspend fun upsert(e: PhotoEntity)

    @Query("DELETE FROM photos WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SuggestionDao {
    @Query("SELECT * FROM suggestions WHERE itemId = :itemId ORDER BY createdAt DESC LIMIT 1")
    fun observeLatest(itemId: String): Flow<SuggestionEntity?>

    @Query(
        """SELECT s.* FROM suggestions s
           WHERE s.createdAt = (SELECT MAX(createdAt) FROM suggestions s2 WHERE s2.itemId = s.itemId)"""
    )
    fun observeLatestAll(): Flow<List<SuggestionEntity>>

    @Upsert
    suspend fun upsert(e: SuggestionEntity)

    @Query("DELETE FROM suggestions WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface UserDao {
    @Query("SELECT * FROM users")
    fun observeAll(): Flow<List<UserEntity>>

    @Upsert
    suspend fun upsert(e: UserEntity)

    @Query("DELETE FROM users WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox ORDER BY createdAt LIMIT :limit")
    suspend fun next(limit: Int): List<OutboxEntity>

    @Query("SELECT * FROM outbox WHERE `key` = :key")
    suspend fun get(key: String): OutboxEntity?

    @Query("SELECT COUNT(*) FROM outbox")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun count(): Int

    @Query("SELECT `key` FROM outbox")
    fun observeKeys(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(e: OutboxEntity)

    @Query("DELETE FROM outbox WHERE `key` = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM outbox WHERE `key` = :key AND opId = :opId")
    suspend fun deleteIfOp(key: String, opId: String): Int

    @Query("UPDATE outbox SET baseSeq = :seq WHERE `key` = :key")
    suspend fun rebase(key: String, seq: Long)

    @Query("UPDATE outbox SET attempts = attempts + 1, lastError = :error WHERE `key` = :key")
    suspend fun markFailed(key: String, error: String?)
}

@Dao
interface SearchDao {
    @Query("DELETE FROM item_search WHERE itemId = :itemId")
    suspend fun delete(itemId: String)

    @Insert
    suspend fun insert(e: ItemSearchEntity)

    @Query("DELETE FROM item_search")
    suspend fun clear()

    /** Prefix match via FTS; `query` like "lade* bosch*". */
    @Query("SELECT itemId FROM item_search WHERE item_search MATCH :query LIMIT :limit")
    suspend fun match(query: String, limit: Int): List<String>

    /** Substring fallback (German compounds: "lade" in "Akkuladegerät"). */
    @Query("SELECT itemId FROM item_search WHERE name LIKE :pattern OR body LIKE :pattern LIMIT :limit")
    suspend fun like(pattern: String, limit: Int): List<String>
}

@Dao
interface CaptureSessionDao {
    @Query("SELECT * FROM capture_sessions WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    fun observeOpen(): Flow<CaptureSessionEntity?>

    @Query("SELECT * FROM capture_sessions WHERE finishedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    suspend fun open(): CaptureSessionEntity?

    @Query("SELECT * FROM capture_sessions WHERE finishedAt IS NULL")
    suspend fun allOpen(): List<CaptureSessionEntity>

    @Query("SELECT * FROM capture_sessions WHERE id = :id")
    fun observe(id: String): Flow<CaptureSessionEntity?>

    @Query("SELECT * FROM capture_sessions WHERE id = :id")
    suspend fun get(id: String): CaptureSessionEntity?

    @Upsert
    suspend fun upsert(e: CaptureSessionEntity)

    @Query("DELETE FROM capture_sessions WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM capture_sessions WHERE finishedAt IS NOT NULL AND finishedAt < :before")
    suspend fun pruneFinished(before: Long)
}
