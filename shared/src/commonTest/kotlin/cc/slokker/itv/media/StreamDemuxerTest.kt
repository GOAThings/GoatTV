package cc.slokker.itv.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Os contentores que o GoatCore não lê dizem-se logo (outro motor fica com o canal), e os que lê não. */
class StreamDemuxerTest {
    private val none = object : TsListener {
        override fun onTracks(tracks: List<TsTrack>) = Unit
        override fun onSample(track: TsTrack, sample: TsSample) = Unit
    }

    /** Uma caixa MP4 com [type], de [size] bytes no cabeçalho e [body] por dentro. */
    private fun box(type: String, body: ByteArray = ByteArray(0), size: Long = 8L + body.size): ByteArray =
        byteArrayOf((size shr 24).toByte(), (size shr 16).toByte(), (size shr 8).toByte(), size.toByte()) +
            type.encodeToByteArray() + body

    private fun unsupported(vararg chunks: ByteArray): String? {
        val d = StreamDemuxer(none)
        for (c in chunks) d.feed(c, 0, c.size)
        return d.unsupported
    }

    @Test
    fun umMp4InteiroNaoSeLe() {
        // ftyp e o começo de um mdat de 300 MB: diz-se já, sem esperar pelo fim dele.
        val head = box("ftyp", "qt  ".encodeToByteArray() + ByteArray(4)) + box("wide") + box("mdat", ByteArray(64), size = 300_000_000L)
        assertEquals("progressive MP4/MOV (not fragmented)", unsupported(head))
    }

    @Test
    fun umMp4FragmentadoLeSe() {
        assertNull(unsupported(box("ftyp", "iso6".encodeToByteArray() + ByteArray(4)) + box("moof") + box("mdat", ByteArray(16))))
    }

    @Test
    fun matroskaNaoSeLeEFlvSim() {
        assertEquals("Matroska/WebM", unsupported(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(60)))
        assertNull(unsupported("FLV".encodeToByteArray() + byteArrayOf(1, 5, 0, 0, 0, 9) + ByteArray(60)))
    }

    @Test
    fun osContentoresAntigosDizemSeLogo() {
        assertEquals("ASF", unsupported(byteArrayOf(0x30, 0x26, 0xB2.toByte(), 0x75) + ByteArray(60)))
        assertEquals("RealMedia", unsupported(".RMF".encodeToByteArray() + ByteArray(60)))
        assertEquals("NUT", unsupported("nut/multimedia container".encodeToByteArray() + ByteArray(60)))
    }

    @Test
    fun umTsLeSe() {
        val packet = ByteArray(188).also { it[0] = 0x47; it[1] = 0x1F; it[2] = 0xFF.toByte(); it[3] = 0x10 }
        assertNull(unsupported(packet + packet + packet + packet + packet))
    }
}
