package cc.slokker.itv.desktop

import android.content.res.Configuration
import androidx.compose.ui.window.application
import cc.slokker.itv.BuildConfig
import cc.slokker.itv.ItvApp
import cc.slokker.itv.ui.mobile.Corners

/** O que se pede à app ao abri-la, para a testar (só nas versões de testes, e no ensaio que o instalador faz; ver README.md e installer/practice.sh). */
class TestOptions(args: Array<String>) {
    /** Nenhum som sai. */
    val silent = "--silent" in args

    /** A janela não fica com o teclado (quem está a usar o computador continua a escrever onde estava). */
    val quiet = "--quiet" in args

    /** A conta só se lê: nada do que se faz aqui chega às TVs. */
    val readOnly = "--read-only" in args

    /** Uma lista de demonstração (M3U), sem conta. */
    val demo = args.after("--demo")

    /** O tamanho da janela, "1280x800". */
    val size = args.after("--size")?.split('x')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }

    /** O sítio da janela, "-3000,0" (fora do ecrã, para não tapar o que se está a fazer). */
    val at = args.after("--at")?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }

    /** Não abre canal nenhum (a ligação da lista pode estar a ser usada). */
    val noVideo = "--no-video" in args

    /** As cores da app, sem mexer nas definições (Prefs.AppColors). */
    val colors = args.after("--colors")

    /** Os cantos, para os comparar: "round", "ours", ou os dois, o leitor e o resto ("round,ours"; ver Corners). */
    val corners = args.after("--corners")

    /** O temporizador para adormecer, já ligado com estes minutos. */
    val sleep = args.after("--sleep")?.toIntOrNull()

    /** O aviso de uma versão nova, sem haver nenhuma: "0.99.0", ou "0.99.0,http://…" para também a descarregar. */
    val update = args.after("--update")?.split(',', limit = 2)

    /** Fecha sozinha ao fim destes segundos. */
    val seconds = args.after("--seconds")?.toLongOrNull()

    /** A porta por onde os testes carregam na janela (ver TestRemote). */
    val remote = args.after("--remote")?.toIntOrNull()

    private fun Array<String>.after(name: String): String? = indexOf(name).takeIf { it >= 0 }?.let { getOrNull(it + 1) }
}

fun main(args: Array<String>) {
    // Os menus desenham-se transparentes por cima do palco dos vídeos (ver VideoSpot).
    System.setProperty("compose.interop.blending", "true")
    val options = TestOptions(if (BuildConfig.DEBUG || System.getProperty("goat.practice") != null) args else emptyArray())
    val app = ItvApp(AppFolder.dir, Configuration())
    app.onCreate()
    options.corners?.let(Corners::forTests)
    if (options.readOnly) app.container.readOnly = true
    if (options.noVideo) app.container.noVideo = true
    application { AppWindow(app, options, minimized = AutoStart.ARGUMENT in args, ::exitApplication) }
}
