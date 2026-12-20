package cc.slokker.itv.media

/**
 * O demuxer de um canal, escolhido pelos primeiros bytes: um MP4 fragmentado ([Mp4Demuxer], o fMP4 do HLS), o som
 * solto das rádios ([RawAudioDemuxer]: MP3, AAC, AC-3, ou o áudio empacotado de um HLS só de som), um FLV
 * ([FlvDemuxer], o dos diretos HTTP-FLV e do RTMP) ou, em tudo o resto,
 * um MPEG-TS ([TsDemuxer]). Todos entregam o mesmo ao [listener].
 */
class StreamDemuxer(private val listener: TsListener) {
    private var head = ByteArray(0)
    private var ts: TsDemuxer? = null
    private var mp4: Mp4Demuxer? = null
    private var raw: RawAudioDemuxer? = null
    private var flv: FlvDemuxer? = null

    /** Um contentor que este demuxer não lê (Matroska, AVI…), visto nos primeiros bytes. */
    private var container: String? = null

    /** Porque é que o stream não se toca (um fMP4 cifrado, um MP4 inteiro, Matroska…), ou null. */
    val unsupported: String? get() = container ?: mp4?.unsupported ?: flv?.unsupported

    /** É um MP4 (já se sabe quando houver 8 bytes)? */
    val isMp4: Boolean get() = mp4 != null

    /** É um MPEG-TS? */
    val isTs: Boolean get() = ts != null

    /** Num TS, os pacotes guardados antes do PMT que se leram depois dele (ver [TsDemuxer.replayedPackets]). */
    val replayedPackets: Int get() = ts?.replayedPackets ?: 0

    fun feed(data: ByteArray, off: Int, len: Int) {
        if (container != null) return
        ts?.let { it.feed(data, off, len); return }
        mp4?.let { it.feed(data, off, len); return }
        raw?.let { it.feed(data, off, len); return }
        flv?.let { it.feed(data, off, len); return }
        head += data.copyOfRange(off, off + len)
        if (head.size < 8) return
        // Um TS apanhado a meio de um pacote pode começar por bytes que parecem som solto: antes de o tratar como
        // rádio, espera-se por uns pacotes e vê-se se há o 0x47 de 188 em 188.
        if (!Mp4Demuxer.looksLike(head, head.size) && RawAudioDemuxer.looksLike(head, head.size) && head.size < TS_PROBE_BYTES) return
        decide()
    }

    private fun decide() {
        val bytes = head
        head = ByteArray(0)
        if (bytes.isEmpty()) return
        otherContainer(bytes)?.let {
            container = it
            return
        }
        if (FlvDemuxer.looksLike(bytes, bytes.size)) {
            flv = FlvDemuxer(listener).also { it.feed(bytes, 0, bytes.size) }
        } else if (Mp4Demuxer.looksLike(bytes, bytes.size)) {
            mp4 = Mp4Demuxer(listener).also { it.feed(bytes, 0, bytes.size) }
        } else if (RawAudioDemuxer.looksLike(bytes, bytes.size) && !hasTsSync(bytes)) {
            raw = RawAudioDemuxer(listener).also { it.feed(bytes, 0, bytes.size) }
        } else {
            ts = TsDemuxer(listener).also { it.feed(bytes, 0, bytes.size) }
        }
    }

    /** Matroska/WebM (o EBML), Ogg, FLAC, AVI/WAV, ASF, RealMedia, MPEG-PS e outros: contentores do caminho geral do motor. */
    private fun otherContainer(d: ByteArray): String? = when {
        d.size >= 4 && d[0] == 0x1A.toByte() && d[1] == 0x45.toByte() && d[2] == 0xDF.toByte() && d[3] == 0xA3.toByte() -> "Matroska/WebM"

        starts(d, 0x4F, 0x67, 0x67, 0x53) -> "Ogg"
        starts(d, 0x66, 0x4C, 0x61, 0x43) -> "FLAC"
        starts(d, 0x52, 0x49, 0x46, 0x46) -> "RIFF (AVI/WAV)"
        starts(d, 0x30, 0x26, 0xB2, 0x75) -> "ASF"
        starts(d, 0x2E, 0x52, 0x4D, 0x46) -> "RealMedia"
        starts(d, 0x06, 0x0E, 0x2B, 0x34) -> "MXF"
        starts(d, 0x6E, 0x75, 0x74, 0x2F) -> "NUT"
        starts(d, 0xB7, 0xD8, 0x00, 0x20) -> "WTV"
        starts(d, 0x00, 0x00, 0x01, 0xBA) && !hasTsSync(d) -> "MPEG-PS"
        else -> null
    }

    private fun starts(d: ByteArray, vararg magic: Int): Boolean =
        d.size >= magic.size && magic.indices.all { d[it] == magic[it].toByte() }

    /** Há quatro 0x47 seguidos à distância de um pacote, a começar algures no primeiro: é um TS. */
    private fun hasTsSync(d: ByteArray): Boolean {
        for (i in 0 until TS_PACKET) {
            if (i + TS_PACKET * 3 >= d.size) return false
            if (d[i] == SYNC && d[i + TS_PACKET] == SYNC && d[i + TS_PACKET * 2] == SYNC && d[i + TS_PACKET * 3] == SYNC) return true
        }
        return false
    }

    fun flush() {
        // Um stream mais curto do que a espera pelo TS: decide-se com o que há.
        if (ts == null && mp4 == null && raw == null && flv == null && head.size >= 8) decide()
        flv?.flush()
        ts?.flush()
        mp4?.flush()
        raw?.flush()
    }

    private companion object {
        const val TS_PACKET = 188
        const val SYNC: Byte = 0x47
        /** Quanto se espera para distinguir um TS apanhado a meio de som solto: cinco pacotes. */
        const val TS_PROBE_BYTES = TS_PACKET * 5
    }
}
