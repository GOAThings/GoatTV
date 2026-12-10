package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals

/** As formas de abrir um canal de uma lista M3U, pela ordem. */
class StreamRulesTest {
    private fun formats(url: String, preferred: String? = null) = StreamRules.m3uCandidates(url, preferred).map { it.format to it.url }

    @Test
    fun m3u8ETsTrocamAExtensao() {
        assertEquals(listOf(StreamFormat.HLS to "http://a/1.m3u8?t=1", StreamFormat.TS to "http://a/1.ts?t=1"), formats("http://a/1.m3u8?t=1"))
        assertEquals(listOf(StreamFormat.TS to "http://a/1.ts", StreamFormat.HLS to "http://a/1.m3u8"), formats("http://a/1.ts"))
    }

    @Test
    fun semExtensaoPrimeiroHls() {
        assertEquals(listOf(StreamFormat.HLS, StreamFormat.TS), formats("http://a/live/1").map { it.first })
        assertEquals(listOf(StreamFormat.TS, StreamFormat.HLS), formats("http://a/live/1", StreamFormat.TS).map { it.first })
    }

    @Test
    fun umFicheiroDeVideoLeSeDireto() {
        for (url in listOf("http://a/film.mp4", "http://a/ToS.MOV?x=1", "http://a/b.mkv", "http://a/c.webm", "http://a/d.flv")) {
            assertEquals(listOf(StreamFormat.TS, StreamFormat.HLS), formats(url).map { it.first }, url)
        }
    }

    @Test
    fun dashSoComoDash() {
        assertEquals(listOf(StreamFormat.DASH to "http://a/m.mpd"), formats("http://a/m.mpd"))
    }
}
