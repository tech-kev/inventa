package de.techkev.inventa.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavHostController
import dagger.hilt.android.lifecycle.HiltViewModel
import de.techkev.inventa.data.api.ActivityEntry
import de.techkev.inventa.data.api.AdminDevice
import de.techkev.inventa.data.api.AdminUser
import de.techkev.inventa.data.api.AiCosts
import de.techkev.inventa.data.api.BackupInfo
import de.techkev.inventa.data.api.InventaApi
import de.techkev.inventa.data.api.NewUser
import de.techkev.inventa.data.api.SystemInfo
import de.techkev.inventa.data.api.TypeBody
import de.techkev.inventa.data.api.UserPatch
import de.techkev.inventa.data.api.apiError
import de.techkev.inventa.data.db.LocationTypeEntity
import de.techkev.inventa.data.repo.InventoryRepository
import de.techkev.inventa.data.sync.SyncScheduler
import de.techkev.inventa.ui.AdminRoute
import de.techkev.inventa.ui.LocalAppVm
import de.techkev.inventa.ui.components.InventaSheet
import de.techkev.inventa.ui.components.LocationIcons
import de.techkev.inventa.ui.components.Lucide
import de.techkev.inventa.ui.components.OutlineButton
import de.techkev.inventa.ui.components.PrimaryButton
import de.techkev.inventa.ui.components.RoundIconButton
import de.techkev.inventa.ui.components.SectionTitle
import de.techkev.inventa.ui.components.SelectChip
import de.techkev.inventa.ui.components.TonalButton
import de.techkev.inventa.ui.components.TypeTile
import de.techkev.inventa.ui.components.parseColor
import de.techkev.inventa.ui.components.typeIcon
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/** Everything from the web settings, loaded from the server (admins only, online). */
@HiltViewModel
class AdminViewModel @Inject constructor(
    private val api: InventaApi,
    private val scheduler: SyncScheduler,
    repo: InventoryRepository,
) : ViewModel() {
    var settings by mutableStateOf<JsonObject?>(null)
        private set
    var users by mutableStateOf<List<AdminUser>?>(null)
        private set
    var devices by mutableStateOf<List<AdminDevice>?>(null)
        private set
    var backups by mutableStateOf<List<BackupInfo>?>(null)
        private set
    var system by mutableStateOf<SystemInfo?>(null)
        private set
    var costs by mutableStateOf<AiCosts?>(null)
        private set
    var activity by mutableStateOf<List<ActivityEntry>?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    val types = repo.observeTypes().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun run(done: ((String) -> Unit)? = null, ok: String? = null, block: suspend () -> Unit) = viewModelScope.launch {
        busy = true
        runCatching { block() }
            .onSuccess { error = null; if (ok != null) done?.invoke(ok) }
            .onFailure { e -> apiError(e).let { if (done != null) done(it) else error = it } }
        busy = false
    }

    fun load(section: String) = run {
        when (section) {
            "general", "ai", "backups" -> {
                settings = api.adminSettings()
                if (section == "ai") costs = api.aiCosts()
                if (section == "backups") backups = api.backups()
            }
            "users" -> users = api.users()
            "devices" -> devices = api.devices()
            "system" -> {
                system = api.system()
                activity = api.activity(100)
            }
        }
    }

    fun saveSettings(values: Map<String, JsonElement>, apiKey: String?, done: (String) -> Unit) = run(done, "Gespeichert") {
        settings = api.patchSettings(buildJsonObject {
            put("values", JsonObject(values))
            if (apiKey != null) put("openrouter_api_key", apiKey)
        })
        scheduler.syncNow()
    }

    fun createUser(u: NewUser, done: (String) -> Unit) = run(done, "Benutzer angelegt") {
        api.createUser(u)
        users = api.users()
    }

    fun updateUser(id: String, patch: UserPatch, done: (String) -> Unit) = run(done, "Gespeichert") {
        api.updateUser(id, patch)
        users = api.users()
    }

    fun deleteUser(id: String, done: (String) -> Unit) = run(done, "Benutzer gelöscht") {
        api.deleteUser(id)
        users = api.users()
    }

    fun revokeDevice(id: String, done: (String) -> Unit) = run(done, "Gerät widerrufen") {
        api.revokeDevice(id)
        devices = api.devices()
    }

    fun saveType(id: String?, body: TypeBody, done: (String) -> Unit) = run(done, "Gespeichert") {
        if (id == null) api.createType(body) else api.updateType(id, body)
        scheduler.syncNow()
    }

    fun deleteType(id: String, done: (String) -> Unit) = run(done, "Ort-Typ gelöscht") {
        api.deleteType(id)
        scheduler.syncNow()
    }

    fun createBackup(done: (String) -> Unit) = run(done, "Backup erstellt") {
        api.createBackup()
        backups = api.backups()
    }
}

