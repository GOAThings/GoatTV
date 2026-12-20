package cc.slokker.itv.media

import cc.slokker.itv.media.CodecData.u24
import cc.slokker.itv.media.CodecData.u8

/**
 * Separa as faixas de um FLV (os diretos HTTP-FLV e o que vem por RTMP, ver [RtmpClient]) e entrega-as como o
 * [TsDemuxer] entrega as de um TS. Lê o H.264, o HEVC (o "enhanced RTMP" e o id 12 que os servidores chineses usam),
 * o AAC, o MP3, o AC-3 e o E-AC-3. Os outros (Sorenson, VP6, Nellymoser, AV1…) dão [unsupported].
 *
 * O FLV não anuncia as faixas: sabem-se quando chega a configuração de cada uma. Por isso as primeiras amostras
 * esperam até haver vídeo e som (ou passar [WAIT_MS], ou [WAIT_TAGS]), para o motor não abrir só com metade.
 */
class FlvDemuxer(private val listener: TsListener) {
    private var pending = ByteArray(128 * 1024)
    private var length = 0
    private var headerRead = false
    /** Bytes ainda por saltar (o cabeçalho do ficheiro, o tamanho da etiqueta anterior). */
    private var skip = 0

    private var video: TsTrack? = null
    private var videoSets = ByteArray(0)
    private var nalLength = 4
    private var audio: TsTrack? = null
    private var adts: IntArray? = null

    private var announced: List<TsTrack> = emptyList()
    private var waiting: ArrayList<Pair<TsTrack, TsSample>>? = ArrayList()
    private var firstTime = -1L
    private var tags = 0

    /** Porque é que este stream não se toca, ou null. */
    var unsupported: String? = null
        private set

    fun feed(data: ByteArray, off: Int, len: Int) {
        if (length + len > pending.size) pending = pending.copyOf(maxOf(pending.size * 2, length + len))
        data.copyInto(pending, length, off, off + len)
        length += len
        var at = 0
        if (!headerRead) {
            if (length < 9) return
            headerRead = true
            // O tamanho do cabeçalho (quase sempre 9) e o "tamanho da etiqueta anterior" (4 bytes a zero).
            skip = CodecData.u32(pending, 5).toInt().coerceIn(9, 1024) + 4
        }
        while (true) {
            if (skip > 0) {
                val n = minOf(skip, length - at)
                at += n
                skip -= n
                if (skip > 0) break
            }
            if (length - at < 11) break
            val type = u8(pending, at) and 0x1F
            val size = u24(pending, at + 1)
            if (length - at < 11 + size) break
            val time = u24(pending, at + 4) or (u8(pending, at + 7) shl 24)
            tag(type, time.toLong() and 0xFFFFFFFFL, at + 11, at + 11 + size)
            at += 11 + size
            skip = 4
        }
        if (at > 0) {
            pending.copyInto(pending, 0, at, length)
            length -= at
        }
    }

    /** O stream acabou: o que estava à espera da outra faixa sai já. */
    fun flush() = release()

    private fun tag(type: Int, time: Long, from: Int, to: Int) {
        if (to <= from) return
        when (type) {
            8 -> audio(time, from, to)
            9 -> video(time, from, to)
            else -> return
        }
        if (waiting == null) return
        if (firstTime < 0) firstTime = time
        tags++
        if (video != null && audio != null || time - firstTime > WAIT_MS || tags > WAIT_TAGS) release()
    }

    private fun video(time: Long, from: Int, to: Int) {
        val b = u8(pending, from)
        val key: Boolean
        val packet: Int
        val hevc: Boolean
        var at: Int
        var cts = 0
        if (b and 0x80 != 0) {
            // Enhanced RTMP: o tipo do pacote e o fourcc.
            if (to - from < 5) return
            key = (b shr 4) and 7 == 1
            val p = b and 0xF
            val fourcc = pending.decodeToString(from + 1, from + 5)
            hevc = when (fourcc) {
                "hvc1" -> true
                "avc1" -> false
                else -> return refuse("FLV with $fourcc video")
            }
            at = from + 5
            // 0 a configuração, 1 a imagem com o atraso, 3 a imagem sem ele.
            packet = when (p) { 0 -> 0; 1, 3 -> 1; else -> return }
            if (p == 1) {
                if (to - at < 3) return
                cts = s24(at)
                at += 3
            }
        } else {
            hevc = when (val id = b and 0xF) {
                7 -> false
                12 -> true
                else -> return refuse("FLV with video codec $id")
            }
            // 5: um comando do servidor, sem imagem.
            if (b shr 4 == 5 || to - from < 5) return
            key = b shr 4 == 1
            packet = u8(pending, from + 1)
            cts = s24(from + 2)
            at = from + 5
        }
        if (packet == 0) {
            val record = pending.copyOfRange(at, to)
            val c = (if (hevc) CodecData.hvcC(record) else CodecData.avcC(record)) ?: return
            videoSets = c.sets
            nalLength = c.lengthSize
            val codec = if (hevc) Codec.HEVC else Codec.H264
            if (video?.codec != codec) {
                video = TsTrack(VIDEO_PID, if (hevc) 0x24 else 0x1B, codec, TrackKind.VIDEO, null)
                changed()
            }
            return
        }
        if (packet != 1) return
        val t = video ?: return
        val data = CodecData.annexB(pending, at, to, nalLength, if (key) videoSets else EMPTY) ?: return
        if (data.isEmpty()) return
        send(t, TsSample(ticks(time + cts), ticks(time), data, key, false))
    }

