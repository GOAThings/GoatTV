package cc.slokker.itv.ui.lists

/** O que é uma imagem de uma [ListScene]; a posição dela é a do meio, ou a do princípio dela a meia altura, conforme se diz. */
enum class SpriteKind {
    /** O mosaico do canal na posição [Sprite.index] da roda (pelo meio). */
    TILE,

    /** O nome dele, que cresce quando é o escolhido (pelo princípio): [Sprite.scale] é quanto ele o é, de 0 a 1. */
    NAME,

    /** O programa e a barra por baixo desse nome (pelo canto de cima). */
    MORE,

    /** O mesmo para uma linha de palavras: um grupo, uma lista de canais ou uma opção. */
    ROW_NAME,
    ROW_MORE,

    /** O círculo de um atalho (pelo meio), e o nome dele (pelo princípio): [Sprite.scale] é quanto ele é o escolhido, de 0 a 1. */
    SHORTCUT,
    SHORTCUT_NAME,

    /** O título dos atalhos escolhidos nas definições (pelo princípio). */
    OWN,

    /** O nome das listas de canais e a ajuda delas (pelo princípio). */
    TITLE,
    HINT,
}

/** Uma imagem já pintada, e onde fica. */
class Sprite(val kind: SpriteKind, val index: Int, val x: Float, val y: Float, val scale: Float, val alpha: Float)

/** Um retângulo redondo. */
class SceneBox(val x: Float, val y: Float, val w: Float, val h: Float, val r: Float)

/**
 * O que se pinta da lista a uma hora: só números, já por ordem, nas medidas do desenho (1280 na largura do ecrã) e da esquerda para a direita. É para
 * quem pinta com as camadas do sistema (a app da Apple); no Android desenha-o a ListFace, com os mesmos movimentos.
 */
class ListScene {
    /** Quanto se vê de tudo. */
    var alpha = 1f
        internal set
    val sprites: List<Sprite> get() = pictures
    private val pictures = mutableListOf<Sprite>()

    /** Onde está a imagem do canal; null: em todo o ecrã. */
    var picture: SceneBox? = null
        internal set

    /** Quanto se vê do que está à volta dela: a cor do canal, e o que se diz por baixo. */
    var around = 0f
        internal set

    /** Quanto se vê do que se diz, por baixo dela, do escolhido na lista. */
    var under = 0f
        internal set

    /** Quanto o guia de um canal ainda está para o lado do sítio dele, e quanto se vê. */
    var guideX = 0f
        internal set
    var guideAlpha = 0f
        internal set

    internal fun put(kind: SpriteKind, index: Int, x: Float, y: Float, alpha: Float, scale: Float = 1f) {
        if (alpha >= 0.01f) pictures += Sprite(kind, index, x, y, scale, alpha)
    }
}
