package cc.slokker.itv.media

/** O formato de uma faixa de um TS, pelo stream_type do PMT e pelos descritores. */
enum class Codec { H264, HEVC, MPEG2_VIDEO, AAC_ADTS, AAC_LATM, MPEG_AUDIO, AC3, EAC3, DVB_SUBTITLE, TELETEXT, WEBVTT, ID3, UNKNOWN }

enum class TrackKind { VIDEO, AUDIO, SUBTITLE, DATA }

/**
 * Uma faixa do programa: o PID, o formato e a língua que o PMT diz (ISO 639-2, como vem: "por", "eng"…), se disser.
 * [config]: nas legendas DVB, as páginas (composition e ancillary, 2 bytes cada) que o descodificador precisa; no
 * teletexto, as páginas anunciadas (ver [TeletextPage.of]).
 */
data class TsTrack(
    val pid: Int,
    val streamType: Int,
    val codec: Codec,
    val kind: TrackKind,
    val language: String?,
    val config: ByteArray? = null,
    /** Só no áudio: o papel da faixa ([AudioRole]), pelos descritores do PMT (ou pelo HLS, que o TsMuxer escreve). */
    val role: Int = AudioRole.MAIN,
    /** Só no áudio: os canais que o PMT anuncia (0 = não diz; o formato descodificado é que manda, ver AudioFormat). */
    val channels: Int = 0,
    /** Só no áudio vindo de um HLS: o NAME da faixa, para quando a língua não vem (ver [TsMuxer]). */
    val name: String? = null,
) {
    /** Num [Codec.UNKNOWN] que um descodificador geral (FFmpeg) conhece: se é vídeo (VC-1, MPEG-4, AV1) ou som (DTS, Opus). */
    var foreign: TrackKind? = null
        internal set
}

/**
 * Uma unidade de uma faixa (um PES inteiro: uma imagem, um ou mais blocos de áudio, uma legenda). [pts] e [dts] no
 * relógio do TS (90 kHz, 33 bits, como vêm), ou -1 sem eles. [randomAccess]: o TS marca que se pode começar aqui.
 * [discontinuity]: faltaram pacotes antes desta (ou o fornecedor marcou um salto no relógio).
 * [corrupt]: faltaram dados antes desta (não um salto marcado): perdeu-se pelo menos uma unidade desta faixa, que não
 * saiu; no vídeo, as imagens que dependiam dela vêm estragadas (ver [ErrorConcealment]). [lostNonReference]: as que se
 * perderam eram só imagens de que nenhuma outra depende (B), pelo que se viu delas.
 */
class TsSample(
    val pts: Long,
    val dts: Long,
    val data: ByteArray,
    val randomAccess: Boolean,
    val discontinuity: Boolean,
    val corrupt: Boolean = false,
    val lostNonReference: Boolean = false,
)

/** Quem recebe o que o [TsDemuxer] tira do stream (na thread que o alimenta). */
interface TsListener {
    /** As faixas do programa: a primeira vez, e sempre que o PMT muda. */
    fun onTracks(tracks: List<TsTrack>)

    fun onSample(track: TsTrack, sample: TsSample)
}

/**
 * Separa as faixas de um MPEG-TS (o que os canais IPTV mandam em direto e dentro dos segmentos HLS): encontra os
 * pacotes de 188 bytes, lê o PAT e o PMT do primeiro programa e junta os pacotes de cada faixa em PES. Serve para
 * qualquer formato: o que não conhece fica como [Codec.UNKNOWN] e passa na mesma. Não decide nada sobre os tempos
 * (saltos, voltas aos 33 bits): isso é de quem toca.
 */
class TsDemuxer(private val listener: TsListener) {
    private var pending = ByteArray(PACKET * 64)
    private var pendingLen = 0
    private var synced = false

    private val sections = HashMap<Int, Section>()
    private var pmtPid = -1
    private var pmtVersion = -1
    private var tracks: Map<Int, TsTrack> = emptyMap()
    private val pes = HashMap<Int, Pes>()

