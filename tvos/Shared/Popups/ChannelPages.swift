import GoatCore
import SwiftUI

/// A escolha de um canal nas páginas de um menu: a lista (podendo ser mais do que uma), o grupo e o canal, ou o nome dele escrito. É a mesma para juntar um
/// canal aos que estão a dar e para mudar o de um deles ([slot]).
@MainActor @Observable
final class ChannelPages {
    /// As páginas: a primeira (para juntar um canal, ou para mudar o de um dos extra), a de uma lista, a de um grupo dela, e a da procura.
    static let root = "add", change = "add:change"
    private static let list = "add:list\n", group = "add:group\n", search = "add:search\n"
    private static let most = 200

    @ObservationIgnored private let model: AppModel
    /// O lugar do canal extra que vai mudar (larga a ligação dele); nil: junta mais um. E qual é ele, para quem entra por [change].
    @ObservationIgnored private var slot: Int?
    @ObservationIgnored private let extra: () -> Int?
    /// Escolheu-se um, para este lugar (nil: juntou-se).
    @ObservationIgnored var picked: (Int?) -> Void = { _ in }

    private var loaded: [String: PlaylistContent] = [:]
    private var failed: [String: String] = [:]
    private(set) var query = ""
    private var found: [Channel]?
    @ObservationIgnored private var loading: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var finding: Task<Void, Never>?
    /// As linhas de uma página muito grande só se fazem uma vez. [key]: o que as muda.
    @ObservationIgnored private var made: (key: String, items: [PopItem]) = ("", [])

    init(_ model: AppModel, extra: @escaping () -> Int? = { nil }) { (self.model, self.extra) = (model, extra) }

    /// O menu fechou-se: da próxima vez não há nada escrito, e uma lista que não abriu volta a tentar.
    func reset() {
        loading.values.forEach { $0.cancel() }
        finding?.cancel()
        (loading, loaded, failed, query, found, made) = ([:], [:], [:], "", nil, ("", []))
    }

    /// A página [at], se for uma destas; a primeira chama-se [title].
    func page(_ at: String?, title: String, icon: String) -> PopPage? {
        guard let at, at.hasPrefix(Self.root) else { return nil }
        if at == Self.root { slot = nil } else if at == Self.change { slot = extra() }
        let allowed = model.playlists.filter { model.secondAllowed($0, replacing: slot) }
        if at == Self.root || at == Self.change {
            // Só podendo ser uma, é logo ela.
            if allowed.count == 1 { return groups(allowed[0], title, icon) }
            return playlists(allowed, title, icon)
        }
        let steps = at.split(separator: "\n", maxSplits: 2, omittingEmptySubsequences: false).map(String.init)
        guard steps.count > 1, let playlist = model.playlists.first(where: { $0.id == steps[1] }) else { return nil }
        if at.hasPrefix(Self.list) { return groups(playlist, playlist.name, "list.bullet") }
        if at.hasPrefix(Self.search) { return search(playlist) }
        return steps.count > 2 ? channels(playlist, steps[2]) : nil
    }

    /// As listas permitidas primeiro; as outras ficam no fim, com a razão.
    private func playlists(_ allowed: [Playlist], _ title: String, _ icon: String) -> PopPage {
        let s = model.strings, open = model.content?.playlist.id, others = model.playlists.filter { p in !allowed.contains { $0.id == p.id } }
        let items = allowed.map { PopItem(id: $0.id, title: $0.name, icon: "list.bullet", value: $0.id == open ? s.r("current_playlist") : nil, into: Self.list + $0.id) }
        return PopPage(title: title, icon: icon, items: items, note: allowed.isEmpty ? s.r("second_needs_other") : others.isEmpty ? nil : s.r("second_one_connection"))
    }

    /// O que há em [playlist]: a que está aberta já se sabe; outra vem da cache, ou descarrega-se.
    private func contents(of playlist: Playlist) -> PlaylistContent? {
        if let open = model.content, open.playlist.id == playlist.id { return open }
        if let known = loaded[playlist.id] { return known }
        guard loading[playlist.id] == nil else { return nil }
        loading[playlist.id] = Task { [weak self, model] in
            do {
                let content = try await model.loadForSecond(playlist)
                if !Task.isCancelled { self?.loaded[playlist.id] = content }
            } catch {
                if !Task.isCancelled { self?.failed[playlist.id] = model.strings.sourceError(error) }
            }
        }
        return nil
    }

