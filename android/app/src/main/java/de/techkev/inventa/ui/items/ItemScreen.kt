package de.techkev.inventa.ui.items

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.api.HistoryEntry
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.api.ReanalyzeRequest
import de.techkev.inventa.data.api.apiError
import de.techkev.inventa.data.repo.PhotoImport
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.ui.AddPhotosRoute
import de.techkev.inventa.ui.PhotoViewerRoute
import de.techkev.inventa.ui.inbox.InboxEntry
import de.techkev.inventa.ui.inbox.ReviewSheet
import de.techkev.inventa.ui.inbox.hintFor
import de.techkev.inventa.ui.inbox.merged
import de.techkev.inventa.ui.inbox.percent
import de.techkev.inventa.ui.components.CheckedOutBadge
import de.techkev.inventa.ui.components.OutlineButton
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.LabeledField
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.LocationRoute
import de.techkev.inventa.ui.MoveRoute
import de.techkev.inventa.ui.components.AiBadge
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.PhotoImage
import de.techkev.inventa.ui.components.RoundIconButton
import de.techkev.inventa.ui.components.TonalButton
import de.techkev.inventa.ui.components.TypeTile
import de.techkev.inventa.ui.components.isAi
import de.techkev.inventa.ui.components.relativeDays
import de.techkev.inventa.ui.components.shortLabel
import de.techkev.inventa.ui.components.typeInk
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import de.techkev.inventa.ui.theme.ts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ItemViewModel @Inject constructor(
    private val repo: InventoryRepository,
    private val api: InventaApi,
    private val photoImport: PhotoImport,
    private val scheduler: SyncScheduler,
) : ViewModel() {
    private val id = MutableStateFlow("")
    val item = id.flatMapLatest { repo.observeItem(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val photos = id.flatMapLatest { repo.observePhotos(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val suggestion = id.flatMapLatest { repo.observeLatestSuggestion(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val users = repo.observeUsers().map { u -> u.associate { it.id to it.displayName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    var history by mutableStateOf<List<HistoryEntry>?>(null)
        private set
    var historyError by mutableStateOf<String?>(null)
        private set

    fun load(itemId: String) { id.value = itemId }

    fun save(item: ItemEntity) = viewModelScope.launch { repo.updateItem(item) }

    fun confirm(item: ItemEntity) = viewModelScope.launch { repo.confirm(item) }

    fun delete(done: () -> Unit) = viewModelScope.launch {
        repo.deleteItem(id.value)
        done()
    }

    fun checkout(reason: String) = viewModelScope.launch { repo.checkout(id.value, reason) }

    fun importPhotos(uris: List<Uri>, done: (Int) -> Unit) = viewModelScope.launch { done(photoImport.addToItem(id.value, uris)) }

    /** Online only: the server needs the item and its photo. */
    fun reanalyze(hint: String, done: (String) -> Unit) = viewModelScope.launch {
        runCatching { api.reanalyze(id.value, ReanalyzeRequest(hint.trim())) }
            .onSuccess {
                scheduler.syncNow()
                done("Wird neu identifiziert. Der Vorschlag erscheint in der Inbox.")
            }
            .onFailure { done(apiError(it)) }
    }

    fun loadHistory() = viewModelScope.launch {
        historyError = null
        history = runCatching { api.itemHistory(id.value) }.onFailure { historyError = "Der Verlauf ist nur mit Verbindung zum Server verfügbar." }
            .getOrNull()
    }
}

private val timeFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemScreen(nav: NavHostController, id: String, vm: ItemViewModel = hiltViewModel()) {
    LaunchedEffect(id) { vm.load(id) }
    val item by vm.item.collectAsStateWithLifecycle()
    val photos by vm.photos.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val appVm = LocalAppVm.current
    val users by vm.users.collectAsStateWithLifecycle()
    var edit by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var addPhoto by rememberSaveable { mutableStateOf(false) }
    var checkingOut by rememberSaveable { mutableStateOf(false) }
    var reanalyzing by rememberSaveable { mutableStateOf(false) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    val suggestion by vm.suggestion.collectAsStateWithLifecycle()
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) vm.importPhotos(uris) { n ->
            appVm.message(if (n == uris.size) (if (n == 1) "1 Foto hinzugefügt" else "$n Fotos hinzugefügt") else "$n von ${uris.size} Fotos hinzugefügt")
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Lucide.icon(Lucide.BACK), "Zurück", dropUnlessResumed { nav.popBackStack() })
            Spacer(Modifier.weight(1f))
            RoundIconButton(Lucide.icon(Lucide.TRASH), "Löschen", { confirmDelete = true })
        }
        val it = item ?: return@Column
        val title = catalog.title(it)
        val ai = catalog.isAi(it)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Photos
            val shape = RoundedCornerShape(24.dp)
            Box(Modifier.fillMaxWidth().height(300.dp).clip(shape)) {
                if (photos.isEmpty()) {
                    PhotoImage(null, contentDescription = "Kein Foto", category = it.category, modifier = Modifier.fillMaxSize(),
                        placeholderIconSize = 112.dp)
                } else {
                    val pager = rememberPagerState { photos.size }
                    HorizontalPager(pager, modifier = Modifier.fillMaxSize()) { page ->
                        PhotoImage(photos[page], "$title, Foto ${page + 1} von ${photos.size}",
                            Modifier.fillMaxSize().clickable(role = Role.Image, onClickLabel = "Vollbild") {
                                nav.navigate(PhotoViewerRoute(it.id, page)) { launchSingleTop = true }
                            },
                            preferOriginal = true, contentScale = ContentScale.Crop, category = it.category, placeholderIconSize = 112.dp)
                    }
                    Box(Modifier.align(Alignment.BottomEnd).padding(12.dp).height(28.dp).clip(RoundedCornerShape(14.dp))
                        .background(Color(0xC712181C)).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        Text("${pager.currentPage + 1} / ${photos.size}", style = Type.captionSemi, color = Color.White)
                    }
                }
                Row(
                    Modifier.align(Alignment.BottomStart).padding(12.dp).height(32.dp).clip(RoundedCornerShape(16.dp))
                        .background(Color(0xC712181C)).clickable(role = Role.Button) { addPhoto = true }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Lucide.icon(Lucide.IMAGE_PLUS), contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Text("Foto hinzufügen", style = Type.captionSemi, color = Color.White)
                }
            }
            // Name
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = Type.title, color = Ink.ink, fontStyle = if (ai) FontStyle.Italic else FontStyle.Normal)
                if (ai && it.status != "suggested") AiBadge()
            }
            // Open AI suggestion: confirm or adjust it right here, like in the inbox
            if (it.status == "suggested") {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.tonal).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Lucide.icon(Lucide.SPARKLES), contentDescription = null, tint = Ink.onTonal, modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1f)) {
                            Text("KI-Vorschlag, noch nicht bestätigt", style = Type.bodySemi, color = Ink.onTonal)
                            suggestion?.let { s -> Text("${percent(s.confidence)} sicher", style = Type.caption, color = Ink.onTonal) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Übernehmen", {
                            vm.confirm(merged(it, suggestion))
                            appVm.message("Bestätigt: ${merged(it, suggestion).name.ifBlank { "Gegenstand" }}")
                        }, Modifier.weight(1f), icon = Lucide.icon(Lucide.CHECK), height = 48.dp)
                        OutlineButton("Anpassen", { reviewing = true }, Modifier.weight(1f), icon = Lucide.icon(Lucide.EDIT), height = 48.dp)
                    }
                }
            }
            // Taken out
            if (it.checkedOutAt != null) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.warnBg).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Lucide.icon(Lucide.PACKAGE_OPEN), contentDescription = null, tint = Ink.warnInk, modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Entnommen" + (it.checkoutReason.takeIf { r -> r.isNotBlank() }?.let { r -> ": $r" } ?: ""),
                                style = Type.bodySemi, color = Ink.warnInk)
                            Text(relativeDays(it.checkedOutAt) + (it.checkedOutBy?.let { u -> users[u] }?.let { n -> " von $n" } ?: ""),
                                style = Type.caption, color = Ink.warnInk)
                        }
                    }
                    PrimaryButton("Wieder einlagern", { nav.navigate(MoveRoute("checkin", it.id)) }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.PUT_BACK),
                        height = 48.dp)
                }
            }
            // Location; taken out: where it was before
            val wasIn = it.checkedOutAt != null
            val leaf = (if (wasIn) it.previousLocationId else it.locationId)?.let { l -> catalog.locations[l] }
            val type = leaf?.let { l -> catalog.type(l.typeId) }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card)
                    .clickable(enabled = leaf != null, role = Role.Button) { leaf?.let { l -> nav.navigate(LocationRoute(l.id)) } }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TypeTile(type, 40.dp, 12.dp, 20.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(leaf?.let(::shortLabel) ?: "Ohne Ort", style = Type.h2, color = typeInk(type))
                    val parents = leaf?.let { l -> catalog.path(l.id).dropLast(1) }.orEmpty()
                    val where = if (parents.isEmpty()) "Oberste Ebene" else parents.joinToString(" › ") { p -> shortLabel(p) }
                    Text(if (wasIn && leaf != null) "Vorher hier · $where" else where,
                        style = Type.caption, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (leaf != null) Icon(Lucide.icon(Lucide.CHEVRON_RIGHT), contentDescription = null, tint = Ink.ink2, modifier = Modifier.size(20.dp))
            }
            // Facts
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Fact("Menge", "${it.quantity}", Modifier.weight(1f))
                Fact("Kategorie", it.category.ifBlank { "–" }, Modifier.weight(1f))
                Fact("Erfasst", relativeDays(it.createdAt), Modifier.weight(1f))
            }
            if (it.tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                it.tags.forEach { t ->
                    Box(Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(Ink.card)
                        .border(1.dp, Ink.borderSoft, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text(t, style = Type.small, color = Ink.ink)
                    }
                }
            }
            if (it.description.isNotBlank()) Text(it.description, style = ts(16.sp, lineHeight = 24.sp), color = Ink.ink)
            if (it.userNote.isNotBlank()) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Deine Notiz beim Erfassen", style = Type.caption, color = Ink.ink2)
                    Text(it.userNote, style = ts(14.sp, lineHeight = 20.sp), color = Ink.ink)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TonalButton("Verschieben", { nav.navigate(MoveRoute("item", it.id)) }, Modifier.weight(1f), icon = Lucide.icon(Lucide.MOVE))
                TonalButton("Bearbeiten", { edit = true }, Modifier.weight(1f), icon = Lucide.icon(Lucide.EDIT))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (it.checkedOutAt == null) OutlineButton("Entnehmen", { checkingOut = true }, Modifier.weight(1f),
                    icon = Lucide.icon(Lucide.TAKE_OUT), height = 48.dp)
                OutlineButton("Neu identifizieren", {
                    if (photos.isEmpty()) appVm.message("Dafür braucht der Gegenstand ein Foto.") else reanalyzing = true
                }, Modifier.weight(1f), icon = Lucide.icon(Lucide.SCAN_SEARCH), height = 48.dp)
            }
            Row(
                Modifier.height(48.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { showHistory = true; vm.loadHistory() }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Ink.borderSoft, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Lucide.icon(Lucide.HISTORY), contentDescription = null, tint = Ink.ink2, modifier = Modifier.size(16.dp))
                    Text("Verlauf", style = Type.smallSemi, color = Ink.ink)
                }
            }
        }
        if (edit) ItemEditSheet(it, "Bearbeiten", "Speichern", onDismiss = { edit = false }) { updated ->
            vm.save(updated)
            edit = false
        }
        if (addPhoto) InventaSheet(onDismiss = { addPhoto = false }) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Foto hinzufügen", style = Type.h1, color = Ink.ink)
                PrimaryButton("Kamera", { addPhoto = false; nav.navigate(AddPhotosRoute(it.id)) }, Modifier.fillMaxWidth(),
                    icon = Lucide.icon(Lucide.CAMERA))
                OutlineButton("Aus der Galerie", {
                    addPhoto = false
                    pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.GALLERY))
            }
        }
        if (checkingOut) CheckoutSheet(it, onDismiss = { checkingOut = false }) { reason ->
            checkingOut = false
            vm.checkout(reason)
            appVm.message("Entnommen")
        }
        if (reviewing && it.status == "suggested") {
            ReviewSheet(
                entry = InboxEntry(it, suggestion),
                threshold = 0.85,
                onDismiss = { reviewing = false },
                onOpenPhoto = { nav.navigate(PhotoViewerRoute(it.id)) { launchSingleTop = true } },
                onConfirm = { edited ->
                    reviewing = false
                    vm.confirm(edited)
                    appVm.message("Bestätigt: ${edited.name.ifBlank { "Gegenstand" }}")
                },
                onReanalyze = { edited ->
                    reviewing = false
                    vm.reanalyze(hintFor(edited, suggestion)) { msg -> appVm.message(msg) }
                },
            )
        }
        if (reanalyzing) {
            var hint by rememberSaveable { mutableStateOf("") }
            InventaSheet(onDismiss = { reanalyzing = false }) {
                Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Neu identifizieren", style = Type.h1, color = Ink.ink)
                    Text("Die KI analysiert das Hauptfoto erneut. Ihr Vorschlag landet in der Inbox. Braucht Verbindung zum Server.",
                        style = Type.small, color = Ink.ink2)
                    LabeledField("Hinweis für die KI (optional)", hint, { v -> hint = v.take(2000) }, Modifier.fillMaxWidth(),
                        placeholder = "z. B. Ladegerät für Bosch-Akkus")
                    PrimaryButton("Analysieren", {
                        reanalyzing = false
                        vm.reanalyze(hint) { msg -> appVm.message(msg) }
                    }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.SCAN_SEARCH))
                }
            }
        }
        if (showHistory) InventaSheet(onDismiss = { showHistory = false }) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Verlauf", style = Type.h1, color = Ink.ink)
                vm.historyError?.let { e -> Text(e, style = Type.small, color = Ink.ink2) }
                vm.history?.forEach { h ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(h.summary.ifBlank { h.action }, style = Type.body, color = Ink.ink)
                        Text("${h.user ?: "System"} · ${runCatching { timeFmt.format(Instant.parse(h.createdAt)) }.getOrDefault(h.createdAt)}",
                            style = Type.caption, color = Ink.ink2)
                    }
                }
            }
        }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Ink.card,
            title = { Text("Gegenstand löschen?", style = Type.h1) },
            text = { Text("„$title“ kommt mit allen Fotos in den Papierkorb. Dort lässt es sich wiederherstellen (Profil › Papierkorb).", style = Type.small) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete {
                        nav.popBackStack()
                        appVm.message("In den Papierkorb verschoben")
                    }
                }) { Text("Löschen", color = Ink.dangerInk) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun Fact(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Ink.card).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = Type.caption, color = Ink.ink2)
        Text(value, style = ts(16.sp, FontWeight.W700), color = Ink.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
