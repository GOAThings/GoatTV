package cc.slokker.itv.media.net

import cc.slokker.itv.data.Md5
import cc.slokker.itv.media.CodecData
import cc.slokker.itv.media.CodecData.u16
import cc.slokker.itv.media.CodecData.u8
import cc.slokker.itv.media.TsMuxer
import kotlin.io.encoding.Base64
import kotlin.time.TimeSource

/** Onde o servidor manda de: em UDP, um pacote para lá abre o caminho nos routers. [track]: o par de portas a usar. */
class RtspPunch(val track: Int, val host: String, val port: Int)

/**
 * Um canal RTSP visto de quem o recebe: só o protocolo, sem rede. Quem o usa abre a ligação a [net], manda o que
 * [send] disser, entrega o que chegar a [feed] e recebe um MPEG-TS em [media].
 *
 * Primeiro pede-se tudo pela mesma ligação (TCP, "interleaved"), que passa em qualquer rede. Um servidor que só mande
 * por UDP responde que não: [needsUdp], e quem o usa volta a ligar com [udpPorts] (uma porta par por faixa, com a
 * seguinte para o RTCP), entrega os pacotes a [feedUdp] e manda um para cada [punches].
 * [tick] chama-se de vez em quando (uma vez por segundo chega): mantém a sessão viva.
 */
