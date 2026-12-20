package cc.slokker.itv.media.net

import cc.slokker.itv.media.CodecData
import cc.slokker.itv.media.CodecData.u24
import cc.slokker.itv.media.CodecData.u32
import cc.slokker.itv.media.CodecData.u8

/** Uma ligação de rede que o motor pede à plataforma: a máquina, a porta e se vai por TLS. */
class NetAddress(val host: String, val port: Int, val tls: Boolean)

/**
 * O endereço de um canal RTMP partido no que o protocolo quer: a aplicação (`app`) e o canal (`playpath`). O endereço
 * não diz onde acaba uma e começa o outro, e cada servidor tem a sua ideia: [candidates] dá as formas possíveis, pela
 * ordem em que se tentam (a do librtmp, que o VLC também usa, e depois as outras). As listas antigas juntam opções
 * depois de um espaço (`playpath=… swfUrl=… pageUrl=…`): valem mais do que o endereço.
 */
class RtmpAddress private constructor(
    val net: NetAddress,
    val app: String,
    val playPath: String,
    val tcUrl: String,
    val swfUrl: String?,
    val pageUrl: String?,
) {
    companion object {
        fun handles(url: String): Boolean = url.startsWith("rtmp://", ignoreCase = true) || url.startsWith("rtmps://", ignoreCase = true)

        fun candidates(url: String): List<RtmpAddress> {
            val parts = url.trim().split(' ').filter { it.isNotBlank() }
            val address = parts.firstOrNull() ?: return emptyList()
            val options = HashMap<String, String>()
            for (p in parts.drop(1)) if ('=' in p) options[p.substringBefore('=').lowercase()] = p.substringAfter('=')
            val scheme = address.substringBefore("://").lowercase()
            val rest = address.substringAfter("://")
            val authority = rest.substringBefore('/').substringAfterLast('@')
            val path = rest.substringAfter('/', "")
            val tls = scheme == "rtmps"
            // Um IPv6 vem entre parênteses retos.
            val host: String
            val portText: String
            if (authority.startsWith("[")) {
                host = authority.substring(1).substringBefore(']')
                portText = authority.substringAfter("]:", "")
            } else {
                host = authority.substringBefore(':')
                portText = authority.substringAfter(':', "")
            }
            if (host.isEmpty()) return emptyList()
            val net = NetAddress(host, portText.toIntOrNull() ?: if (tls) 443 else 1935, tls)
            // As barras da query não contam (há canais com "?token=a/b").
            val plain = path.substringBefore('?')
            val query = path.substring(plain.length)
            val names = plain.split('/')
            val splits = LinkedHashSet<Pair<String, String>>()
            fun split(n: Int) {
                if (n in 1 until names.size) splits += names.take(n).joinToString("/") to names.drop(n).joinToString("/") + query
            }
            // "app/mp4:ficheiro": o prefixo diz onde começa o canal.
            val prefixed = names.indexOfFirst { it.startsWith("mp4:") || it.startsWith("flv:") || it.startsWith("mp3:") }
            if (prefixed > 0) split(prefixed)
            if (names.size > 2) split(2)
            split(1)
            split(names.size - 1)
            if (splits.isEmpty()) splits += plain to query
            return splits.map { (app, play) ->
                val a = options["app"] ?: app
                val p = options["playpath"] ?: play.let { if (it.endsWith(".flv") && '?' !in it) it.removeSuffix(".flv") else it }
                val shown = if (':' in host) "[$host]" else host
                RtmpAddress(net, a, p, options["tcurl"] ?: "$scheme://$shown:${net.port}/$a", options["swfurl"] ?: options["swfvfy"], options["pageurl"])
            }
        }
    }
}

/**
 * Um canal RTMP visto de quem o recebe: só o protocolo, sem rede. Quem o usa abre a ligação a [RtmpAddress.net],
 * manda o que [send] disser, entrega o que chegar a [feed], e recebe um FLV em [media] (que o StreamDemuxer lê).
 * [failure] diz porque o servidor recusou; [ended], que o canal acabou.
 */
