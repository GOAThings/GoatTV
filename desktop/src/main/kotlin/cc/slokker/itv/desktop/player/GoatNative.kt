package cc.slokker.itv.desktop.player

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * As partes do GoatCore que são só do Windows (ver desktop/native): descodificar na placa gráfica, desenhar e tocar o
 * som. Os "Long" são objetos de lá: quem os cria tem de os fechar, uma vez só.
 */
internal object GoatNative {
    init {
        // As DLL estão todas na mesma pasta; carregam-se pela ordem em que precisam umas das outras.
        val folder = File(System.getProperty("goat.native") ?: System.getProperty("compose.application.resources.dir") ?: ".").absoluteFile
        for (name in listOf("avutil-60", "swresample-6", "swscale-9", "avcodec-62", "avformat-62", "goatplayer")) System.load(File(folder, "$name.dll").path)
    }

    // ---- O palco ----

    /** O palco dos vídeos, por baixo do que está na janela [window] (o HWND dela); 0 se não deu. [silent]: nenhum som sai. */
    @JvmStatic external fun stageCreate(window: Long, silent: Boolean): Long
    @JvmStatic external fun stageDestroy(stage: Long)

    /** Os canais à vista, do de baixo para o de cima; [rects]: x, y, largura, altura (píxeis da janela), opacidade e encaixe de cada um. */
    @JvmStatic external fun stageLayout(stage: Long, players: LongArray, rects: FloatArray)

    /** O volume da app (0..1), por cima do de cada canal. */
    @JvmStatic external fun stageVolume(stage: Long, level: Float)
    @JvmStatic external fun stageBackground(stage: Long, rgb: Int)
    @JvmStatic external fun stageNumbers(stage: Long): LongArray
    @JvmStatic external fun stagePicture(stage: Long, size: IntArray): ByteArray?

    // ---- A janela ----

    /** Tira a barra de título do Windows à janela [window] (ver ui/WindowChrome e native/chrome.h). */
    @JvmStatic external fun chromeInstall(window: Long): Long
    @JvmStatic external fun chromeRemove(chrome: Long)
    @JvmStatic external fun chromeLayout(chrome: Long, caption: Int, controls: IntArray, maximize: IntArray)

    /** A janela normal (0), o ecrã todo (1) ou pequena por cima das outras (2); [small]: onde fica a pequena, e ao sair onde ficou (x, y, largura, altura). */
    @JvmStatic external fun chromeMode(chrome: Long, mode: Int, small: IntArray)

    /** A moldura da janela escura ou clara, com o traço à volta em [line] (0xRRGGBB). */
    @JvmStatic external fun chromeLook(chrome: Long, dark: Boolean, line: Int)

    /** Os efeitos de animação estão desligados no Windows. */
    @JvmStatic external fun animationsOff(): Boolean

    @Volatile var onMaximizeHover: ((Boolean) -> Unit)? = null

    /** Chamado pela parte nativa. */
    @JvmStatic private fun maximizeHover(on: Boolean) {
        onMaximizeHover?.invoke(on)
    }

    // ---- Os botões de média ----

    /** Os botões de média do teclado e a entrada no painel de som do Windows, para a janela [window]; 0 se este Windows não os tem. */
    @JvmStatic external fun mediaOpen(window: Long): Long

    /** O que se mostra lá; [state]: fechado (0), parado (1), a dar (2) ou em pausa (3). */
    @JvmStatic external fun mediaShow(media: Long, state: Int, title: String, subtitle: String)
    @JvmStatic external fun mediaClose(media: Long)

    /** Carregou-se num: continuar (0), pausa (1), parar (2), seguinte (3) ou anterior (4). */
    @Volatile var onMediaButton: ((Int) -> Unit)? = null

    /** Chamado pela parte nativa, numa thread do Windows. */
    @JvmStatic private fun mediaButton(which: Int) {
        onMediaButton?.invoke(which)
    }

    // ---- O sistema ----

    /** Cifra uns bytes para só este utilizador do Windows os poder ler ([unprotect]); null se não deu. */
    @JvmStatic external fun protect(data: ByteArray): ByteArray?
    @JvmStatic external fun unprotect(data: ByteArray): ByteArray?

    /** O ecrã não se apaga (nem o computador adormece) enquanto estiver ligado. */
    @JvmStatic external fun keepAwake(on: Boolean)

    /** A pasta "Pictures" ou "Videos" do utilizador, ou null. */
    @JvmStatic external fun knownFolder(name: String): String?

