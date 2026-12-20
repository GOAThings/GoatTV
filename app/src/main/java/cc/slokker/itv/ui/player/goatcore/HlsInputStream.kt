@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import cc.slokker.itv.media.Cenc
import cc.slokker.itv.media.DashIndex
import cc.slokker.itv.media.DashManifest
import cc.slokker.itv.media.HlsMerger
import cc.slokker.itv.media.HlsPlaylist
import cc.slokker.itv.media.HlsQuality
import cc.slokker.itv.media.HlsQualityPlan
import cc.slokker.itv.media.HlsRendition
import cc.slokker.itv.media.HlsRange
import cc.slokker.itv.media.HlsSampleCipher
import cc.slokker.itv.media.HlsSegment
import cc.slokker.itv.media.HlsVariant
import cc.slokker.itv.media.StreamKeys
import cc.slokker.itv.playback.HlsLiveCheck
import cc.slokker.itv.playback.HlsLiveStall
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Um stream que este motor não toca (o leitor passa a outro). */
open class UnsupportedStream(why: String) : IOException(why)

/** Sabe-se que formato é, e não se toca (um ASF, um vídeo sem descodificador): tentar outra vez dá o mesmo. */
class UnsupportedFormat(why: String) : UnsupportedStream(why)

/** A resposta não é uma playlist HLS (uma rádio, um TS…): o canal passa logo ao formato seguinte, não a outro motor. */
class NotHlsPlaylist : UnsupportedStream("not an HLS playlist")

/** O canal tem uma imagem ou um som que o núcleo não separa (o resto dele, sim). */
class ForeignTracks(why: String) : UnsupportedStream(why)

/**
 * Um canal HLS lido como um só stream: a playlist (a principal escolhe a qualidade pelo [HlsQualityControl]) e os segmentos, um
 * atrás do outro, pela mesma ligação do resto ([source], uma de cada vez). Num direto começa três segmentos antes do
 * fim e vai relendo a playlist. Nos fMP4, o segmento de inicialização vai à frente sempre que muda (fica um MP4
 * fragmentado seguido). Os segmentos cifrados com AES-128 ou SAMPLE-AES (com a chave às claras) decifram-se aqui. Com o áudio numa playlist à parte, lê-se um segmento de cada, à vez, e sai um TS só com os dois
 * ([HlsMerger]). Um manifesto DASH (.mpd) lê-se igual (ver DashManifest), e o fMP4 com CENC decifra-se aqui ([Cenc])
 * com as chaves ClearKey do canal ([StreamKeys]), pedidas ao servidor de licenças se a lista o disser.
 */
