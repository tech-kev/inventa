package de.techkev.inventa.ui.scan

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.ui.components.CameraPermissionGate
import de.techkev.inventa.ui.components.CameraPreview
import de.techkev.inventa.ui.components.rememberCamera
import javax.inject.Inject

@HiltViewModel
class ScanViewModel @Inject constructor(val nfc: NfcController) : ViewModel()

/** QR scan from the search screen; a hit opens the location (handled globally like an NFC scan). */
@Composable
fun ScanScreen(nav: NavHostController, vm: ScanViewModel = hiltViewModel()) {
    CameraPermissionGate {
        val camera = rememberCamera(onQr = { value ->
            nav.popBackStack()
            vm.nfc.dispatchUrl(value)
        })
        Box(Modifier.fillMaxSize()) {
            CameraPreview(camera, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.Center).size(240.dp).border(3.dp, Color.White, RoundedCornerShape(24.dp)))
            Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(50),
                modifier = Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(32.dp)) {
                Text("QR-Code auf dem Etikett anvisieren", color = Color.White, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            }
            FilledTonalIconButton(onClick = { nav.popBackStack() }, modifier = Modifier.systemBarsPadding().padding(16.dp)) {
                Icon(Icons.Outlined.Close, "Schließen")
            }
        }
    }
}
