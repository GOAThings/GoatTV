package cc.slokker.itv.ui.lists

/** O que é uma imagem de uma [ListScene]; a posição dela é a do meio, ou a do princípio dela a meia altura, conforme se diz. */
enum class SpriteKind {
    /** O mosaico do canal na posição [Sprite.index] da roda (pelo meio). */
    TILE,

    /** As palavras de um canal: na gota da ilha ao lado, ou na linha da ilha (pelo princípio). [Sprite.index]: a posição da roda. */
    WORDS,

    /** As do canal que se deixou no último passo. */
    LEFT_WORDS,

    /** O nome que cresce quando é o escolhido (pelo princípio): [Sprite.scale] é quanto ele o é, de 0 a 1. */
    NAME,

    /** O programa e a barra por baixo desse nome (pelo canto de cima). */
    MORE,

    /** Uma linha de palavras: um grupo, uma lista de canais ou uma opção (pelo princípio), e o nome e o resto dela quando o nome cresce. */
    ROW,
    ROW_NAME,
    ROW_MORE,

    /** O ícone de um grupo, no lugar do mosaico (pelo meio). */
    ROW_TILE,

    /** O ponto do canal que está a dar (pelo meio). */
    DOT,

    /** Um botão redondo (pelo meio): a fila vezes 100 mais o lugar; [Sprite.scale] maior do que 1: o escolhido. E o nome dele. */
    BUTTON,
    CAPTION,
    CAPTION_MIDDLE,

    /** O nome das listas de canais e a ajuda delas (pelo princípio). */
    TITLE,
    HINT,
}

/** Uma imagem já pintada, e onde fica. [clip]: 0 inteira; senão só o que está dentro de [ListScene.clips] n.º [clip] - 1. */
class Sprite(val kind: SpriteKind, val index: Int, val x: Float, val y: Float, val scale: Float, val alpha: Float, val clip: Int)

/** Um retângulo redondo. */
class SceneBox(val x: Float, val y: Float, val w: Float, val h: Float, val r: Float)

/**
 * O que se pinta de uma das listas novas a uma hora: só números, já por ordem, nas medidas do desenho (1280 na largura do ecrã) e da esquerda para a
 * direita. É para quem pinta com as camadas do sistema (a app da Apple); no Android desenham-no as classes de cada lista, com os mesmos movimentos.
 */
class ListScene {
    /** Quanto se vê de tudo, e quanto escurece o ecrã do lado (ou do cimo). */
    var alpha = 1f
        internal set
    var shade = 0f
        internal set

    /** As formas pretas, com um fio claro e uma sombra: a cápsula e a gota, ou a ilha e o guia. A segunda só faz sombra a partir de [joinedAt]. */
    val boxes: List<SceneBox> get() = forms
    internal val forms = mutableListOf<SceneBox>()
    var joinedAt = 0f
        internal set

    /** As duas têm a mesma altura e fazem uma sombra só, a das duas juntas. */
    var folded = false
        internal set

    /**
     * Os cantos macios entre as duas: o meio do círculo de cima (o de baixo é ele virado ao contrário), o raio, o arco em graus (onde começa e quanto anda) e a
     * altura do meio das formas. Vazio: não se tocam.
     */
    var corner: List<Float> = emptyList()
        internal set

    /** A placa clara por baixo do escolhido, e quanto se vê. */
    var plate: SceneBox? = null
        internal set
    var plateAlpha = 0f
        internal set

    /** As pontas da cápsula, que apagam os logótipos: a largura toda dela, e quanto se veem. */
    var capAlpha = 0f
        internal set

    val clips: List<SceneBox> get() = holes
    private val holes = mutableListOf<SceneBox>()
    val sprites: List<Sprite> get() = pictures
    private val pictures = mutableListOf<Sprite>()

    /** Onde está a imagem do canal (quando dá lugar à lista); null: onde sempre esteve. */
    var picture: SceneBox? = null
        internal set

    /** O sítio do guia que já está aberto, e quanto se vê dele; null: fechado. */
    var guide: SceneBox? = null
        internal set
    var guideAlpha = 0f
        internal set

    internal fun put(kind: SpriteKind, index: Int, x: Float, y: Float, alpha: Float, scale: Float = 1f, clip: Int = 0) {
        if (alpha >= 0.01f) pictures += Sprite(kind, index, x, y, scale, alpha, clip)
    }

    /** Uma zona de recorte nova; devolve o número dela. */
    internal fun clip(x: Float, y: Float, w: Float, h: Float): Int {
        holes += SceneBox(x, y, w, h, 0f)
        return holes.size
    }
}

/** Medidas que quem faz as imagens das listas precisa de saber. */
object ListSizes {
    /** Um mosaico de cada lista: a largura, a altura, os cantos, e o maior tamanho a que chega. */
    fun tile(style: String): List<Float> = when (style) {
        ListDriver.BESIDE -> listOf(Beside.TILE_WIDTH, Beside.TILE_HEIGHT, Beside.TILE_RADIUS, Beside.LARGE)
        ListDriver.TOP -> listOf(TopList.TILE_WIDTH, TopList.TILE_HEIGHT, TopList.TILE_RADIUS, 1f)
        else -> listOf(SideIsland.TILE_WIDTH, SideIsland.TILE_HEIGHT, SideIsland.TILE_RADIUS, SideIsland.LARGE)
    }

    /** O nome que cresce quando é o escolhido: o tamanho dos outros, e a largura que há para ele com e sem o mosaico ao lado. */
    const val SMALL_NAME = Beside.SMALL
    const val NAME_WIDTH = Beside.NAME_WIDTH
    const val ROW_NAME_WIDTH = Beside.NAME_WIDTH + Beside.NAME_LEFT - Beside.TILE_LEFT

    /** A largura das palavras: na gota (a maior), na cápsula dos grupos, e na linha da ilha (com a margem do fim). */
    const val DROP_WORDS = 560f
    const val ROW_WIDTH = SideIsland.GROUPS - 64f
    const val LINE_WIDTH = TopList.WIDTH - TopList.ROW_LEFT - TopList.TILE_WIDTH - TopList.ROW_GAP
    const val LINE_END = TopList.ROW_RIGHT
}
