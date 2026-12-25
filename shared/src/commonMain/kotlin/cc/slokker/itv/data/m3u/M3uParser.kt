package cc.slokker.itv.data.m3u

import cc.slokker.itv.data.Category
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.OTHERS_GROUP
import cc.slokker.itv.data.Sha1
import cc.slokker.itv.playback.RadioRules

/**
 * Parser M3U/M3U8 em streaming: lê linha a linha, por isso aguenta listas com dezenas de MB. Só guarda canais de TV
 * em direto; ignora filmes e séries. O mesmo no Android e na Apple (os `channelKey` têm de sair iguais, por causa dos
 * favoritos): cada plataforma só lê as linhas do ficheiro ([lines] ajuda quem já tem o texto todo).
 */
object M3uParser {

    class Result(val categories: List<Category>, val channels: List<Channel>, val epgUrl: String?)

    private val ATTR = Regex("""([A-Za-z0-9_-]+)\s*=\s*"([^"]*)"""")

    /** [lines] de uma lista; [channelName]: o nome de um canal sem nome (a posição, desde 1). */
    fun parse(lines: Sequence<String>, channelName: (Int) -> String = { "Channel $it" }): Result {
        val reader = Reader(channelName)
        for (line in lines) reader.line(line)
        return reader.result()
    }

    /** As linhas de [text] (fins de linha \n, \r\n ou \r); as de mais de [maxLine] caracteres ficam de fora. */
    fun lines(text: String, maxLine: Int = Int.MAX_VALUE): Sequence<String> =
        text.lineSequence().filter { it.length <= maxLine }

    /** A lista linha a linha ([line]), para quem lê o ficheiro aos bocados; no fim, [result]. */
    class Reader(private val channelName: (Int) -> String) {
        private val channels = ArrayList<Channel>()
        private val groups = LinkedHashSet<String>()
        private val usedKeys = HashSet<String>()
        private var epgUrl: String? = null
        // O `#EXTM3U` também pode dizer o catch-up de todos os canais (catchup, catchup-days, catchup-source…).
        private var header: Map<String, String> = emptyMap()

        // A linha #EXTINF do canal que vem: lida só quando o URL mostra que não é filme nem série (as listas m3u_plus trazem
        // centenas de milhares deles, e ler os atributos de cada um demorava quase um minuto numa TV).
        private var pending: String? = null
        // O número do canal anterior: um canal sem tvg-chno fica com o seguinte (sem nenhum, 1, 2, 3…).
        private var lastNum = 0
        private var group: String? = null
        // O User-Agent, os cabeçalhos e o DRM do canal (as linhas desde o URL do anterior).
        private val props = M3uStreamProps()

        fun line(raw: String) {
            val line = raw.trim().removePrefix("\uFEFF")
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTM3U") -> {
                    val attrs = attributes(line)
                    header = attrs
                    epgUrl = (attrs["x-tvg-url"] ?: attrs["url-tvg"])
                        ?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                }
                line.startsWith("#EXTINF") -> {
                    pending = line
                    group = null
                }
                line.startsWith("#EXTGRP:") -> group = line.substringAfter(':').trim()
                line.startsWith("#") -> props.line(line)
                else -> {
                    // Um filme ou uma série sem cabeçalhos no URL: sai já, sem montar nada (são quase todas as linhas de uma m3u_plus).
                    if ('|' !in line && isVod(line)) {
                        props.reset()
                        pending = null
                        return
                    }
                    val stream = props.take(line)
                    val extinf = pending ?: return
                    pending = null
                    if (isVod(stream.url)) return
                    val info = parseExtinf(extinf)

                    // group-title; vazio ou em falta, o último #EXTGRP deste canal; sem nenhum, "Outros" (como o site).
                    val category = info.attrs["group-title"]?.trim()?.takeIf { it.isNotEmpty() }
                        ?: group?.trim()?.takeIf { it.isNotEmpty() }
                        ?: OTHERS_GROUP
                    groups += category

                    // channelKey: tvg-id; se faltar (ou se repetir), hash curto do URL.
                    val tvgId = info.attrs["tvg-id"]?.trim().orEmpty()
                    val key = if (tvgId.isNotEmpty() && usedKeys.add(tvgId)) tvgId else urlKey(line)
                    usedKeys += key

                    val index = channels.size
                    val catchup = M3uCatchup.spec(info.attrs, header, line)
                    val num = channelNumber(info.attrs) ?: (lastNum + 1)
                    lastNum = num
                    channels += Channel(
                        uid = index,
                        key = key,
                        num = num,
                        name = info.name.ifEmpty { info.attrs["tvg-name"].orEmpty() }.ifEmpty { channelName(index + 1) },
                        logo = info.attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
                        categoryId = category,
                        url = stream.url,
                        userAgent = stream.userAgent,
                        referrer = stream.referrer,
                        epgId = tvgId.ifEmpty { null },
                        archiveDays = catchup?.days ?: 0,
                        catchupType = catchup?.type,
                        catchupSource = catchup?.source,
                        radio = RadioRules.m3uHint(info.attrs).takeIf { it },
                        headers = stream.headers,
                        drm = stream.drm,
                    )
                }
            }
        }

        fun result(): Result = Result(groups.map { Category(it, it) }, channels, epgUrl)

        /** Os canais lidos até agora (a lista continua a crescer). */
        val read: List<Channel> get() = channels

        /** O mesmo que [result], a meio da leitura: uma cópia, que já não muda. */
        fun soFar(): Result = Result(groups.map { Category(it, it) }, ArrayList(channels), epgUrl)
    }

    private class Extinf(val attrs: Map<String, String>, val name: String)

    /** O número que a lista dá ao canal (tvg-chno, ou os nomes que outras listas usam); igual na Apple TV. */
    fun channelNumber(attrs: Map<String, String>): Int? =
        listOf("tvg-chno", "channel-number", "tvg-num").firstNotNullOfOrNull { attrs[it]?.trim()?.toIntOrNull() }
            ?.takeIf { it in 1..MAX_CHANNEL_NUMBER }

    private const val MAX_CHANNEL_NUMBER = 99_999

    private fun parseExtinf(line: String): Extinf {
        // O nome vem depois da primeira vírgula fora de aspas (os atributos podem ter vírgulas).
        var inQuotes = false
        var comma = -1
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inQuotes = !inQuotes
                ',' -> if (!inQuotes) { comma = i; break }
            }
        }
        val head = if (comma >= 0) line.substring(0, comma) else line
        val name = if (comma >= 0) line.substring(comma + 1).trim() else ""
        return Extinf(attributes(head), name)
    }

    /** Os atributos `chave="valor"` de [s] (chave em minúsculas; repetida, fica a última). */
    fun attributes(s: String): Map<String, String> =
        ATTR.findAll(s).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    /** Heurística para filmes e séries: `/movie/`, `/series/`, `.mp4` ou `.mkv`. */
    fun isVod(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return "/movie/" in path || "/series/" in path || path.endsWith(".mp4") || path.endsWith(".mkv")
    }

    /** "u" + 12 hexadecimais do SHA-1 do URL. */
    fun urlKey(url: String): String = "u" + Sha1.hex(Sha1.digest(url.encodeToByteArray()).copyOf(6))
}
