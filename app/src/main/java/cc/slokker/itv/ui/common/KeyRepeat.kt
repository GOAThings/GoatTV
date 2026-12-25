package cc.slokker.itv.ui.common

import androidx.compose.ui.input.key.KeyEvent

/** Quantas vezes a tecla se repetiu por estar carregada (0: acabou de se carregar). (O Windows tem o seu.) */
internal val KeyEvent.repeats: Int get() = nativeKeyEvent.repeatCount
