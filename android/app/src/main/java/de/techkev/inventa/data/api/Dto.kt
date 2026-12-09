package de.techkev.inventa.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class DeviceLoginRequest(
    val username: String,
    val password: String,
    @SerialName("device_name") val deviceName: String,
)

@Serializable
data class UserDto(
    val id: String,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    val role: String = "member",
)

@Serializable
data class DeviceLoginResponse(
    val token: String,
    @SerialName("device_id") val deviceId: String,
    val user: UserDto,
)

@Serializable
data class MeResponse(
    val user: UserDto,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("base_url") val baseUrl: String = "",
    @SerialName("nfc_write_protect") val nfcWriteProtect: Boolean = true,
)

@Serializable
data class NfcPassword(
    @SerialName("password_hex") val passwordHex: String,
    @SerialName("pack_hex") val packHex: String,
)

@Serializable
data class SetupStatus(
    @SerialName("setup_complete") val setupComplete: Boolean,
    val version: String = "",
)

@Serializable
data class PullChange(
    val entity: String,
    val id: String,
    val seq: Long,
    val deleted: Boolean = false,
    val data: JsonObject? = null,
)

@Serializable
data class PullResponse(
    val changes: List<PullChange>,
    @SerialName("next_since") val nextSince: Long,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
data class PushOp(
    @SerialName("op_id") val opId: String,
    val entity: String,
    val op: String,
    val id: String,
    val data: JsonObject,
    @SerialName("base_seq") val baseSeq: Long?,
    @SerialName("client_updated_at") val clientUpdatedAt: String,
)

@Serializable
data class PushRequest(val ops: List<PushOp>)

@Serializable
data class PushResult(
    @SerialName("op_id") val opId: String = "",
    val status: String,
    val entity: String = "",
    val id: String = "",
    val seq: Long? = null,
    val data: JsonObject? = null,
    val deleted: Boolean = false,
    val error: String? = null,
)

@Serializable
data class PushResponse(val results: List<PushResult>)

@Serializable
data class HistoryEntry(
    val id: Long,
    val action: String,
    val summary: String = "",
    val user: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class InboxStats(
    val pending: Int = 0,
    @SerialName("estimated_cost_usd") val estimatedCostUsd: Double? = null,
    val trigger: String = "auto",
    val paused: Boolean = false,
    @SerialName("pause_reason") val pauseReason: String? = null,
    @SerialName("confirm_threshold") val confirmThreshold: Double = 0.85,
)

@Serializable
data class AnalyzeResponse(val queued: Int = 0, val message: String? = null)