    private func groups(_ playlist: Playlist, _ title: String, _ icon: String) -> PopPage {
        let s = model.strings
        guard let content = contents(of: playlist) else { return PopPage(title: title, icon: icon, items: [], note: failed[playlist.id] ?? s.r("loading_short")) }
        let items = model.groupsForSecond(content).map { PopItem(id: $0.id, title: $0.name, into: Self.group + playlist.id + "\n" + $0.id) }
        return PopPage(title: title, icon: icon, items: [PopItem(id: "search", title: s.r("search"), icon: "magnifyingglass", into: Self.search + playlist.id)] + items)
    }

    /// Os canais de um grupo.
    private func channels(_ playlist: Playlist, _ group: String) -> PopPage {
        let s = model.strings
        guard let content = contents(of: playlist) else { return PopPage(title: "", items: [], note: s.r("loading_short")) }
        let name = model.groupsForSecond(content).first { $0.id == group }?.name ?? ""
        let items = kept("\(playlist.id)|\(group)|\(content.channels.count)|\(model.prefs.showNumbers)|\(model.prefs.showLogos)") {
            rows(content, model.channelsForSecond(content, group)) { _ in group }
        }
        return PopPage(title: name, items: items, note: items.isEmpty ? s.r("no_channels_in_group") : nil)
    }

    /// Procura-se o nome na lista toda.
    private func search(_ playlist: Playlist) -> PopPage {
        let s = model.strings, hits = found
        guard let content = contents(of: playlist) else { return PopPage(title: s.r("search"), icon: "magnifyingglass", items: [], note: s.r("loading_short")) }
        let items = hits.map { rows(content, $0) { $0.categoryId } } ?? []
        let field = PopField(text: query, prompt: s.r("search")) { [weak self] in self?.look(for: $0, in: content) }
        return PopPage(title: s.r("search"), icon: "magnifyingglass", items: items, note: hits.map { $0.isEmpty ? s.r("search_no_results") : nil } ?? s.r("search_min_chars"), field: field)
    }

    private func look(for text: String, in content: PlaylistContent) {
        query = text
        finding?.cancel()
        let text = text.trimmingCharacters(in: .whitespaces)
        guard text.count >= 2 else { return found = nil }
        let all = model.channelsForSecond(content, SpecialCategory.all), most = Self.most
        finding = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(200))
            guard !Task.isCancelled else { return }
            // Fora da thread principal: numa lista grande são dezenas de milhares de nomes.
            let hits = await Task.detached(priority: .userInitiated) { Array(all.lazy.filter { $0.name.localizedCaseInsensitiveContains(text) }.prefix(most)) }.value
            if !Task.isCancelled { self?.found = hits }
        }
    }

    private func rows(_ content: PlaylistContent, _ channels: [Channel], _ group: @escaping (Channel) -> String) -> [PopItem] {
        let prefs = model.prefs
        return channels.map { channel in
            // Um canal com PIN: pede-o antes de abrir, como na lista dos canais.
            PopItem(id: "c\(channel.uid)", title: prefs.showNumbers ? "\(channel.num)  \(channel.name)" : channel.name, spoken: prefs.showNumbers ? "\(channel.name), \(channel.num)" : nil,
                    value: prefs.isChannelLocked(content.playlist.id, channel.key) ? "🔒" : nil, logo: prefs.showLogos ? channel : nil) { [weak self] in
                guard let self else { return }
                self.model.openExtra(content, channel, groupId: group(channel), slot: self.slot)
                self.picked(self.slot)
            }
        }
    }

    private func kept(_ key: String, _ make: () -> [PopItem]) -> [PopItem] {
        if made.key != key { made = (key, make()) }
        return made.items
    }
}

#if !os(tvOS)
/// Um botão que escolhe um canal: as listas, os grupos e os canais crescem dele. [slot]: para o lugar de um dos extra; nil: junta mais um.
struct ChannelPicker<Label: View>: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    var slot: Int?
    let title: String
    let symbol: String
    @ViewBuilder let label: Label
    @State private var spot = RowSpot()

    var body: some View {
        Button(action: open) { label }
            .buttonStyle(.plain)
            .rowSpot(spot, round: .greatestFiniteMagnitude)
            .help(title)
            .accessibilityLabel(title)
    }

    private func open() {
        let slot = self.slot, title = self.title, symbol = self.symbol, first = slot == nil ? ChannelPages.root : ChannelPages.change
        let pages = ChannelPages(model) { slot }
        rows.open(.icon, from: spot.box(), round: spot.round, page: { pages.page($0 ?? first, title: title, icon: symbol) ?? PopPage(title: title, items: []) }, gone: { pages.reset() }) { color in
            Image(systemName: symbol).font(.system(size: PopSizes.here.symbol, weight: .semibold)).foregroundStyle(color).frame(maxWidth: .infinity)
        }
    }
}
#endif
