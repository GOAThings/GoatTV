package cc.slokker.itv.playback

/**
 * O que se diz que está a dar, em todos os sítios onde se diz: a barra, por baixo da imagem, o mini-leitor, a notificação e o que se manda para uma TV. De uma
 * gravação, ou de um programa que já deu ([past]), é o canal e o título dela, e nunca o canal que ficou por baixo, que só volta a ter nome quando se sai dela.
 */
data class NowShown<out C : Any>(val channel: C, val title: String?, val past: Boolean) {
    companion object {
        /** O canal [live] com o [programme] do guia, a não ser que por cima dele esteja a dar o [past] com o [title]. */
        fun <C : Any> of(live: C, programme: String?, past: C?, title: String?): NowShown<C> =
            if (past == null) NowShown(live, programme, false) else NowShown(past, title?.ifBlank { null }, true)
    }
}
