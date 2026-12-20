package cc.slokker.itv.media

import cc.slokker.itv.media.net.RtmpAddress
import cc.slokker.itv.media.net.RtmpClient
import cc.slokker.itv.media.net.RtspClient
import platform.Foundation.NSData

/** O RTMP e o RTSP do núcleo para o Swift (LiveSocketReader): a rede é dele, o protocolo é daqui. */
object AppleNet {
    fun isRtmp(url: String): Boolean = RtmpAddress.handles(url)

    fun isRtsp(url: String): Boolean = RtspClient.handles(url)

    /** Quantas formas tem o endereço de se partir em aplicação e canal (ver [RtmpAddress.candidates]). */
    fun rtmpForms(url: String): Int = RtmpAddress.candidates(url).size
}

/** O que se junta de umas chamadas para se entregar numa só. */
private class Pile {
    private val parts = ArrayList<ByteArray>()

    fun add(b: ByteArray) {
        parts += b
    }

    fun take(): NSData? {
        if (parts.isEmpty()) return null
        val out = CodecData.join(parts)
        parts.clear()
        return AppleMedia.data(out)
    }
}

/**
 * Uma ligação RTMP: depois de [start] e de cada [feed], o Swift manda o que houver em [outgoing] e toca o que houver em
 * [received] (um FLV). Tudo na mesma thread.
 */
class AppleRtmp(url: String, form: Int) {
    private val address = RtmpAddress.candidates(url)[form]
    private val sent = Pile()
    private val media = Pile()
    private val client = RtmpClient(address, send = sent::add, media = media::add)

    val host: String get() = address.net.host
    val port: Int get() = address.net.port
    val tls: Boolean get() = address.net.tls
    val failure: String? get() = client.failure
    val ended: Boolean get() = client.ended

    fun start() = client.start()

    fun feed(data: NSData) {
        val b = AppleMedia.bytes(data)
        client.feed(b, 0, b.size)
    }

    fun outgoing(): NSData? = sent.take()

    fun received(): NSData? = media.take()
}

/**
 * Uma ligação RTSP, como a [AppleRtmp] (o que sai de [received] é um MPEG-TS). [ports]: as portas UDP, uma por faixa, só
 * depois de o servidor dizer que não manda pela mesma ligação ([needsUdp]).
 */
class AppleRtsp(url: String, userAgent: String, ports: List<Int>) {
    private val sent = Pile()
    private val media = Pile()
    private val client = RtspClient(url, userAgent, ports, send = sent::add, media = media::add)

    val host: String get() = client.net.host
    val port: Int get() = client.net.port
    val tls: Boolean get() = client.net.tls
    val failure: String? get() = client.failure
    val ended: Boolean get() = client.ended
    val playing: Boolean get() = client.playing
    val needsUdp: Boolean get() = client.needsUdp
    val redirect: String? get() = client.redirect
    val skippedTracks: Boolean get() = client.skippedTracks

    /** Para onde mandar um pacote que abra o caminho no router: quantos são e cada um. */
    val punches: Int get() = client.punches.size

    fun punchTrack(i: Int): Int = client.punches[i].track

    fun punchHost(i: Int): String = client.punches[i].host

    fun punchPort(i: Int): Int = client.punches[i].port

    fun start() = client.start()

    fun tick() = client.tick()

    fun stop() = client.stop()

    fun feed(data: NSData) {
        val b = AppleMedia.bytes(data)
        client.feed(b, 0, b.size)
    }

    fun feedUdp(track: Int, control: Boolean, data: NSData) {
        val b = AppleMedia.bytes(data)
        client.feedUdp(track, control, b, b.size)
    }

    fun outgoing(): NSData? = sent.take()

    fun received(): NSData? = media.take()
}
