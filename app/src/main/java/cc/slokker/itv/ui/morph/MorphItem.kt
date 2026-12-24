package cc.slokker.itv.ui.morph

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/** O que acontece ao menu depois de se carregar numa linha dele. */
internal enum class After {
    /** Fecha-se logo. */
    CLOSE,

    /** Fecha-se primeiro e só depois faz o que tem a fazer: o que abre sai do mesmo botão, ou está por baixo dele. */
    THEN,

    /** Vê-se o visto a passar para ela, e só depois se fecha. */
    SHOW,

    /** Fica aberto. */
    STAY,
}

/**
 * Uma linha de um menu do leitor, ou uma das escolhas dele: o que diz e o que faz. É a mesma com o rato, o dedo, o teclado ou o comando, e
 * tanto se põe num menu que cresce ([GrowMenu]) como na barra ([BarMenu]).
 */
@Immutable
internal class MorphItem(
    /** A mesma linha tem sempre a mesma chave, mesmo que mude o que diz. */
    val key: String,
    val title: String,
    val icon: ImageVector? = null,
    /** O que está escolhido, do outro lado da linha, ou um sinal. */
    val value: String? = null,
    val mark: ImageVector? = null,
    /** É a de agora: tem o visto. */
    val on: Boolean = false,
    val tint: Color = Color.White,
    /** A página que se abre no lugar desta (ver [MorphPage]). */
    val into: String? = null,
    val after: After = After.CLOSE,
    act: () -> Unit = {},
) {
    /** (Só se chama ao carregar: não muda o que se vê.) */
    var act: () -> Unit = act
        private set

    /** Vê-se o mesmo que [other]: fica esta, com o que a outra faz. */
    fun becomes(other: MorphItem): Boolean {
        val same = key == other.key && title == other.title && icon == other.icon && value == other.value && mark == other.mark && on == other.on && tint == other.tint &&
            into == other.into && after == other.after
        if (same) act = other.act
        return same
    }
}

/**
 * Uma página de um menu: o título e as linhas, da mais perto do botão para a mais longe. [note]: o que dizer quando não há nenhuma; [start]: a
 * linha onde se começa; [field]: em vez do título, onde se escreve para procurar nas linhas.
 */
@Immutable
internal class MorphPage(val title: String, val icon: ImageVector?, val items: List<MorphItem>, val note: String? = null, val start: Int = 0, val field: PopupField? = null) {
    /** Vê-se o mesmo que na [other]: fica esta, com o que as linhas da outra fazem. */
    fun becomes(other: MorphPage): Boolean = title == other.title && icon == other.icon && note == other.note && start == other.start && field === other.field &&
        items.size == other.items.size && items.indices.all { items[it].becomes(other.items[it]) }
}

/** Uma página só é outra quando se vê alguma coisa diferente nela, e as linhas também: abrir um menu que já esperava não volta a escrever o que está nele. */
@Composable
internal fun MorphPage.kept(): MorphPage {
    val last = remember { arrayOfNulls<MorphPage>(1) }
    val old = last[0] ?: return also { last[0] = it }
    if (old.becomes(this)) return old
    return MorphPage(title, icon, items.map { row -> old.items.firstOrNull { it.key == row.key && it.becomes(row) } ?: row }, note, start, field).also { last[0] = it }
}
