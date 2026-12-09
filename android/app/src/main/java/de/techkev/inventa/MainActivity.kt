package de.techkev.inventa

import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.ui.InventaRoot
import de.techkev.inventa.ui.theme.InventaTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var nfc: NfcController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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

    /** App Link ({base}/t/{token}) or a tag scanned while the app was closed. */
    private fun handleIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_VIEW || action == NfcAdapter.ACTION_NDEF_DISCOVERED) {
            intent.dataString?.let { nfc.dispatchUrl(it) }
        }
    }
}
