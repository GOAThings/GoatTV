package cc.slokker.itv.ui.tablet

import cc.slokker.itv.ui.mobile.MenuPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TabletSettingsTest {
    private val playback = SettingsPage.Menu(MenuPage.Playback)
    private val channels = SettingsPage.Menu(MenuPage.Channels)

    @Test
    fun `it opens on playback, with nothing to go back to`() {
        val stack = SettingsStack()
        assertEquals(playback, stack.top)
        assertNull(stack.back(beside = true))
        assertNull(stack.back(beside = false))
    }

    @Test
    fun `back closes the pages opened from a page, one at a time`() {
        val stack = SettingsStack().open(channels).push(SettingsPage.Groups).push(SettingsPage.Countries)
        assertEquals(channels, stack.root)
        assertEquals(SettingsPage.Countries, stack.top)
        val once = stack.back(beside = true)!!
        assertEquals(SettingsPage.Groups, once.top)
        assertEquals(channels, once.back(beside = true)!!.top)
        assertNull(once.back(beside = true)!!.back(beside = true))
    }

    @Test
    fun `choosing on the left drops what was open on top`() {
        val stack = SettingsStack().open(channels).push(SettingsPage.Groups).open(SettingsPage.OfPlaylist("p1"))
        assertEquals(listOf(SettingsPage.OfPlaylist("p1")), stack.pages)
    }

    @Test
    fun `with one column, back from the first page shows the list again`() {
        val stack = SettingsStack().open(channels).push(SettingsPage.FavoriteLists)
        val list = stack.back(beside = false)!!.back(beside = false)!!
        assertEquals(false, list.chosen)
        assertEquals(channels, list.top)
        assertNull(list.back(beside = false))
    }

    @Test
    fun `the page of a playlist that is gone closes`() {
        val open = SettingsStack().open(SettingsPage.OfPlaylist("p1")).push(SettingsPage.Backup("p1"))
        assertSame(open, open.keeping(listOf("p1", "p2")))
        assertEquals(SettingsStack(), open.keeping(listOf("p2")))
        // As outras páginas não querem saber das listas.
        val other = SettingsStack().open(channels)
        assertSame(other, other.keeping(emptyList()))
    }

    @Test
    fun `every page has its own key`() {
        val pages = MenuPage.entries.map { SettingsPage.Menu(it) } + listOf(
            SettingsPage.OfPlaylist("a"), SettingsPage.OfPlaylist("b"), SettingsPage.Licences, SettingsPage.Groups, SettingsPage.Countries, SettingsPage.ChannelGroups,
            SettingsPage.Channels("a"), SettingsPage.Channels("b"), SettingsPage.Backup("a"), SettingsPage.FavoriteLists,
        )
        assertEquals(pages.size, pages.map { it.key }.toSet().size)
    }

    @Test
    fun `moving a row shifts the ones in between`() {
        val list = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), list.moved(0, 2))
        assertEquals(listOf("d", "a", "b", "c"), list.moved(3, 0))
        assertSame(list, list.moved(1, 1))
        assertSame(list, list.moved(1, 9))
        assertSame(list, list.moved(-1, 2))
    }

    @Test
    fun `a dragged row goes to the row under its middle`() {
        // Linhas de 50 a partir da posição 2 da lista, com a de cima já meio fora do ecrã.
        val rows = List(4) { ArrangeSlot(index = 2 + it, top = -20 + 50 * it, size = 50) }
        assertEquals(2, dropIndex(rows, 29f))
        assertEquals(3, dropIndex(rows, 30f))
        assertEquals(4, dropIndex(rows, 100f))
        // Para lá das pontas, a última desse lado.
        assertEquals(2, dropIndex(rows, -300f))
        assertEquals(5, dropIndex(rows, 900f))
        assertNull(dropIndex(emptyList(), 10f))
    }
}
