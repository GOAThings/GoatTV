package cc.slokker.itv.media

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Um TS de `resources/ts` cifrado aqui com SAMPLE-AES (ao contrário do que o [SampleAes] faz) e de novo às claras. */
class SampleAesTest {
    private val key = ByteArray(16) { (it * 11 + 3).toByte() }
    private val iv = ByteArray(16) { (200 - it).toByte() }

    private class Collect : TsListener {
        var tracks: List<TsTrack> = emptyList()
        val samples = ArrayList<Pair<TsTrack, TsSample>>()
        override fun onTracks(tracks: List<TsTrack>) {
            this.tracks = tracks
        }

        override fun onSample(track: TsTrack, sample: TsSample) {
            samples += track to sample
        }

        fun of(codec: Codec) = samples.filter { it.first.codec == codec }.map { it.second }
    }

    private fun demux(d: ByteArray) = Collect().also { c -> TsDemuxer(c).run { feed(d, 0, d.size); flush() } }

    private fun cbcEncrypt(chain: ByteArray, d: ByteArray, at: Int) {
        for (j in 0 until 16) d[at + j] = (d[at + j].toInt() xor chain[j].toInt()).toByte()
        Aes(key).encryptBlock(d, at, d, at)
        d.copyInto(chain, 0, at, at + 16)
    }

    /** Os NAL (sem o código de início) de uma imagem em Annex B. */
    private fun nals(d: ByteArray): List<ByteArray> {
        val starts = (0..d.size - 3).filter { d[it].toInt() == 0 && d[it + 1].toInt() == 0 && d[it + 2].toInt() == 1 }
        return starts.mapIndexed { i, s ->
            var end = starts.getOrNull(i + 1) ?: d.size
            while (end > s + 3 && d[end - 1].toInt() == 0) end--
            d.copyOfRange(s + 3, end)
        }
    }

    private fun escape(d: ByteArray): ByteArray {
        val out = ArrayList<Byte>()
        var zeros = 0
        for (b in d) {
            if (zeros >= 2 && b in 0..3) {
                out += 3
                zeros = 0
            }
            out += b
            zeros = if (b.toInt() == 0) zeros + 1 else 0
        }
        if (zeros > 0) out += 3
        return out.toByteArray()
    }

    private fun encryptVideo(d: ByteArray) = nals(d).fold(ByteArray(0)) { all, n ->
        val type = n[0].toInt() and 31
        val e = if (n.size > 48 && (type == 1 || type == 5)) {
            val chain = iv.copyOf()
            var at = 32
            while (n.size - at > 16) {
                cbcEncrypt(chain, n, at)
                at += 160
            }
            escape(n)
        } else n
        all + byteArrayOf(0, 0, 0, 1) + e
    }

    private fun encryptAudio(codec: Codec, d: ByteArray): ByteArray {
        for (f in AudioFrameReader(codec).rawFrames(d)) {
            var at = f.offset + 16 + if (codec == Codec.AAC_ADTS) 7 else 0
            val chain = iv.copyOf()
            while (at + 16 <= f.offset + f.size) {
                cbcEncrypt(chain, d, at)
                at += 16
            }
        }
        return d
    }

    private fun roundTrip(name: String, audio: Codec) {
        val plain = javaClass.getResourceAsStream("/ts/$name")!!.readBytes()
        val before = demux(plain)
        val parts = ArrayList<ByteArray>()
        val muxer = TsMuxer { parts += it }
        muxer.onTracks(before.tracks)
        for ((t, s) in demux(plain).samples) {
            val data = when (t.codec) {
                Codec.H264 -> encryptVideo(s.data)
                audio -> encryptAudio(audio, s.data)
                else -> s.data
            }
            muxer.onSample(t, TsSample(s.pts, s.dts, data, s.randomAccess, s.discontinuity))
        }
        val encrypted = CodecData.join(parts)
        val wanted = before.of(Codec.H264).flatMap { nals(it.data) }
        assertFalse(demux(encrypted).of(Codec.H264).flatMap { nals(it.data) }.zip(wanted).all { (a, b) -> a.contentEquals(b) })
        val clear = demux(HlsSampleCipher().process(encrypted, key, iv))
        val got = clear.of(Codec.H264).flatMap { nals(it.data) }
        assertEquals(wanted.size, got.size)
        for (i in wanted.indices) assertContentEquals(wanted[i], got[i], "NAL $i")
        assertEquals(before.of(Codec.H264).map { it.pts }, clear.of(Codec.H264).map { it.pts })
        val sound = CodecData.join(before.of(audio).map { it.data })
        assertTrue(sound.isNotEmpty())
        assertContentEquals(sound, CodecData.join(clear.of(audio).map { it.data }))
    }

    @Test
    fun h264ComAac() = roundTrip("h264_aac.ts", Codec.AAC_ADTS)

    @Test
    fun h264ComEac3() = roundTrip("h264_eac3.ts", Codec.EAC3)
}
