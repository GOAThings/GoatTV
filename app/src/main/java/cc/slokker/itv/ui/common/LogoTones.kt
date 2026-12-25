package cc.slokker.itv.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.player.isDarkLogo
import coil3.Image
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Que logótipos são escuros e não têm fundo próprio: numa placa escura não se viam, e só esses levam uma clara. Mede-se uma vez cada um, à parte, com a
 * imagem que já está no ecrã.
 */
internal object LogoTones {
    private val tones = ConcurrentHashMap<String, MutableState<Boolean>>()
    private val measured: MutableSet<String> = java.util.Collections.newSetFromMap(ConcurrentHashMap())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun dark(url: String): State<Boolean> = tone(url)

    private fun tone(url: String): MutableState<Boolean> = tones.getOrPut(url) { mutableStateOf(false) }

    /** O logótipo [url] já se vê, e é [image]. */
    fun seen(url: String, image: Image) {
        if (!measured.add(url)) return
        scope.launch { if (runCatching { isDarkLogo(image.readable()) }.getOrDefault(false)) tone(url).value = true }
    }
}

/** O logótipo de [channel] é dos que precisam de uma placa clara. */
@Composable
internal fun darkLogo(channel: Channel): State<Boolean>? = (LocalChannelLogos.current[channel.key] ?: channel.logo)?.let { url -> remember(url) { LogoTones.dark(url) } }

/** A placa por trás do logótipo de [channel]: de cor [color] ou, sendo ele escuro, clara. [logo]: o que lá está é o logótipo, e não as iniciais. */
@Composable
internal fun Modifier.logoPlate(channel: Channel, color: Color, logo: Boolean = true): Modifier {
    val dark = if (logo) darkLogo(channel) else null
    return drawBehind { drawRect(if (dark?.value == true) LIGHT_PLATE else color) }
}

private val LIGHT_PLATE = Color(0xFFE9EBF0)
