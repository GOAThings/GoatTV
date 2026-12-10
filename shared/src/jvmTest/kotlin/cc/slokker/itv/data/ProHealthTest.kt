package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val MIN30 = 30L * 60 * 1000
private const val H6 = 6L * 60 * 60 * 1000

class ProHealthTest {
    @Test
    fun downUntilTheDeadlineAndSurvivesSaving() {
        val h = ProHealth()
        h.markDown("p1", "13824", 1_000)
        assertTrue(h.isDown("p1", "13824", 2_000))
        assertFalse(h.isDown("p1", "14103", 2_000))
        assertFalse(h.isDown("p2", "13824", 2_000))
        val back = ProHealth.decode(h.encode(2_000), 2_000)
        assertTrue(back.isDown("p1", "13824", 3_000))
        // Uma falha só: meia hora no fim, não dias.
        assertTrue(back.isDown("p1", "13824", 1_000 + MIN30 - 1))
        assertFalse(back.isDown("p1", "13824", 1_000 + MIN30))
        // Guarda-se enquanto conta para a próxima falha; depois disso, nada.
        assertEquals("1000\tp1|13824", back.encode(1_000 + MIN30))
        assertEquals("", ProHealth.decode(h.encode(2_000), 1_000 + ProHealth.MEMORY_MS).encode(1_000 + ProHealth.MEMORY_MS))
    }

    @Test
    fun failingAgainAfterThePenaltyMakesItLonger() {
        val h = ProHealth()
        h.markDown("p1", "cmtv", 0)
        // Voltou à frente e falhou outra vez: 6 h.
        h.markDown("p1", "cmtv", MIN30 + 1_000)
        assertTrue(h.isDown("p1", "cmtv", MIN30 + 1_000 + H6 - 1))
        assertFalse(h.isDown("p1", "cmtv", MIN30 + 1_000 + H6))
        // E outra vez: 3 dias (o máximo, também depois de mais falhas).
        val third = MIN30 + 1_000 + H6 + 1_000
        h.markDown("p1", "cmtv", third)
        assertTrue(h.isDown("p1", "cmtv", third + ProHealth.MEMORY_MS - 1))
        // Sobrevive a guardar, com as vezes.
        assertEquals("$third:3\tp1|cmtv", h.encode(third))
        assertTrue(ProHealth.decode(h.encode(third), third).isDown("p1", "cmtv", third + H6 + 1))
    }

    @Test
    fun failingWhileStillDownIsTheSameOutage() {
        val h = ProHealth()
        h.markDown("p1", "c", 0)
        h.markDown("p1", "c", 60_000)
        // Ainda a primeira avaria: meia hora a contar da última falha, não 6 h.
        assertTrue(h.isDown("p1", "c", 60_000 + MIN30 - 1))
        assertFalse(h.isDown("p1", "c", 60_000 + MIN30))
    }

    @Test
    fun aFailureLongAfterTheLastStartsOver() {
        val h = ProHealth()
        h.markDown("p1", "c", 0)
        h.markDown("p1", "c", MIN30 + 1)
        val later = MIN30 + 1 + ProHealth.MEMORY_MS
        h.markDown("p1", "c", later)
        assertFalse(h.isDown("p1", "c", later + MIN30))
    }

    @Test
    fun oldSavedLinesReadAsOneFailure() {
        // Até à 0.23: "<ms>\t<lista>|<canal>" e 3 dias. Agora é meia hora.
        val h = ProHealth.decode("1000\tp1|sic\n2000:9\tp1|rtp", 2_000)
        assertFalse(h.isDown("p1", "sic", 1_000 + MIN30))
        // Vezes a mais do que os castigos contam como o maior.
        assertTrue(h.isDown("p1", "rtp", 2_000 + H6 + 1))
        assertEquals("1000\tp1|sic\n2000:3\tp1|rtp", h.encode(2_000))
    }

    @Test
    fun pickedInThePanelIsUpAgain() {
        val h = ProHealth()
        h.markDown("p1", "a|b", 10)
        assertTrue(h.isDown("p1", "a|b", 20))
        assertTrue(h.markUp("p1", "a|b"))
        assertFalse(h.isDown("p1", "a|b", 20))
        assertFalse(h.markUp("p1", "a|b"))
    }

    @Test
    fun junkLinesAreSkipped() {
        val h = ProHealth.decode("x\tp|c\n\n5\tnokey\n7\tp|c", 10)
        assertTrue(h.isDown("p", "c", 10))
        assertEquals("7\tp|c", h.encode(10))
    }

    @Test
    fun variantOfIsWhatTheNameHasBesidesTheChannel() {
        assertEquals("ᴴᴰ", ProHealth.variantOf("SIC ᴴᴰ"))
        assertEquals("FHD", ProHealth.variantOf("RTP 1 FHD"))
        assertEquals("", ProHealth.variantOf("RTP 1"))
    }

    @Test
    fun twoFailuresOfAVersionSendTheWholeVersionDown() {
        val h = ProHealth()
        h.markDown("p1", "sic", 1_000, "SIC ᴴᴰ")
        // Uma só: os outros "ᴴᴰ" ainda vêm à frente.
        assertFalse(h.isDown("p1", "rtp1", 1_500, "RTP 1 ᴴᴰ"))
        h.markDown("p1", "tvi", 2_000, "TVI ᴴᴰ")
        assertTrue(h.isDown("p1", "rtp1", 2_500, "RTP 1 ᴴᴰ"))
        // As outras versões da lista e a mesma versão noutra lista ficam como estavam.
        assertFalse(h.isDown("p1", "rtp1-plain", 2_500, "RTP 1"))
        assertFalse(h.isDown("p1", "rtp1-fhd", 2_500, "RTP 1 FHD"))
        assertFalse(h.isDown("p2", "rtp1", 2_500, "RTP 1 ᴴᴰ"))
        // Guarda-se, e a pessoa escolher um "ᴴᴰ" no painel devolve a versão toda.
        val back = ProHealth.decode(h.encode(3_000), 3_000)
        assertTrue(back.isDown("p1", "rtp1", 3_500, "RTP 1 ᴴᴰ"))
        assertTrue(back.markUp("p1", "rtp1", "RTP 1 ᴴᴰ"))
        assertFalse(back.isDown("p1", "rtp1", 3_500, "RTP 1 ᴴᴰ"))
        // Os que falharam eles próprios continuam no fim; os outros "ᴴᴰ" voltam.
        assertTrue(back.isDown("p1", "sic", 3_500, "SIC ᴴᴰ"))
        assertFalse(back.isDown("p1", "rtp2", 3_500, "RTP 2 ᴴᴰ"))
    }

    @Test
    fun plainNamesNeverGroup() {
        val h = ProHealth()
        h.markDown("p1", "a", 1_000, "RTP 1")
        h.markDown("p1", "b", 1_000, "SIC")
        assertFalse(h.isDown("p1", "c", 1_500, "TVI"))
    }
}