    private fun audio(time: Long, from: Int, to: Int) {
        val b = u8(pending, from)
        when (val format = b shr 4) {
            10 -> {
                if (to - from < 2) return
                if (u8(pending, from + 1) == 0) aacConfig(from + 2, to) else aac(time, from + 2, to)
            }
            2, 14 -> frame(Codec.MPEG_AUDIO, 0x03, time, from + 1, to)
            9 -> {
                // Enhanced RTMP: o tipo do pacote (0 a configuração, 1 os dados) e o fourcc.
                if (to - from < 5) return
                val p = b and 0xF
                when (val fourcc = pending.decodeToString(from + 1, from + 5)) {
                    "mp4a" -> if (p == 0) aacConfig(from + 5, to) else if (p == 1) aac(time, from + 5, to)
                    "ac-3" -> if (p == 1) frame(Codec.AC3, 0x81, time, from + 5, to)
                    "ec-3" -> if (p == 1) frame(Codec.EAC3, 0x87, time, from + 5, to)
                    ".mp3" -> if (p == 1) frame(Codec.MPEG_AUDIO, 0x03, time, from + 5, to)
                    else -> refuse("FLV with $fourcc audio")
                }
            }
            else -> refuse("FLV with audio codec $format")
        }
    }

    private fun aacConfig(from: Int, to: Int) {
        val c = Mp4Demuxer.audioSpecificConfig(pending.copyOfRange(from, to)) ?: return refuse("FLV with an unknown AAC")
        adts = c
        sound(Codec.AAC_ADTS, 0x0F)
    }

    private fun aac(time: Long, from: Int, to: Int) {
        val c = adts ?: return
        if (to <= from) return
        send(audio ?: return, TsSample(ticks(time), ticks(time), CodecData.adts(c, pending, from, to - from), true, false))
    }

    private fun frame(codec: Codec, streamType: Int, time: Long, from: Int, to: Int) {
        if (to <= from) return
        sound(codec, streamType)
        send(audio ?: return, TsSample(ticks(time), ticks(time), pending.copyOfRange(from, to), true, false))
    }

    private fun sound(codec: Codec, streamType: Int) {
        if (audio?.codec == codec) return
        audio = TsTrack(AUDIO_PID, streamType, codec, TrackKind.AUDIO, null)
        changed()
    }

    private fun refuse(why: String) {
        if (unsupported == null) unsupported = why
    }

    /** Uma faixa nova (ou com outro formato): se já se anunciaram, anunciam-se outra vez. */
    private fun changed() {
        if (waiting == null) announce()
    }

    private fun announce() {
        val now = listOfNotNull(video, audio)
        if (now.isEmpty() || now == announced) return
        announced = now
        listener.onTracks(now)
    }

    private fun send(track: TsTrack, sample: TsSample) {
        waiting?.let { it += track to sample; return }
        listener.onSample(track, sample)
    }

    private fun release() {
        val held = waiting ?: return
        if (video == null && audio == null) return
        waiting = null
        announce()
        for ((t, s) in held) listener.onSample(t, s)
    }

    /** Um número de 24 bits com sinal (o atraso da imagem pode ser negativo). */
    private fun s24(at: Int): Int = (u24(pending, at) shl 8) shr 8

    private fun ticks(ms: Long): Long = (ms * 90) and MASK_33

    companion object {
        private const val VIDEO_PID = 0x100
        private const val AUDIO_PID = 0x101
        private const val WAIT_MS = 1_500L
        private const val WAIT_TAGS = 400
        private const val MASK_33 = (1L shl 33) - 1
        private val EMPTY = ByteArray(0)

        fun looksLike(d: ByteArray, len: Int): Boolean =
            len >= 4 && d[0] == 0x46.toByte() && d[1] == 0x4C.toByte() && d[2] == 0x56.toByte() && d[3] == 1.toByte()
    }
}
