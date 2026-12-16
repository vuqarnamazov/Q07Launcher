package az.q07.link

import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

class LinkProtocolTest {
    private val msg = LinkEvent.Message("0|org.telegram|1", "org.telegram.messenger", "Telegram", "Aysel", "Salam! Çatdın? 🚗", 5L)

    private fun <T> link(carCode: String, phoneCode: String, got: MutableList<LinkEvent>, block: (LinkProtocol.Client) -> T): T {
        ServerSocket(0).use { ss ->
            val t = thread { ss.accept().use { s -> runCatching { LinkProtocol.serve(s.getInputStream(), s.getOutputStream(), LinkProtocol.key(carCode)) { e, _ -> got += e } } } }
            return Socket("127.0.0.1", ss.localPort).use { s -> s.soTimeout = 4000; block(LinkProtocol.Client(s.getInputStream(), s.getOutputStream(), LinkProtocol.key(phoneCode))) }.also { t.join(3000) }
        }
    }

    @Test fun `mesaj ve silinme catir`() {
        val code = LinkProtocol.newCode(); val got = CopyOnWriteArrayList<LinkEvent>()
        link(code, code.lowercase().replace("-", " "), got) { it.send(LinkEvent.Ping); it.send(msg); it.send(LinkEvent.Removed(msg.key)) }
        assertEquals(listOf(LinkEvent.Ping, msg, LinkEvent.Removed(msg.key)), got.toList())
    }

    @Test fun `sehv kodla hec ne kecmir`() {
        val got = CopyOnWriteArrayList<LinkEvent>()
        assertTrue(runCatching { link("AAAA-BBBB-CCCC", "AAAA-BBBB-CCCD", got) { it.send(msg) } }.isFailure)
        assertTrue(got.isEmpty())
    }

    @Test fun `uzun metn kesilir`() {
        val code = LinkProtocol.newCode(); val got = CopyOnWriteArrayList<LinkEvent>()
        link(code, code, got) { it.send(msg.copy(text = "ə".repeat(90_000))) }
        assertEquals(2000, (got[0] as LinkEvent.Message).text.length)
    }

    @Test fun `kod yoxlamasi`() {
        assertNull(LinkProtocol.cleanCode("ABCD-EFGH")); assertNull(LinkProtocol.cleanCode("ABCD-EFGH-JKL0"))
        assertEquals("ABCDEFGHJKLM", LinkProtocol.cleanCode("abcd efgh-jklm"))
    }

    @Test fun `tesdiq kodlari suzulur`() {
        listOf("Təsdiq kodunuz: 482913", "Your code is 1234", "Код: 123-456", "OTP 99 887766 pin 5521").forEach { assertTrue(it, SecretFilter.looksSecret(it)) }
        listOf("Saat 18:30-da görüşək", "Yoldayam, 10 dəqiqəyə çatıram", "Kodu sonra yazaram", "Zəng et 0501234567").forEach { assertFalse(it, SecretFilter.looksSecret(it)) }
    }

    @Test fun `masindan cavab telefona catir`() {
        val code = LinkProtocol.newCode(); val key = LinkProtocol.key(code)
        val got = CopyOnWriteArrayList<LinkEvent>(); val replies = java.util.concurrent.LinkedBlockingQueue<LinkReply>()
        val session = java.util.concurrent.CompletableFuture<LinkProtocol.Session>()
        val closed = java.util.concurrent.CountDownLatch(1)
        ServerSocket(0).use { ss ->
            thread { ss.accept().use { s -> runCatching { LinkProtocol.serve(s.getInputStream(), s.getOutputStream(), key) { e, x -> got += e; if (e is LinkEvent.Hello) session.complete(x) } } } }
            Socket("127.0.0.1", ss.localPort).use { s ->
                val c = LinkProtocol.Client(s.getInputStream(), s.getOutputStream(), key, { replies.put(it) }, { closed.countDown() })
                c.send(LinkEvent.Hello(listOf("com.whatsapp", "org.telegram.messenger")))
                c.send(LinkEvent.App("com.whatsapp", "WhatsApp", ByteArray(5000) { it.toByte() }))
                val x = session.get(3, java.util.concurrent.TimeUnit.SECONDS)
                // əmrlər və təsdiqlər eyni vaxtda qarışmamalıdır
                val t = thread { repeat(50) { x.reply(LinkReply(it.toLong(), msg.key, "Yoldayam $it 🚗")) } }
                repeat(50) { c.send(msg.copy(time = it.toLong(), canReply = true)) }
                t.join()
                repeat(50) { assertEquals(LinkReply(it.toLong(), msg.key, "Yoldayam $it 🚗"), replies.poll(3, java.util.concurrent.TimeUnit.SECONDS)) }
                c.send(LinkEvent.ReplyResult(7, ""))
            }
        }
        assertTrue(closed.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(LinkEvent.Hello(listOf("com.whatsapp", "org.telegram.messenger")), got[0])
        assertEquals(5000, (got[1] as LinkEvent.App).icon.size)
        assertTrue(got.filterIsInstance<LinkEvent.Message>().let { l -> l.size == 50 && l.all { it.canReply } })
        assertEquals(LinkEvent.ReplyResult(7, ""), got.last())
    }
}
