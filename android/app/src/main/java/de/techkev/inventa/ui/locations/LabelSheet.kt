package de.techkev.inventa.ui.locations

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.api.LabelRequest
import de.techkev.inventa.data.api.apiError
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.repo.SearchFilter
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.Stepper
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class LabelViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: InventaApi,
    private val repo: InventoryRepository,
) : ViewModel() {
    var busy by mutableStateOf(false)
        private set

    /** Renders the label sheet on the server (same PDF as the web UI) and returns the local file. */
    fun pdf(locationId: String, withChildren: Boolean, start: Int, outline: Boolean, done: (Result<File>) -> Unit) = viewModelScope.launch {
        busy = true
        val result = runCatching {
            val all = repo.allLocations()
            val ids = if (withChildren) {
                val sub = SearchFilter.subtree(locationId, all)
                all.filter { it.id in sub }.sortedBy { it.number ?: Int.MAX_VALUE }.map { it.id }
            } else listOf(locationId)
            val body = api.labelsPdf(LabelRequest(locationIds = ids, startPosition = start, outline = outline))
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "labels").apply { mkdirs() }
                File(dir, "inventa-etiketten.pdf").also { f -> body.byteStream().use { input -> f.outputStream().use { input.copyTo(it) } } }
            }
        }
        busy = false
        done(result)
    }
}

private fun openPdf(context: Context, file: File): Boolean {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        context.startActivity(Intent.createChooser(view, "Etiketten öffnen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

/** Label sheet as PDF: this location (optionally with sub-locations), from label N on the sheet. */
@Composable
fun LabelSheet(locationId: String, onDismiss: () -> Unit, vm: LabelViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val appVm = LocalAppVm.current
    var withChildren by rememberSaveable { mutableStateOf(false) }
    var outline by rememberSaveable { mutableStateOf(false) }
    var start by rememberSaveable { mutableStateOf(1) }
    InventaSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Etikett drucken", style = Type.h1, color = Ink.ink)
            Text("Erstellt ein PDF mit QR-Code im Bogenformat aus den Einstellungen. Braucht Verbindung zum Server.",
                style = Type.small, color = Ink.ink2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Unterorte mitdrucken", style = Type.bodySemi, color = Ink.ink, modifier = Modifier.weight(1f))
                Switch(withChildren, { withChildren = it }, colors = SwitchDefaults.colors(checkedTrackColor = Ink.accent))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Start bei Etikett", style = Type.bodySemi, color = Ink.ink)
                    Text("Für angebrochene Bögen", style = Type.caption, color = Ink.ink2)
                }
                Stepper(start, { start = it.coerceIn(1, 80) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Rahmen um Etiketten", style = Type.bodySemi, color = Ink.ink, modifier = Modifier.weight(1f))
                Switch(outline, { outline = it }, colors = SwitchDefaults.colors(checkedTrackColor = Ink.accent))
            }
            PrimaryButton(if (vm.busy) "Wird erstellt …" else "PDF erstellen", {
                if (!vm.busy) vm.pdf(locationId, withChildren, start, outline) { r ->
                    r.onSuccess { f ->
                        if (openPdf(context, f)) onDismiss() else appVm.message("Keine App zum Öffnen von PDFs gefunden.")
                    }.onFailure { appVm.message(apiError(it)) }
                }
            }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.PRINTER))
        }
    }
}
