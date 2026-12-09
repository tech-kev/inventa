package de.techkev.inventa.data

import de.techkev.inventa.data.api.AnalyzeResponse
import de.techkev.inventa.data.api.DeviceLoginRequest
import de.techkev.inventa.data.api.DeviceLoginResponse
import de.techkev.inventa.data.api.HistoryEntry
import de.techkev.inventa.data.api.InboxStats
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.api.MeResponse
import de.techkev.inventa.data.api.NfcPassword
import de.techkev.inventa.data.api.PullChange
import de.techkev.inventa.data.api.PullResponse
import de.techkev.inventa.data.api.PushRequest
import de.techkev.inventa.data.api.PushResponse
import de.techkev.inventa.data.api.PushResult
import de.techkev.inventa.data.api.SetupStatus
import de.techkev.inventa.data.api.UserDto
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException

/**
 * Minimal in-memory stand-in for the Inventa server sync API: versions by a
 * global seq, assigns location numbers, last-write-wins on stale base versions.
 */
class FakeServer : InventaApi {
    data class Row(val entity: String, val id: String, var seq: Long, var data: JsonObject?, var updatedAt: String)

    var online = true
    var seq = 0L
    val rows = LinkedHashMap<String, Row>()
    val uploads = LinkedHashMap<String, Long>()
    val pushedOps = ArrayList<String>()
    private var nextNumber = 1

    private fun check() {
        if (!online) throw IOException("offline")
    }

    fun serverEdit(entity: String, id: String, changes: Map<String, JsonElement>, at: String = "2100-01-01T00:00:00Z") {
        val row = rows["$entity:$id"]!!
        row.seq = ++seq
        row.data = JsonObject(row.data!! + changes + ("seq" to JsonPrimitive(row.seq)))
        row.updatedAt = at
    }

    fun serverDelete(entity: String, id: String) {
        val row = rows["$entity:$id"]!!
        row.seq = ++seq
        row.data = null
    }

    override suspend fun push(body: PushRequest): PushResponse {
        check()
        val results = body.ops.map { op ->
            pushedOps.add("${op.entity}:${op.op}")
            val key = "${op.entity}:${op.id}"
            val existing = rows[key]
            if (existing != null && op.baseSeq != existing.seq && existing.updatedAt > op.clientUpdatedAt) {
                return@map PushResult(op.opId, "conflict_server_won", op.entity, op.id, existing.seq, existing.data)
            }
            val status = if (existing != null && op.baseSeq != existing.seq) "conflict_client_won" else "applied"
            if (op.op == "delete") {
                val row = existing ?: Row(op.entity, op.id, 0, null, op.clientUpdatedAt).also { rows[key] = it }
                row.seq = ++seq
                row.data = null
                return@map PushResult(op.opId, status, op.entity, op.id, row.seq, null, deleted = true)
            }
            val s = ++seq
            var data = JsonObject(op.data + mapOf("id" to JsonPrimitive(op.id), "seq" to JsonPrimitive(s)))
            if (op.entity == "location") {
                val number = existing?.data?.get("number") ?: JsonPrimitive(nextNumber++)
                data = JsonObject(data + ("number" to number))
            }
            if (op.entity == "item") {
                val status0 = existing?.data?.get("status")?.jsonPrimitive?.content ?: "new"
                data = JsonObject(data + ("status" to JsonPrimitive(op.data["status"]?.jsonPrimitive?.content ?: status0)))
            }
            rows[key] = Row(op.entity, op.id, s, data, op.clientUpdatedAt)
            PushResult(op.opId, status, op.entity, op.id, s, data)
        }
        return PushResponse(results)
    }

    override suspend fun pull(since: Long, limit: Int): PullResponse {
        check()
        val changes = rows.values.filter { it.seq > since }.sortedBy { it.seq }.take(limit)
            .map { PullChange(it.entity, it.id, it.seq, deleted = it.data == null, data = it.data) }
        return PullResponse(changes, changes.lastOrNull()?.seq ?: since, hasMore = false)
    }

    override suspend fun uploadPhoto(id: String, body: RequestBody): ResponseBody {
        check()
        uploads[id] = body.contentLength()
        val row = rows["photo:$id"] ?: throw IllegalStateException("unknown photo")
        row.seq = ++seq
        row.data = JsonObject(row.data!! + ("uploaded" to JsonPrimitive(true)))
        return "{}".toResponseBody()
    }

    override suspend fun me(): MeResponse {
        check()
        return MeResponse(UserDto("u1", "admin", "Admin", "admin"), "d1", "https://inventa.example.org", true)
    }

    override suspend fun downloadPhoto(id: String, variant: String): ResponseBody {
        check()
        return ByteArray(10).toResponseBody()
    }

    override suspend fun setupStatus() = SetupStatus(true)
    override suspend fun deviceLogin(url: String, body: DeviceLoginRequest) = DeviceLoginResponse("t", "d1", UserDto("u1"))
    override suspend fun deviceLogout() {}
    override suspend fun nfcPassword(token: String) = NfcPassword("01020304", "4956")
    override suspend fun itemHistory(id: String) = emptyList<HistoryEntry>()
    override suspend fun inboxStats() = InboxStats()
    override suspend fun analyzeNow() = AnalyzeResponse()
}
