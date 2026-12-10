package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OutageRulesTest {
    @Test
    fun aBusyAccountAfterADropIsNotTheSource() {
        // Outro aparelho ficou com a única ligação, ou o fornecedor todo está em baixo.
        for (code in listOf(403, 406, 458, 503, 509, 401, 429, 456, 500, 502)) assertTrue(OutageRules.dropNotTheSource(code), "$code")
        // Só este canal (ou nada se sabe): conta contra a fonte.
        for (code in listOf(null, 404, 410, 400)) assertFalse(OutageRules.dropNotTheSource(code), "$code")
    }

    @Test
    fun theGraceCoversTheReconnectWait() {
        assertEquals(30_000L, OutageRules.dropGraceMs(3_000))
        assertEquals(75_000L, OutageRules.dropGraceMs(60_000))
    }
}
