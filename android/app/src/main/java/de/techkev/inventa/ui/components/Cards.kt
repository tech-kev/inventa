package de.techkev.inventa.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.techkev.inventa.ui.isTopScreen
import androidx.compose.ui.unit.sp
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.db.ItemEntity
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.db.LocationWithCount
import de.techkev.inventa.data.repo.CatalogSnapshot
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import de.techkev.inventa.ui.theme.ts
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// --- shadows ----------------------------------------------------------------------

/** Soft two-layer card shadow from the prototype (`0 1px 2px …, 0 6px 20px …`), approximated. */
@Composable
fun Modifier.softShadow(shape: Shape, elevation: Dp = 6.dp): Modifier {
    val c = Ink
    if (c.dark) return this
    return shadow(elevation, shape, clip = false, ambientColor = c.shadow.copy(alpha = 0.10f), spotColor = c.shadow.copy(alpha = 0.16f))
}

// --- buttons ----------------------------------------------------------------------

@Composable
private fun BaseButton(
    text: String,
    onClick: () -> Unit,
    bg: Color,
    fg: Color,
    modifier: Modifier,
    height: Dp,
    radius: Dp,
    style: TextStyle,
    icon: ImageVector?,
    iconSize: Dp,
    enabled: Boolean,
    border: Color? = null,
    gap: Dp = 8.dp,
) {
    val shape = RoundedCornerShape(radius)
    Row(
        modifier.height(height).clip(shape).background(if (enabled) bg else bg.copy(alpha = 0.5f))
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(iconSize))
        Text(text, style = style, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Teal, white text. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, height: Dp = 56.dp,
                  radius: Dp = 16.dp, enabled: Boolean = true, shadow: Boolean = false) {
    val shape = RoundedCornerShape(radius)
    val m = if (shadow && !Ink.dark) modifier.shadow(6.dp, shape, clip = false, ambientColor = Ink.accent.copy(alpha = 0.25f),
        spotColor = Ink.accent.copy(alpha = 0.35f)) else modifier
    BaseButton(text, onClick, Ink.accent, Color.White, m, height, radius, Type.bodySemi, icon, 20.dp, enabled)
}

/** Light teal, dark teal text. */
@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, height: Dp = 48.dp,
                radius: Dp = 14.dp, style: TextStyle = Type.smallSemi, enabled: Boolean = true) =
    BaseButton(text, onClick, Ink.tonal, Ink.onTonal, modifier, height, radius, style, icon, 18.dp, enabled, gap = 6.dp)

/** Near-black ("QR-Code scannen"). */
@Composable
fun StrongButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, height: Dp = 56.dp) =
    BaseButton(text, onClick, Ink.strong, Ink.onStrong, modifier, height, 16.dp, Type.bodySemi, icon, 20.dp, true)

/** White with grey border ("+ Foto"). */
@Composable
fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, height: Dp = 56.dp) =
    BaseButton(text, onClick, Ink.card, Ink.ink, modifier, height, 16.dp, Type.bodySemi, icon, 20.dp, true, border = Ink.border, gap = 6.dp)

/** Teal text only. */
@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, height: Dp = 48.dp) =
    BaseButton(text, onClick, Color.Transparent, Ink.link, modifier, height, 18.dp, Type.smallSemi, icon, 18.dp, true, gap = 4.dp)

