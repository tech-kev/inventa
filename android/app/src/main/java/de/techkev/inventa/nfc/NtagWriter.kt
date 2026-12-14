package de.techkev.inventa.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NfcA
import de.techkev.inventa.BuildConfig
import de.techkev.inventa.data.prefs.AppSettings
import java.io.IOException

class NfcWriteException(message: String) : IOException(message)

data class WriteResult(val uid: String, val protected: Boolean)

/**
 * Writes the location URL to NTAG213/215/216 and manages the password write
 * protection (AUTH0 on the first user page, PROT = 0, so reading stays free).
 *
 * Safety: this code never writes the static lock bytes (page 2), the dynamic
 * lock bytes, CFGLCK or AUTHLIM. Everything it does can be undone with the
 * password.
 */
object NtagWriter {
    private const val CMD_GET_VERSION: Byte = 0x60
    private const val CMD_READ: Byte = 0x30
    private const val CMD_WRITE: Byte = 0xA2.toByte()
    private const val CMD_PWD_AUTH: Byte = 0x1B
    private const val FIRST_USER_PAGE = 4

    private const val ACCESS_PROT = 0x80
    private const val ACCESS_CFGLCK = 0x40
    private const val ACCESS_AUTHLIM_MASK = 0x07

    enum class Chip(val cfgPage: Int, val lastUserPage: Int, val cc: ByteArray) {
        NTAG213(0x29, 0x27, byteArrayOf(0xE1.toByte(), 0x10, 0x12, 0x00)),
        NTAG215(0x83, 0x81, byteArrayOf(0xE1.toByte(), 0x10, 0x3E, 0x00)),
        NTAG216(0xE3, 0xE1, byteArrayOf(0xE1.toByte(), 0x10, 0x6D, 0x00)),
    }

    fun uidHex(tag: Tag): String = tag.id.joinToString("") { "%02X".format(it) }

    fun hex(s: String): ByteArray = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Server-wide (PWD, PACK), or null before the first sync with a server that has one. */
    fun serverPassword(settings: AppSettings): Pair<ByteArray, ByteArray>? {
        val pwd = settings.nfcPasswordHex ?: return null
        val pack = settings.nfcPackHex ?: return null
        return hex(pwd) to hex(pack)
    }

    /**
     * @param password new PWD (4 bytes) or null to write without protection
     * @param pack PACK (2 bytes) returned on successful authentication
     * @param currentPasswords candidates for the tag's current password, tried in order and
     *   only evaluated if the tag is protected
     */
    fun write(tag: Tag, url: String, password: ByteArray?, pack: ByteArray?, currentPasswords: Sequence<ByteArray>): WriteResult {
        val nfcA = NfcA.get(tag) ?: return writeGenericNdef(tag, url)
        nfcA.connect()
        try {
            nfcA.timeout = 1000
            val chip = detect(nfcA) ?: run {
                nfcA.close()
                return writeGenericNdef(tag, url)
            }
            val cfg = read(nfcA, chip.cfgPage) // CFG0, CFG1, PWD (reads 0), PACK
            val auth0 = cfg[3].toInt() and 0xFF
            val access = cfg[4].toInt() and 0xFF
            val isProtected = auth0 <= chip.cfgPage + 3
            if (access and ACCESS_PROT != 0) throw NfcWriteException("Dieser Tag ist auch gegen Lesen geschützt und wurde nicht von Inventa eingerichtet.")
            if (isProtected && !authenticateAny(nfcA, currentPasswords, pack)) {
                throw NfcWriteException("Der Tag ist schreibgeschützt und das Passwort ist unbekannt. Bitte mit Verbindung zum Server erneut versuchen.")
            }

            ensureCapabilityContainer(nfcA, chip)
            writeNdef(nfcA, chip, url)

            val cfgLocked = access and ACCESS_CFGLCK != 0
            var protectedNow = isProtected
            if (!cfgLocked) {
                if (password != null && pack != null) {
                    applyProtection(nfcA, chip, cfg, password, pack)
                    protectedNow = true
                } else if (isProtected) {
                    // Protection switched off in the settings: open the tag again.
                    writePage(nfcA, chip.cfgPage, byteArrayOf(cfg[0], cfg[1], cfg[2], 0xFF.toByte()))
                    protectedNow = false
                }
            }
            verify(nfcA, chip, url)
            return WriteResult(uidHex(tag), protectedNow)
        } finally {
            runCatching { nfcA.close() }
        }
    }