    /** O último continuity_counter de cada faixa, e as faixas em que faltaram pacotes desde o último PES. */
    private val counters = HashMap<Int, Int>()
    private val gaps = HashSet<Int>()
    /** Nas faixas de [gaps]: o que se perdeu eram só imagens de que nenhuma outra depende (ver [ErrorConcealment.nonReference]). */
    private val harmless = HashMap<Int, Boolean>()
    /**
     * PES seguidos mais curtos do que o cabeçalho diz sem faltar nenhum pacote, por faixa: há muxers que escrevem mal o
     * tamanho, e então deixa de contar como perda (só o continuity_counter manda).
     */
    private val shortRuns = HashMap<Int, Int>()

    /**
     * Os pacotes que chegam antes do primeiro PMT (ainda não se sabe de que faixa são): guardam-se e, mal se sabem as
     * faixas, leem-se como se chegassem agora. Um canal apanhado a meio (ou um servidor que começa na imagem-chave
     * sem mandar antes o PAT e o PMT) traz a imagem-chave antes do PMT: perdida, a imagem só começava na seguinte
     * (um GOP inteiro, 0,5 a 5 s). null depois do primeiro PMT (o resto do canal passa como sempre passou).
     */
    private var early: ByteArray? = ByteArray(PACKET * 256)
    private var earlyLen = 0

    /** O PID do PMT cujos pacotes guardados já se leram (o PAT chegou depois deles). */
    private var earlyPmtPid = -1

    /** Quantos pacotes de faixas, guardados antes do PMT, se leram depois dele (para o registo do arranque). */
    var replayedPackets = 0
        private set

    /** Junta [len] bytes de [data] a partir de [off]: o que formar pacotes inteiros é lido já. */
    fun feed(data: ByteArray, off: Int, len: Int) {
        if (pendingLen + len > pending.size) pending = pending.copyOf(maxOf(pending.size * 2, pendingLen + len))
        data.copyInto(pending, pendingLen, off, off + len)
        pendingLen += len
        val p = pending
        var i = 0
        while (true) {
            if (!synced) {
                // Um 0x47 com mais dois à distância de um pacote: é o início de um pacote.
                while (i + PACKET * 2 < pendingLen) {
                    if (p[i] == SYNC && p[i + PACKET] == SYNC && p[i + PACKET * 2] == SYNC) {
                        synced = true
                        break
                    }
                    i++
                }
                if (!synced) break
            }
            if (i + PACKET > pendingLen) break
            if (p[i] != SYNC) {
                synced = false
                // Perdeu-se o passo: o que estava a meio já não se pode juntar.
                for ((pid, unit) in pes) {
                    unit.broken = true
                    unit.lost = UNKNOWN
                    gaps += pid
                }
                continue
            }
            packet(p, i)
            i += PACKET
        }
        if (i > 0) {
            p.copyInto(p, 0, i, pendingLen)
            pendingLen -= i
        }
    }

    /**
     * O fim do stream (ou de um segmento HLS): os últimos pacotes leem-se mesmo sem os três seguidos que o [feed] pede
     * para acertar o passo, e os PES que estavam abertos saem como estão.
     */
    fun flush() {
        val p = pending
        var i = 0
        while (i + PACKET <= pendingLen) {
            if (p[i] == SYNC && (i + PACKET == pendingLen || p[i + PACKET] == SYNC || (synced && i + PACKET * 2 > pendingLen))) {
                packet(p, i)
                i += PACKET
            } else {
                i++
            }
        }
        pendingLen = 0
        for ((pid, unit) in pes) emit(pid, unit)
        pes.clear()
    }

    /** Outra ligação, outro stream: esquece tudo, incluindo as faixas (o PMT volta a ser lido). */
    fun reset() {
        pendingLen = 0
        synced = false
        sections.clear()
        pmtPid = -1
        pmtVersion = -1
        tracks = emptyMap()
        pes.clear()
        counters.clear()
        gaps.clear()
        harmless.clear()
        shortRuns.clear()
        early = ByteArray(PACKET * 256)
        earlyLen = 0
        earlyPmtPid = -1
        replayedPackets = 0
    }