/** Round icon button with a 48 dp touch target. */
@Composable
fun RoundIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier,
                    size: Dp = 44.dp, iconSize: Dp = 22.dp, bg: Color = Color.Transparent, tint: Color = Ink.ink) {
    Box(
        modifier.size(maxOf(size, 48.dp)).clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

// --- search -----------------------------------------------------------------------

/** Round search field plus round filter button (teal with badge when filters are active). */
@Composable
fun SearchRow(query: String, onQuery: (String) -> Unit, placeholder: String, filterCount: Int, onFilter: () -> Unit,
              modifier: Modifier = Modifier, showFilter: Boolean = true, fieldColor: Color? = null) {
    val pill = RoundedCornerShape(24.dp)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.weight(1f).height(48.dp).then(if (fieldColor == null) Modifier.softShadow(pill, 4.dp) else Modifier)
                .clip(pill).background(fieldColor ?: Ink.card)
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Lucide.icon(Lucide.SEARCH), contentDescription = null, tint = Ink.ink2, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text(placeholder, style = Type.body, color = Ink.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    textStyle = Type.body.copy(color = Ink.ink), cursorBrush = SolidColor(Ink.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Suche" },
                )
            }
            if (query.isNotEmpty()) {
                Box(Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button) { onQuery("") }
                    .semantics { contentDescription = "Suche leeren" }, contentAlignment = Alignment.Center) {
                    Icon(Lucide.icon(Lucide.X), contentDescription = null, tint = Ink.ink2, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (!showFilter) return@Row
        val active = filterCount > 0
        Box(Modifier.size(48.dp)) {
            Box(
                Modifier.size(48.dp).softShadow(CircleShape, 4.dp).clip(CircleShape).background(if (active) Ink.accent else Ink.card)
                    .clickable(role = Role.Button, onClick = onFilter)
                    .semantics { contentDescription = if (active) "Erweiterte Filter, $filterCount aktiv" else "Erweiterte Filter" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.icon(Lucide.SLIDERS), contentDescription = null, tint = if (active) Color.White else Ink.ink,
                    modifier = Modifier.size(20.dp))
            }
            if (active) {
                Box(Modifier.align(Alignment.TopEnd).offset(2.dp, (-2).dp).defaultMinSize(20.dp, 20.dp).clip(CircleShape)
                    .background(Ink.badge).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                    Text("$filterCount", style = ts(12.sp, FontWeight.W700, lineHeight = 20.sp), color = Color.White)
                }
            }
        }
    }
}

// --- locations --------------------------------------------------------------------

data class LocStats(val children: Int = 0, val itemsDeep: Int = 0, val itemsDirect: Int = 0)

/** Direct sub-locations and items counted over the whole subtree. */
fun locationStats(tree: List<LocationWithCount>): Map<String, LocStats> {
    val ids = tree.map { it.id }.toSet()
    val kids = tree.groupBy { if (it.parentId in ids) it.parentId else null }
    val out = HashMap<String, LocStats>()
    fun deep(l: LocationWithCount, seen: MutableSet<String>): Int {
        if (!seen.add(l.id)) return 0
        out[l.id]?.let { return it.itemsDeep }
        val total = l.itemCount + kids[l.id].orEmpty().sumOf { deep(it, seen) }
        out[l.id] = LocStats(kids[l.id].orEmpty().size, total, l.itemCount)
        return total
    }
    tree.forEach { deep(it, HashSet()) }
    return out
}

fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

fun placeMeta(typeName: String?, stats: LocStats): String = buildList {
    add(typeName ?: "Ohne Typ")
    if (stats.children > 0) add(plural(stats.children, "Unterort", "Unterorte"))
    add(plural(stats.itemsDeep, "Gegenstand", "Gegenstände"))
}.joinToString(" · ")

/** Location card (Home "Meine Orte" and "Unterorte"). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaceCard(loc: LocationEntity, stats: LocStats, catalog: CatalogSnapshot, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val type = catalog.type(loc.typeId)
    val color = typeInk(type)
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).softShadow(shape).clip(shape).background(Ink.card)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Verschieben")
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        TypeTile(type, 48.dp, 14.dp, 24.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (loc.number != null) Text(formatNumber(loc.number), style = ts(16.sp, FontWeight.W800), color = color)
                Text(loc.name.ifBlank { "Ohne Namen" }, style = Type.bodySemi, color = Ink.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(placeMeta(type?.name, stats), style = Type.small, color = Ink.ink2)
        }
        Icon(Lucide.icon(Lucide.CHEVRON_RIGHT), contentDescription = null, tint = Ink.ink2, modifier = Modifier.size(20.dp))
    }
}

// --- items ------------------------------------------------------------------------

/** AI suggestion waiting for confirmation (in the web UI). */
fun CatalogSnapshot.isAi(item: ItemEntity) = item.status != "confirmed" && suggestion(item.id) != null

/** Photo thumbnail with "3×" badge (bottom left) or a photo count (bottom right). */
@Composable
fun ItemThumb(item: ItemEntity, catalog: CatalogSnapshot, size: Dp, modifier: Modifier = Modifier, radius: Dp = 12.dp) {
    Box(modifier.size(size)) {
        PhotoImage(catalog.mainPhoto(item.id), contentDescription = null, category = item.category,
            modifier = Modifier.size(size).clip(RoundedCornerShape(radius)), placeholderIconSize = size * 0.44f)
        if (item.quantity > 1) CountBadge("${item.quantity}×", Modifier.align(Alignment.BottomStart).padding(4.dp))
    }
}

@Composable
fun CountBadge(text: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCC12181C)).padding(horizontal = 6.dp)) {
        Text(text, style = ts(12.sp, FontWeight.W700, lineHeight = 20.sp), color = Color.White)
    }
}

