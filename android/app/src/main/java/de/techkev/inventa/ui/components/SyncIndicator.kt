package de.techkev.inventa.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.techkev.inventa.data.sync.SyncPhase
import de.techkev.inventa.data.sync.SyncState
import de.techkev.inventa.ui.PendingCounts
import java.text.DateFormat
import java.util.Date

/** Cloud icon in the top bar. Offline is shown quietly and never blocks anything. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncIndicator(state: SyncState, pending: PendingCounts, onSyncNow: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val (icon, label) = when {
        !state.online -> Icons.Outlined.CloudOff to "Offline"
        state.phase == SyncPhase.Running -> Icons.Outlined.CloudSync to "Synchronisiert …"
        state.phase == SyncPhase.Error -> Icons.Outlined.SyncProblem to "Sync-Fehler"
        pending.total > 0 -> Icons.Outlined.CloudUpload to "${pending.total} ausstehend"
        state.lastSyncAt == null -> Icons.Outlined.Cloud to "Noch nicht synchronisiert"
        else -> Icons.Outlined.CloudDone to "Synchron"
    }
    IconButton(onClick = { open = true }) {
        BadgedBox(badge = { if (pending.total > 0) Badge { Text("${pending.total}") } }) {
            Icon(icon, contentDescription = "Sync-Status: $label",
                tint = if (state.phase == SyncPhase.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
    }
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(icon, contentDescription = null)
                    Text(label, style = MaterialTheme.typography.titleMedium)
                }
                Text("Ausstehende Änderungen: ${pending.changes}")
                Text("Fotos zum Hochladen: ${pending.photos}")
                Text("Letzter Abgleich: " + (state.lastSyncAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "–"))
                if (!state.online) Text("Alles wird lokal gespeichert und automatisch übertragen, sobald wieder Netz da ist.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.notices.forEach { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Button(onClick = { onSyncNow(); open = false }, modifier = Modifier.fillMaxWidth()) { Text("Jetzt synchronisieren") }
            }
        }
    }
}
