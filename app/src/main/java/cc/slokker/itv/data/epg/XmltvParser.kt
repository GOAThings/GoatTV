package cc.slokker.itv.data.epg

import cc.slokker.itv.data.EpgInfo
import cc.slokker.itv.data.EpgInfoRules
import cc.slokker.itv.data.SafeInput
import java.io.IOException
import java.io.Reader

/**
 * Parser XMLTV em streaming: aguenta guias de centenas de MB sem os carregar.
 * Só percebe o que o guia precisa: `<channel id>` com `<display-name>` e `<programme start stop channel>`
 * com `<title>` e, nos programas que [wantsInfo] pedir, os detalhes (`desc`, `category`, `episode-num`, `icon`).
 * Os resultados saem por callbacks, para quem chama decidir o que guardar.
 * O que fica em memória de cada vez tem um limite: um guia que passe dele falha com IOException.
 *
 * Um guia grande tem milhões de etiquetas, e quase todas são de programas que não interessam: lê-se tudo no mesmo buffer
 * e só se faz um texto do que se vai guardar. (Com uma expressão regular e um mapa por etiqueta, o guia de uma lista de
 * 58 mil canais levava mais de um minuto numa box, sempre com o GC a correr.)
 */
class XmltvParser(
    private val onChannel: (id: String, names: List<String>) -> Unit,
    /** Devolve false para não ler o título (programa que não interessa). */
    private val wantsProgramme: (channelId: String, startMs: Long, endMs: Long) -> Boolean,
    private val onProgramme: (channelId: String, startMs: Long, endMs: Long, title: String, info: EpgInfo?) -> Unit,
    /** Devolve true para ler também os detalhes deste programa (por defeito só o título). */
    private val wantsInfo: (startMs: Long, endMs: Long) -> Boolean = { _, _ -> false },
) {
    private enum class Name(val text: String) {
        CHANNEL("channel"), DISPLAY_NAME("display-name"), PROGRAMME("programme"), TITLE("title"), DESC("desc"),
        CATEGORY("category"), EPISODE("episode-num"), ICON("icon"), OTHER(""),
    }

    private lateinit var input: Reader
    private val buf = CharArray(64 * 1024)
    private var len = 0
    private var pos = 0

    /** A etiqueta atual, sem o '<' e o '>'. */
    private var tag = CharArray(1024)
    private var tagLen = 0
    private var name = Name.OTHER
    private var nameEnd = 0
    private var bodyEnd = 0
    private var closing = false
    private var selfClosing = false

    /** O texto do elemento [capturing] (display-name, title ou um detalhe). */
    private val text = StringBuilder()
    private var capturing: Name? = null

    /** O último canal lido de um programa: vêm centenas seguidos do mesmo. */
    private var lastChannel = ""

    fun parse(reader: Reader) {
        input = reader
        len = 0
        pos = 0
        capturing = null
        var channelId: String? = null
        val names = ArrayList<String>()
        var progChannel: String? = null
        var progStart = 0L
        var progEnd = 0L
        var title: String? = null
        // Os detalhes do programa atual (só quando wantsInfo o pediu).
        var info = false
        var desc: String? = null
        var category: String? = null
        var episode: String? = null
        var episodeSystem: String? = null
        var image: String? = null

        while (toNextTag()) {
            if (!readTag()) continue
            if (closing) {
                val got = if (name == capturing) decode(text.toString()).trim() else null
                when (name) {
                    Name.DISPLAY_NAME -> got?.let { names += it }
                    Name.TITLE -> if (title == null) title = got?.let(EpgInfoRules::mend)
                    Name.DESC -> if (desc == null) desc = EpgInfoRules.summary(got)
                    Name.CATEGORY -> if (category == null) category = EpgInfoRules.shortText(got)
                    Name.EPISODE -> if (got != null) {
                        // Um programa pode trazer vários sistemas: o xmltv_ns (que se sabe ler) ganha aos outros.
                        val read = EpgInfoRules.episode(episodeSystem, got)
                        if (read != null && (episode == null || episodeSystem.equals("xmltv_ns", true))) episode = read
                    }
                    Name.CHANNEL -> {
                        channelId?.let { onChannel(it, names.filter { n -> n.isNotEmpty() }) }
                        channelId = null
                        names.clear()
                    }
                    Name.PROGRAMME -> {
                        val ch = progChannel
                        val t = title
                        if (ch != null && !t.isNullOrEmpty()) {
                            onProgramme(ch, progStart, progEnd, t, if (info) EpgInfoRules.of(desc, category, episode, image) else null)
                        }
                        progChannel = null
                        info = false
                        title = null
                    }
                    else -> Unit
                }
                if (name == capturing) capturing = null
                continue
            }
            when (name) {
                Name.CHANNEL -> {
                    channelId = if (selfClosing) null else attribute("id")?.trim()
                    names.clear()
                }
                Name.DISPLAY_NAME -> if (channelId != null && !selfClosing) capture()
                Name.PROGRAMME -> {
                    title = null
                    progChannel = null
                    val start = attribute("start")?.let(::parseTime)
                    val stop = attribute("stop")?.let(::parseTime)
                    if (!selfClosing && start != null && stop != null && stop > start) {
                        val ch = channelAttribute()
                        if (ch != null && wantsProgramme(ch, start, stop)) progChannel = ch
                    }
                    progStart = start ?: 0L
                    progEnd = stop ?: 0L
                    info = progChannel != null && wantsInfo(progStart, progEnd)
                    desc = null
                    category = null
                    episode = null
                    image = null
                }
                Name.TITLE -> if (progChannel != null && title == null && !selfClosing) capture()
                Name.DESC -> if (info && !selfClosing && desc == null) capture()
                Name.CATEGORY -> if (info && !selfClosing && category == null) capture()
                Name.EPISODE -> if (info && !selfClosing) {
                    // O texto é lido no fecho; o sistema guarda-se aqui (o xmltv_ns ganha, ver em cima).
                    if (episode == null || !episodeSystem.equals("xmltv_ns", true)) {
                        episodeSystem = attribute("system")
                        capture()
                    }
                }
                Name.ICON -> if (info && image == null) image = EpgInfoRules.image(attribute("src"))
                Name.OTHER -> Unit
            }
        }
    }

    private fun capture() {
        text.setLength(0)
        capturing = name
    }

    private fun checkSize(length: Int) {
        if (length >= SafeInput.MAX_XMLTV_TEXT) throw IOException("Guide element over the size limit")
    }

    private fun fill(): Boolean {
        pos = 0
        len = input.read(buf, 0, buf.size)
        if (len <= 0) {
            len = 0
            return false
        }
        return true
    }

    private fun next(): Int {
        if (pos == len && !fill()) return -1
        return buf[pos++].code
    }

    /** Avança até depois do próximo '<', a juntar o texto que está antes se for para guardar; false no fim. */
    private fun toNextTag(): Boolean {
        while (true) {
            if (pos == len && !fill()) return false
            var i = pos
            while (i < len && buf[i] != '<') i++
            if (capturing != null && i > pos) {
                checkSize(text.length + (i - pos) - 1)
                text.append(buf, pos, i - pos)
            }
            if (i < len) {
                pos = i + 1
                return true
            }
            pos = len
        }
    }

    /** Lê uma etiqueta depois de '<'. Devolve false para comentários, `<?xml ?>`, `<!DOCTYPE>` e CDATA. */
    private fun readTag(): Boolean {
        var n = 0
        var quote = 0
        while (true) {
            val c = next()
            if (c == -1) return false
            if (quote != 0) {
                if (c == quote) quote = 0
            } else if (c == '"'.code || c == '\''.code) {
                // Aspas só contam dentro de etiquetas normais (não em <!DOCTYPE …> nem <!-- … -->).
                if (n > 0 && tag[0] != '!') quote = c
            } else if (c == '>'.code) {
                break
            }
            checkSize(n)
            if (n == tag.size) tag = tag.copyOf(n * 2)
            tag[n++] = c.toChar()
            if (n == 3 && starts("!--")) {
                skipUntil("-->", keep = false)
                return false
            }
            if (n == 8 && starts("![CDATA[")) {
                // O texto do CDATA conta como texto do elemento, sem entidades (fora de um elemento, nem se guarda).
                skipUntil("]]>", keep = capturing != null)
                return false
            }
        }
        if (n == 0 || tag[0] == '?' || tag[0] == '!') return false
        tagLen = n
        closing = tag[0] == '/'
        selfClosing = tag[n - 1] == '/'
        var from = if (closing) 1 else 0
        var to = if (selfClosing) n - 1 else n
        while (from < to && tag[from].isWhitespace()) from++
        while (to > from && tag[to - 1].isWhitespace()) to--
        bodyEnd = maxOf(from, to)
        nameEnd = from
        while (nameEnd < bodyEnd && !tag[nameEnd].isWhitespace()) nameEnd++
        name = nameAt(from, nameEnd)
        return true
    }

    private fun starts(s: String): Boolean = s.indices.all { tag[it] == s[it] }

    private fun nameAt(from: Int, to: Int): Name {
        for (n in NAMES) if (same(from, to, n.text)) return n
        return Name.OTHER
    }

    private fun same(from: Int, to: Int, s: String): Boolean {
        if (to - from != s.length) return false
        for (i in s.indices) if (tag[from + i] != s[i]) return false
        return true
    }

    private var valueFrom = 0
    private var valueTo = 0

    /** Procura `wanted="…"` na etiqueta (o último, se vier repetido): fica entre [valueFrom] e [valueTo]. */
    private fun find(wanted: String): Boolean {
        var found = false
        var i = nameEnd
        while (i < bodyEnd) {
            val from = i
            while (i < bodyEnd && isNameChar(tag[i])) i++
            if (i == from) {
                i++
                continue
            }
            val to = i
            var j = i
            while (j < bodyEnd && tag[j].isWhitespace()) j++
            if (j >= bodyEnd || tag[j] != '=') continue
            j++
            while (j < bodyEnd && tag[j].isWhitespace()) j++
            if (j >= bodyEnd || (tag[j] != '"' && tag[j] != '\'')) continue
            val quote = tag[j++]
            val start = j
            while (j < bodyEnd && tag[j] != quote) j++
            if (j >= bodyEnd) break
            if (same(from, to, wanted)) {
                valueFrom = start
                valueTo = j
                found = true
            }
            i = j + 1
        }
        return found
    }

    private fun isNameChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == ':' || c == '.' || c == '-'

    private fun attribute(wanted: String): String? = if (find(wanted)) decode(String(tag, valueFrom, valueTo - valueFrom)) else null

    /** O `channel` do programa, sem fazer outro texto igual ao do programa anterior. */
    private fun channelAttribute(): String? {
        if (!find("channel")) return null
        if (!same(valueFrom, valueTo, lastChannel)) lastChannel = decode(String(tag, valueFrom, valueTo - valueFrom)).trim()
        return lastChannel
    }

    /** Avança até [end]; com [keep], o que ficar antes junta-se ao texto do elemento. */
    private fun skipUntil(end: String, keep: Boolean) {
        // Quantas letras de [end] já se leram seguidas (o "]" e o "-" repetem-se: "]]]>" também acaba).
        var matched = 0
        while (true) {
            val c = next()
            if (c == -1) return
            val ch = c.toChar()
            if (ch == end[matched]) {
                if (++matched == end.length) return
                continue
            }
            val again = matched == 2 && ch == end[0]
            if (keep) {
                // O que parecia o fim e não era é texto (e o "&" do CDATA não é uma entidade).
                repeat(if (again) 1 else matched) { text.append(end[it]) }
                if (!again) if (ch == '&') text.append("&amp;") else text.append(ch)
                checkSize(text.length)
            }
            matched = if (again) 2 else 0
        }
    }

    companion object {
        private val NAMES = Name.entries.filter { it != Name.OTHER }
        private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos);""")

        fun decode(s: String): String = if ('&' !in s) s else ENTITY.replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                else -> runCatching {
                    val code = if (e.startsWith("#x")) e.drop(2).toInt(16) else e.drop(1).toInt()
                    String(Character.toChars(code))
                }.getOrDefault("")
            }
        }

        /**
         * "20261019120000 +0100" → epoch ms (sem fuso, assume-se UTC). Feito à mão porque um guia tem
         * centenas de milhares de datas e o SimpleDateFormat é lento demais para isso.
         */
        fun parseTime(s: String): Long? {
            val t = s.trim()
            if (t.length < 12) return null
            fun num(from: Int, len: Int): Int? {
                var v = 0
                for (i in from until from + len) {
                    val d = t.getOrNull(i)?.minus('0') ?: return null
                    if (d !in 0..9) return null
                    v = v * 10 + d
                }
                return v
            }
            val year = num(0, 4) ?: return null
            val month = num(4, 2)?.takeIf { it in 1..12 } ?: return null
            val day = num(6, 2)?.takeIf { it in 1..31 } ?: return null
            val hour = num(8, 2)?.takeIf { it in 0..23 } ?: return null
            val minute = num(10, 2)?.takeIf { it in 0..59 } ?: return null
            val second = if (t.length >= 14) num(12, 2) ?: 0 else 0

            var offsetMin = 0
            val zone = t.substring(minOf(14, t.length)).trim()
            if (zone.length >= 5 && (zone[0] == '+' || zone[0] == '-')) {
                val hh = zone.substring(1, 3).toIntOrNull() ?: return null
                val mm = zone.substring(3, 5).toIntOrNull() ?: return null
                offsetMin = (hh * 60 + mm) * if (zone[0] == '-') -1 else 1
            }
            val days = daysFromCivil(year, month, day)
            return ((days * 86400L + hour * 3600L + minute * 60L + second) - offsetMin * 60L) * 1000L
        }

        /** Dias desde 1970-01-01 (algoritmo de Howard Hinnant). */
        private fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
            val y = if (m <= 2) y0 - 1 else y0
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097L + doe - 719468L
        }
    }
}