    /** Quantos canais leva a saída de som do Windows (2 = estéreo); 0 sem nenhuma. */
    @JvmStatic external fun outputChannels(): Int

    // ---- Um canal ----

    /** O número de um formato no FFmpeg pelo nome, ou 0 se não o há. */
    @JvmStatic external fun codecId(name: String): Int

    /** [software]: descodifica o processador; [shaped]: o som passa por [Events.onSound] antes de sair. */
    @JvmStatic external fun playerCreate(stage: Long, video: Boolean, audio: Boolean, software: Boolean, shaped: Boolean): Long
    @JvmStatic external fun playerDestroy(player: Long)
    @JvmStatic external fun playerVideoFormat(player: Long, codec: Int, extra: ByteArray?)
    @JvmStatic external fun playerVideo(player: Long, data: ByteArray, ptsUs: Long, key: Boolean)
    @JvmStatic external fun playerAudioFormat(player: Long, codec: Int, rate: Int, channels: Int, extra: ByteArray?)
    @JvmStatic external fun playerAudio(player: Long, data: ByteArray, ptsUs: Long)
    @JvmStatic external fun playerFlush(player: Long, soundOnly: Boolean)
    @JvmStatic external fun playerPause(player: Long, on: Boolean)
    @JvmStatic external fun playerVolume(player: Long, level: Float)
    @JvmStatic external fun playerSpeed(player: Long, speed: Float)

    /** O som mais tarde (+) ou mais cedo (−) do que a imagem. */
    @JvmStatic external fun playerDelay(player: Long, us: Long)
    @JvmStatic external fun playerVideoOff(player: Long, off: Boolean)

    /** [mode]: o de media/Deinterlacing (nada, cada campo uma imagem, ou os dois misturados). */
    @JvmStatic external fun playerDeinterlace(player: Long, mode: Int)

    /** O contraste, o brilho, a saturação e a nitidez; o que mostrar da imagem (x, y, largura, altura, 0..1); o HDR a converter (1 PQ, 2 HLG) e o aumento (media/Upscaling). */
    @JvmStatic external fun playerLook(player: Long, look: FloatArray)
    @JvmStatic external fun playerNumbers(player: Long): LongArray

    /** A imagem que se vê agora, em BGRA, sem os menus por cima; null se ainda não há. */
    @JvmStatic external fun playerCapture(player: Long, width: Int, height: Int): ByteArray?

    /** Uma miniatura do brilho da imagem (o Y, 0 a 255), para medir as barras pretas. */
    @JvmStatic external fun playerLuma(player: Long, width: Int, height: Int): ByteArray?

    // ---- O que a parte nativa diz ----

    const val EVENT_PICTURE_SIZE = 1
    const val EVENT_STARTED = 2
    const val EVENT_NO_DECODER = 3

    interface Events {
        fun onNativeEvent(what: Int, a: Int, b: Int, c: Int, d: Int)

        /** Um bloco de som, com os canais intercalados: muda-se no próprio [samples] e devolve-se com quantos canais ficou. */
        fun onSound(samples: FloatArray, frames: Int, rate: Int, channels: Int): Int
    }

    private val listeners = ConcurrentHashMap<Long, Events>()

    fun listen(player: Long, events: Events) {
        listeners[player] = events
    }

    fun forget(player: Long) {
        listeners.remove(player)
    }

    /** Chamado pela parte nativa, numa thread que só faz isto. */
    @JvmStatic private fun event(player: Long, what: Int, a: Int, b: Int, c: Int, d: Int) {
        // A primeira imagem pode chegar antes de quem criou o canal o dizer aqui.
        for (i in 0 until 50) {
            val events = listeners[player] ?: run { Thread.sleep(2); null } ?: continue
            return events.onNativeEvent(what, a, b, c, d)
        }
    }

    /** Chamado pela thread do som. */
    @JvmStatic private fun sound(player: Long, samples: FloatArray, frames: Int, rate: Int, channels: Int): Int =
        listeners[player]?.onSound(samples, frames, rate, channels) ?: channels

    // ---- Os contentores que o núcleo partilhado não lê (ver native/demux.h) ----

    /** De onde o leitor do FFmpeg tira os bytes. */
    interface Source {
        /** Lê até [size] para [buffer]; 0 acabou, −1 falhou (ou mandaram parar). */
        fun read(buffer: ByteArray, size: Int): Int

