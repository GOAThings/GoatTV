package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.ControlButton
import cc.slokker.itv.ui.mobile.Field
import cc.slokker.itv.ui.mobile.ListTestRows
import cc.slokker.itv.ui.mobile.LocalBarSpace
import cc.slokker.itv.ui.mobile.MenuRow
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PhoneShapes
import cc.slokker.itv.ui.mobile.Picking
import cc.slokker.itv.ui.mobile.PlaylistFormFields
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent

/*
 * As janelas ao meio do ecrã dos tablets: escolher, escrever e o PIN. No telemóvel enchem a página; aqui ficavam esticadas,
 * e por baixo do mini-leitor (por isso são janelas à parte). O Voltar e um toque fora fecham-nas.
 */

/** A moldura. [typing]: há texto escrito lá dentro, e um toque fora não o deita fora. */
@Composable
internal fun SettingsWindow(onClose: () -> Unit, width: Dp = 560.dp, typing: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.86f
    Dialog(onClose, DialogProperties(dismissOnClickOutside = !typing, usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalBarSpace provides 12.dp) {
            Column(
                Modifier.padding(horizontal = 16.dp).widthIn(max = width).fillMaxWidth().heightIn(max = height)
                    .clip(PhoneShapes.Card).background(PhoneColors.Sheet).border(1.dp, TabletColors.Line, PhoneShapes.Card),
                content = content,
            )
        }
    }
}

/** Uma janela com o título e o X. */
@Composable
internal fun SettingsDialog(title: String, onClose: () -> Unit, width: Dp = 560.dp, typing: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    SettingsWindow(onClose, width, typing) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = ItvColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            ControlButton(ItvIcons.Close, onClick = onClose)
        }
        content()
    }
}

/** As opções de uma escolha, com a atual à vista. */
@Composable
internal fun SettingsPick(picking: Picking, onClose: () -> Unit) = SettingsDialog(picking.title, onClose) {
    val chosen = remember(picking) { picking.options.indexOfFirst { it.first == picking.selected } }
    LazyColumn(Modifier.weight(1f, fill = false), rememberLazyListState((chosen - 3).coerceAtLeast(0)), contentPadding = PaddingValues(bottom = 8.dp)) {
        items(picking.options) { (value, label) ->
            MenuRow(label, null, checked = value == picking.selected) {
                picking.onPick(value)
                onClose()
            }
        }
    }
}

/** Escrever um texto: [note] diz para que serve, e o botão [save] grava-o. */
@Composable
internal fun SettingsText(
    title: String, note: String, initial: String, save: String, onClose: () -> Unit, hint: String = "", keyboard: KeyboardType = KeyboardType.Text, onSave: (String) -> Unit,
) = SettingsDialog(title, onClose, typing = true) {
    var text by remember { mutableStateOf(initial) }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(note, color = ItvColors.TextDim, fontSize = 14.sp, lineHeight = 19.sp)
        Field(hint, text, Modifier.focusOnOpen(), keyboard = keyboard) { text = it }
        Text(
            save, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(PhoneShapes.Card).background(LocalAccent.current.brush).clickable {
                onSave(text)
                onClose()
            }.padding(horizontal = 28.dp, vertical = 13.dp),
        )
    }
}

/** Os quatro dígitos do PIN, com as regras do PinDialog: [check] diz se serve, e [rejected] porque não serviu. */
@Composable
internal fun SettingsPin(title: String, onClose: () -> Unit, rejected: () -> String = { "" }, check: (String) -> Boolean) = SettingsDialog(title, onClose, width = 380.dp) {
    val s = LocalStrings.current
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<String?>(null) }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(s.pinHint, pin, Modifier.focusOnOpen(), secret = true, keyboard = KeyboardType.NumberPassword) { typed ->
            pin = typed.filter(Char::isDigit).take(4)
            wrong = null
            if (pin.length == 4 && !check(pin)) {
                wrong = rejected().ifEmpty { s.wrongPin }
                pin = ""
            }
        }
        wrong?.let { Text(it, color = ItvColors.Error, fontSize = 14.sp) }
    }
}

/** Juntar uma lista, ou editar [editing]. */
@Composable
internal fun SettingsPlaylistForm(vm: AppViewModel, editing: Playlist?, onClose: () -> Unit) {
    val s = LocalStrings.current
    SettingsDialog(if (editing != null) s.edit else s.addPlaylist, onClose, typing = true) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { PlaylistFormFields(vm, editing, onClose) }
    }
}

/** "Testar esta lista": começa ao abrir. */
@Composable
internal fun SettingsListTest(vm: AppViewModel, playlist: Playlist, onClose: () -> Unit) = SettingsDialog(LocalStrings.current.probeTestList, onClose) {
    LaunchedEffect(playlist.id) {
        vm.listProbe.clear()
        // O guia só se conhece na lista em uso.
        vm.listProbe.start(playlist, vm.content.value?.takeIf { it.playlist.id == playlist.id }?.guideUrl)
    }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) { ListTestRows(vm) }
}

/** O teclado abre logo com a janela, assim que ela estiver mesmo à frente (antes disso o sistema não o mostra). */
@Composable
private fun Modifier.focusOnOpen(): Modifier {
    val focus = remember { FocusRequester() }
    val ready = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(ready) { if (ready) runCatching { focus.requestFocus() } }
    return focusRequester(focus)
}
