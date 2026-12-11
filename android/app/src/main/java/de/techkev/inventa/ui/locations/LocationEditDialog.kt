package de.techkev.inventa.ui.locations

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.components.TypeTile
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LocationEditViewModel @Inject constructor(val repo: InventoryRepository) : ViewModel() {
    val types = repo.observeTypes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun save(existing: LocationEntity?, name: String, typeId: String?, note: String, parentId: String?, done: (String) -> Unit) =
        viewModelScope.launch {
            if (existing == null) done(repo.createLocation(name, typeId, parentId, note).id)
            else {
                repo.updateLocation(existing.copy(name = name.trim(), typeId = typeId, note = note))
                done(existing.id)
            }
        }
}

/** Create or edit a location. Moving happens via the move flow. */
@Composable
fun LocationEditDialog(
    existing: LocationEntity?,
    defaultParent: String?,
    onDismiss: () -> Unit,
    onCreated: (String) -> Unit = {},
    vm: LocationEditViewModel = hiltViewModel(),
) {
    val types by vm.types.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var typeId by remember { mutableStateOf(existing?.typeId) }
    if (typeId == null && existing == null && types.isNotEmpty()) typeId = types.first().id

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Neuer Ort" else "Ort bearbeiten") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Typ")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    types.forEach { t ->
                        Row(
                            Modifier.fillMaxWidth().clickable { typeId = t.id }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilterChip(selected = typeId == t.id, onClick = { typeId = t.id }, label = { Text(t.name) },
                                leadingIcon = { TypeTile(t, 24.dp, 6.dp, 16.dp) })
                        }
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Notiz") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.save(existing, name, typeId, note, existing?.parentId ?: defaultParent) { id ->
                    onDismiss()
                    if (existing == null) onCreated(id)
                }
            }) { Text(if (existing == null) "Anlegen" else "Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
