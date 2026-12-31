package cc.slokker.itv.data.stalker

import cc.slokker.itv.data.BadJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StalkerChannelsTest {
    private val endpoint = "http://p:88/portal.php"

    /** Entrega [text] aos bocados de [size] caracteres, como a rede. */
    private fun input(text: String, size: Int): (CharArray) -> Int {
        var at = 0
        return { buf ->
            val n = minOf(size, buf.size, text.length - at)
            for (i in 0 until n) buf[i] = text[at + i]
            at += n
            if (n == 0) -1 else n
        }
    }

    private fun read(text: String, into: StalkerChannels = StalkerChannels { "Canal $it" }, size: Int = 7) = into.read(input(text, size), endpoint) to into.list

    @Test
    fun channelsAsAPortalSendsThem() {
        val answer = """{"js":{"total_items":"3","max_page_items":14,"selected_item":0,"data":[
            {"id":"7","name":" Kana\u0142 1 ","number":"5","cmd":"ffmpeg http:\/\/localhost\/ch\/7_","tv_genre_id":"2","logo":"\/logos\/7.png","xmltv_id":"k.pl","enable_tv_archive":1,"tv_archive_duration":168,"epg":[],"cmds":[{"id":"1","url":"outro"}]},
            {"id":8,"name":"","number":null,"cmds":[{"id":"8","x":{"y":["]"]},"url":"auto http:\/\/cdn\/8"},{"url":"segundo"}],"open":{"data":[1]}},
            {"id":"9","name":"sem comando","cmds":[]}, 42]},"text":"generated in: 0.1s"}"""
        for (size in listOf(1, 7, 100_000)) {
            val (page, list) = read(answer, size = size)
            assertEquals(4, page.rows)
            assertEquals(3, page.total)
            assertEquals(14, page.perPage)
            assertEquals(listOf("7", "8"), list.map { it.key })
            val a = list[0]
            assertEquals("Kanał 1", a.name)
            assertEquals(5, a.num)
            assertEquals("ffmpeg http://localhost/ch/7_", a.url)
            assertEquals("http://p:88/logos/7.png", a.logo)
            assertEquals("2", a.categoryId)
            assertEquals("k.pl", a.epgId)
            assertEquals(7, a.archiveDays)
            val b = list[1]
            assertEquals("Canal 8", b.name)
            assertEquals("auto http://cdn/8", b.url)
            assertEquals(2, b.num)
            assertEquals(1, b.uid)
        }
    }

    @Test
    fun theListStraightInJs() {
        val (page, list) = read("""{"js":[{"id":"1","cmd":"x"},{"id":"2","cmd":"y"}],"text":""}""")
        assertEquals(listOf("1", "2"), list.map { it.key })
        assertEquals(2, page.perPage)
        assertTrue(page.last(1))
    }

    @Test
    fun pagesJoinWithoutRepeating() {
        val all = StalkerChannels { it }
        read("""{"js":{"data":[{"id":"1","name":"A","cmd":"a"},{"id":"2","name":"B","cmd":"b"}]}}""", all)
        val (page, list) = read("""{"js":{"data":[{"id":"2","name":"outro","cmd":"c"},{"id":"3","name":"C","cmd":"d"}],"total_items":25,"max_page_items":10}}""", all)
        assertEquals(listOf("A", "B", "C"), list.map { it.name })
        assertEquals(listOf(0, 1, 2), list.map { it.uid })
        assertEquals(listOf(false, false, true), listOf(1, 2, 3).map(page::last))
    }

    @Test
    fun nothingThere() {
        for (empty in listOf("""{"js":[]}""", """{"js":{}}""", """{"js":null}""", """{"js":false}""", """{"js":{"data":[]}}""", """{"js":{"data":false,"total_items":0}}""")) {
            val (page, list) = read(empty)
            assertTrue(list.isEmpty(), empty)
            assertTrue(page.last(1), empty)
            assertEquals(false, page.refused, empty)
        }
    }

    @Test
    fun refusedToken() {
        for (no in listOf("Authorization failed.", " authorization failed", """{"js":[],"text":"Authorization failed."}""", """{"text":"Authorization failed"}""")) {
            assertTrue(read(no).first.refused, no)
            assertTrue(read(no, size = 1).first.refused, no)
        }
        // Um canal com esse nome não é uma recusa.
        val (page, list) = read("""{"js":[{"id":"1","name":"Authorization failed","cmd":"x"}]}""")
        assertEquals(false, page.refused)
        assertEquals(1, list.size)
    }

    @Test
    fun notAPortal() {
        for (bad in listOf("", "<html>404</html>", "[]", """{"user_info":{}}""", """{"js":{"data":[{"id":"1","cmd":"x"},{"id":"2",""", """{"js":[{"id":"1"}""")) {
            assertFailsWith<BadJson>(bad) { read(bad) }
        }
    }

    @Test
    fun saysHowManyArrived() {
        val arrived = ArrayList<Int>()
        val answer = "{\"js\":[" + (1..1200).joinToString(",") { """{"id":"$it","cmd":"x"}""" } + "]}"
        val all = StalkerChannels { it }
        all.read(input(answer, 1000), endpoint) { arrived += it.size }
        assertEquals(listOf(500, 1000), arrived)
        assertEquals(1200, all.list.size)
        assertNull(all.list.first().logo)
    }
}
