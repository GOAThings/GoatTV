package cc.slokker.itv.data

import android.content.ContextWrapper
import cc.slokker.itv.data.api.ConfigResponse
import cc.slokker.itv.data.epg.AccountGuide
import cc.slokker.itv.data.epg.XmltvGuide
import cc.slokker.itv.data.m3u.M3uParser
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O que fica gravado e o que se partilha com o site e a Apple TV, tal como é hoje. Os ficheiros são o Gson das classes
 * (o Gson ignora a nulidade do Kotlin): mudar o nome de um campo perde os dados de quem já tem a app, sem erro nenhum.
 * Se um destes testes falhar, o formato mudou: é preciso ler o antigo também, não mudar o teste.
 */
class PersistedFormatTest {

    private val dir: File = Files.createTempDirectory("goattv-formats").toFile()
    private val context = object : ContextWrapper(null) {
        override fun getFilesDir(): File = dir
    }
    private val gson = Gson() // o do AppContainer

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    // ---- LocalStore: local/config.json (a única cópia das listas de quem não tem conta) ----

    @Test
    fun `local config reads today's file and writes it back the same`() = runBlocking {
        val fixture = fixture("local_config.json")
        File(dir, "local").mkdirs()
        File(dir, "local/config.json").writeText(fixture)
        val store = LocalStore(context, gson)
        val config = store.load()

        val playlists = config.playlists.orEmpty()
        assertEquals(listOf("local1a2b3c4d5e6f7a8b", "local2", "local3"), playlists.map { it.id })
        assertEquals(listOf("xtream", "m3u", "stalker"), playlists.map { it.type })
        assertEquals("http://xtream.example.com/epg.xml", playlists[0].epgUrl)
        assertEquals("pass1", playlists[0].password)
        assertEquals("http://m3u.example.com/list.m3u", playlists[1].url)
        // Os campos Stalker ficam em camelCase no ficheiro (não têm @SerializedName).
        with(playlists[2]) {
            assertEquals("00:1A:79:12:34:56", username)
            assertEquals(listOf("SN123", "DEV1", "DEV2", "SIG"), listOf(serial, deviceId, deviceId2, signature))
        }
        assertNull(playlists[0].indexHash)
        val settings = config.settings!!.asJsonObject
        assertEquals("mint", Prefs.from(settings).accent)
        assertEquals("local2", settings.get("last_playlist").asString)
        assertEquals(listOf("101", "102"), config.favorites!!.asJsonObject.getAsJsonArray("local1a2b3c4d5e6f7a8b").map { it.asString })

        store.save(config)
        assertJsonEquals(fixture, File(dir, "local/config.json").readText())
    }

    @Test
    fun `local config that can't be read is kept aside, not overwritten`() = runBlocking {
        File(dir, "local").mkdirs()
        val broken = "{\"playlists\": [{\"id\": \"local1\", \"type\": \"m3u\"" // cortado a meio
        File(dir, "local/config.json").writeText(broken)
        val store = LocalStore(context, gson)

        val config = store.load()
        assertTrue(config.playlists.orEmpty().isEmpty())
        store.save(config.copy(settings = JsonObject().apply { addProperty("accent", "gold") }))

        val aside = File(dir, "local").listFiles()!!.filter { it.name.startsWith("config.json.bad") }
        assertEquals(1, aside.size)
        assertEquals(broken, aside.single().readText())
        assertEquals("gold", JsonParser.parseString(File(dir, "local/config.json").readText()).asJsonObject.getAsJsonObject("settings").get("accent").asString)
    }

    @Test
    fun `local config that does not exist starts empty`() = runBlocking {
        val config = LocalStore(context, gson).load()
        assertTrue(config.playlists.orEmpty().isEmpty())
        assertNull(config.settings)
        assertTrue(File(dir, "local").listFiles().orEmpty().isEmpty())
    }

    // ---- CacheStore: cache/*.json.gz ----

    @Test
    fun `cached account config reads today's file and writes it back the same`() = runBlocking {
        val fixture = fixture("account_config.json")
        writeGz("config.json.gz", fixture)
        val cache = CacheStore(context, gson)
        val config = cache.loadConfig()!!
        assertEquals("user123", config.user?.id)
        assertEquals("Sala", config.device?.name)
        assertEquals(7L, config.settingsRev)
        assertEquals("ea9f8cc27edc2e37f03ba70062966b66b503be16", config.playlists!![0].indexHash)
        assertNull(config.playlists[1].indexHash)
        assertEquals("http://m3u.example.com/epg.xml", config.playlists[1].epgUrl)
        assertEquals(setOf("pl1:9"), Prefs.from(config.settings!!.asJsonObject).lockedGroups)

        cache.saveConfig(config)
        assertJsonEquals(fixture, readGz("config.json.gz"))
    }

