package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DayJumpTest {
    private val hour = 3_600_000L
    private val day = 24 * hour

    @Test
    fun aShortPressDoesNotJump() {
        val jump = DayJump()
        jump.press(100 * hour, at = 1_000)
        assertNull(jump.held(true, at = 1_200, min = 0, max = 1_000 * hour))
    }

    @Test
    fun holdingGoesToTheSameTimeOfTheNextDays() {
        val jump = DayJump()
        jump.press(100 * hour, at = 1_000)
        assertEquals(100 * hour + day, jump.held(true, at = 1_500, min = 0, max = 1_000 * hour))
        // As repetições da tecla vêm a cada 50 ms: só conta outra passado um bocado.
        assertNull(jump.held(true, at = 1_550, min = 0, max = 1_000 * hour))
        assertEquals(100 * hour + 2 * day, jump.held(true, at = 2_300, min = 0, max = 1_000 * hour))
    }

    @Test
    fun itStaysInsideTheGuide() {
        val jump = DayJump()
        jump.press(100 * hour, at = 0)
        // O guia só guarda mais 10 horas: vai quase ao fim dele, e depois já não mexe.
        assertEquals(109 * hour, jump.held(true, at = 500, min = 0, max = 110 * hour))
        assertNull(jump.held(true, at = 1_500, min = 0, max = 110 * hour))
        // Já no fim, não anda para trás.
        jump.press(110 * hour - 1, at = 3_000)
        assertNull(jump.held(true, at = 3_500, min = 0, max = 110 * hour))
        jump.press(100 * hour, at = 5_000)
        assertEquals(90 * hour, jump.held(false, at = 5_500, min = 90 * hour, max = 110 * hour))
        assertNull(jump.held(false, at = 6_500, min = 90 * hour, max = 110 * hour))
    }

    @Test
    fun anotherPressStartsFromWhereItIs() {
        val jump = DayJump()
        jump.press(100 * hour, at = 0)
        jump.held(true, at = 500, min = 0, max = 1_000 * hour)
        jump.press(50 * hour, at = 900)
        assertNull(jump.held(false, at = 1_000, min = 0, max = 1_000 * hour))
        assertEquals(26 * hour, jump.held(false, at = 1_400, min = 0, max = 1_000 * hour))
    }
}
