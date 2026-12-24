package cc.slokker.itv.ui.player.goatcore

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Se a ligação gasta dados pagos: num computador não se conta com isso. */
@Suppress("UNUSED_PARAMETER")
class MeteredNetwork(context: Context) {
    private val none = MutableStateFlow(false)
    val metered: StateFlow<Boolean> = none.asStateFlow()

    fun start() {}
}

/** O aumento da imagem no Windows é o da placa (ver native/stage.cpp): só há o "Nítido". */
internal object Upscaler {
    const val AI_READY = false
}
