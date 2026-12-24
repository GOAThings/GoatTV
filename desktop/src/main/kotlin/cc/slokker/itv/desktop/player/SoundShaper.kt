package cc.slokker.itv.desktop.player

import android.util.Log
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.media.AudioLeveler
import cc.slokker.itv.media.VoiceDownmix
import java.util.concurrent.ConcurrentHashMap

/**
 * As vozes mais claras e o volume nivelado (Definições → Som) no som já descodificado, com as contas do núcleo partilhado:
 * primeiro a mistura, que o nivelamento mede o que se vai ouvir. [key]: o canal, para começar no ganho com que ele ficou da
 * última vez. Só na thread do som.
 */
internal class SoundShaper(private val level: String, private val key: String, private val clearVoices: Boolean, private val stereoOutput: () -> Boolean) {
    /** Há alguma coisa a fazer ao som. */
    val wanted: Boolean get() = level != Prefs.AudioLevel.OFF || clearVoices

    private var leveler: AudioLeveler? = null
    private var voices: VoiceDownmix? = null
    private var format = 0L

    /** Mexe em [samples] (os canais intercalados) e diz com quantos canais ficou. */
    fun process(samples: FloatArray, frames: Int, rate: Int, channels: Int): Int {
        val now = rate.toLong() shl 8 or channels.toLong()
        if (now != format) prepare(now, rate, channels)
        voices?.process(samples, 0, frames, limit = leveler == null)
        leveler?.process(samples, 0, frames)
        return voices?.outChannels ?: channels
    }

    private fun prepare(now: Long, rate: Int, channels: Int) {
        remember()
        format = now
        // Com canal central só se mistura aqui se a saída for estéreo; a que leva os canais todos fica com eles.
        val mixes = clearVoices && VoiceDownmix.applies(channels) && (channels <= 2 || stereoOutput())
        voices = if (mixes) VoiceDownmix(rate, channels) else null
        val out = voices?.outChannels ?: channels
        leveler = if (level == Prefs.AudioLevel.OFF) null else AudioLeveler(rate, out, night = level == Prefs.AudioLevel.NIGHT, startGainDb = gains[key] ?: Float.NaN)
        Log.i("GoatCore", "sound shaped: ${if (mixes) "clearer voices, " else ""}level $level, $channels -> $out channels")
    }

    /** Guarda o ganho a que o canal chegou, para o próximo começar nele. */
    fun remember() {
        val l = leveler ?: return
        leveler = null
        if (l.measuredLufs.isNaN()) return
        if (gains.size > 500) gains.clear()
        gains[key] = l.gainDb
    }

    private companion object {
        /** O ganho de cada canal enquanto a app está aberta. */
        val gains = ConcurrentHashMap<String, Float>()
    }
}