    @Test
    fun `cached playlist reads today's file and writes it back the same`() = runBlocking {
        val fixture = fixture("playlist.json")
        // O nome do ficheiro só leva as letras e os números do id.
        writeGz("playlist_p1.json.gz", fixture)
        val cache = CacheStore(context, gson)
        val playlist = Playlist("p-1", PlaylistType.XTREAM, "Fornecedor", server = "http://xtream.example.com", username = "u", password = "p")
        val content = cache.loadPlaylist(playlist)!!
        assertEquals(listOf(Category("1", "Notícias"), Category("Outros", "Outros")), content.categories)
        assertEquals(
            Channel(0, "101", 1, "RTP 1", "http://logos.example.com/rtp1.png", "1", streamId = "101", epgId = "rtp1.pt", archiveDays = 3),
            content.channels[0],
        )
        assertEquals(Channel(1, "102", 2, "Canal ç", null, "Outros", streamId = "102"), content.channels[1])
        assertEquals(XtreamAccount(1, "Active", setOf("ts", "m3u8"), "Europe/Lisbon"), content.account)
        assertEquals("http://xtream.example.com/xmltv.php?username=u&password=p", content.guideUrl)
        assertEquals(1761300000000L, content.fetchedAt)
        // Outros dados da lista (outra palavra-passe): a cache não serve.
        assertNull(cache.loadPlaylist(playlist.copy(password = "other")))

        // Grava-se no formato de agora (CacheFormat), o de antes sai, e lê-se igual.
        cache.savePlaylist(content)
        assertEquals(listOf("playlist_p1.bin"), File(dir, "cache").list()!!.toList())
        assertTrue(cache.loadPlaylist(playlist)!!.sameAs(content))
        assertEquals(1761300000000L, cache.loadPlaylist(playlist)!!.fetchedAt)
        assertNull(cache.loadPlaylist(playlist.copy(password = "other")))
    }

    @Test
    fun `a packed playlist keeps every field of its channels`() = runBlocking {
        val playlist = Playlist("m-1", PlaylistType.M3U, "Lista", url = "http://m3u.example.com/list.m3u")
        val channels = listOf(
            Channel(0, "a", 1, "RTP 1 ç 🐐", "http://l/1.png", "g1"),
            Channel(1, "b", -5, "", null, "g2", "77", "http://s/2.ts", "VLC", "http://ref/", "b.pt", 7, "append", "?utc={utc}", true, mapOf("Cookie" to "x=1; y=2"), StreamDrm(StreamDrm.CLEARKEY, mapOf("00" to "11"), "http://lic/", mapOf("A" to "B"))),
            Channel(2, "c", 900_000, "x".repeat(70_000), "http://l/1.png", "g1", radio = true),
        )
        val content = PlaylistContent(playlist, listOf(Category("g1", "Um"), Category("g2", "")), channels, XtreamAccount(2, "Active", setOf("ts"), "Europe/Lisbon", 99L, true), "http://g/epg.xml", 123L)
        val cache = CacheStore(context, gson)
        cache.savePlaylist(content)
        val read = cache.loadPlaylist(playlist)!!
        assertEquals(channels, read.channels)
        assertTrue(read.sameAs(content))
        assertEquals(123L, read.fetchedAt)

        // Verificada igual: muda só a hora.
        assertTrue(cache.touchPlaylist("m-1", 456L))
        assertEquals(456L, cache.loadPlaylist(playlist)!!.fetchedAt)
        assertTrue(cache.loadPlaylist(playlist)!!.sameAs(content))
        assertTrue(!cache.touchPlaylist("outra", 456L))

        // Um ficheiro cortado a meio não abre (volta-se a descarregar), e não rebenta.
        val file = File(dir, "cache/playlist_m1.bin")
        val whole = file.readBytes()
        for (n in listOf(0, 3, 12, 40, whole.size / 2, whole.size - 6)) {
            file.writeBytes(whole.copyOf(n))
            assertNull("$n", cache.loadPlaylist(playlist))
        }
    }

