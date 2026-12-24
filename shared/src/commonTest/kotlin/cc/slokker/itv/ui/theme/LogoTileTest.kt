package cc.slokker.itv.ui.theme

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LogoTileTest {
    /** Letras com estas cores e a parte que cada uma tem do logótipo (em cem), como na cópia pequena de um a sério. */
    private fun letters(vararg shares: Pair<Int, Int>): LogoTile {
        val colors = shares.flatMap { (color, share) -> List(share) { color } }
        // Uma coluna sim, outra não: letras, e não uma caixa.
        val w = 32
        val h = (colors.size + 15) / 16
        val pixels = IntArray(w * h)
        colors.forEachIndexed { i, c -> pixels[i % h * w + i / h * 2] = 0xFF000000.toInt() or c }
        return assertNotNull(LogoTile.of(pixels, w, h))
    }

    @Test
    fun `letras quase da cor do mosaico ficam em grafite`() {
        val logos = mapOf(
            "ODISSEIA" to letters(0xA33870 to 30, 0x5E4593 to 27, 0xDF2B50 to 26, 0x394DA7 to 14, 0x823E81 to 3),
            "ZAP VIVA" to letters(0x007DC5 to 55, 0xE95B31 to 15, 0xD1D82F to 11, 0x0EA489 to 11, 0x08A3FE to 8),
            "V+ TVI" to letters(
                0xAE4A91 to 18, 0x9355AB to 11, 0x714FEA to 10, 0xD4386C to 9, 0x5772E9 to 7, 0xEB374B to 8, 0x8C47C8 to 6, 0x3A97E7 to 5, 0x4789E4 to 5,
                0x4B8BDB to 4, 0x30A4E8 to 3, 0x8362B6 to 3, 0xC54178 to 4, 0x9D549E to 2, 0xC33986 to 3, 0xDE3B5B to 2,
            ),
            "TVCINE TOP" to letters(0x1BAA63 to 64, 0xFFFFFF to 36),
            "TVCINE ACTION" to letters(0xD22027 to 82, 0xFFFFFF to 18),
        )
        for ((name, tile) in logos) {
            assertEquals(LogoTile.GRAPHITE, tile.color, name)
            assertEquals(LogoInk.OWN, tile.ink, name)
        }
        // Com letras claras, a cor dele continua a ser o mosaico (a STAR CRIME: branco e azul vivo).
        val clear = letters(0xFFFFFF to 78, 0x1FA8E8 to 22)
        assertEquals(LogoInk.OWN, clear.ink)
        assertTrue(clear.color != LogoTile.GRAPHITE && clear.color != LogoTile.LIGHT)
    }

    private val none = 0x00000000
    private val white = 0xFFFFFF
    private val black = 0x000000

    /** Uma imagem de 32 × 18: [at] diz a cor de cada ponto (null: transparente). */
    private fun tile(width: Int = 32, height: Int = 18, at: (Int, Int) -> Int?): LogoTile? =
        LogoTile.of(IntArray(width * height) { i -> at(i % width, i / width)?.let { 0xFF000000.toInt() or it } ?: none }, width, height)

    /** Letras: riscas ao alto, com espaço entre elas e margens à volta. */
    private fun letters(x: Int, y: Int) = x in 4..27 && y in 4..13 && x % 4 < 2

    private fun assertNear(expected: Int, actual: Int, off: Int = 12) {
        for (shift in listOf(16, 8, 0)) {
            assertTrue(abs(((expected ushr shift) and 0xFF) - ((actual ushr shift) and 0xFF)) <= off, "$expected != $actual")
        }
    }

    @Test
    fun `de uma cor so fica em branco num mosaico dessa cor`() {
        val blue = assertNotNull(tile { x, y -> if (letters(x, y)) 0x1660E0 else null })
        assertEquals(LogoInk.WHITE, blue.ink)
        assertNear(0x1C64E0, blue.color)
        // Uma cor berrante baixa um pouco, e uma quase preta sobe até se ver.
        assertNear(0xED1C1C, assertNotNull(tile { x, y -> if (letters(x, y)) 0xFF0000 else null }).color)
        assertTrue((assertNotNull(tile { x, y -> if (letters(x, y)) 0x0A1450 else null }).color and 0xFF) > 0xA0)
    }

    @Test
    fun `de uma cor clara fica em preto`() {
        val yellow = assertNotNull(tile { x, y -> if (letters(x, y)) 0xF3DF1C else null })
        assertEquals(LogoInk.BLACK, yellow.ink)
        assertNear(0xEDDA1C, yellow.color)
        assertEquals(LogoInk.WHITE, assertNotNull(tile { x, y -> if (letters(x, y)) 0xF0811A else null }).ink)
    }

    @Test
    fun `branco cinzento e preto ficam em branco em grafite`() {
        for (color in listOf(white, 0x8A8A8A, black)) {
            val tile = assertNotNull(tile { x, y -> if (letters(x, y)) color else null })
            assertEquals(LogoInk.WHITE, tile.ink)
            assertEquals(LogoTile.GRAPHITE, tile.color)
        }
        // Com um pormenor de cor, ou sombreado, fica como é.
        val accent = assertNotNull(tile { x, y -> if (letters(x, y)) (if (x < 6) 0xE0202A else white) else null })
        assertEquals(LogoInk.OWN, accent.ink)
        assertEquals(LogoTile.GRAPHITE, accent.color)
        assertEquals(LogoInk.OWN, assertNotNull(tile { x, y -> if (letters(x, y)) (if (y < 9) white else 0x909090) else null }).ink)
    }

    @Test
    fun `de varias cores fica como e num tom profundo da principal`() {
        val blue = assertNotNull(tile { x, y -> if (letters(x, y)) (if (y < 10) 0x2E7BFF else white) else null })
        assertEquals(LogoInk.OWN, blue.ink)
        val (r, g, b) = listOf(16, 8, 0).map { (blue.color ushr it) and 0xFF }
        assertTrue(b in 70..100 && b > g && g > r, "azul profundo: $r $g $b")
        // Laranja, amarelo e castanho ficavam cor de lama.
        val orange = assertNotNull(tile { x, y -> if (letters(x, y)) (if (y < 10) 0xFF8A10 else white) else null })
        assertEquals(LogoInk.OWN, orange.ink)
        assertEquals(LogoTile.GRAPHITE, orange.color)
        // Dois tons da mesma cor também são duas cores: a forma sozinha perdia o desenho.
        assertEquals(LogoInk.OWN, assertNotNull(tile { x, y -> if (letters(x, y)) (if (y < 9) 0x2E9BFF else 0x0A2A70) else null }).ink)
    }

    @Test
    fun `letras escuras ao pe de uma cor pedem um mosaico claro`() {
        val dark = assertNotNull(tile { x, y -> if (letters(x, y)) (if (x < 12) 0xF0C818 else 0x1A2434) else null })
        assertEquals(LogoInk.OWN, dark.ink)
        assertEquals(LogoTile.LIGHT, dark.color)
    }

    @Test
    fun `uma caixa enche o mosaico com a cor da borda`() {
        val box = assertNotNull(tile { x, y -> if (letters(x, y)) white else 0xC40F2C })
        assertEquals(LogoTile(0xC40F2C, LogoInk.BOX), box)
        // Com os cantos redondos e margens à volta: conta só a caixa.
        val round = assertNotNull(tile { x, y ->
            if (x !in 6..25 || y !in 3..14 || (x == 6 || x == 25) && (y == 3 || y == 14)) null else if (x in 12..18 && y in 6..10) white else 0x118A60
        })
        assertEquals(LogoInk.BOX, round.ink)
        assertEquals(0x118A60, round.color)
        assertEquals(6 / 32f, round.left)
        assertEquals(26 / 32f, round.right)
        // Uma imagem com um degradê cobre-o todo; muito comprida, não.
        fun fade(x: Int) = (x * 7).let { (it shl 16) or (it shl 8) or it }
        assertEquals(LogoInk.COVER, assertNotNull(tile { x, _ -> fade(x) }).ink)
        assertEquals(LogoInk.BOX, assertNotNull(tile(32, 8) { x, _ -> fade(x) }).ink)
    }

    @Test
    fun `desenha-se so a parte onde ha alguma coisa`() {
        val tile = assertNotNull(tile { x, y -> if (x in 10..19 && y in 6..11 && (x + y) % 2 == 0) 0x1660E0 else null })
        assertEquals(9.5f / 32, tile.left)
        assertEquals(20.5f / 32, tile.right)
        assertEquals(5.5f / 18, tile.top)
        assertEquals(12.5f / 18, tile.bottom)
    }

    @Test
    fun `sem logotipo le-se o nome curto ou as iniciais`() {
        val names = mapOf(
            "SIC" to "SIC", "RTP 1" to "RTP1", "RTP1" to "RTP1", "BBC One" to "BBC O", "SIC NOTICIAS HD" to "SIC N", "CNN Portugal" to "CNN P", "V+ TVI" to "VT", "The Movies" to "TM", "Fox Life" to "FL", "Fox" to "FOX", "Eurosport" to "EU", "Extra Sports" to "ES", "No Guide Two" to "NGT",
            "PT: Eurosport HD" to "EU", "Canal 11" to "C11", "24 Kitchen" to "24K", "Sport TV 1 FHD" to "ST1", "##### NEWS #####" to "NE",
            "Россия 1" to "Р1", "قناة الجزيرة" to "قا", "HD" to "HD", "###" to "##", "" to "",
        )
        for ((name, expected) in names) assertEquals(expected, LogoTile.initials(name), name)
    }

    @Test
    fun `sem nada que se veja e como nao haver logotipo`() {
        assertNull(tile { _, _ -> null })
        assertNull(LogoTile.of(IntArray(0), 0, 0))
        assertNull(LogoTile.of(IntArray(10), 32, 18))
        assertNull(LogoTile.of(IntArray(32 * 18) { 0x40FFFFFF }, 32, 18))
    }
}
