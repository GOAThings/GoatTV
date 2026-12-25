package cc.slokker.itv.data

import java.util.TimeZone

private fun zone(of: TimeZone) = Zone { of.getOffset(it).toLong() }

actual fun localZone(): Zone = zone(TimeZone.getDefault())

actual fun zoneNamed(id: String): Zone? {
    // ("+03:00" e "UTC+3" são "GMT+3" para o Java. O que ele não conhece fica GMT.)
    val name = OFFSET.matchEntire(id)?.let { "GMT" + it.groupValues[1] } ?: id
    return TimeZone.getTimeZone(name).takeUnless { it.id == "GMT" && !name.startsWith("GMT") }?.let(::zone)
}

private val OFFSET = Regex("""(?:UTC|GMT|UT)?([+-]\d.*)""")
