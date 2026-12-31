package cc.slokker.itv.data

/**
 * Uma lista JSON de objetos lida aos poucos (as listas Xtream e Stalker têm dezenas de milhar de canais): de cada
 * objeto só ficam as [keys] pedidas, como texto (os servidores misturam `1` e `"1"`). Os valores dentro de outros
 * objetos ou listas saltam-se, menos os pedidos como `cmds.0.url` (o `url` do primeiro objeto de `cmds`). Um elemento
 * que não é um objeto conta como um objeto vazio (fica na posição, para os uid não mudarem).
 * [input] enche o buffer e devolve quantos caracteres pôs, ou -1 no fim.
 */
class JsonRows(private val input: (CharArray) -> Int, private val keys: Set<String>) {
    private val buf = CharArray(16 * 1024)
    private var len = 0
    private var pos = 0

    /** Os campos pedidos no primeiro objeto de uma lista: o nome da lista → o campo e o nome com que sai. */
    private val firsts = keys.filter { FIRST in it }.associate { it.substringBefore(FIRST) to (it.substringAfter(FIRST) to it) }

    /** As linhas da lista; null quando o servidor não tem nada (`null`, `{}` ou `[]`). Outra coisa dá [BadJson]. */
    fun read(): List<Map<String, String>>? {
        val rows = ArrayList<Map<String, String>>()
        each { rows += it }
        return rows.ifEmpty { null }
    }

    /** O mesmo que [read], mas entrega cada linha a [use] assim que a lê, sem as juntar: nas listas grandes eram dezenas de MB. */
    fun each(use: (Map<String, String>) -> Unit) {
        skipMark()
        when (skipSpace()) {
            'n'.code -> {
                literal()
                return
            }
            '{'.code -> {
                pos++
                if (skipSpace() != '}'.code) throw BadJson()
                return
            }
            '['.code -> rows(use)
            else -> throw BadJson()
        }
    }

    /**
     * A resposta de um portal Stalker (`{"js": …}`): entrega a [use] as linhas da lista, que vem em `js` ou em `js.data`.
     * Devolve os [fields] simples do `js` (quantas linhas há ao todo, por página), ou null se a resposta não tem `js`.
     */
    fun eachInJs(fields: Set<String>, use: (Map<String, String>) -> Unit): Map<String, String>? {
        skipMark()
        if (skipSpace() != '{'.code) throw BadJson()
        var found: Map<String, String>? = null
        members { key, first ->
            if (key != "js") return@members skipValue()
            val out = HashMap<String, String>()
            when (first) {
                '['.code -> rows(use)
                '{'.code -> members { k, c ->
                    when {
                        k == "data" && c == '['.code -> rows(use)
                        k in fields && simple(c) -> value(c)?.let { out[k] = it }
                        else -> skipValue()
                    }
                }
                else -> skipValue()
            }
            found = out
        }
        return found
    }

    private fun skipMark() {
        if (peek() == 0xFEFF) pos++
    }

    /** Os objetos da lista que começa no cursor, um a um. */
    private fun rows(use: (Map<String, String>) -> Unit) {
        pos++
        while (true) {
            when (skipSpace()) {
                ']'.code -> {
                    pos++
                    break
                }
                '{'.code -> use(row(keys))
                else -> {
                    skipValue()
                    use(emptyMap())
                }
            }
            when (next()) {
                ','.code -> continue
                ']'.code -> break
                else -> throw BadJson()
            }
        }
    }

    private fun row(keys: Set<String>): Map<String, String> {
        val out = HashMap<String, String>()
        members { key, c ->
            when {
                key in keys && simple(c) -> value(c)?.let { out[key] = it }
                c == '['.code && key in firsts -> {
                    val (inner, name) = firsts.getValue(key)
                    first(inner)?.let { out[name] = it }
                }
                else -> skipValue()
            }
        }
        skipSpace()
        return out
    }

    /** O campo [key] do primeiro objeto da lista que começa no cursor; o resto da lista salta-se. */
    private fun first(key: String): String? {
        pos++
        var out: String? = null
        var at = 0
        while (true) {
            when (skipSpace()) {
                ']'.code -> {
                    pos++
                    break
                }
                '{'.code -> if (at == 0) out = row(setOf(key))[key] else skipValue()
                else -> skipValue()
            }
            at++
            when (skipSpaceNext()) {
                ','.code -> continue
                ']'.code -> break
                else -> throw BadJson()
            }
        }
        return out
    }

