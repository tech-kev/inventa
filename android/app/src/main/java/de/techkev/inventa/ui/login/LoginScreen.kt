package de.techkev.inventa.ui.login

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import de.techkev.inventa.core.TagUrl
import de.techkev.inventa.ui.components.CameraPermissionGate
import de.techkev.inventa.ui.components.CameraPreview
import de.techkev.inventa.ui.components.rememberCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.api.DeviceLoginRequest
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.sync.SyncEngine
import de.techkev.inventa.data.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val api: InventaApi,
    private val prefs: AppPrefs,
    private val scheduler: SyncScheduler,
    private val engine: SyncEngine,
) : ViewModel() {
    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).let { "${it.host?.lowercase()}:${it.port}" } }.getOrDefault(url)

    var server by mutableStateOf(prefs.session.value.serverUrl)
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    fun login() {
        val url = server.trim().trimEnd('/').let { if (it.startsWith("http")) it else "https://$it" }
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val res = api.deviceLogin("$url/api/auth/device", DeviceLoginRequest(username.trim(), password, "${Build.MANUFACTURER} ${Build.MODEL}".trim()))
                // After the server signed this device out, the local mirror is kept (pending edits survive
                // a re-login). A different server must not get them, nor show its data mixed with the old one.
                val previous = prefs.session.value.serverUrl
                if (previous.isNotBlank() && hostOf(previous) != hostOf(url)) {
                    withContext(Dispatchers.IO) { engine.resetLocal() }
                }
                prefs.saveLogin(url, res.token, res.deviceId, res.user.id, res.user.displayName, res.user.role, "")
                password = ""
                scheduler.schedulePeriodic() // logout cancels all work, including the periodic sync
                scheduler.syncNow()
            } catch (e: HttpException) {
                error = when (e.code()) {
                    401 -> "Benutzername oder Passwort falsch."
                    429 -> "Zu viele Versuche. Bitte später erneut versuchen."
                    404 -> "Unter dieser Adresse läuft kein Inventa-Server."
                    else -> "Anmeldung fehlgeschlagen (${e.code()})."
                }
            } catch (e: IOException) {
                error = "Server nicht erreichbar. Adresse und Netz prüfen."
            } catch (e: Exception) {
                error = "Anmeldung fehlgeschlagen: ${e.message}"
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun LoginScreen(vm: LoginViewModel = hiltViewModel()) {
    var scanning by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("Inventa", style = MaterialTheme.typography.displaySmall)
        Text("Gib die Adresse deines Inventa-Servers ein, also den Link, unter dem du Inventa im Browser öffnest. Die Daten werden danach auf diesem Gerät gespiegelt und funktionieren auch offline.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = vm.server, onValueChange = { vm.server = it }, label = { Text("Inventa-Adresse (Link)") },
            placeholder = { Text("https://inventa.example.org") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            supportingText = { Text("Oder per QR-Code eines gedruckten Etiketts übernehmen.") },
            trailingIcon = {
                IconButton(onClick = { scanning = true }) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Adresse von einem Etikett scannen")
                }
            },
        )
        OutlinedTextField(
            value = vm.username, onValueChange = { vm.username = it }, label = { Text("Benutzername") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            value = vm.password, onValueChange = { vm.password = it }, label = { Text("Passwort") },
            singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        )
        vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = vm::login,
            enabled = !vm.busy && vm.server.isNotBlank() && vm.username.isNotBlank() && vm.password.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            if (vm.busy) CircularProgressIndicator(Modifier.padding(4.dp)) else Text("Anmelden")
        }
    }
    if (scanning) {
        AlertDialog(
            onDismissRequest = { scanning = false },
            title = { Text("Etikett scannen") },
            text = {
                CameraPermissionGate {
                    val camera = rememberCamera(onQr = { value ->
                        TagUrl.baseUrl(value)?.let {
                            vm.server = it
                            scanning = false
                        }
                    })
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))) {
                        CameraPreview(camera, Modifier.fillMaxSize())
                    }
                }
            },
            confirmButton = { TextButton(onClick = { scanning = false }) { Text("Abbrechen") } },
        )
    }
}
