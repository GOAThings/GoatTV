package cc.slokker.itv.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Tocar faz [onClick]; manter o dedo abre o menu disto ([onMenu]). (No Windows o menu abre-se com o botão direito do rato.) */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.menuClick(
    onMenu: (() -> Unit)?, interactionSource: MutableInteractionSource? = null, indication: Indication? = LocalIndication.current,
    onClickLabel: String? = null, onMenuLabel: String? = null, onClick: () -> Unit,
): Modifier = combinedClickable(
    interactionSource = interactionSource, indication = indication, onClickLabel = onClickLabel, onLongClickLabel = onMenuLabel, onLongClick = onMenu, onClick = onClick,
)
