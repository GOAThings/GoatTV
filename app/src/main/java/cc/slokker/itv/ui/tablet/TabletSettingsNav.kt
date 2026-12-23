package cc.slokker.itv.ui.tablet

import cc.slokker.itv.data.Playlist
import cc.slokker.itv.ui.mobile.MenuPage
import cc.slokker.itv.ui.mobile.MenuSide
import cc.slokker.itv.ui.mobile.Picking

/** Uma página das Definições à direita. [key]: o que a distingue das outras, e a linha da esquerda que acende. */
internal sealed class SettingsPage(val key: String) {
    /** As que também há no telemóvel. */
    data class Menu(val page: MenuPage) : SettingsPage(page.name)

    /** Uma das listas da pessoa. */
    data class OfPlaylist(val id: String) : SettingsPage(MenuSide.playlist(id))
    data object Licences : SettingsPage(MenuSide.LICENCES)

    // As que se abrem a partir das outras: arrumar a lista em uso, os canais de reserva e as listas de favoritos.
    data object Groups : SettingsPage("groups")
    data object Countries : SettingsPage("countries")
    data object ChannelGroups : SettingsPage("channel_groups")
    data class Channels(val group: String) : SettingsPage("channels:$group")
    data class Backup(val playlist: String) : SettingsPage("backup:$playlist")
    data object FavoriteLists : SettingsPage("favorite_lists")
}

/**
 * As páginas abertas à direita: a primeira escolhe-se na coluna da esquerda, as outras abrem-se por cima dela. [chosen]: já
 * se escolheu alguma. Numa janela estreita só há lugar para uma coluna, e a página só tapa a da esquerda depois disso.
 */
internal data class SettingsStack(val pages: List<SettingsPage> = listOf(SettingsPage.Menu(MenuPage.Playback)), val chosen: Boolean = false) {
    val top: SettingsPage get() = pages.last()
    val root: SettingsPage get() = pages.first()

    /** Escolheu-se na esquerda: o que estava aberto por cima sai. */
    fun open(page: SettingsPage) = SettingsStack(listOf(page), chosen = true)

    fun push(page: SettingsPage) = copy(pages = pages + page)

    /** O Voltar: a página de baixo ou, com uma coluna só ([beside] false), a da esquerda. null: não há nada a fechar. */
    fun back(beside: Boolean): SettingsStack? = when {
        pages.size > 1 -> copy(pages = pages.dropLast(1))
        !beside && chosen -> copy(chosen = false)
        else -> null
    }

    /** As listas da pessoa mudaram: a página de uma que já não há fecha-se. */
    fun keeping(playlists: Collection<String>): SettingsStack =
        if ((root as? SettingsPage.OfPlaylist)?.let { it.id !in playlists } == true) SettingsStack() else this
}

/** O que se abre numa janela ao meio do ecrã (ver TabletSettingsDialogs): escolher, escrever e o PIN. */
internal sealed interface SettingsSheet {
    class Pick(val picking: Picking) : SettingsSheet
    data object UserAgent : SettingsSheet
    data object Report : SettingsSheet
    data object NewPin : SettingsSheet

    /** Com PIN, a página do controlo parental e o terminar sessão pedem-no sempre. */
    data object ParentalPin : SettingsSheet
    data object LogoutPin : SettingsSheet

    /** Juntar uma lista ([editing] null) ou editar uma. */
    class PlaylistForm(val editing: Playlist?) : SettingsSheet
    class ExtraGuide(val playlist: Playlist) : SettingsSheet
    class ListTest(val playlist: Playlist) : SettingsSheet

    /** Os países do guia da conta: a origem dos logótipos ([logo]), ou o guia da lista inteira. */
    class Countries(val logo: Boolean) : SettingsSheet
}
