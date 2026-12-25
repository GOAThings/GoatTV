@file:OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)

package cc.slokker.itv.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent

/** Carregar faz [onClick]; o botão direito do rato (ou manter carregado) abre o menu disto ([onMenu]). */
@Composable
internal fun Modifier.menuClick(
    onMenu: (() -> Unit)?, interactionSource: MutableInteractionSource? = null, indication: Indication? = LocalIndication.current,
    onClickLabel: String? = null, onMenuLabel: String? = null, onClick: () -> Unit,
): Modifier = onPointerEvent(PointerEventType.Release) { if (it.button == PointerButton.Secondary) onMenu?.invoke() }
    .combinedClickable(
        interactionSource = interactionSource, indication = indication, onClickLabel = onClickLabel, onLongClickLabel = onMenuLabel, onLongClick = onMenu, onClick = onClick,
    )