private data class Section(val key: String, val title: String, val hint: String, val icon: String)

private val SECTIONS = listOf(
    Section("general", "Allgemein", "Basis-URL, Uploads, NFC, Etiketten, Papierkorb", Lucide.SETTINGS),
    Section("ai", "KI", "Modell, API-Key, Auslöser, Budget, Prompt", Lucide.SPARKLES),
    Section("types", "Ort-Typen", "Namen, Symbole und Farben", Lucide.TAG),
    Section("users", "Benutzer", "Anlegen, Rollen, Passwörter", Lucide.USERS),
    Section("devices", "Geräte", "Verbundene Apps widerrufen", Lucide.PHONE),
    Section("backups", "Backups", "Sicherungen und Zeitplan", Lucide.DATABASE),
    Section("system", "System", "Version, Statistik, Aktivität", Lucide.ACTIVITY),
)

private val timeFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())
private fun fmt(iso: String?) = iso?.let { runCatching { timeFmt.format(Instant.parse(it)) }.getOrNull() } ?: "–"

@Composable
fun AdminScreen(nav: NavHostController, section: String, vm: AdminViewModel = hiltViewModel()) {
    LaunchedEffect(section) { if (section.isNotEmpty()) vm.load(section) }
    val title = SECTIONS.firstOrNull { it.key == section }?.title ?: "Verwaltung"
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Lucide.icon(Lucide.BACK), "Zurück", dropUnlessResumed { nav.popBackStack() })
            Spacer(Modifier.width(4.dp))
            Text(title, style = Type.h1, color = Ink.ink, modifier = Modifier.weight(1f))
        }
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            vm.error?.let { e ->
                Text(e, style = Type.small, color = Ink.dangerInk,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.dangerBg).padding(14.dp))
                OutlineButton("Erneut versuchen", { vm.load(section) }, Modifier.fillMaxWidth(), height = 48.dp)
            }
            when (section) {
                "" -> SECTIONS.forEach { s -> NavRow(s.title, s.hint, s.icon) { nav.navigate(AdminRoute(s.key)) } }
                "general" -> vm.settings?.let { GeneralSection(it, vm) }
                "ai" -> vm.settings?.let { AiSection(it, vm) }
                "types" -> TypesSection(vm)
                "users" -> UsersSection(vm)
                "devices" -> DevicesSection(vm)
                "backups" -> vm.settings?.let { BackupsSection(it, vm) }
                "system" -> SystemSection(vm)
            }
        }
    }
}

@Composable
fun NavRow(title: String, hint: String, icon: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Ink.tonal), contentAlignment = Alignment.Center) {
            Icon(Lucide.icon(icon), contentDescription = null, tint = Ink.onTonal, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodySemi, color = Ink.ink)
            Text(hint, style = Type.caption, color = Ink.ink2)
        }
        Icon(Lucide.icon(Lucide.CHEVRON_RIGHT), contentDescription = null, tint = Ink.ink2, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

// --- settings form -----------------------------------------------------------------

/** Edits of one settings card; only changed keys are sent. */
private class Draft(private val base: JsonObject) {
    val values = mutableStateMapOf<String, JsonElement>()
    fun raw(key: String): JsonElement? = values[key] ?: base[key]
    fun str(key: String) = (raw(key) as? JsonPrimitive)?.contentOrNull ?: ""
    fun bool(key: String) = (raw(key) as? JsonPrimitive)?.booleanOrNull ?: false
    fun set(key: String, v: JsonElement) { if (base[key] == v) values.remove(key) else values[key] = v }
    val dirty get() = values.isNotEmpty()
}

@Composable
private fun rememberDraft(settings: JsonObject) = remember(settings) { Draft(settings) }

@Composable
private fun SwitchField(d: Draft, key: String, label: String, hint: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.bodySemi, color = Ink.ink)
            if (hint != null) Text(hint, style = Type.caption, color = Ink.ink2)
        }
        Switch(d.bool(key), { d.set(key, JsonPrimitive(it)) },
            colors = SwitchDefaults.colors(checkedTrackColor = Ink.accent))
    }
}

