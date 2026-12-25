package cc.slokker.itv.ui.mobile

import cc.slokker.itv.data.Prefs

/** Os separadores da barra de baixo. */
internal enum class PhoneTab { Tv, Guide, Favorites, Search, Menu }

/** O que está à direita do menu nos tablets (ver TabletMain): o mesmo estado do telemóvel, visto de outra maneira. */
internal sealed interface TabletPage {
    /** O canal em grande, com a lista ao lado. */
    data object Watch : TabletPage
    data object Home : TabletPage
    data class Group(val id: String) : TabletPage
    data object Guide : TabletPage
    data object Favorites : TabletPage
    data object Recordings : TabletPage
    data object Search : TabletPage
    data object Sports : TabletPage
    data object Settings : TabletPage
}

/** O que o Voltar faz no ecrã principal do telemóvel (ver [PhoneNav.back]), pela ordem em que se decide. */
internal enum class PhoneBack {
    /** Fecha a folha do áudio, das legendas ou do temporizador. */
    CLOSE_OPTIONS,
    /** Sai do ecrã inteiro (volta ao alto). */
    LEAVE_FULLSCREEN,
    /** Fecha o guia do canal. */
    CLOSE_EPG,
    /** De outro separador, volta à TV. */
    TV_TAB,
    /** Da lista de um grupo (ou das gravações), volta ao ecrã inicial. */
    LEAVE_GROUP,
    /** Do canal, volta ao ecrã inicial, ou nos tablets à página de onde se veio (o canal continua no mini-leitor). */
    HOME,
}

/**
 * Onde se está no telemóvel: o separador, o ecrã inicial ou o canal em grande, o grupo aberto no início e se o
 * canal foi fechado. Só regras, sem Compose: cada toque é uma função que devolve o estado seguinte.
 * As janelas por cima (folhas, PIN) e a rotação ficam no ecrã, que diz ao [back] quais estão abertas.
 *
 * Nos tablets é o mesmo estado (assim, estreitar a janela só troca o desenho): [page] diz que página é.
 */
