package cc.slokker.itv.desktop

import cc.slokker.itv.desktop.player.GoatNative
import java.io.File

/** As pastas do utilizador no Windows, onde ele procura as imagens e as gravações. */
object UserFolders {
    /** Nos testes (goat.data) nada sai da pasta de teste. */
    private val test: File? = System.getProperty("goat.data")?.let(::File)
    val pictures: File get() = folder("Pictures")
    val videos: File get() = folder("Videos")

    /** O Windows pode tê-las no OneDrive ou noutro disco: pergunta-se-lhe. */
    private fun folder(name: String): File = test?.let { File(it, name) } ?: GoatNative.knownFolder(name)?.let(::File) ?: File(System.getProperty("user.home"), name)
}