    /** [replaying]: um pacote guardado antes do PMT, lido agora (não se volta a guardar). */
    private fun packet(p: ByteArray, i: Int, replaying: Boolean = false) {
        val start = p[i + 1].toInt() and 0x40 != 0
        val pid = ((p[i + 1].toInt() and 0x1F) shl 8) or (p[i + 2].toInt() and 0xFF)
        if (p[i + 1].toInt() and 0x80 != 0) {
            // transport_error_indicator: o pacote veio estragado. Não entra (nem o contador, que também pode vir mal); se o
            // PID é o de uma faixa, o PES dela perdeu um pacote.
            if (pid in tracks) lose(pid, 1)
            return
        }
        if (pid == NULL_PID) return
        val control = (p[i + 3].toInt() shr 4) and 3
        val counter = p[i + 3].toInt() and 0x0F
        var payload = i + 4
        var randomAccess = false
        var marked = false
        if (control == 2 || control == 3) {
            val length = p[i + 4].toInt() and 0xFF
            if (length > 0 && length <= 183) {
                val flags = p[i + 5].toInt() and 0xFF
                marked = flags and 0x80 != 0
                randomAccess = flags and 0x40 != 0
            }
            payload = i + 5 + length
        }
        if (control == 0 || control == 2 || payload >= i + PACKET) return
        val end = i + PACKET
        when {
            pid == PAT_PID -> section(pid, p, payload, end, start)
            pid == pmtPid -> section(pid, p, payload, end, start)
            else -> {
                val track = tracks[pid]
                if (track != null) {
                    media(track, p, payload, end, start, counter, randomAccess, marked)
                } else if (!replaying) {
                    keep(p, i)
                }
            }
        }
        if (!replaying && early != null && (tracks.isNotEmpty() || pmtPid >= 0 && pmtPid != earlyPmtPid)) replayEarly()
    }

    /** Guarda o pacote em [i] para quando se souberem as faixas (só antes do primeiro PMT, ver [early]). */
    private fun keep(p: ByteArray, i: Int) {
        var held = early ?: return
        if (earlyLen + PACKET > held.size) {
            if (held.size >= EARLY_MAX) {
                // Sem PMT há tanto tempo: fica a metade mais recente (a imagem-chave que interessa é a mais nova).
                val half = earlyLen / 2 / PACKET * PACKET
                held.copyInto(held, 0, half, earlyLen)
                earlyLen -= half
            } else {
                held = held.copyOf(minOf(held.size * 2, EARLY_MAX))
                early = held
            }
        }
        p.copyInto(held, earlyLen, i, i + PACKET)
        earlyLen += PACKET
    }

    /**
     * Lê os pacotes guardados antes do PMT: primeiro os do PMT (o PAT, que diz qual é, pode vir depois dele) e, já com
     * as faixas, os delas, pela ordem em que chegaram (antes do pacote seguinte da rede).
     */
    private fun replayEarly() {
        val held = early ?: return
        if (pmtPid >= 0 && pmtPid != earlyPmtPid) {
            earlyPmtPid = pmtPid
            var at = 0
            while (at < earlyLen) {
                if (pidAt(held, at) == earlyPmtPid) packet(held, at, replaying = true)
                at += PACKET
            }
        }
        if (tracks.isEmpty()) return
        early = null
        val n = earlyLen
        earlyLen = 0
        var at = 0
        while (at < n) {
            val pid = pidAt(held, at)
            if (pid != PAT_PID && pid != pmtPid && pid != earlyPmtPid && pid in tracks) {
                replayedPackets++
                packet(held, at, replaying = true)
            }
            at += PACKET
        }
    }

    private fun pidAt(p: ByteArray, i: Int): Int = ((p[i + 1].toInt() and 0x1F) shl 8) or (p[i + 2].toInt() and 0xFF)

    // ---- PES --------------------------------------------------------------------------------

    private class Pes {
        var data = ByteArray(4096)
        var len = 0
        var randomAccess = false
        var discontinuity = false
        var corrupt = false
        var lostNonReference = false
        var broken = false
        /** Quantos pacotes se perderam a meio deste ([UNKNOWN] sem se saber). */
        var lost = 0
        /** O tamanho que o cabeçalho do PES diz (0 = até ao próximo, como no vídeo). */
        var expected = 0

        fun add(p: ByteArray, from: Int, to: Int) {
            val n = to - from
            if (len + n > data.size) data = data.copyOf(maxOf(data.size * 2, len + n))
            p.copyInto(data, len, from, to)
            len += n
        }
    }