/** Numbers stay text while typing; the server validates the range. */
@Composable
private fun NumberField(d: Draft, key: String, label: String, hint: String? = null, decimal: Boolean = false) {
    var text by remember(d) { mutableStateOf(d.str(key)) }
    OutlinedTextField(text, { v ->
        text = v
        val parsed = if (decimal) v.replace(',', '.').toDoubleOrNull() else v.toIntOrNull()
        if (parsed != null) d.set(key, JsonPrimitive(parsed))
    }, label = { Text(label) }, supportingText = hint?.let { { Text(it) } }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))
}

@Composable
private fun TextField(d: Draft, key: String, label: String, hint: String? = null, minLines: Int = 1) {
    OutlinedTextField(d.str(key), { d.set(key, JsonPrimitive(it)) }, label = { Text(label) }, supportingText = hint?.let { { Text(it) } },
        singleLine = minLines == 1, minLines = minLines, modifier = Modifier.fillMaxWidth())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceField(d: Draft, key: String, label: String, options: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Type.bodySemi, color = Ink.ink)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, text) -> SelectChip(text, d.str(key) == value) { d.set(key, JsonPrimitive(value)) } }
        }
    }
}

@Composable
private fun SaveButton(d: Draft, vm: AdminViewModel, apiKey: String? = null, after: () -> Unit = {}) {
    val appVm = LocalAppVm.current
    val dirty = d.dirty || apiKey != null
    PrimaryButton(if (dirty) "Speichern" else "Keine Änderungen", {
        if (dirty && !vm.busy) vm.saveSettings(d.values.toMap(), apiKey) { appVm.message(it); after() }
    }, Modifier.fillMaxWidth(), height = 48.dp)
}

@Composable
private fun GeneralSection(s: JsonObject, vm: AdminViewModel) {
    val d = rememberDraft(s)
    val templates = (s["label_templates"] as? JsonObject).orEmpty().map { (k, v) ->
        k to ((v.jsonObject["name"] as? JsonPrimitive)?.contentOrNull ?: k)
    } + ("custom" to "Eigene Maße (im Web)")
    Card {
        TextField(d, "base_url", "Öffentliche Basis-URL", "Steht in jedem NFC-Tag und QR-Code. Sollte sich nicht mehr ändern.")
        NumberField(d, "max_upload_mb", "Maximale Bildgröße (MB)")
        SwitchField(d, "nfc_write_protect", "NFC-Tags schreibschützen", "Die App setzt beim Beschreiben ein Passwort.")
        ChoiceField(d, "label_template", "Etikettenvorlage", templates)
        NumberField(d, "trash_days", "Papierkorb endgültig leeren nach (Tagen)",
            "So lange lassen sich gelöschte Gegenstände und Orte wiederherstellen.")
        SaveButton(d, vm)
    }
}

