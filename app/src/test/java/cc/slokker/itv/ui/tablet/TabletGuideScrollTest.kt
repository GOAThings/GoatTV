package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

/** O dedo na grelha. A lista dos canais está vazia: para cima e para baixo não há para onde ir. */
class TabletGuideScrollTest {
    private val geometry = GuideGeometry(start = 0L, end = 60 * 3_600_000L, dp = 1f)

    private fun scroll(x: Float, rtl: Boolean = false) = GuideScroll(geometry, LazyListState(), x, rtl).apply { resize(900) }

    @Test
    fun `the grid goes with the finger`() {
        val grid = scroll(1_000f)
        grid.state.dispatchRawDelta(Offset(-50f, 0f))
        assertEquals(1_050f, grid.x, 0f)
        // Em árabe as horas andam para o outro lado.
        val arabic = scroll(1_000f, rtl = true)
        arabic.state.dispatchRawDelta(Offset(-50f, 0f))
        assertEquals(950f, arabic.x, 0f)
    }

    @Test
    fun `a finger going down doesn't move the hours`() {
        val grid = scroll(1_000f)
        grid.axis = GuideAxis.VERTICAL
        // O que se tira ao gesto conta como gasto, ou o impulso parava logo.
        assertEquals(Offset(-50f, 0f), grid.state.dispatchRawDelta(Offset(-50f, 30f)))
        assertEquals(1_000f, grid.x, 0f)
    }

    @Test
    fun `a diagonal goes on along the hours after the channels end`() {
        val grid = scroll(1_000f)
        assertEquals(Offset(-50f, -40f), grid.state.dispatchRawDelta(Offset(-50f, -40f)))
        assertEquals(1_050f, grid.x, 0f)
    }

    @Test
    fun `at the end of the guide nothing is used`() {
        val grid = scroll(geometry.maxScroll(900f))
        assertEquals(Offset.Zero, grid.state.dispatchRawDelta(Offset(-50f, -40f)))
        assertEquals(geometry.maxScroll(900f), grid.x, 0f)
    }

    @Test
    fun `a wider window never shows past the end`() {
        val grid = scroll(geometry.maxScroll(900f))
        grid.resize(1_200)
        assertEquals(geometry.maxScroll(1_200f), grid.x, 0f)
    }
}
