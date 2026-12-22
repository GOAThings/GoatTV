package cc.slokker.itv.opening

import cc.slokker.itv.media.AppleMedia
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create

/** As aberturas para o Swift: os números (em Float) e os blocos de som em bytes; elemento a elemento era lento. */
@OptIn(ExperimentalForeignApi::class)
object AppleOpening {
    /** [OpeningTimeline.frame]. */
    fun frame(timeline: OpeningTimeline, t: Double): NSData = data(timeline.frame(t))

    /** [OpeningTimeline.still]. */
    fun still(sweep: Double): NSData = data(OpeningTimeline.still(sweep))

    /** As caixas das letras ([OpeningLogo.letters]), seguidas. */
    fun letters(): NSData = data(OpeningLogo.letters.flatMap { it.toList() }.toFloatArray())

    /** Os cantos do V, ou do T. */
    fun outline(v: Boolean): NSData = data(if (v) OpeningLogo.v else OpeningLogo.t)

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

    private fun data(values: FloatArray): NSData = values.usePinned { NSData.create(bytes = it.addressOf(0), length = (values.size * 4).toULong()) }
}
