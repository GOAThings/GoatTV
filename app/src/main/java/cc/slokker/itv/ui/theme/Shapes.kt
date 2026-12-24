package cc.slokker.itv.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Os cantos da app da TV: uma só tabela, com um nome para cada coisa (a Apple TV tem a mesma: Corners). Mudar aqui muda a app toda; não há
 * outros números de cantos no código da TV, e o que for novo leva um destes nomes.
 */
object ItvShapes {
    /** Painéis laterais, o guia de um canal, o balão do "Mais", Definições, cartões com texto (erro, atualização, rede). */
    val Panel = RoundedCornerShape(12.dp)

    /** Cartões pequenos, balões de texto e os quadrados dos ícones. */
    val Card = RoundedCornerShape(10.dp)

    /** Linhas das listas (canais, grupos, programas, Definições). */
    val Row = RoundedCornerShape(8.dp)

    /** Botões, campos de texto e etiquetas com texto. */
    val Control = RoundedCornerShape(8.dp)

    /** As barras de botões do leitor, à volta deles. */
    val Bar = RoundedCornerShape(12.dp)

    /** Imagens dos programas e as placas dos logótipos. */
    val Picture = RoundedCornerShape(8.dp)

    /** Etiquetas pequenas e teclas. */
    val Small = RoundedCornerShape(4.dp)

    /** Os programas na grelha do guia. */
    val Cell = RoundedCornerShape(7.dp)

    /** Os canais lado a lado e os pequenos por cima do grande (também o vídeo por cima do guia): o recorte do vídeo segue-os à risca. */
    val Split = RoundedCornerShape(15.dp)
    val Pip = RoundedCornerShape(12.dp)

    /**
     * A ilha dos avisos: com uma linha (56 dp de altura), em cartão, as pequenas (30 dp) e o ponto de onde sai (33 dp); e, dentro dela, os
     * botões, a placa do logótipo e a dos símbolos. (Com os cantos dos painéis de hoje: 12, 12, 8, 8, 8, 7 e 7.)
     */
    val Island = RoundedCornerShape(28.dp)
    val IslandCard = RoundedCornerShape(27.dp)
    val IslandSmall = RoundedCornerShape(15.dp)
    val IslandDot = RoundedCornerShape(16.5.dp)
    val IslandButton = RoundedCornerShape(50)
    val IslandLogo = RoundedCornerShape(50)
    val IslandMark = RoundedCornerShape(50)

    /** O que é sempre redondo: interruptores, separadores, linhas de progresso. */
    val Capsule = RoundedCornerShape(50)

    /** As iniciais no lugar de um logótipo de lado [size]. */
    fun initials(size: Dp) = RoundedCornerShape(size / 7)
}

/** O raio em píxeis, para o que se desenha à mão num sítio com [size]. */
fun RoundedCornerShape.radius(size: Size, density: Density): Float = topStart.toPx(size, density)
