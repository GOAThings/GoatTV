package cc.slokker.itv.data.m3u

import cc.slokker.itv.ui.i18n.I18n
import cc.slokker.itv.data.Calm
import cc.slokker.itv.data.EarlyList
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.LimitedReader
import cc.slokker.itv.data.SafeInput
import cc.slokker.itv.data.SourceException
import cc.slokker.itv.data.boundedLines
import cc.slokker.itv.data.xtream.XtreamParse
import okhttp3.OkHttpClient
import okhttp3.Request

class M3uSource(private val http: OkHttpClient) {

    /** [early]: abre a lista com os primeiros canais, se os outros demorarem. */
    suspend fun load(playlist: Playlist, early: EarlyList? = null): PlaylistContent = Calm.io {
        val url = playlist.url?.trim().orEmpty()
        if (url.isEmpty()) throw SourceException(SourceException.Kind.NO_URL, I18n.s.m3uNoUrl)
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: IllegalArgumentException) {
            throw SourceException(SourceException.Kind.BAD_URL, I18n.s.m3uBadUrl)
        }
        http.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw SourceException(SourceException.Kind.HTTP, I18n.s.m3uHttp(res.code), httpCode = res.code)
            SafeInput.outOfMemoryAsIo {
                fun content(result: M3uParser.Result) = PlaylistContent.build(
                    playlist = playlist,
                    categories = result.categories,
                    channels = result.channels,
                    guideUrl = playlist.epgUrl?.takeIf { it.isNotBlank() } ?: result.epgUrl,
                )
                val list = M3uParser.Reader { n -> I18n.s.channelName(n.toString()) }
                var told = 0
                LimitedReader(res.body.charStream(), SafeInput.MAX_M3U_BYTES).use { reader ->
                    for (line in reader.boundedLines()) {
                        list.line(line)
                        if (early == null || list.read.size < told + XtreamParse.ARRIVED_STEP) continue
                        told = list.read.size
                        early.arrived(list.read) { content(list.soFar()) }
                    }
                }
                content(list.result())
            }
        }
    }
}
