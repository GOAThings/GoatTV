package cc.slokker.itv.ui.lists

/**
 * O que qualquer das listas novas sabe fazer: quem trata das teclas e dos canais não precisa de saber qual é. Uma medida que uma delas não usa (a
 * largura das palavras, [footRows]) não lhe faz nada. As horas são em segundos, e as medidas as do desenho, num ecrã com 1280 de largura.
 */
interface ListMotion {
    /** A altura do ecrã (menos de 720 com a interface em grande). */
    var screen: Float

    /** Quantos canais tem a lista. */
    var count: Int

    /** Quantas filas de botões há ao pé dos grupos. */
    var footRows: Int

    /** Animações desligadas no aparelho: nada se mexe, só aparece e desaparece. */
    var still: Boolean

    /** Abre no canal da posição [at] (ver [ListWheel]); [words]: a largura das palavras dele. */
    fun open(at: Int, words: Float, now: Double)

    /** Fecha para onde saiu. */
    fun close(now: Double)

    /** Um canal para cima ou para baixo; [run]: com a tecla carregada. */
    fun step(to: Int, words: Float, now: Double, run: Boolean)

    /** Os canais da lista são outros. */
    fun jump(at: Int, now: Double)

    /** As palavras do canal escolhido mudaram. */
    fun fit(words: Float, now: Double)

    /** Dos canais para os grupos ([on]), ou de volta ao canal da posição [at]. */
    fun groups(on: Boolean, at: Int, words: Float, now: Double)

    /** As linhas de palavras são outras (das listas de canais para as opções de uma, por exemplo). */
    fun renew(now: Double)

    /** O grupo escolhido, de [count]. */
    fun group(index: Int, count: Int, now: Double, jump: Boolean)

    /** O guia do canal, ao lado. */
    fun guide(on: Boolean, now: Double)

    /** As listas de favoritos do canal escolhido, dentro da forma dele; null: esta lista não tem uma. */
    val ask: ListAsk? get() = null

    /** OK num canal. */
    fun choose(now: Double)

    /** A forma já é de quem a recebeu: daqui não se desenha mais nada. */
    fun gone()

    /** O que acontece a uma hora marcada; em cada frame, antes de se desenhar. */
    fun tick(now: Double) {}

    /** Nada se mexe: não é preciso voltar a desenhar. */
    fun rests(now: Double): Boolean
}
