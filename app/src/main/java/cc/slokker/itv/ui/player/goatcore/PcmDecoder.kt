@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi

/** Um descodificador de som da app: blocos para dentro, PCM de 16 bits para fora. */
interface SoundDecoder {
    val sampleRate: Int
    val channels: Int

    /** Põe [data] a descodificar; false se ainda não há onde (tirar o que já saiu e tentar outra vez). */
    fun queue(data: ByteArray, ptsUs: Long): Boolean

    /** O próximo PCM já descodificado, com o tempo dele, ou null. */
    fun take(): Pair<ByteArray, Long>?
    fun release()
}

/** O som que já vem sem compressão (WAV, AVI, Matroska, Blu-ray), em [encoding] (C.ENCODING_PCM_…): só passa a 16 bits. */
class PcmDecoder(override val sampleRate: Int, override val channels: Int, private val encoding: Int) : SoundDecoder {
    private val ready = ArrayDeque<Pair<ByteArray, Long>>()

    override fun queue(data: ByteArray, ptsUs: Long): Boolean {
        if (ready.size >= 4) return false
        ready.addLast(to16(data, encoding) to ptsUs)
        return true
    }

    override fun take(): Pair<ByteArray, Long>? = ready.removeFirstOrNull()

    override fun release() = ready.clear()

    companion object {
        fun supports(encoding: Int): Boolean = encoding in setOf(
            C.ENCODING_PCM_8BIT, C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT,
        )

        /** [data] em 16 bits, o byte baixo primeiro: dos formatos maiores ficam os dois bytes altos. */
        fun to16(data: ByteArray, encoding: Int): ByteArray {
            if (encoding == C.ENCODING_PCM_16BIT) return data
            // Os bytes de cada amostra, e onde estão o alto e o seguinte.
            val (size, high, low) = when (encoding) {
                C.ENCODING_PCM_8BIT -> Triple(1, 0, -1)
                C.ENCODING_PCM_16BIT_BIG_ENDIAN -> Triple(2, 0, 1)
                C.ENCODING_PCM_24BIT -> Triple(3, 2, 1)
                C.ENCODING_PCM_24BIT_BIG_ENDIAN -> Triple(3, 0, 1)
                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> Triple(4, 3, 2)
                else -> Triple(4, 0, 1)
            }
            val count = data.size / size
            val out = ByteArray(count * 2)
            for (i in 0 until count) {
                val at = i * size
                if (encoding == C.ENCODING_PCM_FLOAT) {
                    val bits = (data[at].toInt() and 0xFF) or ((data[at + 1].toInt() and 0xFF) shl 8) or
                        ((data[at + 2].toInt() and 0xFF) shl 16) or (data[at + 3].toInt() shl 24)
                    val f = Float.fromBits(bits)
                    val v = if (f.isNaN()) 0 else (f * 32767f).coerceIn(-32768f, 32767f).toInt()
                    out[i * 2] = v.toByte()
                    out[i * 2 + 1] = (v shr 8).toByte()
                } else {
                    // Os 8 bits vêm sem sinal (128 = silêncio).
                    out[i * 2] = if (low >= 0) data[at + low] else 0
                    out[i * 2 + 1] = if (low >= 0) data[at + high] else (data[at].toInt() xor 0x80).toByte()
                }
            }
            return out
        }
    }
}
