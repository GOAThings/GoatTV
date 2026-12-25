package cc.slokker.itv.ui.lists

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListDriverTest {
    private val styles = listOf(ListDriver.SIDE, ListDriver.BESIDE, ListDriver.TOP)

    private fun driver(style: String, count: Int = 21, playing: Int = 4) = ListDriver(style).apply {
        fit(1280f, 720f, 520f, 1f, still = false)
        channels(count, playing, 0, 0.0)
        words(8, 2, if (style == ListDriver.TOP) emptyList() else listOf(3, 2), if (style == ListDriver.TOP) 5 else -1, 0.0)
        open(300f, 1.0)
    }

    private fun ListDriver.sprites(now: Double, kind: SpriteKind) = scene(now).sprites.filter { it.kind == kind }

    @Test
    fun opensOnTheChannelThatPlays() = styles.forEach { style ->
        val d = driver(style)
        assertEquals(4, d.chosen)
        assertTrue(d.seen(1.2), style)
        val here = d.sprites(4.0, SpriteKind.TILE).minBy { abs(it.index - d.at) }
        assertEquals(4, here.index, style)
        assertTrue(here.alpha > 0.95f, "$style ${here.alpha}")
        assertTrue(d.rests(4.0), "$style não pára")
    }

    @Test
    fun closesAndIsGone() = styles.forEach { style ->
        val d = driver(style)
        d.close(4.0)
        assertFalse(d.opened)
        assertFalse(d.seen(6.0), style)
        assertTrue(d.scene(6.0).sprites.isEmpty(), style)
        assertTrue(d.rests(6.0), style)
    }

    /** Em nenhum momento sai um número sem sentido para quem pinta. */
    @Test
    fun everyMomentIsSane() = styles.forEach { style ->
        val d = driver(style)
        var now = 1.0
        val keys = mapOf(120 to { d.press(0, 1, false, now); d.step(280f, false, now) }, 160 to { d.turn(ListLevel.GROUPS, 280f, now) }, 230 to { d.press(0, 1, false, now) },
            260 to { d.turn(ListLevel.CHANNELS, 300f, now) }, 330 to { d.guide(true, now) }, 400 to { d.guide(false, now) }, 470 to { d.choose(now) })
        for (frame in 0..600) {
            keys[frame]?.invoke()
            d.tick(now)
            val s = d.scene(now)
            for (p in s.sprites) {
                assertTrue(p.x.isFinite() && p.y.isFinite() && p.scale.isFinite() && p.alpha in 0.01f..1.05f, "$style frame $frame ${p.kind} $p")
                assertTrue(p.clip <= s.clips.size)
            }
            for (b in s.boxes) assertTrue(b.w > 0 && b.h > 0 && b.r >= 0 && b.r <= minOf(b.w, b.h) / 2 + 0.6f, "$style frame $frame caixa ${b.x} ${b.y} ${b.w} ${b.h} ${b.r}")
            now += 1.0 / 60
        }
    }

    @Test
    fun theLastIsFollowedByTheFirst() = styles.forEach { style ->
        val d = driver(style, playing = 20)
        assertEquals(ListAction.STEP, d.press(0, 1, false, 3.0))
        d.step(200f, false, 3.0)
        assertEquals(0, d.chosen)
        assertEquals(ListAction.PLAY, d.select())
    }

    @Test
    fun aListOfOneDoesNotMove() = styles.forEach { style ->
        val d = driver(style, count = 1, playing = 0)
        assertEquals(ListAction.NONE, d.press(0, 1, false, 3.0))
        assertEquals(listOf(0), d.sprites(4.0, SpriteKind.TILE).map { it.index }, style)
    }

    @Test
    fun anEmptyListOnlyCloses() = styles.forEach { style ->
        val d = driver(style, count = 0, playing = -1)
        assertEquals(ListAction.CLOSE, d.press(1, 0, false, 3.0))
        assertEquals(ListAction.NONE, d.select())
        assertTrue(d.sprites(4.0, SpriteKind.TILE).isEmpty(), style)
    }

    @Test
    fun arrowsInTheGroups() {
        val d = driver(ListDriver.SIDE)
        assertEquals(ListAction.GROUPS, d.press(-1, 0, false, 3.0))
        d.turn(ListLevel.GROUPS, 300f, 3.0)
        assertEquals(2, d.row)
        assertEquals(ListAction.PICK, d.press(1, 0, false, 3.5))
        assertEquals(ListAction.MOVED, d.press(-1, 0, false, 3.5))
        assertEquals(0, d.footRow)
        assertEquals(ListAction.BUTTON, d.select())
        d.press(1, 0, false, 3.6)
        d.press(1, 0, false, 3.6)
        d.press(0, 1, false, 3.6)
        // A fila de baixo tem só dois.
        assertEquals(1 to 1, d.footRow to d.footAt)
        d.press(0, -1, false, 3.6)
        d.press(0, -1, false, 3.6)
        assertEquals(-1, d.footRow)
        assertEquals(ListAction.PICK, d.select())
        // Com a tecla carregada pára-se no último grupo; com mais um toque vai para os botões.
        repeat(9) { d.press(0, 1, true, 4.0) }
        assertEquals(7, d.row)
        assertEquals(-1, d.footRow)
        d.press(0, 1, false, 4.5)
        assertEquals(0, d.footRow)
    }

    /** Na lista da ilha os botões são mais linhas: ← salta para o primeiro, e outra vez volta ao princípio. */
    @Test
    fun buttonsAreRowsInTheIsland() {
        val d = driver(ListDriver.TOP)
        d.turn(ListLevel.GROUPS, 300f, 3.0)
        d.press(-1, 0, false, 3.2)
        assertEquals(5, d.row)
        d.press(-1, 0, false, 3.4)
        assertEquals(0, d.row)
    }

    @Test
    fun playlistsGoBack() {
        val d = driver(ListDriver.SIDE)
        d.turn(ListLevel.GROUPS, 300f, 3.0)
        d.turn(ListLevel.PLAYLISTS, 300f, 3.4)
        assertEquals(ListAction.BACK, d.press(-1, 0, false, 3.6))
        assertEquals(ListAction.OPTIONS, d.hold())
        assertTrue(d.sprites(5.0, SpriteKind.TITLE).isNotEmpty())
    }

    /** O que está a dar tem um ponto quando não é o escolhido. */
    @Test
    fun theOneThatPlaysHasADot() {
        val d = driver(ListDriver.SIDE)
        assertTrue(d.sprites(3.0, SpriteKind.DOT).isEmpty())
        d.press(0, 1, false, 3.0)
        d.step(300f, false, 3.0)
        assertEquals(1, d.sprites(5.0, SpriteKind.DOT).size)
    }

    @Test
    fun theShapeFliesOnlyAfterOk() {
        for (style in listOf(ListDriver.SIDE, ListDriver.TOP)) {
            val d = driver(style)
            d.choose(3.0)
            assertTrue(d.flight(3.02).isEmpty(), style)
            val shape = d.flight(3.4)
            assertEquals(7, shape.size, style)
            d.gone()
            assertFalse(d.seen(3.5), style)
        }
        assertFalse(driver(ListDriver.BESIDE).flies)
    }

    /** A imagem encolhe para o lado da lista, volta inteira, e com o guia fica mais pequena. */
    @Test
    fun thePictureMakesRoom() {
        val d = driver(ListDriver.BESIDE)
        val beside = assertNotNull(d.scene(4.0).picture)
        assertEquals(508f, beside.x, 1f)
        assertEquals(736f, beside.w, 1f)
        d.guide(true, 4.0)
        assertTrue(assertNotNull(d.scene(6.0).picture).w < beside.w)
        assertNotNull(d.scene(6.0).guide)
        d.guide(false, 6.0)
        d.close(8.0)
        assertNull(d.scene(10.0).picture)
    }

    /** Com as animações desligadas no sistema, tudo está logo no sítio: a lista, o guia dela e, a fechar, nada. */
    @Test
    fun withoutAnimationsEverythingIsThereAtOnce() = styles.forEach { style ->
        val d = ListDriver(style)
        d.fit(1280f, 720f, 520f, 1f, still = true)
        d.channels(21, 4, 0, 0.0)
        d.open(300f, 1.0)
        assertTrue(d.sprites(1.02, SpriteKind.TILE).any { it.index == 4 && it.alpha > 0.95f }, style)
        d.guide(true, 3.0)
        assertTrue(d.rests(3.02), style)
        assertEquals(1f, d.scene(3.02).guideAlpha, 0.01f, style)
        assertNotNull(d.scene(3.02).guide, style)
        d.guide(false, 4.0)
        assertNull(d.scene(4.02).guide, style)
        d.close(5.0)
        assertTrue(d.scene(5.5).sprites.isEmpty(), style)
        // Ligadas entretanto, volta a ver-se como sempre.
        d.fit(1280f, 720f, 520f, 1f, still = false)
        d.open(300f, 7.0)
        assertTrue(d.sprites(10.0, SpriteKind.TILE).any { it.index == 4 && it.alpha > 0.95f }, style)
        assertEquals(1f, d.scene(10.0).alpha, 0.01f, style)
    }

    /** Só dobrada (a abrir, e no OK antes de voar) é que a cápsula faz uma sombra só com a gota. */
    @Test
    fun theFoldedCapsuleAndTheDropAreOneShape() {
        val d = driver(ListDriver.SIDE)
        assertFalse(d.scene(4.0).folded)
        d.choose(4.0)
        val folded = d.scene(4.0 + SideIsland.FOLD - 0.02)
        assertTrue(folded.folded, "${folded.boxes.map { it.h }}")
        assertEquals(2, folded.boxes.size)
        val groups = driver(ListDriver.SIDE)
        groups.turn(ListLevel.GROUPS, 280f, 4.0)
        assertFalse(groups.scene(6.0).folded)
    }

    /** O guia aberto fica onde se disse que ia ficar. */
    @Test
    fun theGuideOpensAtItsPlace() = styles.forEach { style ->
        val d = driver(style)
        d.guide(true, 4.0)
        val box = assertNotNull(d.scene(8.0).guide)
        val place = d.guidePlace
        assertEquals(place.x, box.x, 1f, style)
        assertEquals(place.y, box.y, 1f, style)
        assertEquals(place.w, box.w, 1f, style)
        assertEquals(place.h, box.h, 1f, style)
        assertEquals(1f, d.scene(8.0).guideAlpha, 0.01f, style)
    }

    @Test
    fun theDropAndTheCapsuleTouch() {
        val d = driver(ListDriver.SIDE)
        val s = d.scene(4.0)
        assertEquals(2, s.boxes.size)
        val corner = s.corner.also { assertEquals(6, it.size) }
        assertEquals(26f, corner[2], 0.5f)
        d.guide(true, 4.0)
        // O guia aberto já está solto dela.
        assertTrue(d.scene(7.0).corner.isEmpty())
    }
}
