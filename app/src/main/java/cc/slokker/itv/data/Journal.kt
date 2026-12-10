package cc.slokker.itv.data

import android.content.Context
import android.util.Log
import cc.slokker.itv.playback.PlaybackJournal
import java.io.File
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * O diário do player neste aparelho ([PlaybackJournal]): num ficheiro, para sobreviver ao fecho da app, e no relatório.
 * Escreve-se de qualquer thread (o player, o GoatCore); o ficheiro grava-se numa thread à parte.
 */
object Journal {
    private const val FILE = "playback_journal.txt"
    private const val TAG = "Journal"

    private var file: File? = null
    private var journal = PlaybackJournal()
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "journal").apply { isDaemon = true } }

    /** Lê o que ficou da última vez (ItvApp). */
    fun init(context: Context) {
        val f = File(context.filesDir, FILE)
        val text = runCatching { f.takeIf { it.exists() }?.readText() }.getOrNull()
        synchronized(this) {
            file = f
            journal = PlaybackJournal.decode(text, System.currentTimeMillis())
        }
    }

    /** Junta [text] (sem URLs nem credenciais: nomes de canais e listas, erros, formatos). */
    fun add(text: String) {
        Log.i(TAG, text)
        val encoded = synchronized(this) {
            val now = System.currentTimeMillis()
            if (!journal.add(now, text)) return
            journal.encode(now)
        }
        val f = file ?: return
        writer.execute { runCatching { f.writeText(encoded) } }
    }

    /** As últimas linhas para o relatório, na hora local. */
    fun report(): String = synchronized(this) {
        val now = System.currentTimeMillis()
        journal.report(now, TimeZone.getDefault().getOffset(now).toLong())
    }

    /** Todas as linhas para ler no ecrã (Definições → Conta): a hora local e o texto, da mais recente para a mais antiga. */
    fun entries(): List<Pair<String, String>> = synchronized(this) {
        val now = System.currentTimeMillis()
        journal.report(now, TimeZone.getDefault().getOffset(now).toLong(), maxLines = PlaybackJournal.MAX)
    }.lines().filter { it.isNotBlank() }.map { it.substringBefore("  ") to it.substringAfter("  ") }.asReversed()
}
