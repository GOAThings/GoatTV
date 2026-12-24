package cc.slokker.itv.desktop

import java.util.concurrent.TimeUnit

/**
 * Abrir a app, minimizada, quando se entra no Windows: as gravações marcadas e os lembretes só funcionam com ela aberta. Só na
 * app instalada (ou na pasta pronta a correr): a dos testes não tem um programa para o Windows abrir.
 */
internal object AutoStart {
    private const val KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Run"""
    private const val NAME = "GoatTV"

    /** O que o Windows passa à app ao abri-la assim (ver StartOptions). */
    const val ARGUMENT = "--minimized"

    private val program: String? = System.getProperty("jpackage.app-path")
    val available: Boolean get() = program != null

    var on: Boolean = available && reg("query", KEY, "/v", NAME) == 0
        private set

    fun set(next: Boolean) {
        val app = program ?: return
        // As aspas têm de chegar ao registo (a pasta pode ter espaços no nome): sem a barra, o reg ficava com elas.
        val done = if (next) reg("add", KEY, "/v", NAME, "/t", "REG_SZ", "/d", "\\\"$app\\\" $ARGUMENT", "/f") else reg("delete", KEY, "/v", NAME, "/f")
        if (done == 0) on = next
    }

    private fun reg(vararg what: String): Int = runCatching {
        val p = ProcessBuilder("reg", *what).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        if (p.waitFor(5, TimeUnit.SECONDS)) p.exitValue() else -1
    }.getOrDefault(-1)
}