class RtmpClient(private val address: RtmpAddress, private val send: (ByteArray) -> Unit, private val media: (ByteArray) -> Unit) {
    private class Chunk {
        var time = 0L
        var delta = 0L
        var size = 0
        var type = 0
        var stream = 0
        var extended = false
        var body = ByteArray(0)
        var filled = 0
    }

    private var pending = ByteArray(64 * 1024)
    private var length = 0
    private var handshake = 0
    private val chunks = HashMap<Int, Chunk>()
    private var inChunkSize = 128
    private var outChunkSize = 128
    private var received = 0L
    private var acked = 0L
    private var window = 2_500_000L
    private var mediaHeader = false

    var failure: String? = null
        private set
    var ended = false
        private set
    /** O servidor já mandou o canal. */
    var playing = false
        private set

    /** A ligação abriu: o aperto de mão. */
    fun start() {
        val hello = ByteArray(1 + HANDSHAKE)
        hello[0] = 3
        // Uns bytes quaisquer (o tempo e o zero ficam a 0): o servidor devolve-os.
        var seed = 0x2F6E2B1
        for (i in 9 until hello.size) {
            seed = seed * 1103515245 + 12345
            hello[i] = (seed ushr 16).toByte()
        }
        send(hello)
    }

    fun feed(data: ByteArray, off: Int, len: Int) {
        if (length + len > pending.size) pending = pending.copyOf(maxOf(pending.size * 2, length + len))
        data.copyInto(pending, length, off, off + len)
        length += len
        received += len
        var at = 0
        while (failure == null) {
            val n = when (handshake) {
                0 -> if (length >= 1 + HANDSHAKE) {
                    if (pending[0].toInt() != 3) failure = "not an RTMP server"
                    // O S1 volta como C2.
                    send(pending.copyOfRange(1, 1 + HANDSHAKE))
                    handshake = 1
                    1 + HANDSHAKE
                } else {
                    0
                }
                1 -> if (length - at >= HANDSHAKE) {
                    handshake = 2
                    connect()
                    HANDSHAKE
                } else {
                    0
                }
                else -> chunk(at)
            }
            if (n <= 0) break
            at += n
        }
        if (at > 0) {
            pending.copyInto(pending, 0, at, length)
            length -= at
        }
        if (handshake == 2 && received - acked > window / 2) {
            acked = received
            control(3, int32(received))
        }
    }

    /** Um pedaço a partir de [from]: quantos bytes leva, ou 0 se ainda não chegou todo. */
    private fun chunk(from: Int): Int {
        var at = from
        if (length - at < 1) return 0
        val b = u8(pending, at++)
        val format = b shr 6
        val id = when (val low = b and 0x3F) {
            0 -> { if (length - at < 1) return 0; 64 + u8(pending, at++) }
            1 -> { if (length - at < 2) return 0; (64 + u8(pending, at) + u8(pending, at + 1) * 256).also { at += 2 } }
            else -> low
        }
        val header = intArrayOf(11, 7, 3, 0)[format]
        if (length - at < header) return 0
        val known = chunks[id]
        // Um pedaço de uma mensagem já começada continua-a; um cabeçalho novo a meio recomeça (o servidor desistiu da outra).
        var time = 0L
        var size = known?.size ?: 0
        var type = known?.type ?: 0
        var stream = known?.stream ?: 0
        if (format < 3) time = u24(pending, at).toLong()
        if (format < 2) {
            size = u24(pending, at + 3)
            type = u8(pending, at + 6)
        }
        if (format == 0) stream = u8(pending, at + 7) or (u8(pending, at + 8) shl 8) or (u8(pending, at + 9) shl 16) or (u8(pending, at + 10) shl 24)
        at += header
        val extended = if (format < 3) time == 0xFFFFFFL else known?.extended == true
        if (extended) {
            if (length - at < 4) return 0
            time = u32(pending, at)
            at += 4
        }
        val starting = known == null || known.filled == 0 || format < 3
        val filled = if (starting) 0 else known!!.filled
        val take = minOf(inChunkSize, size - filled)
        if (size > MAX_MESSAGE) {
            failure = "RTMP message too big"
            return 0
        }
        if (length - at < take) return 0
        val c = known ?: Chunk().also { chunks[id] = it }
        if (starting) {
            when (format) {
                0 -> { c.time = time; c.delta = 0 }
                1, 2 -> { c.delta = time; c.time += time }
                else -> c.time += c.delta
            }
            c.size = size
            c.type = type
            c.stream = stream
            c.extended = extended
            c.body = ByteArray(size)
            c.filled = 0
        }
        pending.copyInto(c.body, c.filled, at, at + take)
        c.filled += take
        at += take
        if (c.filled >= c.size) {
            c.filled = 0
            message(c.type, c.time, c.body)
        }
        return at - from
    }

