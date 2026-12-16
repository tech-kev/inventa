package de.techkev.inventa.ui.move

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import de.techkev.inventa.core.TagUrl
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.repo.CycleException
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.nfc.Feedback
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.LocalSnackbar
import de.techkev.inventa.ui.components.CameraPermissionGate
import de.techkev.inventa.ui.components.CameraPreview
import de.techkev.inventa.ui.components.LinkButton
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.NfcCircle
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.RoundIconButton
import de.techkev.inventa.ui.components.SearchRow
import de.techkev.inventa.ui.components.StrongButton
import de.techkev.inventa.ui.components.rememberCamera
import de.techkev.inventa.ui.components.shortLabel
import de.techkev.inventa.ui.components.softShadow
import de.techkev.inventa.ui.locations.filterTree
import de.techkev.inventa.ui.locations.flattenTree
import de.techkev.inventa.ui.locations.locationRows
import de.techkev.inventa.ui.locations.topLevelRow
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import de.techkev.inventa.ui.theme.ts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MoveViewModel @Inject constructor(
    private val repo: InventoryRepository,
    val nfc: NfcController,
    private val feedback: Feedback,
) : ViewModel() {
    val tree = repo.observeTree().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val itemId = MutableStateFlow<String?>(null)
    val item = itemId.flatMapLatest { it?.let(repo::observeItem) ?: flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val _done = Channel<String>(Channel.BUFFERED)
    val done = _done.receiveAsFlow()
    var kind = ""
    var id = ""
        set(value) {
            field = value
            if (kind != "location") itemId.value = value
        }

    /** Set once a target was taken: a double tap or a second scan must not move again and pop the screen twice. */
    private var busy = false

    fun moveTo(target: LocationEntity?) {
        if (busy) return
        busy = true
        viewModelScope.launch { doMove(target) }
    }

    private suspend fun doMove(target: LocationEntity?) {
        try {
            when (kind) {
                "checkin" -> repo.checkin(id, target?.id, move = true)
                "item" -> repo.moveItem(id, target?.id)
                else -> repo.moveLocation(id, target?.id)
            }
            feedback.success()
            _done.send(when {
                kind == "checkin" && target != null -> "Eingelagert in ${shortLabel(target)}"
                target == null -> "Auf oberste Ebene verschoben"
                else -> "Verschoben nach ${shortLabel(target)}"
            })
        } catch (e: CycleException) {
            busy = false // nothing happened, another target may be chosen
            feedback.error()
            _done.send("!" + (e.message ?: "Nicht möglich"))
        }
    }

    suspend fun resolve(token: String?, uid: String): LocationEntity? =
        token?.let { repo.locationByToken(it) } ?: uid.takeIf { it.isNotBlank() }?.let { repo.locationByNfcUid(it) }

    fun onScan(token: String?, uid: String) = viewModelScope.launch {
        val loc = resolve(token, uid)
        if (loc == null) {
            feedback.error()
            _done.send("!Unbekannter Tag")
        } else {
            moveTo(loc)
        }
    }
}

/**
 * "Verschieben" and "Einlagern": scan the target (NFC any time, QR on demand) or pick it from the list.
 * Both ways side by side; putting a taken-out item back also offers its previous location in one tap.
 */
@Composable
fun MoveScreen(nav: NavHostController, kind: String, id: String, vm: MoveViewModel = hiltViewModel()) {
    vm.kind = kind
    vm.id = id
    val tree by vm.tree.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val snackbar = LocalSnackbar.current
    val appVm = LocalAppVm.current
    var qr by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    BackHandler(enabled = qr) { qr = false }

    DisposableEffect(Unit) {
        val unregister = vm.nfc.register { scan ->
            vm.onScan(scan.token, scan.uid)
            true
        }
        onDispose { unregister() }
    }
    LaunchedEffect(Unit) {
        vm.done.collect { msg ->
            if (msg.startsWith("!")) {
                snackbar.showSnackbar(msg.drop(1))
            } else {
                nav.popBackStack()
                appVm.message(msg)
            }
        }
    }

    // Locations cannot move into themselves or their sub-locations.
    val excluded = remember(tree, kind, id) {
        if (kind != "location") emptySet() else {
            val set = hashSetOf(id)
            var grew = true
            while (grew) {
                grew = false
                for (l in tree) if (l.parentId in set && set.add(l.id)) grew = true
            }
            set
        }
    }
    val movedItem by vm.item.collectAsStateWithLifecycle()
    val subject = when (kind) {
        "location" -> catalog.locations[id]?.let(::shortLabel).orEmpty()
        else -> movedItem?.let { catalog.title(it) }
    }
    val checkin = kind == "checkin"
    val previous = if (checkin) movedItem?.previousLocationId?.let { catalog.locations[it] } else null
    val rows = remember(tree, query, excluded) { filterTree(flattenTree(tree), query).filter { it.loc.id !in excluded } }

    val card = Ink.card
    Column(Modifier.fillMaxSize().background(Ink.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Lucide.icon(Lucide.BACK), "Abbrechen", dropUnlessResumed { nav.popBackStack() })
            Column(Modifier.weight(1f)) {
                Text(if (checkin) "Einlagern in …" else "Verschieben nach …", style = Type.h2, color = Ink.ink)
                if (!subject.isNullOrBlank()) Text(subject, style = Type.caption, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // Shortcut: back where it was before. Outside the list, which keeps its scroll position when this appears.
        if (previous != null) {
            PrimaryButton("Zurück nach ${shortLabel(previous)}", { vm.moveTo(previous) },
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), icon = Lucide.icon(Lucide.PUT_BACK))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            // Way 1: scan the target.
            item(key = "__scan") {
                val shape = RoundedCornerShape(24.dp)
                Column(
                    Modifier.fillMaxWidth().softShadow(shape).clip(shape).background(Ink.card).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(if (checkin) "Tag oder QR-Code scannen" else "Ziel-Tag scannen", style = Type.h2, color = Ink.ink)
                    if (qr) {
                        CameraPermissionGate {
                            val camera = rememberCamera(onQr = { value ->
                                qr = false
                                vm.onScan(TagUrl.token(value), "")
                            })
                            Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp))) {
                                CameraPreview(camera, Modifier.fillMaxSize())
                            }
                        }
                        LinkButton("QR-Scan beenden", { qr = false }, Modifier.fillMaxWidth())
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            NfcCircle(outer = 72.dp, inner = 44.dp, icon = 22.dp, ring = 6.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Halte das Handy an den Tag", style = Type.bodySemi, color = Ink.ink)
                                Text("Der NFC-Tag der Box, des Regals oder Schranks, in den es soll.", style = ts(14.sp, lineHeight = 20.sp),
                                    color = Ink.ink2)
                            }
                        }
                        StrongButton("QR-Code scannen", { qr = true }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.QR), height = 52.dp)
                    }
                }
            }
            // Way 2: pick from the list.
            item(key = "__list_head") {
                val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                Column(
                    Modifier.fillMaxWidth().padding(top = 16.dp).clip(shape).background(Ink.card).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.icon(Lucide.MOVE), contentDescription = null, tint = Ink.ink2, modifier = Modifier.size(20.dp))
                        Text("Aus Liste wählen", style = Type.h2, color = Ink.ink)
                    }
                    SearchRow(query, { query = it }, "Ort suchen", filterCount = 0, onFilter = {}, showFilter = false, fieldColor = Ink.field)
                }
            }
            if (kind == "location" && query.isBlank()) topLevelRow(card) { vm.moveTo(null) }
            locationRows(rows, catalog, searching = query.isNotBlank(), background = card) { pick -> catalog.locations[pick]?.let(vm::moveTo) }
            item(key = "__list_end") {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)).background(Ink.card).padding(bottom = 12.dp)) {
                    if (rows.isEmpty()) Text("Kein Ort gefunden.", style = Type.small, color = Ink.ink2, modifier = Modifier.padding(20.dp))
                }
            }
        }
    }
}
