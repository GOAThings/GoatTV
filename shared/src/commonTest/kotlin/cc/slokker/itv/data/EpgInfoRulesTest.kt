package cc.slokker.itv.data

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EpgInfoRulesTest {
    private fun same(expected: Float, got: Float) = assertTrue(abs(expected - got) < 0.001f, "$expected != $got")

    @Test
    fun aSqueezedPictureGetsItsShapeBack() {
        same(16f / 9, EpgInfoRules.pictureRatio(840, 1040, film = false))
        same(2f / 3, EpgInfoRules.pictureRatio(840, 1040, film = true))
        // Lida mais pequena, do tamanho do cartão.
        same(16f / 9, EpgInfoRules.pictureRatio(263, 326, film = false))
    }

    @Test
    fun theOthersStayAsTheyCome() {
        same(16f / 9, EpgInfoRules.pictureRatio(1280, 720, film = true))
        same(4f / 3, EpgInfoRules.pictureRatio(1280, 960, film = false))
        same(2f / 3, EpgInfoRules.pictureRatio(500, 750, film = false))
        same(3f / 4, EpgInfoRules.pictureRatio(720, 960, film = false))
        same(16f / 9, EpgInfoRules.pictureRatio(0, 0, film = false))
    }

    @Test
    fun aFilmIsLongAndHasNoEpisode() {
        fun of(minutes: Int, episode: String?) = EpgEntry("x", 0, minutes * 60_000L, EpgInfo(episode = episode))
        assertTrue(EpgInfoRules.isFilm(of(95, null)))
        assertFalse(EpgInfoRules.isFilm(of(95, "S1 E3")))
        assertFalse(EpgInfoRules.isFilm(of(30, null)))
    }
}
