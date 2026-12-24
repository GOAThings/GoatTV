package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import cc.slokker.itv.ui.common.Logo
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
        val (maxWidth, maxHeight) = space()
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
