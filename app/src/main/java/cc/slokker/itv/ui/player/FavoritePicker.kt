package cc.slokker.itv.ui.player

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.FavoriteLists
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.GlassRow
import cc.slokker.itv.ui.glass.LocalGlassBackdrop
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.PlayerShapes
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.LocalAccent

/**
 * TV: "Juntar a…" — com várias listas de favoritos ligadas, a estrela (Menu, manter OK…) pergunta para que lista vai o
 * canal: os Favoritos, uma das listas, ou uma lista nova. Numa janela à parte, para o foco voltar ao sítio onde estava.
 */
@Composable
fun FavoritePickerDialog(vm: AppViewModel) {
    val channel by vm.favoritePicker.collectAsStateWithLifecycle()
    val ch = channel ?: return
    Dialog(onDismissRequest = vm::closeFavoritePicker, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Sem o vídeo por trás (a janela é outra): o vidro usa a cor de recurso.
        CompositionLocalProvider(LocalGlassBackdrop provides null) {
            FavoritePickerMenu(vm, ch)
        }
    }
}

@Composable
private fun FavoritePickerMenu(vm: AppViewModel, channel: Channel) = PlayerShapes {
    val s = LocalStrings.current
    // Para os visto (✓) seguirem o que muda.
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val lists = remember(prefs) { vm.favoriteLists() }
    val inFavorites = remember(favorites) { vm.isFavorite(channel) }
    val first = remember { FocusRequester() }
    // Abriu com OK ainda carregado (manter OK): até soltar, o OK não conta (senão escolhia logo a primeira linha).
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val done = { vm.closeFavoritePicker() }
    val rows = 1 + lists.size + if (lists.size < FavoriteLists.MAX_LISTS) 1 else 0
    Column(
        Modifier
            .width(360.dp)
            .glass(ItvShapes.Player.Panel, notice = true)
            .padding(ItvShapes.Player.Inset)
            .onPreviewKeyEvent { e ->
                val code = e.key.nativeKeyCode
                val ok = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER || code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!ok) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) armed = true
                !armed
            },
    ) {
        Text(
            s.favoriteListAddTo(channel.name),
            style = MaterialTheme.typography.labelMedium,
            color = ItvColors.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 6.dp),
        )
        GlassRow(
            onClick = { vm.toggleMainFavorite(channel); done() },
            title = s.favoritesStar,
            trailing = if (inFavorites) { { Text("✓", color = LocalAccent.current.start) } } else null,
            modifier = Modifier.focusRequester(first).stayInMenu(first = true, last = rows == 1),
        )
        lists.forEachIndexed { i, l ->
            GlassRow(
                onClick = { vm.toggleInFavoriteList(channel, l.id); done() },
                title = l.name,
                subtitle = s.groupChannels(l.keys.size),
                trailing = if (channel.key in l.keys) { { Text("✓", color = LocalAccent.current.start) } } else null,
                modifier = Modifier.stayInMenu(first = false, last = i + 2 == rows),
            )
        }
        if (lists.size < FavoriteLists.MAX_LISTS) {
            GlassRow(
                onClick = { vm.addFavoriteList(channel); done() },
                title = s.favoriteListNew,
                subtitle = s.favoriteListNewSub,
                modifier = Modifier.stayInMenu(first = false, last = true),
            )
        }
    }
}

/** ↑ na primeira linha e ↓ na última não saem do menu. */
private fun Modifier.stayInMenu(first: Boolean, last: Boolean): Modifier =
    if (!first && !last) this else focusProperties {
        if (first) up = FocusRequester.Cancel
        if (last) down = FocusRequester.Cancel
    }