    private fun message(type: Int, time: Long, d: ByteArray) {
        when (type) {
            1 -> if (d.size >= 4) inChunkSize = (u32(d, 0) and 0x7FFFFFFF).toInt().coerceIn(1, MAX_MESSAGE)
            4 -> if (d.size >= 6) when (CodecData.u16(d, 0)) {
                // O servidor pergunta se ainda cá estamos: devolve-se a hora dele.
                6 -> control(4, byteArrayOf(0, 7) + d.copyOfRange(2, 6))
                // O fim do canal.
                1 -> if (playing) ended = true
            }
            5 -> if (d.size >= 4) {
                window = u32(d, 0).coerceAtLeast(1024)
                control(5, int32(window))
            }
            8, 9 -> tag(type, time, d, 0, d.size)
            // Os comandos (o 17 é o mesmo, com um byte à frente a dizer AMF0).
            20 -> command(Amf0.read(d, 0))
            17 -> if (d.isNotEmpty()) command(Amf0.read(d, 1))
            22 -> aggregate(time, d)
        }
    }

    /** Várias etiquetas FLV numa mensagem só; os tempos delas contam a partir do da mensagem. */
    private fun aggregate(time: Long, d: ByteArray) {
        var at = 0
        var first = -1L
        while (at + 11 <= d.size) {
            val type = u8(d, at)
            val size = u24(d, at + 1)
            val t = (u24(d, at + 4) or (u8(d, at + 7) shl 24)).toLong()
            if (first < 0) first = t
            if (at + 11 + size > d.size) return
            if (type == 8 || type == 9) tag(type, time + t - first, d, at + 11, size)
            at += 11 + size + 4
        }
    }

    private fun tag(type: Int, time: Long, d: ByteArray, off: Int, size: Int) {
        if (size <= 0) return
        playing = true
        if (!mediaHeader) {
            mediaHeader = true
            media(byteArrayOf('F'.code.toByte(), 'L'.code.toByte(), 'V'.code.toByte(), 1, 5, 0, 0, 0, 9, 0, 0, 0, 0))
        }
        val out = ByteArray(11 + size + 4)
        out[0] = type.toByte()
        put24(out, 1, size)
        put24(out, 4, (time and 0xFFFFFF).toInt())
        out[7] = (time ushr 24).toByte()
        d.copyInto(out, 11, off, off + size)
        int32((11 + size).toLong()).copyInto(out, 11 + size)
        media(out)
    }