internal data class PhoneNav(
    val tab: PhoneTab = PhoneTab.Tv,
    /** No separador TV: o ecrã inicial (recentes e grupos) em vez do canal em grande. */
    val home: Boolean = true,
    /** O canal foi fechado (✕ no mini-leitor, ou ainda nenhum escolhido): não há vídeo nem mini-leitor. */
    val stopped: Boolean = true,
    /** O grupo aberto a partir do ecrã inicial (ou da procura). */
    val homeGroup: String? = null,
    /** As gravações abertas a partir do ecrã inicial (no lugar dele, como um grupo). */
    val recordings: Boolean = false,
    /** O Sports Hub aberto a partir do ecrã inicial (no lugar dele, como as gravações). */
    val sports: Boolean = false,
    /** Tablets: a janela tem espaço para o menu ao lado (ver TabletMain); nas Definições o canal fica no mini-leitor. */
    val wide: Boolean = false,
    /** Tablets: o canal no ecrã todo. É um botão: não se roda o tablet para o ter. */
    val expanded: Boolean = false,
    /** A página de onde se abriu o canal: encolhê-lo volta a ela (num telemóvel, puxando-o para baixo). */
    val from: TabletPage = TabletPage.Home,
) {
    val settings: Boolean get() = tab == PhoneTab.Menu

    /** Há um canal a dar (em grande, em ecrã inteiro ou no mini-leitor). Nas Definições do telemóvel está fechado. */
    val video: Boolean get() = !stopped && (wide || !settings)

    /** O canal em grande, por cima da lista do separador TV. */
    val big: Boolean get() = video && tab == PhoneTab.Tv && !home

    /** A página onde se está (nos tablets, à direita do menu). */
    val page: TabletPage
        get() = when (tab) {
            PhoneTab.Tv -> when {
                !home && !stopped -> TabletPage.Watch
                sports -> TabletPage.Sports
                recordings -> TabletPage.Recordings
                homeGroup != null -> TabletPage.Group(homeGroup)
                else -> TabletPage.Home
            }
            PhoneTab.Guide -> TabletPage.Guide
            PhoneTab.Favorites -> TabletPage.Favorites
            PhoneTab.Search -> TabletPage.Search
            PhoneTab.Menu -> TabletPage.Settings
        }

    /**
     * Ecrã inteiro: na janela pequena, ou com o canal em grande e o telemóvel deitado ([rotated]; num tablet, o botão:
     * ver [expanded]).
     */
    fun fullscreen(pip: Boolean, rotated: Boolean): Boolean = video && (pip || (big && rotated))

    /** O mini-leitor por cima dos separadores: a dar, mas fora do canal em grande. */
    fun mini(fullscreen: Boolean): Boolean = video && !big && !fullscreen

    /** O que o Voltar faz agora; null quando não há nada a fechar (o sistema trata dele: sai da app). */
    fun back(optionsOpen: Boolean, fullscreen: Boolean, epgOpen: Boolean): PhoneBack? = when {
        optionsOpen -> PhoneBack.CLOSE_OPTIONS
        // Nos tablets o guia do canal abre por cima do ecrã inteiro; no telemóvel fica por baixo do vídeo.
        epgOpen && wide -> PhoneBack.CLOSE_EPG
        fullscreen -> PhoneBack.LEAVE_FULLSCREEN
        epgOpen -> PhoneBack.CLOSE_EPG
        tab != PhoneTab.Tv -> PhoneBack.TV_TAB
        homeGroup != null || recordings || sports -> if (wide && big) PhoneBack.HOME else PhoneBack.LEAVE_GROUP
        !home && !(wide && stopped) -> PhoneBack.HOME
        else -> null
    }

    /** O estado depois de [back] (as folhas e a rotação mudam-se no ecrã). */
    fun after(back: PhoneBack): PhoneNav = when (back) {
        PhoneBack.TV_TAB -> copy(tab = PhoneTab.Tv)
        PhoneBack.LEAVE_GROUP -> copy(homeGroup = null, recordings = false, sports = false)
        PhoneBack.HOME -> if (wide) minimize() else copy(home = true, from = TabletPage.Home)
        PhoneBack.CLOSE_OPTIONS, PhoneBack.LEAVE_FULLSCREEN, PhoneBack.CLOSE_EPG -> this
    }

    /** Abriu-se um canal a partir de uma lista, do guia, da procura, do catch-up ou de um lembrete: vê-se em grande. */
    fun played(): PhoneNav =
        copy(stopped = false, home = false, homeGroup = null, recordings = false, sports = false, tab = PhoneTab.Tv, from = source)

    /** Toque num separador; "TV" outra vez, já na TV, volta ao ecrã inicial. (De outro, com um canal em grande, volta a ele.) */
    fun tabTapped(tapped: PhoneTab): PhoneNav = when {
        tapped != PhoneTab.Tv -> copy(tab = tapped)
        tab == PhoneTab.Tv -> copy(home = true, homeGroup = null, recordings = false, sports = false, from = TabletPage.Home)
        else -> copy(tab = tapped, from = if (home) from else source)
    }

    /** Toque no mini-leitor: o canal em grande. */
    fun openPlayer(): PhoneNav = copy(tab = PhoneTab.Tv, home = false, from = source)

    /** ✕ no mini-leitor. */
    fun closePlayer(): PhoneNav = copy(stopped = true, expanded = false, home = home || wide)

    /** O canal foi para uma TV ("Enviar para a TV"): para aqui e volta ao ecrã inicial. */
    fun sentToTv(): PhoneNav = copy(tab = PhoneTab.Tv, home = true, stopped = true, homeGroup = null, recordings = false, sports = false, expanded = false)

    fun openGroup(id: String): PhoneNav = copy(homeGroup = id)

    fun closeGroup(): PhoneNav = copy(homeGroup = null)

    /** As gravações, a partir do ecrã inicial. */
    fun openRecordings(): PhoneNav = copy(tab = PhoneTab.Tv, home = true, homeGroup = null, recordings = true)

    fun closeRecordings(): PhoneNav = copy(recordings = false)

    /** O Sports Hub, a partir do ecrã inicial. */
    fun openSports(): PhoneNav = copy(tab = PhoneTab.Tv, home = true, homeGroup = null, recordings = false, sports = true)

    fun closeSports(): PhoneNav = copy(sports = false)

    /** Um grupo escolhido na procura abre-se no ecrã inicial da TV. */
    fun groupFromSearch(id: String): PhoneNav = copy(tab = PhoneTab.Tv, home = true, homeGroup = id)

    /** Mudou o canal a dar sem ser por uma lista (ex.: trocar de lista nas Definições abre outro): volta à TV para o ver. */
    fun channelChanged(): PhoneNav = if (settings && !wide) copy(tab = PhoneTab.Tv) else this

    /** Abriu-se outra lista: os grupos da anterior já não existem (os ids podem até repetir-se), e volta-se ao início. */
    fun playlistChanged(): PhoneNav = copy(homeGroup = null, from = if (from is TabletPage.Group) TabletPage.Home else from)

    // ---- Tablets -----------------------------------------------------------------------------

    /** A página de onde se está a abrir o canal. Já no canal, fica a de antes; e num telemóvel não se volta às Definições: lá não há canal a dar. */
    private val source: TabletPage get() = if (page == TabletPage.Watch || settings && !wide) from else page

    /** A janela passou a ter espaço para o menu ao lado, ou deixou de ter (outra app ao lado, rodar um tablet pequeno). */
    fun resized(wide: Boolean): PhoneNav = copy(wide = wide)

    /** Uma página do menu; o canal, se está a dar, passa ao mini-leitor. */
    fun open(page: TabletPage): PhoneNav = when (page) {
        TabletPage.Watch -> openPlayer()
        TabletPage.Home -> onHome()
        is TabletPage.Group -> onHome().copy(homeGroup = page.id)
        TabletPage.Recordings -> onHome().copy(recordings = true)
        TabletPage.Sports -> onHome().copy(sports = true)
        TabletPage.Guide -> copy(tab = PhoneTab.Guide, expanded = false)
        TabletPage.Favorites -> copy(tab = PhoneTab.Favorites, expanded = false)
        TabletPage.Search -> copy(tab = PhoneTab.Search, expanded = false)
        TabletPage.Settings -> copy(tab = PhoneTab.Menu, expanded = false)
    }

    private fun onHome() = copy(tab = PhoneTab.Tv, home = true, homeGroup = null, recordings = false, sports = false, expanded = false)

    /**
     * Encolhe o canal para o mini-leitor e volta à página de onde se veio. Só uma vez: a seguir o Voltar acaba no início,
     * senão andava-se do guia para o canal e do canal para o guia sem sair dali.
     */
    fun minimize(): PhoneNav = open(from).copy(home = true, from = TabletPage.Home)

    /** Entra no ecrã inteiro ou sai dele. */
    fun expand(on: Boolean): PhoneNav = copy(expanded = on)

    /** Para o rememberSaveable (sobrevive à rotação e à app ir para trás). O [wide] vê-se outra vez pela janela. */
    fun toList(): List<Any?> = listOf(tab.name, home, stopped, homeGroup, recordings, sports)

    companion object {
        /** Ao abrir: o ecrã inicial sem nada a dar, ou já o último canal em grande (Definições → no arranque). */
        fun start(phoneStartup: String): PhoneNav {
            val home = phoneStartup == Prefs.PhoneStartup.HOME
            return PhoneNav(home = home, stopped = home)
        }

        fun fromList(list: List<Any?>): PhoneNav =
            PhoneNav(PhoneTab.valueOf(list[0] as String), list[1] as Boolean, list[2] as Boolean, list[3] as String?, list.getOrNull(4) as? Boolean ?: false, list.getOrNull(5) as? Boolean ?: false)
    }
}
