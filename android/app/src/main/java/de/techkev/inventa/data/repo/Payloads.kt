package de.techkev.inventa.data.repo

import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.db.LocationTypeEntity
import de.techkev.inventa.data.db.PhotoEntity
import de.techkev.inventa.data.db.SuggestionEntity
import de.techkev.inventa.data.db.UserEntity
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant

/** Mapping between Room rows and the JSON used by the sync API. */
object Payloads {
    fun location(e: LocationEntity, includeToken: Boolean): JsonObject = buildJsonObject {
        put("name", e.name)
        put("type_id", e.typeId)
        put("parent_id", e.parentId)
        put("note", e.note)
        put("photo_id", e.photoId)
        put("nfc_uid", e.nfcUid)
        if (includeToken) put("tag_token", e.tagToken)
    }

    /** `checkout` adds the "Entnommen" fields; only sent when that state changes, so edits never undo it. */
    fun item(e: ItemEntity, checkout: Boolean = false): JsonObject = buildJsonObject {
        put("location_id", e.locationId)
        put("name", e.name)
        put("description", e.description)
        put("category", e.category)
        put("quantity", e.quantity)
        put("user_note", e.userNote)
        put("tags", JsonArray(e.tags.map(::JsonPrimitive)))
        put("synonyms", JsonArray(e.synonyms.map(::JsonPrimitive)))
        if (e.status == "confirmed") put("status", "confirmed")
        if (checkout) {
            put("checked_out_at", e.checkedOutAt?.let(::iso))
            put("checkout_reason", e.checkoutReason)
            // Only used by the server when it creates the item with this op (captured and taken out
            // before the first sync): location_id is already null then, so it needs the place to remember.
            put("previous_location_id", e.previousLocationId)
        }
    }

    fun photo(e: PhotoEntity): JsonObject = buildJsonObject {
        put("item_id", e.itemId)
        put("location_id", e.locationId)
        put("position", e.position)
        put("sha256", e.sha256)
    }

    fun type(e: LocationTypeEntity): JsonObject = buildJsonObject {
        put("name", e.name)
        put("icon", e.icon)
        put("color", e.color)
        put("position", e.position)
    }

    // --- server -> local -------------------------------------------------------

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.list(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()

    fun time(value: String?): Long? = value?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

    fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    fun toType(d: JsonObject, seq: Long) = LocationTypeEntity(
        id = d.str("id")!!, name = d.str("name") ?: "", icon = d.str("icon") ?: "package",
        color = d.str("color") ?: "#64748b", position = d.int("position") ?: 0, seq = seq,
    )

    fun toLocation(d: JsonObject, seq: Long, local: LocationEntity?) = LocationEntity(
        id = d.str("id")!!,
        number = d.int("number"),
        name = d.str("name") ?: "",
        typeId = d.str("type_id"),
        parentId = d.str("parent_id"),
        note = d.str("note") ?: "",
        photoId = d.str("photo_id"),
        tagToken = d.str("tag_token") ?: local?.tagToken ?: "",
        nfcUid = d.str("nfc_uid"),
        nfcPasswordHex = d.str("nfc_password_hex") ?: local?.nfcPasswordHex,
        nfcPackHex = d.str("nfc_pack_hex") ?: local?.nfcPackHex,
        protectPending = local?.protectPending ?: false,
        seq = seq,
        createdAt = time(d.str("created_at")) ?: local?.createdAt ?: System.currentTimeMillis(),
        updatedAt = time(d.str("updated_at")) ?: System.currentTimeMillis(),
        lastVisitedAt = local?.lastVisitedAt,
    )

    fun toItem(d: JsonObject, seq: Long) = ItemEntity(
        id = d.str("id")!!,
        locationId = d.str("location_id"),
        name = d.str("name") ?: "",
        description = d.str("description") ?: "",
        category = d.str("category") ?: "",
        quantity = d.int("quantity") ?: 1,
        userNote = d.str("user_note") ?: "",
        status = d.str("status") ?: "new",
        tags = d.list("tags"),
        synonyms = d.list("synonyms"),
        seq = seq,
        createdAt = time(d.str("created_at")) ?: System.currentTimeMillis(),
        updatedAt = time(d.str("updated_at")) ?: System.currentTimeMillis(),
        createdBy = d.str("created_by"),
        checkedOutAt = time(d.str("checked_out_at")),
        checkedOutBy = d.str("checked_out_by"),
        checkoutReason = d.str("checkout_reason") ?: "",
        previousLocationId = d.str("previous_location_id"),
    )

    fun toPhoto(d: JsonObject, seq: Long, local: PhotoEntity?) = PhotoEntity(
        id = d.str("id")!!,
        itemId = d.str("item_id"),
        locationId = d.str("location_id"),
        position = d.int("position") ?: 0,
        sha256 = d.str("sha256") ?: local?.sha256,
        width = d.int("width"),
        height = d.int("height"),
        uploaded = d.bool("uploaded") ?: false,
        needsUpload = local?.needsUpload ?: false,
        localPath = local?.localPath,
        thumbPath = local?.thumbPath,
        seq = seq,
        createdAt = time(d.str("created_at")) ?: local?.createdAt ?: System.currentTimeMillis(),
    )

    fun toSuggestion(d: JsonObject, seq: Long) = SuggestionEntity(
        id = d.str("id")!!,
        itemId = d.str("item_id")!!,
        name = d.str("name") ?: "",
        description = d.str("description") ?: "",
        category = d.str("category") ?: "",
        tags = d.list("tags"),
        synonyms = d.list("synonyms"),
        confidence = d.double("confidence") ?: 0.0,
        model = d.str("model") ?: "",
        seq = seq,
        createdAt = time(d.str("created_at")) ?: System.currentTimeMillis(),
    )

    fun toUser(d: JsonObject, seq: Long) = UserEntity(id = d.str("id")!!, displayName = d.str("display_name") ?: "", seq = seq)

    fun numberOf(d: JsonObject?): Int? = d?.int("number")

    @Suppress("unused")
    private fun JsonElement.asString() = jsonPrimitive.contentOrNull
}