@Composable
private fun AiSection(s: JsonObject, vm: AdminViewModel) {
    val d = rememberDraft(s)
    var newKey by remember(s) { mutableStateOf("") }
    var clearKey by remember(s) { mutableStateOf(false) }
    val keySet = (s["openrouter_api_key_set"] as? JsonPrimitive)?.booleanOrNull == true
    val masked = (s["openrouter_api_key_masked"] as? JsonPrimitive)?.contentOrNull
    vm.costs?.let { c ->
        Card {
            SectionTitle("Kosten")
            Text("Dieser Monat: ${usd(c.currentMonthUsd)} von ${usd(c.budgetUsd)} Budget", style = Type.small, color = Ink.ink)
            c.months.take(6).forEach { m -> Text("${m.month}: ${usd(m.costUsd)} · ${m.jobs} Anfragen", style = Type.caption, color = Ink.ink2) }
        }
    }
    Card {
        SwitchField(d, "ai_enabled", "KI-Analyse aktiv")
        Text("OpenRouter-API-Key: " + if (keySet) masked.orEmpty() else "nicht gesetzt", style = Type.small, color = Ink.ink2)
        OutlinedTextField(newKey, { newKey = it.trim(); clearKey = false }, label = { Text(if (keySet) "Neuen Key eintragen" else "API-Key") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        if (keySet) TextButton(onClick = { clearKey = true; newKey = "" }) {
            Text(if (clearKey) "Key wird beim Speichern entfernt" else "Key entfernen", color = Ink.dangerInk)
        }
        TextField(d, "ai_model", "Modell", "OpenRouter-ID, z. B. google/gemini-3.5-flash-lite")
        ChoiceField(d, "ai_trigger", "Auslöser", listOf("auto" to "Automatisch", "manual" to "Nur auf Knopfdruck"))
        NumberField(d, "ai_trigger_count", "Automatisch ab so vielen Gegenständen")
        NumberField(d, "ai_trigger_idle_minutes", "… oder nach so vielen Minuten ohne neues Foto")
        NumberField(d, "ai_images_per_request", "Bilder pro Anfrage")
        SwitchField(d, "ai_batch_enabled", "Batch-Modus", "Halber Preis, Ergebnisse kommen verzögert.")
        NumberField(d, "ai_monthly_budget_usd", "Monatsbudget (USD)", "0 = kein Limit", decimal = true)
        NumberField(d, "ai_confirm_threshold", "Schwelle „hohe Sicherheit“ (0 bis 1)", decimal = true)
        NumberField(d, "ai_max_attempts", "Versuche pro Gegenstand")
        NumberField(d, "ai_image_max_edge", "Bildgröße für die KI (Pixel, lange Kante)")
        NumberField(d, "ai_image_quality", "JPEG-Qualität für die KI")
        TextField(d, "ai_prompt", "Prompt", minLines = 6)
        SaveButton(d, vm, apiKey = if (clearKey) "" else newKey.ifBlank { null })
    }
}

private fun usd(v: Double) = String.format(Locale.GERMANY, "%.2f $", v)

@Composable
private fun BackupsSection(s: JsonObject, vm: AdminViewModel) {
    val d = rememberDraft(s)
    val appVm = LocalAppVm.current
    Card {
        NumberField(d, "backup_keep", "Backups aufbewahren (Anzahl)")
        NumberField(d, "backup_hour", "Uhrzeit des nächtlichen Backups (0 bis 23)")
        SaveButton(d, vm)
    }
    TonalButton(if (vm.busy) "Läuft …" else "Jetzt sichern", { if (!vm.busy) vm.createBackup { appVm.message(it) } }, Modifier.fillMaxWidth(),
        icon = Lucide.icon(Lucide.DATABASE))
    vm.backups?.let { list ->
        Card {
            SectionTitle("Vorhandene Backups")
            if (list.isEmpty()) Text("Noch keine.", style = Type.small, color = Ink.ink2)
            list.forEach { b ->
                Column {
                    Text(b.name, style = Type.smallSemi, color = Ink.ink)
                    Text("${fmt(b.createdAt)} · ${b.size / 1024} KB", style = Type.caption, color = Ink.ink2)
                }
            }
            Text("Herunterladen und wiederherstellen geht in der Web-Oberfläche.", style = Type.caption, color = Ink.ink2)
        }
    }
}

// --- types -------------------------------------------------------------------------

private val TYPE_COLORS = listOf("#d97706", "#2563eb", "#7c3aed", "#059669", "#db2777", "#475569", "#0891b2", "#dc2626", "#65a30d", "#64748b")

@Composable
private fun TypesSection(vm: AdminViewModel) {
    val types by vm.types.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<LocationTypeEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    types.forEach { t ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card).clickable(role = Role.Button) { editing = t }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TypeTile(t, 40.dp, 12.dp, 20.dp)
            Text(t.name, style = Type.bodySemi, color = Ink.ink, modifier = Modifier.weight(1f))
            Icon(Lucide.icon(Lucide.EDIT), contentDescription = "Bearbeiten", tint = Ink.ink2, modifier = Modifier.size(18.dp))
        }
    }
    TonalButton("Ort-Typ hinzufügen", { creating = true }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.PLUS))
    if (creating || editing != null) TypeSheet(editing, vm) { creating = false; editing = null }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TypeSheet(type: LocationTypeEntity?, vm: AdminViewModel, onClose: () -> Unit) {
    val appVm = LocalAppVm.current
    var name by remember { mutableStateOf(type?.name ?: "") }
    var icon by remember { mutableStateOf(type?.icon ?: "package") }
    var color by remember { mutableStateOf(type?.color ?: TYPE_COLORS.first()) }
    var confirmDelete by remember { mutableStateOf(false) }
    InventaSheet(onDismiss = onClose) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (type == null) "Neuer Ort-Typ" else "Ort-Typ bearbeiten", style = Type.h1, color = Ink.ink)
            OutlinedTextField(name, { name = it.take(64) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            IconChooser(icon, parseColor(color)) { icon = it }
            Text("Farbe", style = Type.bodySemi, color = Ink.ink)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TYPE_COLORS.forEach { c ->
                    Box(Modifier.size(40.dp).clip(CircleShape).background(parseColor(c))
                        .border(3.dp, if (c.equals(color, true)) Ink.ink else parseColor(c), CircleShape)
                        .clickable(role = Role.RadioButton) { color = c })
                }
            }
            PrimaryButton("Speichern", {
                if (name.isNotBlank()) vm.saveType(type?.id, TypeBody(name = name.trim(), icon = icon, color = color)) { appVm.message(it); onClose() }
            }, Modifier.fillMaxWidth(), height = 48.dp)
            if (type != null) OutlineButton("Löschen", { confirmDelete = true }, Modifier.fillMaxWidth(), height = 48.dp,
                icon = Lucide.icon(Lucide.TRASH))
        }
    }
    if (confirmDelete && type != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        containerColor = Ink.card,
        title = { Text("Ort-Typ löschen?", style = Type.h1) },
        text = { Text("Orte mit dem Typ „${type.name}“ bleiben erhalten und haben danach keinen Typ.", style = Type.small) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteType(type.id) { appVm.message(it); onClose() } }) {
            Text("Löschen", color = Ink.dangerInk) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
    )
}

