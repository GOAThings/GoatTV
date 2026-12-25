import Foundation

/// Os grupos e canais que se mostram de uma lista, com as escolhas da conta (escondidos, ordem, bloqueados,
/// favoritos, recentes). As mesmas regras do GoatTV Android.
public struct Library: Sendable {
    public let content: PlaylistContent
    public let prefs: Prefs
    public let favorites: [String]
    public let recents: [String]
    /// Grupos desbloqueados com o PIN nesta sessão ("playlistId:groupId").
    public let unlocked: Set<String>
    /// Os grupos que o filtro de países esconde (o núcleo partilhado diz o país de cada um).
    public let countryHidden: Set<String>

    public init(content: PlaylistContent, prefs: Prefs, favorites: [String], recents: [String], unlocked: Set<String> = []) {
        self.content = content
        self.prefs = prefs
        self.favorites = favorites
        self.recents = recents
        self.unlocked = unlocked
        let allowed = Set(prefs.groupCountries[content.playlist.id] ?? [])
        if allowed.isEmpty {
            countryHidden = []
        } else {
            let codes = GroupCountry.codes(content.categories.map(\.name))
            countryHidden = Set(zip(content.categories, codes).filter { !allowed.contains($0.1) }.map { $0.0.id })
        }
    }

    private var playlistId: String { content.playlist.id }

    public func isGroupHidden(_ groupId: String) -> Bool { prefs.isHidden(playlistId, groupId) || countryHidden.contains(groupId) }

    public func isGroupLocked(_ groupId: String) -> Bool {
        prefs.isLocked(playlistId, groupId) && !unlocked.contains("\(playlistId):\(groupId)")
    }

    /// O canal pede o PIN agora: há PIN, está marcado, e não foi desbloqueado nesta sessão.
    public func isChannelLocked(_ channel: Channel) -> Bool {
        prefs.isChannelLocked(playlistId, channel.key) && !unlocked.contains(Library.channelUnlockKey(playlistId, channel.key))
    }

    /// Não se abre sem PIN: o grupo ou o próprio canal (o ↑/↓ e o arranque saltam-no).
    public func isBlocked(_ channel: Channel) -> Bool { isGroupLocked(channel.categoryId) || isChannelLocked(channel) }

    /// Falta o PIN para abrir [channel] agora: o dele ou o do grupo, por onde quer que se tenha chegado a ele (uma lista que ficou aberta, uma ligação, outro
    /// canal parecido). Com o PIN certo abre só ele ([isBlocked] continua a dizer que o grupo está bloqueado).
    public func asksPin(_ channel: Channel) -> Bool {
        RecordingLock.asksPin(prefs, unlocked: unlocked, playlist: playlistId, channel: channel.key, group: channel.categoryId)
    }

    /// Os canais desbloqueados com o PIN vão no conjunto dos grupos, com outro prefixo (como no Android).
    public static func channelUnlockKey(_ playlistId: String, _ channelKey: String) -> String { "ch|\(playlistId):\(channelKey)" }

    public func isChannelHidden(_ channel: Channel) -> Bool { prefs.isChannelHidden(playlistId, channel.key) }

    public func isFavorite(_ channel: Channel) -> Bool { favorites.contains(channel.key) }

    /// As listas de favoritos extra desta lista (nenhuma com a opção desligada).
    public var favoriteLists: [FavoriteList] { prefs.favoriteListsOn ? prefs.favoriteLists[playlistId] ?? [] : [] }

