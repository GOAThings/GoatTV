package cc.slokker.itv.desktop.player

import java.io.File

/**
 * As partes do GoatCore que são só do Windows (ver desktop/native): descodificar na placa gráfica, desenhar e tocar o
 * som. Os "Long" são objetos de lá: quem os cria tem de os fechar, uma vez só.
 */
internal object GoatNative {
    init {
        // As DLL estão todas na mesma pasta; carregam-se pela ordem em que precisam umas das outras.
        val folder = File(System.getProperty("goat.native") ?: System.getProperty("compose.application.resources.dir") ?: ".").absoluteFile
        for (name in listOf("avutil-60", "swresample-6", "swscale-9", "avcodec-62", "goatplayer")) System.load(File(folder, "$name.dll").path)
    }

    /** O palco dos vídeos, por baixo do que está na janela [window] (o HWND dela); 0 se não deu. [silent]: nenhum som sai. */
    @JvmStatic external fun stageCreate(window: Long, silent: Boolean): Long
    @JvmStatic external fun stageDestroy(stage: Long)

    /** Os canais à vista, do de baixo para o de cima; [rects]: x, y, largura, altura (píxeis da janela), opacidade e encaixe de cada um. */
    @JvmStatic external fun stageLayout(stage: Long, players: LongArray, rects: FloatArray)
    @JvmStatic external fun stageBackground(stage: Long, rgb: Int)
    @JvmStatic external fun stageNumbers(stage: Long): LongArray
    @JvmStatic external fun stagePicture(stage: Long, size: IntArray): ByteArray?

    /** Tira a barra de título do Windows à janela [window] (ver ui/WindowChrome e native/chrome.h). */
    @JvmStatic external fun chromeInstall(window: Long): Long
    @JvmStatic external fun chromeRemove(chrome: Long)
    @JvmStatic external fun chromeLayout(chrome: Long, caption: Int, controls: IntArray, maximize: IntArray)
    @JvmStatic external fun chromeFullscreen(chrome: Long, on: Boolean)

    @Volatile var onMaximizeHover: ((Boolean) -> Unit)? = null

    /** Chamado pela parte nativa. */
    @JvmStatic private fun maximizeHover(on: Boolean) {
        onMaximizeHover?.invoke(on)
    }

    /** Cifra uns bytes para só este utilizador do Windows os poder ler ([unprotect]); null se não deu. */
    @JvmStatic external fun protect(data: ByteArray): ByteArray?
    @JvmStatic external fun unprotect(data: ByteArray): ByteArray?

    /** O número de um formato no FFmpeg pelo nome, ou 0 se não o há. */
    @JvmStatic external fun codecId(name: String): Int

    @JvmStatic external fun playerCreate(stage: Long, video: Boolean, audio: Boolean): Long
    @JvmStatic external fun playerDestroy(player: Long)
    @JvmStatic external fun playerVideoFormat(player: Long, codec: Int, extra: ByteArray?)
    @JvmStatic external fun playerVideo(player: Long, data: ByteArray, ptsUs: Long, key: Boolean)
    @JvmStatic external fun playerAudioFormat(player: Long, codec: Int, rate: Int, channels: Int, extra: ByteArray?)
    @JvmStatic external fun playerAudio(player: Long, data: ByteArray, ptsUs: Long)
    @JvmStatic external fun playerFlush(player: Long, soundOnly: Boolean)
    @JvmStatic external fun playerPause(player: Long, on: Boolean)
    @JvmStatic external fun playerVolume(player: Long, level: Float)

    /** [mode]: o de media/Deinterlacing (nada, cada campo uma imagem, ou os dois misturados). */
    @JvmStatic external fun playerDeinterlace(player: Long, mode: Int)
    @JvmStatic external fun playerNumbers(player: Long): LongArray
}
