@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractorInput
import androidx.media3.extractor.MpegAudioUtil
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.ts.PsExtractor

/**
 * O MPEG-PS a meio: o leitor de som MPEG do Media3 (MpegAudioReader, 1.11.1) que tome por cabeçalho uns bytes do meio de
 * uma trama passa a procurar o seguinte só de 4 em 4 bytes, e pode nunca mais o achar (imagem sem som depois de um salto).
 * Aqui apaga-se, depois de cada salto, o que vem antes da primeira trama inteira de cada faixa: ele acerta logo nela.
 */
class PsAudioStartExtractors(private val inner: ExtractorsFactory) : ExtractorsFactory by inner {
    override fun createExtractors(): Array<Extractor> = wrap(inner.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        wrap(inner.createExtractors(uri, responseHeaders))

    private fun wrap(all: Array<Extractor>): Array<Extractor> =
        Array(all.size) { i -> all[i].let { if (it.underlyingImplementation is PsExtractor) AlignedPs(it) else it } }

    private class AlignedPs(private val inner: Extractor) : Extractor by inner {
        private val start = PsAudioStart()

        override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation

        override fun seek(position: Long, timeUs: Long) {
            start.reset()
            inner.seek(position, timeUs)
        }

        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = inner.read(
            object : ForwardingExtractorInput(input) {
                override fun readFully(target: ByteArray, offset: Int, length: Int) {
                    super.readFully(target, offset, length)
                    start.packet(target, offset, length)
                }
            },
            seekPosition,
        )
    }
}

/** Ver [PsAudioStartExtractors]. */
internal class PsAudioStart {
    /** Os pacotes já vistos de cada faixa sem achar a primeira trama; [ALIGNED] = já se achou. */
    private val tries = IntArray(32)

    fun reset() = tries.fill(0)

    /** [data]: um pacote PES inteiro, com o cabeçalho. Só se mexe nos de som MPEG, e só até à primeira trama. */
    fun packet(data: ByteArray, offset: Int, length: Int) {
        if (length < 9 || data[offset].toInt() != 0 || data[offset + 1].toInt() != 0 || data[offset + 2].toInt() != 1) return
        val id = data[offset + 3].toInt() and 0xFF
        if (id and 0xE0 != 0xC0) return
        val track = id and 0x1F
        if (tries[track] == ALIGNED) return
        val from = offset + 9 + (data[offset + 8].toInt() and 0xFF)
        val end = offset + length
        if (from >= end) return
        val frame = firstFrame(data, from, end)
        when {
            frame >= 0 -> {
                data.fill(0, from, frame)
                tries[track] = ALIGNED
            }
            // Tramas que nunca cabem duas num pacote: fica como vinha.
            ++tries[track] >= MAX_TRIES -> tries[track] = ALIGNED
            else -> data.fill(0, from, end)
        }
    }

    /** A primeira trama com outra do mesmo som logo a seguir, ou -1. */
    private fun firstFrame(data: ByteArray, from: Int, end: Int): Int {
        val a = MpegAudioUtil.Header()
        val b = MpegAudioUtil.Header()
        for (i in from until end - 3) {
            if (data[i].toInt() != -1 || !a.setForHeaderData(int(data, i))) continue
            val next = i + a.frameSize
            if (next + 4 <= end && b.setForHeaderData(int(data, next)) && b.sampleRate == a.sampleRate && b.mimeType == a.mimeType) return i
        }
        return -1
    }

    private fun int(d: ByteArray, i: Int): Int =
        (d[i].toInt() shl 24) or ((d[i + 1].toInt() and 0xFF) shl 16) or ((d[i + 2].toInt() and 0xFF) shl 8) or (d[i + 3].toInt() and 0xFF)

    private companion object {
        const val ALIGNED = -1
        const val MAX_TRIES = 16
    }
}
