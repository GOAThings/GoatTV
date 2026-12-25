package cc.slokker.itv.ui.mobile

import cc.slokker.itv.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNavTest {
    private val home = PhoneNav.start(Prefs.PhoneStartup.HOME)
    private val watching = home.played()

    @Test
    fun `startup opens home with nothing playing or the last channel big`() {
        assertEquals(PhoneNav(PhoneTab.Tv, home = true, stopped = true), home)
        assertFalse(home.video)
        val last = PhoneNav.start(Prefs.PhoneStartup.LAST)
        assertTrue(last.big)
    }

    @Test
    fun `playing from any list shows the channel big on the TV tab`() {
        val fromGuide = home.tabTapped(PhoneTab.Guide).played()
        assertEquals(PhoneNav(PhoneTab.Tv, home = false, stopped = false, homeGroup = null, from = TabletPage.Guide), fromGuide)
        assertEquals(fromGuide.copy(from = TabletPage.Group("news")), home.openGroup("news").played())
        assertTrue(fromGuide.big)
    }

    @Test
    fun `pulling the channel down goes back to the page it was opened from, and it keeps playing`() {
        val pages = listOf(
            home, home.openGroup("news"), home.openRecordings(), home.openSports(),
            home.tabTapped(PhoneTab.Guide), home.tabTapped(PhoneTab.Favorites), home.tabTapped(PhoneTab.Search),
        )
        for (page in pages) {
            val small = page.played().minimize()
            assertEquals(page.copy(stopped = false), small)
            assertTrue(small.mini(fullscreen = false))
            // Puxado de volta para cima e outra vez para baixo, é a mesma.
            assertTrue(small.openPlayer().big)
            assertEquals(small, small.openPlayer().minimize())
        }
        // Já no canal, outro canal não muda para onde se volta.
        assertEquals(TabletPage.Guide, home.tabTapped(PhoneTab.Guide).played().played().minimize().page)
        // Do canal para outro separador e de volta ao canal: vem-se desse.
        assertEquals(TabletPage.Favorites, watching.tabTapped(PhoneTab.Favorites).tabTapped(PhoneTab.Tv).minimize().page)
        // Das Definições (um lembrete, por exemplo): lá não há canal a dar.
        assertEquals(TabletPage.Home, home.tabTapped(PhoneTab.Menu).played().minimize().page)
        // O Voltar vai sempre para o ecrã inicial.
        assertEquals(TabletPage.Home, home.tabTapped(PhoneTab.Guide).played().after(PhoneBack.HOME).page)
    }

    @Test
    fun `back closes the topmost thing first`() {
        val group = watching.copy(home = true).openGroup("news").tabTapped(PhoneTab.Search)
        assertEquals(PhoneBack.CLOSE_OPTIONS, group.back(optionsOpen = true, fullscreen = true, epgOpen = true))
        assertEquals(PhoneBack.LEAVE_FULLSCREEN, group.back(optionsOpen = false, fullscreen = true, epgOpen = true))
        assertEquals(PhoneBack.CLOSE_EPG, group.back(optionsOpen = false, fullscreen = false, epgOpen = true))
        assertEquals(PhoneBack.TV_TAB, group.back(false, false, false))
        val onTv = group.after(PhoneBack.TV_TAB)
        assertEquals(PhoneBack.LEAVE_GROUP, onTv.back(false, false, false))
        val onHome = onTv.after(PhoneBack.LEAVE_GROUP)
        assertNull(onHome.back(false, false, false))
    }

    @Test
    fun `back from the channel goes home and the channel keeps playing in the mini player`() {
        assertEquals(PhoneBack.HOME, watching.back(false, false, false))
        val after = watching.after(PhoneBack.HOME)
        assertTrue(after.home)
        assertTrue(after.video)
        assertTrue(after.mini(fullscreen = false))
        // Folhas e rotação mudam-se no ecrã: o estado fica igual.
        assertEquals(watching, watching.after(PhoneBack.CLOSE_EPG))
    }

    @Test
    fun `tapping TV again goes home and closes the group`() {
        val inGroup = watching.copy(home = true).openGroup("news")
        assertEquals(inGroup.copy(home = true, homeGroup = null), inGroup.tabTapped(PhoneTab.Tv))
        assertEquals(PhoneTab.Favorites, inGroup.tabTapped(PhoneTab.Favorites).tab)
        assertEquals("news", inGroup.tabTapped(PhoneTab.Favorites).homeGroup)
    }

    @Test
    fun `settings close the video and a playlist switch there returns to TV`() {
        val settings = watching.tabTapped(PhoneTab.Menu)
        assertFalse(settings.video)
        assertFalse(settings.mini(fullscreen = false))
        assertEquals(PhoneTab.Tv, settings.channelChanged().tab)
        assertEquals(watching, watching.channelChanged())
    }

    @Test
    fun `fullscreen needs the channel big and rotated, or PiP`() {
        assertTrue(watching.fullscreen(pip = false, rotated = true))
        assertFalse(watching.fullscreen(pip = false, rotated = false))
        val homeWithMini = watching.copy(home = true)
        assertFalse(homeWithMini.fullscreen(pip = false, rotated = true))
        assertTrue(homeWithMini.fullscreen(pip = true, rotated = false))
        assertFalse(home.fullscreen(pip = true, rotated = true))
    }

    @Test
    fun `mini player opens big and its close stops the video`() {
        val mini = watching.tabTapped(PhoneTab.Favorites)
        assertTrue(mini.mini(fullscreen = false))
        assertEquals(watching.copy(from = TabletPage.Favorites), mini.openPlayer())
        assertFalse(mini.closePlayer().video)
    }

    @Test
    fun `sending to a TV stops the channel and goes home`() {
        val sent = watching.sentToTv()
        assertFalse(sent.video)
        assertTrue(sent.home)
        assertEquals(PhoneTab.Tv, sent.tab)
    }

    @Test
    fun `a group from search opens on the TV home`() {
        assertEquals(PhoneNav(PhoneTab.Tv, home = true, stopped = false, homeGroup = "kids"), watching.tabTapped(PhoneTab.Search).groupFromSearch("kids"))
    }

    @Test
    fun `recordings open on the TV home and back or playing leaves them`() {
        val open = watching.tabTapped(PhoneTab.Favorites).openRecordings()
        assertEquals(PhoneNav(PhoneTab.Tv, home = true, stopped = false, recordings = true), open)
        assertEquals(PhoneBack.LEAVE_GROUP, open.back(optionsOpen = false, fullscreen = false, epgOpen = false))
        assertFalse(open.after(PhoneBack.LEAVE_GROUP).recordings)
        assertFalse(open.played().recordings)
        assertFalse(open.tabTapped(PhoneTab.Tv).recordings)
    }

    @Test
    fun `the sports hub opens on the TV home and back or playing leaves it`() {
        val open = watching.tabTapped(PhoneTab.Search).openSports()
        assertEquals(PhoneNav(PhoneTab.Tv, home = true, stopped = false, sports = true), open)
        assertEquals(PhoneBack.LEAVE_GROUP, open.back(optionsOpen = false, fullscreen = false, epgOpen = false))
        assertFalse(open.after(PhoneBack.LEAVE_GROUP).sports)
        assertFalse(open.played().sports)
        assertFalse(open.tabTapped(PhoneTab.Tv).sports)
        assertEquals(open, PhoneNav.fromList(open.toList()))
        // Guardado antes do Sports Hub (cinco campos).
        assertEquals(home, PhoneNav.fromList(home.toList().take(5)))
    }

    @Test
    fun `survives being saved and restored`() {
        val state = watching.copy(home = true).openGroup("news").tabTapped(PhoneTab.Guide)
        assertEquals(state, PhoneNav.fromList(state.toList()))
        val recordings = watching.openRecordings()
        assertEquals(recordings, PhoneNav.fromList(recordings.toList()))
        // Guardado antes de haver gravações (quatro campos).
        assertEquals(home, PhoneNav.fromList(home.toList().take(4)))
        assertEquals(home, PhoneNav.fromList(home.toList()))
    }

    // ---- Tablets: o mesmo estado, visto como páginas ao lado do menu ----

    private val tablet = home.resized(true)
    private val watchingTablet = tablet.played()

    @Test
    fun `the tablet pages follow the same state`() {
        assertEquals(TabletPage.Home, tablet.page)
        assertEquals(TabletPage.Watch, watchingTablet.page)
        for (page in listOf(TabletPage.Guide, TabletPage.Favorites, TabletPage.Recordings, TabletPage.Search, TabletPage.Sports, TabletPage.Settings, TabletPage.Home, TabletPage.Group("news"))) {
            // De qualquer página para outra, sem restos da anterior.
            assertEquals(page, tablet.open(page).page)
            assertEquals(page, tablet.open(TabletPage.Sports).open(page).page)
            assertEquals(page, tablet.open(TabletPage.Group("kids")).open(TabletPage.Recordings).open(page).page)
            assertEquals(page, watchingTablet.open(page).page)
            // O canal continua no mini-leitor, também nas Definições.
            assertTrue(watchingTablet.open(page).mini(fullscreen = false))
        }
    }

    @Test
    fun `shrinking the channel on a tablet goes back to the page it was opened from, once`() {
        for (page in listOf(TabletPage.Guide, TabletPage.Favorites, TabletPage.Group("news"), TabletPage.Home)) {
            val watching = tablet.open(page).played()
            assertEquals(TabletPage.Watch, watching.page)
            assertEquals(PhoneBack.HOME, watching.back(false, false, false))
            val back = watching.after(PhoneBack.HOME)
            assertEquals(page, back.page)
            assertTrue(back.mini(fullscreen = false))
            // Outra vez para trás acaba no início e depois sai da app: nunca volta ao canal.
            var nav = back
            while (true) nav = nav.after(nav.back(false, false, false) ?: break)
            assertEquals(TabletPage.Home, nav.page)
        }
    }

    @Test
    fun `the mini player and the menu keep track of where the channel was opened from`() {
        val group = tablet.open(TabletPage.Group("news")).played().minimize()
        assertEquals(TabletPage.Group("news"), group.page)
        assertEquals(TabletPage.Group("news"), group.openPlayer().minimize().page)
        // Do canal para o guia pelo menu: o Voltar mostra o canal outra vez.
        val guide = watchingTablet.open(TabletPage.Guide)
        assertEquals(PhoneBack.TV_TAB, guide.back(false, false, false))
        assertEquals(TabletPage.Watch, guide.after(PhoneBack.TV_TAB).page)
        // Mudar de canal já no canal não muda para onde se volta.
        assertEquals(TabletPage.Guide, guide.openPlayer().played().minimize().page)
    }

    @Test
    fun `full screen on a tablet is a button and any other page leaves it`() {
        val full = watchingTablet.expand(true)
        assertTrue(full.fullscreen(pip = false, rotated = full.expanded))
        assertEquals(PhoneBack.LEAVE_FULLSCREEN, full.back(optionsOpen = false, fullscreen = true, epgOpen = false))
        // O guia do canal abre por cima do ecrã inteiro: fecha primeiro.
        assertEquals(PhoneBack.CLOSE_EPG, full.back(optionsOpen = false, fullscreen = true, epgOpen = true))
        for (next in listOf(full.open(TabletPage.Guide), full.minimize(), full.closePlayer(), full.sentToTv(), full.open(TabletPage.Home))) assertFalse(next.expanded)
        // Outro canal (o lembrete, o teclado) fica em ecrã inteiro.
        assertTrue(full.played().expanded)
    }

    @Test
    fun `settings on a tablet keep the channel and a new playlist stays there`() {
        val settings = watchingTablet.open(TabletPage.Settings)
        assertTrue(settings.video)
        assertEquals(settings, settings.channelChanged())
        // Estreitar a janela: no telemóvel as Definições fecham o canal; alargá-la volta a dá-lo.
        assertFalse(settings.resized(false).video)
        assertTrue(settings.resized(false).resized(true).video)
    }

    @Test
    fun `another playlist closes the group that was open`() {
        val group = tablet.open(TabletPage.Group("news"))
        assertEquals(TabletPage.Home, group.playlistChanged().page)
        assertEquals(TabletPage.Home, group.played().playlistChanged().minimize().page)
        assertEquals(TabletPage.Guide, tablet.open(TabletPage.Guide).playlistChanged().page)
        assertNull(home.openGroup("news").playlistChanged().homeGroup)
    }

    @Test
    fun `closing the mini player leaves the tablet on its page`() {
        val closed = watchingTablet.open(TabletPage.Guide).closePlayer()
        assertEquals(TabletPage.Guide, closed.page)
        assertFalse(closed.video)
        assertEquals(TabletPage.Home, closed.after(PhoneBack.TV_TAB).page)
        assertNull(closed.after(PhoneBack.TV_TAB).back(false, false, false))
    }

    @Test
    fun `the phone never uses the tablet parts of the state`() {
        val played = home.tabTapped(PhoneTab.Guide).played()
        assertFalse(played.wide)
        assertFalse(played.expanded)
        assertFalse(played.expand(true).minimize().expanded)
    }
}
