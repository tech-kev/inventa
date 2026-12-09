package de.techkev.inventa.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Chair
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Inventory
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.outlined.Warehouse
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import de.techkev.inventa.core.formatNumber
import de.techkev.inventa.data.db.LocationEntity
import de.techkev.inventa.data.db.LocationTypeEntity
import de.techkev.inventa.data.db.PhotoEntity
import de.techkev.inventa.data.repo.CatalogSnapshot
import java.io.File

/** Server URL for remote photo URLs. */
val LocalServerUrl = compositionLocalOf { "" }
val LocalCatalog = compositionLocalOf { CatalogSnapshot() }

/** Same keys as the web UI (Lucide names), mapped to Material icons. */
fun typeIcon(name: String?): ImageVector = when (name) {
    "box" -> Icons.Outlined.Inventory
    "boxes" -> Icons.Outlined.ViewModule
    "layers" -> Icons.Outlined.Layers
    "library" -> Icons.Outlined.LibraryBooks
    "archive" -> Icons.Outlined.Archive
    "inbox" -> Icons.Outlined.Inbox
    "door-open" -> Icons.Outlined.MeetingRoom
    "square-dashed" -> Icons.Outlined.CropFree
    "home" -> Icons.Outlined.Home
    "warehouse" -> Icons.Outlined.Warehouse
    "armchair" -> Icons.Outlined.Chair
    "refrigerator" -> Icons.Outlined.Kitchen
    "briefcase" -> Icons.Outlined.Work
    "shopping-bag" -> Icons.Outlined.ShoppingBag
    "folder" -> Icons.Outlined.Folder
    "wrench" -> Icons.Outlined.Build
    "car" -> Icons.Outlined.DirectionsCar
    else -> Icons.Outlined.Inventory2
}

fun parseColor(hex: String?): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF64748B))

@Composable
fun TypeIcon(type: LocationTypeEntity?, size: Dp = 32.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.22f)).background(parseColor(type?.color)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(typeIcon(type?.icon), contentDescription = type?.name ?: "Ohne Typ", tint = Color.White,
            modifier = Modifier.size(size * 0.6f))
    }
}

@Composable
fun NumberText(number: Int?, fontSize: TextUnit = 16.sp, modifier: Modifier = Modifier) {
    Text(formatNumber(number), fontSize = fontSize, fontWeight = FontWeight.Black, modifier = modifier, maxLines = 1)
}

@Composable
fun LocationLabel(loc: LocationEntity, catalog: CatalogSnapshot, iconSize: Dp = 28.dp, fontSize: TextUnit = 16.sp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TypeIcon(catalog.type(loc.typeId), iconSize)
        NumberText(loc.number, fontSize)
        Text(loc.name, fontSize = fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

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

@Composable
fun PhotoImage(
    photo: PhotoEntity?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    preferOriginal: Boolean = false,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val model = photoModel(photo, LocalServerUrl.current, preferOriginal)
    if (model == null) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.ImageNotSupported, contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        AsyncImage(model = model, contentDescription = contentDescription, contentScale = contentScale,
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

@Composable
fun EmptyState(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 12.dp))
    }
}
