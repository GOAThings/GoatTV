package cc.slokker.itv.recording

import android.content.Context
import android.os.Handler
import android.os.Looper
import cc.slokker.itv.ItvApp
import cc.slokker.itv.data.recording.RecordingInfo
import cc.slokker.itv.desktop.UserFolders
import java.io.File

// As gravações no Windows: as regras são as do Android (RecordingManager); aqui fica o que é do computador.

/** Chama o [RecordingManager] à hora da próxima gravação marcada, com a app aberta. */
object RecordingAlarm {
    private val main = Handler(Looper.getMainLooper())
    private var next: Runnable? = null

    @Suppress("UNUSED_PARAMETER")
    fun canBeExact(context: Context): Boolean = true

    fun arm(context: Context, at: Long?) {
        next?.let(main::removeCallbacks)
        next = null
        if (at == null) return
        val ring = object : Runnable {
            // O computador pode ter adormecido entretanto: a hora vê-se outra vez, de minuto a minuto no máximo.
            override fun run() {
                val left = at - System.currentTimeMillis()
                if (left > 0) main.postDelayed(this, left.coerceAtMost(60_000)) else (context.applicationContext as ItvApp).container.recordings.onAlarm()
            }
        }
        next = ring
        main.post(ring)
    }
}

/** No Android é o serviço que mantém a app viva a gravar; aqui ela já está aberta. */
@Suppress("UNUSED_PARAMETER")
object RecordingService {
    fun update(context: Context, recording: List<RecordingInfo>) {}
}

/** Onde ficam as gravações: em Vídeos\GoatTV, ou na pasta GoatTV de outro disco. A escolha é só deste computador. */
class RecordingStorage(context: Context) {
    class Volume(val key: String, val dir: File, val label: String?, val removable: Boolean) {
        val freeBytes: Long get() = dir.apply { mkdirs() }.usableSpace
    }

    private val prefs = context.applicationContext.getSharedPreferences("recording_storage", Context.MODE_PRIVATE)

    var chosen: String?
        get() = prefs.getString(KEY, null)
        set(value) = prefs.edit().putString(KEY, value).apply()

    private val home = File(UserFolders.videos, FOLDER)

    fun volumes(): List<Volume> {
        val own = home.absolutePath.take(3)
        val others = File.listRoots().orEmpty().filter { !it.path.equals(own, ignoreCase = true) && it.totalSpace > 0 && it.canWrite() }
        return listOf(Volume(PRIMARY, home, null, false)) + others.map { Volume(it.path, File(it, FOLDER), it.path.trimEnd('\\'), true) }
    }

    fun writeDir(): File {
        val volumes = volumes()
        return (volumes.firstOrNull { it.key == chosen } ?: volumes.first()).dir
    }

    /** Todas as pastas onde pode haver gravações: a das novas primeiro. */
    fun allDirs(): List<File> = (listOf(writeDir()) + volumes().map { it.dir }).distinct()

    companion object {
        const val PRIMARY = "primary"
        private const val KEY = "volume"
        private const val FOLDER = "GoatTV"
    }
}