    @Test
    fun `a packed guide opens channel by channel like the one it was made of`() {
        val r = java.util.Random(3)
        val guide = (0 until 300).associate { c ->
            var at = 1_761_300_000_000L + r.nextInt(3_600_000)
            "canal $c" to List(r.nextInt(40)) {
                val end = at + 60_000L * (1 + r.nextInt(200))
                val info = if (r.nextInt(3) == 0) EpgInfo("Descrição ${r.nextInt(50)}".takeIf { r.nextBoolean() }, "Drama".takeIf { r.nextBoolean() }, "S1 E${r.nextInt(9)}".takeIf { r.nextBoolean() }, "http://i/${r.nextInt(9)}.jpg".takeIf { r.nextBoolean() } ?: "http://i/x.jpg") else null
                EpgEntry("Título ${r.nextInt(80)}", at, end, info).also { at = end + if (r.nextInt(4) == 0) 30_000L else 0L }
            }
        }
        val packed = cc.slokker.itv.data.epg.PackedProgrammes.of(guide)
        assertEquals(guide.size, packed.size)
        for ((k, v) in guide) assertEquals(v, packed[k])
        assertEquals(guide, packed.entries.associate { it.key to it.value })
        assertNull(packed["outro"])
    }

    /** O guia que uma versão antiga gravou, com os horários repetidos uns por cima dos outros: fica um só, sem esperar pelo próximo. */
    @Test
    fun `a saved guide with two schedules of a channel is read as one`() = runBlocking {
        val url = "http://x/g.xml"
        val at = 1_761_300_000_000L
        fun entry(title: String, from: Int, to: Int) = """{"title":"$title","startMs":${at + from * 60_000L},"endMs":${at + to * 60_000L}}"""
        val list = listOf(entry("A", 0, 30), entry("B", 2, 32), entry("C", 30, 60), entry("D", 32, 62), entry("E", 60, 90))
        writeGz("epg_p1.json.gz", """{"version":1,"playlistId":"p-1","guide":{"url":"$url","fetchedAt":$at,"programmes":{"um":[${list.joinToString(",")}]},"names":{}}}""")
        val guide = CacheStore(context, gson).loadGuide("p-1", url)!!
        assertEquals(listOf("A", "C", "E"), guide.programmes["um"]!!.map { it.title })
    }

    /** Os campos do catch-up das listas M3U (fase 6) são novos e opcionais: a lista de antes lê-se igual (acima). */
    @Test
    fun `cached m3u playlist keeps the catch-up fields`() = runBlocking {
        val fixture = fixture("playlist_m3u.json")
        writeGz("playlist_m1.json.gz", fixture)
        val cache = CacheStore(context, gson)
        val playlist = Playlist("m-1", PlaylistType.M3U, "Lista", url = "http://m3u.example.com/list.m3u")
        val content = cache.loadPlaylist(playlist)!!
        assertEquals(listOf(null, "default", "xc"), content.channels.map { it.catchupType })
        assertEquals(listOf(0, 7, 3), content.channels.map { it.archiveDays })
        assertEquals("http://archive.example.com/sic.ts?utc={utc}&lutc={lutc}", content.channels[1].catchupSource)
        assertNull(content.channels[2].catchupSource)
        cache.savePlaylist(content)
        assertEquals(content.channels, cache.loadPlaylist(playlist)!!.channels)
    }

    @Test
    fun `cached playlist from before fetchedAt counts as old`() = runBlocking {
        val old = JsonParser.parseString(fixture("playlist.json")).asJsonObject.apply { remove("fetchedAt") }
        writeGz("playlist_p1.json.gz", old.toString())
        val playlist = Playlist("p-1", PlaylistType.XTREAM, "Fornecedor", server = "http://xtream.example.com", username = "u", password = "p")
        assertEquals(0L, CacheStore(context, gson).loadPlaylist(playlist)!!.fetchedAt)
    }

