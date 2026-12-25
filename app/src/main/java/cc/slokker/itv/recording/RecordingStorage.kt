package cc.slokker.itv.recording

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File

/**
 * Onde ficam as gravações: no aparelho ou num disco USB / cartão (os volumes onde o Android dá uma pasta à app). A
 * escolha é só deste aparelho (não vai para a conta). As gravações que já estão noutro volume continuam na lista
 * enquanto ele estiver ligado; um disco que saiu faz as novas irem para o aparelho.
 */
class RecordingStorage(context: Context) {
    /** Um sítio possível. [key]: o que se guarda na escolha ("primary" = o aparelho, ou o UUID do disco). */
    class Volume(val key: String, val dir: File, val label: String?, val removable: Boolean) {
        val freeBytes: Long get() = dir.apply { mkdirs() }.usableSpace
    }

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("recording_storage", Context.MODE_PRIVATE)

    /** A pasta antiga, na memória interna: só quando não há armazenamento externo (e para o que lá ficou). */
    private val internal = File(app.filesDir, "recordings/files")

    var chosen: String?
        get() = prefs.getString(KEY, null)
        set(value) = prefs.edit().putString(KEY, value).apply()

    @Volatile private var cached: Pair<Long, List<Volume>>? = null

    /** Os sítios que se podem escolher agora (o aparelho primeiro). Pergunta-se ao Android no máximo a cada 5 s. */
    fun volumes(): List<Volume> {
        val now = android.os.SystemClock.elapsedRealtime()
        cached?.let { (at, list) -> if (now - at < CACHE_MS) return list }
        return readVolumes().also { cached = now to it }
    }

    // (O volume só se pede, e só se usa, a partir do Android 7.)
    @android.annotation.SuppressLint("NewApi")
    private fun readVolumes(): List<Volume> {
        val sm = app.getSystemService(StorageManager::class.java)
        val list = app.getExternalFilesDirs("recordings").withIndex().mapNotNull { (i, dir) ->
            if (dir == null || Environment.getExternalStorageState(dir) != Environment.MEDIA_MOUNTED) return@mapNotNull null
            val volume = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) sm?.getStorageVolume(dir) else null
            val removable = volume?.isRemovable ?: (i > 0)
            val key = if (!removable) PRIMARY else volume?.uuid ?: "volume$i"
            Volume(key, dir, volume?.takeIf { removable }?.getDescription(app), removable)
        }.distinctBy { it.key }
        return list.ifEmpty { listOf(Volume(PRIMARY, internal, null, false)) }
    }

    /** Onde se grava uma gravação nova: o escolhido, se estiver ligado; senão o aparelho. */
    fun writeDir(): File {
        val volumes = volumes()
        return (volumes.firstOrNull { it.key == chosen } ?: volumes.first()).dir
    }

    /** Todas as pastas onde pode haver gravações: a das novas primeiro. */
    fun allDirs(): List<File> = (listOf(writeDir()) + volumes().map { it.dir } + internal).distinct()

    companion object {
        const val PRIMARY = "primary"
        private const val KEY = "volume"
        private const val CACHE_MS = 5_000L
    }
}
