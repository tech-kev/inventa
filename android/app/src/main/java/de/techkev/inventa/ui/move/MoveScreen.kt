package de.techkev.inventa.ui.move

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.core.TagUrl
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.repo.CycleException
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.nfc.Feedback
import de.techkev.inventa.nfc.NfcController
import de.techkev.inventa.ui.LocalSnackbar
import de.techkev.inventa.ui.components.CameraPermissionGate
import de.techkev.inventa.ui.components.CameraPreview
import de.techkev.inventa.ui.components.LocalCatalog
import de.techkev.inventa.ui.components.NumberText
import de.techkev.inventa.ui.components.TypeIcon
import de.techkev.inventa.ui.components.rememberCamera
import de.techkev.inventa.ui.locations.flattenTree
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MoveViewModel @Inject constructor(
    private val repo: InventoryRepository,
    val nfc: NfcController,
    private val feedback: Feedback,
) : ViewModel() {
    val tree = repo.observeTree().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val _done = Channel<String>(Channel.BUFFERED)
    val done = _done.receiveAsFlow()
    var kind = ""
    var id = ""

    fun moveTo(target: LocationEntity?) = viewModelScope.launch {
        try {
            if (kind == "item") repo.moveItem(id, target?.id) else repo.moveLocation(id, target?.id)
            feedback.success()
            _done.send(if (target == null) "Auf oberste Ebene verschoben" else "Verschoben nach ${formatNumber(target.number)} ${target.name}")
        } catch (e: CycleException) {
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

/** "Verschieben nach …": scan the target (NFC anywhere, QR via camera) or pick it from the tree. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveScreen(nav: NavHostController, kind: String, id: String, vm: MoveViewModel = hiltViewModel()) {
    vm.kind = kind
    vm.id = id
    val tree by vm.tree.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    val snackbar = LocalSnackbar.current
    var qr by remember { mutableStateOf(false) }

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
                snackbar.showSnackbar(msg)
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
    val subject = if (kind == "location") catalog.locations[id]?.let { "${formatNumber(it.number)} ${it.name}" } ?: "" else ""

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Verschieben nach …") },
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Abbrechen") } },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Card(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.Outlined.Nfc, null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        if (subject.isNotBlank()) Text(subject, style = MaterialTheme.typography.titleMedium)
                        Text("Halte das Handy an den Tag des Ziels oder wähle es unten aus.")
                    }
                }
            }
            if (qr) {
                CameraPermissionGate {
                    val camera = rememberCamera(onQr = { value ->
                        qr = false
                        vm.onScan(TagUrl.token(value), "")
                    })
                    CameraPreview(camera, Modifier.fillMaxWidth().height(260.dp).padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)))
                }
            } else {
                FilledTonalButton(onClick = { qr = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp)) {
                    Icon(Icons.Outlined.QrCodeScanner, null); Text("  QR-Code scannen")
                }
            }
            LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
                if (kind == "location") item {
                    Box(Modifier.fillMaxWidth().clickable { vm.moveTo(null) }.heightIn(min = 56.dp).padding(16.dp)) {
                        Text("Oberste Ebene", style = MaterialTheme.typography.bodyLarge)
                    }
                    HorizontalDivider()
                }
                items(flattenTree(tree, tree.map { it.id }.toSet()).filter { it.loc.id !in excluded }, key = { it.loc.id }) { row ->
                    Row(
                        Modifier.fillMaxWidth().clickable { catalog.locations[row.loc.id]?.let(vm::moveTo) }
                            .heightIn(min = 56.dp).padding(start = (16 + row.depth * 20).dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TypeIcon(catalog.type(row.loc.typeId), 28.dp)
                        NumberText(row.loc.number, 17.sp)
                        Text(row.loc.name, maxLines = 1)
                    }
                }
            }
        }
    }
}
