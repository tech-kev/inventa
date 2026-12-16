package de.techkev.inventa.ui.locations

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.db.LocationTypeEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.sync.SyncStatus
import de.techkev.inventa.ui.components.CheckBubble
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.LabeledField
import de.techkev.inventa.ui.components.LinkButton
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.NfcCircle
import de.techkev.inventa.ui.components.Overline
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.TonalButton
import de.techkev.inventa.ui.components.shortLabel
import de.techkev.inventa.ui.components.typeInk
import de.techkev.inventa.ui.components.typeIcon
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import de.techkev.inventa.ui.theme.ts
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class TagOption(val title: String, val sub: String) {
    Nfc("NFC-Tag beschreiben", "Direkt danach anhalten, empfohlen"),
    Qr("Nur QR-Etikett", "Über „Etikett drucken“ im Menü des Orts"),
    None("Ohne Tag", "Kannst du jederzeit später zuordnen"),
}

/** What the location sheet is opened for. */
sealed interface LocationSheetMode {
    /**
     * New location. `fromScan`: an unknown tag was scanned; the tag step follows
     * creation in any case (the token still has to be written).
     */
    data class Create(
        val parentId: String?,
        val preferredType: String,
        val tag: TagOption,
        val fromScan: Boolean = false,
    ) : LocationSheetMode

    /** "Tag zuordnen" / "Tag ändern": straight to the tag step. */
    data class AssignTag(val locationId: String) : LocationSheetMode

    companion object {
        /** "+ Ort" on Home: a room on the top level, without a tag. */
        fun root() = Create(null, "Raum", TagOption.None)

        /** "Unterort": a box with an NFC tag. */
        fun child(parentId: String) = Create(parentId, "Box", TagOption.Nfc)
    }
}

@HiltViewModel
class NewLocationViewModel @Inject constructor(private val repo: InventoryRepository, syncStatus: SyncStatus) : ViewModel() {
    val types = repo.observeTypes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val maxNumber = repo.observeMaxNumber().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val online = syncStatus.state.map { it.online }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    fun create(name: String, typeId: String?, parentId: String?, done: (String) -> Unit) = viewModelScope.launch {
        done(repo.createLocation(name, typeId, parentId).id)
    }
}

/** Preselected type by name ("Box", "Raum") or icon, else the first one. */
fun preferredType(types: List<LocationTypeEntity>, name: String): LocationTypeEntity? {
    val icon = when (name) {
        "Box" -> "package"
        "Raum" -> "door-open"
        else -> null
    }
    return types.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: types.firstOrNull { it.icon == icon } ?: types.firstOrNull()
}

/** Number preview: the server assigns numbers; offline "#neu", otherwise max + 1. */
fun numberPreview(online: Boolean, maxNumber: Int?): Pair<String, Boolean> =
    if (!online) "#neu" to false else formatNumber((maxNumber ?: 0) + 1) to true

private enum class Step { Form, Tag, Done }

/**
 * "Neuer Ort" / "Tag zuordnen" in one sheet: form → write tag → done.
 * `onCapture` opens the capture tab with the location.
 */
