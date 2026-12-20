package cc.slokker.itv.media.net

import cc.slokker.itv.data.Languages
import cc.slokker.itv.media.Codec
import cc.slokker.itv.media.CodecData
import cc.slokker.itv.media.CodecData.u8
import cc.slokker.itv.media.Mp4Demuxer
import cc.slokker.itv.media.TrackKind
import cc.slokker.itv.media.TsTrack
import kotlin.io.encoding.Base64

/** Uma faixa do SDP que se sabe ler: o formato, o relógio e a configuração. */
internal class RtpFormat(
    val kind: Int,
    val clock: Int,
    /** H.264/HEVC: os conjuntos de parâmetros do SDP, em Annex B. */
    val sets: ByteArray,
    val aac: IntArray?,
    val sizeLength: Int,
    val indexLength: Int,
    /** O endereço da faixa, para o SETUP. */
    val control: String,
    val language: String?,
) {
    val isVideo: Boolean get() = kind == H264 || kind == HEVC || kind == MPEG2

    fun track(pid: Int): TsTrack? = when (kind) {
        H264 -> TsTrack(pid, 0x1B, Codec.H264, TrackKind.VIDEO, null)
        HEVC -> TsTrack(pid, 0x24, Codec.HEVC, TrackKind.VIDEO, null)
        MPEG2 -> TsTrack(pid, 0x02, Codec.MPEG2_VIDEO, TrackKind.VIDEO, null)
        AAC -> TsTrack(pid, 0x0F, Codec.AAC_ADTS, TrackKind.AUDIO, language)
        LATM -> if (aac != null) TsTrack(pid, 0x0F, Codec.AAC_ADTS, TrackKind.AUDIO, language) else TsTrack(pid, 0x11, Codec.AAC_LATM, TrackKind.AUDIO, language)
        MPEG_AUDIO -> TsTrack(pid, 0x03, Codec.MPEG_AUDIO, TrackKind.AUDIO, language)
        AC3 -> TsTrack(pid, 0x81, Codec.AC3, TrackKind.AUDIO, language)
        EAC3 -> TsTrack(pid, 0x87, Codec.EAC3, TrackKind.AUDIO, language)
        else -> null
    }

    companion object {
        const val TS = 0
        const val H264 = 1
        const val HEVC = 2
        const val MPEG2 = 3
        const val AAC = 4
        const val LATM = 5
        const val MPEG_AUDIO = 6
        const val AC3 = 7
        const val EAC3 = 8

        /** As faixas do [sdp] que se sabem ler (os endereços relativos a [base]), e se ficou alguma de imagem ou som de fora. */
        fun parse(sdp: String, base: String): Pair<List<RtpFormat>, Boolean> {
            val out = ArrayList<RtpFormat>()
            var skipped = false
            val sections = ArrayList<ArrayList<String>>()
            for (line in sdp.lineSequence().map { it.trim() }) {
                if (line.startsWith("m=")) sections += arrayListOf(line) else sections.lastOrNull()?.add(line)
            }
            for (s in sections) {
                val m = s[0].substring(2).split(' ')
                if (m[0] != "video" && m[0] != "audio") continue
                val f = m.drop(3).mapNotNull { it.toIntOrNull() }.firstNotNullOfOrNull { format(it, s, base) }
                if (f == null) skipped = true else out += f
            }
            return out to skipped
        }

        private fun format(pt: Int, lines: List<String>, base: String): RtpFormat? {
            fun attribute(prefix: String): String? =
                lines.firstOrNull { it.startsWith(prefix, ignoreCase = true) }?.substring(prefix.length)?.trim()
            val map = attribute("a=rtpmap:$pt ")
            val name = map?.substringBefore('/')?.trim()?.uppercase() ?: when (pt) {
                33 -> "MP2T"
                32 -> "MPV"
                14 -> "MPA"
                else -> return null
            }
            val clock = map?.substringAfter('/', "")?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 90_000
            val fmtp = HashMap<String, String>()
            attribute("a=fmtp:$pt ")?.split(';')?.forEach { if ('=' in it) fmtp[it.substringBefore('=').trim().lowercase()] = it.substringAfter('=').trim() }
            val control = attribute("a=control:") ?: ""
            val url = when {
                control.isEmpty() || control == "*" -> base
                control.contains("://") -> control
                base.endsWith("/") || control.startsWith("/") -> base.removeSuffix("/") + "/" + control.removePrefix("/")
                else -> "$base/$control"
            }
            val language = attribute("a=lang:")?.let { Languages.threeLetter(it) }
            fun of(kind: Int, sets: ByteArray = ByteArray(0), aac: IntArray? = null, size: Int = 0, index: Int = 0) =
                RtpFormat(kind, clock, sets, aac, size, index, url, language)
            fun sets(vararg keys: String): ByteArray = CodecData.join(
                keys.flatMap { fmtp[it]?.split(',').orEmpty() }
                    .mapNotNull { text -> runCatching { base64(text) }.getOrNull()?.takeIf { it.isNotEmpty() } }
                    .flatMap { listOf(CodecData.START, it) },
            )
            return when (name) {
                "MP2T" -> of(TS)
                "H264" -> of(H264, sets("sprop-parameter-sets"))
                "H265", "HEVC" -> of(HEVC, sets("sprop-vps", "sprop-sps", "sprop-pps"))
                "MPV" -> of(MPEG2)
                "MPA" -> of(MPEG_AUDIO)
                "AC3" -> of(AC3)
                "EAC3" -> of(EAC3)
                "MPEG4-GENERIC" -> {
                    val config = fmtp["config"]?.let { CodecData.hex(it) }?.let { Mp4Demuxer.audioSpecificConfig(it) } ?: return null
                    val low = fmtp["mode"]?.equals("AAC-lbr", ignoreCase = true) == true
                    of(
                        AAC, aac = config,
                        size = fmtp["sizelength"]?.toIntOrNull() ?: if (low) 6 else 13,
                        index = fmtp["indexlength"]?.toIntOrNull() ?: if (low) 2 else 3,
                    )
                }
                "MP4A-LATM" -> {
                    val text = fmtp["config"]
                    if (text == null || fmtp["cpresent"] == "1") return of(LATM)
                    // O StreamMuxConfig: 15 bits antes do AudioSpecificConfig.
                    val mux = CodecData.hex(text)?.takeIf { it.size > 3 } ?: return null
                    val config = ByteArray(mux.size - 2) { i -> ((u8(mux, i + 1) shl 7) or (u8(mux, i + 2) shr 1)).toByte() }
                    of(LATM, aac = Mp4Demuxer.audioSpecificConfig(config) ?: return null)
                }
                else -> null
            }
        }

        private fun base64(text: String): ByteArray {
            val t = text.trim().trimEnd('=')
            return Base64.decode(t.padEnd((t.length + 3) / 4 * 4, '='))
        }
    }
}
