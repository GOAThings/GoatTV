package cc.slokker.itv.ui.settings

import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.state.TestStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {
    private val s: Strings = TestStrings.install()
    private val defaults = SettingValues(Prefs(), null)

    private fun tv(page: TvPage) = SettingsCatalog.tv(page).map { (section, rows) -> section to rows.map { it.key } }
    private fun phone(page: PhonePage) = SettingsCatalog.phone(page).map { (section, rows) -> section to rows.map { it.key } }

    @Test
    fun `every setting is listed once and has a place`() {
        val all = SettingsCatalog.ALL
        assertEquals(all.size, all.toSet().size)
        all.forEach { assertTrue("$it não aparece em nenhuma plataforma", it.tv != null || it.phone != null) }
    }

    @Test
    fun `no two rows share a position on the same page`() {
        val tv = SettingsCatalog.ALL.mapNotNull { st -> st.tv?.let { Triple(it.page, it.section, it.order) to st } }
        val phone = SettingsCatalog.ALL.mapNotNull { st -> st.phone?.let { Triple(it.page, it.section, it.order) to st } }
        for (placed in listOf(tv, phone)) {
            val clash = placed.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
            assertEquals("posições repetidas: $clash", emptyMap<Any, Any>(), clash)
        }
    }

    @Test
    fun `with auto frame rate only the original opening and none can be chosen`() {
        val on = Prefs(opening = Prefs.Openings.DOORS, afr = true, afrMode = Prefs.AfrMode.ALWAYS)
        val limit = SettingsCatalog.OPENING.limit!!(on, s)!!
        assertEquals(setOf<Any?>(Prefs.Openings.ORIGINAL, Prefs.Openings.OFF), limit.options)
        assertTrue(SettingsCatalog.OPENING.read(SettingValues(on, null)) in limit.options)
        assertEquals(null, SettingsCatalog.OPENING.limit!!(Prefs(), s))
    }

    @Test
    fun `keys are real Prefs keys`() {
        val prefKeys = Prefs.Key::class.java.declaredFields.filter { it.type == String::class.java }.map { it.get(null) as String }.toSet()
        // "format" é o formato preferido (fora das Prefs); "visible_groups" é só uma linha que abre outra página;
        // "record_storage" é deste aparelho (não vai para a conta).
        val others = setOf(SettingsCatalog.STREAM_FORMAT.key, SettingsCatalog.VISIBLE_GROUPS.key, SettingsCatalog.PICTURE_RESET.key, SettingsCatalog.FAILOVERS_CLEAR.key, SettingsCatalog.RECORD_STORAGE.key)
        SettingsCatalog.ALL.filter { it.key !in others }.forEach { assertTrue("${it.key} não é uma Prefs.Key", it.key in prefKeys) }
    }

    @Test
    fun `the default value of every choice is one of its options`() {
        SettingsCatalog.ALL.filterIsInstance<Setting.Choice>().forEach { c ->
            val value = c.read(defaults)
            assertTrue("${c.key}: $value não está nas opções", c.options(s).any { it.first == value })
            assertTrue("${c.key}: $value não está nas opções do telemóvel", c.phoneOptions(s).any { it.first == value })
        }
    }

    @Test
    fun `the TV pages keep their rows and order`() {
        val k = Prefs.Key
        assertEquals(
            listOf(
                TvSection.MAIN to listOf(k.TIMESHIFT, k.PROTECT_PAUSED, k.FREEZE_FRAME),
                TvSection.AUDIO to listOf(k.AUDIO_LANGUAGE, k.AUDIO_PASSTHROUGH, k.SURROUND_DEFAULT, k.AUDIO_DELAY, k.AUDIO_DELAY_AUTO, k.AUDIO_LEVEL, k.AUDIO_VOICES),
                TvSection.SUBTITLES to listOf(k.SUBTITLE_LANGUAGE, k.SUBTITLE_SIZE, k.SUBTITLE_STYLE, k.SUBTITLE_POSITION),
                TvSection.RECORDINGS to listOf(k.RECORD_PADDING_BEFORE, k.RECORD_PADDING_AFTER, k.RECORD_KEEP_DAYS, "record_storage"),
            ),
            tv(TvPage.PLAYBACK),
        )
        assertEquals(
            listOf(
                TvSection.MAIN to listOf(
                    k.ASPECT, k.AUTO_CROP, k.DEINTERLACE, k.AFR, k.AFR_FALLBACK, k.HDR,
                    k.PICTURE_BRIGHTNESS, k.PICTURE_CONTRAST, k.PICTURE_SATURATION, k.PICTURE_SHARPNESS, k.UPSCALE, "picture_reset",
                ),
            ),
            tv(TvPage.PICTURE),
        )
        assertEquals(
            listOf(
                TvSection.MAIN to listOf(k.BUFFER, k.HLS_QUALITY, k.RECONNECT_SECONDS, "failovers_clear"),
                TvSection.ADVANCED to listOf("format", k.DECODER, k.AUDIO_DECODER, k.USER_AGENT),
            ),
            tv(TvPage.CONNECTION),
        )
        assertEquals(
            listOf(TvSection.MAIN to listOf(k.STARTUP, k.SORT, k.FAVORITE_LISTS_ON, k.SHOW_NUMBERS, k.SHOW_LOGOS, k.LOGO_SOURCE, k.EPG_IN_LIST)),
            tv(TvPage.CHANNELS),
        )
        assertEquals(listOf(TvSection.MAIN to listOf(k.AUTO_START, k.EXIT_CONFIRM, k.IDLE_STOP)), tv(TvPage.GENERAL))
        assertEquals(listOf(TvSection.MAIN to listOf(k.UP_DOWN, k.REVERSE_ZAP, k.ZAP_DELAY, k.INFO_SECONDS, k.HUD_RECENTS, k.BACK_ACTION, k.KEY_RED, k.KEY_GREEN, k.KEY_YELLOW, k.KEY_BLUE)), tv(TvPage.ZAPPING))
        assertEquals(
            listOf(
                TvSection.LANGUAGE_TEXT to listOf(k.LANGUAGE, k.UI_SCALE, k.TEXT_SIZE),
                TvSection.PANELS_COLOUR to listOf(k.PANEL_STYLE, k.BESIDE_COLOR, k.SIDE_BUTTONS, k.PANEL_WIDTH, k.ACCENT, k.SELECTOR_STYLE, k.OUTLINE_COLOR, k.GLASS_BLUR, k.GLASS_OPACITY, k.GUIDE_STYLE, k.GUIDE_COLOR, k.OPENING, k.PANEL_TIMEOUT),
            ),
            tv(TvPage.APPEARANCE),
        )
        assertEquals(listOf(TvSection.MAIN to listOf(k.EPG_REFRESH, k.EPG_OFFSET, k.CATCHUP_OFFSET, k.EPG_PAST_HOURS, k.EPG_FUTURE_HOURS, k.REMINDER_SWITCH)), tv(TvPage.GUIDE))
    }

    @Test
    fun `the phone pages keep their rows and order`() {
        val k = Prefs.Key
        assertEquals(
            listOf(
                PhoneSection.PICTURE_SOUND to listOf(k.ASPECT, k.AUTO_CROP, k.PIP_ENABLED, k.BACKGROUND_AUDIO, k.AUDIO_LANGUAGE, k.SURROUND_DEFAULT, k.AUDIO_DELAY, k.AUDIO_DELAY_AUTO, k.AUDIO_LEVEL, k.AUDIO_VOICES),
                PhoneSection.PICTURE to listOf(k.PICTURE_BRIGHTNESS, k.PICTURE_CONTRAST, k.PICTURE_SATURATION, k.PICTURE_SHARPNESS, k.UPSCALE, "picture_reset"),
                PhoneSection.SUBTITLES to listOf(k.SUBTITLE_LANGUAGE, k.SUBTITLE_SIZE, k.SUBTITLE_STYLE, k.SUBTITLE_POSITION),
                PhoneSection.CONNECTION to listOf(k.BUFFER, k.HLS_QUALITY, k.MOBILE_DATA_QUALITY, k.RECONNECT_SECONDS, "failovers_clear", k.TIMESHIFT, k.PROTECT_PAUSED, k.ZAP_DELAY, k.IDLE_STOP),
                PhoneSection.ADVANCED to listOf("format", k.DECODER, k.DEINTERLACE, k.AUDIO_DECODER, k.USER_AGENT),
                PhoneSection.RECORDINGS to listOf(k.RECORD_PADDING_BEFORE, k.RECORD_PADDING_AFTER, k.RECORD_KEEP_DAYS, "record_storage"),
            ),
            phone(PhonePage.PLAYBACK),
        )
        assertEquals(
            listOf(PhoneSection.MAIN to listOf(k.PHONE_STARTUP, k.SORT, k.SHOW_NUMBERS, k.SHOW_LOGOS, k.EPG_IN_LIST, k.LOGO_SOURCE, "visible_groups", k.FAVORITE_LISTS_ON)),
            phone(PhonePage.CHANNELS),
        )
        assertEquals(listOf(PhoneSection.MAIN to listOf(k.EPG_REFRESH, k.PLAYLIST_REFRESH, k.EPG_OFFSET, k.CATCHUP_OFFSET, k.EPG_PAST_HOURS, k.EPG_FUTURE_HOURS, k.REMINDER_SWITCH)), phone(PhonePage.GUIDE))
        assertEquals(listOf(PhoneSection.MAIN to listOf(k.LANGUAGE, k.ACCENT)), phone(PhonePage.APPEARANCE))
    }

    @Test
    fun `which platform has each setting is written down`() {
        val tvOnly = SettingsCatalog.ALL.filter { it.phone == null }.map { it.key }.toSet()
        val phoneOnly = SettingsCatalog.ALL.filter { it.tv == null }.map { it.key }.toSet()
        assertTrue(Prefs.Key.AFR in tvOnly && Prefs.Key.AFR_FALLBACK in tvOnly && Prefs.Key.HDR in tvOnly && Prefs.Key.UI_SCALE in tvOnly)
        // A fila por baixo da barra do player só existe nas TVs.
        assertTrue(Prefs.Key.HUD_RECENTS in tvOnly)
        // O atraso ao mudar de canal vale nos dois (o telemóvel também muda de canal a deslizar).
        assertTrue(SettingsCatalog.ZAP_DELAY.tv != null && SettingsCatalog.ZAP_DELAY.phone != null)
        assertEquals(setOf(Prefs.Key.PIP_ENABLED, Prefs.Key.BACKGROUND_AUDIO, Prefs.Key.MOBILE_DATA_QUALITY, Prefs.Key.PHONE_STARTUP, Prefs.Key.PLAYLIST_REFRESH, "visible_groups"), phoneOnly)
    }

    @Test
    fun `labels read the current value and the offset texts differ on purpose`() {
        val values = SettingValues(Prefs(buffer = Prefs.Buffer.LARGE, epgOffsetMin = 90), StreamFormat.HLS)
        assertEquals("HLS (m3u8)", SettingsCatalog.STREAM_FORMAT.label(s, values))
        assertEquals(s.bufferLarge, SettingsCatalog.BUFFER.label(s, values))
        // O automático é o padrão e a primeira opção.
        assertEquals(Prefs.Buffer.AUTO, SettingsCatalog.BUFFER.options(s).first().first)
        assertEquals(s.bufferAuto, SettingsCatalog.BUFFER.label(s, SettingValues(Prefs(), StreamFormat.HLS)))
        assertEquals("+90 min", SettingsCatalog.EPG_OFFSET.label(s, values, phone = true))
        assertNotEquals(SettingsCatalog.EPG_OFFSET.label(s, values), SettingsCatalog.EPG_OFFSET.label(s, values, phone = true))
        assertEquals(s.auto, SettingsCatalog.STREAM_FORMAT.label(s, defaults))
    }
}
