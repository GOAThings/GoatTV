package cc.slokker.itv.ui.lists

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cc.slokker.itv.data.Prefs

/** As listas de canais que esta app já tem ([Prefs.ListStyles]). */
internal object ListStyles {
    val BUILT = listOf(Prefs.ListStyles.CLASSIC, Prefs.ListStyles.ISLAND, Prefs.ListStyles.BESIDE, Prefs.ListStyles.TOP)

    /** Nos testes na TV: a lista a usar em vez da escolhida nas Definições, que ficam como estão (ver ListSwitches). */
    var forTests by mutableStateOf<String?>(null)

    /** A escolhida em [prefs]; uma que esta app não conheça (veio de outra mais nova) é a clássica. */
    fun of(prefs: Prefs): String = (forTests ?: prefs.listStyle).takeIf { it in BUILT } ?: Prefs.ListStyles.CLASSIC
}
