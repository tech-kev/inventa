package de.techkev.inventa.ui.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.Stepper
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagEditor(tags: List<String>, onChange: (List<String>) -> Unit, label: String = "Tag hinzufügen") {
    var draft by remember { mutableStateOf("") }
    val add = {
        val t = draft.trim()
        if (t.isNotEmpty() && tags.none { it.equals(t, ignoreCase = true) }) onChange(tags + t)
        draft = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.forEach { t ->
                InputChip(selected = false, onClick = { onChange(tags - t) }, label = { Text(t) },
                    trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "$t entfernen") })
            }
        }
        OutlinedTextField(
            value = draft, onValueChange = { draft = it }, label = { Text(label) }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            trailingIcon = { if (draft.isNotBlank()) FilledTonalIconButton(onClick = add) { Icon(Icons.Outlined.Add, "Hinzufügen") } },
        )
    }
}

@Composable
fun QuantityStepper(value: Int, onChange: (Int) -> Unit) = Stepper(value, onChange, min = 0)

/** Edit all fields; used for item details and the inbox. */
@Composable
fun ItemEditSheet(initial: ItemEntity, title: String, confirmLabel: String, onDismiss: () -> Unit, onSave: (ItemEntity) -> Unit) {
    var item by remember(initial.id) { mutableStateOf(initial) }
    InventaSheet(onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = Type.h1, color = Ink.ink)
            OutlinedTextField(item.name, { item = item.copy(name = it) }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(item.category, { item = item.copy(category = it) }, label = { Text("Kategorie") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Menge", style = Type.bodySemi, modifier = Modifier.weight(1f))
                QuantityStepper(item.quantity) { item = item.copy(quantity = it) }
            }
            Text("Tags", style = MaterialTheme.typography.labelLarge)
            TagEditor(item.tags, { item = item.copy(tags = it) })
            OutlinedTextField(item.description, { item = item.copy(description = it) }, label = { Text("Beschreibung") },
                modifier = Modifier.fillMaxWidth(), minLines = 2)
            OutlinedTextField(item.userNote, { item = item.copy(userNote = it) }, label = { Text("Notiz") }, modifier = Modifier.fillMaxWidth())
            PrimaryButton(confirmLabel, { onSave(item) }, Modifier.fillMaxWidth().padding(bottom = 24.dp))
        }
    }
}