    private fun media(track: TsTrack, p: ByteArray, from: Int, to: Int, start: Boolean, counter: Int, randomAccess: Boolean, marked: Boolean) {
        val pid = track.pid
        val last = counters[pid]
        // Pacote repetido (é permitido uma vez, também o do início de um PES): não é perda nem entra outra vez.
        if (last == counter && !marked) return
        counters[pid] = counter
        // Com o discontinuity_indicator, o contador pode saltar: não é perda.
        if (last != null && counter != (last + 1) and 0x0F && !marked) lose(pid, (counter - last - 1) and 0x0F)
        var unit = pes[pid]
        if (start) {
            if (unit != null) emit(pid, unit)
            val next = Pes()
            next.randomAccess = randomAccess
            val lostBefore = gaps.remove(pid)
            next.discontinuity = marked || lostBefore
            next.corrupt = lostBefore
            next.lostNonReference = lostBefore && harmless.remove(pid) == true
            next.add(p, from, to)
            if (next.len >= 6 && next.data[0].toInt() == 0 && next.data[1].toInt() == 0 && next.data[2].toInt() == 1) {
                val length = ((next.data[4].toInt() and 0xFF) shl 8) or (next.data[5].toInt() and 0xFF)
                next.expected = if (length == 0) 0 else length + 6
            }
            pes[pid] = next
            unit = next
        } else {
            if (unit == null) return // A meio de um PES de que não se viu o início.
            if (!unit.broken) unit.add(p, from, to)
        }
        // Com o tamanho dito no cabeçalho, sai logo que está inteiro (o áudio não espera pelo seguinte).
        if (unit.expected > 0 && unit.len >= unit.expected) {
            emit(pid, unit)
            pes.remove(pid)
        }
    }

    /** Faltaram [packets] pacotes na faixa [pid] (0 = não se sabe quantos): o PES a meio já não serve. */
    private fun lose(pid: Int, packets: Int) {
        val unit = pes[pid]
        if (unit == null) {
            // Não havia PES a meio: o que se perdeu pode ter sido o início de um (de qualquer tipo).
            harmless[pid] = false
        } else {
            unit.broken = true
            unit.lost = if (packets <= 0 || unit.lost == UNKNOWN) UNKNOWN else unit.lost + packets
        }
        gaps += pid
    }

    private fun emit(pid: Int, unit: Pes) {
        val track = tracks[pid] ?: return
        // Mais curto do que o cabeçalho diz: faltou o fim (a não ser que este muxer escreva sempre mal o tamanho).
        if (!unit.broken && unit.expected > 0 && unit.len < unit.expected) {
            val run = (shortRuns[pid] ?: 0) + 1
            shortRuns[pid] = run
            if (run <= SHORT_RUNS_TRUSTED) {
                unit.broken = true
                unit.lost = UNKNOWN
                gaps += pid
            }
        } else if (!unit.broken && unit.expected > 0) {
            shortRuns.remove(pid)
        }
        // Faltaram pacotes no meio: não sai (o seguinte desta faixa vem com discontinuity e corrupt).
        if (unit.broken) {
            if (track.kind == TrackKind.VIDEO) {
                // Poucos pacotes perdidos numa imagem que se vê que é B: as outras não dependem dela.
                val d = unit.data
                val body = if (unit.len >= 9 && d[0].toInt() == 0 && d[1].toInt() == 0 && d[2].toInt() == 1) 9 + (d[8].toInt() and 0xFF) else -1
                val few = unit.lost in 1..MAX_HARMLESS_PACKETS
                val ok = few && body in 0 until unit.len && ErrorConcealment.nonReference(track.codec, d, body, unit.len)
                harmless[pid] = (harmless[pid] ?: true) && ok
            } else {
                harmless[pid] = false
            }
            return
        }
        val d = unit.data
        val n = if (unit.expected > 0) minOf(unit.len, unit.expected) else unit.len
        if (n < 9 || d[0].toInt() != 0 || d[1].toInt() != 0 || d[2].toInt() != 1) return
        val streamId = d[3].toInt() and 0xFF
        // Estes não têm o cabeçalho opcional (program_stream_map, padding, private_stream_2, ECM, EMM, DSMCC…).
        if (streamId == 0xBC || streamId == 0xBE || streamId == 0xBF || streamId == 0xF0 || streamId == 0xF1 || streamId == 0xFF || streamId == 0xF2 || streamId == 0xF8) return
        val flags = d[7].toInt() and 0xFF
        val headerEnd = 9 + (d[8].toInt() and 0xFF)
        if (headerEnd > n) return
        var pts = -1L
        var dts = -1L
        if (flags and 0x80 != 0 && headerEnd >= 14) pts = timestamp(d, 9)
        if (flags and 0x40 != 0 && headerEnd >= 19) dts = timestamp(d, 14)
        if (dts < 0) dts = pts
        val body = d.copyOfRange(headerEnd, n)
        listener.onSample(track, TsSample(pts, dts, body, unit.randomAccess, unit.discontinuity, unit.corrupt, unit.lostNonReference))
    }

