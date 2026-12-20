package cc.slokker.itv.ui.glass

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RealGlassTest {
    @Test
    fun soHaVidroASerioAPartirDoAndroid13EComMemoria() {
        assertFalse(RealGlass.available(30, lowRam = false))
        assertFalse(RealGlass.available(32, lowRam = false))
        assertTrue(RealGlass.available(33, lowRam = false))
        assertFalse(RealGlass.available(36, lowRam = true))
    }
}
