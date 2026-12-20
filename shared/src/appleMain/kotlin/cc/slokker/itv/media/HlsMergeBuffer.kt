package cc.slokker.itv.media

import platform.Foundation.NSData

/**
 * O [HlsMerger] para o Swift: entram os segmentos do vídeo e do áudio à parte, sai o TS que os dois já juntaram (às
 * vezes nada, à espera do outro lado), numa chamada só pela ponte.
 */
class HlsMergeBuffer(audioInVideo: Boolean) {
    private var out = ByteArray(256 * 1024)
    private var size = 0
    private val merger = HlsMerger(audioInVideo) { b ->
        if (size + b.size > out.size) out = out.copyOf(maxOf(out.size * 2, size + b.size))
        b.copyInto(out, size)
        size += b.size
    }

    /** Porque é que um dos lados não se toca (um fMP4 cifrado…), ou null. */
    val unsupported: String? get() = merger.unsupported

    /** Um formato que não passa para o TS: cada lado vai à parte (ver [HlsMerger.foreign]). */
    val foreign: String? get() = merger.foreign

    fun video(data: NSData): NSData {
        merger.video(AppleMedia.bytes(data))
        return take()
    }

    /** O que a playlist diz da faixa de áudio [lane] (papel, canais, nome); vai no PMT. Antes do primeiro [audio] dela. */
    fun describeAudio(lane: Int, role: Int, channels: Int, name: String?) = merger.describeAudio(lane, role, channels, name)

    /** Um segmento da faixa de áudio [lane] (0 = a principal), com a [language] da playlist (ISO 639-2) ou null. */
    fun audio(data: NSData, lane: Int, language: String?): NSData {
        merger.audio(AppleMedia.bytes(data), lane, language)
        return take()
    }

    /** Um segmento .vtt da faixa de legendas [lane], com a [language] da playlist (ISO 639-2) ou null. */
    fun subtitles(data: NSData, lane: Int, language: String?): NSData {
        merger.subtitles(AppleMedia.bytes(data), lane, language)
        return take()
    }

    fun finish(): NSData {
        merger.flush()
        return take()
    }

    private fun take(): NSData {
        val result = AppleMedia.data(out.copyOf(size))
        size = 0
        return result
    }
}
