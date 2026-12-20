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
    /** Server-wide tag password; missing on servers before v0.5.3. */
    @SerialName("nfc_password_hex") val nfcPasswordHex: String? = null,
    @SerialName("nfc_pack_hex") val nfcPackHex: String? = null,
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
    /** Login via Authentik; missing on servers before OIDC support. */
    val oidc: OidcOptions? = null,
)

@Serializable
data class OidcOptions(
    val enabled: Boolean = false,
    @SerialName("button_label") val buttonLabel: String = "Mit Authentik anmelden",
    /** OIDC_ONLY: the password login only works for admins (emergency access). */
    val only: Boolean = false,
)

@Serializable
data class OidcExchangeRequest(
    val code: String,
    val verifier: String,
    @SerialName("device_name") val deviceName: String,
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
    val stalled: Int = 0,
    val analyzable: Int = 0,
    @SerialName("estimated_cost_usd") val estimatedCostUsd: Double? = null,
    val trigger: String = "auto",
    val paused: Boolean = false,
    @SerialName("pause_reason") val pauseReason: String? = null,
    @SerialName("confirm_threshold") val confirmThreshold: Double = 0.85,
    @SerialName("batch_active_items") val batchActiveItems: Int = 0,
    /** "Jetzt analysieren" was pressed or a run is in progress. */
    val running: Boolean = false,
)

@Serializable
data class AnalyzeResponse(val queued: Int = 0, val message: String? = null)

@Serializable
data class ReanalyzeRequest(val hint: String = "")

@Serializable
data class PasswordChange(
    @SerialName("current_password") val currentPassword: String,
    @SerialName("new_password") val newPassword: String,
)

@Serializable
data class LabelRequest(
    @SerialName("location_ids") val locationIds: List<String>,
    val template: String? = null,
    @SerialName("start_position") val startPosition: Int = 1,
    val copies: Int = 1,
    val outline: Boolean = false,
)

@Serializable
data class AdminUser(
    val id: String,
    val username: String,
    @SerialName("display_name") val displayName: String = "",
    val role: String = "member",
    val disabled: Boolean = false,
    @SerialName("last_active") val lastActive: String? = null,
)

@Serializable
data class NewUser(
    val username: String,
    @SerialName("display_name") val displayName: String,
    val password: String,
    val role: String,
)

@Serializable
data class UserPatch(
    @SerialName("display_name") val displayName: String? = null,
    val role: String? = null,
    val disabled: Boolean? = null,
    val password: String? = null,
)

@Serializable
data class AdminDevice(
    val id: String,
    val name: String,
    val user: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_seen") val lastSeen: String? = null,
    @SerialName("revoked_at") val revokedAt: String? = null,
)

@Serializable
data class TypeBody(val name: String? = null, val icon: String? = null, val color: String? = null, val position: Int? = null)

@Serializable
data class BackupInfo(val name: String, @SerialName("size_bytes") val size: Long = 0, @SerialName("created_at") val createdAt: String? = null)

@Serializable
data class SystemCounts(val locations: Int = 0, val items: Int = 0, val photos: Int = 0, val users: Int = 0)

@Serializable
data class SystemInfo(val version: String = "", val counts: SystemCounts = SystemCounts(),
                      @SerialName("db_size_bytes") val dbSizeBytes: Long = 0)

@Serializable
data class MonthCost(val month: String, @SerialName("cost_usd") val costUsd: Double = 0.0, val jobs: Int = 0)

@Serializable
data class AiCosts(
    val months: List<MonthCost> = emptyList(),
    @SerialName("current_month_usd") val currentMonthUsd: Double = 0.0,
    @SerialName("budget_usd") val budgetUsd: Double = 0.0,
)

@Serializable
data class ActivityEntry(
    val id: Long,
    val user: String? = null,
    val action: String,
    val summary: String = "",
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class TrashList(
    @SerialName("retention_days") val retentionDays: Int = 30,
    val items: List<TrashItem> = emptyList(),
    val locations: List<TrashLocation> = emptyList(),
)

@Serializable
data class TrashItem(
    val id: String,
    val name: String = "",
    val category: String = "",
    @SerialName("photo_id") val photoId: String? = null,
    /** Path text where the item was ("Keller > #012 Box"). */
    val location: String = "",
    @SerialName("deleted_at") val deletedAt: String,
    @SerialName("deleted_by_name") val deletedByName: String? = null,
    @SerialName("purge_at") val purgeAt: String,
)

@Serializable
data class TrashLocation(
    val id: String,
    val label: String = "",
    @SerialName("type_id") val typeId: String? = null,
    val parent: String = "",
    @SerialName("deleted_at") val deletedAt: String,
    @SerialName("deleted_by_name") val deletedByName: String? = null,
    @SerialName("purge_at") val purgeAt: String,
)
