package cc.slokker.itv.ui.morph

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings

/** Uma das coisas entre as quais um [Picker] escolhe. [locked]: pede o PIN. */
@Immutable
internal class PickerItem(
    val key: String, val title: String, val on: Boolean = false, val locked: Boolean = false, val icon: ImageVector? = null, val tint: Color = Color.White, val value: String? = null, val act: () -> Unit,
)

/**
 * O que está num botão que diz o que está escolhido (o grupo, a lista, o dia): carregar nele abre as outras escolhas, a sair dele. [face]: o que
 * está escrito nele, da cor que se lhe der; [button]: ele próprio; [search]: sendo muitas, o que diz o campo onde se procura nelas.
 */
@Composable
internal fun Picker(
    items: () -> List<PickerItem>, face: @Composable () -> Unit, title: String = "", search: String? = null, kind: GrowKind = GrowKind.NAME, sizes: GrowSizes = SIZES,
    button: @Composable (Modifier, open: () -> Unit) -> Unit,
) {
    val morph = LocalMorph.current
    val s = LocalStrings.current
    val anchor = remember { MorphAnchor() }
    var query by remember { mutableStateOf("") }
    val menu = rememberGrowMenu(anchor, sizes, kind, face) {
        val text = query.trim()
        val shown = items().let { all -> if (text.isEmpty()) all else all.filter { it.title.contains(text, ignoreCase = true) } }
        MorphPage(
            title, null, shown.map { MorphItem(it.key, it.title, it.icon, value = it.value, mark = if (it.locked) ItvIcons.Lock else null, on = it.on, tint = it.tint, act = it.act) },
            note = s.searchNoResults.takeIf { shown.isEmpty() }, field = search?.let { PopupField(query, it) { typed -> query = typed } },
        )
    }
    // (Fechado, da próxima vez estão todos.)
    if (!menu.alive && query.isNotEmpty()) LaunchedEffect(Unit) { query = "" }
    button(Modifier.onPlaced { anchor.at = it }.focusRequester(anchor.focus)) { morph?.open(menu) }
}

/** O mesmo, com o próprio nome a fazer de botão. */
@Composable
internal fun Picker(items: () -> List<PickerItem>, modifier: Modifier, ink: Color, title: String = "", search: String? = null, sizes: GrowSizes = SIZES, face: @Composable (Color) -> Unit) =
    Picker(items, { face(Color.White) }, title, search, sizes = sizes) { place, open -> Box(place.then(modifier).clickable(role = Role.DropdownList, onClick = open)) { face(ink) } }

private val SIZES = GrowSizes(round = 26.dp, narrow = 240.dp, wide = 330.dp)
