@file:JvmName("AndroidInsetsKt")

package androidx.compose.foundation.layout

import androidx.compose.runtime.Composable

/** As barras do sistema: numa janela do Windows não há nenhuma por cima da app (os botões da janela contam-se à parte). */
val WindowInsets.Companion.systemBarsIgnoringVisibility: WindowInsets @Composable get() = systemBars
val WindowInsets.Companion.statusBarsIgnoringVisibility: WindowInsets @Composable get() = statusBars
val WindowInsets.Companion.navigationBarsIgnoringVisibility: WindowInsets @Composable get() = navigationBars
val WindowInsets.Companion.isImeVisible: Boolean @Composable get() = false
