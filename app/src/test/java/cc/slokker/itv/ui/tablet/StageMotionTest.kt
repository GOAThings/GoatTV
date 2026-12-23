package cc.slokker.itv.ui.tablet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import cc.slokker.itv.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Test

/** O vídeo a mudar de sítio: parte de onde estava, e a imagem que se vê não salta. */
class StageMotionTest {
    private val page = Rect(0f, 24f, 880f, 519f)
    private val full = Rect(0f, 0f, 1280f, 800f)
    private val mini = Rect(958f, 607f, 1262f, 778f)

    @Test
    fun `a box starts from where it was and a new one is already in place`() {
        val motion = StageMotion()
        motion.aim(mapOf(0 to page), 0f, animated = true)
        assertEquals(page, motion.now(0))
        assertEquals(1f, motion.progress)
        motion.aim(mapOf(0 to full, 1 to page), 14f, animated = true)
        assertEquals(page, motion.now(0))
        assertEquals(page, motion.now(1))
        assertEquals(0f, motion.corner)
        assertEquals(0f, motion.grown(0))
        // Os botões de uma caixa que não cresce nem encolhe não se escondem.
        assertEquals(1f, motion.grown(1))
    }

    @Test
    fun `a window that changes size puts everything in place at once`() {
        val motion = StageMotion()
        motion.aim(mapOf(0 to page), 0f, animated = true)
        motion.aim(mapOf(0 to full), 0f, animated = false)
        assertEquals(full, motion.now(0))
        assertEquals(1f, motion.progress)
    }

    @Test
    fun `the mini player goes to its corner from where the finger left it`() {
        val motion = StageMotion()
        motion.aim(mapOf(0 to mini), 14f, animated = true)
        val finger = Offset(-400f, -300f)
        motion.back(finger)
        assertEquals(mini.translate(finger), motion.now(0))
        // Outro canto: continua a partir dali.
        motion.aim(mapOf(0 to mini.translate(-600f, 0f)), 14f, animated = true)
        assertEquals(mini.translate(finger), motion.now(0))
        assertEquals(1f, motion.grown(0))
        assertEquals(14f, motion.corner)
    }

    @Test
    fun `the picture keeps its place in every shape and mode`() {
        val screen = full.size
        val fit = PictureFit(16f / 9, Prefs.Aspect.FIT)
        assertEquals(screen, fit.view(screen))
        // A imagem tem 1280×720 no ecrã inteiro (16:10) e 880×495 na página.
        assertEquals(Offset(880f / 1280, 880f / 1280), fit.scale(page.size, screen))
        // 4:3: é a altura que manda.
        assertEquals(495f / 800, PictureFit(4f / 3, Prefs.Aspect.FIT).scale(page.size, screen).x, 0.0001f)
        // A encher o ecrã, a vista leva a imagem toda: na página corta-se outra parte.
        val zoom = PictureFit(16f / 9, Prefs.Aspect.ZOOM)
        val view = zoom.view(screen)
        assertEquals(800f * 16 / 9, view.width, 0.01f)
        assertEquals(800f, view.height, 0.01f)
        val s = zoom.scale(page.size, view)
        assertEquals(880f, view.width * s.x, 0.01f)
        assertEquals(495f, view.height * s.y, 0.01f)
        // Esticada, cada lado por si.
        assertEquals(Offset(880f / 1280, 495f / 800), PictureFit(16f / 9, Prefs.Aspect.FILL).scale(page.size, screen))
        assertEquals(Offset(1f, 1f), fit.scale(screen, Size.Zero))
    }
}
