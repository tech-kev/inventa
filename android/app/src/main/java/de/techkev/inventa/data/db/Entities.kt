package de.techkev.inventa.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Local mirror of the server data. `seq` is the server version (0 = never
 * synced). Deleted rows are removed locally; tombstones only travel over the wire.
 */

@Entity(tableName = "location_types")
data class LocationTypeEntity(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String,
    val color: String,
    val position: Int,
    val seq: Long = 0,
)

@Entity(
    tableName = "locations",
    indices = [Index("parentId"), Index("tagToken", unique = true), Index("nfcUid")],
)
data class LocationEntity(
    @PrimaryKey val id: String,
    val number: Int? = null,
    val name: String = "",
    val typeId: String? = null,
    val parentId: String? = null,
    val note: String = "",
    val photoId: String? = null,
    val tagToken: String,
    val nfcUid: String? = null,
    val nfcPasswordHex: String? = null,
    val nfcPackHex: String? = null,
    /** Tag was written without write protection (offline); protect on next scan. */
    val protectPending: Boolean = false,
    val seq: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastVisitedAt: Long? = null,
)

@Entity(tableName = "items", indices = [Index("locationId"), Index("status"), Index("createdAt")])
data class ItemEntity(
    @PrimaryKey val id: String,
    val locationId: String? = null,
    val name: String = "",
    val description: String = "",
    val category: String = "",
    val quantity: Int = 1,
    val userNote: String = "",
    val status: String = "new",
    val tags: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val seq: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdBy: String? = null,
    /** Taken out of its location ("Entnommen"): locationId is null, previousLocationId is where it was. */
    val checkedOutAt: Long? = null,
    val checkedOutBy: String? = null,
    val checkoutReason: String = "",
    val previousLocationId: String? = null,
)

@Entity(tableName = "photos", indices = [Index("itemId"), Index("locationId")])
data class PhotoEntity(
    @PrimaryKey val id: String,
    val itemId: String? = null,
    val locationId: String? = null,
    val position: Int = 0,
    val sha256: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    /** Server has the file. */
    val uploaded: Boolean = false,
    /** Local original exists and still needs to be uploaded. */
    val needsUpload: Boolean = false,
    val localPath: String? = null,
    val thumbPath: String? = null,
    val seq: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "suggestions", indices = [Index("itemId")])
data class SuggestionEntity(
    @PrimaryKey val id: String,
    val itemId: String,
    val name: String = "",
    val description: String = "",
    val category: String = "",
    val tags: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val confidence: Double = 0.0,
    val model: String = "",
    val seq: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val seq: Long = 0,
)

/**
 * Pending change for the server. At most one entry per record (key = entity:id);
 * newer local edits replace the payload but keep the original base version.
 */
@Entity(tableName = "outbox", indices = [Index("createdAt")])
data class OutboxEntity(
    @PrimaryKey val key: String,
    val entity: String,
    val entityId: String,
    val op: String,
    val dataJson: String,
    val baseSeq: Long?,
    val opId: String,
    val clientUpdatedAt: Long,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
)

@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61, tokenizerArgs = ["remove_diacritics=2"], notIndexed = ["itemId"])
@Entity(tableName = "item_search")
data class ItemSearchEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Int = 0,
    val itemId: String,
    val name: String,
    val body: String,
)

/**
 * A capture run in one location. Local only (never synced): it lets the capture
 * flow survive a process death, including the item whose note sheet was open.
 */
@Entity(tableName = "capture_sessions")
data class CaptureSessionEntity(
    @PrimaryKey val id: String,
    val locationId: String,
    val startedAt: Long,
    val finishedAt: Long? = null,
    /** Item that still receives photos / has its note sheet open. */
    val currentItemId: String? = null,
    /** Captured items in capture order. */
    val itemIds: List<String> = emptyList(),
)
