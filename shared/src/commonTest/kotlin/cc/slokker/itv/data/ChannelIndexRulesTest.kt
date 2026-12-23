package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ChannelIndexRulesTest {
    private fun channel(i: Int, name: String = "Canal $i", group: String = "1") = Channel(i, "k$i", i, name, null, group)
    private fun index(vararg channels: Channel) = ChannelIndex.of(listOf(Category("1", "News"), Category("2", "Eventos")), channels.toList())!!

    @Test
    fun sha1OfKnownTexts() {
        fun hex(s: String) = Sha1.hex(Sha1().apply { add(s) }.finish())
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", hex(""))
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", hex("abc"))
        // Mais do que um bloco, e um texto que acaba mesmo no fim de um.
        assertEquals("84983e441c3bd26ebaae4aa1f95129e5e54670f1", hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"))
        assertEquals("34aa973cd4c4daa4f61eeb2bdbad27316534016f", hex("a".repeat(1_000_000)))
    }

    @Test
    fun sha1OfTextIsTheOneOfItsUtf8() {
        for (s in listOf("Canal ç", "ŚWIAT", "Ελλάδα", "中文", "🐐 TV", "x".repeat(63) + "é", "y".repeat(55) + "🐐")) {
            assertEquals(Sha1.hex(Sha1.digest(s.encodeToByteArray())), Sha1.hex(Sha1().apply { add(s) }.finish()), s)
        }
    }

    @Test
    fun aNewNameChangesTheHashButNotTheShape() {
        val before = index(channel(1), channel(2, "PPV 1"))
        val after = index(channel(1), channel(2, "Benfica x Porto"))
        assertNotEquals(before.hash, after.hash)
        assertEquals(before.shape, after.shape)
        assertNotEquals(before.shape, index(channel(1), channel(2, "PPV 1", group = "2")).shape)
        assertNotEquals(before.shape, index(channel(1)).shape)
    }

    @Test
    fun onlyNamesWaitHalfADayToBeSentAgain() {
        val now = 1_800_000_000_000
        val x = index(channel(1), channel(2, "Novo"))
        assertFalse(x.worthSending(x.hash, null, 0, now))
        // A conta não tem nenhum, ou esta TV nunca mandou esta forma: manda-se.
        assertTrue(x.worthSending(null, x.shape, now - 1000, now))
        assertTrue(x.worthSending("outro", null, 0, now))
        assertTrue(x.worthSending("outro", "outra forma", now - 1000, now))
        // Só nomes, mandado há pouco: espera.
        assertFalse(x.worthSending("outro", x.shape, now - 3600_000, now))
        assertTrue(x.worthSending("outro", x.shape, now - ChannelIndex.RESEND_MS, now))
        // O relógio da TV andou para trás: não fica preso.
        assertTrue(x.worthSending("outro", x.shape, now + 1000, now))
    }

    @Test
    fun theBodyIsValidJson() {
        val body = index(Channel(0, "a\"b", 7, "Tab\tNova\nlinha \\ fim", "https://x/l.png", "1", epgId = " rtp1.pt ")).body(5)
        assertTrue("\"key\":\"a\\\"b\",\"name\":\"Tab\\u0009Nova\\u000alinha \\\\ fim\",\"group\":\"1\",\"num\":7,\"logo\":\"https://x/l.png\",\"epg\":\"rtp1.pt\"" in body, body)
        kotlinx.serialization.json.Json.parseToJsonElement(body)
    }
}
