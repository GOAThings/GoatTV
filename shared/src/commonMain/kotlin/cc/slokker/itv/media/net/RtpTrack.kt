package cc.slokker.itv.media.net

import cc.slokker.itv.media.CodecData
import cc.slokker.itv.media.CodecData.u16
import cc.slokker.itv.media.CodecData.u32
import cc.slokker.itv.media.CodecData.u8
import cc.slokker.itv.media.TsSample
import cc.slokker.itv.media.TsTrack

/**
 * Uma faixa RTP de um canal RTSP: põe os pacotes pela ordem (em UDP chegam trocados), junta-os em imagens e blocos de
 * som (cada formato tem o seu RFC) e dá-lhes o tempo a 90 kHz. [sample] recebe-os na forma do TS; numa faixa em
 * MPEG-TS ([raw]) os bytes saem como vêm. [nowMs]: há quanto tempo chegou o primeiro pacote do canal.
 */
internal class RtpTrack(
    val format: RtpFormat,
    private val sample: (TsTrack, TsSample) -> Unit,
    private val raw: (ByteArray) -> Unit,
    private val nowMs: () -> Long,
) {
    /** A faixa como o resto do motor a vê (null no MPEG-TS, que traz as suas). */
    var track: TsTrack? = null
    private val packets = HashMap<Int, ByteArray>()
    private var expected = -1
    private var lost = false

    private var lastTime = 0L
    private var started = false
    private var base = 0L
    /** O acerto com as outras faixas (90 kHz). */
    private var offset = 0L
    private var synced = false

    private val unit = ArrayList<ByteArray>()
    private var unitTime = -1L
    private var unitKey = false
    private var unitBroken = false
    private val fragment = ArrayList<ByteArray>()

    /** O `rtptime` que o servidor disse no PLAY: o instante zero desta faixa. */
    var startTime: Long? = null

    /** O relógio do servidor no instante zero desta faixa (s), pelo primeiro relatório RTCP. */
    var origin: Double? = null
        private set

    fun packet(d: ByteArray, off: Int, len: Int) {
        if (len < 12 || u8(d, off) shr 6 != 2) return
        val seq = u16(d, off + 2)
        if (expected < 0) expected = seq
        val ahead = (seq - expected) and 0xFFFF
        if (ahead >= 0x8000) return // repetido, ou tarde demais
        if (ahead > MAX_AHEAD) {
            // Um salto grande: o servidor recomeçou a contagem.
            packets.clear()
            expected = seq
            lost = true
        }
        packets[seq] = d.copyOfRange(off, off + len)
        while (true) {
            val p = packets.remove(expected)
            if (p == null) {
                if (packets.size <= WAIT) return
                // Já se esperou que chegue: o que falta perdeu-se.
                expected = packets.keys.minBy { (it - expected) and 0xFFFF }
                lost = true
                continue
            }
            expected = (expected + 1) and 0xFFFF
            payload(p)
        }
    }

    /** Um relatório RTCP do servidor: liga o relógio desta faixa ao dele. true se ele se despediu (BYE). */
    fun report(d: ByteArray, off: Int, len: Int): Boolean {
        var at = off
        var bye = false
        while (at + 8 <= off + len) {
            val type = u8(d, at + 1)
            if (type == 203) bye = true
            if (type == 200 && at + 20 <= off + len && started && origin == null) {
                val seconds = u32(d, at + 8) + u32(d, at + 12) / 4294967296.0
                origin = seconds - (extend(u32(d, at + 16)) - base).toDouble() / format.clock
            }
            at += (u16(d, at + 2) + 1) * 4
        }
        return bye
    }

    /** Acerta esta faixa pela [reference] (a primeira de que se soube a hora do servidor); só uma vez. */
    fun syncTo(reference: RtpTrack) {
        val mine = origin ?: return
        val other = reference.origin ?: return
        if (synced || reference === this) return
        synced = true
        val wanted = reference.offset + ((mine - other) * 90_000).toLong()
        if (kotlin.math.abs(wanted) < MAX_OFFSET && kotlin.math.abs(wanted - offset) > 3_600) offset = wanted
    }

    /** O tempo a 32 bits [time] sem dar a volta, perto do último visto. */
    private fun extend(time: Long): Long = lastTime + (time - (lastTime and 0xFFFFFFFFL)).toInt().toLong()

    private fun payload(p: ByteArray) {
        val missing = lost
        lost = false
        var from = 12 + 4 * (u8(p, 0) and 15)
        if (u8(p, 0) and 0x10 != 0) {
            if (from + 4 > p.size) return
            from += 4 + 4 * u16(p, from + 2)
        }
        val to = if (u8(p, 0) and 0x20 != 0) p.size - u8(p, p.size - 1) else p.size
        if (from >= to) return
        if (format.kind == RtpFormat.TS) {
            raw(p.copyOfRange(from, to))
            return
        }
        val marker = u8(p, 1) and 0x80 != 0
        val time = u32(p, 4)
        if (!started) {
            started = true
            lastTime = time
            // O zero é o que o servidor disse; sem isso, o primeiro pacote, à distância a que chegou do das outras faixas.
            val said = startTime?.let { extend(it) }?.takeIf { kotlin.math.abs(time - it) < format.clock.toLong() * 30 }
            base = said ?: time
            offset = if (said != null) 0L else (nowMs() * 90).coerceIn(0, MAX_OFFSET)
        }
        val t = extend(time)
        lastTime = t
        val clock = (START + offset + (t - base) * 90_000 / format.clock) and MASK_33
        if (missing) {
            if (fragment.isNotEmpty() || unit.isNotEmpty()) unitBroken = true
            fragment.clear()
        }
        when (format.kind) {
            RtpFormat.H264 -> h264(p, from, to, clock, marker)
            RtpFormat.HEVC -> hevc(p, from, to, clock, marker)
            RtpFormat.MPEG2 -> mpeg2(p, from, to, clock, marker)
            RtpFormat.AAC -> aac(p, from, to, clock, marker)
            RtpFormat.LATM -> latm(p, from, to, clock, marker)
            // O MP2/MP3 (RFC 2250) tem 4 bytes à frente; o AC-3 (4184) e o E-AC-3 (4598), 2. Os blocos partidos juntam-se a ler.
            RtpFormat.MPEG_AUDIO -> sound(p, from + 4, to, clock)
            RtpFormat.AC3, RtpFormat.EAC3 -> sound(p, from + 2, to, clock)
        }
    }

    private fun sound(p: ByteArray, from: Int, to: Int, clock: Long) {
        if (from < to) emit(p.copyOfRange(from, to), clock, true)
    }

    private fun emit(data: ByteArray, clock: Long, key: Boolean) {
        sample(track ?: return, TsSample(clock, clock, data, key, false))
    }

    // ---- vídeo ----

    /** Uma imagem nova começa em [clock]: a anterior sai, se ainda não saiu. */
    private fun begin(clock: Long) {
        if (unit.isNotEmpty() && unitTime != clock) picture()
        unitTime = clock
    }

    private fun nal(clock: Long, data: ByteArray, key: Boolean) {
        begin(clock)
        unit += CodecData.START
        unit += data
        if (key) unitKey = true
    }

    /** A imagem está completa. Com pacotes perdidos a meio não sai (chegava estragada ao descodificador). */
    private fun picture() {
        if (unit.isNotEmpty() && !unitBroken) {
            val sets = if (unitKey && !hasSets()) format.sets else EMPTY
            emit(CodecData.join(if (sets.isEmpty()) unit else listOf(sets) + unit), unitTime, unitKey)
        }
        unit.clear()
        unitKey = false
        unitBroken = false
    }

    /** A imagem já traz os seus conjuntos de parâmetros. */
    private fun hasSets(): Boolean = unit.any {
        it !== CodecData.START && it.size > 4 && if (format.kind == RtpFormat.HEVC) (u8(it, 0) shr 1) and 63 == 33 else u8(it, 0) and 31 == 7
    }

    private fun h264(p: ByteArray, from: Int, to: Int, clock: Long, marker: Boolean) {
        when (val type = u8(p, from) and 31) {
            in 1..23 -> nal(clock, p.copyOfRange(from, to), type == 5)
            24 -> { // STAP-A: vários NAL num pacote
                var at = from + 1
                while (at + 2 < to) {
                    val n = u16(p, at)
                    at += 2
                    if (n == 0 || at + n > to) break
                    nal(clock, p.copyOfRange(at, at + n), u8(p, at) and 31 == 5)
                    at += n
                }
            }
            28, 29 -> { // FU-A: um NAL partido (o FU-B tem mais 2 bytes no primeiro)
                if (from + 2 >= to) return
                val fu = u8(p, from + 1)
                begin(clock)
                if (fu and 0x80 != 0) {
                    fragment.clear()
                    fragment += byteArrayOf(((u8(p, from) and 0xE0) or (fu and 31)).toByte())
                    fragment += p.copyOfRange(minOf(from + if (type == 29) 4 else 2, to), to)
                } else if (fragment.isNotEmpty()) {
                    fragment += p.copyOfRange(from + 2, to)
                } else {
                    unitBroken = true
                }
                if (fu and 0x40 != 0 && fragment.isNotEmpty()) {
                    nal(clock, CodecData.join(fragment), fu and 31 == 5)
                    fragment.clear()
                }
            }
        }
        if (marker) picture()
    }

    private fun hevc(p: ByteArray, from: Int, to: Int, clock: Long, marker: Boolean) {
        if (from + 2 >= to) return
        fun key(type: Int) = type in 16..21
        when (val type = (u8(p, from) shr 1) and 63) {
            48 -> { // vários NAL num pacote
                var at = from + 2
                while (at + 2 < to) {
                    val n = u16(p, at)
                    at += 2
                    if (n < 2 || at + n > to) break
                    nal(clock, p.copyOfRange(at, at + n), key((u8(p, at) shr 1) and 63))
                    at += n
                }
            }
            49 -> { // um NAL partido
                val fu = u8(p, from + 2)
                begin(clock)
                if (fu and 0x80 != 0) {
                    fragment.clear()
                    fragment += byteArrayOf(((u8(p, from) and 0x81) or ((fu and 63) shl 1)).toByte(), p[from + 1])
                }
                if (fragment.isEmpty()) {
                    unitBroken = true
                } else {
                    fragment += p.copyOfRange(from + 3, to)
                    if (fu and 0x40 != 0) {
                        nal(clock, CodecData.join(fragment), key(fu and 63))
                        fragment.clear()
                    }
                }
            }
            in 0..47 -> nal(clock, p.copyOfRange(from, to), key(type))
        }
        if (marker) picture()
    }

    private fun mpeg2(p: ByteArray, from: Int, to: Int, clock: Long, marker: Boolean) {
        if (from + 4 >= to) return
        begin(clock)
        unit += p.copyOfRange(minOf(from + if (u8(p, from) and 4 != 0) 8 else 4, to), to)
        // Uma imagem I: pode-se começar nela.
        if (u8(p, from + 2) and 7 == 1) unitKey = true
        if (marker) picture()
    }

    // ---- áudio ----

    /** AAC em RFC 3640: os tamanhos dos blocos à frente, e depois os blocos (ou um bloco partido por vários pacotes). */
    private fun aac(p: ByteArray, from: Int, to: Int, clock: Long, marker: Boolean) {
        val config = format.aac ?: return
        if (from + 2 > to) return
        val bits = u16(p, from)
        val headers = from + 2
        val one = format.sizeLength + format.indexLength
        if (one <= 0 || headers + (bits + 7) / 8 > to) return
        var at = headers + (bits + 7) / 8
        var bit = headers * 8
        for (i in 0 until bits / one) {
            var size = 0
            repeat(format.sizeLength) {
                size = (size shl 1) or ((u8(p, bit / 8) shr (7 - bit % 8)) and 1)
                bit++
            }
            bit += format.indexLength
            if (at + size > to) {
                fragment += p.copyOfRange(at, to)
                if (marker || fragment.sumOf { it.size } >= size) {
                    val whole = CodecData.join(fragment)
                    fragment.clear()
                    if (whole.size == size) emit(CodecData.adts(config, whole, 0, size), clock, true)
                }
                return
            }
            if (size > 0) emit(CodecData.adts(config, p, at, size), (clock + i * 1024L * 90_000 / format.clock) and MASK_33, true)
            at += size
        }
    }

    /** AAC em LATM (RFC 6416): com a configuração no SDP, o comprimento e o bloco; sem ela, vai como um LOAS. */
    private fun latm(p: ByteArray, from: Int, to: Int, clock: Long, marker: Boolean) {
        fragment += p.copyOfRange(from, to)
        if (!marker) return
        val d = CodecData.join(fragment)
        fragment.clear()
        val config = format.aac
        if (config == null) {
            if (d.size < 0x2000) emit(byteArrayOf(0x56, (0xE0 or (d.size shr 8)).toByte(), d.size.toByte()) + d, clock, true)
            return
        }
        var at = 0
        var size = 0
        while (at < d.size) {
            val n = u8(d, at++)
            size += n
            if (n != 255) break
        }
        if (size > 0 && at + size <= d.size) emit(CodecData.adts(config, d, at, size), clock, true)
    }

    private companion object {
        /** Quantos pacotes se guardam à espera de um que falta. */
        const val WAIT = 24
        const val MAX_AHEAD = 3000
        const val MASK_33 = (1L shl 33) - 1
        /** O instante zero: dez segundos, para um acerto para trás não passar do zero. */
        const val START = 90_000L * 10
        const val MAX_OFFSET = 90_000L * 8
        val EMPTY = ByteArray(0)
    }
}