    /** Os campos do objeto que começa no cursor: [read] recebe o nome e o primeiro carácter do valor, e lê-o (ou salta-o). */
    private inline fun members(read: (String, Int) -> Unit) {
        pos++
        if (skipSpace() == '}'.code) {
            pos++
            return
        }
        while (true) {
            if (skipSpace() != '"'.code) throw BadJson()
            val key = string(build = true)!!
            if (skipSpace() != ':'.code) throw BadJson()
            pos++
            read(key, skipSpace())
            when (skipSpaceNext()) {
                ','.code -> continue
                '}'.code -> break
                else -> throw BadJson()
            }
        }
    }

    private fun simple(c: Int) = c != '{'.code && c != '['.code

    /** O valor simples que começa em [c], como texto; null para null. */
    private fun value(c: Int): String? = if (c == '"'.code) string(build = true) else literal().takeIf { it != "null" }

    private fun skipValue() {
        when (skipSpace()) {
            '"'.code -> string(build = false)
            '{'.code, '['.code -> {
                var depth = 0
                while (true) {
                    when (peek()) {
                        -1 -> throw BadJson()
                        '"'.code -> string(build = false)
                        '{'.code, '['.code -> { depth++; pos++ }
                        '}'.code, ']'.code -> {
                            depth--
                            pos++
                            if (depth == 0) break
                        }
                        else -> pos++
                    }
                }
            }
            else -> literal()
        }
        skipSpace()
    }

    /** Um texto entre aspas (o cursor está nas aspas); com [build], o texto já sem os escapes. */
    private fun string(build: Boolean): String? {
        pos++
        // Quase todos estão inteiros no buffer e sem escapes: leem-se de uma vez (um portal grande traz milhões deles).
        var end = pos
        while (end < len && buf[end] != '"' && buf[end] != '\\') end++
        if (end < len && buf[end] == '"') {
            val text = if (build) buf.concatToString(pos, end) else null
            pos = end + 1
            return text
        }
        val out = if (build) StringBuilder() else null
        while (true) {
            val c = next()
            when (c) {
                -1 -> throw BadJson()
                '"'.code -> return out?.toString()
                '\\'.code -> {
                    val e = next()
                    val char = when (e) {
                        '"'.code, '\\'.code, '/'.code, '\''.code -> e.toChar()
                        'b'.code -> '\b'
                        'f'.code -> '\u000C'
                        'n'.code -> '\n'
                        'r'.code -> '\r'
                        't'.code -> '\t'
                        'u'.code -> {
                            var v = 0
                            repeat(4) {
                                val h = next()
                                v = v * 16 + when (h) {
                                    in '0'.code..'9'.code -> h - '0'.code
                                    in 'a'.code..'f'.code -> h - 'a'.code + 10
                                    in 'A'.code..'F'.code -> h - 'A'.code + 10
                                    else -> throw BadJson()
                                }
                            }
                            v.toChar()
                        }
                        else -> throw BadJson()
                    }
                    out?.append(char)
                }
                else -> out?.append(c.toChar())
            }
        }
    }

    /** Um número, true, false ou null, tal como vem. */
    private fun literal(): String {
        val out = StringBuilder()
        while (true) {
            val c = peek()
            if (c == -1 || c == ','.code || c == '}'.code || c == ']'.code || isSpace(c)) break
            out.append(c.toChar())
            pos++
        }
        if (out.isEmpty()) throw BadJson()
        return out.toString()
    }

    private fun peek(): Int {
        if (pos == len) {
            len = input(buf)
            pos = 0
            if (len <= 0) {
                len = 0
                return -1
            }
        }
        return buf[pos].code
    }

    private fun next(): Int = peek().also { if (it >= 0) pos++ }

    private fun skipSpace(): Int {
        while (true) {
            val c = peek()
            if (!isSpace(c)) return c
            pos++
        }
    }

    private fun skipSpaceNext(): Int {
        skipSpace()
        return next()
    }

    private fun isSpace(c: Int) = c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code

    companion object {
        private const val FIRST = ".0."

        /** Lê de um texto que já está todo em memória. */
        fun of(text: String, keys: Set<String>): JsonRows {
            var at = 0
            return JsonRows({ buf ->
                if (at >= text.length) {
                    -1
                } else {
                    val n = minOf(buf.size, text.length - at)
                    for (i in 0 until n) buf[i] = text[at + i]
                    at += n
                    n
                }
            }, keys)
        }
    }
}

/** Uma resposta que não é JSON (ou não é o JSON esperado). */
class BadJson : IllegalArgumentException("Bad JSON")
