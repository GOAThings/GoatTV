package cc.slokker.itv.media.net

import cc.slokker.itv.media.Codec
import cc.slokker.itv.media.StreamDemuxer
import cc.slokker.itv.media.TrackKind
import cc.slokker.itv.media.TsDemuxer
import cc.slokker.itv.media.TsListener
import cc.slokker.itv.media.TsMuxer
import cc.slokker.itv.media.TsSample
import cc.slokker.itv.media.TsTrack
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * O RTMP e o RTSP com o que um servidor a sério manda. Em `resources/net` está o que o ffmpeg mandou, gravado uma vez
 * ([record], com GOATTV_FFMPEG a apontar para ele): no RTMP, os bytes da ligação; no RTSP, os pacotes RTP e o SDP, que
 * aqui um servidor de brincar entrega.
 */
class LiveProtocolsTest {
    private class Collect : TsListener {
        var tracks: List<TsTrack> = emptyList()
        val samples = HashMap<Int, MutableList<TsSample>>()
        override fun onTracks(tracks: List<TsTrack>) {
            this.tracks = tracks
        }

        override fun onSample(track: TsTrack, sample: TsSample) {
            samples.getOrPut(track.pid) { ArrayList() } += sample
        }

        fun of(kind: TrackKind) = samples.getValue(tracks.first { it.kind == kind }.pid)
        val codecs get() = tracks.map { it.codec }
    }

    private fun resource(name: String): ByteArray = assertNotNull(javaClass.getResourceAsStream("/net/$name"), name).readBytes()

    private fun pieces(bytes: ByteArray, each: (Int, Int) -> Unit) {
        var at = 0
        var step = 1
        while (at < bytes.size) {
            val n = minOf(step, bytes.size - at)
            each(at, n)
            at += n
            step = step * 7 % 3001 + 1
        }
    }

    /** As imagens seguem-se a 25 por segundo, a primeira é chave, e o som começa perto delas. */
    private fun check(c: Collect, video: Codec, audio: Codec, frames: Int) {
        assertEquals(listOf(video, audio), c.codecs)
        val v = c.of(TrackKind.VIDEO)
        assertTrue(v.size >= frames, "only ${v.size} frames")
        assertTrue(v.first().randomAccess)
        val times = v.map { it.pts }.sorted()
        assertTrue(times.zipWithNext().all { (a, b) -> abs(b - a - 3600) <= 90 }, "times ${times.take(5)}")
        val a = c.of(TrackKind.AUDIO)
        assertTrue(abs(a.first().pts - times.first()) < 45_000, "audio ${a.first().pts} video ${times.first()}")
        // (um pacote do TS leva mais de meio segundo de som)
        assertTrue(abs(a.last().pts - times.last()) < 90_000, "audio ends ${a.last().pts} video ${times.last()}")
    }

    // ---- RTMP ----

    private fun rtmp(name: String): Pair<Collect, RtmpClient> {
        val c = Collect()
        val demuxer = StreamDemuxer(c)
        val client = RtmpClient(RtmpAddress.candidates("rtmp://127.0.0.1/live/test").first(), {}, { demuxer.feed(it, 0, it.size) })
        client.start()
        val bytes = resource(name)
        pieces(bytes) { at, n -> client.feed(bytes, at, n) }
        demuxer.flush()
        assertNull(demuxer.unsupported)
        return c to client
    }

    @Test
    fun umCanalRtmp() {
        val (c, client) = rtmp("rtmp_h264_aac.bin")
        assertNull(client.failure)
        assertTrue(client.playing)
        check(c, Codec.H264, Codec.AAC_ADTS, 45)
        // Annex B, com o SPS à frente da primeira imagem.
        val first = c.of(TrackKind.VIDEO).first().data
        assertEquals(listOf(0, 0, 0, 1, 7), first.take(5).mapIndexed { i, b -> if (i == 4) b.toInt() and 31 else b.toInt() })
    }

    @Test
    fun umCanalRtmpEmHevc() {
        val (c, client) = rtmp("rtmp_hevc_aac.bin")
        assertNull(client.failure)
        check(c, Codec.HEVC, Codec.AAC_ADTS, 45)
    }

