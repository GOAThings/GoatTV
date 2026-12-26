package cc.slokker.itv.ui.lists

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListDriverTest {
    private fun driver(count: Int = 21, playing: Int = 4) = ListDriver().apply {
        fit(1280f, 720f, still = false)
        channels(count, playing, 0)
        words(8, 2, 0.0)
        shortcuts(5, own = 3, home = 2)
        open(1.0)
    }

    private fun ListDriver.sprites(now: Double, kind: SpriteKind) = scene(now).sprites.filter { it.kind == kind }

    @Test
    fun opensOnTheChannelThatPlays() {
        val d = driver()
        assertEquals(4, d.chosen)
        assertTrue(d.seen(1.2))
        val here = d.sprites(4.0, SpriteKind.TILE).minBy { abs(it.index - d.at) }
        assertEquals(4, here.index)
        assertTrue(here.alpha > 0.95f)
        assertTrue(d.rests(4.0))
    }

    @Test
    fun closesAndIsGone() {
        val d = driver()
        d.close(4.0)
        assertFalse(d.opened)
        assertFalse(d.seen(6.0))
        assertTrue(d.scene(6.0).sprites.isEmpty())
        assertNull(d.scene(6.0).picture)
        assertTrue(d.rests(6.0))
    }

    /** Em nenhum momento sai um número sem sentido para quem pinta. */
    @Test
    fun everyMomentIsSane() {
        val d = driver()
        var now = 1.0
        val keys = mapOf(120 to { d.press(0, 1, false, now); d.step(false, now) }, 160 to { d.turn(ListLevel.GROUPS, now) }, 230 to { d.press(0, 1, false, now); Unit },
            245 to { d.press(-1, 0, false, now); Unit }, 252 to { d.press(0, 1, false, now); Unit }, 258 to { d.press(1, 0, false, now); Unit },
            270 to { d.turn(ListLevel.CHANNELS, now) }, 330 to { d.guide(true, now) }, 400 to { d.guide(false, now) }, 470 to { d.choose(now) })
        for (frame in 0..600) {
            keys[frame]?.invoke()
            val s = d.scene(now)
            for (p in s.sprites) assertTrue(p.x.isFinite() && p.y.isFinite() && p.scale.isFinite() && p.alpha in 0.01f..1.05f, "frame $frame ${p.kind} ${p.x} ${p.y} ${p.alpha}")
            now += 1.0 / 60
        }
    }

    @Test
    fun theLastIsFollowedByTheFirst() {
        val d = driver(playing = 20)
        assertEquals(ListAction.STEP, d.press(0, 1, false, 3.0))
        d.step(false, 3.0)
        assertEquals(0, d.chosen)
        assertEquals(ListAction.PLAY, d.select())
    }

    @Test
    fun aListOfOneDoesNotMove() {
        val d = driver(count = 1, playing = 0)
        assertEquals(ListAction.NONE, d.press(0, 1, false, 3.0))
        assertEquals(listOf(0), d.sprites(4.0, SpriteKind.TILE).map { it.index })
    }

    @Test
    fun anEmptyListOnlyCloses() {
        val d = driver(count = 0, playing = -1)
        assertEquals(ListAction.CLOSE, d.press(1, 0, false, 3.0))
        assertEquals(ListAction.NONE, d.select())
        assertTrue(d.sprites(4.0, SpriteKind.TILE).isEmpty())
    }

    /** ← nos canais: os grupos; outra vez: os atalhos, já nas Definições; OK: abrem-se. */
    @Test
    fun threeTimesLeftAndOkIsTheSettings() {
        val d = driver()
        assertEquals(ListAction.GROUPS, d.press(-1, 0, false, 3.0))
        d.turn(ListLevel.GROUPS, 3.0)
        assertEquals(2, d.row)
        assertEquals(ListAction.PICK, d.press(1, 0, false, 3.5))
        assertEquals(ListAction.MOVED, d.press(-1, 0, false, 3.6))
        assertTrue(d.inShortcuts)
        assertEquals(2, d.pick)
        assertEquals(ListAction.SHORTCUT, d.select())
        assertEquals(5, d.sprites(5.0, SpriteKind.SHORTCUT).size)
        assertEquals(1, d.sprites(5.0, SpriteKind.OWN).size)
        // Até às pontas, sem dar a volta; → regressa ao grupo onde se estava.
        repeat(9) { d.press(0, 1, true, 5.0) }
        assertEquals(4, d.pick)
        assertEquals(ListAction.NONE, d.press(-1, 0, false, 5.0))
        assertEquals(ListAction.MOVED, d.press(1, 0, false, 5.1))
        assertFalse(d.inShortcuts)
        assertEquals(2, d.row)
        assertEquals(ListAction.PICK, d.select())
        // O último grupo é o fim da lista.
        repeat(9) { d.press(0, 1, false, 6.0) }
        assertEquals(7, d.row)
        assertFalse(d.inShortcuts)
    }

    @Test
    fun playlistsGoBack() {
        val d = driver()
        d.turn(ListLevel.GROUPS, 3.0)
        d.press(-1, 0, false, 3.2)
        d.turn(ListLevel.PLAYLISTS, 3.4)
        assertFalse(d.inShortcuts)
        assertEquals(ListAction.BACK, d.press(-1, 0, false, 3.6))
        assertEquals(ListAction.OPTIONS, d.hold())
        assertTrue(d.sprites(5.0, SpriteKind.TITLE).isNotEmpty())
    }

    /** A imagem encolhe para o lado da lista e fica lá com o guia e com as definições. */
    @Test
    fun thePictureMakesRoom() {
        val d = driver()
        val beside = assertNotNull(d.scene(4.0).picture)
        assertEquals(476f, beside.x, 1f)
        assertEquals(768f, beside.w, 1f)
        d.guide(true, 4.0)
        assertEquals(768f, assertNotNull(d.scene(6.0).picture).w, 1f)
        assertEquals(1f, d.scene(6.0).guideAlpha, 0.01f)
        d.guide(false, 6.0)
        d.keep(true, 8.0)
        d.close(8.0)
        assertEquals(476f, assertNotNull(d.scene(8.3).picture).x, 1f)
        assertTrue(d.scene(9.0).sprites.isEmpty())
        d.keep(false, 9.0)
        assertNull(d.scene(12.0).picture)
    }

    /** Com as animações desligadas no sistema, tudo está logo no sítio: a lista, o guia dela e, a fechar, nada. */
    @Test
    fun withoutAnimationsEverythingIsThereAtOnce() {
        val d = ListDriver()
        d.fit(1280f, 720f, still = true)
        d.channels(21, 4, 0)
        d.open(1.0)
        assertTrue(d.sprites(1.02, SpriteKind.TILE).any { it.index == 4 && it.alpha > 0.95f })
        d.guide(true, 3.0)
        assertTrue(d.rests(3.02))
        assertEquals(1f, d.scene(3.02).guideAlpha, 0.01f)
        d.guide(false, 4.0)
        assertEquals(0f, d.scene(4.02).guideAlpha, 0.01f)
        d.close(5.0)
        assertTrue(d.scene(5.5).sprites.isEmpty())
        // Ligadas entretanto, volta a ver-se como sempre.
        d.fit(1280f, 720f, still = false)
        d.open(7.0)
        assertTrue(d.sprites(10.0, SpriteKind.TILE).any { it.index == 4 && it.alpha > 0.95f })
        assertEquals(1f, d.scene(10.0).alpha, 0.01f)
    }
}
