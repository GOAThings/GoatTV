package cc.slokker.itv.ui.tablet

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TabletKeysTest {
    @Test
    fun `the keys of a keyboard work the channel`() {
        assertEquals(TabletKey.PAUSE, tabletKey(KeyEvent.KEYCODE_SPACE, ctrl = false, full = false))
        assertEquals(TabletKey.FULL, tabletKey(KeyEvent.KEYCODE_F, ctrl = false, full = false))
        assertEquals(TabletKey.PREVIOUS, tabletKey(KeyEvent.KEYCODE_DPAD_UP, ctrl = true, full = false))
        assertEquals(TabletKey.NEXT, tabletKey(KeyEvent.KEYCODE_DPAD_DOWN, ctrl = true, full = true))
    }

    @Test
    fun `escape only leaves full screen and the arrows alone belong to the system`() {
        assertEquals(TabletKey.LEAVE_FULL, tabletKey(KeyEvent.KEYCODE_ESCAPE, ctrl = false, full = true))
        // Fora do ecrã inteiro, o Esc é o Voltar do Android.
        assertNull(tabletKey(KeyEvent.KEYCODE_ESCAPE, ctrl = false, full = false))
        assertNull(tabletKey(KeyEvent.KEYCODE_DPAD_UP, ctrl = false, full = true))
        // Ctrl+F e Ctrl+espaço são de outras coisas.
        assertNull(tabletKey(KeyEvent.KEYCODE_F, ctrl = true, full = false))
        assertNull(tabletKey(KeyEvent.KEYCODE_SPACE, ctrl = true, full = false))
    }
}
