package cc.slokker.itv.data

/**
 * O texto de bytes UTF-8 que chegam aos poucos: [more] enche o buffer e devolve quantos bytes pôs, ou -1 no fim. Um
 * carácter pode vir partido entre dois bocados. O que não é UTF-8 sai como U+FFFD.
 */
class Utf8Chars(private val more: (ByteArray) -> Int) {
    private val bytes = ByteArray(16 * 1024)
    private var len = 0
    private var pos = 0

    /** Enche [out] e devolve quantos caracteres pôs, ou -1 no fim. */
    fun read(out: CharArray): Int {
        var n = 0
        // (Um carácter fora do plano básico ocupa dois lugares.)
        while (n < out.size - 1) {
            // O que já chegou entrega-se antes de pedir mais.
            if (pos == len && n > 0) break
            val b = next()
            if (b < 0) break
            if (b < 0x80) {
                out[n++] = b.toChar()
                continue
            }
            val code = rest(b)
            if (code >= 0x10000) {
                out[n++] = (0xD800 + ((code - 0x10000) shr 10)).toChar()
                out[n++] = (0xDC00 + ((code - 0x10000) and 0x3FF)).toChar()
            } else {
                out[n++] = code.toChar()
            }
        }
        return if (n == 0) -1 else n
    }

    /** O carácter que começa no byte [first], já lido. */
    private fun rest(first: Int): Int {
        val more = when (first) {
            in 0xC2..0xDF -> 1
            in 0xE0..0xEF -> 2
            in 0xF0..0xF4 -> 3
            else -> return BAD
        }
        var code = first and (0x3F shr more)
        repeat(more) {
            val b = peek()
            // Um byte que não continua este carácter começa o seguinte.
            if (b < 0 || b and 0xC0 != 0x80) return BAD
            pos++
            code = (code shl 6) or (b and 0x3F)
        }
        val least = if (more == 1) 0x80 else if (more == 2) 0x800 else 0x10000
        return if (code < least || code in 0xD800..0xDFFF || code > 0x10FFFF) BAD else code
    }

    private fun peek(): Int {
        if (pos == len) {
            len = more(bytes).coerceAtLeast(0)
            pos = 0
            if (len == 0) return -1
        }
        return bytes[pos].toInt() and 0xFF
    }

    private fun next(): Int = peek().also { if (it >= 0) pos++ }

    private companion object {
        const val BAD = 0xFFFD
    }
}
