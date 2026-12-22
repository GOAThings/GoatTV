package cc.slokker.itv.ui.loading

import android.annotation.SuppressLint
import android.graphics.SurfaceTexture
import android.view.Surface

/**
 * O canal a mexer-se dentro da abertura: enquanto ela tapa o ecrã, o descodificador do canal desenha aqui ([surface]) em
 * vez de no ecrã, e quem desenha a abertura mostra-o na camada dela, cada imagem na hora que o leitor lhe marcou. Uma
 * fotografia do canal ficava parada enquanto a abertura abria, e no fim via-se ele saltar para a frente.
 *
 * No fim ([land]) o descodificador passa para o ecrã (MediaCodec.setOutputSurface). O leitor manda cada imagem 50 ms antes
 * da hora: a abertura ainda tem as anteriores para mostrar enquanto a primeira do ecrã ([landedAt]) não chega.
 *
 * O leitor chama [take], [leave] e [landed] na thread do vídeo; o resto é da abertura.
 */
@SuppressLint("NewApi") // Só com introHasSurface (Android 8).
class OpeningMirror {
    /** Sem contexto de GL: liga-se ao de quem desenha, e pode viver mais do que ele (até o descodificador a largar). */
    internal val texture = SurfaceTexture(false).apply { setDefaultBufferSize(1920, 1080) }
    val surface = Surface(texture)

    /** O descodificador está a desenhar aqui. */
    @Volatile var held = false
        private set

    /** É para o descodificador passar ao ecrã, já na próxima imagem. */
    @Volatile var landing = false
        private set

    /** A hora (nanoTime) da primeira imagem que foi para o ecrã; 0 se ainda nenhuma. */
    @Volatile var landedAt = 0L
        private set

    /** Quando (nanoTime) a abertura saiu da frente do canal; 0 se ainda lá está. */
    @Volatile var shownAt = 0L
        private set

    private var closed = false
    private var released = false

    /** O descodificador vai desenhar aqui; false se a abertura já está a acabar (vai para o ecrã). */
    @Synchronized
    fun take(): Boolean {
        if (landing || closed) return false
        held = true
        return true
    }

    /** O descodificador já não desenha aqui (passou para o ecrã, ou fechou). */
    @Synchronized
    fun leave() {
        held = false
        if (closed) release()
    }

    /** Uma imagem foi para o ecrã, para se ver às [atNs]. */
    fun landed(atNs: Long) {
        if (landedAt == 0L) landedAt = atNs
    }

    /** A abertura já saiu da frente. */
    internal fun shown(nanos: Long) {
        shownAt = nanos
    }

    fun land() {
        landing = true
    }

    /** A abertura acabou. A superfície só se larga quando o descodificador já não a usar, senão ele falhava. */
    @Synchronized
    fun close() {
        landing = true
        closed = true
        if (!held) release()
    }

    private fun release() {
        if (released) return
        released = true
        surface.release()
        texture.release()
    }
}
