package de.techkev.inventa.data.api

import okhttp3.RequestBody
import okhttp3.ResponseBody
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming
import retrofit2.http.Url

interface InventaApi {
    @GET("api/setup/status")
    suspend fun setupStatus(): SetupStatus

    /** Absolute URL: at login the server is not configured yet. */
    @GET
    suspend fun setupStatusAt(@Url url: String): SetupStatus

    /** Absolute URL: at login the server is not configured yet. */
    @POST
    suspend fun deviceLogin(@Url url: String, @Body body: DeviceLoginRequest): DeviceLoginResponse

    /** One-time code from the Authentik login (see OidcLogin) → device token, like deviceLogin. */
    @POST
    suspend fun oidcExchange(@Url url: String, @Body body: OidcExchangeRequest): DeviceLoginResponse

    @POST("api/auth/device/logout")
    suspend fun deviceLogout()

    @GET("api/auth/me")
    suspend fun me(): MeResponse

    @GET("api/sync/pull")
    suspend fun pull(@Query("since") since: Long, @Query("limit") limit: Int = 500): PullResponse

    @POST("api/sync/push")
    suspend fun push(@Body body: PushRequest): PushResponse

    @PUT("api/photos/{id}")
    suspend fun uploadPhoto(@Path("id") id: String, @Body body: RequestBody): ResponseBody

    @Streaming
    @GET("api/photos/{id}/{variant}")
    suspend fun downloadPhoto(@Path("id") id: String, @Path("variant") variant: String): ResponseBody

    @GET("api/nfc/password")
    suspend fun nfcPassword(@Query("token") token: String): NfcPassword

    @GET("api/items/{id}/history")
    suspend fun itemHistory(@Path("id") id: String): List<HistoryEntry>

    @GET("api/inbox/stats")
    suspend fun inboxStats(): InboxStats

    @POST("api/inbox/analyze")
    suspend fun analyzeNow(): AnalyzeResponse

    /** "Neu identifizieren": fresh AI analysis, optionally with a hint. */
    @POST("api/items/{id}/reanalyze")
    suspend fun reanalyze(@Path("id") id: String, @Body body: ReanalyzeRequest): ResponseBody

    // --- trash ------------------------------------------------------------------

    @GET("api/trash")
    suspend fun trash(): TrashList

    /** `kind`: "items" or "locations". */
    @POST("api/trash/{kind}/{id}/restore")
    suspend fun restoreFromTrash(@Path("kind") kind: String, @Path("id") id: String): ResponseBody

    @DELETE("api/trash/{kind}/{id}")
    suspend fun purgeFromTrash(@Path("kind") kind: String, @Path("id") id: String): ResponseBody

    @DELETE("api/trash")
    suspend fun emptyTrash(): ResponseBody

    @POST("api/auth/password")
    suspend fun changePassword(@Body body: PasswordChange): ResponseBody

    @Streaming
    @POST("api/labels/pdf")
    suspend fun labelsPdf(@Body body: LabelRequest): ResponseBody

    @GET("api/labels/templates")
    suspend fun labelTemplates(): JsonObject

    // --- administration (admins only) -------------------------------------------

    @GET("api/admin/settings")
    suspend fun adminSettings(): JsonObject

    @PATCH("api/admin/settings")
    suspend fun patchSettings(@Body body: JsonObject): JsonObject

    @GET("api/admin/users")
    suspend fun users(): List<AdminUser>

    @POST("api/admin/users")
    suspend fun createUser(@Body body: NewUser): AdminUser

    @PATCH("api/admin/users/{id}")
    suspend fun updateUser(@Path("id") id: String, @Body body: UserPatch): AdminUser

    @DELETE("api/admin/users/{id}")
    suspend fun deleteUser(@Path("id") id: String): ResponseBody

    @GET("api/admin/devices")
    suspend fun devices(): List<AdminDevice>

    @DELETE("api/admin/devices/{id}")
    suspend fun revokeDevice(@Path("id") id: String): ResponseBody

    @POST("api/location-types")
    suspend fun createType(@Body body: TypeBody): JsonObject

    @PATCH("api/location-types/{id}")
    suspend fun updateType(@Path("id") id: String, @Body body: TypeBody): JsonObject

    @DELETE("api/location-types/{id}")
    suspend fun deleteType(@Path("id") id: String): ResponseBody

    @GET("api/admin/backups")
    suspend fun backups(): List<BackupInfo>

    @POST("api/admin/backups")
    suspend fun createBackup(): JsonObject

    @GET("api/admin/system")
    suspend fun system(): SystemInfo

    @GET("api/admin/ai/costs")
    suspend fun aiCosts(): AiCosts

    @GET("api/admin/activity")
    suspend fun activity(@Query("limit") limit: Int = 100): List<ActivityEntry>
}