    @Test
    fun `cached guides and reminders read today's files and write them back the same`() = runBlocking {
        val cache = CacheStore(context, gson)
        val url = "http://xtream.example.com/xmltv.php?username=u&password=p"

        val guide = fixture("guide.json")
        writeGz("epg_p1.json.gz", guide)
        val xmltv: XmltvGuide = cache.loadGuide("p-1", url)!!
        assertEquals(listOf(EpgEntry("Telejornal", 1761300000000L, 1761303600000L)), xmltv.programmes["rtp1.pt"])
        assertEquals("rtp1.pt", xmltv.names["rtp1"])
        assertNull(cache.loadGuide("p-1", "http://other.example.com/epg.xml"))
        // Ao ler o de antes, fica logo no formato de agora.
        assertTrue(!File(dir, "cache/epg_p1.json.gz").exists())
        val again = cache.loadGuide("p-1", url)!!
        assertEquals(xmltv.programmes, again.programmes)
        assertEquals(xmltv.names, again.names)
        assertEquals(xmltv.fetchedAt, again.fetchedAt)
        assertNull(cache.loadGuide("p-1", "http://other.example.com/epg.xml"))

        val account = fixture("account_guide.json")
        writeGz("epg_account_p1.json.gz", account)
        val accountGuide: AccountGuide = cache.loadAccountGuide("p-1")!!
        assertEquals("\"v5\"", accountGuide.etag)
        assertEquals(listOf(EpgEntry("Telejornal", 1761300000000L, 1761303600000L)), accountGuide.programmes["101"])
        assertTrue(!File(dir, "cache/epg_account_p1.json.gz").exists())
        val accountAgain = cache.loadAccountGuide("p-1")!!
        assertEquals("\"v5\"", accountAgain.etag)
        assertEquals(accountGuide.programmes, accountAgain.programmes)
        assertEquals(accountGuide.fetchedAt, accountAgain.fetchedAt)

        val reminders = fixture("reminders.json")
        writeGz("reminders.json.gz", reminders)
        val loaded = cache.loadReminders()
        assertEquals(listOf(Reminder("p-1", "101", "RTP 1", "Telejornal", 1761300000000L)), loaded)
        cache.saveReminders(loaded)
        assertJsonEquals(reminders, readGz("reminders.json.gz"))
    }

    @Test
    fun `removing a playlist deletes its channels and all its guides`() = runBlocking {
        val names = { id: String -> listOf("playlist_$id", "epg_$id", "epg_${id}extra", "epg_account_$id").flatMap { listOf("$it.json.gz", "$it.bin") } }
        (names("p1") + names("p2")).forEach { writeGz(it, "{}") }
        CacheStore(context, gson).removePlaylist("p-1")
        assertEquals(names("p2").sorted(), File(dir, "cache").list()!!.sorted())
    }

    // ---- settings da conta (iguais no site e na Apple TV) ----

