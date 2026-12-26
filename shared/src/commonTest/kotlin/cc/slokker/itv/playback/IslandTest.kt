package cc.slokker.itv.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IslandTest {
    private val island = Island()

    /** O que se vê, de [from] a [to], com as horas em que mudou ("0:tuning 900:-"), a perguntar só quando a ilha diz que vale a pena. */
    private fun run(from: Long, to: Long): String {
        val seen = ArrayList<String>()
        var last: String? = "?"
        var now = from
        while (now <= to) {
            val look = island.look(now)
            val big = look.big ?: "-"
            if (big != last) seen += "$now:$big"
            last = big
            now = look.next ?: break
        }
        return seen.joinToString(" ")
    }

    @Test
    fun `um aviso fica o tempo dele e sai`() {
        island.say("favorite", 25, 1_000)
        assertEquals("1000:favorite 4100:-", run(1_000, 60_000))
    }

    @Test
    fun `uma frase comprida fica mais tempo mas nunca demais`() {
        assertEquals(2_600, Island.stay(10))
        assertEquals(2_600, Island.stay(30))
        assertEquals(3_500, Island.stay(50))
        assertEquals(5_000, Island.stay(400))
    }

    @Test
    fun `o mesmo aviso outra vez muda no sitio e recomeca o tempo`() {
        island.say("aspect", 12, 0)
        assertEquals("aspect", island.look(0).big)
        island.say("aspect", 12, 2_000)
        assertEquals("aspect", island.look(2_000).big)
        assertEquals("2000:aspect 5100:-", run(2_000, 60_000))
    }

    @Test
    fun `os avisos passam por ordem e o que esta a frente da lugar depressa`() {
        island.say("a", 10, 0)
        island.say("b", 10, 100)
        island.say("c", 10, 200)
        assertEquals("200:a 1400:b 2600:c 5700:-", run(200, 60_000))
    }

    @Test
    fun `um aviso que esperou demais ja nao se mostra`() {
        island.put("switch", IslandKind.QUESTION, 0)
        island.look(0)
        island.say("late", 10, 1_000)
        assertEquals("switch", island.look(1_000).big)
        island.finish("switch", 12_000)
        assertNull(island.look(12_000).big)
    }

    @Test
    fun `sintonizar so aparece se demorar`() {
        island.put("connection", IslandKind.TUNING, 0)
        assertEquals(IslandLook(null, false, 350), island.look(0))
        island.finish("connection", 300)
        assertEquals(IslandLook(), island.look(300))
        assertEquals("300:-", run(300, 60_000))
    }

    @Test
    fun `passar canais depressa nao pisca`() {
        for (zap in 0 until 10) {
            island.put("connection", IslandKind.TUNING, zap * 300L)
            assertNull(island.look(zap * 300L).big)
            assertNull(island.look(zap * 300L + 299).big)
        }
        // O último é o que se vê, contado a partir dele.
        assertEquals("2700:- 3050:connection", run(2_700, 20_000))
    }

    @Test
    fun `depois de aparecer sintonizar fica pelo menos um bocado`() {
        island.put("connection", IslandKind.TUNING, 0)
        assertEquals("connection", island.look(350).big)
        island.finish("connection", 400)
        assertEquals("400:connection 950:-", run(400, 60_000))
    }

    @Test
    fun `outro canal com a ilha a vista muda no sitio`() {
        island.put("connection", IslandKind.TUNING, 0)
        island.look(400)
        island.put("connection", IslandKind.TUNING, 1_000)
        assertEquals("connection", island.look(1_000).big)
    }

    @Test
    fun `o canal que voltou deixa o visto um instante`() {
        island.put("connection", IslandKind.RECONNECTING, 0)
        assertEquals("connection", island.look(350).big)
        island.finish("connection", 5_000, Island.BACK_MS)
        assertEquals("5000:connection 6400:-", run(5_000, 60_000))
    }

    @Test
    fun `voltou e caiu outra vez continua no sitio`() {
        island.put("connection", IslandKind.RECONNECTING, 0)
        island.look(350)
        island.finish("connection", 5_000, Island.BACK_MS)
        island.put("connection", IslandKind.RECONNECTING, 5_500)
        assertEquals("connection", island.look(9_000).big)
    }

    @Test
    fun `um aviso passa por cima de sintonizar que depois volta`() {
        island.put("connection", IslandKind.TUNING, 0)
        island.look(350)
        island.say("favorite", 10, 500)
        assertEquals("500:favorite 3600:connection", run(500, 60_000))
    }

    @Test
    fun `enquanto o canal volta um aviso espera um instante e depois ve-se`() {
        island.put("connection", IslandKind.RECONNECTING, 0)
        island.look(350)
        island.say("exit", 24, 500)
        assertEquals("500:connection 1550:exit 4650:connection", run(500, 60_000))
        // Já se viu bem: o seguinte vê-se logo.
        island.say("exit", 24, 30_000)
        assertEquals("exit", island.look(30_000).big)
    }

    @Test
    fun `o canal que cai deixa ler o aviso que estava e passa a frente`() {
        island.say("favorite", 10, 0)
        island.look(0)
        island.put("connection", IslandKind.RECONNECTING, 200)
        assertEquals("200:favorite 1200:connection", run(200, 60_000))
    }

    @Test
    fun `uma pergunta passa logo a frente de tudo`() {
        island.put("connection", IslandKind.RECONNECTING, 0)
        island.look(350)
        island.say("favorite", 10, 400)
        island.put("switch", IslandKind.QUESTION, 500)
        assertEquals("switch", island.look(500).big)
        island.finish("switch", 900)
        assertEquals("connection", island.look(900).big)
    }

    @Test
    fun `o que ja acabou nao volta depois de lhe passarem a frente`() {
        island.put("number", IslandKind.NUMBER, 0)
        island.look(0)
        island.finish("number", 1_000, stay = 400)
        assertEquals("number", island.look(1_000).big)
        island.put("switch", IslandKind.QUESTION, 1_100)
        assertEquals("switch", island.look(1_100).big)
        island.finish("switch", 1_200)
        assertNull(island.look(1_200).big)
    }

    @Test
    fun `por ordem de importancia`() {
        IslandKind.entries.filter { it != IslandKind.NOTICE }.reversed().forEachIndexed { i, kind ->
            island.put(kind.name, kind, 0)
            assertEquals(kind.name, island.look(1_000L + i).big)
        }
    }

    @Test
    fun `uma versao nova da lugar a um aviso e volta`() {
        island.put("update", IslandKind.UPDATE, 0)
        assertEquals("update", island.look(0).big)
        island.say("favorite", 10, 100)
        assertEquals("100:favorite 3200:update", run(100, 60_000))
    }

    @Test
    fun `as pequenas saem sozinhas e voltam com um aviso`() {
        island.stir(0)
        assertEquals(IslandLook(null, true, 10_000), island.look(0))
        assertEquals(IslandLook(null, false, null), island.look(10_000))
        island.say("favorite", 10, 60_000)
        assertTrue(island.look(60_000).small)
        // Contam-se a partir de quando o aviso saiu.
        val gone = island.look(63_100)
        assertEquals(IslandLook(null, true, 73_100), gone)
        assertFalse(island.look(73_100).small)
    }

    @Test
    fun `durante a abertura nao se ve nada e os avisos esperam`() {
        island.hush(true, 0)
        island.say("subscription", 40, 100)
        island.put("connection", IslandKind.TUNING, 100)
        assertEquals(IslandLook(), island.look(9_000).copy(next = null))
        island.hush(false, 12_000)
        assertEquals("subscription", island.look(12_000).big)
    }

    @Test
    fun `com um menu aberto os avisos esperam por ele mas uma pergunta nao`() {
        island.hold(true, 0)
        island.say("favourite", 20, 100)
        island.put("trouble", IslandKind.CARD, 100)
        assertEquals(IslandLook(), island.look(200).copy(next = null))
        assertFalse(island.asks)
        island.put("pin", IslandKind.QUESTION, 300)
        assertEquals("pin", island.look(300).big)
        assertTrue(island.asks)
        island.finish("pin", 1_000)
        assertNull(island.look(1_000).big)
        // Fechado o menu, o que esperou ainda se diz, por muito que ele tenha estado aberto.
        island.finish("trouble", 11_000)
        island.hold(false, 12_000)
        assertEquals("favourite", island.look(12_000).big)
        // Durante a abertura nem as perguntas.
        island.hush(true, 13_000)
        island.put("pin", IslandKind.QUESTION, 13_000)
        assertNull(island.look(13_000).big)
    }

    @Test
    fun `um canal que nao abre deixa passar os avisos e volta`() {
        island.put("connection", IslandKind.FAILED, 0)
        assertEquals("connection", island.look(0).big)
        // Há muito tempo assim: "Voltar outra vez para sair" vê-se logo, e o canal volta depois dele.
        island.say("exit", 25, 60_000)
        assertEquals("60000:exit 63100:connection", run(60_000, 90_000))
        // Acabou de o dizer: primeiro lê-se.
        island.put("other", IslandKind.FAILED, 100_000)
        island.finish("connection", 100_000)
        island.look(100_000)
        island.say("star", 25, 100_100)
        assertEquals("100100:other 101200:star 104300:other", run(100_100, 130_000))
        // Um lembrete e o número que se escreve passam-lhe à frente; uma versão nova espera, e um cartão também.
        island.put("update", IslandKind.UPDATE, 140_000)
        island.put("card", IslandKind.CARD, 140_000)
        assertEquals("other", island.look(140_000).big)
        island.put("number", IslandKind.NUMBER, 141_000)
        assertEquals("number", island.look(141_000).big)
        island.put("due", IslandKind.REMINDER, 142_000)
        assertEquals("due", island.look(142_000).big)
        island.finish("number", 143_000)
        island.finish("due", 143_000)
        island.finish("other", 143_000)
        assertEquals("card", island.look(143_000).big)
    }

    @Test
    fun `de duas perguntas ve-se a ultima e a outra volta depois`() {
        island.put("planned", IslandKind.QUESTION, 0)
        assertEquals("planned", island.look(0).big)
        island.put("pin", IslandKind.QUESTION, 5_000)
        assertEquals("pin", island.look(5_000).big)
        assertEquals(listOf("planned"), island.beneath)
        // Os segundos da de baixo continuam a contar, sem a trazer para a frente.
        island.put("planned", IslandKind.QUESTION, 6_000)
        assertEquals("pin", island.look(6_000).big)
        island.finish("pin", 7_000)
        assertEquals("planned", island.look(7_000).big)
        assertEquals(emptyList(), island.beneath)
        // O último minuto do temporizador, com o PIN aberto antes dele.
        island.finish("planned", 8_000)
        island.put("pin", IslandKind.QUESTION, 8_000)
        island.put("sleep", IslandKind.QUESTION, 9_000)
        assertEquals("sleep", island.look(9_000).big)
        island.finish("sleep", 10_000)
        assertEquals("pin", island.look(10_000).big)
        // Com um menu aberto num telemóvel, o mesmo.
        island.hold(true, 11_000)
        island.put("switch", IslandKind.QUESTION, 11_000)
        assertEquals("switch", island.look(11_000).big)
    }

    @Test
    fun `o titulo de uma frase com o nome no fim`() {
        assertEquals("Recording saved", Island.title("Recording saved: Night News", "Night News"))
        assertEquals("Enregistrement terminé", Island.title("Enregistrement terminé : Journal", "Journal"))
        assertEquals("録画を保存しました", Island.title("録画を保存しました：ニュース", "ニュース"))
        assertNull(Island.title("Night News added to favourites", "Night News"))
        assertNull(Island.title("Recording saved", ""))
        assertNull(Island.title(": News", "News"))
    }

    @Test
    fun `um canal que vem de uma lista ve-se logo e fica o bastante`() {
        island.arrive(2_000)
        island.put("connection", IslandKind.TUNING, 0)
        assertEquals("connection", island.look(0).big)
        // Abriu num instante: a ilha não desaparece ao pousar.
        island.finish("connection", 200, 300)
        assertEquals("connection", island.look(1_999).big)
        assertNull(island.look(2_000).big)
        // O próximo, sem lista, volta a esperar.
        island.put("connection", IslandKind.TUNING, 3_000)
        assertNull(island.look(3_100).big)
        assertEquals("connection", island.look(3_000 + Island.DELAY_MS).big)
    }

    @Test
    fun `as setas andam pelos botoes de um cartao`() {
        // Três numa linha e um por baixo do primeiro.
        val xs = listOf(60, 190, 300, 70)
        val ys = listOf(0, 0, 0, 41)
        fun go(from: Int, dx: Int = 0, dy: Int = 0) = Island.button(xs, ys, from, dx, dy)
        assertEquals(1, go(0, dx = 1))
        assertEquals(3, go(2, dx = 1))
        assertEquals(-1, go(3, dx = 1))
        assertEquals(-1, go(0, dx = -1))
        assertEquals(3, go(2, dy = 1))
        assertEquals(0, go(3, dy = -1))
        assertEquals(-1, go(0, dy = -1))
        assertEquals(-1, go(3, dy = 1))
        // Dois lado a lado: para cima e para baixo não há nada; sem se saber onde estão, também não.
        assertEquals(-1, Island.button(listOf(60, 190), listOf(0, 0), 0, 0, 1))
        assertEquals(-1, Island.button(emptyList(), emptyList(), 0, 1, 0))
    }

    @Test
    fun `o pescoco existe perto e parte-se ao longe`() {
        val near = assertNotNull(Island.neck(0f, 0f, 28f, 45f, 0f, 15f, 1f))
        assertEquals(16, near.size)
        // Simétrico: um lado é o espelho do outro.
        assertEquals(near[0], near[14], 0.001f)
        assertEquals(near[1], -near[15], 0.001f)
        assertEquals(near[6], near[8], 0.001f)
        assertEquals(near[7], -near[9], 0.001f)
        // Vai de uma gota à outra.
        assertTrue(near[0] < near[6])
        assertNull(Island.neck(0f, 0f, 28f, 80f, 0f, 15f, 1f))
        assertNull(Island.neck(0f, 0f, 28f, 5f, 0f, 15f, 1f))
        assertNull(Island.neck(0f, 0f, 28f, 45f, 0f, 15f, 0f))
    }

    @Test
    fun `do nome do canal para a procura de outra fonte a ilha nao fecha`() {
        island.put("zap", IslandKind.TUNING, 0)
        assertEquals("350:zap", run(350, 1_000))
        // Não abriu: o nome espera um instante pelo que se vai dizer, e o que vem a seguir não espera para se mostrar.
        island.finish("zap", 1_200, Island.HAND_MS)
        island.look(1_200)
        island.put("connection", IslandKind.TUNING, 1_230)
        assertEquals("1230:zap 1400:connection", run(1_230, 5_000))
        // Com a ilha fechada continua a esperar para ver se demora.
        island.finish("connection", 6_000)
        assertNull(island.look(6_000).big)
        island.put("connection", IslandKind.TUNING, 6_010)
        assertEquals("6010:- 6360:connection", run(6_010, 9_000))
    }
}
