package de.techkev.inventa.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import de.techkev.inventa.data.auth.OidcLogin
import de.techkev.inventa.data.auth.OidcResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OidcLoginTest {
    private lateinit var login: OidcLogin
    private val now = 1_700_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("oidc_login", Context.MODE_PRIVATE).edit().clear().commit()
        login = OidcLogin(context)
    }

    private fun next(): OidcResult? = runBlocking { withTimeoutOrNull(500) { login.results.first() } }

    @Test
    fun challengeIsS256() {
        // RFC 7636, appendix B
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", OidcLogin.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        val verifier = OidcLogin.newVerifier()
        assertEquals(43, verifier.length)
        assertTrue(verifier.all { it.isLetterOrDigit() || it == '-' || it == '_' })
    }

    @Test
    fun startOpensTheServerLogin() {
        val uri = login.start("https://inventa.example.org", now)
        assertEquals("https", uri.scheme)
        assertEquals("inventa.example.org", uri.host)
        assertEquals("/auth/oidc/login", uri.path)
        assertEquals("android", uri.getQueryParameter("client"))
        assertEquals(login.scheme, uri.getQueryParameter("scheme"))
        assertEquals(43, uri.getQueryParameter("challenge")!!.length)
    }

    @Test
    fun codeComesBackWithTheVerifier() {
        val challenge = login.start("https://inventa.example.org", now).getQueryParameter("challenge")!!
        assertTrue(login.deliver(Uri.parse("${login.scheme}://oidc?code=abc"), now + 5_000))
        val result = next() as OidcResult.Code
        assertEquals("https://inventa.example.org", result.server)
        assertEquals("abc", result.code)
        assertEquals(challenge, OidcLogin.challenge(result.verifier))
        // Used up: the same callback again does nothing.
        assertTrue(login.deliver(Uri.parse("${login.scheme}://oidc?code=abc"), now + 6_000))
        assertNull(next())
    }

    @Test
    fun errorFromTheServer() {
        login.start("https://inventa.example.org", now)
        login.deliver(Uri.parse("${login.scheme}://oidc?error=unknown_user"), now + 5_000)
        assertEquals(OidcResult.Failed("unknown_user"), next())
        assertEquals("Kein Konto mit diesem Authentik-Login verknüpft. Bitte an den Admin wenden.", OidcLogin.message("unknown_user"))
    }

    @Test
    fun strayOrLateCallbacksAreIgnored() {
        assertTrue(login.deliver(Uri.parse("${login.scheme}://oidc?code=abc"), now))
        assertNull(next())
        login.start("https://inventa.example.org", now)
        login.deliver(Uri.parse("${login.scheme}://oidc?code=abc"), now + 60 * 60 * 1000L)
        assertNull(next())
    }

    @Test
    fun otherLinksAreNotTheCallback() {
        assertFalse(login.deliver(Uri.parse("https://inventa.example.org/t/0123456789abcdefABCD")))
        assertFalse(login.deliver(Uri.parse("other.app://oidc?code=abc")))
    }
}
