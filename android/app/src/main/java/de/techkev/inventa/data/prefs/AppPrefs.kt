package de.techkev.inventa.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "inventa")

data class Session(
    val serverUrl: String = "",
    val token: String? = null,
    val deviceId: String? = null,
    val userId: String? = null,
    val displayName: String = "",
    val role: String = "member",
    val baseUrl: String = "",
) {
    val loggedIn: Boolean get() = !token.isNullOrBlank() && serverUrl.isNotBlank()
}

/** Camera flash, cycled Auto → An → Aus on the capture screen. */
enum class FlashMode(val label: String) {
    Auto("Auto"), On("An"), Off("Aus");

    fun next(): FlashMode = entries[(ordinal + 1) % entries.size]
}

data class AppSettings(
    val photosWifiOnly: Boolean = true,
    /** Mirrors the server setting; refreshed on every sync. */
    val nfcWriteProtect: Boolean = true,
    /** Server-wide tag password (PWD, PACK), kept so tags can be protected offline. */
    val nfcPasswordHex: String? = null,
    val nfcPackHex: String? = null,
    /** This device only: false keeps the app in portrait. */
    val allowLandscape: Boolean = true,
)

@Singleton
class AppPrefs @Inject constructor(@ApplicationContext context: Context) {
    private val store = context.dataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private object K {
        val serverUrl = stringPreferencesKey("server_url")
        val token = stringPreferencesKey("token")
        val deviceId = stringPreferencesKey("device_id")
        val userId = stringPreferencesKey("user_id")
        val displayName = stringPreferencesKey("display_name")
        val role = stringPreferencesKey("role")
        val baseUrl = stringPreferencesKey("base_url")
        val lastSeq = longPreferencesKey("last_seq")
        val lastSync = longPreferencesKey("last_sync")
        val wifiOnly = booleanPreferencesKey("photos_wifi_only")
        val nfcProtect = booleanPreferencesKey("nfc_write_protect")
        val nfcPassword = stringPreferencesKey("nfc_password_hex")
        val nfcPack = stringPreferencesKey("nfc_pack_hex")
        val allowLandscape = booleanPreferencesKey("allow_landscape")
        val flash = stringPreferencesKey("camera_flash")
    }

    val session: StateFlow<Session> = store.data.map { p ->
        Session(
            serverUrl = p[K.serverUrl] ?: "",
            token = p[K.token],
            deviceId = p[K.deviceId],
            userId = p[K.userId],
            displayName = p[K.displayName] ?: "",
            role = p[K.role] ?: "member",
            baseUrl = p[K.baseUrl] ?: "",
        )
    }.stateIn(scope, SharingStarted.Eagerly, runBlocking { readSession() })

    // Read up front like the session: MainActivity needs the orientation before the first frame.
    val settings: StateFlow<AppSettings> = store.data.map(::settingsOf)
        .stateIn(scope, SharingStarted.Eagerly, runBlocking { settingsOf(store.data.first()) })

    val lastSync = store.data.map { it[K.lastSync] }

    val flashMode: StateFlow<FlashMode> = store.data.map { p ->
        FlashMode.entries.firstOrNull { it.name == p[K.flash] } ?: FlashMode.Auto
    }.stateIn(scope, SharingStarted.Eagerly, FlashMode.Auto)

    suspend fun setFlashMode(mode: FlashMode) {
        store.edit { it[K.flash] = mode.name }
    }

    private fun settingsOf(p: Preferences) =
        AppSettings(photosWifiOnly = p[K.wifiOnly] ?: true, nfcWriteProtect = p[K.nfcProtect] ?: true,
            nfcPasswordHex = p[K.nfcPassword], nfcPackHex = p[K.nfcPack], allowLandscape = p[K.allowLandscape] ?: true)

    private suspend fun readSession(): Session {
        val p = store.data.first()
        return Session(p[K.serverUrl] ?: "", p[K.token], p[K.deviceId], p[K.userId], p[K.displayName] ?: "",
            p[K.role] ?: "member", p[K.baseUrl] ?: "")
    }

    suspend fun saveLogin(serverUrl: String, token: String, deviceId: String, userId: String, displayName: String,
                          role: String, baseUrl: String) {
        store.edit {
            it[K.serverUrl] = serverUrl
            it[K.token] = token
            it[K.deviceId] = deviceId
            it[K.userId] = userId
            it[K.displayName] = displayName
            it[K.role] = role
            it[K.baseUrl] = baseUrl
        }
    }

    suspend fun updateProfile(displayName: String, role: String, baseUrl: String, nfcWriteProtect: Boolean,
                              nfcPasswordHex: String? = null, nfcPackHex: String? = null) {
        store.edit {
            it[K.nfcProtect] = nfcWriteProtect
            if (nfcPasswordHex != null && nfcPackHex != null) {
                it[K.nfcPassword] = nfcPasswordHex
                it[K.nfcPack] = nfcPackHex
            } else {
                it.remove(K.nfcPassword)
                it.remove(K.nfcPack)
            }
            it[K.displayName] = displayName
            it[K.role] = role
            it[K.baseUrl] = baseUrl
        }
    }

    suspend fun clearLogin() {
        store.edit {
            it.remove(K.token)
            it.remove(K.deviceId)
            it.remove(K.userId)
            it.remove(K.lastSeq)
            it.remove(K.lastSync)
        }
    }

    suspend fun lastSeq(): Long = store.data.first()[K.lastSeq] ?: 0L

    suspend fun setLastSeq(seq: Long) {
        store.edit { it[K.lastSeq] = seq }
    }

    suspend fun markSynced(at: Long) {
        store.edit { it[K.lastSync] = at }
    }

    suspend fun setPhotosWifiOnly(value: Boolean) {
        store.edit { it[K.wifiOnly] = value }
    }

    suspend fun setAllowLandscape(value: Boolean) {
        store.edit { it[K.allowLandscape] = value }
    }

    suspend fun resetSyncCursor() {
        store.edit { it.remove(K.lastSeq) }
    }
}
