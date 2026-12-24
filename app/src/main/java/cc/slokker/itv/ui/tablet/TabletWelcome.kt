package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import cc.slokker.itv.ui.common.ErrorInfo
import cc.slokker.itv.ui.common.Logo
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.ChoiceCard
import cc.slokker.itv.ui.theme.ItvColors

/**
 * Primeira vez num tablet: conta GOAT ou listas só neste tablet, lado a lado como na TV e com o logótipo e a pergunta por
 * cima, tudo a meio do ecrã. Numa janela estreita, as escolhas ficam uma por baixo da outra.
 */
@Composable
internal fun TabletWelcome(onAccount: () -> Unit, onLocal: () -> Unit) {
    val s = LocalStrings.current
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val beside = maxWidth >= 700.dp
        Column(
            // A altura mínima é a da janela: o conjunto fica a meio, e desliza se não couber.
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Logo(size = 36)
            Spacer(Modifier.height(18.dp))
            Text(
                s.welcomeSub, color = ItvColors.Text, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 860.dp),
            )
            Spacer(Modifier.height(28.dp))
            if (beside) {
                // Os dois cartões com a mesma altura (a do texto mais longo).
                Row(Modifier.widthIn(max = 860.dp).fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ChoiceCard(s.welcomeAccount, s.welcomeAccountSub, s.recommended, onAccount, Modifier.weight(1f).fillMaxHeight())
                    ChoiceCard(s.welcomeLocalTablet, s.welcomeLocalTabletSub, null, onLocal, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    ChoiceCard(s.welcomeAccount, s.welcomeAccountSub, s.recommended, onAccount)
                    ChoiceCard(s.welcomeLocalTablet, s.welcomeLocalTabletSub, null, onLocal)
                }
            }
        }
    }
}

/** Uma lista que não abriu: o que aconteceu, o que se pode fazer e os botões, a meio do ecrã. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TabletLoadError(error: ErrorInfo, onRetry: () -> Unit, onSettings: (() -> Unit)?, onLogout: (() -> Unit)?, onAddPlaylist: (() -> Unit)?) {
    val s = LocalStrings.current
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Logo(size = 30)
                Text(error.title, Modifier.padding(top = 10.dp), color = ItvColors.Text, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                error.cause?.let { Text(it, color = ItvColors.TextDim, fontSize = 17.sp, lineHeight = 24.sp) }
                error.fixes.forEach { Text("• $it", color = ItvColors.TextDim, fontSize = 16.sp, lineHeight = 22.sp) }
                error.detail?.let { Text(it, color = ItvColors.TextFaint, fontSize = 13.sp) }
                FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    onAddPlaylist?.let { PadButton(ItvIcons.Add, s.addPlaylist.trimStart('+', ' '), filled = true, onClick = it) }
                    PadButton(ItvIcons.Replay, s.retry, filled = onAddPlaylist == null, onClick = onRetry)
                    onSettings?.let { PadButton(ItvIcons.Settings, s.settings, onClick = it) }
                    onLogout?.let { PadButton(ItvIcons.Close, s.logout, onClick = it) }
                }
            }
        }
    }
}
