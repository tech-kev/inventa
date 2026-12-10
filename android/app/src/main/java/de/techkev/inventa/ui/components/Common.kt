package de.techkev.inventa.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Chair
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.outlined.Warehouse
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.db.LocationTypeEntity
import de.techkev.inventa.data.db.PhotoEntity
import de.techkev.inventa.data.repo.CatalogSnapshot
import de.techkev.inventa.ui.theme.Ink
import de.techkev.inventa.ui.theme.Type
import java.io.File

/** Server URL for remote photo URLs. */
val LocalServerUrl = compositionLocalOf { "" }
val LocalCatalog = compositionLocalOf { CatalogSnapshot() }

/** Same keys as the web UI (Lucide names). Prototype icons are drawn 1:1, the rest falls back to Material. */
fun typeIcon(name: String?, stroke: Float = 2f): ImageVector = when (name) {
    "package", "box" -> Lucide.icon(Lucide.PACKAGE, stroke)
    "layers" -> Lucide.icon(Lucide.LAYERS, stroke)
    "library" -> Lucide.icon(Lucide.LIBRARY, stroke)
    "archive" -> Lucide.icon(Lucide.ARCHIVE, stroke)
    "inbox" -> Lucide.icon(Lucide.INBOX, stroke)
    "door-open" -> Lucide.icon(Lucide.DOOR, stroke)
    "square-dashed" -> Lucide.icon(Lucide.DASHED, stroke)
    "wrench" -> Lucide.icon(Lucide.WRENCH, stroke)
    "boxes" -> Icons.Outlined.ViewModule
    "home" -> Icons.Outlined.Home
    "warehouse" -> Icons.Outlined.Warehouse
    "armchair" -> Icons.Outlined.Chair
    "refrigerator" -> Icons.Outlined.Kitchen
    "briefcase" -> Icons.Outlined.Work
    "shopping-bag" -> Icons.Outlined.ShoppingBag
    "folder" -> Icons.Outlined.Folder
    "car" -> Icons.Outlined.DirectionsCar
    else -> Lucide.icon(Lucide.PACKAGE, stroke)
}

private val Slate = Color(0xFF475569)

fun parseColor(hex: String?): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Slate)

fun typeColor(type: LocationTypeEntity?): Color = type?.let { parseColor(it.color) } ?: Slate

/** Type colour for text and icons on cards; lightened in dark mode until it reads on the dark surface. */
@Composable
fun typeInk(type: LocationTypeEntity?): Color {
    val c = typeColor(type)
    if (!Ink.dark) return c
    var out = c
    var i = 0
    while (out.luminance() < 0.22f && i < 12) {
        out = lerp(out, Color.White, 0.12f)
        i++
    }
    return out
}

/** WCAG contrast ratio of white text on `bg`. */
fun contrastWithWhite(bg: Color): Float = 1.05f / (bg.luminance() + 0.05f)

/** Darkens `bg` until white text reaches 4.5:1 (camera banner on the type colour). */
fun readableOnWhiteText(bg: Color): Color {
    var c = bg
    var i = 0
    while (contrastWithWhite(c) < 4.5f && i < 20) {
        c = lerp(c, Color.Black, 0.08f)
        i++
    }
    return c
}

/** Type icon tile: type colour at ~10 % alpha as background, icon in the type colour. */
@Composable
fun TypeTile(type: LocationTypeEntity?, size: Dp = 48.dp, radius: Dp = 14.dp, iconSize: Dp = 24.dp) {
    val color = typeInk(type)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(radius)).background(color.copy(alpha = if (Ink.dark) 0.16f else 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(typeIcon(type?.icon), contentDescription = type?.name ?: "Ohne Typ", tint = color, modifier = Modifier.size(iconSize))
    }
}

/** "#012 Elektro", or just the name while the server has not assigned a number yet. */
fun shortLabel(loc: LocationEntity): String =
    if (loc.number != null) "${formatNumber(loc.number)} ${loc.name}".trim() else loc.name.ifBlank { "Ohne Namen" }

/** "Keller › #021 Regal 2", every segment as [shortLabel]. */
fun CatalogSnapshot.shortPath(locationId: String?): String = path(locationId).joinToString(" › ") { shortLabel(it) }

/** Local file first (own captures, downloaded originals/thumbs), else the server. */
fun photoModel(photo: PhotoEntity?, serverUrl: String, preferOriginal: Boolean = false): Any? {
    photo ?: return null
    val local = photo.localPath?.let(::File)?.takeIf { it.exists() }
    val thumb = photo.thumbPath?.let(::File)?.takeIf { it.exists() }
    val remote = if (photo.uploaded && serverUrl.isNotBlank()) {
        "${serverUrl.trimEnd('/')}/api/photos/${photo.id}/${if (preferOriginal) "original" else "thumb"}"
    } else null
    return if (preferOriginal) local ?: remote ?: thumb else thumb ?: local ?: remote
}

/** Placeholder colours by category (prototype palette), used only while no photo is available. */
private val categoryTints = listOf(
    Color(0xFFE0F2FE) to Color(0xFF0369A1),
    Color(0xFFFEF3C7) to Color(0xFF92400E),
    Color(0xFFFCE7F3) to Color(0xFF9D174D),
    Color(0xFFDCFCE7) to Color(0xFF166534),
    Color(0xFFEDE9FE) to Color(0xFF5B21B6),
)

fun categoryTint(category: String?): Pair<Color, Color> =
    categoryTints[Math.floorMod((category ?: "").lowercase().hashCode(), categoryTints.size)]

/**
 * Photo with a category-coloured placeholder behind it; the placeholder stays
 * visible when there is no photo (or it cannot be loaded).
 */
@Composable
fun PhotoImage(
    photo: PhotoEntity?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    preferOriginal: Boolean = false,
    contentScale: ContentScale = ContentScale.Crop,
    category: String? = null,
    placeholderIconSize: Dp = 28.dp,
) {
    val model = photoModel(photo, LocalServerUrl.current, preferOriginal)
    val (tint, ink) = categoryTint(category)
    Box(modifier.background(tint), contentAlignment = Alignment.Center) {
        Icon(Lucide.icon(Lucide.PACKAGE, 1.75f), contentDescription = if (model == null) contentDescription else null, tint = ink,
            modifier = Modifier.size(placeholderIconSize))
        if (model != null) {
            AsyncImage(model = model, contentDescription = contentDescription, contentScale = contentScale, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, textAlign = TextAlign.Center, color = Ink.ink2, style = Type.small)
    }
}
