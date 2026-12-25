package cc.slokker.itv.data

/** Um fuso horário: quanto o relógio de lá está à frente da hora UTC no instante [offset], tudo em ms. */
fun interface Zone {
    fun offset(atMs: Long): Long

    companion object {
        val UTC = Zone { 0 }
    }
}

/** O fuso deste aparelho. */
expect fun localZone(): Zone

/** O fuso [id] ("Europe/Lisbon", "GMT+3"); null se não existe. */
expect fun zoneNamed(id: String): Zone?

/**
 * A data e a hora que um relógio de parede marca. São só contas, e não uma biblioteca de datas: a do Java, que a kotlinx-datetime também usa, só existe a
 * partir do Android 8, e a app abre no 6.
 */
data class WallTime(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int, val second: Int) {
    companion object {
        private const val DAY = 86_400_000L

        /** O que marca no instante [atMs] o relógio de [zone]. */
        fun of(atMs: Long, zone: Zone): WallTime {
            val local = atMs + zone.offset(atMs)
            val seconds = (local.mod(DAY) / 1_000).toInt()
            // O dia pelo calendário, contado em períodos de 400 anos que começam a 1 de março (o dia a mais dos bissextos fica no fim do ano).
            val days = local.floorDiv(DAY) + 719_468
            val inEra = days.mod(146_097L).toInt()
            val yearOfEra = (inEra - inEra / 1_460 + inEra / 36_524 - inEra / 146_096) / 365
            val dayOfYear = inEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
            val fromMarch = (5 * dayOfYear + 2) / 153
            val month = if (fromMarch < 10) fromMarch + 3 else fromMarch - 9
            val year = (days.floorDiv(146_097L) * 400).toInt() + yearOfEra + if (month <= 2) 1 else 0
            return WallTime(year, month, dayOfYear - (153 * fromMarch + 2) / 5 + 1, seconds / 3_600, seconds / 60 % 60, seconds % 60)
        }

        /** O dia de [atMs] em [zone]: quantos passaram desde 1970. */
        fun day(atMs: Long, zone: Zone): Long = (atMs + zone.offset(atMs)).floorDiv(DAY)

        /**
         * O instante em que o relógio de [zone] marca [hour]:[minute] no dia [day] (ver [day]). Quando a hora muda: se houver duas dessas, a primeira; se
         * não houver nenhuma (o relógio saltou-a), quando ele salta.
         */
        fun at(day: Long, hour: Int, minute: Int, zone: Zone): Long {
            val local = day * DAY + (hour * 60L + minute) * 60_000
            val before = local - zone.offset(local - DAY)
            val after = local - zone.offset(local + DAY)
            return listOf(minOf(before, after), maxOf(before, after)).firstOrNull { it + zone.offset(it) == local } ?: maxOf(before, after)
        }
    }
}