    /** Cada campo de [Prefs]: a chave JSON e um valor diferente do padrão, na forma que o AppViewModel grava. */
    private val samples: Map<String, Pair<String, Any>> = mapOf(
        "engine" to (Prefs.Key.ENGINE to Prefs.Engine.VLC),
        "buffer" to (Prefs.Key.BUFFER to Prefs.Buffer.LARGE),
        "decoder" to (Prefs.Key.DECODER to Prefs.Decoder.SOFTWARE),
        "deinterlace" to (Prefs.Key.DEINTERLACE to Prefs.Deinterlace.OFF),
        "audioDelayMs" to (Prefs.Key.AUDIO_DELAY to 150),
        "audioLevel" to (Prefs.Key.AUDIO_LEVEL to Prefs.AudioLevel.NIGHT),
        "audioDelayAuto" to (Prefs.Key.AUDIO_DELAY_AUTO to false),
        "audioVoices" to (Prefs.Key.AUDIO_VOICES to Prefs.AudioVoices.ON),
        "pictureBrightness" to (Prefs.Key.PICTURE_BRIGHTNESS to 2),
        "pictureContrast" to (Prefs.Key.PICTURE_CONTRAST to -3),
        "pictureSaturation" to (Prefs.Key.PICTURE_SATURATION to 4),
        "pictureSharpness" to (Prefs.Key.PICTURE_SHARPNESS to 5),
        "upscale" to (Prefs.Key.UPSCALE to Prefs.Upscale.AI),
        "reminderSwitch" to (Prefs.Key.REMINDER_SWITCH to true),
        "epgPastHours" to (Prefs.Key.EPG_PAST_HOURS to 72),
        "epgFutureHours" to (Prefs.Key.EPG_FUTURE_HOURS to 168),
        "keyRed" to (Prefs.Key.KEY_RED to Prefs.KeyAction.SEARCH),
        "keyGreen" to (Prefs.Key.KEY_GREEN to Prefs.KeyAction.NONE),
        "keyYellow" to (Prefs.Key.KEY_YELLOW to Prefs.KeyAction.FAVORITE),
        "keyBlue" to (Prefs.Key.KEY_BLUE to Prefs.KeyAction.SLEEP),
        "sideButtons" to (Prefs.Key.SIDE_BUTTONS to listOf(Prefs.SideButtons.REFRESH_GUIDE, Prefs.SideButtons.playlist("p2"), Prefs.KeyAction.PREVIOUS)),
        "aspect" to (Prefs.Key.ASPECT to Prefs.Aspect.ZOOM),
        "freezeFrame" to (Prefs.Key.FREEZE_FRAME to false),
        "autoCrop" to (Prefs.Key.AUTO_CROP to true),
        "reconnectSeconds" to (Prefs.Key.RECONNECT_SECONDS to 10),
        "afr" to (Prefs.Key.AFR to true),
        "afrMode" to (Prefs.Key.AFR_MODE to Prefs.AfrMode.START),
        "afrFallback" to (Prefs.Key.AFR_FALLBACK to Prefs.AfrFallback.HZ50),
        "audioPassthrough" to (Prefs.Key.AUDIO_PASSTHROUGH to false),
        "surroundDefault" to (Prefs.Key.SURROUND_DEFAULT to true),
        "pipEnabled" to (Prefs.Key.PIP_ENABLED to true),
        "backgroundAudio" to (Prefs.Key.BACKGROUND_AUDIO to true),
        "audioDecoder" to (Prefs.Key.AUDIO_DECODER to Prefs.Decoder.SOFTWARE),
        "hdr" to (Prefs.Key.HDR to Prefs.Hdr.SDR),
        "hlsQuality" to (Prefs.Key.HLS_QUALITY to Prefs.HlsQuality.DATA_SAVER),
        "mobileDataQuality" to (Prefs.Key.MOBILE_DATA_QUALITY to Prefs.MobileDataQuality.SAME),
        "idleStop" to (Prefs.Key.IDLE_STOP to Prefs.IdleStop.H4),
        "netGraph" to (Prefs.Key.NET_GRAPH to true),
        "netWarnings" to (Prefs.Key.NET_WARNINGS to false),
        "timeshift" to (Prefs.Key.TIMESHIFT to false),
        "protectPaused" to (Prefs.Key.PROTECT_PAUSED to false),
        "userAgent" to (Prefs.Key.USER_AGENT to "VLC/3.0"),
        "streamFormat" to (Prefs.Key.STREAM_FORMAT to "m3u8"),
        "autoStart" to (Prefs.Key.AUTO_START to true),
        "exitConfirm" to (Prefs.Key.EXIT_CONFIRM to false),
        "accent" to (Prefs.Key.ACCENT to "sunset"),
        "glassOpacity" to (Prefs.Key.GLASS_OPACITY to 35),
        "glassBlur" to (Prefs.Key.GLASS_BLUR to true),
        "showFavoritesGroup" to (Prefs.Key.SHOW_FAVORITES_GROUP to false),
        "showAllGroup" to (Prefs.Key.SHOW_ALL_GROUP to false),
        "showRecentGroup" to (Prefs.Key.SHOW_RECENT_GROUP to false),
        "hiddenGroups" to (Prefs.Key.HIDDEN_GROUPS to listOf("p1:7", "p1:Outros")),
        "groupOrder" to (Prefs.Key.GROUP_ORDER to mapOf("p1" to listOf("3", "1"))),
        "groupCountries" to (Prefs.Key.GROUP_COUNTRIES to mapOf("p1" to listOf("pt", "none"))),
        "hiddenChannels" to (Prefs.Key.HIDDEN_CHANNELS to listOf("p1:101")),
        "channelOrder" to (Prefs.Key.CHANNEL_ORDER to mapOf("p1:1" to listOf("102", "101"))),
        "upDown" to (Prefs.Key.UP_DOWN to Prefs.UpDown.LIST),
        "reverseZap" to (Prefs.Key.REVERSE_ZAP to true),
        "zapDelayMs" to (Prefs.Key.ZAP_DELAY to 1_000),
        "infoSeconds" to (Prefs.Key.INFO_SECONDS to 8),
        "hudRecents" to (Prefs.Key.HUD_RECENTS to false),
        "startup" to (Prefs.Key.STARTUP to Prefs.Startup.LIST),
        "phoneStartup" to (Prefs.Key.PHONE_STARTUP to Prefs.PhoneStartup.LAST),
        "backAction" to (Prefs.Key.BACK_ACTION to Prefs.BackAction.EXIT),
        "showNumbers" to (Prefs.Key.SHOW_NUMBERS to false),
        "showLogos" to (Prefs.Key.SHOW_LOGOS to false),
        "logoSource" to (Prefs.Key.LOGO_SOURCE to "pt"),
        "channelLogos" to (Prefs.Key.CHANNEL_LOGOS to mapOf("p1:101" to "https://logos.example.com/rtp1.png", "p1:102" to "")),
        "extraEpg" to (Prefs.Key.EXTRA_EPG to mapOf("p1" to "https://epg.example.com/extra.xml")),
        "mergeVariants" to (Prefs.Key.MERGE_VARIANTS to mapOf("p1" to true)),
        "nameRules" to (Prefs.Key.NAME_RULES to mapOf("p1" to listOf(mapOf("find" to "PT: ", "replace" to ""), mapOf("find" to "ᴴᴰ", "replace" to "HD")))),
        "groupRules" to (Prefs.Key.GROUP_RULES to mapOf("p1" to listOf(mapOf("find" to "PT | ", "replace" to "")))),
        "channelNames" to (Prefs.Key.CHANNEL_NAMES to mapOf("p1:101" to "RTP 1")),
        "backupPlaylist" to (Prefs.Key.BACKUP_PLAYLIST to mapOf("p1" to "p2")),
        "backupChannels" to (Prefs.Key.BACKUP_CHANNELS to mapOf("p1:101" to "2001", "p1:102" to "off", "p1:103" to listOf("2001", "main:104"))),
        "backupMode" to (Prefs.Key.BACKUP_MODE to mapOf("p1" to "manual")),
        "outlineColor" to (Prefs.Key.OUTLINE_COLOR to "pink"),
        "selectorStyle" to (Prefs.Key.SELECTOR_STYLE to Prefs.SelectorStyles.OUTLINE),
        "listStyle" to (Prefs.Key.LIST_STYLE to Prefs.ListStyles.BESIDE),
        "besideColor" to (Prefs.Key.BESIDE_COLOR to true),
        "guideStyle" to (Prefs.Key.GUIDE_STYLE to Prefs.GuideStyles.STAGE),
        "guideColor" to (Prefs.Key.GUIDE_COLOR to Prefs.GuideColors.GREY),
        "appColors" to (Prefs.Key.APP_COLORS to Prefs.AppColors.NAVY),
        "opening" to (Prefs.Key.OPENING to Prefs.Openings.CORNER),
        "panelStyle" to (Prefs.Key.PANEL_STYLE to "shadow"),
        "whiteSelector" to (Prefs.Key.WHITE_SELECTOR to true),
        "panelTimeout" to (Prefs.Key.PANEL_TIMEOUT to 30),
        "sort" to (Prefs.Key.SORT to Prefs.Sort.NAME),
        "uiScale" to (Prefs.Key.UI_SCALE to 110),
        "panelWidth" to (Prefs.Key.PANEL_WIDTH to 400),
        "textSize" to (Prefs.Key.TEXT_SIZE to Prefs.TextSize.LARGE),
        "language" to (Prefs.Key.LANGUAGE to "pt-BR"),
        "proLineup" to (Prefs.Key.PRO_LINEUP to "pt"),
        "proSkip" to (Prefs.Key.PRO_SKIP to listOf("p2")),
        "playlistRefreshHours" to (Prefs.Key.PLAYLIST_REFRESH to 24),
        "epgRefreshHours" to (Prefs.Key.EPG_REFRESH to 6),
        "epgOffsetMin" to (Prefs.Key.EPG_OFFSET to -90),
        "catchupOffsetMin" to (Prefs.Key.CATCHUP_OFFSET to -60),
        "audioLanguage" to (Prefs.Key.AUDIO_LANGUAGE to "en"),
        "subtitleLanguage" to (Prefs.Key.SUBTITLE_LANGUAGE to "pt"),
        "subtitleSize" to (Prefs.Key.SUBTITLE_SIZE to Prefs.SubtitleSize.EXTRA_LARGE),
        "subtitleStyle" to (Prefs.Key.SUBTITLE_STYLE to Prefs.SubtitleStyle.YELLOW_SHADOW),
        "subtitlePosition" to (Prefs.Key.SUBTITLE_POSITION to Prefs.SubtitlePosition.RAISED),
        "epgInList" to (Prefs.Key.EPG_IN_LIST to false),
        "recordPaddingBeforeMin" to (Prefs.Key.RECORD_PADDING_BEFORE to 5),
        "recordPaddingAfterMin" to (Prefs.Key.RECORD_PADDING_AFTER to 10),
        "recordKeepDays" to (Prefs.Key.RECORD_KEEP_DAYS to 30),
        "pinHash" to (Prefs.Key.PIN_HASH to Prefs.hashPin("1234")),
        "lockedGroups" to (Prefs.Key.LOCKED_GROUPS to listOf("p1:9")),
        "lockedChannels" to (Prefs.Key.LOCKED_CHANNELS to listOf("p1:k1")),
        "settingsPin" to (Prefs.Key.SETTINGS_PIN to true),
        "favoriteListsOn" to (Prefs.Key.FAVORITE_LISTS_ON to true),
        "favoriteLists" to (Prefs.Key.FAVORITE_LISTS to mapOf("p1" to listOf(mapOf("id" to "a1", "name" to "Sport", "keys" to listOf("102", "101"))))),
    )