    // ---- PSI (PAT, PMT) ----------------------------------------------------------------------

    private class Section {
        var data = ByteArray(1024)
        var len = 0
        var counter = -1

        fun add(p: ByteArray, from: Int, to: Int) {
            val n = to - from
            if (len + n > data.size) data = data.copyOf(maxOf(data.size * 2, len + n))
            p.copyInto(data, len, from, to)
            len += n
        }
    }

    private fun section(pid: Int, p: ByteArray, from: Int, to: Int, start: Boolean) {
        var at = from
        var s = sections[pid]
        if (start) {
            val pointer = p[at].toInt() and 0xFF
            at++
            // O fim da secção anterior vem antes do ponteiro.
            if (s != null && pointer > 0 && at + pointer <= to) {
                s.add(p, at, at + pointer)
                complete(pid, s)
            }
            at += pointer
            if (at >= to) return
            s = Section()
            sections[pid] = s
        } else if (s == null) {
            return
        }
        s.add(p, at, to)
        complete(pid, s)
    }

    /** Lê as secções inteiras que [s] já tem (pode haver mais do que uma no mesmo pacote). */
    private fun complete(pid: Int, s: Section) {
        var at = 0
        while (at + 3 <= s.len) {
            val table = s.data[at].toInt() and 0xFF
            if (table == 0xFF) break // Enchimento até ao fim do pacote.
            val length = ((s.data[at + 1].toInt() and 0x0F) shl 8) or (s.data[at + 2].toInt() and 0xFF)
            if (at + 3 + length > s.len) break
            if (length >= 5 && crc32(s.data, at, at + 3 + length) == 0) {
                when {
                    pid == PAT_PID && table == 0x00 -> pat(s.data, at, at + 3 + length)
                    pid == pmtPid && table == 0x02 -> pmt(s.data, at, at + 3 + length)
                }
            }
            at += 3 + length
        }
        if (at > 0) {
            s.data.copyInto(s.data, 0, at, s.len)
            s.len -= at
        }
    }

    private fun pat(d: ByteArray, from: Int, end: Int) {
        var at = from + 8
        val stop = end - 4
        while (at + 4 <= stop) {
            val program = ((d[at].toInt() and 0xFF) shl 8) or (d[at + 1].toInt() and 0xFF)
            val pid = ((d[at + 2].toInt() and 0x1F) shl 8) or (d[at + 3].toInt() and 0xFF)
            // O programa 0 é o da rede (NIT), não um canal. Fica o primeiro programa (um canal IPTV tem um).
            if (program != 0) {
                if (pid != pmtPid) {
                    pmtPid = pid
                    pmtVersion = -1
                    sections.remove(pid)
                }
                return
            }
            at += 4
        }
    }

    private fun pmt(d: ByteArray, from: Int, end: Int) {
        val version = (d[from + 5].toInt() shr 1) and 0x1F
        if (version == pmtVersion) return
        val infoLength = ((d[from + 10].toInt() and 0x0F) shl 8) or (d[from + 11].toInt() and 0xFF)
        var at = from + 12 + infoLength
        val stop = end - 4
        val found = LinkedHashMap<Int, TsTrack>()
        while (at + 5 <= stop) {
            val type = d[at].toInt() and 0xFF
            val pid = ((d[at + 1].toInt() and 0x1F) shl 8) or (d[at + 2].toInt() and 0xFF)
            val esLength = ((d[at + 3].toInt() and 0x0F) shl 8) or (d[at + 4].toInt() and 0xFF)
            val descEnd = minOf(at + 5 + esLength, stop)
            found[pid] = track(type, pid, d, at + 5, descEnd)
            at = descEnd
        }
        pmtVersion = version
        // As faixas que saíram deixam de juntar pacotes.
        for (pid in pes.keys.toList()) if (pid !in found) pes.remove(pid)
        tracks = found
        listener.onTracks(found.values.toList())
    }