    private fun command(values: List<Any?>) {
        val info = values.getOrNull(3) as? Map<*, *>
        val code = info?.get("code") as? String
        when (values.firstOrNull()) {
            "_result" -> when ((values.getOrNull(1) as? Double)?.toInt()) {
                CONNECT -> {
                    // A janela de confirmação e o createStream; o FCSubscribe é o que alguns servidores (Limelight, Wowza antigos) esperam.
                    control(5, int32(2_500_000))
                    send(message(3, 20, 0, Amf0.Writer().value("createStream").value(CREATE).value(null).bytes()))
                    send(message(3, 20, 0, Amf0.Writer().value("FCSubscribe").value(SUBSCRIBE).value(null).value(address.playPath).bytes()))
                }
                CREATE -> {
                    val stream = (values.getOrNull(3) as? Double)?.toInt() ?: 1
                    // -2000: o direto, se o houver; senão o gravado.
                    send(message(8, 20, stream, Amf0.Writer().value("play").value(PLAY).value(null).value(address.playPath).value(-2000.0).bytes()))
                    // Quanto guardamos aqui (ms): sem isto há servidores que não mandam nada.
                    control(4, byteArrayOf(0, 3) + int32(stream.toLong()) + int32(3_000))
                }
            }
            "_error" -> if ((values.getOrNull(1) as? Double)?.toInt() != SUBSCRIBE) failure = "RTMP refused: ${why(info)}"
            "onStatus" -> when {
                code == null -> {}
                code.startsWith("NetStream.Play.Stop") || code.endsWith("UnpublishNotify") || code == "NetStream.Play.Complete" -> ended = true
                code == "NetStream.Play.StreamNotFound" || code.startsWith("NetStream.Failed") || code == "NetStream.Play.Failed" ||
                    info["level"] == "error" -> failure = "RTMP refused: ${why(info)}"
            }
            "close" -> if (playing) ended = true else failure = "RTMP: the server closed the stream"
            // O servidor mede a ligação: responde-se que está feito.
            "_onbwcheck", "onBWCheck" -> send(message(3, 20, 0, Amf0.Writer().value("_result").value(values.getOrNull(1)).value(null).value(0).bytes()))
            // Autenticação de quem publica (Adobe) e as outras chamadas: sem resposta.
        }
    }

    private fun why(info: Map<*, *>?): String =
        listOfNotNull(info?.get("code") as? String, (info?.get("description") as? String)?.take(120)).joinToString(" ").ifEmpty { "unknown" }

    private fun connect() {
        // Pedaços grandes daqui para lá (o que se manda é pouco).
        control(1, int32(4096))
        outChunkSize = 4096
        val args = LinkedHashMap<String, Any?>()
        args["app"] = address.app
        args["flashVer"] = "LNX 11,1,102,55"
        address.swfUrl?.let { args["swfUrl"] = it }
        args["tcUrl"] = address.tcUrl
        args["fpad"] = false
        args["capabilities"] = 239.0
        // O que sabemos tocar, nos números do RTMP: todos os sons e vídeos clássicos, e os do RTMP melhorado.
        args["audioCodecs"] = 3575.0
        args["videoCodecs"] = 252.0
        args["videoFunction"] = 1.0
        address.pageUrl?.let { args["pageUrl"] = it }
        args["objectEncoding"] = 0.0
        send(message(3, 20, 0, Amf0.Writer().value("connect").value(CONNECT).value(args).bytes()))
    }

    /** Uma mensagem de controlo do protocolo (canal 2, stream 0). */
    private fun control(type: Int, body: ByteArray) = send(message(2, type, 0, body))

    /** Uma mensagem inteira, já partida em pedaços. */
    private fun message(chunk: Int, type: Int, stream: Int, body: ByteArray): ByteArray {
        val parts = ArrayList<ByteArray>()
        val h = ByteArray(12)
        h[0] = chunk.toByte()
        put24(h, 4, body.size)
        h[7] = type.toByte()
        for (k in 0 until 4) h[8 + k] = (stream ushr (8 * k)).toByte()
        parts += h
        var at = 0
        while (at < body.size) {
            if (at > 0) parts += byteArrayOf((0xC0 or chunk).toByte())
            val n = minOf(outChunkSize, body.size - at)
            parts += body.copyOfRange(at, at + n)
            at += n
        }
        return CodecData.join(parts)
    }

    private fun put24(d: ByteArray, at: Int, v: Int) {
        d[at] = (v shr 16).toByte()
        d[at + 1] = (v shr 8).toByte()
        d[at + 2] = v.toByte()
    }

    private fun int32(v: Long): ByteArray = ByteArray(4) { (v ushr (24 - 8 * it)).toByte() }

    private companion object {
        const val HANDSHAKE = 1536
        const val MAX_MESSAGE = 16 * 1024 * 1024
        const val CONNECT = 1
        const val CREATE = 2
        const val SUBSCRIBE = 3
        const val PLAY = 4
    }
}
