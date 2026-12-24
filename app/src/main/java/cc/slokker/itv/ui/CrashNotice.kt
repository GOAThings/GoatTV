package cc.slokker.itv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.BugReport
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.IslandButton
import cc.slokker.itv.ui.island.IslandCard
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandPart
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.morph.MiddleNotice
import cc.slokker.itv.ui.morph.PopupButton
import cc.slokker.itv.ui.player.Lasting
import kotlinx.coroutines.delay

/**
 * A app fechou-se sozinha da última vez ([BugReport.asks]): mandar o relatório? Pergunta-se uma vez, ao abrir, porque um crash que volta pode não
 * deixar chegar às Definições. [tv]: na ilha, com as teclas do comando; sem resposta, vai-se embora.
 */
@Composable
internal fun CrashNotice(vm: AppViewModel, tv: Boolean = false) {
    val island = LocalIsland.current ?: return
    val s = LocalStrings.current
    val asks by BugReport.asks.collectAsStateWithLifecycle()
    val report by vm.report.collectAsStateWithLifecycle()
    // Pediu-se daqui: o que acontecer ao relatório também se diz aqui.
    var sent by remember { mutableStateOf(false) }
    LaunchedEffect(sent, report) {
        if (!sent) return@LaunchedEffect
        when (val r = report) {
            is ReportState.Sent -> vm.showToast(s.reportSent(r.id), NoticeMark.DONE)
            is ReportState.Failed -> vm.showToast(r.message, NoticeMark.WARNING)
            else -> return@LaunchedEffect
        }
        sent = false
    }
    if (!asks) return
    val later = remember { { BugReport.asks.value = false } }
    val send = remember(vm) {
        {
            later()
            sent = true
            vm.sendReport("App closed unexpectedly (sent from the prompt at launch)")
        }
    }
    if (!tv) {
        val buttons = listOf(PopupButton(s.sendReport) { send() }, PopupButton(s.notNow) { later() })
        MiddleNotice("crash", s.closedUnexpectedly, ItvIcons.Report, IslandColors.Blue, buttons, listOf(s.closedUnexpectedlySub), onBack = later, kind = IslandKind.CARD)
        return
    }
    val part = remember(s, send) {
        val buttons = listOf(IslandButton(s.sendReport) { send() }, IslandButton(s.notNow) { later() })
        IslandPart("crash", s.closedUnexpectedly, icon = ItvIcons.Report, iconColor = IslandColors.Blue, card = IslandCard(s.closedUnexpectedlySub, buttons = buttons, onBack = later))
    }
    Lasting(island, "crash", part, IslandKind.CARD)
    val seen = island.big?.key == "crash"
    LaunchedEffect(seen) {
        if (seen) {
            delay(UNANSWERED_MS)
            later()
        }
    }
}

private const val UNANSWERED_MS = 45_000L