    private fun track(type: Int, pid: Int, d: ByteArray, from: Int, to: Int): TsTrack {
        var language: String? = null
        var config: ByteArray? = null
        var role = AudioRole.MAIN
        var channels = 0
        var name: String? = null
        // 0x10 MPEG-4 parte 2, 0xEA VC-1, 0x82 e 0x8A DTS (o 0x82 é o do Blu-ray e do ffmpeg). Os outros
        // 0x80–0x87 não: no DVB e no ATSC são outras coisas (o 0x86 é SCTE-35).
        var foreign = when (type) {
            0x10, 0xEA -> TrackKind.VIDEO
            0x82, 0x8A -> TrackKind.AUDIO
            else -> null
        }
        // 0xDB, 0xCF, 0xC1 e 0xC2: os mesmos, com as amostras cifradas (o SAMPLE-AES do HLS, ver [SampleAes]).
        var codec = when (type) {
            0x1B, 0xDB -> Codec.H264
            0x24 -> Codec.HEVC
            0x01, 0x02 -> Codec.MPEG2_VIDEO
            0x0F, 0xCF -> Codec.AAC_ADTS
            0x11 -> Codec.AAC_LATM
            0x03, 0x04 -> Codec.MPEG_AUDIO
            0x81, 0xC1 -> Codec.AC3
            0x87, 0xC2 -> Codec.EAC3
            0x15 -> Codec.ID3
            else -> Codec.UNKNOWN
        }
        var at = from
        while (at + 2 <= to) {
            val tag = d[at].toInt() and 0xFF
            val length = d[at + 1].toInt() and 0xFF
            val body = at + 2
            if (body + length > to) break
            when (tag) {
                // ISO_639_language: a língua da faixa (áudio, ou legendas sem o descritor próprio).
                // O audio_type (4.º byte): 1 só efeitos, 2 para quem ouve mal, 3 comentário para quem vê mal (audiodescrição).
                0x0A -> if (length >= 3 && language == null) {
                    language = text(d, body, 3)
                    if (length >= 4) AudioRole.fromIsoAudioType(d[body + 3].toInt() and 0xFF).takeIf { it != AudioRole.MAIN }?.let { role = it }
                }
                // DVB: o tipo 0x06 (dados privados) é que diz o que vem lá.
                // AC-3 / E-AC-3: o component_type (canais e tipo de serviço), quando o descritor o traz.
                0x6A, 0x7A -> {
                    if (type == 0x06) codec = if (tag == 0x6A) Codec.AC3 else Codec.EAC3
                    if (length >= 2 && d[body].toInt() and 0x80 != 0) {
                        val component = d[body + 1].toInt() and 0xFF
                        channels = AudioRole.channelsOfComponent(component and 0x07)
                        if (role == AudioRole.MAIN) role = AudioRole.fromAc3Service((component shr 3) and 0x07)
                    }
                }
                // Descritor de extensão (0x7F): 0x06 = supplementary_audio (classificação editorial e, às vezes, a língua).
                0x7F -> if (length >= 2 && (d[body].toInt() and 0xFF) == 0x06) {
                    val flags = d[body + 1].toInt() and 0xFF
                    val editorial = (flags shr 2) and 0x1F
                    if (flags and 0x01 != 0 && length >= 5 && language == null) language = text(d, body + 2, 3)
                    val editorialRole = AudioRole.fromEditorial(editorial)
                    if (editorialRole != AudioRole.ORIGINAL || role == AudioRole.MAIN) role = editorialRole
                }
                // Privado do GoatTV (escrito pelo TsMuxer): os canais e o nome da faixa de um HLS.
                TsMuxer.NAME_DESCRIPTOR -> if (length >= 1) {
                    channels = d[body].toInt() and 0xFF
                    if (length > 1) name = d.decodeToString(body + 1, body + length).takeIf { it.isNotBlank() }
                }
                // DVB: o descritor do DTS.
                0x7B -> if (type == 0x06) foreign = TrackKind.AUDIO
                0x59 -> if (type == 0x06) {
                    codec = Codec.DVB_SUBTITLE
                    if (length >= 3) language = text(d, body, 3)
                    // ISO 639 (3), subtitling_type (1), composition_page_id (2), ancillary_page_id (2).
                    if (length >= 8) config = d.copyOfRange(body + 4, body + 8)
                }
                // teletext / VBI teletext: as páginas (5 bytes cada: língua, tipo e magazine, página), ver TeletextPage.
                0x56, 0x46 -> if (type == 0x06) {
                    codec = Codec.TELETEXT
                    if (length >= 3 && language == null) language = text(d, body, 3)
                    if (length >= 5) config = (config ?: ByteArray(0)) + d.copyOfRange(body, body + length / 5 * 5)
                }
                // registration_descriptor: "AC-3", "EAC3", "HEVC", "ID3 "…
                0x05 -> if (length >= 4 && codec == Codec.UNKNOWN) codec = when (text(d, body, 4)) {
                    "AC-3" -> Codec.AC3
                    "EAC3" -> Codec.EAC3
                    "HEVC" -> Codec.HEVC
                    "ID3 " -> Codec.ID3
                    // As legendas WebVTT de um HLS que o motor passou a TS (ver WebVtt).
                    "WVTT" -> Codec.WEBVTT
                    "VC-1", "AV01" -> codec.also { foreign = TrackKind.VIDEO }
                    "DTS1", "DTS2", "DTS3", "Opus" -> codec.also { foreign = TrackKind.AUDIO }
                    else -> codec
                }
            }
            at = body + length
        }
        val kind = when (codec) {
            Codec.H264, Codec.HEVC, Codec.MPEG2_VIDEO -> TrackKind.VIDEO
            Codec.AAC_ADTS, Codec.AAC_LATM, Codec.MPEG_AUDIO, Codec.AC3, Codec.EAC3 -> TrackKind.AUDIO
            Codec.DVB_SUBTITLE, Codec.TELETEXT, Codec.WEBVTT -> TrackKind.SUBTITLE
            Codec.ID3, Codec.UNKNOWN -> TrackKind.DATA
        }
        return TsTrack(pid, type, codec, kind, language?.lowercase()?.takeIf { it.isNotBlank() && it.all { c -> c in 'a'..'z' } }, config, role, channels, name)
            .also { if (codec == Codec.UNKNOWN) it.foreign = foreign }
    }

