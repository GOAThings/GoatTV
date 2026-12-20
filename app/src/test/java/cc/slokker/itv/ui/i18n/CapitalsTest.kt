package cc.slokker.itv.ui.i18n

import org.junit.Assert.assertEquals
import org.junit.Test

class CapitalsTest {
    @Test
    fun `greek capitals have no accents and other languages keep theirs`() {
        assertEquals("ΗΧΟΣ", "Ήχος".capitals())
        assertEquals("ΥΠΟΤΙΤΛΟΙ", "Υπότιτλοι".capitals())
        assertEquals("ΠΛΑΪΝΑ ΚΟΥΜΠΙΑ", "Πλαϊνά κουμπιά".capitals())
        assertEquals("DŹWIĘK", "Dźwięk".capitals())
        assertEquals("ÎNREGISTRĂRI", "Înregistrări".capitals())
        assertEquals("ІНТЕРФЕЙС", "Інтерфейс".capitals())
    }
}
