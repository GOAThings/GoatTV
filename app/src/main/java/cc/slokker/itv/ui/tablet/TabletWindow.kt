package cc.slokker.itv.ui.tablet

import android.app.Activity
import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Este aparelho é um tablet: os ecrãs de escolher e de escrever não se esticam, e com espaço na janela usa-se o desenho do
 * iPad (ver TabletMain). Sempre false nas TVs e nos telemóveis.
 */
internal val LocalTablet = staticCompositionLocalOf { false }

/** O lado mais curto do ecrã de um tablet, em dp (o `sw600dp` do Android). */
private const val TABLET_DP = 600

/**
 * Conta o ecrã todo e não a janela: num tablet com duas apps lado a lado, a janela pode ser estreita e o aparelho não
 * deixa de ser um tablet. Um dobrável muda de resposta ao abrir e ao fechar (muda a configuração).
 */
@Composable
internal fun rememberIsTablet(): Boolean {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(context, config) {
        config.smallestScreenWidthDp >= TABLET_DP || shortSidePx(context) * DisplayMetrics.DENSITY_DEFAULT / config.densityDpi.coerceAtLeast(1) >= TABLET_DP
    }
}

private fun shortSidePx(context: Context): Int {
    val windows = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return 0
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return windows.maximumWindowMetrics.bounds.let { minOf(it.width(), it.height()) }
    val screen = DisplayMetrics()
    @Suppress("DEPRECATION")
    windows.defaultDisplay.getRealMetrics(screen)
    return minOf(screen.widthPixels, screen.heightPixels)
}

/** Num tablet, uma coluna ao centro com [width] no máximo (padColumn no iPad); no telemóvel não muda nada. */
@Composable
internal fun Modifier.tabletColumn(width: Dp = 560.dp): Modifier =
    if (LocalTablet.current) fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = width).fillMaxWidth() else this

/**
 * Usa-se o desenho dos tablets: a janela tem espaço para ele (ver TabletFrame.fits). Na janela pequena do sistema ([pip]) fica
 * o que estava, senão o vídeo recomeçava; e ao sair dela também, por um instante, que a janela ainda tem o tamanho antigo.
 */
@Composable
internal fun rememberTabletLayout(pip: Boolean): Boolean {
    val tablet = LocalTablet.current
    val config = LocalConfiguration.current
    val activity = LocalContext.current as? Activity
    val wide = remember { booleanArrayOf(false) }
    var settling by remember { mutableStateOf(pip) }
    LaunchedEffect(pip) {
        if (!pip) delay(PIP_SETTLE_MS)
        settling = pip
    }
    val small = pip || settling || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true)
    if (!small) wide[0] = tablet && TabletFrame.fits(config.screenWidthDp, config.screenHeightDp)
    return wide[0]
}

private const val PIP_SETTLE_MS = 700L

/**
 * No cimo da janela está uma imagem: o que o sistema escreve por cima dela (o relógio e as barras do Android, os botões da
 * janela no Windows) fica branco, seja qual for a cor da app.
 */
internal object WindowTop {
    var picture by mutableStateOf(false)
}

/** Enquanto está à vista, diz ao [WindowTop] se tem uma imagem encostada ao cimo da janela. */
@Composable
internal fun PictureOnTop(on: Boolean) {
    SideEffect { WindowTop.picture = on }
    DisposableEffect(Unit) { onDispose { WindowTop.picture = false } }
}
