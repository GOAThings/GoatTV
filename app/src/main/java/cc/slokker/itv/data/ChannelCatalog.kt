package cc.slokker.itv.data

import cc.slokker.itv.data.recording.RecordingLock
import cc.slokker.itv.playback.HudRules

/**
 * Quem vai ver a lista: o ecrã desta sessão, onde um grupo desbloqueado com o PIN conta como aberto, ou o que fica
 * fora dela e sem PIN (o ecrã inicial do Android TV, o telemóvel), onde vale o bloqueio tal como está nas definições.
 */
enum class Audience {
    SESSION,

    /**
     * Também não olha para o PIN: um grupo marcado continua de fora mesmo sem PIN definido (de propósito, ver
     * PhoneChannelListTest.lockedStaysOutEvenWithoutPinCheck).
     */
    PERSISTENT,
}

/** Os nomes dos grupos especiais, na língua da app. */
class GroupNames(val favorites: String, val recents: String, val all: String, val others: String)

/**
 * Que canais e grupos da lista aberta se veem, e por que ordem: a regra de visibilidade (bloqueado, escondido) e as
 * ordens escolhidas, num só sítio. Não guarda nada: é um retrato de [content] com as definições, os favoritos, os
 * recentes e os grupos desbloqueados nesta sessão ("playlistId:groupId") desse momento.
 */
