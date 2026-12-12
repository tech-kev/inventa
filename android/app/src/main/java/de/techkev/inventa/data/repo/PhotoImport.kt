package de.techkev.inventa.data.repo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import de.techkev.inventa.core.Ids
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/**
 * Photos picked from the gallery: decoded (HEIC, PNG, …), rotated by EXIF,
 * scaled to at most 4000 px and stored as JPEG like a camera photo.
 */
@Singleton
class PhotoImport @Inject constructor(
    @ApplicationContext private val context: Context,
    private val files: PhotoFiles,
    private val repo: InventoryRepository,
) {
    suspend fun addToItem(itemId: String, uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        var added = 0
        for (uri in uris) {
            val id = Ids.uuid7()
            val target = files.original(id)
            val ok = runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val edge = max(info.size.width, info.size.height)
                    if (edge > MAX_EDGE) {
                        val f = MAX_EDGE.toFloat() / edge
                        decoder.setTargetSize((info.size.width * f).toInt(), (info.size.height * f).toInt())
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                bitmap.recycle()
            }.isSuccess
            if (ok) {
                repo.addPhoto(itemId, id, target)
                added++
            } else {
                target.delete()
            }
        }
        added
    }

    private companion object {
        const val MAX_EDGE = 4000
    }
}
