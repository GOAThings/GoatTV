package cc.slokker.itv.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class NowShownTest {
    @Test
    fun aLiveChannelHasItsNameAndItsProgramme() {
        assertEquals(NowShown("Lumen Cinema", "Sintel", past = false), NowShown.of("Lumen Cinema", "Sintel", null, null))
        assertEquals(NowShown("Lumen Cinema", null, past = false), NowShown.of("Lumen Cinema", null, null, null))
    }

    /** O canal que ficou por baixo não se diz, nem o programa que lá está a dar. */
    @Test
    fun aRecordingHasItsOwn() {
        assertEquals(NowShown("Meadow", "Agent 327", past = true), NowShown.of("Lumen Cinema", "Sintel", "Meadow", "Agent 327"))
        for (none in listOf(null, "", " ")) assertEquals(NowShown("Meadow", null, past = true), NowShown.of("Lumen Cinema", "Sintel", "Meadow", none))
        // Um programa que já deu, do próprio canal.
        assertEquals(NowShown("Lumen Cinema", "Spring", past = true), NowShown.of("Lumen Cinema", "Sintel", "Lumen Cinema", "Spring"))
    }
}
