package de.techkev.inventa

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import androidx.core.content.IntentCompat
import de.techkev.inventa.core.TagUrl
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import de.techkev.inventa.data.auth.OidcLogin
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.ui.InventaRoot
import de.techkev.inventa.ui.components.ScreenOrientation
import de.techkev.inventa.ui.theme.InventaTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var nfc: NfcController
    @Inject lateinit var oidc: OidcLogin
    @Inject lateinit var prefs: AppPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            prefs.settings.map { it.allowLandscape }.distinctUntilChanged()
                .collect { ScreenOrientation.setLandscapeAllowed(this@MainActivity, it) }
        }
        setContent { InventaTheme { InventaRoot() } }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        nfc.enable(this)
    }

    override fun onPause() {
        super.onPause()
        nfc.disable(this)
    }

    /** App Link ({base}/t/{token}), a tag scanned while the app was closed, or the return from the Authentik login. */
    private fun handleIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_VIEW && intent.data?.let { oidc.deliver(it) } == true) return
        if (action == Intent.ACTION_VIEW || action == NfcAdapter.ACTION_NDEF_DISCOVERED) {
            (intent.dataString ?: ndefUrl(intent))?.let { nfc.dispatchUrl(it) }
        } else if (action == Intent.ACTION_MAIN || action == NfcAdapter.ACTION_TAG_DISCOVERED || action == NfcAdapter.ACTION_TECH_DISCOVERED) {
            // Started through the tag's app record: the URL is only in the NDEF extras.
            ndefUrl(intent)?.let { nfc.dispatchUrl(it) }
        }
    }

    private fun ndefUrl(intent: Intent): String? {
        val messages = IntentCompat.getParcelableArrayExtra(intent, NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
            ?: return null
        return messages.filterIsInstance<NdefMessage>().flatMap { it.records.toList() }
            .firstNotNullOfOrNull { r -> runCatching { r.toUri()?.toString() }.getOrNull() }
            ?.takeIf { TagUrl.token(it) != null }
    }
}
