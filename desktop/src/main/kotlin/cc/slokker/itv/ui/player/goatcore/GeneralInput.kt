@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaSource
import cc.slokker.itv.desktop.player.GoatNative
import java.lang.reflect.Proxy

/**
 * O mesmo canal pelo caminho geral: os contentores que o núcleo partilhado não lê (Matroska, AVI, MP4 inteiro…), abertos no
 * Windows pelo leitor do FFmpeg. [startMs]: onde começar; [onStart] recebe onde se começou de facto.
 */
class GeneralInput(val context: Context, val startMs: Long = 0L, val onStart: (Long) -> Unit = {}, val source: () -> MediaSource)

/** O que abrir por esse caminho. No Android é uma fonte do Media3; aqui só interessam o endereço e a ligação. */
internal class GeneralSource(val url: String, val connection: DataSource.Factory) : MediaSource by NOTHING

/** O leitor do Media3 não se usa: ninguém lhe chama nada. */
private val NOTHING = Proxy.newProxyInstance(MediaSource::class.java.classLoader, arrayOf(MediaSource::class.java)) { _, method, _ -> throw UnsupportedOperationException(method.name) } as MediaSource

/**
 * O stream como um ficheiro, para o leitor do FFmpeg: lê seguido e, se o servidor disser o tamanho, salta (abre outra vez
 * nesse ponto). O que correr mal fica em [failure], que o FFmpeg só sabe dizer que falhou.
 */
internal class StreamFile(private val from: GeneralSource, private val alive: () -> Boolean, private val counted: (Int) -> Unit) : GoatNative.Source {
    @Volatile private var source: DataSource? = null
    private var position = 0L

    /** O tamanho, ou −1 num direto. */
    var length = -1L
        private set
    @Volatile var failure: Exception? = null
        private set

    fun open(at: Long) {
        close()
        val next = from.connection.createDataSource()
        source = next
        val left = next.open(DataSpec.Builder().setUri(from.url).setPosition(at).build())
        if (at == 0L && left != C.LENGTH_UNSET.toLong()) length = left
        position = at
    }

    override fun read(buffer: ByteArray, size: Int): Int = guarded {
        val n = source?.read(buffer, 0, size) ?: return -1
        if (n == C.RESULT_END_OF_INPUT) return 0
        position += n
        counted(n)
        n
    } ?: -1

    override fun seek(position: Long): Long = guarded {
        when {
            position < 0 -> length
            position == this.position -> position
            length < 0 -> -1L
            else -> position.also(::open)
        }
    } ?: -1L

    private inline fun <T : Any> guarded(what: () -> T): T? {
        if (!alive()) return null
        return try {
            what()
        } catch (e: Exception) {
            if (failure == null) failure = e
            null
        }
    }

    /** De outra thread: corta a ligação, para a leitura que está à espera acabar. */
    fun cancel() = close()

    fun close() {
        runCatching { source?.close() }
        source = null
    }
}

/** As legendas em texto de um contentor (SubRip, ASS, as dos MP4 e WebVTT), sem os efeitos: só as palavras. */
internal object PlainText {
    fun reads(codec: String): Boolean = codec in setOf("subrip", "text", "ass", "ssa", "mov_text", "webvtt")

    fun of(codec: String, data: ByteArray): String {
        val raw = when (codec) {
            // Dois bytes com o tamanho e o texto; o que vier depois é o estilo.
            "mov_text" -> if (data.size < 2) "" else data.decodeToString(2, (2 + ((data[0].toInt() and 255) shl 8 or (data[1].toInt() and 255))).coerceAtMost(data.size))
            // "ordem,camada,estilo,nome,margens (3),efeito,texto".
            "ass", "ssa" -> data.decodeToString().split(',', limit = 9).last().replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
            else -> data.decodeToString()
        }
        return raw.replace(MARKS, "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim()
    }

    private val MARKS = Regex("<[^>]*>|\\{[^}]*\\}")
}
