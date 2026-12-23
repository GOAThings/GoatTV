package cc.slokker.itv.ui.tablet

import cc.slokker.itv.data.EpgEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabletGuideGeometryTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    /** Uma meia-noite em UTC. */
    private val midnight = 20_000 * day

    /** Aberto às 7:11, com um dia para trás e um e meio para a frente: um dp é um píxel, como nas medidas do iPad. */
    private val opened = midnight + 7 * hour + 11 * minute
    private val g = GuideGeometry.of(opened, pastHours = 24, futureHours = 36, zone = 0, dp = 1f)

    private fun at(hours: Double) = midnight + (hours * hour).toLong()
    private fun show(title: String, from: Double, to: Double) = EpgEntry(title, at(from), at(to))

    private fun drawn(entries: List<EpgEntry>, from: Double, to: Double) = buildList {
        g.spans(entries, at(from), at(to)) { index, a, b -> add(Triple(entries.getOrNull(index)?.title, (a - midnight) / hour.toDouble(), (b - midnight) / hour.toDouble())) }
    }

    @Test
    fun `the guide starts on a half hour of the clock`() {
        assertEquals(midnight - day + 7 * hour, g.start)
        assertEquals(opened + 36 * hour, g.end)
        // No Nepal (UTC+5:45) as meias horas do relógio são os quartos de hora em UTC.
        val nepal = 5 * hour + 45 * minute
        val there = GuideGeometry.of(opened, 24, 36, nepal, 1f)
        assertEquals(0L, (there.start + nepal) % GUIDE_HALF_HOUR)
        assertTrue(there.start <= opened - day && there.start > opened - day - GUIDE_HALF_HOUR)
        // A oeste de Greenwich também para trás, nunca para a frente.
        val west = GuideGeometry.of(opened, 24, 36, -(3 * hour + 30 * minute), 1f)
        assertTrue(west.start <= opened - day)
    }

    @Test
    fun `an hour is where the minutes put it, and back`() {
        assertEquals(0f, g.x(g.start), 0f)
        assertEquals(156f, g.x(g.start + GUIDE_HALF_HOUR), 0.01f)
        assertEquals(5.2f * 24 * 60, g.x(g.start + day), 0.05f)
        assertEquals(312f, GuideGeometry(g.start, g.end, dp = 2f).x(g.start + GUIDE_HALF_HOUR), 0.01f)
        for (t in listOf(g.start, opened, g.end)) assertEquals(t.toDouble(), g.time(g.x(t)).toDouble(), 1_000.0)
    }

    @Test
    fun `scrolling stops at both ends`() {
        assertEquals(0f, g.clamp(-50f, 900f), 0f)
        assertEquals(500f, g.clamp(500f, 900f), 0f)
        assertEquals(g.x(g.end) + 12 - 900, g.clamp(1e9f, 900f), 0.01f)
        // Um guia mais curto do que o ecrã não desliza.
        val short = GuideGeometry(g.start, g.start + hour, 1f)
        assertEquals(0f, short.maxScroll(900f), 0f)
        assertEquals(0f, short.clamp(30f, 900f), 0f)
    }

    @Test
    fun `going to a time puts its half hour against the channels`() {
        // Às 7:11 fica a das 7:00, com 2 dp de folga.
        assertEquals(g.x(at(7.0)) - 2, g.scrollTo(opened, 900f), 0.01f)
        assertEquals(0f, g.scrollTo(g.start + minute, 900f), 0f)
        assertEquals(0f, g.scrollTo(g.start - day, 900f), 0f)
        assertEquals(g.maxScroll(900f), g.scrollTo(g.end, 900f), 0f)
    }

    @Test
    fun `now is in view only between the channels and the edge`() {
        val x = g.x(opened)
        assertTrue(g.nowVisible(g.scrollTo(opened, 900f), 900f, opened))
        assertTrue(g.nowVisible(x, 900f, opened))
        assertFalse(g.nowVisible(x + 1, 900f, opened))
        assertTrue(g.nowVisible(x - 900, 900f, opened))
        assertFalse(g.nowVisible(x - 901, 900f, opened))
    }

    @Test
    fun `the hours written are the ones in view and the one just leaving`() {
        val hours = g.hours(g.x(at(7.0)) + 10, 400f).toList()
        assertEquals(listOf(at(7.0), at(7.5), at(8.0)), hours)
        assertEquals(g.start, g.hours(0f, 400f).first())
        // No fim do guia não se escrevem horas que ele não tem.
        assertTrue(g.hours(g.maxScroll(400f), 400f).all { it <= g.end })
    }

    @Test
    fun `the day shown is the one an hour into the screen`() {
        assertEquals(at(23.5) + hour, g.shownTime(g.x(at(23.5))), 1_000)
    }

    @Test
    fun `only days the guide has can be picked, at this hour`() {
        // Um dia para trás começa às 7:00 de ontem: ontem às 7:11 ainda cabe; para a frente, só amanhã.
        assertEquals(listOf(opened - day, opened, opened + day), g.days(opened))
        assertEquals(15, GuideGeometry.of(opened, 168, 169, 0, 1f).days(opened).size)
    }

    @Test
    fun `a programme is as wide as its time, with room to the next one`() {
        assertEquals(156f - 5, g.width(at(7.0), at(7.5)), 0.01f)
        assertEquals(4f, g.width(at(7.0), at(7.0) + minute), 0f)
        assertFalse(g.hasText(34f))
        assertTrue(g.hasText(35f))
        assertEquals(7f, g.padding(60f), 0f)
        assertEquals(13f, g.padding(61f), 0f)
    }

    @Test
    fun `the text of a programme keeps to its margins, however long the guide says it is`() {
        // Meia hora: 151 de largura, com 13 de margem de cada lado.
        assertEquals(125, g.textWidth(g.width(at(7.0), at(7.5))))
        assertEquals(1, g.textWidth(4f))
        // Um fim mal escrito, daqui a oitenta anos: o Compose não mede larguras destas.
        assertEquals(16_000, g.textWidth(g.width(at(7.0), at(7.0) + 80 * 365 * day)))
    }

    @Test
    fun `the text of a long programme follows what is in view of it`() {
        // Ainda inteiro no ecrã: a escrita fica no sítio.
        assertEquals(0f, g.textShift(left = 40f, width = 463f), 0f)
        // Já saiu 100: encosta-se à coluna dos canais.
        assertEquals(104f, g.textShift(left = -100f, width = 463f), 0f)
        // Só já se vê o fim: pára, e sai com o programa.
        assertEquals(343f, g.textShift(left = -400f, width = 463f), 0f)
        // Um programa curto não a mexe.
        assertEquals(0f, g.textShift(left = -60f, width = 100f), 0f)
    }

    @Test
    fun `only the programmes in view are walked`() {
        val list = listOf(show("a", 5.0, 6.5), show("b", 6.5, 7.5), show("c", 7.5, 9.0), show("d", 9.0, 9.5), show("e", 9.5, 11.0))
        assertEquals(listOf("b", "c"), drawn(list, 7.0, 9.0).map { it.first })
        // O que acaba mesmo no princípio do ecrã já não se vê; o que começa mesmo no fim ainda não.
        assertEquals(listOf("c"), drawn(list, 7.5, 9.0).map { it.first })
        assertEquals(0, GuideGeometry.firstEnding(list, at(0.0)))
        assertEquals(2, GuideGeometry.firstEnding(list, at(7.5)))
        assertEquals(5, GuideGeometry.firstEnding(list, at(12.0)))
    }

    @Test
    fun `a hole of two hours says there is no guide, a small one stays empty`() {
        val list = listOf(show("a", 6.0, 7.0), show("b", 7.5, 8.0), show("c", 11.0, 12.0))
        assertEquals(listOf<Any?>("a", "b", null, "c"), drawn(list, 6.5, 11.5).map { it.first })
        assertEquals(Triple(null, 8.0, 11.0), drawn(list, 8.5, 9.0).single())
        // Antes do primeiro programa e depois do último também.
        assertEquals(Triple(null, -17.0, 6.0), drawn(list, 3.0, 4.0).single())
        val last = drawn(list, 20.0, 21.0).single()
        assertNull(last.first)
        assertEquals(12.0, last.second, 0.0)
        assertEquals(43 + 11 / 60.0, last.third, 1e-6)
    }

    @Test
    fun `a channel without a guide is one hole from end to end`() {
        val (title, from, to) = drawn(emptyList(), 7.0, 9.0).single()
        assertNull(title)
        assertEquals(-17.0, from, 0.0)
        assertEquals(43 + 11 / 60.0, to, 1e-6)
    }

    @Test
    fun `a touch finds the programme under it`() {
        val list = listOf(show("a", 6.0, 7.0), show("b", 7.0, 7.1), show("c", 7.1, 8.0))
        assertEquals(0, g.touched(list, g.x(at(6.5)))!!.index)
        assertEquals(1, g.touched(list, g.x(at(7.05)))!!.index)
        // No intervalo entre dois conta o mais perto.
        assertEquals(1, g.touched(list, g.x(at(7.0)) - 1)!!.index)
        assertEquals(0, g.touched(list, g.x(at(7.0)) - 4)!!.index)
        // Num buraco pequeno não há nada, a não ser mesmo ao lado de um programa.
        val holed = listOf(show("a", 6.0, 7.0), show("b", 8.0, 9.0))
        assertNull(g.touched(holed, g.x(at(7.5))))
        assertEquals(0, g.touched(holed, g.x(at(7.0)) + 5)!!.index)
        assertEquals(1, g.touched(holed, g.x(at(8.0)) - 5)!!.index)
        assertEquals(GUIDE_NO_PROGRAMME, g.touched(emptyList(), g.x(opened))!!.index)
    }

    @Test
    fun `a gesture keeps to one side unless it is a diagonal`() {
        assertEquals(GuideAxis.VERTICAL, GuideGeometry.axis(4f, -12f))
        assertEquals(GuideAxis.HORIZONTAL, GuideGeometry.axis(-12f, 4f))
        assertEquals(GuideAxis.FREE, GuideGeometry.axis(10f, 10f))
        assertEquals(GuideAxis.FREE, GuideGeometry.axis(-10f, 6f))
    }

    private fun assertEquals(expected: Long, actual: Long, slack: Long) = assertEquals(expected.toDouble(), actual.toDouble(), slack.toDouble())
}
