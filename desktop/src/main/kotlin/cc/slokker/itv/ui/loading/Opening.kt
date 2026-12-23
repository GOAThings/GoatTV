package cc.slokker.itv.ui.loading

/** As aberturas são da TV; daqui o leitor só quer saber que nenhuma está a segurar o som. */
object OpeningGate {
    const val gain = 1f

    @Suppress("UNUSED_PARAMETER")
    fun follow(changed: () -> Unit) {}
}

/** O logo das aberturas só se desenha na TV; no carregamento daqui aparece o de sempre (ver GoatLoading). */
@Suppress("UNUSED_PARAMETER")
internal class OpeningArt private constructor() {
    companion object {
        fun of(resources: android.content.res.Resources) = OpeningArt()
    }
}

@Suppress("UNUSED_PARAMETER")
internal class OpeningPainter(art: OpeningArt) {
    fun draw(canvas: Any, width: Float, height: Float, frame: Any, sweepAlpha: Float = 1f) {}
}
