package cc.slokker.itv.data

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File
import java.util.Date
import kotlin.concurrent.thread

/**
 * Como a app acabou das últimas vezes, visto pelo Android (11 ou mais novo). O [BugReport.installCrashHandler] só apanha os crashes do nosso
 * Kotlin: o descodificador que rebenta (código nativo), a app presa e a que o Android fechou por falta de memória só se sabem assim. Cada fim
 * mau vai uma vez para o diário ([Journal]); o relatório leva os últimos, com o sítio onde foi se o Android o guardou.
 */
object AppExits {
    private const val SEEN_FILE = "last_exit.txt"
    private const val MOST = 5

    /** Ao arrancar: junta ao diário os fins maus desde a última vez. */
    fun note(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        thread(name = "app-exits", isDaemon = true) {
            runCatching {
                val seen = File(context.filesDir, SEEN_FILE)
                val last = runCatching { seen.readText().trim().toLong() }.getOrDefault(0L)
                val exits = exits(context)
                exits.filter { it.timestamp > last }.asReversed().forEach { exit -> line(exit)?.let(Journal::add) }
                exits.maxOfOrNull { it.timestamp }?.let { if (it > last) seen.writeText(it.toString()) }
            }
        }
    }

    /** Para o relatório: os últimos fins maus e, dos dois mais recentes, onde foi. Vazio se não houve nenhum. */
    fun report(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ""
        return runCatching {
            val bad = exits(context).mapNotNull { exit -> line(exit)?.let { exit to it } }.take(MOST)
            bad.withIndex().joinToString("\n") { (i, it) ->
                val (exit, text) = it
                val more = listOfNotNull(exit.description?.take(200), if (i < 2) where(exit) else null)
                "${Date(exit.timestamp)} · $text" + more.joinToString("") { "\n  $it" }
            }
        }.getOrDefault("")
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exits(context: Context): List<ApplicationExitInfo> =
        context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(null, 0, 16).orEmpty()

    @RequiresApi(Build.VERSION_CODES.R)
    private fun line(exit: ApplicationExitInfo): String? =
        AppExit.describe(exit.reason, exit.status, exit.importance <= RunningAppProcessInfo.IMPORTANCE_VISIBLE, exit.pss / 1024)

    @RequiresApi(Build.VERSION_CODES.R)
    private fun where(exit: ApplicationExitInfo): String? = runCatching {
        val bytes = exit.traceInputStream?.use { it.readBytes() } ?: return null
        if (exit.reason == AppExit.CRASH_NATIVE) Tombstone.summary(bytes) else AppExit.mainThread(bytes.decodeToString())
    }.getOrNull()
}
