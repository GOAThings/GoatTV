package cc.slokker.itv.opening

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create

/** As aberturas para o Swift: os números em bytes, em Float (elemento a elemento era lento). */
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

    private fun data(values: FloatArray): NSData = values.usePinned { NSData.create(bytes = it.addressOf(0), length = (values.size * 4).toULong()) }
}