class HlsInputStream(
    private val source: DataSource.Factory,
    private val url: String,
    /** Num VOD (catch-up em HLS), o ponto onde começar: o segmento que o tem. */
    private val startMs: Long = 0,
    /** Num VOD aberto a meio: onde começa (ms) o segmento por onde se começou. */
    private val onStart: (Long) -> Unit = {},
    /** O canal principal: tem o menu da qualidade e a escolha à mão (ver [HlsQualityControl]). */
    private val primary: Boolean = false,
) : InputStream() {
    private var current: InputStream? = null
    // A última chave lida (a mesma serve muitos segmentos seguidos).
    private var keyUri: String? = null
    private var keyBytes: ByteArray? = null

    // As qualidades da playlist principal (da mais baixa à mais alta) e a que se lê; ver [measured].
    private var variants: List<HlsVariant> = emptyList()
    private var level = -1
    /** O plano da qualidade (ver [HlsQualityControl.plan]) e a versão do controlo com que se fez. */
    private var plan = HlsQualityPlan(0, 0, 0)
    private var planVersion = -1
    private var slow = 0
    private var fast = 0

    private val video = Lane(url, main = true)
    /** As faixas de áudio à parte (EXT-X-MEDIA com URI, uma por língua) e quem as junta ao vídeo; vazio quando vem dentro dos segmentos. */
    private var audios: List<Lane> = emptyList()
    /** As legendas WebVTT à parte (uma por língua); uma que falhe sai, sem parar o resto. */
    private var subtitles: List<Lane> = emptyList()
    private var merger: HlsMerger? = null
    private val merged = ByteArrayOutputStream()

    /** O canal principal: se a playlist do direto deixa de avançar (ver FreezeWatch, o PLAYLIST). */
    private val liveCheck = if (primary) HlsLiveCheck().also { HlsLiveStall.current = it } else null

    /** O DRM do canal (da lista), se disse algum: as chaves ClearKey e o servidor das licenças. */
    private val drm = StreamKeys.drmFor(url)

    private fun fetchBytes(u: String): ByteArray =
        DataSourceInputStream(source.createDataSource(), DataSpec(Uri.parse(HlsPlaylist.fetchUrl(u)))).use { it.readBytes() }

    private fun open(r: HlsRange): InputStream {
        val spec = DataSpec.Builder().setUri(Uri.parse(HlsPlaylist.fetchUrl(r.uri))).setPosition(r.offset).setLength(if (r.length < 0) C.LENGTH_UNSET.toLong() else r.length).build()
        return DataSourceInputStream(source.createDataSource(), spec).also { it.open() }
    }

    /**
     * Uma playlist (ou um MPD): se os primeiros bytes não são "#EXTM3U" nem XML (uma rádio MP3/AAC sem extensão, um
     * TS…) desiste-se logo, em vez de ler um direto sem fim até o tempo de abrir acabar; o canal passa ao formato seguinte.
     */
    private fun fetch(u: String): String =
        DataSourceInputStream(source.createDataSource(), DataSpec(Uri.parse(HlsPlaylist.fetchUrl(u)))).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var checked = false
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (!checked && out.size() >= HlsPlaylist.SNIFF_BYTES) {
                    if (!HlsPlaylist.looksLikeAny(out.toByteArray())) throw NotHlsPlaylist()
                    checked = true
                }
                if (out.size() > MAX_PLAYLIST_BYTES) throw java.io.IOException("HLS playlist too big")
            }
            val bytes = out.toByteArray()
            if (!HlsPlaylist.looksLikeAny(bytes)) throw NotHlsPlaylist()
            bytes.decodeToString()
        }

    /** O acerto do relógio dos diretos DASH pelo servidor (UTCTiming): ms a somar ao do aparelho; null = ainda por ver. */
    private var clockOffsetMs: Long? = null

    /**
     * A playlist ou o MPD de [u], lidos: o DASH com o relógio de agora (acertado pelo servidor, se o MPD diz como),
     * para os diretos sem linha do tempo.
     */
    private fun playlist(u: String): HlsPlaylist {
        val text = fetch(u)
        val offset = clockOffsetMs ?: (if (DashManifest.isManifest(text)) clockOffset(text, u) else 0L).also { clockOffsetMs = it }
        return HlsPlaylist.parseAny(text, u, System.currentTimeMillis() + offset)
    }

    /** Quanto o relógio do servidor do MPD em [u] está à frente deste (0 se o MPD não diz, ou se falhar). */
    private fun clockOffset(text: String, u: String): Long {
        val timing = DashManifest.timing(text) ?: return 0L
        return runCatching {
            val before = System.currentTimeMillis()
            val server = if (timing.kind == "direct") DashManifest.serverTimeMs(timing.value)
            else DashManifest.serverTimeMs(fetchBytes(HlsPlaylist.resolve(HlsPlaylist.fetchUrl(u), timing.value)).decodeToString())
            val local = (before + System.currentTimeMillis()) / 2
            (server?.minus(local) ?: 0L).also { if (kotlin.math.abs(it) > 1000) Log.i("GoatCore", "DASH clock: server ${it} ms ahead") }
        }.getOrDefault(0L)
    }

    /**
     * As chaves ClearKey que faltam ([kids]), pedidas ao servidor de licenças do canal (W3C: um JSON com os KID, e
     * vem um JSON com as chaves). Sem servidor, ou se falhar, ficam a faltar e o stream não toca.
     */
    private fun license(kids: Set<String>) {
        val server = StreamKeys.licenseUrl(drm) ?: return
        val headers = HashMap<String, String>()
        drm?.licenseHeaders?.let { headers.putAll(it) }
        if (headers.keys.none { it.equals("Content-Type", ignoreCase = true) }) headers["Content-Type"] = "application/json"
        runCatching {
            val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(10_000).setReadTimeoutMs(10_000)
            val spec = DataSpec.Builder().setUri(Uri.parse(server)).setHttpMethod(DataSpec.HTTP_METHOD_POST)
                .setHttpBody(StreamKeys.licenseRequest(kids).encodeToByteArray()).setHttpRequestHeaders(headers).build()
            val body = DataSourceInputStream(http.createDataSource(), spec).use { it.readBytes() }.decodeToString()
            Log.i("GoatCore", "ClearKey licence: ${StreamKeys.licenseResponse(body)} key(s) for ${kids.size} KID(s)")
        }.onFailure { Log.w("GoatCore", "ClearKey licence: ${it.message}") }
    }

    private fun keyFor(uri: String): ByteArray {
        if (uri != keyUri) {
            val bytes = fetchBytes(uri)
            if (bytes.size != 16) throw UnsupportedStream("HLS: AES-128 key of ${bytes.size} bytes")
            keyUri = uri
            keyBytes = bytes
        }
        return keyBytes!!
    }

    /**
     * Uma playlist de segmentos lida em sequência: a do vídeo ([main], que pode ser a principal e muda de qualidade)
     * ou a do áudio à parte. [seconds]: quanto já se leu (é por aí que se escolhe o lado a ler a seguir).
     */
    private inner class Lane(var mediaUrl: String, val main: Boolean, val language: String? = null, val rendition: HlsRendition? = null) {
        var nextSequence = Long.MIN_VALUE
        val pending = ArrayDeque<HlsSegment>()
        var ended = false
        var targetMs = 6_000L
        var lastReload = 0L
        // O segmento de inicialização que já foi (o próximo que for diferente vai antes do seu segmento).
        var sentMap: HlsRange? = null
        var seconds = 0.0
        /** Mudou-se de qualidade: se a nova não continuar a numeração, volta-se ao ponto do direto. */
        var resync = false
        /** O CENC dos segmentos fMP4 desta faixa (as chaves do canal; sem cifra não faz nada). */
        val cenc = Cenc({ StreamKeys.key(it, drm) }, { license(it) })
        /** Num direto: quanto antes do fim se começou (ms), para o áudio começar no mesmo ponto que o vídeo. */
        var liveOffsetMs = -1L

        fun reload() {
            var base = mediaUrl
            var playlist = playlist(base)
            if (playlist.isMaster) {
                playlist.unsupported?.let { throw UnsupportedStream("HLS: $it") }
                // Começa onde o plano diz (no Automático, a mais alta: é uma TV); desce e sobe com a rede (ver [measured]).
                variants = HlsQuality.ordered(playlist.variants)
                planVersion = HlsQualityControl.version
                plan = HlsQualityControl.plan(url, variants, primary)
                level = plan.start
                if (primary) HlsQualityControl.publish(this@HlsInputStream, url, variants, level)
                base = variants[level].uri
                // O áudio à parte: as línguas todas (até [MAX_AUDIO]), para o menu do áudio as ter como num TS.
                val v = variants[level]
                audios = v.audio.take(MAX_AUDIO).map { Lane(it.uri, main = false, language = it.code, rendition = it) }
                subtitles = v.subtitles.take(MAX_SUBTITLES).map { Lane(it.uri, main = false, language = it.code) }
                if (audios.isNotEmpty() || subtitles.isNotEmpty()) {
                    merger = HlsMerger(audioInVideo = audios.isEmpty()) { merged.write(it) }
                }
                playlist = playlist(base)
            }
            mediaUrl = base
            playlist.unsupported?.let { throw UnsupportedStream("HLS: $it") }
            targetMs = (playlist.targetDuration * 1000).toLong().coerceIn(1_000, 20_000)
            ended = playlist.ended
            val segments = playlist.segments.flatMap(::indexed)
            if (nextSequence == Long.MIN_VALUE && segments.isNotEmpty()) {
                nextSequence = segments[firstSegment(segments)].sequence
            }
            if (resync) {
                resync = false
                if (!ended && segments.isNotEmpty() && segments.none { it.sequence == nextSequence }) {
                    nextSequence = segments[(segments.size - 3).coerceAtLeast(0)].sequence
                }
            }
            val before = pending.size
            for (s in segments) if (s.sequence >= nextSequence && pending.none { it.sequence == s.sequence }) pending.addLast(s)
            lastReload = SystemClock.elapsedRealtime()
            if (main) liveCheck?.reloaded(lastReload, pending.size - before, targetMs, live = !ended)
        }

        /** Os índices (sidx) já lidos: uma playlist que se relê não os volta a pedir. */
        private val expanded = HashMap<String, List<HlsSegment>>()

        /** Um DASH num só ficheiro com índice (SegmentBase): os pedaços que o índice diz, em vez do ficheiro inteiro. */
        private fun indexed(segment: HlsSegment): List<HlsSegment> {
            val index = segment.index ?: return listOf(segment)
            return expanded.getOrPut("${index.uri}@${index.offset}#${segment.sequence}") {
                DashIndex.expand(segment, open(index).use { it.readBytes() })
            }
        }

        /** As amostras cifradas por dentro (SAMPLE-AES) desta faixa. */
        private val samples = HlsSampleCipher()

        /** Por onde começar: num VOD o do ponto pedido; num direto três antes do fim (o áudio, à mesma distância). */
        private fun firstSegment(segments: List<HlsSegment>): Int {
            if (ended) {
                if (startMs <= 0) return 0
                // O segmento onde fica o ponto pedido (pela soma das durações).
                var at = 0L
                for ((i, s) in segments.withIndex()) {
                    val d = (s.duration * 1000).toLong()
                    if (at + d > startMs || i == segments.lastIndex) {
                        if (main) onStart(at)
                        return i
                    }
                    at += d
                }
                return 0
            }
            if (main) {
                val first = (segments.size - 3).coerceAtLeast(0)
                liveOffsetMs = segments.drop(first).sumOf { (it.duration * 1000).toLong() }
                return first
            }
            val offset = video.liveOffsetMs.takeIf { it >= 0 } ?: return (segments.size - 3).coerceAtLeast(0)
            var fromEnd = 0L
            for (i in segments.indices.reversed()) {
                fromEnd += (segments[i].duration * 1000).toLong()
                if (fromEnd >= offset) return i
            }
            return 0
        }

        /** Uma playlist de legendas que deixou de responder. */
        var failed = false

        /** Um VOD lido até ao fim (ou umas legendas que falharam). */
        val done: Boolean get() = failed || (ended && pending.isEmpty() && nextSequence != Long.MIN_VALUE)

        /** O segmento seguinte (com o init segment à frente, se mudou), decifrado; null no fim de um VOD. */
        fun next(): ByteArray? {
            while (true) {
                if (pending.isEmpty()) {
                    if (ended && nextSequence != Long.MIN_VALUE) return null
                    // Um direto: a playlist volta a ler-se a meio da duração de um segmento.
                    val wait = targetMs / 2 - (SystemClock.elapsedRealtime() - lastReload)
                    if (wait > 0 && nextSequence != Long.MIN_VALUE) Thread.sleep(wait)
                    reload()
                    continue
                }
                // A definição ou a escolha à mão mudaram: refaz-se o plano (pode mudar já de qualidade).
                if (main && replan()) continue
                val segment = pending.removeFirst()
                nextSequence = segment.next
                // O moov antes dos segmentos que o usam (lido inteiro: é pequeno, e a ligação é uma de cada vez).
                val map = segment.map?.takeIf { !it.sameAs(sentMap) }?.let { m ->
                    sentMap = m
                    open(m).use { it.readBytes() }
                }
                // A chave lê-se antes de abrir o segmento: uma ligação de cada vez.
                val sampleKey = segment.key?.takeIf { it.samples }?.let { keyFor(it.uri) }
                val cipher = segment.key?.takeIf { !it.samples }?.let { key ->
                    Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
                        init(Cipher.DECRYPT_MODE, SecretKeySpec(keyFor(key.uri), "AES"), IvParameterSpec(key.iv))
                    }
                }
                // O segmento inteiro de uma vez: o tempo que demora é o da rede (lido aos poucos contava a espera do motor).
                val started = SystemClock.elapsedRealtime()
                val raw = open(segment.range).use { it.readBytes() }
                if (main) measured(raw.size, SystemClock.elapsedRealtime() - started, segment.duration)
                seconds += segment.duration
                val data = cipher?.doFinal(raw) ?: raw
                var out = if (map != null) map + data else data
                if (sampleKey != null) {
                    out = samples.process(out, sampleKey, segment.key!!.iv)
                    samples.unsupported?.let { throw UnsupportedStream(it) }
                }
                // CENC (DASH ou HLS em fMP4): decifra-se no lugar; sem a chave, o stream não toca.
                cenc.process(out)
                cenc.unsupported?.let { throw UnsupportedStream(it) }
                if (cenc.encrypted && cenc.missing.isNotEmpty()) throw UnsupportedStream("DRM: ${StreamKeys.why(drm)}")
                return out
            }
        }
    }

    /**
     * Um segmento de [seconds] chegou em [ms]: a rede não chega (demorou mais de 80 % do que dura, duas vezes, ou mais
     * do que dura uma vez) → a qualidade que caiba; folga grande quatro vezes seguidas → uma acima.
     */
    private fun measured(bytes: Int, ms: Long, seconds: Double) {
        if (variants.size < 2 || seconds <= 0 || plan.fixed) return
        val ratio = ms / (seconds * 1000)
        val bps = bytes * 8 * 1000.0 / ms.coerceAtLeast(1)
        if (ratio > 1.0 || (ratio > 0.8 && ++slow >= 2)) {
            val fits = variants.indexOfLast { it.bandwidth <= bps * 0.7 }.coerceIn(plan.lowest, plan.highest)
            if (fits < level) switchTo(fits) else slow = 0
            return
        }
        if (ratio <= 0.8) slow = 0
        if (level < plan.highest && ratio < 0.3 && bps > variants[level + 1].bandwidth * 1.5) {
            if (++fast >= 4) switchTo(level + 1)
        } else {
            fast = 0
        }
    }

    /**
     * Com a versão do [HlsQualityControl] mudada: o plano novo e, se a qualidade a ler ficou de fora (ou a escolha à
     * mão é outra), muda para a do início dele. true se mudou (os segmentos pendentes saíram).
     */
    private fun replan(): Boolean {
        val v = HlsQualityControl.version
        if (v == planVersion || variants.isEmpty()) return false
        planVersion = v
        plan = HlsQualityControl.plan(url, variants, primary)
        if (primary) HlsQualityControl.publish(this, url, variants, level)
        if (level in plan.lowest..plan.highest && !(plan.fixed && level != plan.start)) return false
        switchTo(plan.start)
        return true
    }

    private fun switchTo(next: Int) {
        Log.i("GoatCore", "HLS ${variants[level].bandwidth / 1000} → ${variants[next].bandwidth / 1000} kbit/s")
        level = next
        if (primary) HlsQualityControl.publish(this, url, variants, level)
        video.mediaUrl = variants[next].uri
        slow = 0
        fast = 0
        video.pending.clear()
        video.resync = true
        video.lastReload = 0
    }

    /** O pedaço seguinte do stream: um segmento (ou, com o áudio à parte, o que os dois já juntaram); null no fim. */
    private fun nextChunk(): ByteArray? {
        val m = merger
        if (m == null) {
            val data = video.next() ?: return null
            // A playlist principal pode ter dito agora que o áudio vem à parte: este já vai pelo junta-dois.
            merger?.let { mm ->
                mm.video(data)
                return takeMerged() ?: nextChunk()
            }
            return data
        }
        while (true) {
            // O lado que vai mais atrás lê o segmento seguinte (o vídeo primeiro, num empate); um que acabou deixa os
            // outros irem até ao fim.
            val lane = (listOf(video) + audios + subtitles).filter { !it.done }.minByOrNull { it.seconds }
            if (lane == null || (video.done && audios.all { it.done })) {
                m.flush()
                return takeMerged()
            }
            if (lane in subtitles) {
                val i = subtitles.indexOf(lane)
                try {
                    lane.next()?.let { m.subtitles(it, i, lane.language) }
                } catch (e: IOException) {
                    Log.w("GoatCore", "HLS subtitles ${lane.language}: ${e.message}")
                    lane.failed = true
                }
            } else {
                val data = lane.next()
                if (data != null) {
                    if (lane === video) {
                        m.video(data)
                    } else {
                        // O papel, os canais e o nome da faixa vão no PMT (para o menu do áudio os mostrar).
                        lane.rendition?.let { m.describeAudio(audios.indexOf(lane), it.role, it.channels, it.name) }
                        m.audio(data, audios.indexOf(lane), lane.language)
                    }
                }
            }
            m.unsupported?.let { throw UnsupportedStream(it) }
            takeMerged()?.let { return it }
        }
    }

    private fun takeMerged(): ByteArray? {
        if (merged.size() == 0) return null
        return merged.toByteArray().also { merged.reset() }
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        while (true) {
            current?.let { stream ->
                val n = stream.read(b, off, len)
                if (n >= 0) return n
                stream.close()
                current = null
            }
            current = (nextChunk() ?: return -1).inputStream()
        }
    }

    override fun close() {
        HlsQualityControl.closed(this)
        liveCheck?.let(HlsLiveStall::release)
        runCatching { current?.close() }
        current = null
    }

    private companion object {
        /** Uma playlist maior do que isto não é uma playlist (é um ficheiro de vídeo servido como tal). */
        const val MAX_PLAYLIST_BYTES = 8 shl 20
        /** Mais línguas à parte seriam mais pedidos por segmento, na única ligação. */
        const val MAX_AUDIO = 4
        const val MAX_SUBTITLES = 4
    }
}