@Composable
fun LocationSheet(
    mode: LocationSheetMode,
    onDismiss: () -> Unit,
    onCapture: (String) -> Unit,
    vm: NewLocationViewModel = hiltViewModel(),
    tagVm: WriteTagViewModel = hiltViewModel(),
) {
    val catalog = LocalCatalog.current
    val types by vm.types.collectAsStateWithLifecycle()
    val maxNumber by vm.maxNumber.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val create = mode as? LocationSheetMode.Create

    var step by remember { mutableStateOf(if (mode is LocationSheetMode.AssignTag) Step.Tag else Step.Form) }
    var targetId by remember { mutableStateOf((mode as? LocationSheetMode.AssignTag)?.locationId) }
    var parentId by remember { mutableStateOf(create?.parentId) }
    var typeId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var tagOption by remember { mutableStateOf(create?.tag ?: TagOption.Nfc) }
    var tagResult by remember { mutableStateOf<WriteState.Done?>(null) }
    var pickParent by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    if (typeId == null && types.isNotEmpty() && create != null) typeId = preferredType(types, create.preferredType)?.id
    val fromScan = create?.fromScan == true

    val close = {
        tagVm.cancel()
        onDismiss()
    }
    DisposableEffect(Unit) { onDispose { tagVm.cancel() } }
    LaunchedEffect(step, targetId) {
        val id = targetId
        if (step == Step.Tag && id != null) tagVm.start(id)
    }
    LaunchedEffect(tagVm.state) {
        (tagVm.state as? WriteState.Done)?.let {
            tagResult = it
            if (step == Step.Tag) step = Step.Done
        }
    }

    InventaSheet(onDismiss = close) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            when (step) {
                Step.Form -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Neuer Ort", style = Type.h1, color = Ink.ink)
                        val parentLabel = parentId?.let { p -> catalog.path(p).joinToString(" › ") { shortLabel(it) } } ?: "oberster Ebene"
                        Text(
                            buildAnnotatedString {
                                append("in ")
                                withStyle(SpanStyle(color = Ink.ink, fontWeight = FontWeight.W600)) { append(parentLabel) }
                            },
                            style = Type.small, color = Ink.ink2,
                            modifier = Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClickLabel = "Elternort ändern") { pickParent = true }
                                .padding(vertical = 6.dp),
                        )
                    }
                    if (fromScan) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.tonal).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Lucide.icon(Lucide.NFC), contentDescription = null, tint = Ink.onTonal, modifier = Modifier.size(20.dp))
                            Text("Neuer Tag erkannt, wird diesem Ort zugeordnet", style = Type.smallSemi, color = Ink.onTonal)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Overline("Typ")
                        TypeGrid(types, typeId) { typeId = it }
                    }
                    val selectedType = types.firstOrNull { it.id == typeId }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val (num, provisional) = numberPreview(online, maxNumber)
                        Column(Modifier.width(88.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Nummer", style = Type.captionSemi, color = Ink.ink3)
                            val shape = RoundedCornerShape(14.dp)
                            Box(
                                Modifier.fillMaxWidth().height(52.dp).clip(shape).border(1.dp, Ink.border, shape).background(Ink.field)
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(num, style = ts(16.sp, FontWeight.W800), color = typeInk(selectedType))
                            }
                            Text(if (provisional) "vorläufig" else "vergibt der Server", style = Type.caption, color = Ink.ink2)
                        }
                        LabeledField("Name", name, { name = it }, Modifier.weight(1f), placeholder = "z. B. Kabel und Netzteile")
                    }
                    if (!fromScan) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Overline("Tag")
                            TagOption.entries.forEach { o -> TagOptionCard(o, o == tagOption) { tagOption = o } }
                        }
                    }
                    PrimaryButton(
                        if (!fromScan && tagOption == TagOption.Nfc) "Anlegen und Tag beschreiben" else "Anlegen",
                        enabled = !saving,
                        onClick = {
                            saving = true
                            val n = name.trim().ifBlank { selectedType?.name ?: "Ort" }
                            vm.create(n, typeId, parentId) { id ->
                                targetId = id
                                step = if (fromScan || tagOption == TagOption.Nfc) Step.Tag else Step.Done
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Step.Tag -> TagStep(
                    title = targetId?.let { catalog.locations[it] }?.let { "Tag für ${shortLabel(it)}" } ?: "Tag beschreiben",
                    again = fromScan,
                    state = tagVm.state,
                    onConfirmOverwrite = tagVm::confirmOverwrite,
                    onRetry = { targetId?.let(tagVm::start) },
                    onSkip = {
                        tagVm.cancel()
                        if (mode is LocationSheetMode.AssignTag) close() else step = Step.Done
                    },
                )

                Step.Done -> {
                    val loc = targetId?.let { catalog.locations[it] }
                    val label = loc?.let(::shortLabel) ?: "Ort"
                    val tagged = tagResult
                    val title = if (mode is LocationSheetMode.AssignTag) "Tag zugeordnet" else "$label angelegt"
                    val sub = when {
                        mode is LocationSheetMode.AssignTag && tagged?.pending == true ->
                            "$label ist jetzt mit dem Tag verknüpft. Der Schreibschutz wird beim nächsten Scan mit Verbindung ergänzt."
                        mode is LocationSheetMode.AssignTag -> "$label ist jetzt mit dem Tag verknüpft."
                        tagged?.protected == true -> "NFC-Tag ist beschrieben und geschützt. Ein QR-Etikett druckst du bei Bedarf über „Etikett drucken“ im Menü des Orts."
                        tagged?.pending == true -> "NFC-Tag ist beschrieben. Der Schreibschutz wird beim nächsten Scan mit Verbindung ergänzt."
                        tagged != null -> "NFC-Tag ist beschrieben. Ein QR-Etikett druckst du bei Bedarf über „Etikett drucken“ im Menü des Orts."
                        tagOption == TagOption.Qr -> "Das QR-Etikett druckst du über „Etikett drucken“ im Menü des Orts."
                        else -> "Einen Tag kannst du jederzeit über „Tag zuordnen“ ergänzen."
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CheckBubble(72.dp, 36.dp, 10.dp)
                        Text(title, style = Type.h1, color = Ink.ink, textAlign = TextAlign.Center)
                        Text(sub, style = ts(14.sp, lineHeight = 20.sp), color = Ink.ink2, textAlign = TextAlign.Center)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TonalButton("Fertig", close, Modifier.weight(1f), height = 56.dp, radius = 16.dp, style = Type.bodySemi)
                            PrimaryButton("Jetzt erfassen", {
                                tagVm.cancel()
                                targetId?.let(onCapture)
                                onDismiss()
                            }, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (pickParent) LocationPickerSheet(
        title = "Elternort wählen", allowTopLevel = true, onDismiss = { pickParent = false },
        onPick = { parentId = it; pickParent = false },
    )
}

@Composable
private fun TypeGrid(types: List<LocationTypeEntity>, selected: String?, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        types.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    val on = t.id == selected
                    val color = typeInk(t)
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        Modifier.weight(1f).height(72.dp).clip(shape).background(if (on) color.copy(alpha = 0.08f) else Ink.field)
                            .border(2.dp, if (on) color else Color.Transparent, shape)
                            .clickable(role = Role.RadioButton) { onPick(t.id) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) {
                        Icon(typeIcon(t.icon), contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
                        Text(t.name, style = Type.captionSemi, color = Ink.ink, maxLines = 1)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TagOptionCard(option: TagOption, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape).background(if (selected) Ink.radioOn else Ink.card)
            .border(1.dp, if (selected) Ink.accent else Ink.borderSoft, shape)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(if (selected) Ink.accent else Ink.card)
            .border(2.dp, if (selected) Ink.accent else Ink.ringOff, CircleShape))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(option.title, style = Type.smallSemi, color = Ink.ink)
            Text(option.sub, style = Type.caption, color = Ink.ink2)
        }
    }
}

@Composable
private fun TagStep(
    title: String,
    again: Boolean,
    state: WriteState,
    onConfirmOverwrite: () -> Unit,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(title, style = Type.h1, color = Ink.ink, textAlign = TextAlign.Center)
        when (state) {
            is WriteState.ConfirmOverwrite -> {
                Text("Dieser Tag gehört schon zu ${shortLabel(state.other)}. Überschreiben? Der alte Ort verliert dann seinen Tag.",
                    style = ts(14.sp, lineHeight = 20.sp), color = Ink.ink, textAlign = TextAlign.Center)
                PrimaryButton("Überschreiben", onConfirmOverwrite, Modifier.fillMaxWidth())
                LinkButton("Abbrechen", { scope.launch { onSkip() } })
            }
            WriteState.Writing -> {
                CircularProgressIndicator(color = Ink.accent)
                Text("Schreibe … Tag nicht bewegen.", style = Type.bodySemi, color = Ink.ink)
            }
            is WriteState.Failed -> {
                Text(state.message, style = ts(14.sp, lineHeight = 20.sp), color = Ink.dangerInk, textAlign = TextAlign.Center)
                PrimaryButton("Erneut versuchen", onRetry, Modifier.fillMaxWidth())
                LinkButton("Überspringen", onSkip)
            }
            else -> {
                NfcCircle(outer = 176.dp, inner = 96.dp, icon = 44.dp, ring = 14.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (again || state == WriteState.WaitingAgain) "Halte den Tag nochmal an die Rückseite" else "Halte den Tag an die Rückseite",
                        style = Type.bodySemi, color = Ink.ink, textAlign = TextAlign.Center,
                    )
                    Text("Er wird beschrieben und gegen Überschreiben geschützt. Gehört er schon zu einem anderen Ort, fragt die App nach.",
                        style = ts(14.sp, lineHeight = 20.sp), color = Ink.ink2, textAlign = TextAlign.Center)
                }
                LinkButton("Überspringen", onSkip)
            }
        }
    }
}
