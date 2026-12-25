package cc.slokker.itv.ui.glass

import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertEquals
import org.junit.Test

class IconsTest {
    private fun starts(path: String) = PathParser().parsePathString(path).toNodes().fixedStarts().filterIsInstance<PathNode.MoveTo>().map { it.x to it.y }

    /** No Android 6 e 7 as linhas do ícone das listas eram triângulos: o salto depois de fechar contava do último ponto. */
    @Test
    fun `every shape of an icon starts at a point of its own`() {
        assertEquals(listOf(3f to 10f, 3f to 6f, 3f to 14f, 16f to 13f), starts("M3 10h11v2H3zm0-4h11v2H3zm0 8h7v2H3zm13-1v8l6-4z"))
        assertEquals(listOf(4f to 4f, 6f to 5f, 7f to 7f), starts("M4 4c1 0 2 1 2 2s0 1 1 1a2 2 0 0 1 2 2V4zm2 1l3 3zl1 2m0 0"))
    }
}
