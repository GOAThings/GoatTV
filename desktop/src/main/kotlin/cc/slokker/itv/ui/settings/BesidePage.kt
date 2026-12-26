package cc.slokker.itv.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.i18n.Strings

/*
 * O tema "ao lado da imagem" é da TV (ver o ficheiro com o mesmo nome na app do Android). As Definições são as mesmas nos dois e perguntam por ele; aqui
 * nunca está escolhido, e nada disto chega a desenhar.
 */

internal class InnerBack {
    var step: (() -> Boolean)? = null
}

internal val LocalInnerBack = staticCompositionLocalOf { InnerBack() }

internal class BesideLook

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun rememberBesideLook(prefs: Prefs): BesideLook? = null

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun BesideItems(items: List<Item>, focusKey: String?, look: BesideLook, root: Boolean, about: (String) -> String?, below: (@Composable () -> Unit)? = null, onAt: (String) -> Unit = {}) {}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun BesideShortcuts(
    vm: AppViewModel, route: Route.SideButtons, focusKey: String?, look: BesideLook, onAt: (String) -> Unit, onChange: (Int) -> Unit, onOptions: (Int) -> Unit, onAdd: () -> Unit,
) {}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun BesideOrder(all: List<Pair<String, String>>, look: BesideLook, onMove: (id: String, delta: Int) -> Unit) {}

@Composable
internal fun BesideOther(content: @Composable () -> Unit) = content()

@Suppress("UNUSED_PARAMETER")
internal fun aboutPage(key: String, s: Strings): String? = null
