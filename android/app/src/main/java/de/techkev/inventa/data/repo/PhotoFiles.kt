package de.techkev.inventa.data.repo

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** All photos live in app-private storage; the app keeps a full local copy. */
@Singleton
class PhotoFiles @Inject constructor(@ApplicationContext context: Context) {
    private val dir = File(context.filesDir, "photos").apply { mkdirs() }

    fun original(id: String) = File(dir, "$id.jpg")
    fun thumb(id: String) = File(dir, "${id}_thumb.jpg")

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Writes atomically so a half-finished download never shows up as a photo. */
    fun save(target: File, input: InputStream) {
        val tmp = File(target.parentFile, target.name + ".part")
        tmp.outputStream().use { input.copyTo(it) }
        if (!tmp.renameTo(target)) {
            tmp.delete()
            error("Konnte ${target.name} nicht speichern")
        }
    }

    fun delete(id: String) {
        original(id).delete()
        thumb(id).delete()
    }

    fun clearAll() {
        dir.listFiles()?.forEach { it.delete() }
    }
}
