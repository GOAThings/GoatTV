package cc.slokker.itv.ui.player.goatcore

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.media3.common.MimeTypes
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.media.Afd
import cc.slokker.itv.media.AudioDrift
import cc.slokker.itv.media.AudioFrameReader
import cc.slokker.itv.media.AutoCrop
import cc.slokker.itv.media.BlackBars
import cc.slokker.itv.media.CropRect
import cc.slokker.itv.media.AudioLeveler
import cc.slokker.itv.media.OutputLatency
import cc.slokker.itv.media.VoiceDownmix
import cc.slokker.itv.media.Codec
import cc.slokker.itv.media.Mpeg2Reader
import cc.slokker.itv.media.NalReader
import cc.slokker.itv.media.TrackKind
import cc.slokker.itv.media.TsClock
import cc.slokker.itv.media.StreamDemuxer
import cc.slokker.itv.media.ClosedCaptions
import cc.slokker.itv.media.CaptionDecoder
import cc.slokker.itv.media.TeletextDecoder
import cc.slokker.itv.media.TeletextPage
import cc.slokker.itv.media.TeletextStore
import cc.slokker.itv.media.TsListener
import cc.slokker.itv.media.TsSample
import cc.slokker.itv.media.TsTrack
import cc.slokker.itv.media.Deinterlacing
import cc.slokker.itv.media.InterlaceVerdict
import cc.slokker.itv.media.PictureLook
import cc.slokker.itv.media.ToneMapping
import cc.slokker.itv.media.Upscaling
import cc.slokker.itv.media.VideoInfo
import cc.slokker.itv.playback.FpsEstimator
import cc.slokker.itv.media.VideoStart
import cc.slokker.itv.media.ErrorConcealment
import cc.slokker.itv.media.WebVtt
import cc.slokker.itv.media.ZapStages
import cc.slokker.itv.ui.loading.OpeningMirror
import cc.slokker.itv.ui.player.engine.PLAYER_LOGS
import cc.slokker.itv.ui.player.engine.ZapTrace
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * O motor GoatCore no Android (experimental): o stream separa-se no núcleo partilhado (TsDemuxer, NalReader,
 * AudioFrameReader, os mesmos da Apple) e cada faixa vai para o MediaCodec do aparelho. O som (AudioTrack) é o relógio;
 * sem som, o relógio é o do sistema a partir da primeira imagem.
 *
 * Três threads: a da rede (lê e separa), a do vídeo e a do som. Uma instância por canal: para mudar de canal, [stop]
 * e outra nova (como na Apple, nada do canal anterior chega ao seguinte).
 */
