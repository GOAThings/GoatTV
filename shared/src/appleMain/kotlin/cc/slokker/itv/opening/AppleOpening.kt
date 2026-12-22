package cc.slokker.itv.opening

import cc.slokker.itv.media.AppleMedia
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create

/** A abertura para o Swift: os números da imagem e os blocos de som em bytes (elemento a elemento era lento). */
@OptIn(ExperimentalForeignApi::class)
object AppleOpening {
    fun mixer(timeline: OpeningTimeline, start: NSData, loop: NSData, tune: NSData, off: NSData): OpeningMixer {
        fun samples(d: NSData) = OpeningMixer.samples(AppleMedia.bytes(d))
        return OpeningMixer(timeline, samples(start), samples(loop), samples(tune), samples(off))
    }

    /** [frames] amostras estéreo de 16 bits; null quando o som acabou. */
    fun block(mixer: OpeningMixer, frames: Int): NSData? {
        val out = ShortArray(frames * 2)
        if (!mixer.fill(out)) return null
        return out.usePinned { NSData.create(bytes = it.addressOf(0), length = (out.size * 2).toULong()) }
    }

    /** Os Float de [OpeningTimeline.frame]. */
    fun frame(timeline: OpeningTimeline, t: Double): NSData {
        val out = timeline.frame(t)
        return out.usePinned { NSData.create(bytes = it.addressOf(0), length = (out.size * 4).toULong()) }
    }
}