    /** Whether the message carries Inventa's Android Application Record. */
    fun hasAppRecord(msg: NdefMessage): Boolean = msg.records.any {
        it.tnf == NdefRecord.TNF_EXTERNAL_TYPE && String(it.type, Charsets.US_ASCII) == "android.com:pkg" &&
            String(it.payload, Charsets.US_ASCII) == BuildConfig.APPLICATION_ID
    }

    /**
     * Tags written before v0.3.0 only hold the URL, so Android may open the browser.
     * Rewrites the same URL plus the app record; protection stays as it is.
     * @return false if the record does not fit or the tag cannot be written
     */
    fun addAppRecord(tag: Tag, url: String, passwords: Sequence<ByteArray>, pack: ByteArray?): Boolean {
        val nfcA = NfcA.get(tag)
        val chip = nfcA?.let {
            it.connect()
            it.timeout = 1000
            detect(it)
        }
        if (nfcA == null || chip == null) {
            runCatching { nfcA?.close() }
            val ndef = Ndef.get(tag) ?: return false
            ndef.connect()
            try {
                val full = ndefMessage(url)
                if (!ndef.isWritable || full.byteArrayLength > ndef.maxSize) return false
                ndef.writeNdefMessage(full)
                return true
            } finally {
                runCatching { ndef.close() }
            }
        }
        try {
            if (ndefBytes(url, capacityOf(chip)).size != ndefMessage(url).toByteArray().size) return false
            val cfg = read(nfcA, chip.cfgPage)
            if (cfg[3].toInt() and 0xFF <= chip.cfgPage + 3 && !authenticateAny(nfcA, passwords, pack)) return false
            writeNdef(nfcA, chip, url)
            verify(nfcA, chip, url)
            return true
        } finally {
            runCatching { nfcA.close() }
        }
    }

    /** Adds protection to a tag written earlier without it (offline-created location). */
    fun protect(tag: Tag, password: ByteArray, pack: ByteArray): Boolean {
        val nfcA = NfcA.get(tag) ?: return false
        nfcA.connect()
        try {
            val chip = detect(nfcA) ?: return false
            val cfg = read(nfcA, chip.cfgPage)
            val auth0 = cfg[3].toInt() and 0xFF
            if (auth0 <= chip.cfgPage + 3) return true // already protected
            if (cfg[4].toInt() and ACCESS_CFGLCK != 0) return false
            applyProtection(nfcA, chip, cfg, password, pack)
            return true
        } finally {
            runCatching { nfcA.close() }
        }
    }

    private fun detect(nfcA: NfcA): Chip? {
        val v = runCatching { nfcA.transceive(byteArrayOf(CMD_GET_VERSION)) }.getOrNull() ?: return null
        if (v.size < 8 || v[1] != 0x04.toByte() || v[2] != 0x04.toByte()) return null // NXP NTAG
        return when (v[6].toInt() and 0xFF) {
            0x0F -> Chip.NTAG213
            0x11 -> Chip.NTAG215
            0x13 -> Chip.NTAG216
            else -> null
        }
    }

    private fun read(nfcA: NfcA, page: Int): ByteArray {
        val r = nfcA.transceive(byteArrayOf(CMD_READ, page.toByte()))
        if (r.size < 16) throw NfcWriteException("Lesen von Seite $page fehlgeschlagen.")
        return r
    }

    private fun writePage(nfcA: NfcA, page: Int, data: ByteArray) {
        require(data.size == 4)
        // Never touch lock bytes (page 2) or anything beyond the config area.
        require(page >= 3) { "Seite $page darf nicht beschrieben werden." }
        nfcA.transceive(byteArrayOf(CMD_WRITE, page.toByte()) + data)
    }

    private fun authenticate(nfcA: NfcA, password: ByteArray, expectedPack: ByteArray?) {
        val r = try {
            nfcA.transceive(byteArrayOf(CMD_PWD_AUTH) + password)
        } catch (e: IOException) {
            throw NfcWriteException("Passwort wurde vom Tag abgelehnt.")
        }
        if (r.size < 2 || (expectedPack != null && (r[0] != expectedPack[0] || r[1] != expectedPack[1]))) {
            throw NfcWriteException("Passwort wurde vom Tag abgelehnt.")
        }
    }

    /**
     * Tries the candidates in order. A rejected password puts the tag back to IDLE,
     * so the connection is re-established before the next one (AUTHLIM is 0, no lockout).
     */
    private fun authenticateAny(nfcA: NfcA, passwords: Sequence<ByteArray>, pack: ByteArray?): Boolean {
        var first = true
        for (pwd in passwords) {
            if (!first) {
                runCatching { nfcA.close() }
                nfcA.connect()
                nfcA.timeout = 1000
            }
            first = false
            if (runCatching { authenticate(nfcA, pwd, pack) }.isSuccess) return true
        }
        return false
    }

