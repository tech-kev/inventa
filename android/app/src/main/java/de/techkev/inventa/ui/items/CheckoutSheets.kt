package de.techkev.inventa.ui.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.LabeledField
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.OutlineButton
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.SelectChip
import de.techkev.inventa.ui.locations.LocationPickerSheet
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type

/** Same quick reasons as the web UI; free text is always possible. */
val CHECKOUT_REASONS = listOf("In Benutzung", "Ausgeliehen", "Reparatur", "Unterwegs", "Verbraucht")

/** "Entnehmen": reason as free text or one tap on a chip. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CheckoutSheet(item: ItemEntity, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val catalog = LocalCatalog.current
    var reason by rememberSaveable { mutableStateOf("") }
    InventaSheet(onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Gegenstand entnehmen", style = Type.h1, color = Ink.ink)
            Text(
                "„${catalog.title(item)}“ bleibt ${if (item.locationId != null) catalog.pathLabel(item.locationId) else "ohne Ort"} " +
                    "zugeordnet und lässt sich später wieder einlagern.",
                style = Type.small, color = Ink.ink2,
            )
            LabeledField("Grund", reason, { reason = it.take(300) }, Modifier.fillMaxWidth(), placeholder = "z. B. Ausgeliehen an Nachbar")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CHECKOUT_REASONS.forEach { r -> SelectChip(r, reason == r) { reason = if (reason == r) "" else r } }
            }
            PrimaryButton("Entnehmen", { onConfirm(reason) }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.TAKE_OUT))
        }
    }
}

/** "Wieder einlagern": back to the old location in one tap, or pick another one. */
@Composable
fun CheckinSheet(item: ItemEntity, onDismiss: () -> Unit, onConfirm: (move: Boolean, locationId: String?) -> Unit) {
    val catalog = LocalCatalog.current
    var picking by rememberSaveable { mutableStateOf(false) }
    if (picking) {
        LocationPickerSheet("Einlagern in …", onDismiss = { picking = false }, onPick = { id ->
            picking = false
            onConfirm(true, id)
        })
        return
    }
    InventaSheet(onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Wieder einlagern", style = Type.h1, color = Ink.ink)
            Text("„${catalog.title(item)}“ kommt zurück an seinen Ort oder an einen anderen.", style = Type.small, color = Ink.ink2)
            if (item.locationId != null) {
                PrimaryButton("Zurück nach ${catalog.pathLabel(item.locationId)}", { onConfirm(false, null) }, Modifier.fillMaxWidth(),
                    icon = Lucide.icon(Lucide.PUT_BACK))
            }
            OutlineButton("Anderer Ort …", { picking = true }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.MOVE))
        }
    }
}