class GoatCorePlayer(
    surface: Surface,
    private val listener: Listener,
    /** Vídeo por software (Definições → Descodificador; sempre no emulador, onde o de hardware bloqueia em 1080p). */
    private val softwareVideo: Boolean = false,
    /** Som por software (Definições → Descodificador de áudio): o FFmpeg da app antes do descodificador do aparelho. */
    private val softwareAudio: Boolean = false,
    /** Só no debug: guarda aqui os primeiros 12 MB do stream (para os analisar no PC). */
    private val capture: java.io.File? = null,
    /**
     * O motor do canal anterior a fechar: espera-se por ele antes de criar os descodificadores (os de 4K, sobretudo,
     * são poucos; criados antes de o anterior os largar, o sistema tira um a meio).
     */
    previous: Thread? = null,
    /** O AC-3/E-AC-3 vai tal como vem para a TV ou o recetor (Definições → Passthrough), se eles o aceitarem. */
    private val passthrough: Boolean = false,
    /**
     * O descodificador deve converter este vídeo para SDR (a TV não aceita o HDR dele, ou "Converter para SDR"); ver
     * HdrType.needsSdr.
     */
    private val needsSdr: (VideoInfo) -> Boolean = { false },
    /** Nivelar o volume ([Prefs.AudioLevel]): só no PCM que sai daqui (em passthrough não se mexe no som). */
    private val audioLevel: String = Prefs.AudioLevel.OFF,
    /** O canal, para começar no ganho com que ele ficou da última vez (ver [levelGains]). */
    private val levelKey: String = "",
    /** Definições → Desentrelaçar (Prefs.Deinterlace): nos canais entrelaçados, a GPU tira o "pente" (ver [VideoGpuStage]). */
    private val deinterlace: String = cc.slokker.itv.data.Prefs.Deinterlace.OFF,
    /** O atraso do som à mão (Prefs.audioDelayMs): + o som mais tarde, − mais cedo. Soma-se ao automático. */
    private val audioDelayMs: Int = 0,
    /**
     * O atraso da saída de som (Bluetooth e outras saídas lentas) acerta-se sozinho (Prefs.audioDelayAuto; ver
     * [RouteLatency]). Desligado, o relógio é o de antes: o carimbo do AudioTrack tal como vem, e nada em passthrough.
     */
    private val audioDelayAuto: Boolean = true,
    /** Vozes mais claras (Prefs.AudioVoices; ver media/VoiceDownmix): só no PCM que sai daqui, como o nivelamento. */
    private val audioVoices: Boolean = false,
    /**
     * A saída de som só leva estéreo (a TV sem recetor, auscultadores)? Pergunta-se ao abrir cada faixa com canal
     * central: só então a mistura para estéreo se faz aqui (um recetor que aceita os canais todos fica com eles).
     */
    private val stereoOutput: () -> Boolean = { true },
    /**
     * Definições → Imagem (o brilho, o contraste, a saturação e a nitidez), lido a cada imagem: com algum fora do 0
     * ao abrir, o vídeo de 8 bits SDR passa pela GPU (ver [VideoGpuStage]), e a partir daí mudam sem reabrir o canal.
     */
    private val picture: () -> PictureLook = { PictureLook() },
    /**
     * Definições → Imagem → Aumentar a imagem (Prefs.Upscale; ver [VideoGpuStage] e media/Upscaling): só na imagem
     * principal (quem cria o player passa "off" nas outras), só no 8 bits SDR mais pequeno do que o ecrã.
     */
    private val upscale: String = Prefs.Upscale.OFF,
    /** O tamanho da superfície do vídeo agora (largura, altura), para saber logo se vale a pena aumentar; null sem ela. */
    private val surfaceSize: () -> IntArray? = { null },
    /**
     * Cortar as barras pretas (Prefs.autoCrop; ver media/AutoCrop): o vídeo de 8 bits SDR passa pela GPU, que mede as
     * barras e mostra só o [crop]; o AFD do canal lê-se de cada imagem. Quem mostra decide o [crop] (o modo Ajustar, o
     * tamanho do ecrã) pelo [Listener.onActiveArea].
     */
    private val autoCrop: Boolean = false,
) {
    interface Listener {
        fun onFirstFrame(ms: Long)
        fun onTracks(tracks: List<TsTrack>)
        /** Falhou; [unsupported]: um formato que este aparelho (ou este motor) não toca, e outro motor talvez sim. */
        fun onError(why: String, unsupported: Boolean, cause: Throwable?)
        fun onEnded()
        /** O tamanho do vídeo e a proporção de cada píxel ([VideoInfo.pixelRatio]). */
        fun onVideoSize(width: Int, height: Int, pixelRatio: Float) {}

        /** O que o SPS diz do vídeo (tamanho, cadência, cor/HDR): a primeira vez e quando muda. */
        fun onVideoInfo(info: VideoInfo) {}

        /** O vídeo traz legendas fechadas (CEA-608): passam a poder escolher-se ([CAPTIONS]). */
        fun onCaptionsFound() {}

        /** Legendas a mostrar às [atUs] (o relógio do motor, ver [nowUs]), durante [durationUs] (ou até às seguintes). */
        fun onCues(atUs: Long, cues: List<androidx.media3.common.text.Cue>, durationUs: Long) {}

        /** Cortar as barras pretas: a parte do quadro com imagem mudou (a imagem toda quando deixa de haver barras). */
        fun onActiveArea(area: CropRect) {}
    }

    /**
     * Cortar as barras pretas: o rectângulo do quadro a mostrar (ver [Listener.onActiveArea]); muda com o canal a dar e
     * vale na imagem seguinte.
     */
    @Volatile var crop: CropRect = CropRect.FULL

    /** Quando mudar o corte (só com [autoCrop]); usa-se sincronizado nele (a thread do vídeo e a da GPU). */
    private val cropper: AutoCrop? = if (autoCrop) AutoCrop() else null

    /** O AFD de cada imagem que entrou no descodificador, pelo tempo dela (só na thread do vídeo). */
    private val afds = java.util.TreeMap<Long, Int>()

    private fun cropChanged(change: AutoCrop.() -> Boolean) {
        val c = cropper ?: return
        val area = synchronized(c) { if (c.change()) c.active else null } ?: return
        Log.i(TAG, "auto crop: picture area ${area.left} ${area.top} ${area.right} ${area.bottom}")
        listener.onActiveArea(area)
    }

    /** Números para o laboratório e para o registo. */
    class Stats {
        @Volatile var videoUnits = 0
        @Volatile var framesRendered = 0
        @Volatile var framesLate = 0
        @Volatile var audioFrames = 0
        @Volatile var decoderErrors = 0
        @Volatile var jumps = 0
        /** Os saltos do relógio do som, e as vezes que ele se acertou por faltar som (ver [AudioDrift]). */
        @Volatile var audioJumps = 0
        @Volatile var audioSteps = 0
        @Volatile var codecInputs = 0
        @Volatile var codecOutputs = 0
        @Volatile var codecFormatChanges = 0
        @Volatile var configured = false
        /** Ver [ErrorConcealment.dropped]. */
        @Volatile var concealed = 0
        /** Os bytes que chegaram do stream (a rede, o HLS ou o anel da pausa): o débito de "Informação do stream". */
        @Volatile var bytesRead = 0L
        /** As amostras do vídeo e do som escolhido que o demuxer tirou (ver FreezeWatch: bytes sem nada que se descodifique). */
        @Volatile var samples = 0L
    }

    val stats = Stats()

    /**
     * O fecho do motor anterior: larga-se logo que se esperou por ele (cada motor a guardar o anterior fazia uma cadeia
     * com todos os canais por onde se passou, e a app ficava sem memória ao fim de uns zaps em 4K).
     */
    @Volatile private var previous: Thread? = previous

    private fun waitPrevious() {
        previous?.join(2_000)
        previous = null
    }

    /** [scan]: como foi captada ([SCAN_PROGRESSIVE], [SCAN_BOTTOM_FIRST]; 0 = entrelaçada, o campo de cima primeiro). */
    private class VideoUnit(
        val data: ByteArray,
        val ptsUs: Long,
        val keyframe: Boolean,
        val scan: Int = SCAN_PROGRESSIVE,
        val afd: Int = Afd.NONE,
        /** Só no caminho geral ([MediaFeed]): o formato, e como vem cifrada. */
        val setup: MediaSetup? = null,
        val crypto: MediaCodec.CryptoInfo? = null,
    )

    /** Um bloco de som para o descodificador, com o formato da faixa; [MARK] diz "mudou a faixa". */
    private class AudioUnit(
        val data: ByteArray,
        val ptsUs: Long,
        val format: cc.slokker.itv.media.AudioFormat?,
        /** Só no caminho geral, em vez do [format]. */
        val setup: MediaSetup? = null,
        val crypto: MediaCodec.CryptoInfo? = null,
    )

    /** O som a tocar, para quem o descodifica: do núcleo partilhado ou do caminho geral. */
    private class Sound(
        val mime: String,
        val rate: Int,
        val channels: Int,
        val init: List<ByteArray>,
        val name: String,
        /** A codificação para o mandar em bruto (passthrough), se houver. */
        val encoding: Int?,
        val aac: Boolean,
        val setup: MediaSetup? = null,
        /** O formato, no núcleo partilhado (no caminho geral é o [setup]). */
        val format: cc.slokker.itv.media.AudioFormat? = null,
        val mediaFormat: () -> MediaFormat,
    ) {
        val encrypted: Boolean get() = setup?.encrypted == true
        val ffmpeg: Boolean get() = !encrypted && (isPcm || SoftDecoders.playsAudio(mime))
        private val pcm = setup?.format?.pcmEncoding ?: -1
        private val isPcm: Boolean get() = mime == MimeTypes.AUDIO_RAW && PcmDecoder.supports(pcm)

        fun decoder(): SoundDecoder = if (isPcm) PcmDecoder(rate, channels, pcm) else SoftDecoders.audio(mime, rate, channels, init)

        /** Este bloco é do mesmo som (o descodificador serve)? */
        fun takes(unit: AudioUnit): Boolean =
            if (setup == null && unit.setup == null) unit.format == format
            else unit.setup === setup || (unit.setup != null && setup != null && setup.sameSound(unit.setup))
    }

    private fun soundOf(unit: AudioUnit): Sound? {
        unit.setup?.let { s ->
            val f = s.format
            return Sound(
                s.mime, f.sampleRate, f.channelCount, f.initializationData, s.mime.substringAfter('/'),
                encodingOf(MediaFeed.codecOf(s.mime)).takeIf { !s.encrypted }, aac = s.mime == MimeTypes.AUDIO_AAC, setup = s,
            ) { s.mediaFormat() }
        }
        val f = unit.format ?: return null
        // O MP3 (as rádios) tem descodificador próprio; o MP2 (a TV) é o "audio/mpeg-L2".
        val mime = (if (f.codec == Codec.MPEG_AUDIO && f.mpegLayer == 3) MediaFormat.MIMETYPE_AUDIO_MPEG else mimeOf(f.codec)) ?: return null
        val aac = f.codec == Codec.AAC_ADTS || f.codec == Codec.AAC_LATM
        val config = f.config
        return Sound(mime, f.sampleRate, f.channels, listOfNotNull(config.takeIf { it.isNotEmpty() }), "${f.codec}", encodingOf(f.codec), aac, format = f) {
            MediaFormat.createAudioFormat(mime, f.sampleRate, f.channels).also { if (aac) it.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(config)) }
        }
    }

    /** O que cada faixa de áudio tem dos últimos segundos (para mudar de faixa sem esperar pelo som que vem à frente). */
    private class AudioTrackState(val track: TsTrack) {
        val reader = AudioFrameReader(track.codec)
        val clock = TsClock()
        val recent = ArrayDeque<AudioUnit>()
    }

    private val videoQueue = LinkedBlockingQueue<VideoUnit>()

    /**
     * Os bytes de vídeo na fila: a rede lê à frente até [MAX_VIDEO_BYTES] (em 4K, 600 imagens passavam dos 100 MB e a
     * app ficava sem memória a mudar de canal).
     */
    private val videoBytes = java.util.concurrent.atomic.AtomicLong()

    private fun queueVideo(unit: VideoUnit) {
        while (running && (videoBytes.get() > MAX_VIDEO_BYTES || videoQueue.size >= MAX_PICTURES && !soundMissing)) Thread.sleep(5)
        videoBytes.addAndGet(unit.data.size.toLong())
        if (unit.ptsUs > lastQueuedPtsUs || lastQueuedPtsUs - unit.ptsUs > 10_000_000) lastQueuedPtsUs = unit.ptsUs
        videoQueue.put(unit)
    }

    /** Não há som à espera, num canal que o tem: vem atrás das imagens, e parar de ler por causa delas não o deixava chegar. */
    private val soundMissing: Boolean get() = audioPid >= 0 && !audioFailed && audioQueue.isEmpty()

    @Volatile private var lastQueuedPtsUs = Long.MIN_VALUE

    /** Quanto vídeo já chegou e ainda não se viu (ms): o buffer, para a página Ligação. */
    val bufferedMs: Long
        get() {
            // Sem imagem, o que se ouve é que diz onde vai.
            val shown = if (videoOff) nowPtsUs() else lastShownPtsUs
            val queued = lastQueuedPtsUs
            if (shown == Long.MIN_VALUE || queued == Long.MIN_VALUE) return 0
            return ((queued - shown) / 1000).coerceIn(0, 60_000)
        }

    private fun takenVideo(unit: VideoUnit?): VideoUnit? {
        if (unit != null) videoBytes.addAndGet(-unit.data.size.toLong())
        return unit
    }
    private val audioQueue = LinkedBlockingQueue<AudioUnit>(2000)

    @Volatile private var running = true
    private val openedAt = SystemClock.elapsedRealtime()
    private var threads = emptyList<Thread>()

    /**
     * As etapas do arranque do canal, com os ms de cada uma (só no debug e no staging, tag GoatZap; ver
     * media/ZapStages): para medir na TV o que demora cada passo da mudança de canal. Escrevem-se de várias threads.
     */
    private val zapStages = if (PLAYER_LOGS) ZapStages(openedAt) else null

    private fun zap(stage: String, detail: () -> String = { "" }) {
        val z = zapStages ?: return
        val line = synchronized(z) { if (z.reached(stage)) null else z.mark(stage, SystemClock.elapsedRealtime(), detail()) } ?: return
        Log.d(ZAP_TAG, line)
    }

    // Rede (só a thread da rede).
    private var nal: NalReader? = null
    private var mpeg2: Mpeg2Reader? = null
    private var hevc = false

    /** O tipo do descodificador de vídeo do canal ("video/avc", "video/hevc", "video/mpeg2"). */
    @Volatile private var videoMime = MediaFormat.MIMETYPE_VIDEO_AVC
    private var videoPid = -1
    private var audioPid = -1
    private val audioTracks = HashMap<Int, AudioTrackState>()

    /** As legendas pedidas (o PID, -1 = desligadas); [NO_CHANGE] = nada pedido. */
    @Volatile private var requestedText = NO_CHANGE
    private var textPid = -1
    private var dvb: androidx.media3.extractor.text.dvb.DvbParser? = null
    private var teletext: TeletextDecoder? = null
    /** A faixa de legendas escolhida é WebVTT (de um HLS). */
    private var webVtt = false

    // As legendas fechadas (CEA-608) que vêm dentro do vídeo: descodificam-se sempre (ao escolher, o ecrã de agora já
    // se sabe), pela ordem em que as imagens se mostram (com imagens B, a de descodificação é outra).
    private val captions = CaptionDecoder()
    private val captionQueue = ArrayList<Pair<Long, ByteArray>>()
    private var captionsFound = false
    private var captionsOn = false
    private var captionLines: List<String> = emptyList()
    private var captionLinesAt = 0L

    /**
     * Os últimos PES de cada faixa de legendas (DVB e teletexto), escolhida ou não: ao escolher uma, o que já passou
     * descodifica-se logo, em vez de só se ver o que chega depois (o motor lê ~20 s à frente da imagem).
     */
    private val recentText = HashMap<Int, ArrayDeque<TsSample>>()
    private var allTracks: List<TsTrack> = emptyList()

    /**
     * O teletexto todo do canal (ver TeletextStore): lê-se sempre a faixa dele, com o limite da pré-cache, para a
     * página 100 aparecer logo ao abrir. Usa-se sincronizado nele (a thread da rede escreve, o ecrã lê).
     */
    val teletextPages = TeletextStore()

    /** Mostra as legendas da faixa [pid] (DVB) ou da página de teletexto ([teletextKey]), ou nenhuma com -1. */
    fun selectText(pid: Int) {
        requestedText = pid
    }

    /**
     * A última imagem mostrada (ou, num canal só de som ou sem imagem, o último som escrito): elapsedRealtime, 0 antes
     * da primeira.
     */
    @Volatile private var lastOutputAt = 0L

    /** Há quanto tempo não sai imagem (ou som, sem vídeo): parado à espera de dados se for muito. 0 antes de começar. */
    val starvedMs: Long get() = lastOutputAt.takeIf { it > 0 }?.let { SystemClock.elapsedRealtime() - it } ?: 0

    /** Já saiu a primeira imagem (ou o primeiro som, sem vídeo). */
    val started: Boolean get() = lastOutputAt > 0

    /** O canal tem vídeo (o [bufferedMs] conta pelo vídeo: num canal só de som fica a 0). */
    val hasVideo: Boolean get() = videoPid >= 0

    /** O som vai em bruto para a TV ou o recetor (passthrough): fora de 1× cala-se (ver [setSpeed]). */
    val bitstreaming: Boolean get() = bitstreamTrack != null

    /** O tempo do relógio agora (µs), ou Long.MIN_VALUE antes de começar: as legendas acertam-se por ele. */
    val nowUs: Long get() = videoNowUs()

    /** A faixa de áudio pedida (o menu ou a língua das Definições); -1 = a escolhida ao abrir. */
    @Volatile private var requestedAudio = -1

    /** A faixa de áudio a tocar (o PID), ou -1. */
    val selectedAudio: Int get() = audioPid
    private val videoClock = TsClock()
    private val videoStart = VideoStart()
    /** Faltaram dados: fica a última imagem boa até à próxima imagem-chave (ver [ErrorConcealment]). Sempre ligado. */
    private val conceal = ErrorConcealment()

    /** O stream é um MP4 fragmentado (num MP4, a [TsSample.discontinuity] é um moov novo: recomeça numa imagem-chave). */
    @Volatile private var mp4Input = false

    /** Imagens que não foram para o descodificador por faltarem dados (para o painel das estatísticas). */
    val concealedFrames: Int get() = stats.concealed

    /** A esconder uma falha de dados agora (a última imagem fica): o FreezeWatch não julga a imagem parada. */
    val concealing: Boolean get() = conceal.concealing

    /** O tempo (ms) da última imagem mostrada, ou -1 antes da primeira (ver FreezeWatch). */
    val shownPtsMs: Long get() = lastShownPtsUs.let { if (it == Long.MIN_VALUE) -1L else it / 1000 }

    /** Os conjuntos de parâmetros da última imagem-chave (Annex B), para configurar o descodificador. */
    @Volatile private var csd: List<ByteArray> = emptyList()

    /** O que o SPS em uso diz do vídeo (a cor vai para o descodificador ao configurar). */
    @Volatile private var videoInfo: VideoInfo? = null
    @Volatile private var audioFormat: cc.slokker.itv.media.AudioFormat? = null

    // Relógio: o tempo do vídeo que corresponde a [clockBaseRealtimeUs] (ou à cabeça do AudioTrack).
    @Volatile private var clockBasePtsUs = Long.MIN_VALUE
    @Volatile private var clockBaseRealtimeUs = 0L
    @Volatile private var audioTrack: AudioTrack? = null
    // Em PCM contar o que saiu, não os blocos que ainda estão na fila. Em
    // passthrough a posição do AudioTrack nem sempre é fiável.
    internal val playedAudioFrames: Long
        get() = audioTrack?.let { track ->
            runCatching { track.playbackHeadPosition.toLong() and 0xffffffffL }.getOrDefault(0L)
        } ?: if (bitstreamTrack != null) stats.audioFrames.toLong() else 0L
    @Volatile private var audioBasePtsUs = Long.MIN_VALUE
    @Volatile private var audioRate = 48000
    @Volatile private var firstFrameReported = false

    /** Onde o vídeo desenha; troca-se em [setVideoOutput] (o telemóvel que volta do segundo plano traz uma nova). */
    @Volatile private var surface: Surface = surface

    /**
     * Sem imagem (o telemóvel em segundo plano com "Ouvir em segundo plano"; ver [setVideoOutput]): o descodificador
     * do vídeo está fechado, a rede e o som continuam, e o vídeo que chega fica na fila só até deixar de servir.
     */
    @Volatile var videoOff = false
        private set

    /** A thread do vídeo não tem nenhum descodificador a desenhar na superfície (antes de o configurar, ou parada). */
    @Volatile private var videoParked = true

    /**
     * [surface] null: larga a imagem e fica só com o som (a ligação continua). Espera que o descodificador largue a
     * superfície antiga (quem chama vai deixá-la ir). Com uma superfície: a imagem volta, a partir da imagem-chave do
     * momento (as anteriores já passaram).
     */
    fun setVideoOutput(surface: Surface?) {
        if (surface == null) {
            if (videoOff) return
            videoOff = true
            Log.i(TAG, "video off (sound only)")
            val since = SystemClock.elapsedRealtime()
            while (running && !videoParked && SystemClock.elapsedRealtime() - since < 1_500) Thread.sleep(5)
            return
        }
        this.surface = surface
        if (!videoOff) return
        Log.i(TAG, "video on")
        videoOff = false
    }

    /**
     * Abre o canal: [input] é o stream que o núcleo partilhado lê (null: logo pelo caminho geral, um canal com o DRM do
     * sistema). O que ele não souber ler abre-se outra vez por [general], com os mesmos descodificadores, relógio e ecrã.
     */
    fun open(input: (() -> InputStream)?, general: GeneralInput? = null) {
        generalInput = general
        val net = Thread({ readLoop(input) }, "goatcore-net")
        // Prioridade de imagem e de som (como o ExoPlayer): o trabalho da app no arranque não lhes tira a CPU.
        val video = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            videoLoop()
        }, "goatcore-video")
        val audio = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            audioLoop()
        }, "goatcore-audio")
        threads = listOf(net, video, audio)
        threads.forEach { it.start() }
    }

    @Volatile private var paused = false
    @Volatile private var volume = 1f
    /** A velocidade (catch-up, gravações, atrás do direto): o som PCM acelera no AudioTrack e o relógio com ele. */
    @Volatile private var speed = 1f

    fun setSpeed(speed: Float) {
        if (speed == this.speed || speed <= 0f) return
        Log.i(TAG, "speed $speed (${if (audioTrack != null) "audio clock" else if (bitstreamTrack != null) "passthrough" else "system clock"})")
        // Pelo relógio do sistema: continua de onde está, a contar à velocidade nova.
        val now = nowPtsUs()
        if (now != Long.MIN_VALUE && audioTrack == null) startWallClock(now)
        audioClock.setSpeed(audioTrack, audioRate, speed)
        this.speed = speed
        audioTrack?.let { t -> runCatching { t.playbackParams = playbackParams(speed) } }
        // Em passthrough a TV não acelera o AC-3: fora de 1× o som em bruto cala-se (ver [bitstream]).
        bitstreamTrack?.let { b -> runCatching { if (speed != 1f) { b.pause(); b.flush() } else if (!paused) b.play() } }
    }

    private fun playbackParams(speed: Float) = android.media.PlaybackParams().setSpeed(speed).setPitch(1f)

    /** Pausa: o som pára (e com ele o relógio) e a imagem espera. A rede continua até as filas encherem. */
    fun setPaused(paused: Boolean) {
        if (paused == this.paused) return
        // Já, ao parar: a thread do som põe a tocar uma faixa parada que não seja por pausa (ver [give]).
        if (paused) this.paused = true
        videoWallClock = false
        videoClockTrack = null
        audioClock.forgetStamp()
        bitstreamTrack?.let { b -> runCatching { if (paused) b.pause() else b.play() } }
        val t = audioTrack
        if (t != null) {
            runCatching { if (paused) t.pause() else t.play() }
        } else if (paused) {
            pausedAtUs = nowPtsUs()
        } else if (pausedAtUs != Long.MIN_VALUE) {
            // Sem som, o relógio do sistema não pára sozinho: recomeça de onde estava.
            startWallClock(pausedAtUs)
            pausedAtUs = Long.MIN_VALUE
        }
        this.paused = paused
    }

    @Volatile private var pausedAtUs = Long.MIN_VALUE

    fun setVolume(volume: Float) {
        this.volume = volume
        audioTrack?.setVolume(volume)
        bitstreamTrack?.setVolume(volume)
    }

    /**
     * Onde vai o que se vê (ms, no tempo seguido do canal), ou -1 antes de começar: a última imagem mostrada, ou o
     * relógio num canal só de som. É por ela que a pausa do direto mede quanto está atrás.
     */
    val positionMs: Long
        get() {
            val shown = lastShownPtsUs
            if (videoPid >= 0 && shown != Long.MIN_VALUE && !videoOff) return shown / 1000
            val now = nowPtsUs()
            return if (now == Long.MIN_VALUE) -1 else now / 1000
        }

    @Volatile private var lastShownPtsUs = Long.MIN_VALUE

    fun stop() {
        if (running) {
            Log.i(TAG, "stop after ${SystemClock.elapsedRealtime() - openedAt} ms: units=${stats.videoUnits} shown=${stats.framesRendered} " +
                "late=${stats.framesLate}${synchronized(lateRuns) { lateRuns.joinToString("") { " [${it[0]}-${it[1]}ms x${it[2]}]" } }} audio=${stats.audioFrames} jumps=${stats.jumps}+${stats.audioJumps} steps=${stats.audioSteps} concealed=${stats.concealed} decoderErrors=${stats.decoderErrors} " +
                "configured=${stats.configured} in=${stats.codecInputs} out=${stats.codecOutputs} formats=${stats.codecFormatChanges} " +
                "video=${threads.getOrNull(1)?.state}" +
                nal?.let { " interlaced=${it.interlaced} frames=${it.frames} fieldPairs=${it.fieldPairs} loneFields=${it.loneFields}" }.orEmpty())
        }
        running = false
        previous = null
        threads.forEach { it.interrupt() }
        threads.forEach { runCatching { it.join(1500) } }
        // O que estava à espera sai já da memória (até 24 MB de vídeo).
        videoQueue.clear()
        videoBytes.set(0)
        audioQueue.clear()
        threads = emptyList()
    }

    // ---- Rede e núcleo partilhado ------------------------------------------------------------

    private var generalInput: GeneralInput? = null

    /** O canal a dar vem pelo caminho geral. */
    val general: Boolean get() = feeding

    /** O canal a dar vai pelo caminho geral (ver [MediaFeed]); as faixas dele, pelo PID. */
    @Volatile private var feeding = false
    @Volatile private var mediaFormats: Map<Int, androidx.media3.common.Format> = emptyMap()
    private var separateTracks = false

    /** O caminho geral também não toca este canal: segue o que o núcleo souber ler dele (a imagem sem o som, ou o contrário). */
    private var ignoreForeign = false

    private fun readLoop(input: (() -> InputStream)?) {
        try {
            var why: UnsupportedStream? = null
            if (input != null) {
                try {
                    readStream(input)
                } catch (e: UnsupportedStream) {
                    // Pedido como HLS sem o ser (tenta-se o outro formato), cifrado sem chave, ou já a dar: não é caso para o geral.
                    if (generalInput == null || e is NotHlsPlaylist || e.message.orEmpty().startsWith("DRM:") || stats.samples > 0) throw e
                    why = e
                }
                if (why == null) return ended()
                Log.i(TAG, "general input: ${why.message}")
                cc.slokker.itv.data.Journal.add("General input: ${why.message}")
                startOver()
            }
            val failure = try {
                readGeneral(generalInput ?: return)
                null
            } catch (e: Exception) {
                e
            }
            if (failure == null) return ended()
            if (!running) return
            if (why is ForeignTracks && input != null && stats.framesRendered == 0) {
                Log.i(TAG, "general input failed (${failure.message}), playing the known tracks only")
                startOver()
                ignoreForeign = true
                LiveSocketDataSource.knownOnly.set(true)
                readStream(input)
                return ended()
            }
            throw generalFailure(failure, why)
        } catch (e: InterruptedException) {
            // stop()
        } catch (e: UnsupportedStream) {
            fail(e.message ?: "unsupported stream", unsupported = true, cause = e)
        } catch (e: Exception) {
            fail("network: ${e.message}", cause = e)
        }
    }

    private fun ended() {
        // O fim do ficheiro não é o fim do que se vê: as filas têm até uns 20 s (o fim de uma gravação também).
        drain()
        if (running) listener.onEnded()
    }

    /** O que correu mal no caminho geral, dito como no outro: formato que não se toca, DRM, ou a rede. */
    private fun generalFailure(e: Exception, why: UnsupportedStream?): Exception {
        val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
        return when {
            causes.any { it is androidx.media3.exoplayer.drm.DrmSession.DrmSessionException } -> UnsupportedStream("DRM: ${causes.last().message}")
            e is UnsupportedStream -> e
            // Conhece-se o contentor e nenhum leitor o abre (o ASF): não é um engano da ligação.
            why is UnsupportedFormat && e is androidx.media3.exoplayer.source.UnrecognizedInputFormatException ->
                UnsupportedFormat(why.message.orEmpty())
            e is androidx.media3.common.ParserException || e is androidx.media3.exoplayer.source.UnrecognizedInputFormatException ->
                UnsupportedStream(why?.message ?: e.message ?: "unsupported stream")
            else -> e
        }
    }

    /** Larga o que o primeiro leitor viu do canal, para outro o ler do início. */
    private fun startOver() {
        feeding = false
        nal = null
        mpeg2 = null
        hevc = false
        videoKnown = false
        videoPid = -1
        audioPid = -1
        audioTracks.clear()
        mediaFormats = emptyMap()
        csd = emptyList()
        videoInfo = null
        recentText.clear()
        demuxer = null
        videoQueue.clear()
        videoBytes.set(0)
        audioQueue.clear()
        lastQueuedPtsUs = Long.MIN_VALUE
    }

    // ---- O caminho geral ----

    private fun readGeneral(input: GeneralInput) {
        feeding = true
        zap("open") { "general" }
        MediaFeed(input, object : MediaFeed.Sink {
            override val alive: Boolean get() = running
            override val playedUs: Long get() = nowPtsUs()
            override val audio: Int get() = audioPid
            override val text: Int get() = textPid
            override val videoFull: Boolean get() = videoBytes.get() > MAX_VIDEO_BYTES || videoQueue.size > MAX_PICTURES - 2 && !soundMissing
            override fun step() = applyRequests()
            override val audioFull: Boolean get() = audioQueue.remainingCapacity() < 8

            override fun bytes(count: Int) {
                // De várias threads (uma por ligação): o número é só para mostrar.
                stats.bytesRead += count
            }

            override fun tracks(tracks: List<TsTrack>, formats: Map<Int, androidx.media3.common.Format>, separate: Boolean) {
                mediaFormats = formats
                separateTracks = separate
                allTracks = tracks
                videoPid = tracks.firstOrNull { it.kind == TrackKind.VIDEO }?.pid ?: -1
                val audios = tracks.filter { it.kind == TrackKind.AUDIO }
                audioTracks.keys.retainAll(audios.map { it.pid }.toSet())
                for (t in audios) audioTracks[t.pid] = AudioTrackState(t)
                if (audioPid !in audioTracks) {
                    val playable = audios.filter(::playable)
                    audioPid = (playable.firstOrNull { (formats[it.pid]?.selectionFlags ?: 0) and androidx.media3.common.C.SELECTION_FLAG_DEFAULT != 0 }
                        ?: playable.firstOrNull() ?: audios.firstOrNull())?.pid ?: -1
                }
                zap("tracks") { tracks.joinToString(" ") { formats[it.pid]?.sampleMimeType.orEmpty() } }
                listener.onTracks(tracks)
            }

            override fun video(setup: MediaSetup, data: ByteArray, ptsUs: Long, keyframe: Boolean, crypto: MediaCodec.CryptoInfo?) =
                feedVideo(setup, data, ptsUs, keyframe, crypto)

            override fun audio(pid: Int, setup: MediaSetup, data: ByteArray, ptsUs: Long, crypto: MediaCodec.CryptoInfo?) =
                feedAudio(pid, AudioUnit(data, ptsUs, null, setup, crypto))

            override fun text(pid: Int, data: ByteArray, ptsUs: Long) {
                val sample = TsSample(ptsUs * 9 / 100, -1, data, randomAccess = true, discontinuity = false)
                remember(pid, sample)
                if (pid == textPid) text(sample)
            }
        }).run()
    }

    private var feedSetup: MediaSetup? = null

    private fun feedVideo(setup: MediaSetup, data: ByteArray, ptsUs: Long, keyframe: Boolean, crypto: MediaCodec.CryptoInfo?) {
        if (setup !== feedSetup) {
            feedSetup = setup
            videoMime = setup.mime
            hevc = setup.mime == MediaFormat.MIMETYPE_VIDEO_HEVC
            feedInfo(setup)
        }
        stats.samples++
        val clear = crypto == null
        if (clear && (hevc || setup.mime == MediaFormat.MIMETYPE_VIDEO_AVC || setup.mime == MediaFormat.MIMETYPE_VIDEO_MPEG2)) {
            captions(data, ptsUs * 9 / 100, mpeg2 = setup.mime == MediaFormat.MIMETYPE_VIDEO_MPEG2)
        }
        stats.videoUnits++
        queueVideo(VideoUnit(data, ptsUs, keyframe, if (interlacedVideo) 0 else SCAN_PROGRESSIVE, if (clear) afdOf(data) else Afd.NONE, setup, crypto).also(::firstKey))
    }

    /** O que se sabe do vídeo: o SPS (H.264 e HEVC) e, no resto, o que o contentor diz. */
    private fun feedInfo(setup: MediaSetup) {
        val f = setup.format
        interlacedVideo = false
        if (hevc || setup.mime == MediaFormat.MIMETYPE_VIDEO_AVC) {
            spsInfo(f.initializationData.flatMap(::nalsOf))
            videoInfo?.let { interlacedVideo = it.interlaced }
            if (videoInfo != null) return
        }
        val color = f.colorInfo
        val ratio = f.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
        val info = VideoInfo(
            width = f.width.coerceAtLeast(0),
            height = f.height.coerceAtLeast(0),
            fps = f.frameRate.coerceAtLeast(0f),
            bitDepth = color?.lumaBitdepth?.takeIf { it > 0 } ?: if (color != null && androidx.media3.common.ColorInfo.isTransferHdr(color)) 10 else 8,
            primaries = color?.let { androidx.media3.common.ColorInfo.colorSpaceToIsoColorPrimaries(it.colorSpace) } ?: 2,
            transfer = color?.let { androidx.media3.common.ColorInfo.colorTransferToIsoTransferCharacteristics(it.colorTransfer) } ?: 2,
            matrix = 2,
            fullRange = color?.colorRange == androidx.media3.common.C.COLOR_RANGE_FULL,
            sarWidth = (ratio * 10_000).toInt(),
            sarHeight = 10_000,
        )
        videoInfo = info
        listener.onVideoInfo(info)
    }

    private fun feedAudio(pid: Int, unit: AudioUnit) {
        val state = audioTracks[pid] ?: return
        val channels = unit.setup?.format?.channelCount ?: 0
        if (channels > 0 && decodedChannels.put(pid, channels) != channels) listener.onTracks(allTracks)
        if (pid == audioPid) stats.samples++
        keep(state, unit)
        if (pid == audioPid) audioQueue.put(unit)
    }

    /** Os últimos segundos de cada faixa ficam guardados (ver [switchAudio]). */
    private fun keep(state: AudioTrackState, unit: AudioUnit) {
        state.recent.addLast(unit)
        while (state.recent.size > 1 && unit.ptsUs - state.recent.first().ptsUs > RECENT_AUDIO_US) state.recent.removeFirst()
    }

    private fun remember(pid: Int, sample: TsSample) {
        val recent = recentText.getOrPut(pid) { ArrayDeque() }
        recent.addLast(sample)
        if (recent.size > RECENT_TEXT) recent.removeFirst()
    }

    // ---- O núcleo partilhado ----

    private fun readStream(input: () -> InputStream) {
        val demuxer = StreamDemuxer(object : TsListener {
            override fun onTracks(tracks: List<TsTrack>) = tracksChanged(tracks)
            override fun onSample(track: TsTrack, sample: TsSample) = sample(track, sample)
        })
        this.demuxer = demuxer
        val out = capture?.let { runCatching { java.io.FileOutputStream(it) }.getOrNull() }
        var captured = 0L
        zap("open")
        // A ligação: a espera pela do canal anterior (o portão), o pedido e os cabeçalhos da resposta.
        input().also { zap("connected") }.use { stream ->
            val buf = ByteArray(64 * 1024)
            while (running) {
                val n = stream.read(buf)
                if (n < 0) break
                if (n > 0) zap("first byte")
                stats.bytesRead += n
                if (out != null && captured < 12L * 1024 * 1024) {
                    out.write(buf, 0, n)
                    captured += n
                }
                demuxer.feed(buf, 0, n)
                mp4Input = demuxer.isMp4
                demuxer.unsupported?.let { throw UnsupportedFormat(it) }
            }
        }
        out?.close()
        demuxer.flush()
        demuxer.unsupported?.let { throw UnsupportedFormat(it) }
    }

    /** Espera que as filas saiam (em pausa, espera); sem sair nada durante [DRAIN_STALL_MS] a dar, desiste. */
    private fun drain() {
        var last = lastOutputAt
        var since = SystemClock.elapsedRealtime()
        while (running && (videoQueue.isNotEmpty() || audioQueue.isNotEmpty())) {
            applyRequests()
            Thread.sleep(100)
            val now = SystemClock.elapsedRealtime()
            if (paused || lastOutputAt != last) {
                last = lastOutputAt
                since = now
            } else if (now - since > DRAIN_STALL_MS) {
                break
            }
        }
        // O que o descodificador e o som ainda têm por mostrar.
        if (running) Thread.sleep(500)
    }

    /** O demuxer da thread da rede (para o registo do arranque: os pacotes guardados antes do PMT). */
    private var demuxer: StreamDemuxer? = null

    private fun tracksChanged(tracks: List<TsTrack>) {
        allTracks = tracks
        synchronized(teletextPages) { teletextPages.tracks(tracks) }
        zap("tracks") { tracks.joinToString(" ") { it.codec.name } + " (${demuxer?.replayedPackets ?: 0} early packets replayed)" }
        Log.i(TAG, "tracks " + tracks.joinToString { "${it.codec}${it.language?.let { l -> "/$l" } ?: ""}" })
        listener.onTracks(tracks)
        val video = tracks.firstOrNull { it.kind == TrackKind.VIDEO }
        // Uma imagem, ou o único som, que o núcleo não separa (DTS, VC-1, MPEG-4, AV1…): o caminho geral lê-os.
        if (generalInput != null && !ignoreForeign && stats.samples == 0L) {
            val sound = tracks.any { it.kind == TrackKind.AUDIO && mimeOf(it.codec) != null && playable(it.codec) }
            if (video == null && tracks.any { it.foreign == TrackKind.VIDEO }) throw ForeignTracks("a video format the shared core does not read")
            if (!sound && tracks.any { it.foreign == TrackKind.AUDIO }) throw ForeignTracks("an audio format the shared core does not read")
        }
        if (video != null && video.pid != videoPid) {
            videoPid = video.pid
            when (video.codec) {
                Codec.H264 -> { nal = NalReader(hevc = false).apply { pairFields = false }; hevc = false; videoMime = MediaFormat.MIMETYPE_VIDEO_AVC }
                Codec.HEVC -> { nal = NalReader(hevc = true); hevc = true; videoMime = MediaFormat.MIMETYPE_VIDEO_HEVC }
                // O MPEG-2 (canais SD de cabo e satélite): muitas boxes têm descodificador de hardware para ele.
                // Nas que não têm, descodifica o FFmpeg da app (ver [decodeVideo]).
                Codec.MPEG2_VIDEO -> if (hasDecoder(MediaFormat.MIMETYPE_VIDEO_MPEG2) || SoftDecoders.playsVideo(MediaFormat.MIMETYPE_VIDEO_MPEG2)) {
                    mpeg2 = Mpeg2Reader()
                    videoMime = MediaFormat.MIMETYPE_VIDEO_MPEG2
                } else {
                    throw UnsupportedFormat("no video decoder for MPEG-2")
                }
                else -> throw UnsupportedFormat("unsupported video ${video.codec}")
            }
            videoKnown = video.codec == Codec.H264 || video.codec == Codec.HEVC || mpeg2 != null
        }
        // Lê-se o som de todas as faixas que se sabem ler (para poder mudar de uma para outra a meio).
        val audios = tracks.filter { it.kind == TrackKind.AUDIO && mimeOf(it.codec) != null }
        audioTracks.keys.retainAll(audios.map { it.pid }.toSet())
        for (t in audios) if (t.pid !in audioTracks) audioTracks[t.pid] = AudioTrackState(t)
        // A primeira faixa de áudio que este aparelho descodifica (um canal com MP2 e AC-3 toca o que puder).
        if (audioPid !in audioTracks) {
            audioPid = (audios.firstOrNull { playable(it.codec) } ?: audios.firstOrNull())?.pid ?: -1
        }
    }

    /** Este som toca aqui: há descodificador, ou vai em bruto para a TV (passthrough). */
    private fun playable(codec: Codec): Boolean = Companion.playable(codec, passthrough)

    /** Este som do canal toca aqui (também o do caminho geral, que o núcleo não conhece)? */
    fun playable(track: TsTrack): Boolean {
        val mime = mediaFormats[track.pid]?.sampleMimeType ?: return playable(track.codec)
        return playsSound(mime) || (track.codec != Codec.UNKNOWN && playable(track.codec))
    }

    /** O formato da faixa [pid] no caminho geral, ou null. */
    internal fun mediaFormat(pid: Int): androidx.media3.common.Format? = mediaFormats[pid]

    /** Passa a tocar a faixa de áudio [pid] (o menu, ou a língua preferida). */
    fun selectAudio(pid: Int) {
        requestedAudio = pid
    }

    /** Na thread da rede: a faixa pedida passa a ser a que toca, a começar no som de agora (o que está guardado dela). */
    private fun switchAudio(pid: Int) {
        val state = audioTracks[pid] ?: return
        if (!playable(state.track)) {
            Log.w(TAG, "no decoder for audio ${state.track.codec}, keeping the current track")
            return
        }
        Log.i(TAG, "audio track -> ${state.track.codec}${state.track.language?.let { "/$it" } ?: ""}")
        // Faixas à parte (um DASH): a que se larga deixa de chegar, e a nova lê-se a partir de agora (ver MediaFeed).
        if (feeding && separateTracks) audioTracks.values.forEach { it.recent.clear() }
        audioPid = pid
        val now = nowPtsUs()
        audioQueue.clear()
        audioQueue.put(MARK)
        for (u in state.recent) if (now == Long.MIN_VALUE || u.ptsUs >= now - 100_000) audioQueue.put(u)
    }

    /** Na thread da rede: as faixas que se pediram entretanto no menu. */
    private fun applyRequests() {
        val requested = requestedAudio
        if (requested >= 0 && requested != audioPid) {
            requestedAudio = -1
            switchAudio(requested)
        }
        val text = requestedText
        if (text != NO_CHANGE) {
            requestedText = NO_CHANGE
            if (feeding && separateTracks) recentText.clear()
            switchText(text)
        }
    }

    private fun sample(track: TsTrack, sample: TsSample) {
        if (!running) return
        applyRequests()
        if (track.codec == Codec.TELETEXT && track.pid == teletextPages.pid) {
            synchronized(teletextPages) { teletextPages.feed(track.pid, sample.data) }
        }
        if (track.kind == TrackKind.SUBTITLE) remember(track.pid, sample)
        if (track.pid == videoPid || track.pid == audioPid) stats.samples++
        when (track.pid) {
            videoPid -> video(sample)
            textPid -> text(sample)
            in audioTracks -> audio(track.pid, sample)
        }
    }

    /** As imagens que chegaram antes da primeira que se pode mostrar (o canal apanhado a meio de um GOP). */
    private var skippedBeforeKey = 0

    /** Vai para a fila do vídeo a primeira imagem-chave (para o registo do arranque). */
    private fun firstKey(unit: VideoUnit) {
        if (zapStages == null || !unit.keyframe) return
        zap("keyframe") { "$videoMime ${unit.data.size} B, $skippedBeforeKey frames skipped before it" }
    }

    private fun video(sample: TsSample) {
        val reader = nal
        val mpeg2 = mpeg2
        if (reader == null && mpeg2 == null) return
        zap("video pes")
        val samplePts = videoClock.unwrap(sample.pts)
        if (videoClock.jumped) {
            stats.jumps++
            // As legendas guardadas são do tempo de antes do salto: já não se acertam com a imagem.
            recentText.clear()
            videoStart.restart()
        }
        // Faltaram dados (não um salto marcado pelo fornecedor, que se descodifica na mesma): ver [ErrorConcealment].
        if (sample.corrupt) conceal.lost(sample.lostNonReference)
        if (sample.discontinuity && !sample.corrupt && mp4Input) videoStart.restart()
        // Numa imagem entrelaçada por campos, sai com o segundo campo (os dois juntos, com o tempo do primeiro).
        if (mpeg2 != null) {
            captions(sample.data, samplePts, mpeg2 = true)
            // MPEG-2: a imagem vai como vem; o cabeçalho da sequência é o csd-0.
            val unit = mpeg2.next(sample.data, samplePts, samplePts)
            if (unit.parameterSets.isNotEmpty()) csd = unit.parameterSets
            if (csd.isEmpty() || !videoStart.pass(unit.keyframe, unit.pts)) {
                if (stats.videoUnits == 0) skippedBeforeKey++
                return
            }
            if (!concealed(unit.keyframe, unit.pts)) return
            stats.videoUnits++
            interlacedVideo = mpeg2.interlaced
            queueVideo(VideoUnit(unit.data, unit.pts * 100 / 9, unit.keyframe, scanOf(unit), afdOf(unit.data)).also(::firstKey))
            return
        }
        captions(sample.data, samplePts)
        // Um canal com intra refresh (sem imagens I) só diz por onde se pode voltar com o SEI recovery point.
        val recovery = conceal.concealing && ErrorConcealment.recoveryPoint(hevc, sample.data)
        val unit = reader!!.next(sample.data, samplePts, samplePts) ?: return
        // Os parâmetros mudaram a meio (outra qualidade do HLS, o canal mudou de resolução): o descodificador já está
        // configurado com os antigos, por isso os novos vão dentro desta imagem-chave e ele reconfigura-se sozinho.
        var inBand: ByteArray? = null
        if (unit.parameterSets.isNotEmpty()) {
            val sets = unit.parameterSets.map { annexB(it) }
            val changed = csd.isEmpty() || sets.size != csd.size || sets.indices.any { !sets[it].contentEquals(csd[it]) }
            if (csd.isNotEmpty() && changed) inBand = sets.fold(ByteArray(0)) { a, b -> a + b }
            csd = sets
            if (changed) spsInfo(unit.parameterSets)
        }
        val pts = unit.pts
        if (csd.isEmpty() || !videoStart.pass(unit.keyframe, pts)) {
            if (stats.videoUnits == 0) skippedBeforeKey++
            return
        }
        if (!concealed(unit.keyframe || recovery, pts)) return
        stats.videoUnits++
        interlacedVideo = reader.interlaced
        val data = avccToAnnexB(unit.data)
        queueVideo(VideoUnit(inBand?.plus(data) ?: data, pts * 100 / 9, unit.keyframe, scanOf(unit), afdOf(data)).also(::firstKey))
    }

    /** O PMT já disse o formato do vídeo e há com que o ler ([videoMime] certo): o descodificador pode criar-se. */
    @Volatile private var videoKnown = false

    /** [ErrorConcealment.pass], com o contador para as estatísticas e, nas versões de testes, o registo de cada espera. */
    private fun concealed(keyframe: Boolean, pts: Long): Boolean {
        val waiting = conceal.concealing
        val pass = conceal.pass(keyframe, pts)
        stats.concealed = conceal.dropped
        if (waiting && !conceal.concealing && cc.slokker.itv.BuildConfig.DEBUG) {
            Log.d(CONCEAL_TAG, "held ${conceal.lastRun} frames, resumed on ${if (keyframe) "keyframe" else "cap"}; dropped=${conceal.dropped} capped=${conceal.capped}")
        }
        return pass
    }

    /** O AFD da imagem [data] (ver media/AutoCrop), só a cortar as barras pretas. */
    private fun afdOf(data: ByteArray): Int = if (cropper != null) Afd.code(data) else Afd.NONE

    /** O canal é entrelaçado (pelo SPS ou pelo cabeçalho da sequência do MPEG-2), na última imagem lida. */
    @Volatile private var interlacedVideo = false

    private fun scanOf(unit: cc.slokker.itv.media.VideoUnit): Int =
        (if (unit.progressive) SCAN_PROGRESSIVE else 0) or (if (unit.bottomFirst) SCAN_BOTTOM_FIRST else 0)

    /**
     * O cc_data desta imagem (608 e 708): por ordem de apresentação (umas imagens de folga chegam para as B) ao
     * descodificador, que escolhe o 608 ou o 708.
     */
    private fun captions(data: ByteArray, pts: Long, mpeg2: Boolean = false) {
        val cc = ClosedCaptions.ccData(data, hevc, mpeg2)
        if (cc.isEmpty() && captionQueue.isEmpty()) return
        captionQueue += pts to cc
        if (captionQueue.size <= CAPTION_REORDER) return
        val next = captionQueue.minBy { it.first }
        captionQueue.remove(next)
        captions.feed(next.second)?.let { lines ->
            captionLines = lines
            captionLinesAt = next.first
            if (captionsOn) showCaptions(next.first, lines)
        }
        if (captions.found && !captionsFound) {
            captionsFound = true
            listener.onCaptionsFound()
        }
    }

    private fun showCaptions(pts: Long, lines: List<String>) {
        if (pts <= 0 && lines.isEmpty()) return
        val cues = if (lines.isEmpty()) emptyList() else listOf(androidx.media3.common.text.Cue.Builder().setText(lines.joinToString("\n")).build())
        listener.onCues(pts * 100 / 9, cues, androidx.media3.common.C.TIME_UNSET)
    }

    /** Mede a cadência de um canal que não a diz, pelas imagens que se mostram (o AFR precisa dela). [measuring]: o SPS a que a medida pertence. */
    private val fpsEstimator = FpsEstimator()
    private var measuring: VideoInfo? = null

    private fun measureFps(ptsUs: Long) {
        val info = videoInfo?.takeIf { it.fps <= 0f } ?: return
        if (measuring !== info) {
            measuring = info
            fpsEstimator.reset()
        }
        val fps = fpsEstimator.add(ptsUs).toFloat()
        if (fps <= 0f || videoInfo !== info) return
        Log.i(TAG, "frame rate measured: $fps")
        val known = info.withFps(fps)
        videoInfo = known
        listener.onVideoInfo(known)
    }

    /** O SPS dos conjuntos [sets] (sem o código de início) em [VideoInfo], para quem mostra e para o descodificador. */
    private fun spsInfo(sets: List<ByteArray>) {
        val info = if (hevc) {
            sets.firstOrNull { it.isNotEmpty() && ((it[0].toInt() shr 1) and 0x3F) == 33 }?.let { VideoInfo.hevc(it) }
        } else {
            sets.firstOrNull { it.isNotEmpty() && (it[0].toInt() and 0x1F) == 7 }?.let { VideoInfo.h264(it) }
        } ?: return
        if (videoInfo?.let { it.width != info.width || it.height != info.height || it.pixelRatio != info.pixelRatio } != false) {
            Log.i(TAG, "sps ${info.width}x${info.height} sar ${info.sarWidth}:${info.sarHeight} ${info.fps} fps")
            cc.slokker.itv.data.Journal.add("Video ${if (hevc) "HEVC" else "H.264"} ${info.width}x${info.height} sar ${info.sarWidth}:${info.sarHeight} ${info.fps} fps")
        }
        videoInfo = info
        listener.onVideoInfo(info)
    }

    /** As legendas passam a ser as da faixa [pid] (-1 = nenhumas); as que estavam no ecrã saem. */
    private fun switchText(pid: Int) {
        captionsOn = pid == CAPTIONS
        webVtt = false
        if (captionsOn) {
            teletext = null
            dvb = null
            textPid = -1
            listener.onCues(Long.MIN_VALUE, emptyList(), 0)
            showCaptions(captionLinesAt, captionLines)
            return
        }
        // Uma página de teletexto: o PID e o número da página juntos.
        if (pid > MAX_PID) {
            val track = allTracks.firstOrNull { it.pid == pid / 0x1000 && it.codec == Codec.TELETEXT }
            textPid = track?.pid ?: -1
            teletext = track?.let { t ->
                val page = pid % 0x1000
                // A língua da página escolhe o alfabeto quando o canal não o diz (cirílico, grego…).
                TeletextDecoder(page, TeletextPage.of(t.config).firstOrNull { it.page == page }?.language ?: t.language)
            }
            dvb = null
            listener.onCues(Long.MIN_VALUE, emptyList(), 0)
            replayText()
            return
        }
        teletext = null
        // As legendas WebVTT de um HLS: cada PES é uma fala com a duração (ver WebVtt).
        allTracks.firstOrNull { it.pid == pid && it.codec == Codec.WEBVTT }?.let { t ->
            textPid = t.pid
            webVtt = true
            dvb = null
            listener.onCues(Long.MIN_VALUE, emptyList(), 0)
            replayText()
            return
        }
        val track = allTracks.firstOrNull { it.pid == pid && it.codec == Codec.DVB_SUBTITLE }
        textPid = track?.pid ?: -1
        // O descodificador do Media3 quer as páginas do PMT (composition e ancillary); sem elas, as do canal todo.
        dvb = track?.let { androidx.media3.extractor.text.dvb.DvbParser(listOf(it.config ?: byteArrayOf(0, 1, 0, 1))) }
        listener.onCues(Long.MIN_VALUE, emptyList(), 0)
        replayText()
    }

    /** As legendas da faixa escolhida que já passaram pelo leitor: as que ainda estão no ecrã aparecem já. */
    private fun replayText() {
        val recent = recentText[textPid] ?: return
        for (s in recent.toList()) text(s)
    }

    /** Um PES de legendas DVB: data_identifier 0x20 e subtitle_stream_id 0x00, e o resto para o descodificador. */
    private fun text(sample: TsSample) {
        teletext?.let { teletext(it, sample); return }
        if (feeding) {
            // O caminho geral: as falas já vêm descodificadas (de qualquer formato), com a duração.
            val at = sample.pts * 100 / 9
            runCatching { cueDecoder.decode(at, sample.data, 0, sample.data.size) }.onSuccess { c ->
                listener.onCues(at, c.cues, c.durationUs)
            }.onFailure { Log.w(TAG, "subtitles: ${it.message}") }
            return
        }
        if (webVtt) {
            val clock = if (videoPid >= 0) videoClock else audioTracks[audioPid]?.clock ?: return
            val pts = clock.map(sample.pts).takeIf { it >= 0 }?.let { it * 100 / 9 } ?: return
            val cue = androidx.media3.common.text.Cue.Builder().setText(WebVtt.text(sample.data)).build()
            listener.onCues(pts, listOf(cue), WebVtt.durationMs(sample.data) * 1000)
            return
        }
        val parser = dvb ?: return
        val d = sample.data
        if (d.size < 3 || d[0].toInt() != 0x20 || d[1].toInt() != 0x00) return
        // No relógio do vídeo (o das legendas sozinho tomava um minuto sem legendas por um salto); sem vídeo, no do som.
        val clock = if (videoPid >= 0) videoClock else audioTracks[audioPid]?.clock ?: return
        val pts = clock.map(sample.pts).takeIf { it >= 0 }?.let { it * 100 / 9 } ?: return
        runCatching {
            // Sem os dois primeiros bytes e com offset 0: o DvbParser toma o offset por bits (ParsableBitArray.setPosition).
            val segments = d.copyOfRange(2, d.size)
            parser.parse(segments, 0, segments.size, androidx.media3.extractor.text.SubtitleParser.OutputOptions.allCues()) { c ->
                val at = pts + (c.startTimeUs.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: 0)
                listener.onCues(at, c.cues, c.durationUs)
            }
        }.onFailure { Log.w(TAG, "dvb subtitles: ${it.message}") }
    }

    /** Um PES de teletexto: a página escolhida, quando muda, num só bloco em baixo (como numa TV), até à seguinte. */
    private fun teletext(decoder: TeletextDecoder, sample: TsSample) {
        val lines = decoder.feed(sample.data) ?: return
        val clock = if (videoPid >= 0) videoClock else audioTracks[audioPid]?.clock ?: return
        val pts = clock.map(sample.pts).takeIf { it >= 0 }?.let { it * 100 / 9 } ?: return
        val cues = if (lines.isEmpty()) emptyList() else listOf(
            androidx.media3.common.text.Cue.Builder().setText(lines.joinToString("\n")).build(),
        )
        listener.onCues(pts, cues, androidx.media3.common.C.TIME_UNSET)
    }

    private val cueDecoder by lazy { androidx.media3.extractor.text.CueDecoder() }

    /** Os canais que cada faixa de áudio tem de facto (os blocos descodificados, não o que o PMT diz), por PID. */
    private val decodedChannels = java.util.concurrent.ConcurrentHashMap<Int, Int>()

    /** Os canais descodificados da faixa [pid]; 0 enquanto não chegou nenhum bloco dela. */
    fun channelsOf(pid: Int): Int = decodedChannels[pid] ?: 0

    private fun audio(pid: Int, sample: TsSample) {
        val state = audioTracks[pid] ?: return
        val reader = state.reader
        val frames = reader.frames(sample.data, sample.pts, sample.discontinuity)
        // A primeira vez que se sabem os canais da faixa (ou que mudam, ex. de estéreo para 5.1): o nome dela passa a tê-los.
        val channels = reader.format?.channels ?: 0
        if (channels > 0 && decodedChannels.put(pid, channels) != channels) listener.onTracks(allTracks)
        for (frame in frames) {
            val pts = state.clock.unwrap(frame.pts)
            if (state.clock.jumped && pid == audioPid) stats.audioJumps++
            val unit = AudioUnit(frame.data, pts * 100 / 9, reader.format)
            // A que toca vai também para o descodificador.
            keep(state, unit)
            if (pid == audioPid) {
                if (audioFormat != reader.format) reader.format?.let { Log.i(TAG, "audio ${it.codec} ${it.sampleRate} Hz ${it.channels} ch") }
                audioFormat = reader.format
                audioQueue.put(unit)
            }
        }
    }

    // ---- Vídeo -------------------------------------------------------------------------------

    /**
     * O vídeo: descodifica até [videoOff]; aí fecha o descodificador e espera pela imagem de volta (ver [parkVideo]),
     * e recomeça na imagem-chave do momento.
     */
    private fun videoLoop() {
        try {
            while (running) {
                if (!decodeVideo()) return
                parkVideo()
            }
        } catch (e: InterruptedException) {
            // stop() com o vídeo à espera da imagem (fechava a app).
        }
    }

    /**
     * Sem imagem: o vídeo fica na fila só a partir da última imagem-chave que já passou no relógio do som (para a
     * imagem voltar logo, sem esperar pela imagem-chave seguinte nem pelo buffer à frente); o resto sai. Com a fila
     * cheia demais (um relógio que saltou, um canal sem imagens-chave), sai na mesma, para a rede (e o som) não parar.
     */
    private fun parkVideo() {
        scans.clear()
        afds.clear()
        while (running && videoOff) {
            val now = nowPtsUs()
            var cut: VideoUnit? = null
            var keys = 0
            for (u in videoQueue) {
                if (!u.keyframe) continue
                keys++
                if (now != Long.MIN_VALUE && u.ptsUs <= now) cut = u
            }
            val full = videoBytes.get() > MAX_VIDEO_BYTES / 2 || videoQueue.size > VIDEO_PARKED_UNITS
            if (cut == null && full && keys > 1) cut = videoQueue.firstOrNull { it.keyframe && it !== videoQueue.peek() }
            if (cut != null) {
                while (running && videoQueue.peek() != null && videoQueue.peek() !== cut) takenVideo(videoQueue.poll())
            } else if (full) {
                repeat(50) { takenVideo(videoQueue.poll()) }
            }
            Thread.sleep(50)
        }
    }

    /** A imagem-chave já tirada da fila que pediu outro descodificador (o formato mudou a meio): é a primeira do seguinte. */
    private var carriedVideo: VideoUnit? = null

    /**
     * O que o descodificador do aparelho já recebeu sem dar nenhuma imagem: se ele recusar o vídeo, o FFmpeg recomeça
     * daí ([replayVideo]), em vez de esperar pela imagem-chave seguinte (num canal com uma de 10 em 10 s, a imagem
     * ficava parada esse tempo). null depois da primeira imagem (já não muda de descodificador), ou com demasiadas.
     */
    private var triedVideo: ArrayList<VideoUnit>? = null

    /** As imagens já tiradas da fila que o descodificador seguinte ainda vai receber, antes das da fila. */
    private val replayVideo = java.util.ArrayDeque<VideoUnit>()

    /** A próxima imagem para descodificar: as de [replayVideo] primeiro. [waitMs]: quanto esperar pela fila. */
    private fun nextVideo(waitMs: Long): VideoUnit? =
        replayVideo.pollFirst() ?: takenVideo(if (waitMs > 0) videoQueue.poll(waitMs, TimeUnit.MILLISECONDS) else videoQueue.poll())

    /** A imagem [unit] noutra qualidade do mesmo vídeo: com os parâmetros novos à frente, o descodificador reconfigura-se. */
    private fun reconfigured(unit: VideoUnit): VideoUnit {
        val sets = unit.setup?.inBand() ?: return unit
        // Numa imagem cifrada, o que se juntou conta como dados por cifrar.
        unit.crypto?.let { if (it.numSubSamples > 0) it.numBytesOfClearData[0] += sets.size }
        return VideoUnit(sets + unit.data, unit.ptsUs, unit.keyframe, unit.scan, unit.afd, unit.setup, unit.crypto)
    }

    private fun submit(c: MediaCodec, index: Int, data: ByteArray, crypto: MediaCodec.CryptoInfo?, ptsUs: Long, flags: Int) {
        val b = c.getInputBuffer(index)!!
        b.clear()
        b.put(data)
        if (crypto != null) c.queueSecureInputBuffer(index, 0, crypto, ptsUs, flags) else c.queueInputBuffer(index, 0, data.size, ptsUs, flags)
    }

    /**
     * Uma volta do descodificador do vídeo: true se parou por [videoOff] (a imagem saiu) ou porque o formato mudou (ver
     * [carriedVideo]), false no fim ou numa falha.
     */
    private fun decodeVideo(): Boolean {
        var codec: MediaCodec? = null
        var crypto: android.media.MediaCrypto? = null
        var setup: MediaSetup? = null
        try {
            // A primeira imagem-chave com os parâmetros: é com ela que se configura. Enquanto não chega (o canal apanhado
            // a meio de um GOP: até segundos), o descodificador já se cria, mal o PMT diz o formato (e o do canal anterior
            // já o largou): na imagem-chave só falta configurá-lo.
            var first: VideoUnit
            var earlyMime: String? = null
            while (true) {
                if (videoOff) {
                    carriedVideo = null
                    replayVideo.clear()
                    return true
                }
                val carried = carriedVideo
                carriedVideo = null
                val unit = carried ?: nextVideo(10)
                if (unit == null) {
                    if (earlyMime == null && videoKnown) {
                        waitPrevious()
                        val m = videoMime
                        earlyMime = m
                        codec = runCatching { decoderFor(m, softwareVideo) }.getOrNull()
                        zap("decoder") { "${codec?.name ?: "failed"}, created before the keyframe" }
                    }
                    continue
                }
                first = unit
                if (first.keyframe) break
            }
            val waitStart = SystemClock.elapsedRealtime()
            waitPrevious()
            zap("previous engine") { "waited ${SystemClock.elapsedRealtime() - waitStart} ms" }
            setup = first.setup
            val mime = setup?.mime ?: videoMime
            // Já antes de configurar: recusar logo aí é o mais habitual.
            triedVideo = if (first.crypto == null) arrayListOf(first) else null
            // Sem descodificador no aparelho para este vídeo, ou o dele não deu imagem: o FFmpeg da app.
            if (setup?.encrypted != true && (ffmpegVideo || (!hasDecoder(mime) && SoftDecoders.playsVideo(mime)))) {
                codec?.let { runCatching { it.release() } }
                codec = null
                return decodeVideoFfmpeg(first, mime)
            }
            val format = setup?.mediaFormat() ?: MediaFormat.createVideoFormat(mime, 1920, 1080)
            if (setup != null) {
                // Os parâmetros já vêm no formato; falta o tamanho da entrada (o habitual pode não chegar para uma imagem em 4K).
                if (!format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(setup.format.width * setup.format.height * 3 / 4, 1024 * 1024))
                }
            } else if (mime == MediaFormat.MIMETYPE_VIDEO_MPEG2) {
                format.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(csd.first()))
            } else if (hevc) {
                format.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(csd.fold(ByteArray(0)) { a, b -> a + b }))
            } else {
                // Todos os SPS no csd-0 e todos os PPS no csd-1 (as emissões mandam vários).
                val sps = csd.filter { (it[4].toInt() and 0x1F) == 7 }.fold(ByteArray(0)) { a, b -> a + b }
                val pps = csd.filter { (it[4].toInt() and 0x1F) == 8 }.fold(ByteArray(0)) { a, b -> a + b }
                format.setByteBuffer("csd-0", java.nio.ByteBuffer.wrap(sps))
                format.setByteBuffer("csd-1", java.nio.ByteBuffer.wrap(pps))
            }
            // A cor do SPS (como o ExoPlayer faz): os descodificadores que não leem o VUI ficam a saber que é HDR.
            videoInfo?.let { info ->
                val standard = androidx.media3.common.ColorInfo.isoColorPrimariesToColorSpace(info.primaries)
                val transfer = androidx.media3.common.ColorInfo.isoTransferCharacteristicsToColorTransfer(info.transfer)
                if (standard > 0) format.setInteger(MediaFormat.KEY_COLOR_STANDARD, standard)
                if (transfer > 0) format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, transfer)
                if (standard > 0) format.setInteger(MediaFormat.KEY_COLOR_RANGE, if (info.fullRange) MediaFormat.COLOR_RANGE_FULL else MediaFormat.COLOR_RANGE_LIMITED)
                // A TV não aceita este HDR (ou pediu-se SDR): o descodificador converte (Android 13+).
                if (info.isHdr && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && !forceToneMap && needsSdr(info)) {
                    format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                }
            }
            // O criado antes só serve se o formato não mudou entretanto (outro PMT).
            val made = setup
            val c = codec?.takeIf { earlyMime == mime && made == null } ?: run {
                codec?.let { runCatching { it.release() } }
                codec = null
                val context = generalInput?.context
                (if (made != null && context != null) made.createDecoder(context, softwareVideo) else decoderFor(mime, softwareVideo))
                    .also { zap("decoder") { "${it.name}, created at the keyframe" } }
            }
            crypto = made?.crypto()
            codec = c
            // A partir daqui o descodificador vai desenhar na superfície: quem a larga ([setVideoOutput]) espera.
            videoParked = false
            if (videoOff) return true
            // Um vídeo protegido vai direto ao ecrã (a GPU não o pode ler).
            val out = if (crypto == null) output() else surface
            deinterlacer = if (crypto == null) gpuStageFor(c.name, out) else null
            c.configure(format, deinterlacer?.input ?: out, crypto, 0)
            if (crypto == null) hdrToSdr(c, format)
            c.start()
            stats.configured = true
            zap("configured") { "${c.name}${if (deinterlacer != null) " + gpu stage" else ""}" }
            var pending: VideoUnit? = first
            val info = MediaCodec.BufferInfo()
            // O formato mudou para um que este descodificador não faz: saem as imagens que ainda tem, e abre-se outro.
            var leavingSince = 0L
            var lastSent = false
            while (running) {
                if (videoOff) return true
                if (videoAgain()) return true
                // Entrada: uma unidade por vez, sem bloquear a saída (a espera é a da saída; esperar na fila alocava).
                var unit = pending ?: if (leavingSince == 0L) nextVideo(0) else null
                val next = unit?.setup
                val using = setup
                if (unit != null && next != null && using != null && next !== using) {
                    if (using.keepsDecoder(next)) {
                        setup = next
                        unit = reconfigured(unit)
                    } else {
                        carriedVideo = unit
                        unit = null
                        pending = null
                        leavingSince = SystemClock.elapsedRealtime()
                    }
                }
                if (leavingSince > 0) {
                    if (!lastSent) {
                        val i = c.dequeueInputBuffer(5_000)
                        if (i >= 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            lastSent = true
                        }
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || (!paused && SystemClock.elapsedRealtime() - leavingSince > 3_000)) return true
                }
                if (unit != null) {
                    triedVideo?.let { if (it.last() !== unit) it += unit; if (it.size > MAX_TRIED_UNITS) triedVideo = null }
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        submit(c, i, unit.data, unit.crypto, unit.ptsUs, if (unit.keyframe) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        if (deinterlacer != null) {
                            scans[unit.ptsUs] = unit.scan
                            // Sem saída para estas (descodificador parado, imagens que não sai): não cresce sem fim.
                            if (scans.size > 64) scans.pollFirstEntry()
                        }
                        if (cropper != null) {
                            afds[unit.ptsUs] = unit.afd
                            if (afds.size > 64) afds.pollFirstEntry()
                        }
                        stats.codecInputs++
                        pending = null
                    } else {
                        pending = unit
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o >= 0 && info.size == 0 && info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    c.releaseOutputBuffer(o, false)
                } else if (o >= 0) {
                    stats.codecOutputs++
                    triedVideo = null
                    if (stats.codecOutputs == 1) zap("decoded") { "after ${stats.codecInputs} inputs" }
                    render(c, o, info.presentationTimeUs)
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    stats.codecFormatChanges++
                    val f = c.outputFormat
                    val w = if (f.containsKey("crop-right")) f.getInteger("crop-right") - f.getInteger("crop-left") + 1 else f.getInteger(MediaFormat.KEY_WIDTH)
                    val h = if (f.containsKey("crop-bottom")) f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1 else f.getInteger(MediaFormat.KEY_HEIGHT)
                    Log.i(TAG, "video ${w}x$h ${c.name}")
                    if (videoInfo?.isHdr == true && f.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                        Log.i(TAG, "hdr: decoder output transfer ${f.getInteger(MediaFormat.KEY_COLOR_TRANSFER)} (${MediaFormat.COLOR_TRANSFER_SDR_VIDEO} = SDR)")
                    }
                    deinterlacer?.setSize(w, h)
                    val ratio = mpeg2?.pixelRatio ?: videoInfo?.pixelRatio ?: 1f
                    listener.onVideoSize(w, h, ratio)
                    cropChanged { frame(w, h, ratio) }
                }
            }
        } catch (e: InterruptedException) {
            // stop()
            return false
        } catch (e: Exception) {
            stats.decoderErrors++
            // Só não criar ou configurar o descodificador quer dizer formato que o aparelho não toca; depois disso é
            // uma falha como as outras (volta-se a tentar).
            // Sem ter saído uma única imagem, é o formato que este descodificador não faz (HEVC de 10 bits num que só faz
            // 8, um perfil a mais…).
            // A imagem a sair a meio (a superfície largada): não é uma falha, volta quando a imagem voltar.
            if (videoOff && running) return true
            val unsupported = !stats.configured || stats.codecOutputs == 0
            // O descodificador do aparelho não faz este vídeo: o FFmpeg da app talvez sim.
            if (unsupported && running && !ffmpegVideo && setup?.encrypted != true && SoftDecoders.playsVideo(setup?.mime ?: videoMime)) {
                Log.i(TAG, "video: ${codec?.name ?: "no decoder"} cannot play ${videoMime} (${e.javaClass.simpleName} ${e.message}), ffmpeg instead")
                ffmpegVideo = true
                // À frente do que ainda lá estiver (nada, em geral).
                triedVideo?.asReversed()?.forEach { replayVideo.addFirst(it) }
                triedVideo = null
                return true
            }
            fail("video decoder: ${e.javaClass.simpleName} ${e.message}", unsupported = unsupported, cause = e)
            return false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { crypto?.release() }
            // Depois do descodificador: a superfície do ecrã fica livre para o canal seguinte.
            deinterlacer?.let { d ->
                Log.i(TAG, "video gpu: ${d.deinterlaced} deinterlaced, ${d.passedThrough} as is")
                runCatching { d.release() }
            }
            deinterlacer = null
            mirror?.leave()
            videoParked = true
        }
        return false
    }

    /**
     * O vídeo deste canal vai pelo FFmpeg da app (o aparelho não tem descodificador para ele, ou o dele falhou). Testes:
     * `adb shell setprop debug.goattv.ffmpegvideo 1` manda sempre o vídeo pelo FFmpeg. Só nas versões de testes.
     */
    @Volatile private var ffmpegVideo = cc.slokker.itv.BuildConfig.DEBUG && runCatching {
        Runtime.getRuntime().exec(arrayOf("getprop", "debug.goattv.ffmpegvideo")).inputStream.bufferedReader().readText().trim() == "1"
    }.getOrDefault(false)

    /**
     * Como [decodeVideo], com o FFmpeg da app a descodificar (no CPU): o vídeo que o aparelho não toca. As imagens vão
     * sempre por um [VideoGpuStage] (uma superfície nova por sessão: a do ecrã, depois de o CPU desenhar nela, já não
     * aceitava o descodificador do sistema no canal seguinte), com os mesmos desentrelaçar, ajustes e corte de barras.
     */
    private fun decodeVideoFfmpeg(first: VideoUnit, mime: String): Boolean {
        // Um formato que muda a meio volta a tentar o descodificador do aparelho; neste, não.
        if (first.setup == null || hasDecoder(mime)) ffmpegVideo = true
        var decoder: SoftVideo? = null
        try {
            // Os parâmetros como o descodificador do sistema os recebe: SPS e PPS (H.264), VPS+SPS+PPS (HEVC), o cabeçalho (MPEG-2).
            val init = when {
                first.setup != null -> first.setup.format.initializationData
                mime == MediaFormat.MIMETYPE_VIDEO_MPEG2 -> listOfNotNull(csd.firstOrNull())
                hevc -> listOf(csd.fold(ByteArray(0)) { a, b -> a + b })
                else -> listOf(
                    csd.filter { (it[4].toInt() and 0x1F) == 7 }.fold(ByteArray(0)) { a, b -> a + b },
                    csd.filter { (it[4].toInt() and 0x1F) == 8 }.fold(ByteArray(0)) { a, b -> a + b },
                )
            }.filter { it.isNotEmpty() }
            val d = SoftDecoders.video(mime, init, first.setup?.format?.width ?: 0, first.setup?.format?.height ?: 0)
            decoder = d
            videoParked = false
            if (videoOff) return true
            val out = output()
            val stage = gpuStageFor("ffmpeg", out) ?: VideoGpuStage(out, Deinterlacing.NONE, InterlaceVerdict(), pictureLook = picture)
            deinterlacer = stage
            stats.configured = true
            zap("configured") { "ffmpeg ${d.name} + gpu stage" }
            Log.i(TAG, "video ffmpeg ${d.name}")
            var pending: VideoUnit? = first
            var width = 0
            var height = 0
            while (running) {
                if (videoOff) return true
                if (videoAgain()) return true
                val unit = pending ?: nextVideo(5)
                if (unit != null && unit.setup !== first.setup) {
                    // Outro formato (ou outra qualidade): recomeça-se nesta imagem-chave.
                    carriedVideo = unit
                    return true
                }
                if (unit != null) {
                    if (d.queue(unit.data, unit.ptsUs, unit.keyframe)) {
                        scans[unit.ptsUs] = unit.scan
                        if (scans.size > 64) scans.pollFirstEntry()
                        if (cropper != null) {
                            afds[unit.ptsUs] = unit.afd
                            if (afds.size > 64) afds.pollFirstEntry()
                        }
                        stats.codecInputs++
                        pending = null
                    } else {
                        pending = unit
                    }
                }
                val img = d.take()
                if (img == null) {
                    // A entrada cheia e nada a sair ainda: o FFmpeg está a trabalhar.
                    if (pending != null) Thread.sleep(2)
                    continue
                }
                try {
                    stats.codecOutputs++
                    if (stats.codecOutputs == 1) zap("decoded") { "ffmpeg, after ${stats.codecInputs} inputs" }
                    if (img.width != width || img.height != height) {
                        width = img.width
                        height = img.height
                        stats.codecFormatChanges++
                        Log.i(TAG, "video ${width}x$height ffmpeg")
                        stage.setSize(width, height)
                        val ratio = mpeg2?.pixelRatio ?: videoInfo?.pixelRatio ?: 1f
                        listener.onVideoSize(width, height, ratio)
                        cropChanged { frame(width, height, ratio) }
                    }
                    present(img.ptsUs, 0, show = { _ ->
                        val at = System.nanoTime()
                        land(null, at)
                        scanned(img.ptsUs, at)
                        d.render(img, stage.input)
                    }, drop = {})
                } finally {
                    img.release()
                }
            }
        } catch (e: InterruptedException) {
            return false
        } catch (e: Exception) {
            stats.decoderErrors++
            if (videoOff && running) return true
            fail("video ffmpeg: ${e.javaClass.simpleName} ${e.message}", unsupported = stats.codecOutputs == 0, cause = e)
            return false
        } finally {
            runCatching { decoder?.release() }
            deinterlacer?.let { runCatching { it.release() } }
            deinterlacer = null
            mirror?.leave()
            videoParked = true
        }
        return false
    }

    /** A abertura da app que mostra o canal até acabar (ver [OpeningMirror]); null: já está no ecrã. Da thread do vídeo. */
    private var mirror: OpeningMirror? = null

    /** O descodificador não passou da abertura para o ecrã: abre-se outro, já no ecrã. */
    private var reopenVideo = false

    private fun videoAgain(): Boolean {
        val lost = cc.slokker.itv.ui.loading.OpeningGate.lost
        if (!reopenVideo && !lost) return false
        reopenVideo = false
        if (lost) cc.slokker.itv.ui.loading.OpeningGate.lost = false
        return true
    }

    /** Onde o vídeo vai desenhar: na abertura, enquanto ela tapa o ecrã, ou no ecrã. O HDR e os 10 bits vão sempre para o ecrã. */
    private fun output(): Surface {
        val m = cc.slokker.itv.ui.loading.OpeningGate.mirror.also { mirror = it } ?: return surface
        val info = videoInfo
        if (info?.isHdr == true || (info?.bitDepth ?: 8) > 8 || forceToneMap) return surface
        return if (m.take()) m.surface else surface
    }

    /** Antes de mostrar a imagem das [atNs]: com a abertura a acabar, daqui em diante vão para o ecrã, a começar nesta. */
    private fun land(c: MediaCodec?, atNs: Long) {
        val m = mirror ?: return
        if (m.held) {
            if (!m.landing || reopenVideo) return
            try {
                val stage = deinterlacer
                if (stage != null) stage.setOutput(surface) else c?.setOutputSurface(surface)
            } catch (e: Exception) {
                Log.w(TAG, "opening: the decoder cannot move to the screen (${e.javaClass.simpleName} ${e.message}), opening another one")
                cc.slokker.itv.ui.loading.OpeningGate.mirrorFailed()
                reopenVideo = true
                return
            }
            m.leave()
        }
        m.landed(atNs)
        mirror = null
    }

    /** Entre o descodificador e o ecrã, nos canais entrelaçados e com ajustes da imagem (ver [gpuStageFor]). */
    @Volatile private var deinterlacer: VideoGpuStage? = null

    /**
     * Testes: `adb shell setprop debug.goattv.interlaced 1` trata qualquer canal como entrelaçado (o emulador não
     * descodifica canais entrelaçados, e assim vê-se o caminho da GPU num canal progressivo). Só nas versões de testes.
     */
    private val forceInterlaced: Boolean by lazy {
        cc.slokker.itv.BuildConfig.DEBUG && runCatching {
            Runtime.getRuntime().exec(arrayOf("getprop", "debug.goattv.interlaced")).inputStream.bufferedReader().readText().trim() == "1"
        }.getOrDefault(false)
    }

    /**
     * Testes: `adb shell setprop debug.goattv.tonemap 1` converte qualquer canal HDR para SDR na GPU (sem pedir ao
     * descodificador), e um canal SDR como se fosse PQ (escuro, mas vê-se o caminho no emulador). Só nas versões de testes.
     */
    private val forceToneMap: Boolean by lazy {
        cc.slokker.itv.BuildConfig.DEBUG && runCatching {
            Runtime.getRuntime().exec(arrayOf("getprop", "debug.goattv.tonemap")).inputStream.bufferedReader().readText().trim() == "1"
        }.getOrDefault(false)
    }

    /**
     * O HDR numa TV que não o mostra (HdrType.needsSdr): o descodificador [c] (já configurado com [format]) converte
     * para SDR quando o Android 13+ lho pede e ele aceita (o formato de entrada fica com o pedido). Senão (Android 12
     * ou mais antigo, como a SHIELD, ou um descodificador que recusa), configura-se de novo para um [VideoGpuStage]
     * que converte (ver media/ToneMapping); se a GPU não o fizer, fica como antes (lavado).
     */
    private fun hdrToSdr(c: MediaCodec, format: MediaFormat) {
        val info = videoInfo ?: return
        val sdr = info.isHdr && needsSdr(info)
        if (!sdr && !forceToneMap) return
        val api33 = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
        val requested = api33 && format.containsKey(MediaFormat.KEY_COLOR_TRANSFER_REQUEST)
        val converted = requested && runCatching {
            val f = c.inputFormat
            f.containsKey(MediaFormat.KEY_COLOR_TRANSFER_REQUEST) &&
                f.getInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST) == MediaFormat.COLOR_TRANSFER_SDR_VIDEO
        }.getOrDefault(false)
        val mode = ToneMapping.mode(info.transfer, sdr, converted, forceToneMap)
        val why = when {
            forceToneMap -> "forced (debug.goattv.tonemap)"
            converted -> "the decoder ${c.name} converts"
            requested -> "the decoder ${c.name} refused the request"
            else -> "the decoder cannot be asked (Android ${android.os.Build.VERSION.SDK_INT})"
        }
        Log.i(TAG, "hdr: transfer=${info.transfer} to SDR, $why")
        decoderToneMaps = converted
        if (mode == ToneMapping.NONE) return
        // A superfície do ecrã fica livre antes de o EGL do estágio se ligar a ela.
        c.reset()
        deinterlacer?.let { runCatching { it.release() } }
        deinterlacer = null
        val stage = runCatching {
            VideoGpuStage(surface, Deinterlacing.NONE, InterlaceVerdict(), pictureLook = picture, toneMap = mode,
                crop = if (cropper != null) ({ crop }) else null, onLuma = if (cropper != null) ::measureBars else null)
        }.onFailure { Log.w(TAG, "hdr: no tone mapping on the GPU (${it.javaClass.simpleName} ${it.message}), the picture stays washed out") }
            .getOrNull()
        if (stage != null) {
            deinterlacer = stage
            if (requested) format.removeKey(MediaFormat.KEY_COLOR_TRANSFER_REQUEST)
            Log.i(TAG, "hdr: tone mapping ${ToneMapping.name(mode)} on the GPU (BT.2390 to ${ToneMapping.TARGET_PEAK.toInt()} nits, BT.2020 to BT.709)")
        }
        c.configure(format, stage?.input ?: surface, null, 0)
    }

    /** O descodificador desentrelaça ele próprio (o da NVIDIA) / converte o HDR para SDR: para "Informação do stream". */
    @Volatile private var decoderDeinterlaces = false
    @Volatile private var decoderToneMaps = false

    /**
     * Imagens remendadas pelo descodificador (dados que faltavam). Gancho para o contador de ocultação, que ainda não
     * existe: até lá, 0.
     */

    /** Os números do motor agora, para "Informação do stream" (de qualquer thread; cada campo lê-se de uma vez). */
    fun snapshot(): GoatCoreSnapshot {
        val stage = deinterlacer
        val queued = lastQueuedPtsUs
        return GoatCoreSnapshot(
            videoCodec = when {
                videoPid < 0 -> ""
                videoMime == MediaFormat.MIMETYPE_VIDEO_HEVC -> "HEVC"
                videoMime == MediaFormat.MIMETYPE_VIDEO_MPEG2 -> "MPEG2_VIDEO"
                // Os do caminho geral dizem-se pelo tipo da faixa.
                videoMime != MediaFormat.MIMETYPE_VIDEO_AVC -> ""
                else -> "H264"
            },
            video = videoInfo,
            interlaced = interlacedVideo,
            audio = audioFormat,
            // A frequência do som que sai (o HE-AAC diz no ADTS a do núcleo, metade da real); -1 sem PCM a tocar.
            audioOutputRate = if (audioTrack != null) audioRate else -1,
            bytesRead = stats.bytesRead,
            mediaMs = if (queued == Long.MIN_VALUE) -1 else queued / 1000,
            bufferedMs = bufferedMs,
            framesRendered = stats.framesRendered,
            framesLate = stats.framesLate,
            decoderErrors = stats.decoderErrors,
            concealedFrames = concealedFrames,
            deinterlacing = stage?.deinterlacingNow == true || (decoderDeinterlaces && interlacedVideo),
            upscaling = stage?.upscalingNow == true,
            toneMapping = stage?.toneMapping == true || decoderToneMaps,
        )
    }

    /** Como foi captada cada imagem que entrou no descodificador, pelo tempo dela (para o [deinterlacer]). */
    private val scans = java.util.TreeMap<Long, Int>()

    /**
     * A passagem pela GPU para este canal e o descodificador [decoder], ou null para o vídeo ir direto ao ecrã (com
     * tudo no padrão, é sempre assim). Só no vídeo de 8 bits SDR, e por uma de duas razões:
     * - desentrelaçar: um canal entrelaçado (ver Deinterlacing.mode), com a definição ligada, e num descodificador que
     *   não o faça já (o da NVIDIA da SHIELD desentrelaça ele próprio). Nos outros, a GPU desentrelaça e mede se é
     *   preciso (InterlaceVerdict); o que se aprende de cada descodificador fica para os canais seguintes;
     * - os ajustes da imagem (Definições → Imagem) com algum fora do 0 (ver [PictureLook.applies]).
     */
    private fun gpuStageFor(decoder: String, out: Surface): VideoGpuStage? {
        val info = videoInfo
        val bitDepth = info?.bitDepth ?: 8
        val hdr = info?.isHdr == true
        var mode = Deinterlacing.mode(deinterlace, interlacedVideo || forceInterlaced, bitDepth, hdr)
        val known = Deinterlacing.decoder(decoder)
        decoderDeinterlaces = false
        if (mode != Deinterlacing.NONE && known == Deinterlacing.DECODER_DEINTERLACES) {
            Log.i(TAG, "interlaced: $decoder deinterlaces by itself")
            mode = Deinterlacing.NONE
            decoderDeinterlaces = true
        }
        val look = picture()
        val adjust = look.applies(bitDepth, hdr)
        if (!look.neutral && !adjust) Log.i(TAG, "picture: not applied to this video (bitDepth=$bitDepth hdr=$hdr)")
        val up = upscaleFor(info)
        // Cortar as barras pretas: só no 8 bits SDR (o resto da GPU é GLES2 de 8 bits; o HDR que a TV mostra em HDR fica direto).
        val cropping = cropper != null && bitDepth == 8 && !hdr
        if (cropper != null && !cropping) Log.i(TAG, "auto crop: only on 8-bit SDR or HDR tone mapped on the GPU (bitDepth=$bitDepth hdr=$hdr)")
        if (mode == Deinterlacing.NONE && !adjust && up == Prefs.Upscale.OFF && !cropping) return null
        val verdict = InterlaceVerdict(woven = known == Deinterlacing.DECODER_WOVEN || decoder in wovenDecoders)
        return runCatching {
            VideoGpuStage(out, mode, verdict, pictureLook = picture, onWoven = { wovenDecoders += decoder }, upscale = up, upscaleMemory = upscaleMemory,
                crop = if (cropping) ({ crop }) else null, onLuma = if (cropping) ::measureBars else null)
        }
            .onSuccess {
                if (mode != Deinterlacing.NONE) Log.i(TAG, "interlaced: deinterlacing ($deinterlace) on the GPU, decoder $decoder woven=${verdict.woven}")
                if (adjust) Log.i(TAG, "picture: adjusting on the GPU ($look)")
            }
            .onFailure { Log.w(TAG, "video gpu: no stage: ${it.message}") }
            .getOrNull()
    }

    /**
     * O aumento a pedir ao [VideoGpuStage] para o vídeo [info] (Prefs.Upscale), ou "off": só no 8 bits SDR, e, se já se
     * sabe o tamanho do vídeo e o da superfície, só quando o vídeo é mais pequeno e esta resolução ainda não mostrou
     * que não aguenta. O modo de cada imagem decide-se no estágio (pelo tamanho que o descodificador dá).
     */
    private fun upscaleFor(info: VideoInfo?): String {
        if (upscale == Prefs.Upscale.OFF) return upscale
        val bitDepth = info?.bitDepth ?: 8
        val hdr = info?.isHdr == true
        val size = surfaceSize()
        val w = info?.width ?: 0
        val h = info?.height ?: 0
        val ceiling = synchronized(upscaleMemory) { upscaleMemory.ceiling(w, h) }
        val mode = if (size != null && w > 0 && h > 0) {
            Upscaling.mode(upscale, w, h, size[0], size[1], bitDepth, hdr, ceiling = ceiling)
        } else {
            Upscaling.mode(upscale, 1, 1, Upscaling.MAX_WIDTH, Upscaling.MAX_HEIGHT, bitDepth, hdr, ceiling = ceiling)
        }
        if (mode == Upscaling.OFF) {
            Log.i(TAG, "upscale: off for this video (${w}x$h bitDepth=$bitDepth hdr=$hdr surface=${size?.joinToString("x") ?: "?"} ceiling=${Upscaling.name(ceiling)})")
            return Prefs.Upscale.OFF
        }
        return upscale
    }

    /** Mostra a imagem na hora dela pelo relógio (o som, ou o do sistema); atrasada mais de 50 ms, salta-se. */
    private fun render(c: MediaCodec, index: Int, ptsUs: Long) = present(
        ptsUs,
        RELEASE_AHEAD_US,
        // Sem hora marcada (a primeira imagem), vai com a dela (o tempo do vídeo em ns).
        show = { at ->
            land(c, at ?: System.nanoTime())
            scanned(ptsUs, at ?: (ptsUs * 1000))
            if (at == null) c.releaseOutputBuffer(index, true) else c.releaseOutputBuffer(index, at)
        },
        drop = { c.releaseOutputBuffer(index, false) },
    )

    /**
     * Mostra a imagem [ptsUs] na hora dela pelo relógio: [show] com a hora marcada (ns), ou null para já (a primeira);
     * [drop] se não sai (atrasada mais de 50 ms, ou a imagem saiu). [aheadUs]: quanto antes da hora se pode mandar
     * (o descodificador do sistema espera ele pela hora; o FFmpeg desenha logo, por isso 0).
     */
    private inline fun present(ptsUs: Long, aheadUs: Long, show: (atNs: Long?) -> Unit, drop: () -> Unit) {
        measureFps(ptsUs)
        if (cropper != null) shownAfd(ptsUs)
        // A primeira imagem mostra-se logo que está descodificada (como o ExoPlayer): mudar de canal parece mais rápido,
        // e o som e as imagens seguintes acertam-se pelo relógio a partir daí.
        if (!firstFrameReported) {
            stats.framesRendered++
            show(null)
            lastOutputAt = SystemClock.elapsedRealtime()
            lastShownPtsUs = ptsUs
            firstFrame()
            return
        }
        while (running && paused && !videoOff) Thread.sleep(20)
        if (videoOff) {
            drop()
            return
        }
        // Pelo relógio do sistema (sem som, ou em passthrough), uma paragem da rede não o pára: a primeira imagem
        // depois dela volta a acertá-lo, senão saíam todas atrasadas.
        if (audioTrack == null && clockBasePtsUs != Long.MIN_VALUE && SystemClock.elapsedRealtime() - lastOutputAt > RESYNC_AFTER_MS) {
            startWallClock(ptsUs - videoOffsetUs())
        }
        var now = clockNow(ptsUs)
        // À espera do som (no máximo meio segundo): a imagem fica no descodificador.
        while (running && now == Long.MIN_VALUE && !videoOff) {
            Thread.sleep(10)
            now = clockNow(ptsUs)
        }
        // A imagem vai para o ecrã até [RELEASE_AHEAD_US] antes da hora, com a hora marcada (como o ExoPlayer): uma
        // paragem desta thread depois disso (o GC da app no arranque chega a 150 ms) já não a atrasa.
        var early = ptsUs - now
        while (running && early > aheadUs && !videoOff) {
            Thread.sleep(((early - aheadUs) / 1000).coerceIn(1, 200))
            early = ptsUs - clockNow(ptsUs)
        }
        val late = videoNowUs() - ptsUs
        // A primeira no ecrã depois da abertura sai mesmo atrasada: numa box que não acompanha o canal, ficava tudo preto.
        if (late > 50_000 && mirror?.landing != true || videoOff) {
            stats.framesLate++
            if (!videoOff) lateAt(SystemClock.elapsedRealtime() - openedAt)
            drop()
        } else {
            stats.framesRendered++
            show(System.nanoTime() - late * 1000)
            lastOutputAt = SystemClock.elapsedRealtime()
            lastShownPtsUs = ptsUs
            if (!firstFrameReported) firstFrame()
        }
    }

    /** Quando saltaram as imagens atrasadas (ms desde que se abriu, por grupos seguidos): só a abrir, ou sempre. */
    private val lateRuns = java.util.Collections.synchronizedList(ArrayList<LongArray>())

    private fun lateAt(ms: Long) {
        val last = lateRuns.lastOrNull()
        if (last != null && ms - last[1] < 500) {
            last[1] = ms
            last[2]++
        } else if (lateRuns.size < 20) {
            lateRuns += longArrayOf(ms, ms, 1)
        }
    }

    /** O AFD da imagem [ptsUs], que está a sair agora, para o [cropper] (as anteriores já saíram ou não saem). */
    private fun shownAfd(ptsUs: Long) {
        val code = afds[ptsUs] ?: return
        afds.headMap(ptsUs, true).clear()
        cropChanged { afd(code, SystemClock.elapsedRealtime()) }
    }

    /** A grelha do brilho de uma imagem que foi para o ecrã agora (da thread da GPU, ver [VideoGpuStage.onLuma]). */
    private fun measureBars(luma: ByteArray) {
        val m = BlackBars.measure(luma, AutoCrop.GRID_COLS, AutoCrop.GRID_ROWS)
        cropChanged { bars(m, SystemClock.elapsedRealtime()) }
    }

    /** Diz ao [deinterlacer] como foi captada a imagem [ptsUs], que vai sair com a hora [stampNs]. */
    private fun scanned(ptsUs: Long, stampNs: Long) {
        val d = deinterlacer ?: return
        // As que entraram antes desta já saíram (ou não saem): a saída é pela ordem do tempo. Num par de campos que entrou
        // um a um, o tempo da imagem é o do primeiro.
        // Sem registo (não devia acontecer): entrelaçada, o campo de cima primeiro (o habitual).
        val scan = scans[ptsUs] ?: 0
        scans.headMap(ptsUs, true).clear()
        d.frame(stampNs, progressive = scan and SCAN_PROGRESSIVE != 0 && !forceInterlaced, bottomFirst = scan and SCAN_BOTTOM_FIRST != 0)
    }

    /** O tempo do relógio; sem ele ainda, começa o do sistema nesta imagem se não houver som (ou não vier a tempo). */
    private fun clockNow(ptsUs: Long): Long {
        val audio = audioTrack
        // A thread do som pode largar o AudioTrack entretanto (outra faixa, outro formato): não é um erro da imagem.
        val head = if (audio == null || paused) null else runCatching { audio.playbackHeadPosition.toLong() and 0xffffffffL }.getOrNull()
        if (audio != null && head != null) {
            val elapsed = SystemClock.elapsedRealtime()
            if (audio !== videoClockTrack || head != videoClockHead) {
                videoClockTrack = audio
                videoClockHead = head
                videoAudioMovedAt = elapsed
                videoWallClock = false
            } else if (!videoWallClock && elapsed - videoAudioMovedAt >= 1_000) {
                startWallClock(ptsUs - videoOffsetUs())
                videoWallClock = true
                Log.i(TAG, "video clock follows system while audio is stalled")
            }
        }
        val now = videoNowUs()
        if (now != Long.MIN_VALUE) return now
        if (audioPid < 0 || audioFailed || audioWaitOver()) {
            startWallClock(ptsUs - videoOffsetUs())
            return ptsUs
        }
        return Long.MIN_VALUE
    }

    @Volatile private var audioFailed = false

    /** Sem som ao fim de meio segundo da primeira imagem, o relógio passa a ser o do sistema. */
    private var waitAudioSince = 0L
    @Volatile private var videoClockTrack: AudioTrack? = null
    private var videoClockHead = 0L
    private var videoAudioMovedAt = 0L
    @Volatile private var videoWallClock = false

    private fun audioWaitOver(): Boolean {
        if (waitAudioSince == 0L) waitAudioSince = SystemClock.elapsedRealtime()
        return SystemClock.elapsedRealtime() - waitAudioSince > 500
    }

    private fun firstFrame() {
        firstFrameReported = true
        val ms = SystemClock.elapsedRealtime() - openedAt
        Log.i(TAG, "first frame in $ms ms")
        zap("picture")
        // No registo do Zap (desde a tecla), como o primeiro frame do ExoPlayer.
        ZapTrace.first("R1", "goatcore")
        listener.onFirstFrame(ms)
    }

    private fun startWallClock(ptsUs: Long) {
        clockBaseRealtimeUs = SystemClock.elapsedRealtimeNanos() / 1000
        clockBasePtsUs = ptsUs
    }

    /**
     * Quanto a imagem vai à frente do relógio do som (µs): o atraso do som pedido nas definições ([audioDelayMs]) e,
     * em passthrough, menos a latência da saída (o relógio é o do sistema e não a conta; no PCM já vem descontada no
     * [AudioClock]). Sem som não há nada a acertar.
     */
    private fun videoOffsetUs(): Long {
        if (audioPid < 0 || audioFailed) return 0
        return audioDelayMs * 1000L - (if (bitstreamTrack != null) routeLatency.us else 0L)
    }

    /** O relógio da imagem (e das legendas): o do som ([nowPtsUs]) com o [videoOffsetUs]. */
    private fun videoNowUs(): Long {
        val now = if (videoWallClock && clockBasePtsUs != Long.MIN_VALUE) {
            clockBasePtsUs + ((SystemClock.elapsedRealtimeNanos() / 1000 - clockBaseRealtimeUs) * speed).toLong()
        } else nowPtsUs()
        return if (now == Long.MIN_VALUE) now else now + videoOffsetUs()
    }

    /** O tempo do som agora (o que se está a ouvir), pelo AudioTrack se houver; Long.MIN_VALUE antes de haver relógio. */
    private fun nowPtsUs(): Long {
        val track = audioTrack
        val base = audioBasePtsUs
        if (track != null && base != Long.MIN_VALUE) return audioClock.now(track, base, audioRate)
        if (clockBasePtsUs == Long.MIN_VALUE) return Long.MIN_VALUE
        return clockBasePtsUs + ((SystemClock.elapsedRealtimeNanos() / 1000 - clockBaseRealtimeUs) * speed).toLong()
    }

    private val routeLatency = RouteLatency(audioDelayAuto)
    private val audioClock = AudioClock(routeLatency)

    /**
     * A latência da saída de som em uso ([OutputLatency]), medida na thread do som de meio em meio segundo e quando a
     * saída muda (uns auscultadores Bluetooth que se ligam a meio): pelo carimbo do AudioTrack onde ele é de confiança
     * (PCM), pelo getLatency escondido (como o AudioTrackPositionTracker do Media3) e, numa saída Bluetooth que não
     * diz nada, um valor habitual. Serve onde o relógio não vem do carimbo: antes de ele existir (o início de cada
     * canal) e em passthrough.
     */
    private class RouteLatency(val auto: Boolean) {
        private val latency = OutputLatency()
        /** A latência a descontar agora (µs); 0 com o acerto automático desligado. */
        @Volatile var us = 0L
            private set
        private var track: AudioTrack? = null
        private var measuredAt = 0L
        private var loggedUs = -1L
        /** A saída mudou (avisa o sistema, noutra thread): mede-se de novo na escrita seguinte. */
        @Volatile private var routeChanged = false

        private val onRouting = if (Build.VERSION.SDK_INT >= 24) android.media.AudioRouting.OnRoutingChangedListener { routeChanged = true } else null

        /** Segue as mudanças de saída de [t] (ao criá-lo). */
        fun watch(t: AudioTrack) {
            if (!auto || Build.VERSION.SDK_INT < 24) return
            val listener = onRouting ?: return
            runCatching { t.addOnRoutingChangedListener(listener, android.os.Handler(android.os.Looper.getMainLooper())) }
        }

        /**
         * Só na thread do som, depois de cada escrita em [t]. [stampUs]: a latência que o carimbo dá agora, ou -1
         * (sem carimbo, ou em passthrough, onde ele não é de confiança). [direct]: passthrough.
         */
        fun sample(t: AudioTrack, rate: Int, stampUs: Long, direct: Boolean) {
            if (!auto) return
            val now = SystemClock.elapsedRealtime()
            val changed = routeChanged || track !== t
            if (!changed && now - measuredAt < MEASURE_EVERY_MS) return
            measuredAt = now
            val device = runCatching { t.routedDevice }.getOrNull()
            val key = (device?.type ?: 0) + if (direct) 1000 else 0
            if (changed) {
                routeChanged = false
                track = t
                loggedUs = -1
                // Começa no que esta saída deu da última vez (outro canal): o zap já arranca acertado.
                latency.reset(remembered[key] ?: -1)
            }
            val reported = reportedUs(t, rate)
            us = latency.measure(stampUs, reported, bluetooth(device))
            if (!latency.known) return
            remembered[key] = us
            if (loggedUs < 0 || us - loggedUs > 20_000 || loggedUs - us > 20_000) {
                loggedUs = us
                Log.i(TAG, "audio output ${device?.let { "type ${it.type} ${it.productName}" } ?: "?"}${if (direct) " (passthrough)" else ""}: " +
                    "latency ${us / 1000} ms (timestamp ${if (stampUs < 0) "-" else (stampUs / 1000).toString()}, reported ${if (reported < 0) "-" else (reported / 1000).toString()})")
            }
        }

        private companion object {
            const val MEASURE_EVERY_MS = 500L

            /** O que cada tipo de saída deu da última vez, enquanto a app está aberta (PCM e passthrough à parte). */
            val remembered = java.util.concurrent.ConcurrentHashMap<Int, Long>()

            /** AudioTrack.getLatency (escondido, o mesmo que o Media3 usa); null se o aparelho não o deixa chamar. */
            val getLatency: java.lang.reflect.Method? by lazy { runCatching { AudioTrack::class.java.getMethod("getLatency") }.getOrNull() }

            /** O que a saída declara (µs, sem o buffer da faixa), ou -1. */
            fun reportedUs(t: AudioTrack, rate: Int): Long {
                val ms = runCatching { getLatency?.invoke(t) as? Int }.getOrNull() ?: return -1
                val buffer = runCatching { if (Build.VERSION.SDK_INT >= 24) t.bufferCapacityInFrames else t.bufferSizeInFrames }.getOrDefault(-1)
                return OutputLatency.reported(ms, buffer, rate)
            }

            fun bluetooth(d: android.media.AudioDeviceInfo?): Boolean = when (d?.type) {
                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> true
                // Auscultadores, colunas e emissão Bluetooth LE (Android 12/13) e aparelhos auditivos (Android 9).
                26, 27, 30, 23 -> true
                else -> false
            }
        }
    }

    /**
     * O relógio pelo som. O carimbo do AudioTrack (a amostra que está a sair agora, com a hora) é o mais certo, também
     * em passthrough pelo HDMI; antes de o haver, a posição da cabeça. Nos primeiros segundos ambos andam aos saltos
     * (±100 ms) e as imagens saíam aos solavancos: o relógio anda com o tempo real e acerta-se pelo som aos poucos; uma
     * diferença grande (o som começou, recomeçou, ou mudou) acerta-o de vez. [now] não aloca nada: a thread do vídeo,
     * ao alocar no arranque da app, ficava parada à espera do GC.
     *
     * A latência da saída (o HDMI, uns auscultadores Bluetooth) já vem no carimbo: ele diz o que está a ouvir-se, não
     * o que se entregou. Com o acerto automático ([route]) confirma-se que o carimbo faz sentido (como o Media3: um
     * que diga que a saída vai segundos atrás, ou à frente, do que se entregou não se usa) e, enquanto não há carimbo,
     * a posição da cabeça desconta a latência medida (senão a imagem ia adiantada no início de cada canal).
     */
    private class AudioClock(private val route: RouteLatency) {
        private val ts = android.media.AudioTimestamp()
        private var stampTrack: AudioTrack? = null
        private var stampFrames = 0L
        private var stampNanos = 0L
        private var ptsUs = Long.MIN_VALUE
        private var atUs = 0L

        /**
         * Lê o carimbo de [track]; só na thread do som, depois de cada escrita (o getTimestamp aloca, e a thread do
         * vídeo não pode).
         */
        fun sample(track: AudioTrack, rate: Int) {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) return
            var stamped = runCatching { track.getTimestamp(ts) }.getOrDefault(false) && ts.framePosition > 0
            var behindUs = -1L
            // Fora de 1× a cabeça e o carimbo não contam o mesmo: não se comparam.
            if (stamped && route.auto && speed == 1f && rate > 0) {
                // Quanto o que se ouve agora vai atrás do que o sistema já levou: a latência da saída. A conta em
                // 32 bits, como a cabeça (que dá a volta ao fim de um dia a 48 kHz).
                val heard = ts.framePosition + (System.nanoTime() - ts.nanoTime) * rate / 1_000_000_000L
                behindUs = (track.playbackHeadPosition - heard.toInt()).toLong() * 1_000_000L / rate
                if (behindUs < -STAMP_SLACK_US || behindUs > STAMP_MAX_US) {
                    stamped = false
                    behindUs = -1
                } else if (behindUs < 0) {
                    behindUs = 0
                }
            }
            if (stamped) {
                synchronized(this) {
                    stampTrack = track
                    stampFrames = ts.framePosition
                    stampNanos = ts.nanoTime
                }
            }
            route.sample(track, rate, behindUs, direct = false)
        }

        /**
         * A velocidade: o AudioTrack conta as amostras que saem (tempo real), e a [speed] cada uma leva [speed] de
         * conteúdo. O tempo do conteúdo conta-se desde a última mudança ([anchorFrames], [anchorUs]).
         */
        private var speed = 1f
        private var anchorTrack: AudioTrack? = null
        private var anchorFrames = 0L
        private var anchorUs = 0L

        /** As amostras que já saíram de [track] agora (pelo carimbo, ou pela cabeça sem ele). */
        private fun framesNow(track: AudioTrack, playing: Boolean, rate: Int): Long =
            if (playing && stampTrack === track) {
                stampFrames + (System.nanoTime() - stampNanos) * rate / 1_000_000_000L
            } else {
                // Sem carimbo (ainda): o que o sistema já levou, menos o que a saída demora a dá-lo a ouvir.
                ((track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - route.us * rate / 1_000_000L).coerceAtLeast(0)
            }

        /** O tempo do conteúdo (µs desde o início da faixa) ao fim de [frames] amostras tocadas. */
        private fun contentUs(track: AudioTrack, frames: Long, rate: Int): Long {
            if (anchorTrack !== track) {
                anchorTrack = track
                anchorFrames = 0
                anchorUs = 0
            }
            return anchorUs + ((frames - anchorFrames) * 1_000_000.0 / rate * speed).toLong()
        }

        /** Muda a velocidade a partir de agora (o que já tocou fica contado à anterior). */
        @Synchronized
        fun setSpeed(track: AudioTrack?, rate: Int, newSpeed: Float) {
            if (track != null) {
                val frames = framesNow(track, track.playState == AudioTrack.PLAYSTATE_PLAYING, rate)
                anchorUs = contentUs(track, frames, rate)
                anchorFrames = frames
            }
            speed = newSpeed
            ptsUs = Long.MIN_VALUE
        }

        /** Os acertos à espera de se ouvir o som deles: o conteúdo (µs desde o início da faixa) e quanto anda o relógio. */
        private val stepAt = LongArray(MAX_STEPS)
        private val stepUs = LongArray(MAX_STEPS)
        private var steps = 0
        private var stepTrack: AudioTrack? = null
        private var steppedUs = 0L

        /** Faltou som em [track] (ver [AudioDrift]): ao fim de [atUs] de conteúdo o relógio anda [byUs]. */
        @Synchronized
        fun step(track: AudioTrack, atUs: Long, byUs: Long) {
            if (stepTrack !== track) {
                stepTrack = track
                steps = 0
                steppedUs = 0
            }
            if (steps == MAX_STEPS) {
                stepUs[steps - 1] += byUs
                return
            }
            stepAt[steps] = atUs
            stepUs[steps++] = byUs
        }

        /** [content] com os acertos que já se ouviram. */
        private fun stepped(track: AudioTrack, content: Long): Long {
            if (stepTrack !== track) return content
            while (steps > 0 && content >= stepAt[0]) {
                steppedUs += stepUs[0]
                steps--
                for (i in 0 until steps) {
                    stepAt[i] = stepAt[i + 1]
                    stepUs[i] = stepUs[i + 1]
                }
            }
            return content + steppedUs
        }

        /** Depois de uma pausa, ou de se acabar o som: o último carimbo é de antes, e contava o tempo parado como tocado. */
        @Synchronized
        fun forgetStamp() {
            stampTrack = null
        }

        @Synchronized
        fun now(track: AudioTrack, baseUs: Long, rate: Int): Long {
            // Em pausa o carimbo fica parado no último (com a hora de então): só conta a tocar.
            val playing = track.playState == AudioTrack.PLAYSTATE_PLAYING
            // Um carimbo que falha de vez em quando (nos primeiros segundos é frequente) continua pelo último: a
            // posição da cabeça não desconta a latência da saída (o HDMI, centenas de ms) e o relógio saltava.
            val raw = baseUs + stepped(track, contentUs(track, framesNow(track, playing, rate), rate))
            val nowUs = SystemClock.elapsedRealtimeNanos() / 1000
            // Parado (pausa, ou antes de tocar) o som manda.
            if (!playing || ptsUs == Long.MIN_VALUE) return reset(raw, nowUs)
            val predicted = ptsUs + ((nowUs - atUs) * speed).toLong()
            val error = raw - predicted
            if (error > MAX_ERROR_US || error < -MAX_ERROR_US) return reset(raw, nowUs)
            ptsUs = predicted + error / 16
            atUs = nowUs
            return ptsUs
        }

        private fun reset(rawUs: Long, nowUs: Long): Long {
            ptsUs = rawUs
            atUs = nowUs
            return rawUs
        }

        private companion object {
            const val MAX_ERROR_US = 250_000L
            const val MAX_STEPS = 16
            /** O carimbo pode ir um nada à frente da cabeça (ela anda aos blocos); mais do que isto é disparate. */
            const val STAMP_SLACK_US = 100_000L
            /** Como no Media3: um carimbo a mais de 5 s do que se entregou não é de confiança. */
            const val STAMP_MAX_US = 5_000_000L
        }
    }

    // ---- Som ---------------------------------------------------------------------------------

    private fun audioLoop() {
        var first = true
        try {
            // Dentro do try: um stop() logo a seguir ao arranque interrompe esta espera (e fechava a app).
            waitPrevious()
            while (running) {
                // Uma sessão por faixa: muda-se de faixa com uma marca na fila (ver switchAudio), ou quando o formato muda.
                val unit = carriedSound ?: audioQueue.take()
                carriedSound = null
                if (unit === MARK) continue
                val s = soundOf(unit) ?: continue
                audioFailed = false
                if (!session(unit, s, first)) return
                first = false
            }
        } catch (e: InterruptedException) {
            // stop()
        } catch (e: Exception) {
            // Um erro do som (o serviço de som do sistema a morrer, por exemplo) é um erro do canal, não fecha a app.
            fail("audio: ${e.javaClass.simpleName} ${e.message}", cause = e)
        } finally {
            dropLeaving()
            audioTrack = null
        }
    }

    /** O bloco de som que já é de outro formato: o primeiro da sessão seguinte. */
    private var carriedSound: AudioUnit? = null

    /** [unit] já não é deste som (mudou a faixa, ou o formato a meio): acaba a sessão. */
    private fun endsSound(unit: AudioUnit?, s: Sound): Boolean {
        if (unit == null || (unit !== MARK && s.takes(unit))) return false
        if (unit !== MARK) carriedSound = unit
        handOver()
        return true
    }

    /**
     * Toca a faixa de [s] a começar em [firstUnit], até à marca de mudar de faixa (true) ou ao fim (false).
     * [initial]: a primeira faixa do canal.
     */
    private fun session(firstUnit: AudioUnit, s: Sound, initial: Boolean): Boolean {
        // Em bruto se a saída o aceitar; se a saída direta falhar (null), descodifica-se aqui (ver [PassthroughGuard]).
        if (passthrough) s.encoding?.takeIf { PassthroughGuard.allowed(it) && directSupported(it, s.rate) }
            ?.let { enc -> bitstream(firstUnit, s, enc)?.let { return it } }
        if (softwareAudio && s.ffmpeg) ffmpegSession(firstUnit, s)?.let { return it }
        // Sem descodificador no aparelho (a SHIELD não tem AC-3), ou com um que não faz este som: o FFmpeg da app.
        if (hasDecoder(s.mime) || !s.ffmpeg) codecSession(firstUnit, s, initial)?.let { return it }
        if (s.ffmpeg && !softwareAudio) ffmpegSession(firstUnit, s)?.let { return it }
        return silence("no audio decoder for ${s.mime}", s)
    }

    /** Nada neste aparelho toca este som: num canal com imagem, ela segue sem ele (até se mudar de faixa). */
    private fun silence(why: String, s: Sound): Boolean {
        audioFailed = true
        if (videoPid < 0) {
            fail(why, unsupported = true)
            return false
        }
        Log.w(TAG, "$why, playing without sound")
        cc.slokker.itv.data.Journal.add("$why, playing without sound")
        while (running) if (endsSound(audioQueue.take(), s)) return true
        return false
    }

    /** [session] com o descodificador do aparelho; null se ele não faz este som (nem um bloco saiu). */
    private fun codecSession(firstUnit: AudioUnit, s: Sound, initial: Boolean): Boolean? {
        var crypto: android.media.MediaCrypto? = null
        val c = try {
            MediaCodec.createDecoderByType(s.mime)
        } catch (e: Exception) {
            Log.w(TAG, "no audio decoder for ${s.mime}")
            return null
        }
        var track: AudioTrack? = null
        var pcmRate = s.rate
        var pcmChannels = s.channels
        var decoded = false
        try {
            crypto = s.setup?.crypto()
            c.configure(s.mediaFormat(), null, crypto, 0)
            c.start()
            val info = MediaCodec.BufferInfo()
            var pending: AudioUnit? = firstUnit
            var catchingUp = false
            var started = false
            // O som mudou de formato a meio: até quando se espera pelo que o descodificador ainda tem.
            var leavingUntil = 0L
            while (running) {
                var unit = if (leavingUntil > 0) null else pending ?: audioQueue.poll(5, TimeUnit.MILLISECONDS)
                // Se o AAC arrancou atrasado, descodificar toda a fila pode nunca
                // alcançar a imagem. Saltar até perto do relógio, sem perder MARK.
                if (catchingUp && unit != null) {
                    val clock = nowPtsUs()
                    if (clock != Long.MIN_VALUE) {
                        // Margem de 100 ms para as amostras ainda no descodificador.
                        while (unit != null && unit !== MARK && unit.ptsUs < clock + 100_000) {
                            val next = audioQueue.peek() ?: break
                            if (next !== MARK && next.ptsUs > clock + 150_000) break
                            unit = audioQueue.poll() ?: break
                        }
                    }
                }
                if (unit != null && unit !== MARK && !s.takes(unit)) {
                    carriedSound = unit
                    unit = null
                    pending = null
                    leavingUntil = SystemClock.elapsedRealtime() + LEAVE_DRAIN_MS
                    val i = c.dequeueInputBuffer(20_000)
                    if (i >= 0) c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                if (endsSound(unit, s)) return true
                if (unit != null) {
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        submit(c, i, unit.data, unit.crypto, unit.ptsUs, 0)
                        pending = null
                    } else {
                        pending = unit
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (leavingUntil > 0 && (o >= 0 && info.size == 0 || SystemClock.elapsedRealtime() > leavingUntil)) {
                    leaveSound(track)
                    track = null
                    return true
                }
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    started = false
                    val out = c.outputFormat
                    if (audioTrack === track) audioTrack = null
                    track?.release()
                    pcmRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    pcmChannels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    track = newTrack(pcmRate, outChannels(pcmRate, pcmChannels))
                    if (audioBasePtsUs != Long.MIN_VALUE) audioBasePtsUs = Long.MIN_VALUE
                } else if (o >= 0) {
                    decoded = true
                    val t = track ?: newTrack(pcmRate, outChannels(pcmRate, pcmChannels)).also { track = it }
                    if (audioBasePtsUs == Long.MIN_VALUE && !startAudioAt(info.presentationTimeUs)) {
                        // Mais antigo do que a imagem que está a dar: salta-se.
                        catchingUp = initial && stats.audioFrames == 0 && s.aac
                        c.releaseOutputBuffer(o, false)
                        continue
                    }
                    catchingUp = false
                    if (!started) {
                        started = true
                        audioBasePtsUs = info.presentationTimeUs
                        drift.reset()
                        startSound(t)
                        zap("audio") { s.name }
                    }
                    val buf = c.getOutputBuffer(o)!!
                    val pcm = ByteArray(info.size)
                    buf.position(info.offset)
                    buf.get(pcm)
                    c.releaseOutputBuffer(o, false)
                    give(t, pcm, processPcm(pcm, pcmRate, pcmChannels), info.presentationTimeUs)
                    takeClock(t)
                    audioClock.sample(t, pcmRate)
                    stats.audioFrames++
                    if (videoPid < 0 || videoOff) lastOutputAt = SystemClock.elapsedRealtime()
                }
            }
            return false
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            stats.decoderErrors++
            if (!decoded && running) {
                Log.w(TAG, "audio: ${c.runCatching { name }.getOrNull()} cannot play ${s.mime} (${e.javaClass.simpleName} ${e.message})")
                return null
            }
            fail("audio decoder: ${e.javaClass.simpleName} ${e.message}", cause = e)
            return false
        } finally {
            rememberLevel()
            if (audioTrack === track) audioTrack = null
            runCatching { track?.stop() }
            runCatching { track?.release() }
            runCatching { c.stop() }
            runCatching { c.release() }
            runCatching { crypto?.release() }
        }
    }

    /** Como [codecSession], com o FFmpeg da app a descodificar (ou sem nada a descodificar, no som sem compressão). */
    private fun ffmpegSession(firstUnit: AudioUnit, s: Sound): Boolean? {
        val dec = try {
            s.decoder()
        } catch (e: Exception) {
            Log.w(TAG, "ffmpeg audio: ${e.message}")
            return null
        }
        Log.i(TAG, "audio ffmpeg ${s.name} ${s.channels} ch")
        var track: AudioTrack? = null
        var decoded = false
        var started = false
        try {
            var pending: AudioUnit? = firstUnit
            while (running) {
                val unit = pending ?: audioQueue.poll(5, TimeUnit.MILLISECONDS)
                if (unit != null && unit !== MARK && !s.takes(unit)) {
                    carriedSound = unit
                    leaveSound(track)
                    track = null
                    return true
                }
                if (endsSound(unit, s)) return true
                pending = if (unit != null && !dec.queue(unit.data, unit.ptsUs)) unit else null
                while (running) {
                    val (pcm, ptsUs) = dec.take() ?: break
                    if (pcm.isEmpty()) continue
                    decoded = true
                    val t = track ?: newTrack(dec.sampleRate, outChannels(dec.sampleRate, dec.channels)).also { track = it }
                    if (!started) {
                        if (audioBasePtsUs == Long.MIN_VALUE && !startAudioAt(ptsUs)) continue
                        started = true
                        audioBasePtsUs = ptsUs
                        drift.reset()
                        startSound(t)
                        zap("audio") { "${s.name} ffmpeg" }
                    }
                    give(t, pcm, processPcm(pcm, dec.sampleRate, dec.channels), ptsUs)
                    takeClock(t)
                    audioClock.sample(t, dec.sampleRate)
                    stats.audioFrames++
                    if (videoPid < 0 || videoOff) lastOutputAt = SystemClock.elapsedRealtime()
                }
                if (pending != null) Thread.sleep(2)
            }
            return false
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            stats.decoderErrors++
            if (!decoded && running) {
                Log.w(TAG, "ffmpeg audio: ${e.javaClass.simpleName} ${e.message}")
                return null
            }
            fail("ffmpeg audio: ${e.javaClass.simpleName} ${e.message}", cause = e)
            return false
        } finally {
            rememberLevel()
            if (audioTrack === track) audioTrack = null
            runCatching { track?.stop() }
            runCatching { track?.release() }
            runCatching { dec.release() }
        }
    }

    // Nivelar o volume (só na thread do som): um por faixa, refeito se o PCM mudar de frequência ou de canais.
    private var leveler: AudioLeveler? = null
    private var levelerFormat = 0L

    /** O nivelamento para o PCM de [rate] Hz e [channels] canais, ou null (desligado). */
    private fun levelerFor(rate: Int, channels: Int): AudioLeveler? {
        if (audioLevel == Prefs.AudioLevel.OFF || channels <= 0) return null
        val key = rate.toLong() shl 8 or channels.toLong()
        leveler?.let { if (levelerFormat == key) return it }
        rememberLevel()
        levelerFormat = key
        return AudioLeveler(rate, channels, night = audioLevel == Prefs.AudioLevel.NIGHT, startGainDb = levelGains[levelKey] ?: Float.NaN)
            .also { leveler = it }
    }

    // Vozes mais claras (só na thread do som): refeito se o PCM mudar de frequência ou de canais.
    private var voices: VoiceDownmix? = null
    private var voicesFormat = 0L

    /** As vozes mais claras para o PCM de [rate] Hz e [channels] canais, ou null (desligado, ou nada a fazer nele). */
    private fun voicesFor(rate: Int, channels: Int): VoiceDownmix? {
        if (!audioVoices || !VoiceDownmix.applies(channels)) return null
        val key = rate.toLong() shl 8 or channels.toLong()
        if (voicesFormat == key) return voices
        voicesFormat = key
        // Com canal central só se mistura aqui se a saída for estéreo; a que leva os canais todos fica com eles.
        val stereo = channels <= 2 || runCatching { stereoOutput() }.getOrDefault(true)
        Log.i(TAG, if (stereo) "clearer voices: $channels ch -> stereo here" else "clearer voices: the output takes $channels ch, left alone")
        return (if (stereo) VoiceDownmix(rate, channels) else null).also { voices = it }
    }

    /** Os canais com que o PCM de [channels] canais sai daqui (2 quando as vozes mais claras o misturam). */
    private fun outChannels(rate: Int, channels: Int): Int = voicesFor(rate, channels)?.outChannels ?: channels

    /**
     * As vozes mais claras e o nivelamento em [pcm] (16 bits, [channels] canais), no próprio array e numa só passagem:
     * primeiro a mistura (o nivelamento mede o que se vai ouvir, e é o limitador dele que segura os picos). Devolve os
     * bytes a escrever (menos quando se mistura para estéreo).
     */
    private fun processPcm(pcm: ByteArray, rate: Int, channels: Int): Int {
        val v = voicesFor(rate, channels)
        if (v == null) {
            levelerFor(rate, channels)?.processPcm16(pcm, 0, pcm.size)
            return pcm.size
        }
        return v.processPcm16(pcm, 0, pcm.size, levelerFor(rate, v.outChannels))
    }

    /** Guarda o ganho a que o canal chegou (se chegou a ouvir-se), para o próximo zap começar nele. */
    private fun rememberLevel() {
        val l = leveler ?: return
        leveler = null
        if (l.measuredLufs.isNaN()) return
        if (levelGains.size > 500) levelGains.clear()
        levelGains[levelKey] = l.gainDb
    }

    /**
     * Passthrough: os blocos AC-3/E-AC-3 vão tal como vêm para o AudioTrack (a TV ou o recetor descodificam).
     * Devolve null se a saída direta não abriu ou morreu, ou se não chegou a vez de a abrir: quem chama descodifica o
     * som aqui (ver [PassthroughGuard]).
     *
     * Se o HDMI mudar com ela aberta (o Auto frame rate a passar a TV para 50 Hz) ou ela deixar de aceitar som, fecha-se
     * e só se abre outra quando o HDMI estiver calmo ([DirectOutput]); entretanto o som que chega deita-se fora e a
     * imagem segue pelo relógio do sistema. A escrita não bloqueia: uma saída parada não prende esta thread (e com ela a
     * saída aberta) quando o canal fecha.
     */
    private fun bitstream(firstUnit: AudioUnit, f: Sound, encoding: Int): Boolean? {
        var unit: AudioUnit? = firstUnit
        var opens = 0
        while (running) {
            if (!DirectOutput.settled()) {
                // O HDMI mudou há pouco (o canal voltou a ligar logo a seguir à TV mudar de modo): espera-se que acalme.
                Log.i(TAG, "audio passthrough: waiting for the HDMI output to settle")
                // O som que está na fila fica (é o que vai à frente da imagem, e sem ele a saída nova ficava segundos à
                // espera do da rede, o bastante para o canal se dar por mudo): só sai o que já passou.
                val until = SystemClock.elapsedRealtime() + DIRECT_SETTLE_WAIT_MS
                while (running && !DirectOutput.settled() && SystemClock.elapsedRealtime() < until) {
                    val head = unit ?: audioQueue.peek()
                    if (head === MARK) {
                        if (unit == null) audioQueue.poll()
                        handOver()
                        return true
                    }
                    val now = nowPtsUs()
                    if (head != null && now != Long.MIN_VALUE && head.ptsUs < now - 40_000) {
                        if (unit != null) unit = null else audioQueue.poll()
                        continue
                    }
                    Thread.sleep(20)
                }
                if (!running) return false
                if (!DirectOutput.settled()) {
                    Log.w(TAG, "audio passthrough: the HDMI output keeps changing, decoding here")
                    return null
                }
            }
            if (opens == DIRECT_MAX_OPENS) {
                Log.w(TAG, "audio passthrough: the direct output stopped $opens times, decoding here")
                return null
            }
            // O som da abertura (PCM) larga a saída antes de esta abrir.
            cc.slokker.itv.ui.loading.OpeningGate.releaseSound()
            // Uma saída direta de cada vez: a do canal anterior tem de fechar primeiro.
            if (!DirectOutput.acquire(DIRECT_ACQUIRE_MS)) {
                Log.w(TAG, "audio passthrough: the previous direct output is still open, decoding here")
                return null
            }
            try {
                val t = openDirect(f, encoding) ?: return null
                opens++
                val end = try {
                    playDirect(t, unit, f, encoding, first = opens == 1)
                } finally {
                    if (bitstreamTrack === t) bitstreamTrack = null
                    runCatching { t.pause() }
                    runCatching { t.flush() }
                    runCatching { t.stop() }
                    runCatching { t.release() }
                }
                unit = null
                when (end) {
                    DirectEnd.MARK -> {
                        handOver()
                        return true
                    }
                    DirectEnd.ENDED -> return false
                    DirectEnd.DEAD -> return null
                    DirectEnd.CHANGED -> Unit
                }
            } finally {
                DirectOutput.release()
            }
        }
        return false
    }

    private enum class DirectEnd { MARK, ENDED, DEAD, CHANGED }

    /** Abre a saída direta; null (e essa codificação fica a ser descodificada aqui) se não abrir. */
    private fun openDirect(f: Sound, encoding: Int): AudioTrack? {
        val mask = if (f.channels > 2) AudioFormat.CHANNEL_OUT_5POINT1 else AudioFormat.CHANNEL_OUT_STEREO
        PassthroughGuard.opening(encoding)
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(f.rate).setChannelMask(mask).setEncoding(encoding).build())
                .setBufferSizeInBytes(64 * 1024)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            // Na SHIELD isto chegou depois de o serviço de som pendurar ao abrir o E-AC-3 de um canal Atmos.
            PassthroughGuard.failed(encoding, "${e.javaClass.simpleName} ${e.message}")
            return null
        }
        // Abriu (o que pendurou a SHIELD foi a abertura): a marca sai.
        PassthroughGuard.opened(encoding)
        routeLatency.watch(t)
        audioRate = f.rate
        Log.i(TAG, "audio passthrough ${f.name} ${f.channels} ch")
        return t
    }

    /** Escreve o som em bruto em [t] até à marca de mudar de faixa, ao fim, ou até a saída morrer ou o HDMI mudar. */
    private fun playDirect(t: AudioTrack, firstUnit: AudioUnit?, f: Sound, encoding: Int, first: Boolean): DirectEnd {
        val since = DirectOutput.changes
        var unit = firstUnit
        var started = false
        var pending: java.nio.ByteBuffer? = null
        var stuckSince = 0L
        while (running) {
            if (DirectOutput.changes != since) {
                Log.i(TAG, "audio passthrough: the HDMI output changed, closing the direct output")
                return DirectEnd.CHANGED
            }
            // Fora de 1× o som em bruto não acompanha a imagem: não se escreve (e o que ficou a meio deita-se fora).
            if (speed != 1f) pending = null
            if (pending == null) {
                val u = unit ?: audioQueue.poll(5, TimeUnit.MILLISECONDS)
                unit = null
                if (u == null) continue
                if (u === MARK) return DirectEnd.MARK
                if (!f.takes(u)) {
                    carriedSound = u
                    return DirectEnd.MARK
                }
                if (!started) {
                    // O relógio do sistema não espera por ninguém. De um servidor que só manda ao ritmo do canal não há nada à frente: as imagens chegavam depois da
                    // hora (as entrelaçadas ainda levam uns campos a descodificar) e metade saltava-se. O que faltar para [DIRECT_LEAD_US] espera-se aqui, uma vez.
                    if (clockBasePtsUs == Long.MIN_VALUE) {
                        val ahead = lastQueuedPtsUs.takeIf { it != Long.MIN_VALUE }?.let { it - u.ptsUs } ?: 0L
                        val short = (DIRECT_LEAD_US - ahead).coerceIn(0L, DIRECT_LEAD_US)
                        startWallClock(u.ptsUs - short)
                        if (short > 0) Log.i(TAG, "audio passthrough: ${ahead / 1000} ms ahead, starting ${short / 1000} ms later")
                    }
                    if (!startAudioAt(u.ptsUs)) continue
                    started = true
                    // Em passthrough a posição que o AudioTrack dá não é de confiança (no AC-3 mono da SHIELD andava a
                    // metade): o relógio é o do sistema a partir daqui, e o som, escrito ao ritmo dele, acompanha.
                    if (nowPtsUs() < u.ptsUs - 40_000) startWallClock(u.ptsUs)
                    bitstreamTrack = t
                    t.setVolume(volume)
                    if (!paused && speed == 1f) t.play()
                    if (first) zap("audio") { "${f.name} passthrough" }
                }
                if (speed != 1f) continue
                pending = java.nio.ByteBuffer.wrap(u.data)
            }
            val buf = pending ?: continue
            val written = t.write(buf, buf.remaining(), AudioTrack.WRITE_NON_BLOCKING)
            if (written < 0) {
                // O serviço de som morreu (ou a saída fechou) com o som em bruto: não se volta a tentar.
                PassthroughGuard.failed(encoding, "write $written")
                return DirectEnd.DEAD
            }
            if (buf.hasRemaining()) {
                // Cheia: espera-se. Em pausa é normal; a tocar, uma saída que não aceita nada há muito tempo parou.
                val now = SystemClock.elapsedRealtime()
                if (written > 0 || paused) {
                    stuckSince = 0L
                } else if (stuckSince == 0L) {
                    stuckSince = now
                } else if (now - stuckSince > DIRECT_STALL_MS) {
                    Log.w(TAG, "audio passthrough: the direct output took nothing for ${now - stuckSince} ms, closing it")
                    return DirectEnd.CHANGED
                }
                Thread.sleep(5)
                continue
            }
            pending = null
            stuckSince = 0L
            // A latência que a saída declara (o carimbo aqui não serve): a imagem espera por ela (ver [videoOffsetUs]).
            routeLatency.sample(t, f.rate, -1, direct = true)
            stats.audioFrames++
            if (videoPid < 0 || videoOff) lastOutputAt = SystemClock.elapsedRealtime()
        }
        return DirectEnd.ENDED
    }

    /** O AudioTrack em passthrough (não é o relógio, ver [bitstream]). */
    @Volatile private var bitstreamTrack: AudioTrack? = null

    /**
     * O som desta faixa pode começar em [ptsUs]? Sem relógio ainda (o início do canal), começa já. Com relógio (a
     * imagem já está a dar, ou mudou-se de faixa), espera pela hora dele; se já passou, não.
     */
    private fun startAudioAt(ptsUs: Long): Boolean {
        var now = nowPtsUs()
        if (now == Long.MIN_VALUE) return true
        if (ptsUs < now - 40_000) return false
        // A seguir a outro formato, a saída nova arranca mais cedo o que demora a ouvir-se: pega no fim da anterior.
        val lead = 10_000 + if (leavingTrack != null) routeLatency.us else 0L
        while (running && now != Long.MIN_VALUE && ptsUs - now > lead) {
            Thread.sleep(minOf((ptsUs - now - lead) / 1000 + 1, 50))
            now = nowPtsUs()
        }
        return true
    }

    private val drift = AudioDrift()
    private var flowAt = 0L

    /** Quanto som (µs) costuma estar à espera: desce devagar, para uma falha não o levar logo. */
    private var usualLeadUs = 0L

    /**
     * Entrega a [t] os [bytes] de [pcm], do tempo [ptsUs], com o que faltar antes deles (ver [AudioDrift]): o relógio
     * conta as amostras entregues.
     */
    private fun give(t: AudioTrack, pcm: ByteArray, bytes: Int, ptsUs: Long) {
        val rate = audioRate
        val frame = 2 * t.channelCount
        // Só amostras inteiras: a faixa não leva o resto de uma, e ficava-se à espera dela.
        val size = bytes - bytes % frame
        if (size <= 0) return
        val blockUs = size / frame * 1_000_000L / rate
        // Contado aos blocos, e não pelos tempos: o buraco que lá vem não é avanço.
        val leadUs = audioQueue.size * blockUs
        val gap = drift.gapUs(ptsUs, rate)
        val before = drift.writtenUs(rate)
        if (!drift.next(ptsUs, size / frame, rate, if (gap > 0) silenceFor(gap, leadUs) else 0)) return
        if (gap == 0L) usualLeadUs = maxOf(leadUs, usualLeadUs - blockUs / 20)
        // Se o som se acabou entretanto, o relógio seguiu sozinho pelo último carimbo: o acerto conta-se do que se ouviu.
        if (gap > 0) audioClock.forgetStamp()
        if (drift.stepUs != 0L) audioClock.step(t, before, drift.stepUs)
        if (drift.stepUs != 0L || gap > 0) {
            stats.audioSteps++
            Log.i(TAG, "sound missing at ${ptsUs / 1000}: ${drift.silenceUs / 1000} ms of silence, clock moves ${drift.stepUs / 1000} ms")
        }
        var silence = (drift.silenceUs * rate / 1_000_000).toInt() * frame
        val nothing = if (silence > 0) ByteArray(minOf(silence, SILENCE_FRAMES * frame)) else pcm
        while (silence > 0 && audioQueue.peek() !== MARK && writeAll(t, nothing, minOf(silence, nothing.size))) {
            silence -= nothing.size
            audioClock.sample(t, rate)
        }
        val all = writeAll(t, pcm, size)
        if (PLAYER_LOGS) flow(ptsUs, !all)
    }

    /**
     * Faltam [gapUs] de som, com [leadUs] ainda à espera. Leva o silêncio que devolve ao canal o avanço que tinha: se só se perdeu o
     * som, a imagem não salta; se se perdeu tudo, pára um instante em vez de gastar o buffer. O que já se esperou pela
     * rede não se espera outra vez, e com tudo ainda à frente (outro programa, uma gravação) segue-se logo.
     */
    private fun silenceFor(gapUs: Long, leadUs: Long): Long =
        if (videoPid < 0 || videoOff) 0 else (usualLeadUs - leadUs).coerceIn(0, minOf(gapUs, MAX_SILENCE_US))

    /**
     * Escreve tudo: em pausa (a de quem vê, ou a que volta a encher o buffer) a faixa cheia não aceita mais nada, e o
     * que ela não levava perdia-se. O relógio ficava atrás do som até se reabrir o canal: ao fim de umas paragens a
     * fila das imagens enchia, o som deixava de chegar, e o canal ia dando aos bocados. False se não foi todo.
     */
    private fun writeAll(t: AudioTrack, pcm: ByteArray, size: Int): Boolean {
        var at = 0
        while (running) {
            val n = t.write(pcm, at, size - at)
            // A saída morreu: o que faltava já não tem onde ir.
            if (n < 0) return false
            at += n
            if (at >= size) return true
            // Mudou-se de faixa em pausa: o resto desta já não se ouve.
            if (audioQueue.peek() === MARK) return false
            if (!paused && t.playState != AudioTrack.PLAYSTATE_PLAYING) runCatching { t.play() }
            Thread.sleep(5)
        }
        return false
    }

    /** Testes: de segundo a segundo, o som que se entrega, o relógio, a imagem e as filas (tag GoatFlow). */
    private fun flow(ptsUs: Long, lost: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (now - flowAt < 1000 && !lost) return
        flowAt = now
        val clock = nowPtsUs()
        Log.d("GoatFlow", "sound ${ptsUs / 1000}, clock ${clock / 1000} (${(clock - ptsUs) / 1000}), picture ${lastShownPtsUs / 1000}, queues ${videoQueue.size} pictures ${audioQueue.size} sounds" + if (lost) ", not all written" else "")
    }

    /** A saída do formato anterior, a acabar de tocar o que já tinha enquanto a nova arranca. */
    private var leavingTrack: AudioTrack? = null

    /**
     * O som mudou de formato a meio (o canal trocou de emissão): [t] toca até ao fim o que já recebeu, e a imagem segue
     * pelo relógio do sistema até a saída nova se ouvir. Ao contrário de [handOver], não se deita som fora.
     */
    private fun leaveSound(t: AudioTrack?) {
        val now = nowPtsUs()
        audioTrack = null
        audioBasePtsUs = Long.MIN_VALUE
        if (now != Long.MIN_VALUE) startWallClock(now)
        dropLeaving()
        leavingTrack = t
        runCatching { t?.stop() }
        Log.i(TAG, "audio format changed mid-stream, next sound in ${((carriedSound?.ptsUs ?: now) - now) / 1000} ms, head ${runCatching { t?.playbackHeadPosition }.getOrNull()} of ${stats.audioFrames} blocks")
    }

    private fun dropLeaving() {
        runCatching { leavingTrack?.release() }
        leavingTrack = null
    }

    /** Põe [t] a tocar; o relógio passa a ser o dela quando se começar a ouvir ([takeClock]). */
    private fun startSound(t: AudioTrack) {
        t.setVolume(volume)
        if (leavingTrack == null || nowPtsUs() == Long.MIN_VALUE) audioTrack = t
        if (!paused) t.play()
        if (leavingTrack != null) Log.i(TAG, "audio resumes ${(nowPtsUs() + routeLatency.us - audioBasePtsUs) / 1000} ms late")
    }

    private fun takeClock(t: AudioTrack) {
        if (audioTrack === t || nowPtsUs() < audioBasePtsUs) return
        audioTrack = t
        if (paused) runCatching { t.pause() } else if (t.playState != AudioTrack.PLAYSTATE_PLAYING) runCatching { t.play() }
        dropLeaving()
    }

    /** Muda-se de faixa: até o som novo começar, a imagem segue pelo relógio do sistema a partir de agora. */
    private fun handOver() {
        val now = nowPtsUs()
        val t = audioTrack ?: bitstreamTrack
        audioTrack = null
        bitstreamTrack = null
        audioBasePtsUs = Long.MIN_VALUE
        runCatching { t?.pause() }
        runCatching { t?.flush() }
        if (now != Long.MIN_VALUE) startWallClock(now)
    }

    private fun newTrack(rate: Int, channels: Int): AudioTrack {
        audioRate = rate
        val mask = when (channels) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            6 -> AudioFormat.CHANNEL_OUT_5POINT1
            8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            // 3, 4, 5 e 7 canais: a disposição habitual de cada um.
            else -> androidx.media3.common.util.Util.getAudioTrackChannelConfig(channels).takeIf { it != AudioFormat.CHANNEL_INVALID } ?: AudioFormat.CHANNEL_OUT_STEREO
        }
        val min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min * 2, 16 * 1024))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { t ->
                routeLatency.watch(t)
                if (speed != 1f) runCatching { t.playbackParams = playbackParams(speed) }
            }
    }

    private fun fail(why: String, unsupported: Boolean = false, cause: Throwable? = null) {
        if (!running) return
        Log.w(TAG, why)
        listener.onError(why, unsupported, cause)
    }

    companion object {
        private const val TAG = "GoatCore"
        private const val CONCEAL_TAG = "GoatConceal"

        /** O registo das etapas do arranque (ver [zapStages]). */
        private const val ZAP_TAG = "GoatZap"

        /** Passthrough: quanto se espera que o HDMI acalme antes de descodificar aqui (ver [DirectOutput]). */
        private const val DIRECT_SETTLE_WAIT_MS = 8_000L
        /** Passthrough: quanto se espera que a saída direta do canal anterior feche. */
        private const val DIRECT_ACQUIRE_MS = 3_000L
        /** Passthrough: uma saída a tocar que não aceita som há este tempo parou (o HDMI caiu). */
        private const val DIRECT_STALL_MS = 1_500L

        /** Quanto vídeo tem de haver à frente quando o som em bruto começa. */
        private const val DIRECT_LEAD_US = 400_000L
        /** Passthrough: quantas vezes se abre a saída direta num canal antes de descodificar aqui. */
        private const val DIRECT_MAX_OPENS = 4

        /** O ganho do nivelamento de cada canal (pelo endereço), enquanto a app está aberta. */
        private val levelGains = java.util.concurrent.ConcurrentHashMap<String, Float>()

        /** Este som toca neste aparelho: descodificador do sistema, o FFmpeg da app, ou em bruto pelo HDMI. */
        /** Quanto se espera pelo som que o descodificador ainda tem quando o formato muda a meio. */
        private const val LEAVE_DRAIN_MS = 300L

        fun playable(codec: Codec, passthrough: Boolean): Boolean {
            val mime = mimeOf(codec) ?: return false
            return hasDecoder(mime) || SoftDecoders.playsAudio(mime) ||
                (passthrough && encodingOf(codec)?.let { PassthroughGuard.allowed(it) && directSupported(it, 48000) } == true)
        }

        /** O som do tipo [mime] descodifica-se aqui: pelo aparelho, pelo FFmpeg da app, ou já vem sem compressão. */
        fun playsSound(mime: String): Boolean = mime == MimeTypes.AUDIO_RAW || hasDecoder(mime) || SoftDecoders.playsAudio(mime)

        /** Os NAL de [data] (com códigos de início), sem eles. */
        internal fun nalsOf(data: ByteArray): List<ByteArray> {
            val starts = ArrayList<Int>()
            var i = 0
            while (i + 2 < data.size) {
                if (data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1) {
                    starts += i + 3
                    i += 3
                } else {
                    i++
                }
            }
            return starts.mapIndexed { n, from ->
                var to = if (n + 1 < starts.size) starts[n + 1] - 3 else data.size
                // O zero a mais de um código de início de quatro bytes.
                while (n + 1 < starts.size && to > from && data[to - 1].toInt() == 0) to--
                data.copyOfRange(from, to)
            }
        }

        /** A codificação do AudioTrack para mandar [codec] em bruto (passthrough), ou null. */
        fun encodingOf(codec: Codec): Int? = when (codec) {
            Codec.AC3 -> AudioFormat.ENCODING_AC3
            Codec.EAC3 -> AudioFormat.ENCODING_E_AC3
            else -> null
        }

        /** A saída de som (HDMI) aceita [encoding] em bruto? */
        fun directSupported(encoding: Int, rate: Int): Boolean = runCatching {
            if (android.os.Build.VERSION.SDK_INT < 29) return@runCatching false
            AudioTrack.isDirectPlaybackSupported(
                AudioFormat.Builder().setEncoding(encoding).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1).build(),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build(),
            )
        }.getOrDefault(false)

        /** O tipo do MediaCodec para o som em [codec], ou null se não houver. */
        fun mimeOf(codec: Codec): String? = when (codec) {
            // O LATM sai do AudioFrameReader como blocos AAC crus com o AudioSpecificConfig: o mesmo descodificador.
            Codec.AAC_ADTS, Codec.AAC_LATM -> MediaFormat.MIMETYPE_AUDIO_AAC
            Codec.AC3 -> MediaFormat.MIMETYPE_AUDIO_AC3
            Codec.EAC3 -> MediaFormat.MIMETYPE_AUDIO_EAC3
            Codec.MPEG_AUDIO -> "audio/mpeg-L2"
            else -> null
        }

        private val decoders = HashMap<String, Boolean>()

        /** Há um descodificador para [mime] neste aparelho? */
        fun hasDecoder(mime: String): Boolean = synchronized(decoders) {
            decoders.getOrPut(mime) {
                android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
                    .any { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, ignoreCase = true) } }
            }
        }

        /** Os NAL com o tamanho à frente (o que o NalReader dá) com o código de início (o que o MediaCodec quer). */
        fun avccToAnnexB(avcc: ByteArray): ByteArray {
            val out = ByteArray(avcc.size)
            var at = 0
            while (at + 4 <= avcc.size) {
                val len = ((avcc[at].toInt() and 0xFF) shl 24) or ((avcc[at + 1].toInt() and 0xFF) shl 16) or
                    ((avcc[at + 2].toInt() and 0xFF) shl 8) or (avcc[at + 3].toInt() and 0xFF)
                out[at] = 0; out[at + 1] = 0; out[at + 2] = 0; out[at + 3] = 1
                avcc.copyInto(out, at + 4, at + 4, minOf(at + 4 + len, avcc.size))
                at += 4 + len
            }
            return out
        }

        private fun annexB(nal: ByteArray) = byteArrayOf(0, 0, 0, 1) + nal

        private const val NO_CHANGE = Int.MIN_VALUE

        /** [VideoUnit.scan]: imagem progressiva; entrelaçada com o campo de baixo primeiro. */
        private const val SCAN_PROGRESSIVE = 1
        private const val SCAN_BOTTOM_FIRST = 2

        /** Os descodificadores que já se viu darem os campos juntos (ver InterlaceVerdict), enquanto a app está aberta. */
        private val wovenDecoders: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

        /** O aumento que cada resolução aguentou nesta sessão (ver [VideoGpuStage]); sincroniza-se nele. */
        private val upscaleMemory = cc.slokker.itv.media.UpscaleMemory()
        private const val MAX_PID = 0x1FFF
        private const val CAPTION_REORDER = 6

        /** A faixa das legendas fechadas (CC1) no menu: um número que não é nenhum PID nem página de teletexto. */
        const val CAPTIONS = 0x7FFF_FFF0
        private const val DRAIN_STALL_MS = 3_000L

        /** Os PES de legendas guardados por faixa (o teletexto pode vir em todas as imagens: ~30 s). */
        private const val RECENT_TEXT = 800

        /** A faixa de uma página de teletexto: o PID e a página (0x888…) num só número, acima de qualquer PID. */
        fun teletextKey(pid: Int, page: Int): Int = pid * 0x1000 + page

        /** Sem imagem há mais do que isto, o relógio do sistema volta a acertar-se pela imagem seguinte. */
        private const val RESYNC_AFTER_MS = 500L

        /** Quanto antes da hora uma imagem vai para o ecrã (com a hora marcada). */
        private const val RELEASE_AHEAD_US = 50_000L

        /** O máximo de vídeo à espera de ser descodificado (cerca de 8 s em 4K). */
        private const val MAX_VIDEO_BYTES = 24L * 1024 * 1024

        /** As imagens à espera (12 s a 50 por segundo), com som a chegar. */
        private const val MAX_PICTURES = 600

        /** O silêncio que um buraco no som leva no máximo. */
        private const val MAX_SILENCE_US = 3_000_000L
        private const val SILENCE_FRAMES = 2_048

        /** Sem imagem ([videoOff]): até quantas imagens ficam na fila (a fila leva 600 e, cheia, pára a rede). */
        private const val VIDEO_PARKED_UNITS = 400

        /** Quantas imagens se guardam à espera da primeira do descodificador do aparelho ([triedVideo]). */
        private const val MAX_TRIED_UNITS = 64

        /** A marca na fila do som: mudou a faixa. */
        private val MARK = AudioUnit(ByteArray(0), -1, null)

        /** Quanto som de cada faixa fica guardado. */
        private const val RECENT_AUDIO_US = 15_000_000L

        /** Um descodificador para [mime]: com [software], o do próprio Android (c2.android / OMX.google), se houver. */
        private fun decoderFor(mime: String, software: Boolean): MediaCodec {
            if (software) {
                val name = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
                    !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
                        (info.name.startsWith("c2.android.") || info.name.startsWith("OMX.google."))
                }?.name
                if (name != null) return MediaCodec.createByCodecName(name)
            }
            return MediaCodec.createDecoderByType(mime)
        }
    }
}

/**
 * Os números do [GoatCorePlayer] num instante (ver [GoatCorePlayer.snapshot]): o codec pelo nome do núcleo partilhado
 * ("H264", "HEVC", "MPEG2_VIDEO", "" sem vídeo), o SPS e o formato do som, os contadores e o que a GPU (ou o
 * descodificador) está a fazer à imagem. [mediaMs]: o tempo do último vídeo recebido, ou -1.
 */
data class GoatCoreSnapshot(
    val videoCodec: String,
    val video: VideoInfo?,
    val interlaced: Boolean,
    val audio: cc.slokker.itv.media.AudioFormat?,
    val audioOutputRate: Int,
    val bytesRead: Long,
    val mediaMs: Long,
    val bufferedMs: Long,
    val framesRendered: Int,
    val framesLate: Int,
    val decoderErrors: Int,
    val concealedFrames: Int,
    val deinterlacing: Boolean,
    val upscaling: Boolean,
    val toneMapping: Boolean,
)