    @Test
    fun osEnderecosRtmp() {
        fun splits(url: String) = RtmpAddress.candidates(url).map { it.app to it.playPath }
        assertEquals(listOf("live" to "canal1"), splits("rtmp://h/live/canal1"))
        assertEquals(listOf("live/user" to "pass/12?t=a/b", "live" to "user/pass/12?t=a/b", "live/user/pass" to "12?t=a/b"), splits("rtmp://h:1936/live/user/pass/12?t=a/b"))
        val o = RtmpAddress.candidates("rtmp://h/app playpath=p swfUrl=http://x/a.swf pageUrl=http://x/ live=1").first()
        assertEquals(listOf("app", "p", "http://x/a.swf", "http://x/", "rtmp://h:1935/app"), listOf(o.app, o.playPath, o.swfUrl, o.pageUrl, o.tcUrl))
        assertEquals(443, RtmpAddress.candidates("rtmps://h/live/x").first().net.port)
        assertTrue(RtmpAddress.candidates("rtmps://h/live/x").first().net.tls)
    }

    // ---- RTSP ----

    /** Os pacotes gravados: a faixa, se é RTCP, e os bytes. */
    private class Packet(val track: Int, val control: Boolean, val data: ByteArray)

    private fun packets(name: String): List<Packet> {
        val d = java.io.DataInputStream(resource(name).inputStream())
        val out = ArrayList<Packet>()
        while (d.available() > 0) {
            val channel = d.readUnsignedByte()
            out += Packet(channel / 2, channel % 2 == 1, ByteArray(d.readUnsignedShort()).also { d.readFully(it) })
        }
        return out
    }

    /** Um servidor RTSP: responde a [RtspClient] e manda os pacotes gravados. [tcp] false: só manda por UDP. */
    private class Server(val sdp: String, val packets: List<Packet>, val tcp: Boolean = true, val login: String? = null) {
        val asked = ArrayList<String>()
        lateinit var client: RtspClient
        private val queue = ArrayDeque<ByteArray>()

        fun onSend(b: ByteArray) {
            val text = b.decodeToString()
            val method = text.substringBefore(' ')
            asked += text
            val seq = Regex("CSeq: (\\d+)").find(text)!!.groupValues[1]
            fun reply(status: String, headers: String = "", body: String = "") {
                queue += ("RTSP/1.0 $status\r\nCSeq: $seq\r\n$headers" + (if (body.isEmpty()) "" else "Content-Length: ${body.length}\r\n") + "\r\n" + body).encodeToByteArray()
            }
            if (login != null && login !in text && method != "OPTIONS") return reply("401 Unauthorized", "WWW-Authenticate: Digest realm=\"tv\", nonce=\"abc\"\r\nWWW-Authenticate: Basic realm=\"tv\"\r\n")
            when (method) {
                "OPTIONS" -> reply("200 OK", "Public: DESCRIBE, SETUP, PLAY, GET_PARAMETER\r\n")
                "DESCRIBE" -> reply("200 OK", "Content-Base: rtsp://h/canal/\r\nContent-Type: application/sdp\r\n", sdp)
                "SETUP" -> {
                    val transport = text.lines().first { it.startsWith("Transport:") }.trim()
                    if ("TCP" in transport && !tcp) reply("461 Unsupported Transport")
                    else reply("200 OK", "$transport${if (tcp) "" else ";server_port=7000-7001"}\r\nSession: 12345;timeout=60\r\n")
                }
                "PLAY" -> {
                    reply("200 OK", "Session: 12345\r\n")
                    if (tcp) for (p in packets) queue += byteArrayOf('$'.code.toByte(), (p.track * 2 + if (p.control) 1 else 0).toByte(), (p.data.size shr 8).toByte(), p.data.size.toByte()) + p.data
                }
            }
        }

        fun run() {
            client.start()
            while (queue.isNotEmpty()) {
                val b = queue.removeFirst()
                val half = b.size / 3
                client.feed(b, 0, half)
                client.feed(b, half, b.size - half)
            }
        }
    }

    private fun rtsp(name: String, tcp: Boolean = true, change: (List<Packet>) -> List<Packet> = { it }): Pair<Collect, Server> {
        val c = Collect()
        val demuxer = TsDemuxer(c)
        val server = Server(resource("$name.sdp").decodeToString(), change(packets("$name.rtp")), tcp)
        server.client = RtspClient("rtsp://h/canal", "GoatTV", if (tcp) emptyList() else listOf(5000, 5002), server::onSend) { demuxer.feed(it, 0, it.size) }
        server.run()
        if (!tcp) for (p in server.packets) server.client.feedUdp(p.track, p.control, p.data, p.data.size)
        demuxer.flush()
        assertNull(server.client.failure)
        assertTrue(server.client.playing)
        return c to server
    }

    @Test
    fun umCanalRtspEmH264() {
        val (c, server) = rtsp("rtsp_h264_aac")
        check(c, Codec.H264, Codec.AAC_ADTS, 45)
        assertTrue(server.asked.any { it.startsWith("SETUP rtsp://h/canal/streamid=0 ") }, server.asked.joinToString())
        server.client.stop()
        assertTrue(server.asked.last().startsWith("TEARDOWN"))
    }

