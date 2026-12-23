package cc.slokker.itv.ui.tablet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** As imagens do cartão "Continuar": o nome não diz o que são, e só ficam as últimas. */
class LastPicturesTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `the file name says neither the playlist nor the channel`() {
        val name = LastPictures.fileName("minha-lista", "canal-1")
        assertTrue(name.matches(Regex("[0-9a-f]{24}\\.jpg")))
        assertFalse(name.contains("lista") || name.contains("canal"))
        assertEquals(name, LastPictures.fileName("minha-lista", "canal-1"))
        // A chave de um canal repete-se de lista para lista.
        assertNotEquals(name, LastPictures.fileName("outra-lista", "canal-1"))
        assertNotEquals(name, LastPictures.fileName("minha-lista", "canal-2"))
    }

    @Test
    fun `only the latest pictures stay`() {
        val folder = temp.newFolder("last-pictures")
        for (i in 1..LastPictures.LIMIT + 5) folder.resolve("$i.jpg").apply { writeText("x"); setLastModified(i * 10_000L) }
        LastPictures.prune(folder)
        assertEquals((6..LastPictures.LIMIT + 5).map { "$it.jpg" }.toSet(), folder.list()!!.toSet())
        LastPictures.prune(folder.resolve("nada"))
    }
}