    @Test
    fun `every pref survives a save and a reload`() {
        val fields = Prefs::class.java.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()
        assertEquals("Campo de Prefs sem exemplo neste teste (junta-o a samples)", fields.sorted(), samples.keys.sorted())
        val keys = Prefs.Key::class.java.declaredFields.filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }.toSet()
        assertEquals("Chaves de Prefs.Key sem campo", keys.sorted(), samples.values.map { it.first }.sorted())

        val defaults = Prefs()
        val settings = JsonObject()
        for ((field, sample) in samples) {
            val (key, value) = sample
            val alone = JsonObject().also { Prefs.put(it, key, value) }
            val read = fieldOf(Prefs.from(alone), field)
            assertEquals("$field ($key)", asStored(value, read), read)
            assertTrue("$field: o exemplo tem de ser diferente do padrão", fieldOf(defaults, field) != asStored(value, read))
            Prefs.put(settings, key, value)
        }
        // Todos juntos (e a voltar ao padrão com null).
        val all = Prefs.from(settings)
        samples.forEach { (field, sample) -> fieldOf(all, field).let { assertEquals(field, asStored(sample.second, it), it) } }
        samples.values.forEach { (key, _) -> Prefs.put(settings, key, null) }
        assertEquals(defaults, Prefs.from(settings))
    }

    /** O buffer passou a ser o automático: quem nunca o escolheu (sem a chave) muda; quem escolheu um fica com ele. */
    @Test
    fun `buffer defaults to auto but a saved choice is kept`() {
        assertEquals(Prefs.Buffer.AUTO, Prefs().buffer)
        assertEquals(Prefs.Buffer.AUTO, Prefs.from(JsonObject()).buffer)
        for (value in Prefs.Buffer.ALL) {
            val saved = JsonObject().also { Prefs.put(it, Prefs.Key.BUFFER, value) }
            assertEquals(value, Prefs.from(saved).buffer)
        }
        // O antigo padrão, gravado à mão, fica.
        assertEquals(Prefs.Buffer.NORMAL, Prefs.from(JsonObject().also { Prefs.put(it, Prefs.Key.BUFFER, Prefs.Buffer.NORMAL) }).buffer)
    }

    /** As formas dos valores no JSON, que o site e a Apple TV leem: listas, mapas de listas e mapas de texto. */
    @Test
    fun `pref values keep their json shape`() {
        val settings = JsonObject()
        samples.values.forEach { (key, value) -> Prefs.put(settings, key, value) }
        assertJsonEquals(
            """
            {"hidden_groups": ["p1:7", "p1:Outros"], "group_order": {"p1": ["3", "1"]}, "channel_order": {"p1:1": ["102", "101"]},
             "channel_logos": {"p1:101": "https://logos.example.com/rtp1.png", "p1:102": ""},
             "extra_epg": {"p1": "https://epg.example.com/extra.xml"}, "backup_playlist": {"p1": "p2"},
             "backup_channels": {"p1:101": "2001", "p1:102": "off", "p1:103": ["2001", "main:104"]}, "backup_mode": {"p1": "manual"}, "reconnect_seconds": 10, "afr": true,
             "parental_pin_sha256": "${Prefs.hashPin("1234")}", "epg_offset_min": -90, "language": "pt-BR"}
            """,
            JsonObject().apply {
                listOf("hidden_groups", "group_order", "channel_order", "channel_logos", "extra_epg", "backup_playlist", "backup_channels", "backup_mode", "reconnect_seconds", "afr", "parental_pin_sha256", "epg_offset_min", "language")
                    .forEach { add(it, settings.get(it)) }
            }.toString(),
        )
        // O sal do PIN não pode mudar: os PINs já gravados nas contas deixavam de entrar.
        assertEquals(sha256("i-tv:1234"), Prefs.hashPin("1234"))
    }

    // ---- Chaves partilhadas com o site e a Apple TV ----

    /** Os mesmos valores do CoreTests.m3uKeys da Apple TV. */
    @Test
    fun `m3u channel key from the url is the same as on apple tv`() {
        assertEquals("u1f19d54b353a", M3uParser.urlKey("http://example.com/live/1.ts"))
        assertEquals("udf750051f35d", M3uParser.urlKey("http://a.b/c?x=1"))
        // O grupo dos canais sem grupo: o id vai para hidden_groups/group_order da conta e para o site.
        assertEquals("Outros", PlaylistContent.OTHERS)
    }

    /** O hash do índice é o SHA-1 deste texto (uma linha por grupo e por canal), igual na Apple TV. */
    @Test
    fun `channel index hash comes from the same canonical text as on apple tv`() {
        val content = PlaylistContent(
            Playlist("p1", PlaylistType.M3U, "Demo", url = "https://example.com/list.m3u"),
            listOf(Category("1", "News"), Category("Outros", "Outros")),
            listOf(
                Channel(0, "101", 1, "RTP 1", "https://x/rtp1.png", "1", epgId = "rtp1.pt"),
                Channel(1, "u0a1b2c", 2, "Canal ç", "logo.png", "Outros", epgId = " "),
            ),
        )
        val canonical = "g\t1\tNews\n" + "g\tOutros\tOutros\n" +
            "c\t101\tRTP 1\t1\t1\thttps://x/rtp1.png\trtp1.pt\n" + "c\tu0a1b2c\tCanal ç\tOutros\t2\t\t\n"
        val sha1 = MessageDigest.getInstance("SHA-1").digest(canonical.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(sha1, ChannelIndex.of(content)!!.hash)
        assertEquals("e208f7063796947eba103d5ae4d842c8ab8397b7", sha1)
    }

    // ---- Ajudas ----

    private fun fixture(name: String): String = javaClass.classLoader!!.getResource("formats/$name")!!.readText()

    private fun writeGz(name: String, text: String) {
        File(dir, "cache").mkdirs()
        GZIPOutputStream(File(dir, "cache/$name").outputStream()).bufferedWriter().use { it.write(text) }
    }

    private fun readGz(name: String): String {
        val file = File(dir, "cache/$name")
        assertNotNull("Falta cache/$name", file.takeIf { it.exists() })
        return GZIPInputStream(file.inputStream()).bufferedReader().use { it.readText() }
    }

    /** Iguais como JSON (a ordem das chaves não conta). */
    private fun assertJsonEquals(expected: String, actual: String) {
        val e: JsonElement = JsonParser.parseString(expected)
        val a: JsonElement = JsonParser.parseString(actual)
        assertEquals(e, a)
    }

    /** O exemplo como o [Prefs] o guarda: o AppViewModel grava os conjuntos como listas. */
    private fun asStored(value: Any, field: Any?): Any = when {
        field is Set<*> && value is List<*> -> value.toSet()
        // Juntar variantes: {"p1": true} lê-se como o conjunto das listas.
        field is Set<*> && value is Map<*, *> -> value.filterValues { it == true }.keys
        // As regras de nomes: [{"find", "replace"}] lêem-se como NameRule.
        field is Map<*, *> && field.values.any { (it as? List<*>)?.firstOrNull() is NameRule } -> (value as Map<*, *>).mapValues { (_, v) ->
            (v as List<*>).map { r -> (r as Map<*, *>).let { NameRule(it["find"] as String, it["replace"] as String) } }
        }
        // As listas de favoritos: [{"id", "name", "keys"}] lêem-se como FavoriteList.
        field is Map<*, *> && field.values.any { (it as? List<*>)?.firstOrNull() is FavoriteList } -> (value as Map<*, *>).mapValues { (_, v) ->
            (v as List<*>).map { l -> (l as Map<*, *>).let { FavoriteList(it["id"] as String, it["name"] as String, (it["keys"] as List<*>).map { k -> k as String }) } }
        }
        // Os failovers: uma chave ou "off" leem-se como listas (ver Prefs.backupChannels).
        field is Map<*, *> && value is Map<*, *> && field.values.all { it is List<*> } ->
            value.mapValues { (_, v) -> if (v == "off") emptyList<String>() else if (v is String) listOf(v) else v }
        else -> value
    }

    private fun fieldOf(prefs: Prefs, name: String): Any? =
        Prefs::class.java.getDeclaredField(name).apply { isAccessible = true }.get(prefs)

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