class RtspClient(
    url: String,
    private val userAgent: String,
    private val udpPorts: List<Int>,
    private val send: (ByteArray) -> Unit,
    private val media: (ByteArray) -> Unit,
) {
    val net: NetAddress
    private val address: String
    private val user: String?
    private val password: String

    private val created = TimeSource.Monotonic.markNow()
    private fun now(): Long = created.elapsedNow().inWholeMilliseconds

    private var pending = ByteArray(64 * 1024)
    private var length = 0

    private class Request(val method: String, val uri: String, val headers: List<Pair<String, String>>, val done: (Response) -> Unit) {
        var number = 0
        var tries = 0
    }

    private class Response(val code: Int, val headers: Map<String, String>, val body: String)

    private var sequence = 0
    private var request: Request? = null
    private var challenge: String? = null
    private var session: String? = null
    private var keepAliveMs = 30_000L
    private var lastRequest = 0L
    private var publicMethods = ""

    private var base = ""
    private var tracks: List<RtpTrack> = emptyList()
    private var setup = 0
    private val ready = ArrayList<RtpTrack>()

    /** A faixa de cada canal da ligação (o canal par é o RTP, o seguinte o RTCP). */
    private val channels = HashMap<Int, RtpTrack>()
    private val muxer = TsMuxer(media)
    private var reference: RtpTrack? = null
    private var firstAt = -1L

    /** Porque é que o canal não toca (o servidor recusou, um formato que não se lê…). */
    var failure: String? = null
        private set

    /** O servidor não manda pela mesma ligação: só por UDP. */
    var needsUdp = false
        private set

    /** O servidor mandou para outro endereço. */
    var redirect: String? = null
        private set
    var ended = false
        private set
    var playing = false
        private set

    /** Há faixas de imagem ou som que não se leem (as outras tocam). */
    var skippedTracks = false
        private set

    /** O servidor quer uma palavra-passe, ou a que se deu não serve. */
    var unauthorized = false
        private set
    var punches: List<RtspPunch> = emptyList()
        private set

    init {
        val text = url.trim()
        val scheme = text.substringBefore("://").lowercase()
        val rest = text.substringAfter("://")
        val authority = rest.substringBefore('/').substringBefore('?')
        val info = if ('@' in authority) authority.substringBeforeLast('@') else null
        val hostPort = authority.substringAfterLast('@')
        // Um IPv6 vem entre parênteses retos.
        val six = hostPort.startsWith("[")
        val host = if (six) hostPort.substring(1).substringBefore(']') else hostPort.substringBefore(':')
        val port = (if (six) hostPort.substringAfter("]:", "") else hostPort.substringAfter(':', "")).toIntOrNull()
        net = NetAddress(host, port ?: if (scheme == "rtsps") 322 else 554, scheme == "rtsps")
        user = info?.substringBefore(':')?.let(::percentDecoded)
        password = info?.substringAfter(':', "")?.let(::percentDecoded) ?: ""
        // A palavra-passe não vai nos pedidos.
        address = scheme + "://" + hostPort + rest.substring(authority.length)
    }

    /** A ligação abriu. */
    fun start() = ask(Request("OPTIONS", address, emptyList()) { r ->
        publicMethods = r.headers["public"].orEmpty()
        describe()
    })

    fun tick() {
        if (playing && request == null && now() - lastRequest > keepAliveMs) {
            ask(Request(if ("GET_PARAMETER" in publicMethods) "GET_PARAMETER" else "OPTIONS", base, emptyList()) {})
        }
    }

    /** O pedido de sair (quem usa fecha a ligação logo a seguir). */
    fun stop() {
        if (session != null) write(Request("TEARDOWN", base, emptyList()) {}.also { it.number = ++sequence })
    }

    fun feed(data: ByteArray, off: Int, len: Int) {
        if (length + len > pending.size) pending = pending.copyOf(maxOf(pending.size * 2, length + len))
        data.copyInto(pending, length, off, off + len)
        length += len
        var at = 0
        while (failure == null && redirect == null) {
            val n = next(at)
            if (n <= 0) break
            at += n
        }
        if (at > 0) {
            pending.copyInto(pending, 0, at, length)
            length -= at
        }
    }

    /** Um pacote UDP da faixa [track] (pela ordem das portas dadas); [control]: o da porta do RTCP. */
    fun feedUdp(track: Int, control: Boolean, data: ByteArray, len: Int) {
        val t = channels[track * 2] ?: return
        if (control) report(t, data, 0, len) else t.packet(data, 0, len)
    }

    // ---- a ligação ----

    /** A peça seguinte do que chegou (um pacote, uma resposta): quantos bytes leva, ou 0 se ainda não está toda. */
    private fun next(at: Int): Int {
        if (length - at < 4) return 0
        if (pending[at] == '$'.code.toByte()) {
            val size = u16(pending, at + 2)
            if (length - at < 4 + size) return 0
            val channel = u8(pending, at + 1)
            val t = channels[channel]
            if (t != null) t.packet(pending, at + 4, size) else channels[channel - 1]?.let { report(it, pending, at + 4, size) }
            return 4 + size
        }
        // O texto até à linha vazia, e o corpo.
        var end = -1
        for (i in at..length - 4) {
            if (pending[i] == CR && pending[i + 1] == LF && pending[i + 2] == CR && pending[i + 3] == LF) {
                end = i + 4
                break
            }
        }
        if (end < 0) {
            if (length - at > 256 * 1024) failure = "not an RTSP server"
            return 0
        }
        val lines = pending.decodeToString(at, end).split("\r\n")
        val headers = LinkedHashMap<String, String>()
        for (l in lines.drop(1)) {
            if (':' !in l) continue
            val name = l.substringBefore(':').trim().lowercase()
            val value = l.substringAfter(':').trim()
            // Dois WWW-Authenticate (Basic e Digest): ficam os dois, um por linha.
            headers[name] = headers[name]?.let { "$it\n$value" } ?: value
        }
        val size = headers["content-length"]?.substringBefore('\n')?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        if (length - end < size) return 0
        val body = pending.decodeToString(end, end + size)
        val first = lines[0].trim()
        when {
            first.startsWith("RTSP/") -> answer(Response(first.split(' ').getOrNull(1)?.toIntOrNull() ?: 0, headers, body))
            // Um pedido do servidor (OPTIONS, SET_PARAMETER, ANNOUNCE): diz-se que sim.
            "RTSP/" in first -> send("RTSP/1.0 200 OK\r\nCSeq: ${headers["cseq"].orEmpty()}\r\n\r\n".encodeToByteArray())
            else -> failure = "not an RTSP server"
        }
        return end + size - at
    }

    private fun ask(r: Request) {
        request = r
        r.number = ++sequence
        write(r)
    }

    private fun write(r: Request) {
        lastRequest = now()
        val text = StringBuilder("${r.method} ${r.uri} RTSP/1.0\r\nCSeq: ${r.number}\r\nUser-Agent: $userAgent\r\n")
        session?.let { text.append("Session: ").append(it).append("\r\n") }
        authorization(r)?.let { text.append("Authorization: ").append(it).append("\r\n") }
        for ((k, v) in r.headers) text.append(k).append(": ").append(v).append("\r\n")
        send(text.append("\r\n").toString().encodeToByteArray())
    }

    private fun answer(r: Response) {
        val asked = request ?: return
        // A resposta de um pedido já deixado.
        r.headers["cseq"]?.toIntOrNull()?.let { if (it != asked.number) return }
        if (r.code == 100) return
        r.headers["session"]?.let { s ->
            session = s.substringBefore(';').trim()
            s.substringAfter("timeout=", "").takeWhile { it.isDigit() }.toLongOrNull()?.let { keepAliveMs = (it * 500).coerceIn(5_000, 60_000) }
        }
        if (r.code == 401 && asked.tries == 0) {
            val offered = r.headers["www-authenticate"]?.lines().orEmpty()
            challenge = offered.firstOrNull { it.startsWith("Digest", ignoreCase = true) } ?: offered.firstOrNull { it.startsWith("Basic", ignoreCase = true) }
            if (user != null && challenge != null) {
                asked.tries++
                ask(asked)
                return
            }
        }
        request = null
        if (r.code == 401 || r.code == 403) unauthorized = true
        asked.tries = 0
        asked.done(r)
    }

    private fun authorization(r: Request): String? {
        val c = challenge ?: return null
        val u = user ?: return null
        if (c.startsWith("Basic", ignoreCase = true)) return "Basic " + Base64.encode("$u:$password".encodeToByteArray())
        fun field(name: String): String? =
            Regex("(?:^|[ ,])$name=(?:\"([^\"]*)\"|([^ ,]+))", RegexOption.IGNORE_CASE).find(c)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
        val realm = field("realm").orEmpty()
        val nonce = field("nonce").orEmpty()
        val a1 = md5("$u:$realm:$password")
        val a2 = md5("${r.method}:${r.uri}")
        val start = "Digest username=\"$u\", realm=\"$realm\", nonce=\"$nonce\", uri=\"${r.uri}\", "
        val opaque = field("opaque")?.let { ", opaque=\"$it\"" }.orEmpty()
        if (field("qop")?.split(',')?.any { it.trim() == "auth" } == true) {
            val nc = r.number.toString(16).padStart(8, '0')
            val cnonce = md5("$nonce${r.number}").take(16)
            return start + "response=\"${md5("$a1:$nonce:$nc:$cnonce:auth:$a2")}\", qop=auth, nc=$nc, cnonce=\"$cnonce\"$opaque"
        }
        return start + "response=\"${md5("$a1:$nonce:$a2")}\"$opaque"
    }

    // ---- os passos ----

    private fun describe() = ask(Request("DESCRIBE", address, listOf("Accept" to "application/sdp")) { r ->
        when {
            r.code in 300..399 && r.headers["location"] != null -> redirect = r.headers["location"]
            r.code != 200 -> failure = "RTSP ${r.code} on DESCRIBE"
            else -> described(r)
        }
    })

    private fun described(r: Response) {
        base = (r.headers["content-base"] ?: r.headers["content-location"])?.takeIf { "://" in it } ?: address
        val (formats, skipped) = RtpFormat.parse(r.body, base)
        skippedTracks = skipped
        // Uma faixa em MPEG-TS traz tudo; senão, uma de imagem e as de som.
        val chosen = formats.filter { it.kind == RtpFormat.TS }.take(1).ifEmpty {
            formats.filter { it.isVideo }.take(1) + formats.filter { !it.isVideo }.take(MAX_SOUNDS)
        }
        tracks = chosen.map { f -> RtpTrack(f, muxer::onSample, media, ::sinceFirstPacket) }
        if (tracks.isEmpty()) failure = "RTSP without a format GoatCore reads" else setupNext()
    }

    private fun sinceFirstPacket(): Long {
        if (firstAt < 0) firstAt = now()
        return now() - firstAt
    }

    private fun setupNext() {
        val i = setup++
        val t = tracks.getOrNull(i) ?: return play()
        val udp = udpPorts.isNotEmpty()
        if (udp && i >= udpPorts.size) return play()
        val transport = if (udp) "RTP/AVP;unicast;client_port=${udpPorts[i]}-${udpPorts[i] + 1}" else "RTP/AVP/TCP;unicast;interleaved=${i * 2}-${i * 2 + 1}"
        ask(Request("SETUP", t.format.control, listOf("Transport" to transport)) { r ->
            val answered = r.headers["transport"].orEmpty()
            val refusesTcp = r.code == 461 || r.code == 200 && "TCP" !in answered.uppercase() && "interleaved" !in answered
            when {
                !udp && refusesTcp -> {
                    needsUdp = true
                    failure = "RTSP only over UDP"
                }
                r.code == 200 -> {
                    val channel = if (udp) i * 2 else answered.substringAfter("interleaved=", "").takeWhile { it.isDigit() }.toIntOrNull() ?: (i * 2)
                    channels[channel] = t
                    ready += t
                    if (udp) answered.substringAfter("server_port=", "").takeWhile { it.isDigit() }.toIntOrNull()?.let { p ->
                        punches = punches + RtspPunch(i, answered.substringAfter("source=", "").substringBefore(';').trim().ifEmpty { net.host }, p)
                    }
                    setupNext()
                }
                // Uma faixa recusada não leva as outras.
                i < tracks.lastIndex || ready.isNotEmpty() -> setupNext()
                else -> failure = "RTSP ${r.code} on SETUP"
            }
        })
    }

    private fun play() {
        for ((i, t) in ready.withIndex()) t.track = t.format.track(PID + i)
        muxer.onTracks(ready.mapNotNull { it.track })
        ask(Request("PLAY", base, listOf("Range" to "npt=0.000-")) { r ->
            if (r.code == 200) played(r) else failure = "RTSP ${r.code} on PLAY"
        })
    }

    private fun played(r: Response) {
        playing = true
        // O instante zero de cada faixa: "url=…;seq=…;rtptime=…", uma por vírgula.
        for (part in r.headers["rtp-info"]?.split(',').orEmpty()) {
            val time = part.substringAfter("rtptime=", "").takeWhile { it.isDigit() }.toLongOrNull() ?: continue
            val url = part.substringAfter("url=", "").substringBefore(';').trim().trim('"')
            val t = ready.firstOrNull { it.format.control == url }
                ?: ready.firstOrNull { url.isNotEmpty() && it.format.control.substringAfterLast('/') == url.substringAfterLast('/') }
            t?.startTime = time
        }
        // Só serve se todas o disserem (senão umas contavam do zero do servidor e outras do primeiro pacote).
        if (ready.any { it.startTime == null }) ready.forEach { it.startTime = null }
    }

    private fun report(t: RtpTrack, d: ByteArray, off: Int, len: Int) {
        if (t.report(d, off, len)) ended = true
        if (t.origin == null) return
        val r = reference ?: t.also { reference = it }
        t.syncTo(r)
    }

    private fun md5(s: String): String = Md5.digest(s.encodeToByteArray()).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun percentDecoded(s: String): String {
        val out = ArrayList<Byte>()
        val b = s.encodeToByteArray()
        var i = 0
        while (i < b.size) {
            val v = if (b[i] == '%'.code.toByte() && i + 2 < b.size) b.decodeToString(i + 1, i + 3).toIntOrNull(16) else null
            if (v != null) {
                out += v.toByte()
                i += 3
            } else {
                out += b[i++]
            }
        }
        return out.toByteArray().decodeToString()
    }

    companion object {
        private const val CR: Byte = 13
        private const val LF: Byte = 10
        private const val PID = 0x100
        private const val MAX_SOUNDS = 4

        fun handles(url: String): Boolean = url.startsWith("rtsp://", ignoreCase = true) || url.startsWith("rtsps://", ignoreCase = true)
    }
}
