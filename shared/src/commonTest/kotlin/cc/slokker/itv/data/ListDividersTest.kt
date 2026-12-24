package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListDividersTest {
    @Test
    fun `sinais dos dois lados sao um separador`() {
        for (name in listOf("##### 4K ᵁᴴᴰ ³⁸⁴⁰ᴾ #####", "--- SPORT ---", "▬▬ PORTUGAL ▬▬", "== UK ==", "★★★ KIDS ★★★", "-----", " ## NEWS ## ")) assertTrue(ListDividers.isDivider(name), name)
    }

    @Test
    fun `um canal nao e um separador`() {
        for (name in listOf("RTP 1", "Canal+", "CANAL+ ++", "|PT| SIC", "UK: SKY ONE", "TV 5 MONDE -", "4K| ELEVEN", "* SPORT TV 1", "#1 MUSIC", "Rai 1 +1", "")) assertFalse(ListDividers.isDivider(name), name)
    }
}
