package de.techkev.inventa.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.techkev.inventa.data.db.ItemEntity

/** Photo-first tile for grids. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemTile(item: ItemEntity, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, showPath: Boolean = false) {
    val catalog = LocalCatalog.current
    val title = catalog.title(item)
    Column(
        Modifier.clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Verschieben")
            .semantics { contentDescription = title },
    ) {
        Box {
            PhotoImage(catalog.mainPhoto(item.id), contentDescription = title,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
            if (item.quantity > 1) {
                Surface(color = Color.Black.copy(alpha = 0.7f), shape = RoundedCornerShape(50),
                    modifier = Modifier.padding(6.dp)) {
                    Text("${item.quantity}×", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
        }
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
            fontStyle = if (item.name.isBlank()) FontStyle.Italic else FontStyle.Normal,
            modifier = Modifier.padding(top = 4.dp, start = 2.dp))
        if (showPath) {
            Text(catalog.pathLabel(item.locationId), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp))
        }
    }
}

/** List row: thumbnail, name, breadcrumb, large number. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemRow(item: ItemEntity, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val catalog = LocalCatalog.current
    val title = catalog.title(item)
    val leaf = catalog.path(item.locationId).lastOrNull()
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PhotoImage(catalog.mainPhoto(item.id), contentDescription = title, modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(catalog.pathLabel(item.locationId), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (item.tags.isNotEmpty()) Text(item.tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (leaf != null) NumberText(leaf.number, 20.sp)
    }
}
