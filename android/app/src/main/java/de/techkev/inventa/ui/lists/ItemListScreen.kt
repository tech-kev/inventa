package de.techkev.inventa.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.ItemRoute
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.MoveRoute
import de.techkev.inventa.ui.components.EmptyState
import de.techkev.inventa.ui.components.ItemThumb
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.TonalButton
import de.techkev.inventa.ui.components.isAi
import de.techkev.inventa.ui.components.plural
import de.techkev.inventa.ui.components.relativeDays
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ItemListViewModel @Inject constructor(private val repo: InventoryRepository) : ViewModel() {
    val unplaced = repo.observeUnplaced().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val checkedOut = repo.observeCheckedOut().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val users = repo.observeUsers().map { u -> u.associate { it.id to it.displayName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun checkin(id: String, move: Boolean, locationId: String?) = viewModelScope.launch { repo.checkin(id, locationId, move) }
}

/** Items outside the location tree: "Ohne Ort" and "Entnommen". */
@Composable
fun ItemListScreen(nav: NavHostController, mode: String, vm: ItemListViewModel = hiltViewModel()) {
    val checkedOutMode = mode == "checked_out"
    val list by (if (checkedOutMode) vm.checkedOut else vm.unplaced).collectAsStateWithLifecycle()
    val users by vm.users.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val appVm = LocalAppVm.current
    var puttingBack by remember { mutableStateOf<ItemEntity?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (checkedOutMode) "Entnommen" else "Ohne Ort", style = Type.h1, color = Ink.ink)
                list?.let { Text(plural(it.size, "Gegenstand", "Gegenstände"), style = Type.caption, color = Ink.ink2) }
            }
        }
        Text(
            if (checkedOutMode) "Gegenstände, die gerade nicht an ihrem Ort sind." else "Gegenstände, die noch keinem Ort zugeordnet sind.",
            style = Type.small, color = Ink.ink2, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        val items = list ?: return@Column
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
            if (items.isEmpty()) item {
                EmptyState(if (checkedOutMode) "Gerade ist nichts entnommen." else "Alle Gegenstände haben einen Ort.", Modifier.fillMaxWidth())
            }
            items(items, key = { it.id }) { item ->
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Ink.card)
                        .clickable(role = Role.Button) { nav.navigate(ItemRoute(item.id)) }.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ItemThumb(item, catalog, 64.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(catalog.title(item), style = Type.bodySemi, color = Ink.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontStyle = if (catalog.isAi(item)) FontStyle.Italic else FontStyle.Normal)
                            if (checkedOutMode) {
                                Text(buildString {
                                    append(item.checkoutReason.ifBlank { "Ohne Grund" })
                                    item.checkedOutAt?.let { append(" · ${relativeDays(it)}") }
                                    item.checkedOutBy?.let { users[it] }?.let { append(" von $it") }
                                }, style = Type.small, color = Ink.warnInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (item.previousLocationId != null) "vorher in ${catalog.pathLabel(item.previousLocationId)}" else "ohne festen Ort",
                                    style = Type.caption, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Text("${item.category.ifBlank { "Ohne Kategorie" }} · erfasst ${relativeDays(item.createdAt)}",
                                    style = Type.small, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (checkedOutMode) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val back = item.previousLocationId?.takeIf { it in catalog.locations }
                            if (back != null) TonalButton("Zurücklegen", { puttingBack = item },
                                Modifier.weight(1f), icon = Lucide.icon(Lucide.PUT_BACK), height = 44.dp)
                            TonalButton(if (back != null) "Anderswo …" else "Einlagern …", { nav.navigate(MoveRoute("checkin", item.id)) },
                                Modifier.weight(1f), icon = Lucide.icon(Lucide.MOVE), height = 44.dp)
                        }
                    } else {
                        TonalButton("Einordnen", { nav.navigate(MoveRoute("item", item.id)) }, Modifier.fillMaxWidth(),
                            icon = Lucide.icon(Lucide.MOVE), height = 44.dp)
                    }
                }
            }
        }
    }

    puttingBack?.let { item ->
        val back = item.previousLocationId
        AlertDialog(
            onDismissRequest = { puttingBack = null },
            containerColor = Ink.card,
            title = { Text("Zurücklegen?", style = Type.h1) },
            text = { Text("„${catalog.title(item)}“ kommt zurück nach ${catalog.pathLabel(back)}.", style = Type.small) },
            confirmButton = {
                TextButton(onClick = {
                    puttingBack = null
                    vm.checkin(item.id, false, null)
                    appVm.message("Eingelagert in ${catalog.pathLabel(back)}")
                }) { Text("Zurücklegen") }
            },
            dismissButton = { TextButton(onClick = { puttingBack = null }) { Text("Abbrechen") } },
        )
    }
}
