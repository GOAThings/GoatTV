@file:JvmName("AndroidComposeKt")

package androidx.compose.ui.platform

import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

/** A janela da app (ver MainActivity). */
val LocalContext = staticCompositionLocalOf<Context> { error("LocalContext") }

/** O tamanho da janela e a língua; muda quando a janela muda de tamanho. */
val LocalConfiguration = compositionLocalOf<Configuration> { error("LocalConfiguration") }

/** A vista de baixo do Compose: aqui só serve para chegar à janela. */
val LocalView = staticCompositionLocalOf<View> { error("LocalView") }
