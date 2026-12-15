package az.q07.link

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Telefondan maşına gedən bir hadisə */
sealed class LinkEvent {
    data class Message(
        val key: String, val pkg: String, val app: String,
        val sender: String, val text: String, val time: Long
    ) : LinkEvent()
    data class Removed(val key: String) : LinkEvent()
    /** Yalnız bağlantını və kodu yoxlamaq üçün */
    object Ping : LinkEvent()
}

/**
 * Telefon ↔ maşın kanalı (Bluetooth və ya Wi-Fi axını üzərində, eynidir).
 *
 * Açar maşında göstərilən 12 işarəli koddan çıxarılır; hər kadr AES-GCM ilə şifrələnir.
 * Maşın hər bağlantıda təsadüfi «çağırış» göndərir, kadrlar ona və sıra nömrəsinə bağlıdır —
 * köhnə yazılmış trafiki təkrar göndərmək olmur.
 */
object LinkProtocol {
    val SERVICE: UUID = UUID.fromString("6f0d8d0a-3c0e-4b57-9a51-5107c0de0001")
    const val LAN_TYPE = "_q07link._tcp."
    private const val MAGIC = 0x51303731
    private const val MAX_FRAME = 32 * 1024
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"     // 0/O, 1/I yoxdur

    fun newCode(): String {
        val r = SecureRandom()
        return (1..12).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("").chunked(4).joinToString("-")
    }

    /** Boşluq, tire və kiçik hərf fərq etmir; uyğun deyilsə null */
    fun cleanCode(text: String): String? =
        text.uppercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }.takeIf { it.length == 12 && it.all { c -> c in ALPHABET } }

    fun key(code: String): ByteArray {
        val clean = requireNotNull(cleanCode(code)) { "kod" }
        val spec = PBEKeySpec(clean.toCharArray(), "az.q07.link.v1".toByteArray(), 60_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun encode(e: LinkEvent): ByteArray = ByteArrayOutputStream().also { b ->
        DataOutputStream(b).apply {
            when (e) {
                is LinkEvent.Message -> {
                    writeByte(1); writeUTF(e.key.take(500)); writeUTF(e.pkg.take(200)); writeUTF(e.app.take(100))
                    writeUTF(e.sender.take(200)); writeUTF(e.text.take(2000)); writeLong(e.time)
                }
                is LinkEvent.Removed -> { writeByte(2); writeUTF(e.key.take(500)) }
                LinkEvent.Ping -> writeByte(3)
            }
        }
    }.toByteArray()

    private fun decode(b: ByteArray): LinkEvent = DataInputStream(ByteArrayInputStream(b)).run {
        when (val t = readByte().toInt()) {
            1 -> LinkEvent.Message(readUTF(), readUTF(), readUTF(), readUTF(), readUTF(), readLong())
            2 -> LinkEvent.Removed(readUTF())
            3 -> LinkEvent.Ping
            else -> throw IOException("naməlum hadisə $t")
        }
    }

    private class Box(key: ByteArray, private val challenge: ByteArray) {
        private val k = SecretKeySpec(key, "AES")
        private val rnd = SecureRandom()
        private fun cipher(mode: Int, iv: ByteArray, dir: Int, n: Int) = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, k, GCMParameterSpec(128, iv))
            updateAAD(challenge); updateAAD(byteArrayOf(dir.toByte(), (n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()))
        }
        fun write(out: DataOutputStream, dir: Int, n: Int, plain: ByteArray) {
            val iv = ByteArray(12).also { rnd.nextBytes(it) }
            val data = cipher(Cipher.ENCRYPT_MODE, iv, dir, n).doFinal(plain)
            out.writeInt(data.size); out.write(iv); out.write(data); out.flush()
        }
        fun read(inp: DataInputStream, dir: Int, n: Int): ByteArray {
            val size = inp.readInt()
            if (size !in 16..MAX_FRAME) throw IOException("kadr ölçüsü")
            val iv = ByteArray(12).also { inp.readFully(it) }
            val data = ByteArray(size).also { inp.readFully(it) }
            return cipher(Cipher.DECRYPT_MODE, iv, dir, n).doFinal(data)
        }
    }

    /** Telefon tərəfi. [send] maşının təsdiqini gözləyir; kod səhvdirsə IOException atır. */
    class Client(input: InputStream, output: OutputStream, key: ByteArray) {
        private val inp = DataInputStream(input)
        private val out = DataOutputStream(output)
        private val box: Box
        private var n = 0

        init {
            if (inp.readInt() != MAGIC) throw IOException("bu, Q07 Launcher deyil")
            box = Box(key, ByteArray(16).also { inp.readFully(it) })
        }

        fun send(e: LinkEvent) {
            box.write(out, 0, n, encode(e))
            box.read(inp, 1, n)
            n++
        }
    }

    /** Maşın tərəfi: bağlantı bitənə qədər işləyir. Kod səhvdirsə AEADBadTagException atır. */
    fun serve(input: InputStream, output: OutputStream, key: ByteArray, onEvent: (LinkEvent) -> Unit) {
        val inp = DataInputStream(input)
        val out = DataOutputStream(output)
        val challenge = ByteArray(16).also { SecureRandom().nextBytes(it) }
        out.writeInt(MAGIC); out.write(challenge); out.flush()
        val box = Box(key, challenge)
        var n = 0
        while (true) {
            val e = decode(box.read(inp, 0, n))
            onEvent(e)
            box.write(out, 1, n, ByteArray(0))
            n++
        }
    }
}

/** Təsdiq / bank kodlarını maşına göndərməmək üçün */
object SecretFilter {
    private val words = listOf("kod", "code", "otp", "pin", "parol", "şifrə", "password", "код", "пароль", "təsdiq", "verification", "3d secure", "cvv")
    private val digits = Regex("(?<!\\d)\\d{3}[\\s-]?\\d{1,5}(?!\\d)")
    fun looksSecret(text: String): Boolean {
        val t = text.lowercase(java.util.Locale.ROOT)
        return digits.containsMatchIn(t) && words.any { it in t }
    }
}
