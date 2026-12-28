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
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.BuildConfig
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.api.PasswordChange
import de.techkev.inventa.data.api.apiError
import de.techkev.inventa.ui.AdminRoute
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.TrashRoute
import de.techkev.inventa.ui.admin.NavRow
import de.techkev.inventa.ui.components.Lucide
import androidx.compose.foundation.clickable
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.PasswordVisualTransformation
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

    fun setAllowLandscape(v: Boolean) = viewModelScope.launch { prefs.setAllowLandscape(v) }

    fun syncNow() = scheduler.syncNow()

    fun logout() = viewModelScope.launch {
        runCatching { api.deviceLogout() }
        scheduler.cancelAll()
        withContext(Dispatchers.IO) { engine.resetLocal() }
        prefs.clearLogin()
    }

    fun changePassword(current: String, new: String, done: (String?) -> Unit) = viewModelScope.launch {
        runCatching { api.changePassword(PasswordChange(current, new)) }
            .onSuccess { done(null) }
            .onFailure { done(apiError(it)) }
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
    var changingPassword by remember { mutableStateOf(false) }
    val appVm = LocalAppVm.current

    Scaffold(topBar = {
        TopAppBar(title = { Text("Einstellungen") }, navigationIcon = {
            IconButton(onClick = dropUnlessResumed { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(headlineContent = { Text(session.displayName) },
                supportingContent = { Text(if (session.role == "admin") "Administrator" else "Mitglied") })
            ListItem(headlineContent = { Text("Server") }, supportingContent = { Text(session.serverUrl) })
            ListItem(headlineContent = { Text("Passwort ändern") }, modifier = Modifier.clickable { changingPassword = true })
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NavRow("Papierkorb", "Gelöschte Gegenstände und Orte wiederherstellen", Lucide.TRASH) { nav.navigate(TrashRoute) }
                if (session.role == "admin") NavRow("Verwaltung", "Server-Einstellungen, KI, Benutzer, Ort-Typen, Backups", Lucide.SETTINGS) {
                    nav.navigate(AdminRoute())
                }
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Bilder nur im WLAN laden") },
                supportingContent = { Text("Vorschaubilder kommen immer, Originale nur im WLAN.") },
                trailingContent = { Switch(checked = settings.photosWifiOnly, onCheckedChange = vm::setWifiOnly) },
            )
            ListItem(
                headlineContent = { Text("Ins Querformat drehen") },
                supportingContent = { Text("Aus: Die App bleibt auf diesem Gerät immer im Hochformat.") },
                trailingContent = { Switch(checked = settings.allowLandscape, onCheckedChange = vm::setAllowLandscape) },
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
    if (changingPassword) {
        var current by remember { mutableStateOf("") }
        var new by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { changingPassword = false },
            title = { Text("Passwort ändern") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(current, { current = it }, label = { Text("Aktuelles Passwort") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(new, { new = it }, label = { Text("Neues Passwort") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), supportingText = { Text("Mindestens 8 Zeichen") })
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.changePassword(current, new) { e ->
                        if (e == null) { changingPassword = false; appVm.message("Passwort geändert") } else error = e
                    }
                }) { Text("Ändern") }
            },
            dismissButton = { TextButton(onClick = { changingPassword = false }) { Text("Abbrechen") } },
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
