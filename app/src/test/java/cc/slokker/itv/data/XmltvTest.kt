package cc.slokker.itv.data

import cc.slokker.itv.data.epg.XmltvGuide
import cc.slokker.itv.data.epg.XmltvParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class XmltvTest {

    private val xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
          <!-- comentário com <tags> e "aspas -->
          <channel id="RTP1.pt">
            <display-name lang="pt">RTP 1</display-name>
            <icon src="https://example.com/rtp1.png"/>
          </channel>
          <channel id="sic.pt"><display-name>SIC HD</display-name></channel>
          <channel id="other.es"><display-name>Otro</display-name></channel>
          <programme start="20261019120000 +0100" stop="20261019130000 +0100" channel="RTP1.pt">
            <title lang="pt">Jornal da Tarde</title>
            <title lang="en">Afternoon News</title>
            <desc>Notícias &amp; mais</desc>
          </programme>
          <programme start="20261019130000 +0100" stop="20261019140000 +0100" channel="RTP1.pt">
            <title><![CDATA[Praça & Companhia]]></title>
          </programme>
          <programme start="20261019120000 +0000" stop="20261019123000 +0000" channel="sic.pt">
            <title>Primeiro Jornal &#8211; edição</title>
          </programme>
          <programme start="20261019120000 +0000" stop="20261019123000 +0000" channel="other.es">
            <title>Fuera</title>
          </programme>
          <programme start="20261001120000 +0000" stop="20261001123000 +0000" channel="sic.pt">
            <title>Antigo</title>
          </programme>
        </tv>
    """.trimIndent()

    private fun channel(uid: Int, name: String, epgId: String? = null) =
        Channel(uid = uid, key = "k$uid", num = uid + 1, name = name, logo = null, categoryId = "g", epgId = epgId)

    @Test
    fun `parses times with and without zone`() {
        assertEquals(1792407600000L, XmltvParser.parseTime("20261019110000"))
        assertEquals(1792407600000L, XmltvParser.parseTime("20261019120000 +0100"))
        assertEquals(1792407600000L, XmltvParser.parseTime("20261019060000 -0500"))
        assertEquals(1792407600000L, XmltvParser.parseTime("202610191100"))
        assertNull(XmltvParser.parseTime("garbage"))
        assertNull(XmltvParser.parseTime("20261340110000"))
    }

    @Test
    fun `normalizes channel names`() {
        assertEquals("rtp1", XmltvGuide.normalizeName("PT: RTP 1 HD"))
        assertEquals("rtp1", XmltvGuide.normalizeName("RTP1"))
        assertEquals("sicnoticias", XmltvGuide.normalizeName("SIC Notícias FHD"))
        assertEquals("sporttv1", XmltvGuide.normalizeName("PT | Sport TV 1 4K"))
    }

    @Test
    fun `keeps only the playlist channels and the window, matching by id or name`() {
        val from = XmltvParser.parseTime("20261018000000")!!
        val to = XmltvParser.parseTime("20261021000000")!!
        val rtp = channel(0, "RTP 1", epgId = "rtp1.PT") // id com maiúsculas diferentes
        val sic = channel(1, "PT: SIC") // sem tvg-id: casa pelo nome
        val none = channel(2, "Canal Sem Guia")
        val guide = XmltvGuide.build("u", listOf(rtp, sic, none), from, to, fetchedAt = 1L) { it.parse(StringReader(xml)) }

        val rtpEpg = guide.entriesFor(rtp)
        assertEquals(listOf("Jornal da Tarde", "Praça & Companhia"), rtpEpg.map { it.title })
        assertEquals(XmltvParser.parseTime("20261019110000"), rtpEpg[0].startMs)

        val sicEpg = guide.entriesFor(sic)
        assertEquals(listOf("Primeiro Jornal – edição"), sicEpg.map { it.title }) // "Antigo" está fora da janela
        assertTrue(guide.entriesFor(none).isEmpty())
        assertFalse(guide.programmes.containsKey("other.es"))
    }

    @Test
    fun `refresh policy`() {
        val h = 3600_000L
        // Nunca descarregado: sempre.
        assertTrue(RefreshPolicy.isDue(12, 0L, 10 * h, checkedSinceOpen = true))
        // "Sempre que abrir a app": uma vez por abertura.
        assertTrue(RefreshPolicy.isDue(0, 9 * h, 10 * h, checkedSinceOpen = false))
        assertFalse(RefreshPolicy.isDue(0, 9 * h, 10 * h, checkedSinceOpen = true))
        // Por horas: só quando passa o intervalo.
        assertFalse(RefreshPolicy.isDue(6, 5 * h, 10 * h, checkedSinceOpen = false))
        assertTrue(RefreshPolicy.isDue(6, 4 * h, 10 * h, checkedSinceOpen = true))
    }


    private fun parser(onProgramme: (String) -> Unit = {}) = XmltvParser(
        onChannel = { _, _ -> },
        wantsProgramme = { _, _, _ -> true },
        onProgramme = { _, _, _, title, _ -> onProgramme(title) },
    )

    private val huge = "a".repeat(cc.slokker.itv.data.SafeInput.MAX_XMLTV_TEXT + 10)
    private val programme = "<programme start=\"20260101000000 +0000\" stop=\"20260101010000 +0000\" channel=\"c\">"

    @Test(expected = java.io.IOException::class)
    fun `an unclosed tag stops at the limit`() {
        parser().parse(StringReader("<$huge"))
    }

    @Test(expected = java.io.IOException::class)
    fun `an unclosed title stops at the limit`() {
        parser().parse(StringReader("$programme<title>$huge"))
    }

    @Test(expected = java.io.IOException::class)
    fun `an unclosed CDATA title stops at the limit`() {
        parser().parse(StringReader("$programme<title><![CDATA[$huge"))
    }

    @Test
    fun `a long CDATA outside a captured element is skipped without keeping it`() {
        val titles = ArrayList<String>()
        parser { titles += it }.parse(StringReader("<tv><desc><![CDATA[$huge]]></desc>$programme<title>Ok</title></programme></tv>"))
        assertEquals(listOf("Ok"), titles)
    }

    @Test
    fun `a title with CDATA still reads`() {
        val titles = ArrayList<String>()
        parser { titles += it }.parse(StringReader("$programme<title><![CDATA[A & B]]></title></programme>"))
        assertEquals(listOf("A & B"), titles)
    }

    @Test
    fun `odd marks around CDATA, comments and empty tags are read right`() {
        val titles = ArrayList<String>()
        parser { titles += it }.parse(StringReader("<tv></><!-- a > b --- -->$programme<title>x <![CDATA[1]] & <b>]]]>y &lt;</title></programme></tv>"))
        assertEquals(listOf("x 1]] & <b>]y <"), titles)
    }

    @Test
    fun `attributes are found in any order, with either quote`() {
        val got = ArrayList<String>()
        XmltvParser({ id, names -> got += "$id $names" }, { ch, _, _ -> ch != "no" }, { ch, start, end, title, _ -> got += "$ch ${end - start} $title" })
            .parse(StringReader("<channel x=\"1\" id = 'a&amp;b'><display-name lang=\"pt\"> Um </display-name><display-name/></channel>" +
                "<programme clumpidx=\"0/1\" channel=\"no\" stop=\"20260101010000\" start=\"20260101000000\"><title>N</title></programme>" +
                "<programme channel='a&amp;b' stop=\"20260101013000 +0100\" start=\"20260101000000\"><title>Mal</title></programme>" +
                "<programme channel='a&amp;b' stop=\"20260101013000 +0000\" start=\"20260101000000\"><title>S</title><title>T</title></programme>"))
        assertEquals(listOf("a&b [Um]", "a&b 1800000 Mal", "a&b 5400000 S"), got)
    }

    @Test
    fun `programme details are read only when asked`() {
        val xml = """
            <tv><programme start="20260101000000 +0000" stop="20260101010000 +0000" channel="c">
              <title>Série</title><sub-title>Piloto</sub-title>
              <desc lang="pt">  Uma   história
                longa &amp; boa  </desc><desc lang="en">Second</desc>
              <category>Drama</category><category>Série</category>
              <episode-num system="dd_progid">EP0001</episode-num>
              <episode-num system="onscreen">S01E05</episode-num>
              <episode-num system="xmltv_ns">1.4.0/1</episode-num>
              <icon src="https://img.example.com/p.jpg"/>
            </programme>
            <programme start="20260101010000 +0000" stop="20260101020000 +0000" channel="c"><title>Só título</title><desc>x</desc></programme>
            <channel id="c"><icon src="https://logo.example.com/c.png"/></channel>
            </tv>
        """.trimIndent()
        val got = ArrayList<Pair<String, EpgInfo?>>()
        XmltvParser(
            onChannel = { _, _ -> },
            wantsProgramme = { _, _, _ -> true },
            onProgramme = { _, _, _, title, info -> got += title to info },
            wantsInfo = { start, _ -> start == 1_767_225_600_000L },
        ).parse(StringReader(xml))
        assertEquals(listOf("Série", "Só título"), got.map { it.first })
        assertEquals(EpgInfo("Uma história longa & boa", "Drama", "S2 E5", "https://img.example.com/p.jpg"), got[0].second)
        assertNull(got[1].second)
    }

    @Test
    fun `episode numbers and long descriptions`() {
        assertEquals("E5", EpgInfoRules.episode("xmltv_ns", ".4."))
        assertEquals("S3", EpgInfoRules.episode("xmltv_ns", "2..0/1"))
        assertNull(EpgInfoRules.episode("xmltv_ns", ".."))
        assertEquals("S01E05", EpgInfoRules.episode("onscreen", " S01E05 "))
        assertNull(EpgInfoRules.episode("dd_progid", "EP0001"))
        assertNull(EpgInfoRules.image("javascript:alert(1)"))
        val long = EpgInfoRules.summary("palavra ".repeat(200))!!
        assertTrue(long.length <= EpgInfoRules.MAX_DESCRIPTION)
        assertTrue(long.endsWith("…"))
        assertNull(EpgInfoRules.of(null, null, null, null))
        assertEquals("S2 E5 · Drama", EpgInfoRules.line(EpgInfo(category = "Drama", episode = "S2 E5")))
    }
}
