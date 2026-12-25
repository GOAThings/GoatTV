package cc.slokker.itv.ui.morph

import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.AppRelease
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.UpdateState
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandEnd
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.IslandPanel
import cc.slokker.itv.ui.island.IslandPart
import cc.slokker.itv.ui.island.IslandSpring
import cc.slokker.itv.ui.island.islandType
import cc.slokker.itv.ui.player.Lasting
import cc.slokker.itv.ui.player.releaseHighlights
import cc.slokker.itv.ui.theme.tabular
import kotlinx.coroutines.delay

/** Uma versão nova: a linha, ou aberta. */
@Stable
internal class UpdateCard : CardKeys() {
    var open by mutableStateOf(false)
}

/**
 * Há uma versão nova: primeiro uma linha, que não se mete no caminho; aberta, desce para o meio e diz o que traz. Enquanto se descarrega volta a
 * ser uma linha, com o canal a dar, e no fim espera que se diga para instalar. Sem resposta sai ao fim de um bocado (está nas Definições).
 * [remote]: na TV, onde é o OK do comando que a abre (e é por isso que não fica lá muito tempo).
 */
@Composable
internal fun UpdateIsland(island: IslandHost, release: AppRelease?, state: UpdateState, onLoad: () -> Unit, onInstall: () -> Unit, onLater: () -> Unit, remote: Boolean = false) {
    val s = LocalStrings.current
    val card = remember(release?.version) { UpdateCard() }
    val load by rememberUpdatedState(onLoad)
    val install by rememberUpdatedState(onInstall)
    val later by rememberUpdatedState(onLater)
    val waits = release != null && !card.open && (state is UpdateState.Available || state is UpdateState.Ready)
    // (Só conta enquanto se vê: atrás de um canal que não abre, por exemplo, espera a vez dela.)
    val seen by remember(island) { derivedStateOf { island.big?.key == UPDATE } }
    LaunchedEffect(waits && seen, state is UpdateState.Ready) {
        if (!waits || !seen) return@LaunchedEffect
        delay(if (remote) HIDE_TV_MS else HIDE_MS)
        later()
    }
    val part = release?.let { r ->
        when (state) {
            is UpdateState.Downloading -> IslandPart(
                UPDATE, s.downloading((state.progress * 100).toInt()), s.updateKeepWatching, icon = ItvIcons.ArrowDown, progress = state.progress, spring = IslandSpring(0.50f, 0.86f),
            )
            is UpdateState.Installing -> IslandPart(UPDATE, s.installing, icon = ItvIcons.ArrowDown, end = IslandEnd.Turning(IslandColors.Blue))
            is UpdateState.Ready -> IslandPart(
                UPDATE, s.updateReadyLabel, if (remote) s.updatePressInstall else s.updateInstall, icon = ItvIcons.Check, iconColor = IslandColors.Green, spring = IslandSpring(0.44f, 0.70f), onClick = remember { { install() } },
            )
            else -> {
                val panel = remember(card, r) {
                    IslandPanel("update", middle = true, round = 31.5.dp, keys = card, onBack = { later() }, shade = 0.46f) { WhatsNew(r, card, onLoad = { load() }, onLater = { later() }) }
                }
                val whole = IslandPart(UPDATE, s.updateWhatsNew(r.version), panel = panel, spring = IslandSpring(0.54f, 0.80f))
                if (card.open) whole else IslandPart(UPDATE, s.updateNew, if (remote) s.updatePressSee else s.updateWhatsNew(r.version), icon = ItvIcons.ArrowDown, onClick = remember(card) { { card.open = true } }, next = whole)
            }
        }
    }
    Lasting(island, UPDATE, part, if (card.open && state is UpdateState.Available) IslandKind.CARD else IslandKind.UPDATE)
}

/** O que a versão traz, quanto pesa, e os dois botões. */
@Composable
private fun WhatsNew(release: AppRelease, card: UpdateCard, onLoad: () -> Unit, onLater: () -> Unit) {
    val s = LocalStrings.current
    val narrow = LocalConfiguration.current.screenWidthDp < 600
    val points = remember(release) { releaseHighlights(release.notes) }
    Column(Modifier.width(480.dp).verticalScroll(rememberScrollState()).padding(horizontal = if (narrow) 20.dp else 28.5.dp, vertical = if (narrow) 20.dp else 26.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(s.updateWhatsNew(release.version), Modifier.weight(1f), color = Color.White, style = islandType(20f, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (release.size > 0) Text("${(release.size + 500_000) / 1_000_000} MB", color = Color.White.copy(alpha = 0.55f), style = islandType(12.4f, FontWeight.Normal).tabular, maxLines = 1)
        }
        Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            points.forEach {
                Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    Icon(ItvIcons.Check, null, Modifier.padding(top = 1.dp).size(16.dp), tint = IslandColors.Blue)
                    Text(it, color = Color.White, style = islandType(13.9f, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        PopupButtons(listOf(PopupButton(s.updateNow, onLoad), PopupButton(s.updateLater, onLater)), card.choice, Modifier.padding(top = 20.dp))
    }
}

private const val UPDATE = "update"

/** Quanto espera por uma resposta. */
private const val HIDE_MS = 40_000L
private const val HIDE_TV_MS = 12_000L
