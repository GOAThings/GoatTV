package cc.slokker.itv.ui.tablet

import cc.slokker.itv.data.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "A dar agora", no início dos tablets. */
class OnNowTest {
    private val all = (0 until 40).map { Channel(it, "c$it", it + 1, "Canal $it", null, "g") }

    @Test
    fun `favourites come first, then the recent ones and the first of the list, without repeating`() {
        val cards = onNow(favorites = listOf(all[30], all[5]), recents = listOf(all[5], all[7], all[8]), all = all, last = all[7]) { true }
        assertEquals(listOf("c30", "c5", "c8", "c0", "c1", "c2", "c3", "c4", "c6", "c9", "c10", "c11"), cards.map { it.key })
    }

    @Test
    fun `locked channels never show, and only the ones that fit are looked at`() {
        var asked = 0
        val cards = onNow(emptyList(), listOf(all[1]), all, last = null) {
            asked++
            it.num % 2 == 1
        }
        assertEquals(12, cards.size)
        assertTrue(cards.none { it.num % 2 == 0 })
        assertTrue("percorreu $asked", asked < 30)
    }
}
