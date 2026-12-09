package de.techkev.inventa.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.BuildConfig
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.prefs.AppPrefs
import de.techkev.inventa.data.sync.SyncEngine
import de.techkev.inventa.data.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    val prefs: AppPrefs,
    private val api: InventaApi,
    private val engine: SyncEngine,
    private val scheduler: SyncScheduler,
) : ViewModel() {
    val lastSync = prefs.lastSync

    fun setWifiOnly(v: Boolean) = viewModelScope.launch {
        prefs.setPhotosWifiOnly(v)
        scheduler.downloadOriginals()
    }

    fun syncNow() = scheduler.syncNow()

    fun logout() = viewModelScope.launch {
        runCatching { api.deviceLogout() }
        scheduler.cancelAll()
        withContext(Dispatchers.IO) { engine.resetLocal() }
        prefs.clearLogin()
    }

    fun resetLocal() = viewModelScope.launch {
        withContext(Dispatchers.IO) { engine.resetLocal() }
        scheduler.syncNow()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavHostController, vm: SettingsViewModel = hiltViewModel()) {
    val session by vm.prefs.session.collectAsStateWithLifecycle()
    val settings by vm.prefs.settings.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle(null)
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Einstellungen") }, navigationIcon = {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(headlineContent = { Text(session.displayName) },
                supportingContent = { Text(if (session.role == "admin") "Administrator" else "Mitglied") })
            ListItem(headlineContent = { Text("Server") }, supportingContent = { Text(session.serverUrl) })
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Bilder nur im WLAN laden") },
                supportingContent = { Text("Vorschaubilder kommen immer, Originale nur im WLAN.") },
                trailingContent = { Switch(checked = settings.photosWifiOnly, onCheckedChange = vm::setWifiOnly) },
            )
            ListItem(
                headlineContent = { Text("Synchronisieren") },
                supportingContent = { Text("Zuletzt: " + (lastSync?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "–")) },
                trailingContent = { Button(onClick = vm::syncNow) { Text("Jetzt") } },
            )
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth()) { Text("Lokale Daten zurücksetzen") }
                OutlinedButton(onClick = { confirmLogout = true }, modifier = Modifier.fillMaxWidth()) { Text("Abmelden") }
                Row { Text("App-Version ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Abmelden?") },
            text = { Text("Die lokalen Daten werden gelöscht. Noch nicht übertragene Änderungen gehen verloren.") },
            confirmButton = { TextButton(onClick = { confirmLogout = false; vm.logout() }) { Text("Abmelden") } },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Abbrechen") } },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Lokale Daten zurücksetzen?") },
            text = { Text("Alles wird neu vom Server geladen. Noch nicht übertragene Änderungen gehen verloren.") },
            confirmButton = { TextButton(onClick = { confirmReset = false; vm.resetLocal() }) { Text("Zurücksetzen") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Abbrechen") } },
        )
    }
}
