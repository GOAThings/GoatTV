package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/**
 * O Voltar: o Esc (que o Compose trata) e o botão de trás do rato ([back]). Quem o trata é o último a entrar no ecrã que
 * esteja ligado, com os balões e as janelas do Compose na mesma fila.
 */
object BackHandlers {
    private var input: DirectNavigationEventInput? = null

    /** Volta um passo, se houver para onde. */
    fun back() {
        input?.backCompleted()
    }

    /** Uma vez, no conteúdo da janela. */
    @Composable
    fun Listen() {
        val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return
        DisposableEffect(dispatcher) {
            val mine = DirectNavigationEventInput()
            dispatcher.addInput(mine)
            input = mine
            onDispose {
                if (input === mine) input = null
                dispatcher.removeInput(mine)
            }
        }
    }
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return
    val act by rememberUpdatedState(onBack)
    val handler = remember {
        object : NavigationEventHandler<NavigationEventInfo.None>(NavigationEventInfo.None, enabled) {
            override fun onBackCompleted() = act()
        }
    }
    SideEffect { handler.isBackEnabled = enabled }
    DisposableEffect(dispatcher) {
        dispatcher.addHandler(handler)
        onDispose { handler.remove() }
    }
}