class ChannelCatalog(
    val content: PlaylistContent?,
    private val prefs: Prefs,
    private val favorites: Map<String, List<String>>,
    private val recents: Map<String, List<String>>,
    private val unlocked: Set<String>,
) {
    private val playlistId: String? = content?.playlist?.id

    /** Os grupos que o filtro de países esconde (calculados uma vez por retrato). */
    private val countryHidden: Set<String> by lazy {
        val c = content ?: return@lazy emptySet()
        prefs.countryHidden(c.playlist.id, c.categories)
    }

    fun channelsOf(categoryId: String, audience: Audience = Audience.SESSION): List<Channel> {
        val content = content ?: return emptyList()
        val visible = { ch: Channel -> isVisible(ch, audience) }
        val list = when (categoryId) {
            // Os canais de grupos bloqueados não aparecem em "Todos" nem nos favoritos; os escondidos em lado nenhum.
            SpecialCategory.ALL -> content.channels.filter(visible)
            SpecialCategory.FAVORITES -> favorites[content.playlist.id].orEmpty().mapNotNull { content.byKey[it] }.filter(visible)
            // Pela ordem em que foram vistos (não se ordenam).
            SpecialCategory.RECENT -> return recents[content.playlist.id].orEmpty().mapNotNull { content.byKey[it] }.filter(visible)
            else -> {
                // Uma lista de favoritos extra (Definições → Canais): pela ordem dela, como os Favoritos.
                if (FavoriteLists.listIdOf(categoryId) != null) {
                    favoriteList(categoryId)?.keys.orEmpty().mapNotNull { content.byKey[it] }.filter(visible)
                } else {
                    // Um grupo com ordem escolhida fica por essa ordem (mesmo com "Ordenar por nome").
                    val ordered = orderedChannels(categoryId, includeHidden = false)
                    if (hasChannelOrder(categoryId)) return ordered
                    ordered
                }
            }
        }
        return if (prefs.sort == Prefs.Sort.NAME) byName(list) else list
    }

    /**
     * Por nome, sem maiúsculas: cada nome passa a minúsculas uma vez (o sortedBy fazia-o a cada comparação, centenas de
     * milhares de vezes numa lista grande). Os iguais ficam pela ordem que tinham, como no sortedBy.
     */
    private fun byName(list: List<Channel>): List<Channel> {
        val keys = Array(list.size) { list[it].name.lowercase() }
        return list.indices.sortedWith { a, b -> keys[a].compareTo(keys[b]) }.map { list[it] }
    }

    /**
     * O primeiro canal de "Todos" (o mesmo que `channelsOf(ALL).first()`), sem montar a lista: numa lista de 20 000
     * canais, filtrá-los todos só para abrir o primeiro custava um frame no fim do carregamento.
     */
    fun firstOfAll(): Channel? {
        val visible = content?.channels?.asSequence()?.filter { isVisible(it) } ?: return null
        return if (prefs.sort == Prefs.Sort.NAME) visible.minByOrNull { it.name.lowercase() } else visible.firstOrNull()
    }

    /**
     * O canal da lista aberta pode aparecer e abrir-se aqui: nem o grupo bloqueado (e por desbloquear nesta sessão),
     * nem o grupo ou o canal escondidos. A mesma regra em "Todos", favoritos, recentes, pesquisa, números, segundo
     * canal, ecrã inicial e telemóvel (estes dois com [Audience.PERSISTENT]).
     */
    fun isVisible(channel: Channel, audience: Audience = Audience.SESSION): Boolean {
        val playlistId = playlistId ?: return true
        // A mesma regra do companion (que os testes comparam com esta), mas decidida uma vez por grupo e não por canal:
        // juntar "lista:grupo" a cada canal eram quatro textos novos por canal, 80 000 numa lista de 20 000.
        val groups = groupVisible[audience.ordinal] ?: HashMap<String, Boolean>().also { groupVisible[audience.ordinal] = it }
        val group = channel.categoryId
        val groupOk = groups.getOrPut(group) {
            !isLocked(prefs, unlocked, playlistId, group, audience) && !prefs.isHidden(playlistId, group) && group !in countryHidden
        }
        return groupOk && (hiddenKeys.isEmpty() || channel.key !in hiddenKeys) &&
            // Um canal com PIN fica na lista (pede o PIN ao abrir), mas não sai para fora da sessão (ecrã inicial, telemóvel).
            (audience == Audience.SESSION || lockedKeys.isEmpty() || channel.key !in lockedKeys)
    }

    /** As chaves dos canais marcados com PIN desta lista (fora da sessão contam com ou sem PIN, como os grupos). */
    private val lockedKeys: Set<String> by lazy {
        val prefix = "${playlistId.orEmpty()}:"
        prefs.lockedChannels.filter { it.startsWith(prefix) }.mapTo(HashSet()) { it.substring(prefix.length) }
    }

    /** Por quem vê ([Audience]): se cada grupo da lista se vê (preenche-se à medida). Um retrato só serve uma thread. */
    private val groupVisible = arrayOfNulls<HashMap<String, Boolean>>(Audience.entries.size)

    /** As chaves dos canais escondidos desta lista (nas definições vêm como "lista:canal"). */
    private val hiddenKeys: Set<String> by lazy {
        val prefix = "${playlistId.orEmpty()}:"
        prefs.hiddenChannels.filter { it.startsWith(prefix) }.mapTo(HashSet()) { it.substring(prefix.length) }
    }

    fun isChannelHidden(channel: Channel): Boolean {
        val playlistId = playlistId ?: return false
        return prefs.isChannelHidden(playlistId, channel.key)
    }

    fun channelOrderKey(groupId: String): String? = playlistId?.let { "$it:$groupId" }

    fun hasChannelOrder(groupId: String): Boolean = channelOrderKey(groupId)?.let { it in prefs.channelOrder } == true

    /** Canais do grupo pela ordem escolhida (os novos ficam no fim, pela ordem da lista). */
    fun orderedChannels(groupId: String, includeHidden: Boolean): List<Channel> {
        val content = content ?: return emptyList()
        val list = content.byCategory[groupId].orEmpty()
        val order = channelOrderKey(groupId)?.let { prefs.channelOrder[it] }.orEmpty()
        val ordered = if (order.isEmpty()) {
            list
        } else {
            val position = order.withIndex().associate { (i, key) -> key to i }
            list.withIndex().sortedBy { (i, ch) -> position[ch.key] ?: (order.size + i) }.map { it.value }
        }
        return if (includeHidden) ordered else ordered.filterNot { isChannelHidden(it) }
    }

    fun isGroupHidden(groupId: String): Boolean {
        val playlistId = playlistId ?: return false
        return prefs.isHidden(playlistId, groupId) || groupId in countryHidden
    }

    /** Grupos da lista atual pela ordem escolhida (os novos ficam no fim, pela ordem da lista). */
    fun orderedGroups(includeHidden: Boolean): List<Category> {
        val content = content ?: return emptyList()
        return content.orderedCategories(prefs.groupOrder[content.playlist.id].orEmpty())
            // Os do filtro de países nem com [includeHidden]: escolhem-se em "Países", não grupo a grupo.
            .filter { it.id !in countryHidden && (includeHidden || !isGroupHidden(it.id)) }
    }

    /**
     * A lista de grupos, como o Library.groups da Apple TV: "★ Favoritos" sempre que ligado (vazio mostra como juntar),
     * "Recentes" só quando há, "Todos" se ligado, e os grupos pela ordem escolhida sem os escondidos (nem os bloqueados,
     * sem [includeLocked]). Para o guia ([forGuide]) só os especiais com canais, e "Todos" sempre.
     */
    fun groups(names: GroupNames, includeLocked: Boolean = false, forGuide: Boolean = false): List<Category> = listOfNotNull(
        Category(SpecialCategory.FAVORITES, names.favorites).takeIf { prefs.showFavoritesGroup && (!forGuide || channelsOf(SpecialCategory.FAVORITES).isNotEmpty()) },
    ) + favoriteListGroups(forGuide) + listOfNotNull(
        Category(SpecialCategory.RECENT, names.recents).takeIf { prefs.showRecentGroup && channelsOf(SpecialCategory.RECENT).isNotEmpty() },
        Category(SpecialCategory.ALL, names.all).takeIf { prefs.showAllGroup || forGuide },
    ) + orderedGroups(includeHidden = false)
        .filter { includeLocked || !isGroupLocked(it.id) }
        .map { if (it.id == PlaylistContent.OTHERS) it.copy(name = names.others) else it }

    /** Grupos que o guia percorre (← →): os especiais visíveis e os normais sem os escondidos nem bloqueados. */
    fun guideGroups(names: GroupNames): List<Category> = groups(names, forGuide = true)

    /** O grupo está marcado como bloqueado, mesmo que já tenha sido desbloqueado com o PIN nesta sessão. */
    fun isGroupLockedSetting(groupId: String): Boolean = isGroupLocked(groupId, Audience.PERSISTENT)

    /** Bloqueado pelo controlo parental e ainda não desbloqueado nesta sessão (ou, para [Audience.PERSISTENT], marcado). */
    fun isGroupLocked(groupId: String, audience: Audience = Audience.SESSION): Boolean {
        val playlistId = playlistId ?: return false
        return isLocked(prefs, unlocked, playlistId, groupId, audience)
    }

    /** O canal pede o PIN agora: há PIN, está marcado, e não foi desbloqueado nesta sessão. */
    fun isChannelLocked(channel: Channel): Boolean {
        val playlistId = playlistId ?: return false
        return prefs.isChannelLocked(playlistId, channel.key) && channelUnlockKey(playlistId, channel.key) !in unlocked
    }

    /** Não se abre sem PIN: o grupo ou o próprio canal (para o CH+/CH−, o arranque e o canal anterior saltarem-no). */
    fun isBlocked(channel: Channel): Boolean = isGroupLocked(channel.categoryId) || isChannelLocked(channel)

    /**
     * Falta o PIN para abrir [channel] agora: o dele ou o do grupo, por onde quer que se tenha chegado a ele (uma lista que ficou aberta, uma ligação, outro
     * canal parecido). Com o PIN certo abre só ele ([isBlocked] continua a dizer que o grupo está bloqueado).
     */
    fun asksPin(channel: Channel): Boolean =
        RecordingLock.asksPin(prefs.pinHash != null, prefs.lockedChannels, prefs.lockedGroups, unlocked, playlistId, channel.key, channel.categoryId)

    /**
     * [copy], de [from], pode dar no lugar de [channel], que está a dar? Nunca um que peça o PIN no lugar de um que não o pede; se já se pôs o PIN para
     * [channel], as cópias dele vão com ele.
     */
    fun mayStandIn(copy: Channel, from: ChannelCatalog, channel: Channel): Boolean = !from.asksPin(copy) || needsPin(channel)

    /** O canal ou o grupo dele estão bloqueados, mesmo que já se tenha posto o PIN. */
    private fun needsPin(channel: Channel): Boolean =
        RecordingLock.asksPin(prefs.pinHash != null, prefs.lockedChannels, prefs.lockedGroups, emptySet(), playlistId, channel.key, channel.categoryId)

    /** Canal com o número [n] (teclas numéricas do comando). Os bloqueados e os escondidos (canal ou grupo) não contam. */
    fun channelByNumber(n: Int): Channel? = content?.channels?.firstOrNull { it.num == n && isVisible(it) }

    /**
     * Teclas numéricas: ainda pode vir mais um algarismo depois de [typed] (há um canal à vista com um número mais
     * comprido que começa assim, ou começa por 0). Senão, muda-se já em vez de esperar.
     */
    fun numberCanGrow(typed: String): Boolean =
        typed.startsWith("0") || content?.channels?.any { ch ->
            ch.num.toString().let { it.length > typed.length && it.startsWith(typed) } && isVisible(ch)
        } == true

    /** As chaves dos Recentes da lista, o mais recente primeiro (sem filtro: quem lê decide o que conta). */
    fun recentKeys(): List<String> = playlistId?.let { recents[it] }.orEmpty()

    /**
     * Os últimos canais vistos (a fila por baixo da barra do player na TV): os dos Recentes sem o que está a dar ([playing]), e
     * primeiro o de onde se veio ([before]); ver HudRules.watchedLately. Nem os que pedem PIN, nem os separadores das listas.
     */
    fun watchedLately(playing: String?, before: String?): List<Channel> =
        HudRules.watchedLately(recentKeys(), playing, before).mapNotNull { content?.byKey?.get(it) }
            .filter { isVisible(it) && !isChannelLocked(it) && !ListDividers.isDivider(it.name) }

    fun isFavorite(channel: Channel): Boolean {
        val playlistId = playlistId ?: return false
        return channel.key in favorites[playlistId].orEmpty()
    }

    /** As listas de favoritos extra da lista aberta (vazio com a opção desligada). */
    fun favoriteLists(): List<FavoriteList> =
        if (!prefs.favoriteListsOn) emptyList() else playlistId?.let { prefs.favoriteLists[it] }.orEmpty()

    /** A lista de favoritos do grupo [groupId] ([FavoriteLists.groupId]), se existir e a opção estiver ligada. */
    fun favoriteList(groupId: String): FavoriteList? {
        val id = FavoriteLists.listIdOf(groupId) ?: return null
        return favoriteLists().firstOrNull { it.id == id }
    }

    /** Cada lista de favoritos é um grupo a seguir aos Favoritos (no guia só as que têm canais). */
    private fun favoriteListGroups(forGuide: Boolean): List<Category> =
        favoriteLists().filter { !forGuide || channelsOf(FavoriteLists.groupId(it.id)).isNotEmpty() }
            .map { Category(FavoriteLists.groupId(it.id), it.name) }

    companion object {
        /** Os canais desbloqueados com o PIN vão no conjunto dos grupos, com outro prefixo (uma chave pode parecer um grupo). */
        fun channelUnlockKey(playlistId: String, channelKey: String) = RecordingLock.channelUnlockKey(playlistId, channelKey)

        /** A regra de bloqueio, para quem não tem um catálogo à mão (o JSON do telemóvel). */
        fun isLocked(prefs: Prefs, unlocked: Set<String>, playlistId: String, groupId: String, audience: Audience): Boolean = when (audience) {
            Audience.SESSION -> prefs.isLocked(playlistId, groupId) && "$playlistId:$groupId" !in unlocked
            Audience.PERSISTENT -> "$playlistId:$groupId" in prefs.lockedGroups
        }

        /** A regra de visibilidade (ver o [isVisible] do catálogo). */
        fun isVisible(prefs: Prefs, unlocked: Set<String>, playlistId: String, channel: Channel, audience: Audience): Boolean =
            !isLocked(prefs, unlocked, playlistId, channel.categoryId, audience) &&
                !prefs.isHidden(playlistId, channel.categoryId) && !prefs.isChannelHidden(playlistId, channel.key) &&
                (audience == Audience.SESSION || !prefs.isChannelMarkedLocked(playlistId, channel.key))
    }
}
