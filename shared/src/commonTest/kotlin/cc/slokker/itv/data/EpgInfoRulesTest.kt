package cc.slokker.itv.data

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EpgInfoRulesTest {
    @Test
    fun `a descricao nao repete o episodio nem a data`() {
        fun text(summary: String, episode: String? = null) = EpgInfoRules.text(EpgInfo(summary, null, episode, null))
        assertEquals("Filipa Leal e Pedro Lamares", text("S3 E20 Filipa Leal e Pedro Lamares", "S3 E20"))
        assertEquals("Uma noite", text("S3 E20 - Uma noite", "S3 E20"))
        assertEquals("Quando o dia acaba", text("qui 24-dez, 02:10 Quando o dia acaba"))
        assertEquals("Quando", text("S3 E7 qui 24-dez, 02:10 Quando", "S3 E7"))
        assertEquals("S3 E20 outro", text("S3 E20 outro"))
        assertEquals("Era uma vez 24-dez", text("Era uma vez 24-dez"))
        assertEquals(null, text("S3 E20", "S3 E20"))
        assertEquals(null, EpgInfoRules.text(null))
    }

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

    @Test
    fun anAccentWithoutItsBackslashComesBack() {
        assertEquals("O Preço Certo", EpgInfoRules.mend("O Preu00e7o Certo"))
        assertEquals("Évora, 1º episódio", EpgInfoRules.mend("u00c9vora, 1u00ba episu00f3dio"))
        assertEquals("Notícias às oito", EpgInfoRules.summary("Notu00edcias  u00e0s oito"))
        // Sem letra ao lado fica como está; e um texto normal não muda.
        assertEquals("code u00e7 here", EpgInfoRules.mend("code u00e7 here"))
        assertEquals("Menu 007", EpgInfoRules.mend("Menu 007"))
    }
}
