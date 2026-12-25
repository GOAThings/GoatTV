package cc.slokker.itv.ui.theme

/**
 * Que cantos tem cada zona da app, em todos os aparelhos (TVs, telemóveis, tablets e computadores): os redondos, como os da ilha
 * dos avisos, ou os de sempre. Mudar aqui uma linha muda essa zona em todas as apps, para um lado ou para o outro. Os números
 * de cada conjunto estão na tabela de cada app: ItvShapes (Android TV), CornerSet (telemóveis, tablets e Windows) e Corners (Apple).
 */
object CornerChoice {
    /** O leitor: a barra e os menus dela, os avisos e os cartões por cima da imagem, e os canais lado a lado. */
    const val PLAYER_ROUND = true

    /** O resto: a lista dos canais e os grupos, o guia, a procura e as Definições. */
    const val REST_ROUND = false
}
