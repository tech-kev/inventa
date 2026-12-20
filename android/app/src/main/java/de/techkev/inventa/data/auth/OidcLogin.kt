package de.techkev.inventa.data.auth

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import de.techkev.inventa.BuildConfig
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

sealed interface OidcResult {
    /** Back from the server with a one-time code; exchange it with the verifier within 60 s. */
    data class Code(val server: String, val code: String, val verifier: String) : OidcResult

    /** Error code from the server (unknown_user, unavailable, …), see [OidcLogin.message]. */
    data class Failed(val error: String) : OidcResult
}

/**
 * Login via Authentik, run by the server. The app has no OIDC client and no secret:
 *  1. [start]: a Custom Tab opens {server}/auth/oidc/login?client=android&scheme=…&challenge=S256(verifier).
 *  2. The server does the OIDC flow and redirects to `<applicationId>://oidc?code=…` (or `?error=…`).
 *  3. MainActivity hands that URI to [deliver]; LoginViewModel exchanges code + verifier for a device token.
 *
 * The verifier never leaves the app before the exchange, so a code caught by another app that
 * registered the same scheme is worthless. The pending login is kept in SharedPreferences, so it
 * survives Android killing the app while the browser is in front.
 */
@Singleton
class OidcLogin @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("oidc_login", Context.MODE_PRIVATE)
    private val _results = Channel<OidcResult>(capacity = Channel.CONFLATED)
    val results: Flow<OidcResult> = _results.receiveAsFlow()

    /** Release and debug app have their own scheme (applicationId), the server knows both. */
    val scheme: String = BuildConfig.APPLICATION_ID

    fun start(server: String, now: Long = System.currentTimeMillis()): Uri {
        val verifier = newVerifier()
        prefs.edit().putString(KEY_SERVER, server).putString(KEY_VERIFIER, verifier).putLong(KEY_AT, now).apply()
        return Uri.parse(loginUrl(server, scheme, challenge(verifier)))
    }

    /** True if [uri] is the login callback (consumed here), false for anything else. */
    fun deliver(uri: Uri, now: Long = System.currentTimeMillis()): Boolean {
        if (uri.scheme != scheme || uri.host != CALLBACK_HOST) return false
        val server = prefs.getString(KEY_SERVER, null)
        val verifier = prefs.getString(KEY_VERIFIER, null)
        val startedAt = prefs.getLong(KEY_AT, 0)
        prefs.edit().clear().apply()
        // Nothing started here (or long ago): ignore, so no stray intent can show an error later.
        if (server == null || verifier == null || now - startedAt > MAX_AGE_MS) return true
        val code = uri.getQueryParameter("code")
        _results.trySend(
            if (!code.isNullOrBlank()) OidcResult.Code(server, code, verifier)
            else OidcResult.Failed(uri.getQueryParameter("error") ?: "failed"),
        )
        return true
    }

    companion object {
        const val CALLBACK_HOST = "oidc"
        private const val KEY_SERVER = "server"
        private const val KEY_VERIFIER = "verifier"
        private const val KEY_AT = "started_at"
        private const val MAX_AGE_MS = 15 * 60 * 1000L

        private val b64 = Base64.getUrlEncoder().withoutPadding()

        /** 32 random bytes, base64url: 43 characters (RFC 7636). */
        fun newVerifier(): String = b64.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })

        fun challenge(verifier: String): String =
            b64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        fun loginUrl(server: String, scheme: String, challenge: String): String {
            fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
            return "${server.trimEnd('/')}/auth/oidc/login?client=android&scheme=${enc(scheme)}&challenge=${enc(challenge)}"
        }

        /** Same texts as the web UI (web/src/lib/oidc.ts). */
        fun message(error: String): String = when (error) {
            "unavailable" -> "Authentik ist gerade nicht erreichbar. Bitte später erneut versuchen."
            "expired" -> "Die Anmeldung hat zu lange gedauert. Bitte erneut versuchen."
            "denied" -> "Die Anmeldung über Authentik wurde abgebrochen."
            "unknown_user" -> "Kein Konto mit diesem Authentik-Login verknüpft. Bitte an den Admin wenden."
            "disabled" -> "Dieses Konto ist gesperrt. Bitte an den Admin wenden."
            "group" -> "Dein Authentik-Konto ist für Inventa nicht freigeschaltet. Bitte an den Admin wenden."
            else -> "Die Anmeldung über Authentik ist fehlgeschlagen. Bitte erneut versuchen."
        }
    }
}
