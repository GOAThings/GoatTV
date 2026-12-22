package cc.slokker.itv.data

/**
 * SHA-1 em Kotlin comum (as chaves dos canais sem tvg-id e o hash do índice): o mesmo resultado nas duas plataformas.
 * As contas não criam objetos: numa lista de dezenas de milhares de canais eram milhões deles por cada hash, e o GC
 * parava a imagem no arranque.
 */
class Sha1 {
    private val h = intArrayOf(0x67452301, 0xEFCDAB89.toInt(), 0x98BADCFE.toInt(), 0x10325476, 0xC3D2E1F0.toInt())
    private val w = IntArray(80)
    private val block = ByteArray(64)
    private var filled = 0
    private var total = 0L

    fun add(byte: Int) {
        block[filled++] = byte.toByte()
        total++
        if (filled == 64) {
            mix()
            filled = 0
        }
    }

    fun add(bytes: ByteArray) {
        for (b in bytes) add(b.toInt())
    }

    /** [text] em UTF-8, sem o passar primeiro para bytes (metade solta de um par conta como "?"). */
    fun add(text: String) {
        var i = 0
        while (i < text.length) {
            val c = text[i++].code
            when {
                c < 0x80 -> add(c)
                c < 0x800 -> {
                    add(0xC0 or (c shr 6))
                    add(0x80 or (c and 0x3F))
                }
                c !in 0xD800..0xDFFF -> {
                    add(0xE0 or (c shr 12))
                    add(0x80 or (c shr 6 and 0x3F))
                    add(0x80 or (c and 0x3F))
                }
                c < 0xDC00 && i < text.length && text[i].code in 0xDC00..0xDFFF -> {
                    val p = 0x10000 + ((c - 0xD800) shl 10) + (text[i++].code - 0xDC00)
                    add(0xF0 or (p shr 18))
                    add(0x80 or (p shr 12 and 0x3F))
                    add(0x80 or (p shr 6 and 0x3F))
                    add(0x80 or (p and 0x3F))
                }
                else -> add('?'.code)
            }
        }
    }

    /** O resultado; depois disto não se junta mais nada. */
    fun finish(): ByteArray {
        val bits = total * 8
        // O bit 1, zeros até faltarem 8 bytes para um múltiplo de 64, e o tamanho em bits.
        add(0x80)
        while (filled != 56) add(0)
        for (i in 7 downTo 0) add((bits ushr (8 * i)).toInt() and 0xFF)
        val out = ByteArray(20)
        for (i in 0 until 5) for (j in 0 until 4) out[i * 4 + j] = (h[i] ushr (24 - 8 * j)).toByte()
        return out
    }

    private fun mix() {
        for (i in 0 until 16) {
            val o = i * 4
            w[i] = ((block[o].toInt() and 0xFF) shl 24) or ((block[o + 1].toInt() and 0xFF) shl 16) or
                ((block[o + 2].toInt() and 0xFF) shl 8) or (block[o + 3].toInt() and 0xFF)
        }
        for (i in 16 until 80) w[i] = (w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]).rotateLeft(1)
        var a = h[0]
        var b = h[1]
        var c = h[2]
        var d = h[3]
        var e = h[4]
        for (i in 0 until 80) {
            val f = when {
                i < 20 -> ((b and c) or (b.inv() and d)) + 0x5A827999
                i < 40 -> (b xor c xor d) + 0x6ED9EBA1
                i < 60 -> ((b and c) or (b and d) or (c and d)) + 0x8F1BBCDC.toInt()
                else -> (b xor c xor d) + 0xCA62C1D6.toInt()
            }
            val t = a.rotateLeft(5) + f + e + w[i]
            e = d
            d = c
            c = b.rotateLeft(30)
            b = a
            a = t
        }
        h[0] += a
        h[1] += b
        h[2] += c
        h[3] += d
        h[4] += e
    }

    companion object {
        fun digest(input: ByteArray): ByteArray = Sha1().apply { add(input) }.finish()

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }
}