/** Current icon as a row; tapping it opens the full grid, so colour and save stay close by. */
@Composable
private fun IconChooser(selected: String, color: Color, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Ink.borderSoft, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) { open = !open }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(typeIcon(selected), contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Text("Symbol: ${LocationIcons.byKey[selected]?.label ?: selected}", style = Type.bodySemi, color = Ink.ink,
            modifier = Modifier.weight(1f))
        Text(if (open) "Schließen" else "Ändern", style = Type.smallSemi, color = Ink.accent)
    }
    if (open) LocationIcons.groups.forEach { (group, icons) ->
        Text(group, style = Type.smallSemi, color = Ink.ink2)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            icons.chunked(ICON_COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { i ->
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .border(2.dp, if (i.key == selected) Ink.accent else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable(role = Role.RadioButton) { onSelect(i.key); open = false }
                                .padding(horizontal = 2.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(typeIcon(i.key), contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
                            Text(i.label, style = Type.caption, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(ICON_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private const val ICON_COLUMNS = 4

// --- users and devices -------------------------------------------------------------

@Composable
private fun UsersSection(vm: AdminViewModel) {
    var editing by remember { mutableStateOf<AdminUser?>(null) }
    var creating by remember { mutableStateOf(false) }
    vm.users?.forEach { u ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card).clickable(role = Role.Button) { editing = u }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(u.displayName.ifBlank { u.username }, style = Type.bodySemi, color = if (u.disabled) Ink.ink3 else Ink.ink)
                Text(listOf(u.username, if (u.role == "admin") "Administrator" else "Mitglied", if (u.disabled) "gesperrt" else null,
                    "zuletzt aktiv ${fmt(u.lastActive)}").filterNotNull().joinToString(" · "), style = Type.caption, color = Ink.ink2,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Lucide.icon(Lucide.EDIT), contentDescription = "Bearbeiten", tint = Ink.ink2, modifier = Modifier.size(18.dp))
        }
    }
    TonalButton("Benutzer anlegen", { creating = true }, Modifier.fillMaxWidth(), icon = Lucide.icon(Lucide.PLUS))
    if (creating || editing != null) UserSheet(editing, vm) { creating = false; editing = null }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserSheet(user: AdminUser?, vm: AdminViewModel, onClose: () -> Unit) {
    val appVm = LocalAppVm.current
    var username by remember { mutableStateOf(user?.username ?: "") }
    var displayName by remember { mutableStateOf(user?.displayName ?: "") }
    var password by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(user?.role ?: "member") }
    var disabled by remember { mutableStateOf(user?.disabled ?: false) }
    var confirmDelete by remember { mutableStateOf(false) }
    InventaSheet(onDismiss = onClose) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (user == null) "Neuer Benutzer" else "Benutzer bearbeiten", style = Type.h1, color = Ink.ink)
            if (user == null) OutlinedTextField(username, { username = it.trim() }, label = { Text("Benutzername") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(displayName, { displayName = it }, label = { Text("Anzeigename") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text(if (user == null) "Passwort" else "Neues Passwort (optional)") },
                supportingText = { Text(if (user == null) "Mindestens 8 Zeichen" else "Setzt das Passwort zurück und meldet alle Geräte ab.") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Text("Rolle", style = Type.bodySemi, color = Ink.ink)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip("Mitglied", role == "member") { role = "member" }
                SelectChip("Administrator", role == "admin") { role = "admin" }
            }
            if (user != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Gesperrt", style = Type.bodySemi, color = Ink.ink, modifier = Modifier.weight(1f))
                Switch(disabled, { disabled = it }, colors = SwitchDefaults.colors(checkedTrackColor = Ink.accent))
            }
            PrimaryButton("Speichern", {
                if (user == null) vm.createUser(NewUser(username, displayName.ifBlank { username }, password, role)) { appVm.message(it); if (it == "Benutzer angelegt") onClose() }
                else vm.updateUser(user.id, UserPatch(displayName = displayName, role = role, disabled = disabled,
                    password = password.ifBlank { null })) { appVm.message(it); if (it == "Gespeichert") onClose() }
            }, Modifier.fillMaxWidth(), height = 48.dp)
            if (user != null) OutlineButton("Löschen", { confirmDelete = true }, Modifier.fillMaxWidth(), height = 48.dp,
                icon = Lucide.icon(Lucide.TRASH))
        }
    }
    if (confirmDelete && user != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        containerColor = Ink.card,
        title = { Text("Benutzer löschen?", style = Type.h1) },
        text = { Text("„${user.displayName}“ wird abgemeldet und kann sich nicht mehr anmelden.", style = Type.small) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteUser(user.id) { appVm.message(it); onClose() } }) {
            Text("Löschen", color = Ink.dangerInk) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
    )
}

@Composable
private fun DevicesSection(vm: AdminViewModel) {
    val appVm = LocalAppVm.current
    var revoking by remember { mutableStateOf<AdminDevice?>(null) }
    vm.devices?.let { list ->
        if (list.isEmpty()) Text("Noch keine Geräte.", style = Type.small, color = Ink.ink2)
        list.forEach { d ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.card).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = Type.bodySemi, color = if (d.revokedAt != null) Ink.ink3 else Ink.ink)
                    Text(listOfNotNull(d.user, if (d.revokedAt != null) "widerrufen" else "zuletzt ${fmt(d.lastSeen)}").joinToString(" · "),
                        style = Type.caption, color = Ink.ink2)
                }
                if (d.revokedAt == null) TextButton(onClick = { revoking = d }) { Text("Widerrufen", color = Ink.dangerInk) }
            }
        }
    }
    revoking?.let { d ->
        AlertDialog(
            onDismissRequest = { revoking = null },
            containerColor = Ink.card,
            title = { Text("Gerät widerrufen?", style = Type.h1) },
            text = { Text("„${d.name}“ muss sich danach neu anmelden. Ist es dieses Gerät, wirst du abgemeldet.", style = Type.small) },
            confirmButton = { TextButton(onClick = { revoking = null; vm.revokeDevice(d.id) { appVm.message(it) } }) {
                Text("Widerrufen", color = Ink.dangerInk) } },
            dismissButton = { TextButton(onClick = { revoking = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun SystemSection(vm: AdminViewModel) {
    vm.system?.let { s ->
        Card {
            Text("Server-Version ${s.version}", style = Type.bodySemi, color = Ink.ink)
            Text("${s.counts.locations} Orte · ${s.counts.items} Gegenstände · ${s.counts.photos} Fotos · ${s.counts.users} Benutzer",
                style = Type.small, color = Ink.ink2)
            Text("Datenbank: ${s.dbSizeBytes / 1024} KB", style = Type.small, color = Ink.ink2)
        }
    }
    vm.activity?.let { list ->
        Card {
            SectionTitle("Aktivität")
            list.forEach { a ->
                Column(Modifier.heightIn(min = 40.dp)) {
                    Text(a.summary.ifBlank { a.action }, style = Type.small, color = Ink.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${a.user ?: "System"} · ${fmt(a.createdAt)}", style = Type.caption, color = Ink.ink2)
                }
            }
        }
    }
}
