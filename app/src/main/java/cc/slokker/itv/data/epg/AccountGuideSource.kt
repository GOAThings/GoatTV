package cc.slokker.itv.data.epg

import cc.slokker.itv.data.Calm
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.api.BackendApi
import retrofit2.HttpException
import java.io.Reader

/**
 * Guia da conta de uma lista: os canais que a pessoa associou a um canal de guia (Definições → canal →
 * Guia). No XMLTV que o servidor devolve, o id de cada canal já é o channelKey da lista.
 * [programmes]: channelKey → programas por ordem.
 */
class AccountGuide(
    val playlistId: String,
    val etag: String?,
    val fetchedAt: Long,
    val programmes: Map<String, List<EpgEntry>>,
) {
    /**
     * Os programas do canal na janela à volta de [now] (o guia guardado em disco, ou mantido por um 304, pode ter outros);
     * null se não tem nenhum. Escolhem-se ao pedir, canal a canal: passar o guia todo a cada arranque eram segundos.
     */
    fun entries(channelKey: String, now: Long, window: GuideWindow): List<EpgEntry>? {
        val all = programmes[channelKey] ?: return null
        val kept = if (all.all { window.keeps(it.startMs, it.endMs, now) }) all else all.filter { window.keeps(it.startMs, it.endMs, now) }
        return kept.takeIf { it.isNotEmpty() }
    }

    /** O mesmo guia, confirmado agora (o servidor disse que não mudou). */
    fun confirmed(now: Long) = AccountGuide(playlistId, etag, now, programmes)

    companion object {
        /**
         * Lê o XMLTV do servidor. Traz de ontem a +7 dias; guarda-se só a mesma janela do guia das listas ([window]).
         */
        fun parse(playlistId: String, etag: String?, fetchedAt: Long, reader: Reader, window: GuideWindow): AccountGuide {
            val programmes = HashMap<String, ArrayList<EpgEntry>>()
            val titles = HashMap<String, String>()
            val details = EpgInfoKeeper(fetchedAt)
            XmltvParser(
                onChannel = { _, _ -> },
                wantsProgramme = { _, start, end -> window.keeps(start, end, fetchedAt) },
                onProgramme = { ch, start, end, title, info ->
                    programmes.getOrPut(ch) { ArrayList() } += EpgEntry(titles.getOrPut(title) { title }, start, end, details.keep(info))
                },
                wantsInfo = details::wants,
            ).parse(reader)
            programmes.values.forEach { list -> list.sortBy { it.startMs } }
            return AccountGuide(playlistId, etag, fetchedAt, PackedProgrammes.of(programmes))
        }
    }
}

class AccountGuideSource(private val backend: BackendApi) {

    /**
     * Descarrega o guia da conta de [playlistId]. Com o [previous] (mesmo ETag), um 304 devolve-o
     * com a hora atualizada, sem voltar a ler nada.
     */
    suspend fun load(playlistId: String, previous: AccountGuide?, window: GuideWindow): AccountGuide = Calm.io {
        val res = backend.epgGuide(playlistId, previous?.etag)
        val now = System.currentTimeMillis()
        if (res.code() == 304 && previous != null) return@io previous.confirmed(now)
        if (!res.isSuccessful) throw HttpException(res)
        // O OkHttp tira o gzip sozinho (foi ele que pediu Accept-Encoding).
        val body = res.body() ?: throw java.io.IOException("Empty guide")
        body.use { AccountGuide.parse(playlistId, res.headers()["ETag"], now, it.charStream().buffered(64 * 1024), window) }
    }
}
