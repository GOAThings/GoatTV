package cc.slokker.itv.ui.loading

import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Entre a abertura "TV antiga" e o player que arranca por baixo: o player diz quando o canal tem imagem, e a abertura
 * segura o som dele até a imagem aparecer (senão ouvia-se por baixo da chuva). Uma vez por arranque da app.
 */
object OpeningGate {
    /** O canal por baixo já dá (ou o player já mostra um erro). */
    val picture = MutableStateFlow(false)

    /** Por cima do player pede-se o PIN: não há canal para onde abrir. */
    val pin = MutableStateFlow(false)

    /** O volume do som do canal (0–1); 1 sem abertura. */
    @Volatile var gain = 1f
        private set

    /** A chuva ainda tapa o canal: uma saída de som direta (Dolby, DTS), que não se pode calar, espera. */
    val holding: Boolean get() = gain == 0f

    private val followers = ArrayList<() -> Unit>()

    @Volatile private var sound: OpeningSound? = null

    fun begin() {
        gain = 0f
    }

    fun playing(s: OpeningSound?) {
        sound = s
    }

    /** Na thread principal. A 1 a abertura acabou: ninguém fica preso aqui. */
    fun set(value: Float) {
        if (value == gain) return
        gain = value
        followers.toList().forEach { it() }
        if (value >= 1f) followers.clear()
    }

    /** Chama [changed] (na thread principal) sempre que [gain] muda, até ao fim da abertura. */
    fun follow(changed: () -> Unit) {
        if (gain < 1f) followers += changed
    }

    /** O som da abertura sai já (50 ms) e larga a saída: uma saída direta vai abrir. Não chamar na thread principal. */
    fun releaseSound() {
        val s = sound ?: return
        s.stop()
        s.finished.await(300, TimeUnit.MILLISECONDS)
    }

    internal fun latch() = CountDownLatch(1)
}