@Composable
fun AiBadge(modifier: Modifier = Modifier) {
    Row(
        modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(Ink.tonal).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Lucide.icon(Lucide.SPARK), contentDescription = null, tint = Ink.onTonal, modifier = Modifier.size(12.dp))
        Text("KI-Vorschlag", style = Type.captionSemi, color = Ink.onTonal)
    }
}

/** "Entnommen: Reparatur" on rows and in the item details. */
@Composable
fun CheckedOutBadge(reason: String, modifier: Modifier = Modifier) {
    Row(
        modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(Ink.warnBg).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Lucide.icon(Lucide.PACKAGE_OPEN), contentDescription = null, tint = Ink.warnInk, modifier = Modifier.size(12.dp))
        Text(if (reason.isBlank()) "Entnommen" else "Entnommen: $reason", style = Type.captionSemi, color = Ink.warnInk,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Search hit: 64 dp thumbnail, name, one line of description, location path with a dot in the type colour. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ResultRow(item: ItemEntity, catalog: CatalogSnapshot, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    // Taken out: show where it was before.
    val wasIn = if (item.checkedOutAt != null) item.previousLocationId else null
    val locId = item.locationId ?: wasIn
    val leaf = catalog.path(locId).lastOrNull()
    val locColor = typeInk(leaf?.let { catalog.type(it.typeId) })
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Ink.card)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Verschieben").padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ItemThumb(item, catalog, 64.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(catalog.title(item), style = Type.bodySemi, color = Ink.ink,
                fontStyle = if (catalog.isAi(item)) FontStyle.Italic else FontStyle.Normal)
            if (item.description.isNotBlank()) Text(item.description, style = Type.small, color = Ink.ink2, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(locColor))
                Text(when {
                    item.locationId != null -> catalog.shortPath(item.locationId)
                    wasIn != null -> "vorher in ${catalog.shortPath(wasIn)}"
                    else -> "Ohne Ort"
                }, style = Type.captionSemi,
                    color = locColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (item.checkedOutAt != null) CheckedOutBadge(item.checkoutReason)
        }
    }
}

/** Content row in a location: 72 dp thumbnail, name, two lines of description, AI badge. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContentRow(item: ItemEntity, catalog: CatalogSnapshot, onClick: () -> Unit, onLongClick: () -> Unit) {
    val ai = catalog.isAi(item)
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(Ink.card)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Verschieben").padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ItemThumb(item, catalog, 72.dp)
        Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(catalog.title(item), style = Type.bodySemi, color = Ink.ink, fontStyle = if (ai) FontStyle.Italic else FontStyle.Normal)
            if (item.description.isNotBlank()) Text(item.description, style = ts(14.sp, lineHeight = 20.sp), color = Ink.ink2,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (ai) AiBadge()
            if (item.checkedOutAt != null) CheckedOutBadge(item.checkoutReason)
        }
    }
}

/** "heute" / "vor 3 T." */
fun relativeDays(epochMs: Long, today: LocalDate = LocalDate.now()): String {
    val day = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate()
    val d = ChronoUnit.DAYS.between(day, today)
    return if (d <= 0) "heute" else "vor $d T."
}

// --- misc -------------------------------------------------------------------------

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Type.h2, color = Ink.ink, modifier = modifier)
}

/** Uppercase group label in sheets ("TYP", "KATEGORIE"). */
@Composable
fun Overline(text: String) {
    Text(text.uppercase(), style = Type.overline, color = Ink.ink3)
}

/** Small rounded label chip (28 dp). */
@Composable
fun InfoChip(text: String, bg: Color, fg: Color, icon: ImageVector? = null) {
    Row(
        Modifier.height(28.dp).clip(RoundedCornerShape(14.dp)).background(bg).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
        Text(text, style = Type.captionSemi, color = fg)
    }
}

