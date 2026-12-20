package cc.slokker.itv.media

/**
 * As configurações dos codecs como vêm nos MP4, nos FLV e no RTSP (`avcC`, `hvcC`, AudioSpecificConfig), e a passagem
 * das amostras deles para a forma do TS (Annex B, ADTS), que é a que o resto do motor lê.
 */
internal object CodecData {
    val START = byteArrayOf(0, 0, 0, 1)

    /** O tamanho dos comprimentos dos NAL e os conjuntos de parâmetros em Annex B. */
    class Nals(val lengthSize: Int, val sets: ByteArray)

    /** `AVCDecoderConfigurationRecord`, ou null se não se perceber. */
    fun avcC(d: ByteArray): Nals? {
        if (d.size < 7) return null
        val sets = ArrayList<ByteArray>()
        var i = 5
        for (round in 0 until 2) {
            if (i >= d.size) break
            val count = if (round == 0) u8(d, i) and 0x1F else u8(d, i)
            i++
            repeat(count) {
                if (i + 2 > d.size) return null
                val len = u16(d, i)
                i += 2
                if (i + len > d.size) return null
                sets += START + d.copyOfRange(i, i + len)
                i += len
            }
        }
        return Nals((u8(d, 4) and 3) + 1, join(sets))
    }

    /** `HEVCDecoderConfigurationRecord`, ou null se não se perceber. */
    fun hvcC(d: ByteArray): Nals? {
        if (d.size < 23) return null
        val sets = ArrayList<ByteArray>()
        var i = 23
        repeat(u8(d, 22)) {
            if (i + 3 > d.size) return null
            val count = u16(d, i + 1)
            i += 3
            repeat(count) {
                if (i + 2 > d.size) return null
                val len = u16(d, i)
                i += 2
                if (i + len > d.size) return null
                sets += START + d.copyOfRange(i, i + len)
                i += len
            }
        }
        return Nals((u8(d, 21) and 3) + 1, join(sets))
    }

    /** [from, to) de [d], com os NAL em comprimentos de [lengthSize] bytes, em Annex B atrás de [prefix]; null se vier estragado. */
    fun annexB(d: ByteArray, from: Int, to: Int, lengthSize: Int, prefix: ByteArray): ByteArray? {
        val nals = ArrayList<IntArray>()
        var size = prefix.size
        var i = from
        while (i + lengthSize <= to) {
            var len = 0L
            for (k in 0 until lengthSize) len = (len shl 8) or u8(d, i + k).toLong()
            i += lengthSize
            if (i + len > to) return null
            if (len > 0) {
                nals += intArrayOf(i, len.toInt())
                size += 4 + len.toInt()
            }
            i += len.toInt()
        }
        val out = ByteArray(size)
        prefix.copyInto(out)
        var o = prefix.size
        for ((at, len) in nals.map { it[0] to it[1] }) {
            START.copyInto(out, o)
            d.copyInto(out, o + 4, at, at + len)
            o += 4 + len
        }
        return out
    }

    /** Um bloco AAC cru com o cabeçalho ADTS de [config] (perfil, índice da frequência, canais) à frente. */
    fun adts(config: IntArray, d: ByteArray, from: Int, size: Int): ByteArray {
        val total = size + 7
        val out = ByteArray(total)
        out[0] = 0xFF.toByte()
        out[1] = 0xF1.toByte()
        out[2] = ((config[0] shl 6) or (config[1] shl 2) or (config[2] shr 2)).toByte()
        out[3] = (((config[2] and 3) shl 6) or (total shr 11)).toByte()
        out[4] = (total shr 3).toByte()
        out[5] = (((total and 7) shl 5) or 0x1F).toByte()
        out[6] = 0xFC.toByte()
        d.copyInto(out, 7, from, from + size)
        return out
    }

    fun join(parts: List<ByteArray>): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) {
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }

    fun u8(d: ByteArray, at: Int): Int = d[at].toInt() and 0xFF
    fun u16(d: ByteArray, at: Int): Int = (u8(d, at) shl 8) or u8(d, at + 1)
    fun u24(d: ByteArray, at: Int): Int = (u8(d, at) shl 16) or u16(d, at + 1)
    fun u32(d: ByteArray, at: Int): Long = (u16(d, at).toLong() shl 16) or u16(d, at + 2).toLong()

    /** [hex] (sem espaços) em bytes, ou null. */
    fun hex(hex: String): ByteArray? {
        val t = hex.trim()
        if (t.length % 2 != 0) return null
        return ByteArray(t.length / 2) { (t.substring(2 * it, 2 * it + 2).toIntOrNull(16) ?: return null).toByte() }
    }
}
