package cc.slokker.itv.media

/**
 * Os segmentos de um HLS com SAMPLE-AES (ou SAMPLE-AES-CTR) e a chave às claras, decifrados: um TS ou áudio
 * empacotado pelo [SampleAes], um fMP4 pelo [Cenc] (com a chave da playlist, seja qual for o KID que ele diga). Um
 * objeto por faixa da playlist: guarda o `moov` de um segmento para os seguintes.
 */
class HlsSampleCipher {
    private val chunks = ArrayList<ByteArray>()
    private val ts = SampleAes { chunks += it }
    private var key = ByteArray(0)
    private val cenc = Cenc({ key })

    /** Porque é que não se decifra (uma cifra que não se conhece), ou null. */
    val unsupported: String? get() = cenc.unsupported

    /** O segmento inteiro [segment] (o de inicialização à frente, se mudou), às claras. */
    fun process(segment: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        if (!key.contentEquals(this.key)) {
            this.key = key
            cenc.forgetKeys()
        }
        if (Mp4Demuxer.looksLike(segment, segment.size)) {
            cenc.defaultIv = iv
            cenc.process(segment)
            return segment
        }
        chunks.clear()
        ts.process(segment, key, iv)
        return CodecData.join(chunks)
    }
}

/**
 * Decifra os segmentos de um HLS com `METHOD=SAMPLE-AES` e chave entregue às claras (KEYFORMAT "identity"): só as
 * imagens e os blocos de som vêm cifrados, por dentro do TS (ou do áudio empacotado). Cada segmento volta a ser um TS
 * normal. Com FairPlay (a chave só dentro do sistema da Apple) não há chave para dar a isto.
 *
 * As regras ("MPEG-2 Stream Encryption Format for HTTP Live Streaming", Apple):
 * - H.264: só os NAL 1 e 5 com mais de 48 bytes; 32 bytes em claro e depois 1 bloco cifrado em cada 10 (AES-128-CBC,
 *   a começar do IV em cada NAL); os bytes de "emulation prevention" tiram-se antes de decifrar;
 * - AAC, AC-3 e E-AC-3: em cada bloco, o cabeçalho e 16 bytes em claro, e o resto em blocos inteiros cifrados.
 */
class SampleAes(private val out: (ByteArray) -> Unit) : TsListener {
    private val muxer = TsMuxer(out)
    private val buffer = ArrayList<ByteArray>()
    private var aes: Aes? = null
    private var keyBytes = ByteArray(0)
    private var iv = ByteArray(16)
    private var readers = HashMap<Int, AudioFrameReader>()

    /** Um segmento inteiro [segment], cifrado com [key] e [iv]: o TS decifrado sai por [out]. */
    fun process(segment: ByteArray, key: ByteArray, iv: ByteArray) {
        if (aes == null || !key.contentEquals(keyBytes)) {
            aes = Aes(key)
            keyBytes = key.copyOf()
        }
        this.iv = iv
        readers.clear()
        if (PackedAudioDemuxer.looksLike(segment)) {
            packed.feed(segment)
        } else {
            // Um demuxer por segmento: os contadores de cada um começam onde o servidor quis.
            val d = TsDemuxer(this)
            d.feed(segment, 0, segment.size)
            d.flush()
        }
    }

    private val packed = PackedAudioDemuxer(this)

    override fun onTracks(tracks: List<TsTrack>) = muxer.onTracks(tracks)

    override fun onSample(track: TsTrack, sample: TsSample) {
        val data = when (track.codec) {
            Codec.H264 -> h264(sample.data)
            Codec.AAC_ADTS, Codec.AC3, Codec.EAC3 -> sound(track, sample.data)
            else -> sample.data
        }
        muxer.onSample(track, TsSample(sample.pts, sample.dts, data, sample.randomAccess, sample.discontinuity, sample.corrupt, sample.lostNonReference))
    }

    private fun sound(track: TsTrack, data: ByteArray): ByteArray {
        val a = aes ?: return data
        val reader = readers.getOrPut(track.pid) { AudioFrameReader(track.codec) }
        for (f in reader.rawFrames(data)) {
            // O cabeçalho ADTS (7 bytes, ou 9 com CRC) não conta para os 16 em claro; no AC-3 contam desde a sincronização.
            val header = if (track.codec == Codec.AAC_ADTS) (if (data[f.offset + 1].toInt() and 1 == 0) 9 else 7) else 0
            val from = f.offset + header + 16
            val blocks = (f.offset + f.size - from) / 16
            if (blocks > 0) a.cbcDecrypt(iv.copyOf(), data, from, blocks)
        }
        return data
    }

    private fun h264(d: ByteArray): ByteArray {
        val a = aes ?: return d
        buffer.clear()
        var i = start(d, 0)
        if (i < 0) return d
        while (i < d.size) {
            val next = start(d, i).let { if (it < 0) d.size + 3 else it }
            // O NAL acaba antes do código seguinte (3 bytes, e o zero a mais de um código de 4).
            var end = minOf(next - 3, d.size)
            if (next <= d.size) while (end > i && d[end - 1].toInt() == 0) end--
            if (end > i) {
                buffer += CodecData.START
                buffer += nal(a, d, i, end)
            }
            i = next
        }
        return CodecData.join(buffer)
    }

    private fun nal(a: Aes, d: ByteArray, from: Int, to: Int): ByteArray {
        val type = d[from].toInt() and 0x1F
        if (to - from <= 48 || type != 1 && type != 5) return d.copyOfRange(from, to)
        val n = unescape(d, from, to)
        val v = iv.copyOf()
        var at = 32
        while (n.size - at > 16) {
            a.cbcDecrypt(v, n, at, 1)
            at += 160
        }
        return n
    }

    private fun unescape(d: ByteArray, from: Int, to: Int): ByteArray {
        val o = ByteArray(to - from)
        var n = 0
        var zeros = 0
        for (i in from until to) {
            val b = d[i].toInt()
            if (zeros >= 2 && b == 3) {
                zeros = 0
                continue
            }
            zeros = if (b == 0) zeros + 1 else 0
            o[n++] = d[i]
        }
        return if (n == o.size) o else o.copyOf(n)
    }

    /** O primeiro byte depois do código de início (00 00 01) seguinte a partir de [from], ou -1. */
    private fun start(d: ByteArray, from: Int): Int {
        var i = from
        while (i + 3 <= d.size) {
            if (d[i].toInt() == 0 && d[i + 1].toInt() == 0 && d[i + 2].toInt() == 1) return i + 3
            i++
        }
        return -1
    }
}
