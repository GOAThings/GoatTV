@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import cc.slokker.itv.media.net.NetAddress
import cc.slokker.itv.media.net.RtmpAddress
import cc.slokker.itv.media.net.RtmpClient
import cc.slokker.itv.media.net.RtspClient
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Um canal RTMP ou RTSP: as ligações são daqui e o protocolo é o do núcleo partilhado ([RtmpClient], que dá um FLV, e
 * [RtspClient], que dá um TS), o mesmo da Apple. Lê-se como um stream seguido, como os canais em HTTP e em UDP.
 */
class LiveSocketDataSource(private val userAgent: String) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var connection: Connection? = null
    private var chunk: ByteArray? = null
    private var at = 0

    /** Uma ligação a dar: o que chegou sai por [next] (null no fim). */
    private abstract class Connection {
        protected val ready = ArrayDeque<ByteArray>()
        abstract fun next(): ByteArray?
        abstract fun close()
    }

    override fun open(dataSpec: DataSpec): Long {
        val url = dataSpec.uri.toString()
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        connection = if (RtmpAddress.handles(url)) rtmp(url) else rtsp(url)
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val data = chunk ?: (connection ?: throw IOException("closed")).next()?.also { chunk = it; at = 0 } ?: return C.RESULT_END_OF_INPUT
        val n = minOf(length, data.size - at)
        data.copyInto(buffer, offset, at, at + n)
        at += n
        if (at == data.size) chunk = null
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        chunk = null
        connection?.let { c ->
            connection = null
            runCatching { c.close() }
            transferEnded()
        }
    }

    // ---- RTMP ----

    /** O servidor não diz onde acaba a aplicação e começa o canal: tentam-se as formas possíveis, uma de cada vez. */
    private fun rtmp(url: String): Connection {
        var last: IOException? = null
        for (address in RtmpAddress.candidates(url)) {
            val c = RtmpConnection(address)
            try {
                c.open()
                return c
            } catch (e: Refused) {
                Log.i(TAG, "rtmp ${e.message}")
                last = e
            }
        }
        throw last ?: IOException("RTMP: bad address")
    }

    /** O servidor respondeu que não (com a rede a funcionar): a forma seguinte do endereço talvez sirva. */
    private class Refused(why: String) : IOException(why)

    private class RtmpConnection(private val address: RtmpAddress) : Connection() {
        private val socket = connect(address.net)
        private val client = RtmpClient(address, send = { socket.getOutputStream().write(it) }, media = { ready.addLast(it) })
        private val buffer = ByteArray(64 * 1024)
        private var ended = false

        fun open() {
            try {
                socket.soTimeout = SILENCE_MS
                client.start()
                while (ready.isEmpty()) {
                    receive()
                    client.failure?.let { throw Refused(it) }
                    if (ended) throw Refused("the server closed the connection")
                }
            } catch (e: Throwable) {
                close()
                throw e
            }
        }

        private fun receive() {
            val n = try {
                socket.getInputStream().read(buffer)
            } catch (e: SocketTimeoutException) {
                throw IOException("no RTMP data for ${SILENCE_MS / 1000} s", e)
            }
            if (n < 0) ended = true else client.feed(buffer, 0, n)
        }

        override fun next(): ByteArray? {
            while (true) {
                ready.removeFirstOrNull()?.let { return it }
                client.failure?.let { throw IOException("RTMP: $it") }
                if (ended || client.ended) return null
                receive()
            }
        }

        override fun close() {
            socket.close()
        }
    }

    // ---- RTSP ----

    private fun rtsp(url: String): Connection {
        var target = url
        var udp = false
        // Uns saltos para outro endereço e, se o servidor não manda pela mesma ligação, outra vez por UDP.
        repeat(MAX_HOPS) {
            val c = RtspConnection(target, userAgent, udp)
            val next = try {
                c.open()
            } catch (e: Throwable) {
                c.close()
                throw e
            }
            if (next == null) return c
            c.close()
            if (next.isEmpty()) udp = true else target = next
            Log.i(TAG, if (next.isEmpty()) "rtsp: the server only sends over UDP" else "rtsp: redirected")
        }
        throw IOException("RTSP: too many redirects")
    }

    private class RtspConnection(url: String, userAgent: String, udp: Boolean) : Connection() {
        /** As portas UDP, aos pares: a do RTP (par) e a seguinte, do RTCP. */
        private val channels: List<DatagramChannel> = if (udp) ports() else emptyList()
        private val selector: Selector? = if (udp) Selector.open() else null

        /** Protege o [client] e o [ready]: por UDP, a ligação TCP lê-se noutra thread. */
        private val lock = Object()
        private lateinit var socket: Socket
        private val client = RtspClient(
            url, userAgent, channels.filterIndexed { i, _ -> i % 2 == 0 }.map { it.socket().localPort },
            send = { socket.getOutputStream().write(it) },
            media = { ready.addLast(it) },
        )
        private val buffer = ByteArray(64 * 1024)
        private val datagram = ByteBuffer.allocate(65_536)
        private var punched = 0
        private var lastData = SystemClock.elapsedRealtime()
        private var lastTick = lastData
        @Volatile private var closed = false
        @Volatile private var serverClosed = false

        /** null a dar; um endereço para onde ir em vez deste; "" se só serve por UDP. */
        fun open(): String? {
            socket = connect(client.net)
            socket.soTimeout = TICK_MS
            client.start()
            if (selector != null) {
                channels.forEachIndexed { i, c ->
                    c.configureBlocking(false)
                    c.register(selector, SelectionKey.OP_READ, i)
                }
                Thread({ while (!closed && !serverClosed) runCatching { receiveTcp() }.onFailure { serverClosed = true } }, "goatcore-rtsp").start()
            }
            while (true) {
                synchronized(lock) {
                    client.redirect?.let { return it }
                    if (client.needsUdp) return if (selector == null) "" else throw IOException("RTSP: no transport in common")
                    client.failure?.let { why ->
                        // Só havia formatos que o núcleo não lê: o caminho geral do motor talvez os leia.
                        if (client.skippedTracks) throw UnsupportedStream("RTSP: $why")
                        throw IOException("RTSP: $why")
                    }
                    if (client.playing && client.skippedTracks && knownOnly.get() != true) throw ForeignTracks("RTSP: a track this reader does not know")
                    if (ready.isNotEmpty()) return null
                }
                if (serverClosed) throw IOException("RTSP: the server closed the connection")
                receive()
            }
        }

        /** Espera por dados (no máximo [TICK_MS]) e entrega-os ao [client]. */
        private fun receive() {
            if (selector == null) receiveTcp() else receiveUdp(selector)
            val now = SystemClock.elapsedRealtime()
            if (now - lastTick >= TICK_MS) {
                lastTick = now
                synchronized(lock) { client.tick() }
            }
            if (now - lastData > SILENCE_MS) throw IOException("no RTSP data for ${SILENCE_MS / 1000} s")
        }

        private fun receiveTcp() {
            val n = try {
                socket.getInputStream().read(buffer)
            } catch (e: SocketTimeoutException) {
                return
            }
            if (n < 0) {
                serverClosed = true
                return
            }
            if (selector == null) lastData = SystemClock.elapsedRealtime()
            synchronized(lock) { client.feed(buffer, 0, n) }
        }

        private fun receiveUdp(selector: Selector) {
            val punches = synchronized(lock) { client.punches }
            while (punched < punches.size) {
                val p = punches[punched++]
                // Um pacote para o servidor abre o caminho de volta no router.
                runCatching { channels[p.track * 2].send(ByteBuffer.wrap(PUNCH), InetSocketAddress(p.host, p.port)) }
            }
            selector.select(UDP_WAIT_MS)
            val keys = selector.selectedKeys().iterator()
            while (keys.hasNext()) {
                val key = keys.next()
                keys.remove()
                val i = key.attachment() as Int
                while (true) {
                    datagram.clear()
                    (key.channel() as DatagramChannel).receive(datagram) ?: break
                    lastData = SystemClock.elapsedRealtime()
                    synchronized(lock) { client.feedUdp(i / 2, i % 2 == 1, datagram.array(), datagram.position()) }
                }
            }
        }

        override fun next(): ByteArray? {
            while (true) {
                synchronized(lock) {
                    ready.removeFirstOrNull()?.let { return it }
                    client.failure?.let { throw IOException("RTSP: $it") }
                    if (client.ended) return null
                }
                // Por UDP, há servidores que largam a ligação TCP e continuam a mandar.
                if (serverClosed && selector == null) return null
                receive()
            }
        }

        override fun close() {
            closed = true
            if (::socket.isInitialized) {
                // O pedido de sair: um servidor com poucas ligações larga esta já, sem esperar que expire.
                runCatching { synchronized(lock) { client.stop() } }
                runCatching { socket.close() }
            }
            runCatching { selector?.close() }
            channels.forEach { runCatching { it.close() } }
        }
    }

    class Factory(private val userAgent: String) : DataSource.Factory {
        override fun createDataSource(): DataSource = LiveSocketDataSource(userAgent)
    }

    companion object {
        /** Nesta thread: abrir o RTSP só com as faixas que o núcleo lê (o caminho geral já não deu com as outras). */
        val knownOnly = ThreadLocal<Boolean>()

        private const val TAG = "GoatCore"
        private const val CONNECT_MS = 10_000
        /** Sem nada há este tempo, a ligação conta como caída (o leitor volta a tentar). */
        private const val SILENCE_MS = 10_000
        private const val TICK_MS = 1_000
        private const val UDP_WAIT_MS = 250L
        private const val MAX_HOPS = 6
        /** A imagem e até quatro sons. */
        private const val UDP_TRACKS = 5
        private val PUNCH = byteArrayOf(0x80.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)

        /** Este endereço lê-se aqui? */
        fun handles(url: String): Boolean = RtmpAddress.handles(url) || RtspClient.handles(url)

        private fun connect(net: NetAddress): Socket {
            val plain = Socket()
            try {
                plain.tcpNoDelay = true
                plain.connect(InetSocketAddress(net.host, net.port), CONNECT_MS)
                if (!net.tls) return plain
                plain.soTimeout = CONNECT_MS
                val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, net.host, net.port, true) as SSLSocket
                tls.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(net.host, tls.session)) throw IOException("TLS: wrong certificate for ${net.host}")
                return tls
            } catch (e: Throwable) {
                runCatching { plain.close() }
                throw e
            }
        }

        /** [UDP_TRACKS] pares de portas livres (a primeira de cada par é par, como o RTP pede). */
        private fun ports(): List<DatagramChannel> {
            val out = ArrayList<DatagramChannel>()
            var port = 20_000 + (SystemClock.elapsedRealtime() % 20_000).toInt() / 2 * 2
            var tries = 0
            while (out.size < UDP_TRACKS * 2 && tries++ < 400) {
                val pair = runCatching { bind(port) }.getOrNull()?.let { first ->
                    runCatching { bind(port + 1) }.getOrNull()?.let { listOf(first, it) } ?: run { first.close(); null }
                }
                if (pair != null) out += pair
                port += 2
            }
            return out
        }

        private fun bind(port: Int): DatagramChannel = DatagramChannel.open().also { c ->
            try {
                c.socket().receiveBufferSize = 2 * 1024 * 1024
                c.socket().bind(InetSocketAddress(port))
            } catch (e: Throwable) {
                c.close()
                throw e
            }
        }
    }
}