    @Test
    fun umCanalRtspEmHevc() = check(rtsp("rtsp_hevc_mp2").first, Codec.HEVC, Codec.MPEG_AUDIO, 45)

    @Test
    fun umCanalRtspEmMpeg2() = check(rtsp("rtsp_mpeg2_aac").first, Codec.MPEG2_VIDEO, Codec.AAC_ADTS, 45)

    @Test
    fun umCanalRtspEmTs() = check(rtsp("rtsp_ts").first, Codec.H264, Codec.AAC_ADTS, 45)

    @Test
    fun soPorUdp() {
        val server = Server(resource("rtsp_h264_aac.sdp").decodeToString(), emptyList(), tcp = false)
        server.client = RtspClient("rtsp://h/canal", "GoatTV", emptyList(), server::onSend) {}
        server.run()
        assertTrue(server.client.needsUdp)
        // Com as portas dadas toca, mesmo com os pacotes trocados dois a dois.
        val (c, udp) = rtsp("rtsp_h264_aac", tcp = false) { list -> list.chunked(2).flatMap { it.reversed() } }
        check(c, Codec.H264, Codec.AAC_ADTS, 44)
        assertEquals(listOf(7000, 7000), udp.client.punches.map { it.port })
        assertEquals("h", udp.client.punches.first().host)
    }

    @Test
    fun comPacotesPerdidosOResto() {
        val (c, _) = rtsp("rtsp_h264_aac") { it.filterIndexed { i, _ -> i % 40 != 39 } }
        val v = c.of(TrackKind.VIDEO)
        assertTrue(v.size in 20..60, "${v.size} frames")
    }

    @Test
    fun aPalavraPasse() {
        val sdp = resource("rtsp_h264_aac.sdp").decodeToString()
        val server = Server(sdp, packets("rtsp_h264_aac.rtp"), login = "Authorization: Digest username=\"eu\"")
        server.client = RtspClient("rtsp://eu:p%40ss@h/canal", "GoatTV", emptyList(), server::onSend) {}
        server.run()
        assertTrue(server.client.playing)
        assertTrue(server.asked.none { "p%40ss" in it || "p@ss" in it })
        val wrong = Server(sdp, emptyList(), login = "never")
        wrong.client = RtspClient("rtsp://h/canal", "GoatTV", emptyList(), wrong::onSend) {}
        wrong.run()
        assertTrue(wrong.client.unauthorized)
        assertNotNull(wrong.client.failure)
    }

    @Test
    fun oRtmpEmTsParaOAnel() {
        // O anel da pausa e as gravações só leem TS: o FLV do RTMP vira um com as mesmas imagens.
        val (direct, _) = rtmp("rtmp_h264_aac.bin")
        val c = Collect()
        val ts = TsDemuxer(c)
        val flv = ByteArrayOutputStream()
        val client = RtmpClient(RtmpAddress.candidates("rtmp://h/live/x").first(), {}, { flv.write(it) })
        client.start()
        resource("rtmp_h264_aac.bin").let { client.feed(it, 0, it.size) }
        val remuxer = cc.slokker.itv.media.TsRemuxer { ts.feed(it, 0, it.size) }
        val bytes = flv.toByteArray()
        pieces(bytes) { at, n -> remuxer.feed(bytes, at, n) }
        remuxer.flush()
        ts.flush()
        assertTrue(remuxer.remuxing)
        assertEquals(direct.of(TrackKind.VIDEO).map { it.pts }, c.of(TrackKind.VIDEO).map { it.pts })
        assertEquals(direct.codecs, c.codecs)
    }

    // ---- as gravações ----

