package cc.slokker.itv.media.net

import cc.slokker.itv.media.CodecData

/** Os valores AMF0 dos comandos do RTMP: Double, Boolean, String, null e Map (um objeto ou uma lista com nomes). */
internal object Amf0 {
    class Writer {
        private val parts = ArrayList<ByteArray>()

        fun value(v: Any?): Writer {
            when (v) {
                null -> parts += byteArrayOf(5)
                is Boolean -> parts += byteArrayOf(1, if (v) 1 else 0)
                is Number -> {
                    val bits = v.toDouble().toRawBits()
                    parts += ByteArray(9) { if (it == 0) 0 else (bits ushr (64 - 8 * it)).toByte() }
                }
                is String -> {
                    parts += byteArrayOf(2)
                    name(v)
                }
                is Map<*, *> -> {
                    parts += byteArrayOf(3)
                    for ((k, x) in v) {
                        name(k.toString())
                        value(x)
                    }
                    parts += byteArrayOf(0, 0, 9)
                }
            }
            return this
        }

        private fun name(s: String) {
            val b = s.encodeToByteArray()
            parts += byteArrayOf((b.size shr 8).toByte(), b.size.toByte())
            parts += b
        }

        fun bytes(): ByteArray = CodecData.join(parts)
    }

    /** Os valores seguidos de [d] a partir de [from] (pára no primeiro que não perceber). */
    fun read(d: ByteArray, from: Int): List<Any?> {
        val r = Reader(d, from)
        val out = ArrayList<Any?>()
        runCatching { while (r.at < d.size) out += r.value() }
        return out
    }

    private class Reader(val d: ByteArray, var at: Int) {
        fun value(depth: Int = 0): Any? {
            if (depth > 16) error("too deep")
            return when (val type = d[at++].toInt()) {
                0 -> {
                    var bits = 0L
                    repeat(8) { bits = (bits shl 8) or (d[at++].toLong() and 0xFF) }
                    Double.fromBits(bits)
                }
                1 -> d[at++].toInt() != 0
                2 -> name()
                3 -> members(depth)
                5, 6 -> null
                8 -> {
                    at += 4
                    members(depth)
                }
                10 -> {
                    val n = CodecData.u32(d, at).toInt()
                    at += 4
                    val list = ArrayList<Any?>()
                    repeat(n) { list += value(depth + 1) }
                    list
                }
                11 -> {
                    at += 10
                    null
                }
                12 -> {
                    val n = CodecData.u32(d, at).toInt()
                    at += 4
                    d.decodeToString(at, at + n).also { at += n }
                }
                else -> error("AMF0 type $type")
            }
        }

        private fun name(): String {
            val n = CodecData.u16(d, at)
            at += 2
            return d.decodeToString(at, at + n).also { at += n }
        }

        private fun members(depth: Int): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            while (true) {
                val key = name()
                if (key.isEmpty() && d[at].toInt() == 9) {
                    at++
                    return out
                }
                out[key] = value(depth + 1)
            }
        }
    }
}
