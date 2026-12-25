package cc.slokker.itv.desktop

import java.io.File

/** A pasta da app neste computador, com tudo o que ela guarda (-Dgoat.data para os testes). */
object AppFolder {
    val dir: File = File(System.getProperty("goat.data") ?: "${System.getenv("LOCALAPPDATA")}/GoatTV").also { it.mkdirs() }
}
