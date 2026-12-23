package cc.slokker.itv.ui.tablet

import cc.slokker.itv.data.Category
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.SpecialCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabletGuideTest {
    private val all = Category(SpecialCategory.ALL, "Todos")
    private val news = Category("news", "News")
    private val adults = Category("adults", "Adults")
    private val sports = Category("sports", "Sports")

    private fun tabs(open: List<Category>, ordered: List<Category>, locked: Set<String> = emptySet()) =
        guideTabs(open, ordered, { it in locked }) { "name of $it" }

    @Test
    fun `locked groups stay in their place, with the special ones first`() {
        val tabs = tabs(open = listOf(all, news, sports), ordered = listOf(news, adults, sports), locked = setOf("adults"))
        assertEquals(listOf(SpecialCategory.ALL, "news", "adults", "sports"), tabs.map { it.id })
        assertEquals(listOf(false, false, true, false), tabs.map { it.locked })
    }

    @Test
    fun `groups without a name, and the others, get theirs from the playlist`() {
        val others = Category(PlaylistContent.OTHERS, "Outros")
        val tabs = tabs(open = listOf(Category("fav", ""), others), ordered = listOf(others))
        assertEquals(listOf("name of fav", "name of ${PlaylistContent.OTHERS}"), tabs.map { it.name })
    }

    @Test
    fun `the group shown is the chosen one, else the playing channel's, else the first without a pin`() {
        val tabs = tabs(open = listOf(news, sports), ordered = listOf(adults, news, sports), locked = setOf("adults"))
        assertEquals("sports", shownTab(tabs, wanted = "sports", playing = "news"))
        assertEquals("news", shownTab(tabs, wanted = "gone", playing = "news"))
        // Um grupo com PIN nunca se mostra sozinho, mesmo que seja o escolhido ou o do canal.
        assertEquals("news", shownTab(tabs, wanted = "adults", playing = "adults"))
        assertEquals(SpecialCategory.ALL, shownTab(emptyList(), wanted = "x", playing = "y"))
    }

    @Test
    fun `coming back to the guide finds the hour it was left at, for a while`() {
        val memory = TabletGuideMemory()
        assertNull(memory.hour(1_000L))
        memory.leave(row = 12, rowOffset = 30, hour = 500L, now = 1_000L)
        assertEquals(12, memory.row)
        assertEquals(30, memory.rowOffset)
        assertEquals(500L, memory.hour(1_000L))
        assertEquals(500L, memory.hour(1_000L + 59 * 60_000L))
        assertNull(memory.hour(1_000L + 60 * 60_000L))
        // Saiu-se com o agora à vista: à volta abre no agora.
        memory.leave(row = 3, rowOffset = 0, hour = null, now = 2_000L)
        assertNull(memory.hour(2_001L))
    }

    @Test
    fun `each mark is looked up once, and only when asked`() {
        val asked = mutableListOf<Pair<Int, GuideMark>>()
        val marks = GuideMarks(3) { index, mark ->
            asked += index to mark
            index == 1 && mark == GuideMark.REMIND
        }
        assertTrue(asked.isEmpty())
        repeat(2) {
            assertTrue(marks.has(1, GuideMark.REMIND))
            assertFalse(marks.has(1, GuideMark.RECORD))
            assertFalse(marks.has(2, GuideMark.REMIND))
        }
        assertEquals(listOf(1 to GuideMark.REMIND, 1 to GuideMark.RECORD, 2 to GuideMark.REMIND), asked)
    }

    @Test
    fun `walking past the programmes keeps no text and breaks nothing`() {
        val cells = GuideCells(List(20) { EpgEntry("p$it", it * 1_000L, it * 1_000L + 1_000L) })
        // Do princípio ao fim e para trás, também com saltos maiores do que o que se guarda.
        for ((from, to) in listOf(0 to 2, 1 to 4, 15 to 19, 19 to 19, 0 to 0)) cells.seen(from, to)
        assertNull(cells.text(0))
        GuideCells(emptyList())
    }
}
