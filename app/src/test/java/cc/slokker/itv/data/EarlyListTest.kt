package cc.slokker.itv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EarlyListTest {
    private val playlist = Playlist("p1", PlaylistType.XTREAM, "Lista")
    private var time = 0L
    private val opened = mutableListOf<Int>()
    private val told = mutableListOf<Int>()

    private fun channels(n: Int) = (0 until n).map { Channel(it, "k$it", it + 1, "C$it", null, "g") }

    private fun early(wanted: String? = null) = EarlyList(wanted, { told += it }, { time }) { opened += it.channels.size }

    private fun EarlyList.arrive(n: Int, ready: Boolean = true) {
        val all = channels(n)
        arrived(all) { if (ready) PlaylistContent.build(playlist, listOf(Category("g", "G")), all) else null }
    }

    @Test
    fun `a list that comes quickly waits for all of it`() {
        val list = early()
        time = 900
        list.arrive(50_000)
        assertTrue(opened.isEmpty())
        assertEquals(listOf(50_000), told)
    }

    @Test
    fun `a slow list opens once, with what is there`() {
        val list = early()
        time = 500
        list.arrive(500)
        time = 1_500
        list.arrive(1_000)
        time = 9_000
        list.arrive(1_500)
        assertEquals(listOf(1_000), opened)
        // Depois de aberta já não se diz quantos faltam.
        assertEquals(listOf(500, 1_000), told)
    }

    @Test
    fun `it waits for the last channel watched`() {
        val list = early(wanted = "k1200")
        time = 5_000
        list.arrive(1_000)
        assertTrue(opened.isEmpty())
        list.arrive(1_500)
        assertEquals(listOf(1_500), opened)
    }

    @Test
    fun `it waits for the groups and the account, and for a few channels`() {
        val list = early()
        time = 5_000
        list.arrive(100)
        list.arrive(500, ready = false)
        assertTrue(opened.isEmpty())
        list.arrive(1_000)
        assertEquals(listOf(1_000), opened)
    }
}
