@file:JvmName("AndroidBitmapsKt")

package androidx.compose.ui.graphics

import android.graphics.Bitmap

/** As imagens do Android e as do Compose são aqui a mesma, a do Skia. */
fun Bitmap.asImageBitmap(): ImageBitmap = skia.asComposeImageBitmap()

fun ImageBitmap.asAndroidBitmap(): Bitmap = Bitmap(asSkiaBitmap())
