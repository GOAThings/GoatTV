package cc.slokker.itv.ui.theme

import cc.slokker.itv.data.from
import cc.slokker.itv.data.put
import cc.slokker.itv.data.removePlaylist
import cc.slokker.itv.data.Prefs
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentTest {
    /** Uma cor nova nas Definições sem o id em Prefs voltava sozinha ao padrão (Prefs.from não a aceitava). */
    @Test
    fun `every accent the settings offer is one prefs accepts, in the same order`() {
        assertEquals(Prefs.Accents.IDS, Accent.ALL.map { it.id })
        for (id in Prefs.Accents.IDS) {
            assertEquals(id, Prefs.from(JsonObject().apply { addProperty(Prefs.Key.ACCENT, id) }).accent)
        }
        assertEquals(Accent.ALL.first(), Accent.byId("nope"))
    }

    /** As cores de destaque são para o escuro: "Reordenar" em dourado não se lia no fundo claro. */
    @Test
    fun `every accent can be read in the light look, and stays as it is in the dark ones`() {
        try {
            for (id in Prefs.Accents.IDS) {
                Looks.use(Prefs.AppColors.LIGHT)
                Looks.accent(id).let { for (c in listOf(it.start, it.end)) assertTrue("$id $c", Looks.contrast(c, Looks.now.background) >= 3.2f) }
                Looks.use(Prefs.AppColors.BLACK)
                if (id != Prefs.Accents.DEFAULT) assertEquals(Accent.byId(id), Looks.accent(id))
            }
        } finally {
            Looks.use(Prefs.AppColors.SYSTEM)
        }
    }

    /** "Guardar" em branco por cima do destaque branco não se lia. */
    @Test
    fun `what is written on any accent can be read`() {
        for (id in Prefs.Accents.IDS) Accent.byId(id).let { assertTrue(id, Looks.contrast(it.start, Looks.onAccent(it)) >= 2f) }
        assertEquals(androidx.compose.ui.graphics.Color.White, Looks.onAccent(Accent.ALL.first()))
    }
}
