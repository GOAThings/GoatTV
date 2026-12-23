package cc.slokker.itv.data

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Os mesmos casos do Swift (CoreTests.swift, oneSchedule): os dois guias têm de dar o mesmo horário. */
class OneScheduleTest {
    /** "20:00-21:00 Título", um por linha, pela ordem do guia; depois da meia-noite as horas continuam (25:00). */
    private fun guide(text: String) = text.trimIndent().lines().map { line ->
        val (times, title) = line.trim().split(" ", limit = 2)
        val (from, to) = times.split("-").map { t -> t.split(":").let { (h, m) -> (h.toLong() * 60 + m.toLong()) * 60_000 } }
        EpgEntry(title, from, to)
    }

    private fun check(from: String, to: String) = assertEquals(guide(to), guide(from).oneSchedule())

    @Test
    fun `a clean schedule stays as it is`() {
        val day = guide(
            """
            20:00-21:00 News
            21:00-23:00 Film
            23:30-24:00 Late news
            """,
        )
        assertSame(day, day.oneSchedule())
        assertEquals(emptyList<EpgEntry>(), emptyList<EpgEntry>().oneSchedule())
    }

    @Test
    fun `the first of several schedules wins and the others fill what it lacks`() = check(
        """
        02:11-02:33 Sunny Day
        02:33-02:55 Sunny Day
        02:55-03:17 Marsupilami
        02:11-02:33 Sunny Day (double)
        02:33-02:55 Sunny Day (double)
        02:55-03:17 Marsupilami (double)
        02:09-02:31 Best and Bester
        02:31-02:53 Best and Bester
        03:16-03:38 Bob
        03:38-04:00 Bob
        01:40-02:09 Turtles
        """,
        """
        01:40-02:09 Turtles
        02:11-02:33 Sunny Day
        02:33-02:55 Sunny Day
        02:55-03:16 Marsupilami
        03:16-03:38 Bob
        03:38-04:00 Bob
        """,
    )

    @Test
    fun `a day at a time and out of order is put in order`() = check(
        """
        24:00-25:00 Tomorrow
        25:00-26:00 Tomorrow night
        22:00-23:00 Today
        23:00-24:00 Tonight
        """,
        """
        22:00-23:00 Today
        23:00-24:00 Tonight
        24:00-25:00 Tomorrow
        25:00-26:00 Tomorrow night
        """,
    )

    @Test
    fun `an end that runs into the next programme is cut there`() = check(
        """
        20:43-21:27 A
        21:27-22:14 B
        22:05-22:52 C
        22:52-23:17 D
        """,
        """
        20:43-21:27 A
        21:27-22:05 B
        22:05-22:52 C
        22:52-23:17 D
        """,
    )

    @Test
    fun `two schedules mixed by time follow only one of them`() = check(
        """
        02:23-04:06 The Damned
        02:47-04:28 The Damned
        04:06-05:41 The Den
        04:28-05:57 The Den
        05:41-07:20 Hellbender
        05:57-07:30 Hell
        07:20-09:26 Mercy
        07:30-09:28 Mercy
        """,
        """
        02:23-04:06 The Damned
        04:06-05:41 The Den
        05:41-07:20 Hellbender
        07:20-09:26 Mercy
        """,
    )

    @Test
    fun `two schedules a few minutes apart and mixed by time`() {
        check(
            """
            10:00-10:30 A
            10:02-10:32 B
            10:30-11:00 C
            10:32-11:02 D
            11:00-11:30 E
            """,
            """
            10:00-10:30 A
            10:30-11:00 C
            11:00-11:30 E
            """,
        )
        // Os desenhos animados de três minutos.
        check(
            """
            10:00-10:03 A
            10:01-10:04 B
            10:03-10:06 C
            10:04-10:07 D
            10:06-10:09 E
            """,
            """
            10:00-10:03 A
            10:03-10:06 C
            10:06-10:09 E
            """,
        )
    }

    @Test
    fun `the details win over one programme for all of them`() {
        check(
            """
            20:00-21:15 Railways
            21:15-23:59 Programme
            21:15-22:15 Walks
            22:15-23:25 Fishing
            23:25-24:20 Below zero
            """,
            """
            20:00-21:15 Railways
            21:15-22:15 Walks
            22:15-23:25 Fishing
            23:25-24:20 Below zero
            """,
        )
        // Sem o resto contado a seguir, fica o comprido.
        check(
            """
            22:00-22:05 Weather
            22:00-24:00 Film
            24:00-25:00 News
            """,
            """
            22:00-24:00 Film
            24:00-25:00 News
            """,
        )
        // Um boletim a meio de um programa não o corta.
        check(
            """
            06:00-08:30 Breakfast
            07:00-07:05 Traffic
            08:30-09:00 News
            """,
            """
            06:00-08:30 Breakfast
            08:30-09:00 News
            """,
        )
    }

    @Test
    fun `a long filler gives way to what another schedule tells`() {
        check(
            """
            17:00-18:00 Match
            18:00-22:00 Off air
            22:00-23:00 News
            18:30-19:30 Goals
            19:30-20:30 Talk
            20:30-22:00 Replay
            """,
            """
            17:00-18:00 Match
            18:00-18:30 Off air
            18:30-19:30 Goals
            19:30-20:30 Talk
            20:30-22:00 Replay
            22:00-23:00 News
            """,
        )
        // Uma emissão comprida de que ninguém diz mais nada fica inteira.
        check(
            """
            06:00-10:00 Morning
            10:00-11:00 News
            06:30-07:00 Cartoons
            """,
            """
            06:00-10:00 Morning
            10:00-11:00 News
            """,
        )
    }

    @Test
    fun `whatever comes in nothing overlaps and nothing starts at the same time`() {
        val random = Random(7)
        repeat(3000) {
            val list = List(random.nextInt(40)) { i ->
                val start = random.nextInt(0, 48 * 12) * 5 + random.nextInt(-1, 2)
                EpgEntry("P${i % 7}", start * 60_000L, (start + random.nextInt(-2, 300)) * 60_000L)
            }.let { if (it.size % 2 == 0) it.sortedBy { p -> p.startMs } else it }
            val out = list.oneSchedule()
            for (i in 1 until out.size) {
                assertTrue(out[i].startMs > out[i - 1].startMs && out[i].startMs >= out[i - 1].endMs, "$list -> $out")
            }
            assertSame(out, out.oneSchedule())
            // Nunca se inventa nada: cada um começou assim no guia, e só pode acabar mais cedo.
            assertTrue(out.all { p -> list.any { it.title == p.title && it.startMs == p.startMs && it.endMs >= p.endMs } })
        }
    }
}
