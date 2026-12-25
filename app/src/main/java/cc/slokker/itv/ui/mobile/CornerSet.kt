package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.slokker.itv.ui.theme.CornerChoice

/**
 * Os cantos de uma zona da app, nos telemóveis, nos tablets e nos computadores. Qual dos conjuntos cada zona usa diz-se num só
 * sítio, para todas as apps: [CornerChoice]. Quem desenha pede os da zona onde está ([LocalCorners]).
 */
internal class CornerSet(
    /** Um menu junto do botão que o abre, e as linhas dele, a [rowInset] da borda (0: de ponta a ponta). */
    val menu: RoundedCornerShape, val row: RoundedCornerShape, val rowInset: Dp,
    /** Um cartão com texto ou linhas, um aviso, e a folha que sobe do fundo. */
    val card: RoundedCornerShape, val notice: RoundedCornerShape, val sheet: RoundedCornerShape,
    /** A barra do leitor, os botões dela e os do fim. */
    val bar: RoundedCornerShape, val barButton: RoundedCornerShape, val barEnd: RoundedCornerShape,
    /** Os botões com nome, os só com o ícone, e as etiquetas onde se carrega. */
    val button: RoundedCornerShape, val pill: RoundedCornerShape, val chip: RoundedCornerShape,
    /** As imagens dos canais numa fila, e as placas dos logótipos. */
    val picture: RoundedCornerShape, val plate: RoundedCornerShape, val smallPlate: RoundedCornerShape,
    /** Os canais lado a lado, o mini-leitor no canto, e o do telemóvel, em baixo, com a imagem dele. */
    val tile: Dp, val mini: Dp, val miniBar: RoundedCornerShape, val miniPicture: RoundedCornerShape,
) {
    companion object {
        private val HALF = RoundedCornerShape(50)

        /** Como a ilha dos avisos. O canto de dentro é o de fora menos a distância entre os dois. */
        val Round = CornerSet(
            menu = RoundedCornerShape(22.dp), row = RoundedCornerShape(16.dp), rowInset = 6.dp,
            card = RoundedCornerShape(28.dp), notice = RoundedCornerShape(28.dp), sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            bar = HALF, barButton = HALF, barEnd = HALF,
            button = HALF, pill = HALF, chip = HALF,
            picture = RoundedCornerShape(18.dp), plate = RoundedCornerShape(22.dp), smallPlate = RoundedCornerShape(16.dp),
            tile = 20.dp, mini = 20.dp, miniBar = RoundedCornerShape(22.dp), miniPicture = RoundedCornerShape(14.dp),
        )

        /** Os de sempre. */
        val Ours = CornerSet(
            menu = RoundedCornerShape(14.dp), row = RoundedCornerShape(0.dp), rowInset = 0.dp,
            card = RoundedCornerShape(16.dp), notice = RoundedCornerShape(18.dp), sheet = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            bar = RoundedCornerShape(17.dp), barButton = RoundedCornerShape(12.dp), barEnd = RoundedCornerShape(9.dp),
            button = RoundedCornerShape(13.dp), pill = RoundedCornerShape(12.dp), chip = RoundedCornerShape(9.dp),
            picture = RoundedCornerShape(13.dp), plate = RoundedCornerShape(18.dp), smallPlate = RoundedCornerShape(12.dp),
            tile = 12.dp, mini = 14.dp, miniBar = RoundedCornerShape(16.dp), miniPicture = RoundedCornerShape(10.dp),
        )

        fun of(round: Boolean) = if (round) Round else Ours
    }
}

/** Os cantos de cada zona. (São var só para os testes os compararem sem se compilar outra vez.) */
internal object Corners {
    var player = CornerSet.of(CornerChoice.PLAYER_ROUND)
    var rest = CornerSet.of(CornerChoice.REST_ROUND)

    /** "round", "ours", ou os dois, "round,ours": o leitor e o resto. */
    fun forTests(choice: String) {
        val (player, rest) = choice.split(',').let { it.first() to it.last() }
        this.player = CornerSet.of(player == "round")
        this.rest = CornerSet.of(if (',' in choice) rest == "round" else CornerChoice.REST_ROUND)
    }
}

/** Os cantos da zona onde se está; fora do leitor ([PlayerCorners]), os do resto. */
internal val LocalCorners = staticCompositionLocalOf { Corners.rest }

/** O que está em [content] é do leitor, com os cantos dele. */
@Composable
internal fun PlayerCorners(content: @Composable () -> Unit) = CompositionLocalProvider(LocalCorners provides Corners.player, content = content)
