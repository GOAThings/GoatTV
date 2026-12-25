@file:JvmName("AndroidPicturesKt")

package androidx.compose.ui.res

import android.content.res.Resources
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import java.util.concurrent.ConcurrentHashMap

private val loaded = ConcurrentHashMap<Int, ImageBitmap>()

private fun image(id: Int): ImageBitmap = loaded.getOrPut(id) { checkNotNull(BitmapFactory.decodeStream(Resources.open(id))) { "image $id" }.asImageBitmap() }

/** Uma imagem da app do Android, pelo número dela no R. */
@Composable
fun painterResource(id: Int): Painter = remember(id) { BitmapPainter(image(id)) }

@Composable
fun ImageBitmap.Companion.imageResource(id: Int): ImageBitmap = remember(id) { image(id) }