    /// Grupos da lista pela ordem escolhida (os novos ficam no fim, pela ordem da lista).
    public func orderedGroups(includeHidden: Bool) -> [Category] {
        let order = prefs.groupOrder[playlistId] ?? []
        let position = Dictionary(order.enumerated().map { ($0.element, $0.offset) }, uniquingKeysWith: { a, _ in a })
        let indexed = content.categories.enumerated().map { (index: $0.offset, cat: $0.element) }
        return indexed
            .sorted { (position[$0.cat.id] ?? order.count + $0.index) < (position[$1.cat.id] ?? order.count + $1.index) }
            .map(\.cat)
            // Os do filtro de países nem com includeHidden: escolhem-se em "Países", não grupo a grupo.
            .filter { !countryHidden.contains($0.id) && (includeHidden || !isGroupHidden($0.id)) }
    }

    /// Os grupos que se percorrem: os especiais visíveis e os normais sem os escondidos nem bloqueados.
    /// Os nomes dos especiais (e de "Outros") vêm de quem chama, já traduzidos.
    public func groups(favoritesName: String, recentName: String, allName: String, othersName: String,
                       includeLocked: Bool = false, forGuide: Bool = false) -> [Category] {
        var list: [Category] = []
        // Lista de grupos (como no Android): "Favoritos" aparece sempre que ligado (vazio mostra como juntar),
        // "Recentes" só quando há, "Todos" só se ligado. O guia percorre só os que têm canais e tem sempre "Todos".
        if prefs.showFavoritesGroup, !forGuide || !channels(in: SpecialCategory.favorites).isEmpty {
            list.append(Category(id: SpecialCategory.favorites, name: favoritesName))
        }
        // Cada lista de favoritos extra é um grupo a seguir aos Favoritos (no guia só as que têm canais).
        for l in favoriteLists where !forGuide || !channels(in: FavoriteLists.groupId(l.id)).isEmpty {
            list.append(Category(id: FavoriteLists.groupId(l.id), name: l.name))
        }
        if prefs.showRecentGroup, !channels(in: SpecialCategory.recent).isEmpty {
            list.append(Category(id: SpecialCategory.recent, name: recentName))
        }
        if prefs.showAllGroup || forGuide {
            list.append(Category(id: SpecialCategory.all, name: allName))
        }
        for cat in orderedGroups(includeHidden: false) where includeLocked || !isGroupLocked(cat.id) {
            list.append(cat.id == PlaylistContent.others ? Category(id: cat.id, name: othersName) : cat)
        }
        return list
    }

    /// Canais de um grupo pela ordem escolhida (os novos ficam no fim, pela ordem da lista).
    public func orderedChannels(_ groupId: String, includeHidden: Bool) -> [Channel] {
        let list = content.byCategory[groupId] ?? []
        let order = prefs.channelOrder["\(playlistId):\(groupId)"] ?? []
        var ordered = list
        if !order.isEmpty {
            let position = Dictionary(order.enumerated().map { ($0.element, $0.offset) }, uniquingKeysWith: { a, _ in a })
            ordered = list.enumerated()
                .sorted { (position[$0.element.key] ?? order.count + $0.offset) < (position[$1.element.key] ?? order.count + $1.offset) }
                .map(\.element)
        }
        return includeHidden || !ordered.contains(where: isChannelHidden) ? ordered : ordered.filter { !isChannelHidden($0) }
    }