    private fun text(d: ByteArray, from: Int, n: Int): String = CharArray(n) { (d[from + it].toInt() and 0xFF).toChar() }.concatToString()

    companion object {
        const val PACKET = 188
        private const val SYNC = 0x47.toByte()
        private const val PAT_PID = 0
        private const val NULL_PID = 0x1FFF
        private const val UNKNOWN = -1
        /** Até quantos pacotes perdidos numa imagem B ainda se sabe que foi só ela (mais do que isso pode ter levado o início da seguinte). */
        private const val MAX_HARMLESS_PACKETS = 3
        /** PES curtos seguidos que ainda contam como perda (depois, o muxer é que escreve mal o tamanho). */
        private const val SHORT_RUNS_TRUSTED = 3

        /** O máximo guardado antes do PMT (~3 MB: segundos de um canal HD; o PMT vem várias vezes por segundo). */
        private const val EARLY_MAX = PACKET * 16384

        /** Um PTS ou DTS (33 bits em 5 bytes, com bits de marcação pelo meio). */
        internal fun timestamp(d: ByteArray, at: Int): Long =
            ((d[at].toLong() and 0x0E) shl 29) or
                ((d[at + 1].toLong() and 0xFF) shl 22) or
                ((d[at + 2].toLong() and 0xFE) shl 14) or
                ((d[at + 3].toLong() and 0xFF) shl 7) or
                ((d[at + 4].toLong() and 0xFE) shr 1)

        private val CRC_TABLE = IntArray(256) { n ->
            var c = n shl 24
            repeat(8) { c = if (c and 0x80000000.toInt() != 0) (c shl 1) xor 0x04C11DB7 else c shl 1 }
            c
        }

        /** CRC-32/MPEG-2 de [from, to): 0 quando a secção (com o seu CRC no fim) está certa. */
        internal fun crc32(d: ByteArray, from: Int, to: Int): Int {
            var crc = -1
            for (i in from until to) crc = (crc shl 8) xor CRC_TABLE[((crc ushr 24) xor (d[i].toInt() and 0xFF)) and 0xFF]
            return crc
        }
    }
}
