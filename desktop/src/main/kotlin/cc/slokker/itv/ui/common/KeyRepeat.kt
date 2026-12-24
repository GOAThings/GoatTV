package cc.slokker.itv.ui.common

import androidx.compose.ui.input.key.KeyEvent

/** Quantas vezes a tecla de agora se repetiu por estar carregada; a janela conta-as (o AWT não diz). */
internal object KeyRepeats {
    var count = 0
}

@Suppress("UnusedReceiverParameter")
internal val KeyEvent.repeats: Int get() = KeyRepeats.count