        /** Salta para [position], ou com −1 diz o tamanho; −1 se não dá. */
        fun seek(position: Long): Long
    }

    /** Uma faixa de um contentor. */
    class StreamInfo(private val n: LongArray, val name: String, val language: String?, val title: String?, val extra: ByteArray) {
        val video: Boolean get() = n[0] == 0L
        val audio: Boolean get() = n[0] == 1L
        val subtitle: Boolean get() = n[0] == 3L
        val codec: Int get() = n[1].toInt()
        val width: Int get() = n[2].toInt()
        val height: Int get() = n[3].toInt()
        val sarWidth: Int get() = n[4].toInt()
        val sarHeight: Int get() = n[5].toInt()
        val pixelRatio: Float get() = if (n[4] > 0 && n[5] > 0) n[4].toFloat() / n[5] else 1f
        val fps: Float get() = if (n[6] > 0 && n[7] > 0) n[6].toFloat() / n[7] else 0f
        val sampleRate: Int get() = n[8].toInt()
        val channels: Int get() = n[9].toInt()
        val default: Boolean get() = n[10] and 1L != 0L

        /** O som descrito para quem não vê, e o feito para quem ouve mal. */
        val describes: Boolean get() = n[10] and 0x100L != 0L
        val hearing: Boolean get() = n[10] and 0x80L != 0L
        val primaries: Int get() = n[11].toInt()
        val transfer: Int get() = n[12].toInt()
        val matrix: Int get() = n[13].toInt()
        val fullRange: Boolean get() = n[14] == 2L
        val bitDepth: Int get() = n[15].toInt()
        val decodable: Boolean get() = n[16] != 0L
    }

    /** Abre o contentor que vem de [source]; 0 se não é nenhum que se conheça. */
    @JvmStatic external fun demuxOpen(source: Source, seekable: Boolean): Long
    @JvmStatic external fun demuxClose(demux: Long)
    @JvmStatic external fun demuxSeek(demux: Long, us: Long): Boolean
    @JvmStatic external fun demuxStreams(demux: Long): Int
    @JvmStatic private external fun demuxContainer(demux: Long): ByteArray?
    @JvmStatic private external fun demuxStream(demux: Long, index: Int): LongArray
    @JvmStatic private external fun demuxText(demux: Long, index: Int, what: Int): ByteArray?

    /** A unidade seguinte; [meta] fica com a faixa (−1 acabou, −2 falhou), o tempo (µs, ou Long.MIN_VALUE), a duração e se é uma imagem-chave (1). */
    @JvmStatic external fun demuxRead(demux: Long, meta: LongArray): ByteArray?

    /** O canal passa ao formato da faixa [index] do contentor. */
    @JvmStatic external fun playerStreamFormat(player: Long, demux: Long, index: Int)

    fun container(demux: Long): String = demuxContainer(demux)?.decodeToString().orEmpty()

    fun stream(demux: Long, index: Int): StreamInfo {
        fun text(what: Int) = demuxText(demux, index, what)?.decodeToString()?.takeIf { it.isNotBlank() }
        return StreamInfo(demuxStream(demux, index), text(0).orEmpty(), text(1), text(2), demuxText(demux, index, 3) ?: ByteArray(0))
    }
}

/** Os números de um canal num instante (ver Player::Numbers). */
internal class PlayerNumbers(v: LongArray) {
    val width = v[0].toInt()
    val height = v[1].toInt()
    val hardware = v[4] != 0L

    /** Imagens mostradas, saltadas por virem tarde, e vezes que faltou a seguinte. */
    val shown = v[5]
    val late = v[6]
    val missing = v[7]
    val decoded = v[8]
    val errors = v[9]

    /** O tempo do canal (µs) da imagem que se vê; Long.MIN_VALUE antes da primeira. */
    val shownUs = v[10]
    val audioRate = v[11].toInt()
    val audioChannels = v[12].toInt()
    val interlaced = v[13] != 0L
    val bufferedUs = v[14]
    val queuedBytes = v[15]

    /** O tempo do canal que se vê e ouve agora; Long.MIN_VALUE antes de começar. */
    val positionUs = v[16]

    /** O que se vê são campos desentrelaçados. */
    val deinterlaced = v[17] != 0L

    /** Há quanto tempo não sai uma imagem nova (ou som, num canal sem imagem); −1 antes da primeira. */
    val starvedMs = v[18]
    val playedFrames = v[19]
    val toneMapped = v[20] != 0L
    val upscaled = v[21] != 0L
}