    public func channels(in groupId: String) -> [Channel] {
        // Pergunta-se uma vez por grupo, e não por canal: em "Todos" são dezenas de milhares de canais em poucas centenas de
        // grupos. Sem nada escondido, a lista é a que já existe, sem a copiar.
        var openGroups: [String: Bool] = [:]
        let someHidden = !prefs.hiddenChannels.isEmpty
        func visible(_ ch: Channel) -> Bool {
            let open = openGroups[ch.categoryId] ?? !(isGroupLocked(ch.categoryId) || isGroupHidden(ch.categoryId))
            openGroups[ch.categoryId] = open
            return open && !(someHidden && isChannelHidden(ch))
        }
        let list: [Channel]
        switch groupId {
        // Os canais de grupos bloqueados não aparecem em "Todos" nem nos favoritos; os escondidos em lado nenhum.
        case SpecialCategory.all:
            list = content.channels.allSatisfy(visible) ? content.channels : content.channels.filter(visible)
        case SpecialCategory.favorites:
            list = favorites.compactMap { content.byKey[$0] }.filter(visible)
        // Pela ordem em que foram vistos (não se ordenam).
        case SpecialCategory.recent:
            return recents.compactMap { content.byKey[$0] }.filter(visible)
        default:
            // Uma lista de favoritos extra: pela ordem dela, como os Favoritos.
            if let listId = FavoriteLists.listId(of: groupId) {
                list = (favoriteLists.first { $0.id == listId }?.keys ?? []).compactMap { content.byKey[$0] }.filter(visible)
                break
            }
            // Um grupo com ordem escolhida fica por essa ordem (mesmo com "Ordenar por nome").
            let ordered = orderedChannels(groupId, includeHidden: false)
            if prefs.channelOrder["\(playlistId):\(groupId)"] != nil { return ordered }
            list = ordered
        }
        if prefs.sort == Prefs.Sort.name {
            // Estável: com nomes iguais fica a ordem da lista.
            return list.enumerated().map { (name: $0.element.name.lowercased(), index: $0.offset, channel: $0.element) }
                .sorted { $0.name != $1.name ? $0.name < $1.name : $0.index < $1.index }
                .map(\.channel)
        }
        return list
    }

    /// Os últimos canais vistos (a fila por baixo da barra do player): os dos Recentes sem o que está a dar ([playing]), e primeiro
    /// o de onde se veio ([before]). Nem os que pedem PIN, nem os separadores das listas. Como no Android (ChannelCatalog).
    public func watchedLately(playing: String?, before: String?) -> [Channel] {
        HudRules.watchedLately(recents, playing: playing, before: before).compactMap { content.byKey[$0] }.filter {
            !isBlocked($0) && !isGroupHidden($0.categoryId) && !isChannelHidden($0) && !ListDividers.isDivider($0.name)
        }
    }

    /// O logótipo a mostrar: o escolhido para o canal, senão o da lista. (Os do guia ficam para depois.)
    public func logo(for channel: Channel) -> String? {
        if let chosen = prefs.channelLogos["\(playlistId):\(channel.key)"], !chosen.isEmpty { return chosen }
        return channel.logo
    }
}

extension PlaylistContent {
    /// A lista sem os canais bloqueados pelo controlo parental (eles ou o grupo deles), se há um PIN: no Modo TV Pro os canais já não estão nos grupos de cada
    /// lista, e apareciam (e abriam) sem o pedir.
    public func withoutLocked(_ prefs: Prefs) -> PlaylistContent {
        guard prefs.pinHash != nil else { return self }
        let id = playlist.id
        func open(_ c: Channel) -> Bool { !prefs.isLocked(id, c.categoryId) && !prefs.isChannelLocked(id, c.key) }
        let shown = channels.filter(open), spare = hidden.filter(open)
        guard shown.count != channels.count || spare.count != hidden.count else { return self }
        let keys = Set((shown + spare).map(\.key))
        return PlaylistContent(playlist: playlist, categories: categories, channels: shown, account: account, guideUrl: guideUrl, fetchedAt: fetchedAt, hidden: spare,
                               variants: variants.filter { keys.contains($0.key) }.mapValues { $0.filter(keys.contains) })
    }
}

extension Prefs {
    /// Os canais bloqueados depois de se bloquear ou desbloquear [channel], e com ele as [copies] do mesmo canal: com "Juntar versões" só se vê uma linha, e
    /// separadas outra vez as outras abriam sem o PIN.
    public func togglingLock(_ playlist: String, _ channel: String, copies: [String]) -> Set<String> {
        let all = Set(([channel] + copies).map { "\(playlist):\($0)" })
        return isChannelMarkedLocked(playlist, channel) ? lockedChannels.subtracting(all) : lockedChannels.union(all)
    }
}
