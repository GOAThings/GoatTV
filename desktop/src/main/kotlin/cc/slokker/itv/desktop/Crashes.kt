package cc.slokker.itv.desktop

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Se a app se fechou sozinha da última vez: pergunta-se, ao abrir, se se envia um relatório (como na Apple TV). */
internal object Crashes {
    /** O mesmo ficheiro do BugReport, e o que o Java deixa quando é a parte nativa que rebenta (-XX:ErrorFile, ver pack.sh). */
    private const val LAST = "last_crash.txt"
    private const val NATIVE = "native_crash.txt"
    private const val SEEN = "crash_seen"

    var ask by mutableStateOf(false)
        private set

    fun find(context: Context) {
        val last = File(context.filesDir, LAST)
        val native = File(context.filesDir, NATIVE)
        if (native.exists()) runCatching {
            last.writeText(native.readText().take(15_000))
            native.delete()
        }
        val store = context.getSharedPreferences("window", Context.MODE_PRIVATE)
        val at = last.lastModified()
        if (at == 0L || at <= store.getLong(SEEN, 0L)) return
        store.edit().putLong(SEEN, at).apply()
        ask = true
    }

    fun done() {
        ask = false
    }
}
