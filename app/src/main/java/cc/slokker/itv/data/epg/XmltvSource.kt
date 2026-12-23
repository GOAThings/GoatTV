package cc.slokker.itv.data.epg

import cc.slokker.itv.data.Calm
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.LimitedInputStream
import cc.slokker.itv.data.SafeInput
import cc.slokker.itv.data.oneSchedule
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.text.Normalizer
import java.util.zip.GZIPInputStream

/**
 * Guia XMLTV de uma lista, já reduzido aos canais dela e a uma janela à volta de agora.
 * [programmes]: id do canal no XMLTV (minúsculas) → programas por ordem.
 * [names]: nome normalizado → id, para canais sem `tvg-id` (ou com um que o guia não tem).
 */
class XmltvGuide(
    val url: String,
    val fetchedAt: Long,
    val programmes: Map<String, List<EpgEntry>>,
    val names: Map<String, String>,
) {
    fun entriesFor(channel: Channel): List<EpgEntry> {
        channel.epgId?.lowercase()?.let { id -> programmes[id]?.let { return it } }
        if (names.isEmpty()) return emptyList()
        // O nome limpo de cada canal fica: as listas do ecrã pedem os mesmos canais a cada momento.
        val id = names[synchronized(cleaned) { cleaned.getOrPut(channel.name) { normalizeName(channel.name) } }] ?: return emptyList()
        return programmes[id].orEmpty()
    }

    private val cleaned = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 512
    }

    companion object {
        private val QUALITY = setOf("uhd", "fhd", "hd", "sd", "4k", "hevc", "h265", "1080", "1080p", "720", "720p")

        /**
         * "PT: RTP 1 HD" → "rtp1": o mesmo canal escrito de formas diferentes na lista e no guia. Sem expressões regulares:
         * faz-se a todos os canais da lista e do guia (dezenas de milhares).
         */
        fun normalizeName(name: String): String {
            val lower = name.lowercase()
            // Os acentos à parte, e tiram-se; quase todos os nomes não têm nenhum.
            val plain = (if (lower.all { it.code < 0x80 }) lower else Normalizer.normalize(lower, Normalizer.Form.NFD).filter { it.category != CharCategory.NON_SPACING_MARK }).trim()
            // O prefixo do país ("pt:", "uk |"): duas ou três letras, espaços e dois pontos ou uma barra.
            var i = 0
            while (i < plain.length && i < 4 && plain[i] in 'a'..'z') i++
            if (i == 2 || i == 3) {
                var j = i
                while (j < plain.length && plain[j].isWhitespace()) j++
                i = if (j < plain.length && (plain[j] == ':' || plain[j] == '|')) j + 1 else 0
            } else {
                i = 0
            }
            // Palavra a palavra: as que dizem a qualidade saem, e das outras ficam as letras e os números.
            val out = StringBuilder(plain.length)
            while (i < plain.length) {
                if (!isWord(plain[i])) {
                    i++
                    continue
                }
                val from = i
                while (i < plain.length && isWord(plain[i])) i++
                if (i - from in 2..5 && plain.substring(from, i) in QUALITY) continue
                for (k in from until i) if (plain[k] in 'a'..'z' || plain[k] in '0'..'9') out.append(plain[k])
            }
            return out.toString()
        }

        private fun isWord(c: Char) = c in 'a'..'z' || c in '0'..'9' || c == '_' || c.isLetterOrDigit()

        /**
         * Lê o XMLTV guardando só os programas dos [channels] entre [fromMs] e [toMs].
         * Os ids comparam-se em minúsculas (as listas nem sempre respeitam maiúsculas).
         */
        fun build(url: String, channels: List<Channel>, fromMs: Long, toMs: Long, fetchedAt: Long, parse: (XmltvParser) -> Unit): XmltvGuide {
            val wantedIds = channels.mapNotNullTo(HashSet()) { it.epgId?.lowercase() }
            // Só os canais sem programas pelo id precisam de casar pelo nome; decide-se no fim.
            val channelNames = channels.mapTo(HashSet()) { normalizeName(it.name) }.apply { remove("") }
            val names = HashMap<String, String>()
            val nameIds = HashSet<String>()
            val programmes = HashMap<String, ArrayList<EpgEntry>>()
            val titles = HashMap<String, String>() // os títulos repetem-se muito: uma só String por título
            val details = EpgInfoKeeper(fetchedAt)
            // Vêm centenas de programas seguidos do mesmo canal: o id em minúsculas faz-se uma vez.
            var lastId = ""
            var lastLower = ""
            fun lower(id: String): String {
                if (id !== lastId) {
                    lastId = id
                    lastLower = id.lowercase()
                }
                return lastLower
            }

            val parser = XmltvParser(
                onChannel = { id, displayNames ->
                    val lower = id.lowercase()
                    for (n in displayNames) {
                        val key = normalizeName(n)
                        if (key in channelNames && key !in names) {
                            names[key] = lower
                            nameIds += lower
                        }
                    }
                },
                wantsProgramme = { ch, start, end ->
                    end > fromMs && start < toMs && lower(ch).let { it in wantedIds || it in nameIds }
                },
                onProgramme = { ch, start, end, title, info ->
                    programmes.getOrPut(lower(ch)) { ArrayList() } += EpgEntry(titles.getOrPut(title) { title }, start, end, details.keep(info))
                },
                wantsInfo = details::wants,
            )
            parse(parser)
            val schedules = programmes.mapValues { it.value.oneSchedule() }
            return XmltvGuide(url, fetchedAt, PackedProgrammes.of(schedules), names.filterValues { it in schedules })
        }
    }
}

/** Descarrega e lê guias XMLTV (`.xml` ou `.xml.gz`). */
class XmltvSource(private val http: OkHttpClient) {

    suspend fun load(url: String, channels: List<Channel>, window: GuideWindow): XmltvGuide = Calm.io {
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: IllegalArgumentException) {
            throw IOException("Bad guide URL")
        }
        val context = kotlin.coroutines.coroutineContext
        val from = android.os.SystemClock.elapsedRealtime()
        http.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Guide HTTP ${res.code}")
            val source = res.body.source()
            // Muitos guias vêm em .gz sem Content-Encoding: vê-se pelos dois primeiros bytes.
            val gzip = source.peek().let { it.request(2) && it.readByte() == 0x1f.toByte() && it.readByte() == 0x8b.toByte() }
            val stream = LimitedInputStream(if (gzip) GZIPInputStream(source.inputStream(), 64 * 1024) else source.inputStream(), SafeInput.MAX_GUIDE_BYTES)
            val now = System.currentTimeMillis()
            SafeInput.outOfMemoryAsIo {
                XmltvGuide.build(url, channels, now - window.beforeMs, now + window.afterMs, now) { parser ->
                    val reader = CancellableReader(stream.reader(Charsets.UTF_8)) { context.ensureActive() }
                    parser.parse(reader.buffered(64 * 1024))
                }
            }.also { android.util.Log.i("GoatTV", "Guia: ${it.programmes.size} canais em ${android.os.SystemClock.elapsedRealtime() - from} ms") }
        }
    }

    /** Leitor que verifica de vez em quando se o pedido foi cancelado (o parse de um guia grande demora). */
    private class CancellableReader(private val inner: java.io.Reader, private val check: () -> Unit) : java.io.Reader() {
        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            check()
            return inner.read(cbuf, off, len)
        }

        override fun close() = inner.close()
    }
}
