package cc.slokker.itv.data

import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlin.time.Instant

private fun zone(of: TimeZone) = Zone { of.offsetAt(Instant.fromEpochMilliseconds(it)).totalSeconds * 1_000L }

actual fun localZone(): Zone = zone(TimeZone.currentSystemDefault())

actual fun zoneNamed(id: String): Zone? = runCatching { zone(TimeZone.of(id)) }.getOrNull()
