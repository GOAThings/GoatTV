@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.MediaSource
import java.lang.reflect.Proxy

/**
 * O mesmo canal pelo caminho geral: os contentores que o núcleo partilhado não lê (Matroska, AVI, MP4 inteiro…), abertos no
 * Windows pelo leitor do FFmpeg. [startMs]: onde começar; [onStart] recebe onde se começou de facto.
 */
class GeneralInput(val context: Context, val startMs: Long = 0L, val onStart: (Long) -> Unit = {}, val source: () -> MediaSource)

/** O que abrir por esse caminho. No Android é uma fonte do Media3; aqui só interessam o endereço e a ligação. */
internal class GeneralSource(val url: String, val connection: DataSource.Factory) : MediaSource by NOTHING

/** O leitor do Media3 não se usa: ninguém lhe chama nada. */
private val NOTHING = Proxy.newProxyInstance(MediaSource::class.java.classLoader, arrayOf(MediaSource::class.java)) { _, method, _ -> throw UnsupportedOperationException(method.name) } as MediaSource
