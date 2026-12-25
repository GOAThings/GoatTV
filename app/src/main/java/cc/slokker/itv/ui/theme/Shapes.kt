package cc.slokker.itv.ui.theme

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Os cantos da app da TV: uma só tabela, com um nome para cada coisa (a Apple TV tem a mesma: Corners) e dois conjuntos de números, os
 * redondos como os da ilha dos avisos ([Round]) e os de sempre ([Ours]). Qual deles usa cada zona diz-se em [CornerChoice], para todas as
 * apps. Quem desenha diz de que zona é, [Player] ou [Side]; uma peça que serve nas duas usa os da zona onde está ([LocalShapes]). Não há
 * outros números de cantos no código da TV, e o que for novo leva um destes nomes.
 */
object ItvShapes {
    /** O que é sempre redondo: interruptores, separadores, linhas de progresso. */
    val Capsule = RoundedCornerShape(50)

    /** Como a ilha dos avisos. O canto de dentro é o de fora menos a distância entre os dois, e nunca menos de 6 dp. */
    val Round = TvShapes(
        Panel = RoundedCornerShape(28.dp), Inset = 10.dp, Card = RoundedCornerShape(20.dp),
        // As linhas até 44 dp de altura são cápsulas.
        Row = sized { if (it.minDimension <= 44.dp.toPx()) it.minDimension / 2 else 18.dp.toPx() },
        Control = Capsule, Bar = Capsule,
        Picture = sized { (if (it.width >= 90.dp.toPx()) 14.dp else 10.dp).toPx() }, Small = RoundedCornerShape(8.dp), Cell = RoundedCornerShape(10.dp),
        Split = RoundedCornerShape(20.dp), Pip = RoundedCornerShape(16.dp), Initials = 0.29f,
        Island = RoundedCornerShape(28.dp), IslandCard = RoundedCornerShape(27.dp), IslandSmall = RoundedCornerShape(15.dp), IslandDot = RoundedCornerShape(16.5.dp),
        IslandButton = Capsule, IslandLogo = Capsule, IslandMark = Capsule,
    )

    /** Os de sempre: arredondados, mas discretos. */
    val Ours = TvShapes(
        Panel = RoundedCornerShape(12.dp), Inset = 6.dp, Card = RoundedCornerShape(10.dp), Row = RoundedCornerShape(8.dp),
        Control = RoundedCornerShape(8.dp), Bar = RoundedCornerShape(12.dp),
        Picture = RoundedCornerShape(8.dp), Small = RoundedCornerShape(4.dp), Cell = RoundedCornerShape(7.dp),
        Split = RoundedCornerShape(15.dp), Pip = RoundedCornerShape(12.dp), Initials = 1 / 7f,
        Island = RoundedCornerShape(12.dp), IslandCard = RoundedCornerShape(12.dp), IslandSmall = RoundedCornerShape(8.dp), IslandDot = RoundedCornerShape(8.dp),
        IslandButton = RoundedCornerShape(8.dp), IslandLogo = RoundedCornerShape(7.dp), IslandMark = RoundedCornerShape(7.dp),
    )

    private fun of(round: Boolean) = if (round) Round else Ours

    /** O leitor: a barra, os menus dela, os avisos e os cartões por cima da imagem, e os canais lado a lado. */
    var Player = of(CornerChoice.PLAYER_ROUND)
        private set

    /** O resto: as listas dos canais e dos grupos, o guia, a procura, as gravações, as Definições, o PIN e a entrada. */
    var Side = of(CornerChoice.REST_ROUND)
        private set

    /** Para comparar sem compilar outra vez: "round" ou "ours" (o leitor), ou os dois, "round,ours" (o leitor e o resto). */
    fun forTests(choice: String) {
        Player = of(choice.substringBefore(',') == "round")
        Side = of(if (',' in choice) choice.substringAfter(',') == "round" else CornerChoice.REST_ROUND)
    }
}

/** Um conjunto de cantos (ver [ItvShapes]). */
class TvShapes internal constructor(
    /** Painéis ao lado, o balão do "Mais", os outros menus do leitor, Definições, cartões com texto (erro, atualização, rede). */
    val Panel: RoundedCornerShape,
    /** A folga entre a borda de um balão e as linhas dele. */
    val Inset: Dp,
    /** Cartões pequenos, balões de texto e os quadrados dos ícones. */
    val Card: RoundedCornerShape,
    /** Linhas das listas (canais, grupos, programas, Definições) e dos menus. */
    val Row: RoundedCornerShape,
    /** Botões, campos de texto e etiquetas com texto. */
    val Control: RoundedCornerShape,
    /** A barra de botões do leitor, à volta deles. */
    val Bar: RoundedCornerShape,
    /** Imagens dos programas e as placas dos logótipos. */
    val Picture: RoundedCornerShape,
    /** Etiquetas pequenas e teclas. */
    val Small: RoundedCornerShape,
    /** Os programas na grelha do guia. */
    val Cell: RoundedCornerShape,
    /** Os canais lado a lado e os pequenos por cima do grande (também o vídeo por cima do guia): o recorte do vídeo segue-os à risca. */
    val Split: RoundedCornerShape,
    val Pip: RoundedCornerShape,
    /** As iniciais no lugar de um logótipo: que parte do lado dele é o canto (ver [initials]). */
    private val Initials: Float,
    /** A ilha dos avisos: com uma linha (56 dp de altura), em cartão, as pequenas (30 dp) e o ponto de onde sai (33 dp). */
    val Island: RoundedCornerShape,
    val IslandCard: RoundedCornerShape,
    val IslandSmall: RoundedCornerShape,
    val IslandDot: RoundedCornerShape,
    /** Dentro dela: os botões, a placa do logótipo e a dos símbolos. */
    val IslandButton: RoundedCornerShape,
    val IslandLogo: RoundedCornerShape,
    val IslandMark: RoundedCornerShape,
) {
    /** As iniciais no lugar de um logótipo de lado [size]. */
    fun initials(size: Dp) = RoundedCornerShape(size * Initials)
}

/** Os cantos da zona onde se está; fora do leitor ([PlayerShapes]), os do resto. */
val LocalShapes = staticCompositionLocalOf { ItvShapes.Side }

/** O que está em [content] é do leitor, com os cantos dele. */
@Composable
fun PlayerShapes(content: @Composable () -> Unit) = CompositionLocalProvider(LocalShapes provides ItvShapes.Player, content = content)

/** Um canto que depende do tamanho do que o leva; [corner] dá-o em píxeis. */
private fun sized(corner: Density.(Size) -> Float) = RoundedCornerShape(
    object : CornerSize {
        override fun toPx(shapeSize: Size, density: Density) = density.corner(shapeSize)
    },
)

/** O raio em píxeis, para o que se desenha à mão num sítio com [size]. */
fun RoundedCornerShape.radius(size: Size, density: Density): Float = topStart.toPx(size, density)