    /** Volta a fazer os ficheiros de `resources/net` (só com GOATTV_FFMPEG; não corre nos testes). */
    @Test
    fun record() {
        val ffmpeg = System.getenv("GOATTV_FFMPEG") ?: return
        val dir = File("src/jvmTest/resources/net").also { it.mkdirs() }
        val video = listOf("-f", "lavfi", "-i", "testsrc2=s=192x108:r=25:d=2")
        val audio = listOf("-f", "lavfi", "-i", "sine=f=440:r=48000:d=2")
        val x264 = listOf("-c:v", "libx264", "-preset", "veryfast", "-g", "25", "-pix_fmt", "yuv420p")
        val x265 = listOf("-c:v", "libx265", "-preset", "veryfast", "-g", "25", "-pix_fmt", "yuv420p", "-x265-params", "log-level=none")
        val aac = listOf("-c:a", "aac", "-b:a", "64k", "-ac", "2")
        for ((name, codec) in listOf("rtmp_h264_aac" to x264, "rtmp_hevc_aac" to x265)) {
            val p = ProcessBuilder(listOf(ffmpeg, "-v", "error", "-re") + video + audio + codec + aac + listOf("-f", "flv", "-listen", "1", "rtmp://127.0.0.1:19350/live/test"))
                .redirectErrorStream(true).start()
            val log = StringBuilder()
            kotlin.concurrent.thread { p.inputStream.bufferedReader().forEachLine { log.appendLine(it) } }
            var socket: Socket? = null
            repeat(50) { if (socket == null) { Thread.sleep(100); socket = runCatching { Socket("127.0.0.1", 19350) }.getOrNull() } }
            val s = assertNotNull(socket, "ffmpeg did not listen: $log")
            val out = File(dir, "$name.bin").outputStream()
            val client = RtmpClient(RtmpAddress.candidates("rtmp://127.0.0.1:19350/live/test").first(), { s.getOutputStream().write(it) }, {})
            s.soTimeout = 5000
            client.start()
            val buf = ByteArray(8192)
            runCatching {
                while (true) {
                    val n = s.getInputStream().read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    client.feed(buf, 0, n)
                }
            }
            out.close()
            s.close()
            p.waitFor(5, TimeUnit.SECONDS)
            p.destroy()
            println("$name: ${client.failure} playing=${client.playing} ended=${client.ended} $log")
        }
        // O RTP não leva imagens B fora de ordem neste muxer: sem elas.
        val h264 = x264 + listOf("-bf", "0")
        val h265 = listOf("-c:v", "libx265", "-preset", "veryfast", "-g", "25", "-pix_fmt", "yuv420p", "-x265-params", "log-level=none:bframes=0")
        val sets = listOf(
            Triple("rtsp_h264_aac", h264, aac),
            Triple("rtsp_hevc_mp2", h265, listOf("-c:a", "mp2", "-b:a", "64k", "-ac", "2")),
            Triple("rtsp_mpeg2_aac", listOf("-c:v", "mpeg2video", "-g", "25", "-b:v", "400k"), aac),
            Triple("rtsp_ts", h264, aac),
        )
        for ((name, v, a) in sets) {
            val ts = name == "rtsp_ts"
            val ports = listOf(19400, 19402)
            val sockets = ports.flatMap { listOf(DatagramSocket(it), DatagramSocket(it + 1)) }
            val bytes = ByteArrayOutputStream()
            val data = DataOutputStream(bytes)
            val readers = sockets.mapIndexed { channel, s ->
                s.soTimeout = 6000
                kotlin.concurrent.thread {
                    val packet = DatagramPacket(ByteArray(65536), 65536)
                    runCatching {
                        while (true) {
                            s.receive(packet)
                            synchronized(data) {
                                data.writeByte(channel)
                                data.writeShort(packet.length)
                                data.write(packet.data, 0, packet.length)
                            }
                        }
                    }
                }
            }
            val sdp = File.createTempFile("goat", ".sdp")
            val outputs = if (ts) {
                listOf("-map", "0:v", "-map", "1:a") + v + a + listOf("-f", "rtp_mpegts", "rtp://127.0.0.1:19400")
            } else {
                // -flags global_header: os parâmetros vão no SDP, como nos servidores a sério.
                listOf("-map", "0:v") + v + listOf("-flags", "+global_header", "-f", "rtp", "rtp://127.0.0.1:19400?pkt_size=1200", "-map", "1:a") + a +
                    listOf("-f", "rtp", "rtp://127.0.0.1:19402?pkt_size=1200", "-sdp_file", sdp.path)
            }
            val p = ProcessBuilder(listOf(ffmpeg, "-v", "error", "-y", "-re") + video + listOf("-re") + audio + outputs).redirectErrorStream(true).start()
            println("$name: " + p.inputStream.bufferedReader().readText())
            p.waitFor()
            Thread.sleep(300)
            sockets.forEach { it.close() }
            readers.forEach { it.join() }
            File(dir, "$name.rtp").writeBytes(bytes.toByteArray())
            var text = if (ts) "v=0\r\nm=video 0 RTP/AVP 33\r\na=control:streamid=0\r\n" else sdp.readText()
            if (!ts) {
                var i = 0
                text = text.trim().lines().flatMap { l -> if (l.startsWith("m=")) listOf(l, "a=control:streamid=${i++}") else listOf(l) }.joinToString("\r\n", postfix = "\r\n")
            }
            File(dir, "$name.sdp").writeText(text)
        }
    }
}
