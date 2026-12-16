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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/** Telefondan maşına gedən bir hadisə */
sealed class LinkEvent {
    data class Message(
        val key: String, val pkg: String, val app: String,
        val sender: String, val text: String, val time: Long, val canReply: Boolean = false
    ) : LinkEvent()
    data class Removed(val key: String) : LinkEvent()
    /** Yalnız bağlantını və kodu yoxlamaq üçün */
    object Ping : LinkEvent()
    /** Telefon cavab əmrlərini qəbul edir; [pkgs] maşına ötürülən proqramların tam siyahısıdır */
    data class Hello(val pkgs: List<String>) : LinkEvent()
    /** Bir proqramın adı və PNG ikonu */
    class App(val pkg: String, val label: String, val icon: ByteArray) : LinkEvent()
    /** Maşından istənən cavabın nəticəsi; uğurludursa [error] boşdur */
    data class ReplyResult(val id: Long, val error: String) : LinkEvent()
}

/** Maşından telefona gedən cavab */
data class LinkReply(val id: Long, val key: String, val text: String)

/**
 * Telefon ↔ maşın kanalı (Bluetooth və ya Wi-Fi axını üzərində, eynidir).
 *
 * Açar maşında göstərilən 12 işarəli koddan çıxarılır; hər kadr AES-GCM ilə şifrələnir.
 * Maşın hər bağlantıda təsadüfi «çağırış» göndərir, kadrlar ona və sıra nömrəsinə bağlıdır —
 * köhnə yazılmış trafiki təkrar göndərmək olmur.
 *
 * Maşının boş kadrı təsdiqdir, dolu kadrı isə cavab əmridir. Əmr yalnız «Hello» göndərmiş telefona gedir,
 * ona görə köhnə telefon proqramı (1.0) yeni launcher ilə əvvəlki kimi işləyir.
 */
object LinkProtocol {
    val SERVICE: UUID = UUID.fromString("6f0d8d0a-3c0e-4b57-9a51-5107c0de0001")
    const val LAN_TYPE = "_q07link._tcp."
    private const val MAGIC = 0x51303731
    private const val MAX_FRAME = 32 * 1024
    const val MAX_ICON = 20 * 1024
    const val MAX_REPLY = 1000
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
                    writeBoolean(e.canReply)      // köhnə launcher bu sonluğu oxumur
                }
                is LinkEvent.Removed -> { writeByte(2); writeUTF(e.key.take(500)) }
                LinkEvent.Ping -> writeByte(3)
                is LinkEvent.Hello -> { val l = e.pkgs.take(60); writeByte(4); writeByte(l.size); l.forEach { writeUTF(it.take(200)) } }
                is LinkEvent.App -> {
                    val icon = if (e.icon.size <= MAX_ICON) e.icon else ByteArray(0)
                    writeByte(5); writeUTF(e.pkg.take(200)); writeUTF(e.label.take(100)); writeInt(icon.size); write(icon)
                }
                is LinkEvent.ReplyResult -> { writeByte(6); writeLong(e.id); writeUTF(e.error.take(200)) }
            }
        }
    }.toByteArray()

    private fun decode(b: ByteArray): LinkEvent = DataInputStream(ByteArrayInputStream(b)).run {
        when (val t = readByte().toInt()) {
            1 -> LinkEvent.Message(readUTF(), readUTF(), readUTF(), readUTF(), readUTF(), readLong(), available() > 0 && readBoolean())
            2 -> LinkEvent.Removed(readUTF())
            3 -> LinkEvent.Ping
            4 -> LinkEvent.Hello(List(readUnsignedByte()) { readUTF() })
            5 -> LinkEvent.App(readUTF(), readUTF(), ByteArray(readInt().also { if (it !in 0..MAX_ICON) throw IOException("ikon ölçüsü") }).also { readFully(it) })
            6 -> LinkEvent.ReplyResult(readLong(), readUTF())
            else -> throw IOException("naməlum hadisə $t")
        }
    }

    private fun encode(r: LinkReply): ByteArray = ByteArrayOutputStream().also { b ->
        DataOutputStream(b).apply { writeByte(1); writeLong(r.id); writeUTF(r.key.take(500)); writeUTF(r.text.take(MAX_REPLY)) }
    }.toByteArray()

    private fun decodeReply(b: ByteArray): LinkReply? = DataInputStream(ByteArrayInputStream(b)).run {
        if (readByte().toInt() == 1) LinkReply(readLong(), readUTF(), readUTF()) else null     // gələcək əmrlər — keçilir
    }

    internal class Box(key: ByteArray, private val challenge: ByteArray) {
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

    /**
     * Telefon tərəfi. [send] maşının təsdiqini gözləyir; kod səhvdirsə IOException atır.
     * Maşının kadrlarını ayrıca axın oxuyur: cavab əmri istənilən an gələ bilər.
     * [onReply] və [onClosed] həmin axında çağırılır — onlarda gözləmək olmaz.
     */
    class Client(input: InputStream, output: OutputStream, key: ByteArray, private val onReply: (LinkReply) -> Unit = {}, private val onClosed: () -> Unit = {}) {
        private val inp = DataInputStream(input)
        private val out = DataOutputStream(output)
        private val box: Box
        private val acks = LinkedBlockingQueue<Boolean>()
        private var n = 0

        init {
            if (inp.readInt() != MAGIC) throw IOException("bu, Q07 Launcher deyil")
            box = Box(key, ByteArray(16).also { inp.readFully(it) })
            thread(name = "q07-link-reader", isDaemon = true) {
                try {
                    var m = 0
                    while (true) {
                        val f = box.read(inp, 1, m++)
                        if (f.isEmpty()) acks.put(true) else decodeReply(f)?.let(onReply)
                    }
                } catch (_: Exception) {
                } finally { acks.put(false); onClosed() }
            }
        }

        @Synchronized
        fun send(e: LinkEvent) {
            box.write(out, 0, n, encode(e))
            if (acks.poll(9, TimeUnit.SECONDS) != true) throw IOException("təsdiq gəlmədi")
            n++
        }
    }

    /** Maşında açıq bağlantı: telefona cavab əmri göndərmək üçün */
    class Session internal constructor(private val box: Box, private val out: DataOutputStream) {
        private var m = 0
        @Synchronized internal fun ack() = box.write(out, 1, m++, ByteArray(0))
        @Synchronized fun reply(r: LinkReply) = box.write(out, 1, m++, encode(r))
    }

    /** Maşın tərəfi: bağlantı bitənə qədər işləyir. Kod səhvdirsə AEADBadTagException atır. */
    fun serve(input: InputStream, output: OutputStream, key: ByteArray, onEvent: (LinkEvent, Session) -> Unit) {
        val inp = DataInputStream(input)
        val out = DataOutputStream(output)
        val challenge = ByteArray(16).also { SecureRandom().nextBytes(it) }
        out.writeInt(MAGIC); out.write(challenge); out.flush()
        val box = Box(key, challenge)
        val session = Session(box, out)
        var n = 0
        while (true) {
            val e = decode(box.read(inp, 0, n++))
            onEvent(e, session)
            session.ack()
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
