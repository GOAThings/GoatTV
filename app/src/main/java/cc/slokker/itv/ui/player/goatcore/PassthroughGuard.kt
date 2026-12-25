package cc.slokker.itv.ui.player.goatcore

import android.util.Log
import java.io.File

/**
 * Lembra-se das codificações em bruto (passthrough) que a saída de som deste aparelho não aguentou, para não voltar a
 * tentar. Na SHIELD, abrir a saída direta de E-AC-3 de um canal Dolby Atmos pendurou o serviço de som do sistema: o
 * Android matou-o, a app voltou a abrir o canal, e ficou assim até reiniciar a box.
 *
 * Antes de abrir uma saída direta fica uma marca no disco; só sai quando o som já está a ser escrito. Se a app morrer
 * ou a saída falhar pelo meio, a marca fica e essa codificação passa a ser descodificada na app (PCM). Uma versão
 * nova da app volta a tentar.
 */
internal object PassthroughGuard {
    private const val TAG = "GoatCore"

    @Volatile private var dir: File? = null
    // (O newKeySet só existe a partir do Android 7: num mais antigo a app nem abria.)
    private val blocked: MutableSet<Int> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

    /** No arranque da app: [filesDir] da app e a versão (uma versão nova esquece o que falhou). */
    fun init(filesDir: File, versionCode: Long) {
        val d = File(filesDir, "passthrough")
        runCatching {
            d.mkdirs()
            val stamp = File(d, "version")
            if (stamp.takeIf { it.exists() }?.readText()?.trim() != versionCode.toString()) {
                d.listFiles()?.forEach { it.delete() }
                stamp.writeText(versionCode.toString())
            }
            d.listFiles()?.forEach { f -> f.name.removePrefix("enc-").toIntOrNull()?.let { blocked += it } }
        }
        dir = d
        if (blocked.isNotEmpty()) Log.w(TAG, "passthrough off for encodings $blocked (failed before)")
    }

    /** Pode-se mandar [encoding] em bruto? */
    fun allowed(encoding: Int): Boolean = encoding !in blocked

    /** Vai-se abrir a saída direta: se a app não chegar a [opened], fica bloqueada. */
    fun opening(encoding: Int) {
        runCatching { dir?.let { File(it, "enc-$encoding").writeText("pending") } }
    }

    /** A saída direta abriu e o som está a ser escrito. */
    fun opened(encoding: Int) {
        if (encoding in blocked) return
        runCatching { dir?.let { File(it, "enc-$encoding").delete() } }
    }

    /** A saída direta falhou: daqui em diante esta codificação é descodificada na app. */
    fun failed(encoding: Int, why: String) {
        Log.w(TAG, "passthrough of encoding $encoding failed ($why): decoding it here from now on")
        blocked += encoding
        runCatching { dir?.let { File(it, "enc-$encoding").writeText("failed: $why") } }
    }
}
