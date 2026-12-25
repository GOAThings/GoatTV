package cc.slokker.itv.playback

import cc.slokker.itv.playback.HudButton.ADD_CHANNEL
import cc.slokker.itv.playback.HudButton.AUDIO
import cc.slokker.itv.playback.HudButton.BACKUP
import cc.slokker.itv.playback.HudButton.CHANGE_CHANNEL
import cc.slokker.itv.playback.HudButton.CHANNELS
import cc.slokker.itv.playback.HudButton.CLOSE_CHANNEL
import cc.slokker.itv.playback.HudButton.FAVORITE
import cc.slokker.itv.playback.HudButton.GO_LIVE
import cc.slokker.itv.playback.HudButton.GUIDE
import cc.slokker.itv.playback.HudButton.GUIDE_CHANNEL
import cc.slokker.itv.playback.HudButton.LAYOUT
import cc.slokker.itv.playback.HudButton.MORE
import cc.slokker.itv.playback.HudButton.PAUSE
import cc.slokker.itv.playback.HudButton.PICTURE_FIT
import cc.slokker.itv.playback.HudButton.RECORD
import cc.slokker.itv.playback.HudButton.RECORDINGS
import cc.slokker.itv.playback.HudButton.SAVE_PICTURE
import cc.slokker.itv.playback.HudButton.SEARCH
import cc.slokker.itv.playback.HudButton.SECOND_CHANNEL
import cc.slokker.itv.playback.HudButton.SETTINGS
import cc.slokker.itv.playback.HudButton.SLEEP
import cc.slokker.itv.playback.HudButton.START_OVER
import cc.slokker.itv.playback.HudButton.SUBTITLES
import cc.slokker.itv.playback.HudButton.SWAP
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HudRulesTest {
    private val live = HudState(canPause = true, offLive = false, canStartOver = true, canRecord = true)
    private val full = listOf(PAUSE, START_OVER, CHANNELS, GUIDE, RECORD, AUDIO, SUBTITLES, MORE)

    @Test
    fun theBarHasItsEightButtonsInOrder() {
        assertEquals(full, HudRules.bar(live))
    }

    @Test
    fun aButtonThatCanDoNothingIsLeftOut() {
        val plain = HudState(canPause = false, offLive = false, canStartOver = false, canRecord = false)
        assertEquals(listOf(CHANNELS, GUIDE, AUDIO, SUBTITLES, MORE), HudRules.bar(plain))
        assertEquals(full - START_OVER, HudRules.bar(live.copy(canStartOver = false)))
        assertEquals(full - RECORD, HudRules.bar(live.copy(canRecord = false)))
    }

    @Test
    fun whileAChannelOpensNoButtonMoves() {
        val opening = live.copy(canPause = false, canRecord = false, opening = true)
        assertEquals(full, HudRules.bar(opening))
        assertEquals(listOf(PAUSE, RECORD), full.filterNot { HudRules.ready(it, opening) })
        assertTrue(full.all { HudRules.ready(it, live) })
        // Um canal que já se está a gravar pode parar-se logo.
        assertTrue(HudRules.ready(RECORD, opening.copy(canRecord = true)))
        // Aberto e sem pausa do direto, saem.
        assertEquals(full - PAUSE - RECORD, HudRules.bar(opening.copy(opening = false)))
    }

    @Test
    fun goLiveTakesThePlaceOfStartOver() {
        assertEquals(listOf(PAUSE, GO_LIVE, CHANNELS, GUIDE, RECORD, AUDIO, SUBTITLES, MORE), HudRules.bar(live.copy(offLive = true)))
        // Também num canal sem catch-up (atrás do direto, pelo disco).
        assertEquals(GO_LIVE, HudRules.bar(live.copy(offLive = true, canStartOver = false))[1])
    }

    @Test
    fun theBarNeverHasMoreThanEight() {
        for (pause in listOf(true, false)) for (off in listOf(true, false)) for (over in listOf(true, false)) for (rec in listOf(true, false)) {
            val bar = HudRules.bar(HudState(pause, off, over, rec))
            assertTrue(bar.size in 5..8)
            assertEquals(bar.distinct(), bar)
        }
    }

    @Test
    fun theRestIsInMore() {
        assertEquals(listOf(FAVORITE, SEARCH, RECORDINGS, SECOND_CHANNEL, PICTURE_FIT, GUIDE_CHANNEL, SLEEP), HudRules.more(live))
        assertEquals(
            listOf(FAVORITE, SEARCH, RECORDINGS, SECOND_CHANNEL, PICTURE_FIT, BACKUP, GUIDE_CHANNEL, SLEEP, SAVE_PICTURE, SETTINGS),
            HudRules.more(live.copy(backup = true, canSavePicture = true, settings = true)),
        )
    }

    @Test
    fun withSeveralChannelsMoreHasTheirButtons() {
        val two = live.copy(canPause = false, canRecord = false, extras = 1)
        assertEquals(
            listOf(FAVORITE, SEARCH, RECORDINGS, SWAP, LAYOUT, ADD_CHANNEL, CHANGE_CHANNEL, CLOSE_CHANNEL, PICTURE_FIT, GUIDE_CHANNEL, SLEEP),
            HudRules.more(two),
        )
        assertFalse(ADD_CHANNEL in HudRules.more(two.copy(extras = 3, canAddChannel = false)))
    }

    @Test
    fun okTwicePausesAndNeverStartsOver() {
        assertEquals(PAUSE, HudRules.first(full))
        assertEquals(CHANNELS, HudRules.first(full - PAUSE))
    }

    // ---- O que cabe -------------------------------------------------------------------------------

    /** Cada ícone 10 e cada nome 50: com o espaço de 20 são 640 com todos os nomes; com o de 10, 560. */
    private val names = List(8) { 50f }

    private fun fit(width: Float, bar: List<HudButton> = full, names: List<Float> = this.names) = HudRules.fit(bar, names, 10f, width, 20f, 10f)

    private fun without(vararg buttons: HudButton) = full.map { it !in buttons }

    @Test
    fun withRoomEveryButtonHasItsName() {
        val f = fit(640f)
        assertFalse(f.tight)
        assertEquals(without(), f.named)
    }

    @Test
    fun firstTheGapsGetSmaller() {
        val f = fit(639f)
        assertTrue(f.tight)
        assertEquals(without(), f.named)
        assertEquals(without(), fit(560f).named)
    }

    @Test
    fun thenAudioSubtitlesAndMoreLoseTheirNames() {
        // Cinco nomes, e o lugar para o de um dos outros quando está escolhido: 160 + 250 + 50.
        assertEquals(without(AUDIO, SUBTITLES, MORE), fit(559f).named)
        assertEquals(without(AUDIO, SUBTITLES, MORE), fit(460f).named)
    }

    @Test
    fun withAFingerNoNameGrowsAndMoreOfThemFit() {
        fun fit(width: Float) = HudRules.fit(full, names, 10f, width, 20f, 10f, grows = false).named
        assertEquals(without(AUDIO, SUBTITLES, MORE), fit(410f))
        assertEquals(without(AUDIO, SUBTITLES, MORE, RECORD), fit(409f))
        assertEquals(without(*full.toTypedArray()), fit(160f))
    }

    @Test
    fun thenTheOthersFromTheRightAndThePauseLast() {
        assertEquals(without(AUDIO, SUBTITLES, MORE, RECORD), fit(459f).named)
        assertEquals(without(AUDIO, SUBTITLES, MORE, RECORD, GUIDE), fit(409f).named)
        assertEquals(without(AUDIO, SUBTITLES, MORE, RECORD, GUIDE, CHANNELS), fit(359f).named)
        assertEquals(without(AUDIO, SUBTITLES, MORE, RECORD, GUIDE, CHANNELS, START_OVER), fit(309f).named)
        assertEquals(without(*full.toTypedArray()), fit(259f).named)
        assertEquals(without(*full.toTypedArray()), fit(0f).named)
    }

    @Test
    fun aSelectedIconAlwaysHasRoomForItsName() {
        // Um nome comprido que ficou de fora conta na mesma: escolhido, a barra ainda cabe.
        val long = names.toMutableList().also { it[6] = 200f }
        for (width in 160..900 step 7) {
            val f = fit(width.toFloat(), names = long)
            val space = if (f.tight) 10f else 20f
            val shown = full.indices.filter { f.named[it] }.sumOf { long[it].toDouble() }
            val picked = full.indices.filter { !f.named[it] }.maxOfOrNull { long[it] } ?: 0f
            if (f.named.any { it }) assertTrue(8 * (10 + space) + shown + picked <= width, "$width")
        }
    }

    @Test
    fun aShortBarKeepsItsNamesLonger() {
        val bar = listOf(CHANNELS, GUIDE, AUDIO, SUBTITLES, MORE)
        assertEquals(List(5) { true }, fit(400f, bar, List(5) { 50f }).named)
        // Sem a pausa, quem guarda o nome até ao fim é o primeiro.
        assertEquals(listOf(true, false, false, false, false), fit(210f, bar, List(5) { 50f }).named)
    }

    // ---- Os canais por baixo da barra -------------------------------------------------------------

    @Test
    fun theLastWatchedComeFirstWithoutTheOnePlaying() {
        assertEquals(listOf("b", "c", "d"), HudRules.watchedLately(listOf("a", "b", "c", "d"), playing = "a", before = null))
        // O que está a dar pode ainda não contar como visto (acabou de abrir).
        assertEquals(listOf("a", "b"), HudRules.watchedLately(listOf("a", "b"), playing = "x", before = "a"))
        // Só se viu este canal, ou ainda nenhum: não há fila.
        assertEquals(emptyList(), HudRules.watchedLately(listOf("a"), playing = "a", before = null))
        assertEquals(emptyList(), HudRules.watchedLately(emptyList(), playing = "a", before = null))
    }

    @Test
    fun okTwiceGoesBackAndForth() {
        val recents = listOf("a", "b", "c", "d")
        // A dar o a: escolhe-se o c, e o a passa para o princípio; outra vez OK e é o c.
        assertEquals("a", HudRules.watchedLately(recents, playing = "c", before = "a").first())
        assertEquals("c", HudRules.watchedLately(recents, playing = "a", before = "c").first())
        // Também com um canal que se deixou logo (não chegou aos vistos), e sem mudar de sítio quando o novo lá chega.
        val row = HudRules.watchedLately(recents, playing = "b", before = "x")
        assertEquals(listOf("x", "a", "c", "d"), row)
        assertEquals(row, HudRules.watchedLately(listOf("b", "a", "c", "d"), playing = "b", before = "x"))
        // O de antes nunca é o que está a dar.
        assertEquals(listOf("b", "c", "d"), HudRules.watchedLately(recents, playing = "a", before = "a"))
    }

    @Test
    fun aRowOpensOnTheChannelBeforeOrOnTheNextOfTheGroup() {
        // Os vistos há pouco: o que está a dar não está na fila.
        assertEquals(0, HudRules.firstCard(-1, 5))
        assertEquals(0, HudRules.firstCard(-1, 1))
        // Os canais de um grupo.
        assertEquals(3, HudRules.firstCard(2, 10))
        assertEquals(9, HudRules.firstCard(9, 10))
        assertEquals(0, HudRules.firstCard(0, 1))
    }

    @Test
    fun theFocusComesBackToTheButtonSomethingCameOutOf() {
        val state = HudState(canPause = true, offLive = false, canStartOver = true, canRecord = true)
        val bar = HudRules.bar(state)
        // O "Mais" e tudo o que sai das linhas dele, o áudio, as legendas.
        for (button in bar) assertEquals(button, HudRules.focused(bar, last = button, moved = true))
        // Ao abrir, a pausa; também se ela chegar um instante depois do canal.
        assertEquals(HudButton.PAUSE, HudRules.focused(bar, last = null, moved = false))
        assertEquals(HudButton.PAUSE, HudRules.focused(bar, last = HudButton.CHANNELS, moved = false))
        // O botão saiu da barra entretanto.
        val without = HudRules.bar(state.copy(canPause = false, canStartOver = false, canRecord = false))
        assertEquals(HudButton.CHANNELS, HudRules.focused(without, last = HudButton.RECORD, moved = true))
        assertEquals(HudButton.MORE, HudRules.focused(without, last = HudButton.MORE, moved = true))
    }

    @Test
    fun aHeldKeyOnlyChoosesWhatWasOpenWhenItWentDown() {
        val keys = MenuKeys()
        val ok = 23L
        // Duas vezes seguidas: da segunda, o que ficou da primeira não conta.
        repeat(2) {
            assertEquals(KeyOwner.OTHERS, keys.owner(open = false, ok, down = true, repeats = 0))
            assertEquals(KeyOwner.OTHERS, keys.owner(open = false, ok, down = true, repeats = 5))
            // Abriu-se com o OK carregado: nem as repetições nem o largar escolhem nada.
            assertEquals(KeyOwner.NOBODY, keys.owner(open = true, ok, down = true, repeats = 6))
            assertEquals(KeyOwner.OTHERS, keys.owner(open = true, ok, down = false, repeats = 0))
            // Outra tecla, e depois o OK de propósito.
            assertEquals(KeyOwner.MENU, keys.owner(open = true, 20L, down = true, repeats = 0))
            assertEquals(KeyOwner.MENU, keys.owner(open = true, 20L, down = false, repeats = 0))
            assertEquals(KeyOwner.MENU, keys.owner(open = true, ok, down = true, repeats = 0))
            assertEquals(KeyOwner.MENU, keys.owner(open = true, ok, down = false, repeats = 0))
        }
    }

    @Test
    fun theStreamIsOneQuietLine() {
        assertEquals("1080p · 50 fps · 5.1", HudRules.streamLine(1080, 50f, "5.1", null))
        assertEquals("4K · 59.94 fps · Stereo · HDR10", HudRules.streamLine(2160, 59.94f, "Stereo", "HDR10"))
        assertEquals("720p · 29.97 fps", HudRules.streamLine(720, 29.97f, null, null))
        assertEquals("576p · 25 fps · Mono", HudRules.streamLine(576, 25f, "Mono", ""))
        // Uma rádio, e um canal ainda a abrir.
        assertEquals("Stereo", HudRules.streamLine(0, 0f, "Stereo", null))
        assertEquals("", HudRules.streamLine(0, 0f, null, null))
        assertEquals("1080p · 23.98 fps", HudRules.streamLine(1080, 23.976f, null, null))
    }
}