/** Selectable filter chip with check mark. */
@Composable
fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.heightIn(min = 48.dp).clickable(role = Role.Checkbox, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.height(36.dp).clip(shape).background(if (selected) Ink.selected else Ink.card)
                .border(1.dp, if (selected) Ink.accent else Ink.border, shape).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selected) Icon(Lucide.icon(Lucide.CHECK, 2.5f), contentDescription = null, tint = Ink.onTonal, modifier = Modifier.size(16.dp))
            Text(label, style = ts(14.sp, FontWeight.W500), color = if (selected) Ink.onTonal else Ink.ink)
        }
    }
}

/** Teal NFC circle with soft rings (capture start, tag step). */
@Composable
fun NfcCircle(outer: Dp, inner: Dp, icon: Dp, ring: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(outer + ring * 2), contentAlignment = Alignment.Center) {
        Box(Modifier.size(outer + ring * 2).clip(CircleShape).background(Ink.accent.copy(alpha = 0.035f)))
        Box(Modifier.size(outer + ring).clip(CircleShape).background(Ink.accent.copy(alpha = 0.06f)))
        Box(Modifier.size(outer).clip(CircleShape).background(Ink.tonal), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(inner).shadow(8.dp, CircleShape, ambientColor = Ink.accent.copy(alpha = 0.35f),
                    spotColor = Ink.accent.copy(alpha = 0.35f)).clip(CircleShape).background(Ink.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.icon(Lucide.NFC), contentDescription = null, tint = Color.White, modifier = Modifier.size(icon))
            }
        }
    }
}

/** Big teal check mark with a soft ring. */
@Composable
fun CheckBubble(size: Dp, icon: Dp, ring: Dp) {
    Box(Modifier.size(size + ring * 2), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size + ring * 2).clip(CircleShape).background(Ink.accent.copy(alpha = 0.10f)))
        Box(Modifier.size(size).clip(CircleShape).background(Ink.accent), contentAlignment = Alignment.Center) {
            Icon(Lucide.icon(Lucide.CHECK, 2.5f), contentDescription = null, tint = Color.White, modifier = Modifier.size(icon))
        }
    }
}

/** − value + with 44 dp round buttons. */
@Composable
fun Stepper(value: Int, onChange: (Int) -> Unit, min: Int = 1) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RoundIconButton(Lucide.icon(Lucide.MINUS), "Weniger", { onChange((value - 1).coerceAtLeast(min)) }, bg = Ink.chip, iconSize = 20.dp)
        Text("$value", style = ts(24.sp, FontWeight.W700), color = Ink.ink, modifier = Modifier.width(32.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        RoundIconButton(Lucide.icon(Lucide.PLUS), "Mehr", { onChange(value + 1) }, bg = Ink.chip, iconSize = 20.dp)
    }
}

/**
 * Bottom sheet in the prototype style: white, 28 dp top corners, small grey handle.
 * Hidden while a screen opened from it is on top (see [isTopScreen]) and shown
 * again on return.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventaSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (!isTopScreen()) return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = Ink.card,
        contentColor = Ink.ink,
        scrimColor = Ink.scrim,
        dragHandle = { SheetHandle(Modifier.padding(top = 12.dp)) },
        content = content,
    )
}

@Composable
fun SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.size(32.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Ink.border))
}

/** Labelled text field (52 dp, 14 dp radius, grey border). Tapping the label or the box focuses the input. */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    trailing: (@Composable RowScope.() -> Unit)? = null,
    focusRequester: FocusRequester = remember { FocusRequester() },
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus: () -> Unit = {
        focusRequester.requestFocus()
        keyboard?.show()
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.captionSemi, color = Ink.ink3, modifier = Modifier.clickable(
            interactionSource = null, indication = null, onClick = focus).clearAndSetSemantics {})
        val shape = RoundedCornerShape(14.dp)
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(shape).border(1.dp, Ink.border, shape).background(Ink.card)
                .clickable(interactionSource = null, indication = null, onClick = focus)
                .padding(start = 14.dp, end = if (trailing != null) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, style = Type.body, color = Ink.ink2, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics {})
                BasicTextField(
                    value = value, onValueChange = onValueChange, singleLine = true,
                    textStyle = Type.body.copy(color = Ink.ink), cursorBrush = SolidColor(Ink.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).semantics { contentDescription = label },
                )
            }
            trailing?.invoke(this)
        }
    }
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))

val NoPadding = PaddingValues(0.dp)