    private fun ensureCapabilityContainer(nfcA: NfcA, chip: Chip) {
        val page3 = read(nfcA, 3).copyOfRange(0, 4)
        if (page3.all { it == 0.toByte() }) writePage(nfcA, 3, chip.cc) // blank tag (CC is one-time programmable)
        else if (page3[0] != 0xE1.toByte()) throw NfcWriteException("Der Tag ist nicht für NDEF formatiert.")
    }

    /**
     * URL first (iPhones and other readers use the first record), then an Android
     * Application Record: Android then always opens Inventa instead of the browser,
     * even when its intent filter is not chosen. Without the app installed, Android
     * would offer the Play Store, so the URL record stays the main content.
     */
    private fun ndefMessage(url: String, withAar: Boolean = true): NdefMessage =
        if (withAar) NdefMessage(NdefRecord.createUri(url), NdefRecord.createApplicationRecord(BuildConfig.APPLICATION_ID))
        else NdefMessage(NdefRecord.createUri(url))

    /** Largest message that fits: with app record if possible, else the URL alone. */
    private fun ndefBytes(url: String, capacity: Int = Int.MAX_VALUE): ByteArray {
        val full = ndefMessage(url).toByteArray()
        return if (full.size + 3 <= capacity && full.size < 0xFF) full else ndefMessage(url, withAar = false).toByteArray()
    }

    private fun capacityOf(chip: Chip) = (chip.lastUserPage - FIRST_USER_PAGE + 1) * 4

    private fun writeNdef(nfcA: NfcA, chip: Chip, url: String) {
        val capacity = capacityOf(chip)
        val msg = ndefBytes(url, capacity)
        val tlv = byteArrayOf(0x03, msg.size.toByte()) + msg + byteArrayOf(0xFE.toByte())
        if (msg.size >= 0xFF) throw NfcWriteException("URL zu lang für den Tag.")
        if (tlv.size > capacity) throw NfcWriteException("URL passt nicht auf den Tag.")
        val padded = tlv + ByteArray((4 - tlv.size % 4) % 4)
        // First page (TLV length, record header) last: if the tag is pulled away earlier, the old
        // length still holds, so rewriting the same URL with an app record never leaves a broken tag.
        for (i in 4 until padded.size step 4) writePage(nfcA, FIRST_USER_PAGE + i / 4, padded.copyOfRange(i, i + 4))
        writePage(nfcA, FIRST_USER_PAGE, padded.copyOfRange(0, 4))
    }

    private fun applyProtection(nfcA: NfcA, chip: Chip, cfg: ByteArray, password: ByteArray, pack: ByteArray) {
        writePage(nfcA, chip.cfgPage + 2, password)
        writePage(nfcA, chip.cfgPage + 3, byteArrayOf(pack[0], pack[1], 0, 0))
        // ACCESS: PROT = 0 (reads stay free), CFGLCK = 0, AUTHLIM = 0 (no lockout); other bits unchanged.
        val access = (cfg[4].toInt() and 0xFF) and (ACCESS_PROT or ACCESS_CFGLCK or ACCESS_AUTHLIM_MASK).inv()
        writePage(nfcA, chip.cfgPage + 1, byteArrayOf(access.toByte(), cfg[5], cfg[6], cfg[7]))
        // AUTH0 last: from here on writes to user memory need the password.
        writePage(nfcA, chip.cfgPage, byteArrayOf(cfg[0], cfg[1], cfg[2], FIRST_USER_PAGE.toByte()))
    }

    private fun verify(nfcA: NfcA, chip: Chip, url: String) {
        val expected = ndefBytes(url, capacityOf(chip))
        val first = read(nfcA, FIRST_USER_PAGE)
        if (first[0] != 0x03.toByte() || (first[1].toInt() and 0xFF) != expected.size) {
            throw NfcWriteException("Prüfung nach dem Schreiben fehlgeschlagen. Bitte Tag länger anhalten.")
        }
    }

    /** Other NDEF tags (no NTAG21x): plain NDEF write, no protection. */
    private fun writeGenericNdef(tag: Tag, url: String): WriteResult {
        val ndef = Ndef.get(tag) ?: throw NfcWriteException("Dieser Tag unterstützt kein NDEF.")
        ndef.connect()
        try {
            if (!ndef.isWritable) throw NfcWriteException("Der Tag ist schreibgeschützt.")
            val full = ndefMessage(url)
            ndef.writeNdefMessage(if (full.byteArrayLength <= ndef.maxSize) full else ndefMessage(url, withAar = false))
        } finally {
            runCatching { ndef.close() }
        }
        return WriteResult(uidHex(tag), false)
    }
}
