import GoatCore
import SwiftUI
#if os(tvOS)
import UIKit
#endif

/// Uma linha: o número, o nome com o que se sabe dela por baixo, e a lista em que está ([tag]).
struct SourceRow: Identifiable {
    let id: String
    let title: String
    var sub: String?
    var tag: String?
    var numbered = false
    var on = false
    var dim = false
    var icon: String?
    var act: () -> Void = {}
}

/// Os canais de reserva de um canal, na ilha: a página em que se está, a linha em que se está e a que se tem na mão. Com as teclas, OK pega numa linha e
/// pousa-a, ↑ ↓ mudam-na de sítio, e OK mantido tira-a. (Tudo o que se mexe: ver LiftList.)
@MainActor @Observable
final class SourcesCard: IslandKeys {
    /// As reservas pela ordem (no Modo TV Pro, as fontes do canal), juntar um canal, e de que lista elas vêm.
    enum Kind: String { case list, add, playlist }

    /// Uma página aberta: enquanto sai, ainda mostra o que tinha.
    @MainActor @Observable
    final class Page {
        let kind: Kind
        let clock = PopClock()
        @ObservationIgnored let list = LiftList()
        @ObservationIgnored let choice = PopChoice()
        /// A linha em que se está (−1: nos botões por baixo delas).
        fileprivate(set) var at = 0
        /// Já se andou nela: daí em diante a pílula não muda de sítio sozinha.
        @ObservationIgnored fileprivate var touched = false
        @ObservationIgnored fileprivate var keys: [String] = []

        init(_ kind: Kind) {
            self.kind = kind
            clock.tick = { [weak self] now in self.map { !$0.list.rests(now) } ?? false }
        }
    }

    static let key = "sources"

    private(set) var page: Page
    private(set) var choices: BackupChoices?
    private(set) var loading = true
    var query = "" { didSet { if query != oldValue { find() } } }
    private var results: [BackupHit] = []
    @ObservationIgnored private var finding: Task<Void, Never>?
    /// Quanto a linha da mão já andou com o dedo, em linhas.
    @ObservationIgnored private var carried: CGFloat = 0

    @ObservationIgnored let channel: Channel
    @ObservationIgnored private let mainId: String
    @ObservationIgnored private let model: AppModel
    /// Dá-los já no lugar do canal, e juntar uma lista à app; nil: aqui não se pode.
    @ObservationIgnored private let onTry: (([String]) -> Void)?
    @ObservationIgnored private let onAddPlaylist: (() -> Void)?
    @ObservationIgnored private let onClose: () -> Void

    init(_ model: AppModel, _ channel: Channel, mainId: String, onTry: (([String]) -> Void)?, onAddPlaylist: (() -> Void)?, onClose: @escaping () -> Void) {
        (self.model, self.channel, self.mainId, self.onTry, self.onAddPlaylist, self.onClose) = (model, channel, mainId, onTry, onAddPlaylist, onClose)
        // Sem lista de reserva ainda, começa-se por escolher uma.
        page = Page(model.backupOf(mainId) == nil && !model.proMode && model.playlists.count > 1 ? .playlist : .list)
    }

    var backup: Playlist? { model.backupOf(mainId) }
    /// Voltar daqui é sair.
    private var first: Bool { page.kind == .list || page.kind == .playlist && backup == nil }

    // MARK: Abrir e fechar

    func start() async {
        show()
        await load()
    }

    private func load() async {
        loading = true
        choices = model.proMode ? nil : await model.backupChoices(channel, mainId: mainId)
        loading = false
    }

    /// A ilha toma a forma da página de agora.
    private func show() {
        var part = IslandPart(key: Self.key, title: model.strings.r("backup_channel"), sub: channel.name)
        part.spring = IslandSpring(response: 0.52, damping: 0.80)
        part.panel = IslandPanel(form: "sources-" + page.kind.rawValue, round: 63, shade: 0, keys: self, onBack: { [weak self] in self?.back() },
                                 content: AnyView(SourcesView(card: self, page: page)))
        model.island.set(Self.key, .question, part)
    }

    func open(_ kind: Kind) {
        page = Page(kind)
        query = ""
        show()
    }

    func back() {
        if page.list.lifted { return drop() }
        if first { onClose() } else { open(.list) }
    }

    // MARK: O que há em cada página

    func rows(_ kind: Kind) -> [SourceRow] {
        switch kind {
        case .list: model.proMode ? pro : failovers
        case .add: found
        case .playlist: playlists
        }
    }

    private var pro: [SourceRow] {
        model.proSources(channel).map { source in
            SourceRow(id: "p\(source.index)", title: [AppModel.qualityLabel(source.quality), source.playlistName].compactMap { $0 }.joined(separator: " · "),
                      sub: [source.channelName, source.history].compactMap { $0 }.joined(separator: " · "), tag: source.down ? model.strings.r("pro_source_down") : nil) { [model, onClose] in
                onClose()
                model.tryProSource(source.index)
            }
        }
    }

    private var failovers: [SourceRow] {
        guard let choices else { return [] }
        return choices.failovers.compactMap { failover in
            choices.channel(of: failover).map {
                SourceRow(id: failover, title: $0.name, sub: model.failoverHistory(choices, failover), tag: model.failoverSource(choices, failover), numbered: true)
            }
        }
    }

    private var found: [SourceRow] {
        guard let choices else { return [] }
        let added = Set(choices.failovers)
        var rows = (blank ? choices.suggested : results).map { hit in
            let failover = choices.failover(hit.channel, fromMain: hit.fromMain), there = added.contains(failover)
            return SourceRow(id: hit.id, title: hit.channel.name, sub: there ? model.strings.r("backup_already_added") : nil, tag: model.failoverSource(choices, failover),
                             dim: there) { [weak self] in
                if !there { self?.save(choices.toggled(failover)) }
                self?.open(.list)
            }
        }
        #if os(tvOS)
        // (Na TV escreve-se no teclado do sistema, que esta linha abre.)
        rows.insert(SourceRow(id: "search", title: blank ? model.strings.r("backup_channel_search_all") : query, icon: "magnifyingglass") { [weak self] in
            TvKeyboard.shared.ask(self?.query ?? "") { self?.query = $0 }
        }, at: 0)
        #endif
        return rows
    }

    private var playlists: [SourceRow] {
        let s = model.strings, chosen = backup?.id
        var rows = model.playlists.filter { $0.id != mainId }.map { playlist in
            SourceRow(id: playlist.id, title: playlist.name, tag: playlist.type.label, on: playlist.id == chosen, icon: "list.bullet") { [weak self] in self?.use(playlist.id) }
        }
        if chosen != nil { rows.append(SourceRow(id: "none", title: s.r("backup_playlist_none"), icon: "xmark") { [weak self] in self?.use(nil) }) }
        if let onAddPlaylist {
            rows.append(SourceRow(id: "add", title: s.r("add_playlist").trimmingCharacters(in: CharacterSet(charactersIn: "+ ")), icon: "plus") { [onClose] in
                onClose()
                onAddPlaylist()
            })
        }
        return rows
    }

    var blank: Bool { query.trimmingCharacters(in: .whitespaces).isEmpty }
    /// Pega-se nas linhas para as mudar de sítio, e podem-se tirar.
    func lifts(_ kind: Kind) -> Bool { kind == .list && !model.proMode }

    /// Os botões por baixo das linhas: só na primeira página.
    func buttons(_ kind: Kind) -> [PopButton] {
        guard kind == .list, !model.proMode else { return [] }
        let s = model.strings
        var all: [PopButton] = []
        if let choices {
            let failovers = choices.failovers
            all.append(PopButton(label: s.r("backup_add_channel")) { [weak self] in self?.open(.add) })
            if let onTry, !failovers.isEmpty {
                all.append(PopButton(label: s.r("backup_channel_try")) { [onClose] in
                    onClose()
                    onTry(failovers)
                })
            }
            if !choices.automatic { all.append(PopButton(label: s.r("backup_reset_auto")) { [weak self] in self?.save(nil) }) }
        }
        if let backup { all.append(PopButton(label: s.r("backup_playlist") + ": " + backup.name) { [weak self] in self?.open(.playlist) }) }
        return all
    }

    /// O cimo de uma página: o que é, o que se sabe dela, e o que há a dizer antes das linhas (ou em vez delas).
    func head(_ kind: Kind) -> (title: String, state: String?, note: String?) {
        let s = model.strings
        switch kind {
        case .add: return (s.r("backup_add_channel"), nil, nil)
        case .playlist: return (s.r("backup_playlist"), nil, s.r("backup_playlist_sub"))
        case .list:
            if model.proMode { return (channel.name, s.r("pro_sources"), model.proSources(channel).isEmpty ? s.r("none") : s.r("pro_sources_intro")) }
            var note: String?
            if loading { note = s.r("backup_checking") } else if let choices { note = choices.none ? s.r("backup_none_note", channel.name) : nil } else { note = s.r("backup_unavailable", backup?.name ?? "") }
            let state = s.r(choices?.automatic != false ? "backup_channel_auto" : "backup_your_order")
            return (note == nil ? s.r("backup_failovers_intro", channel.name) : channel.name, state, note)
        }
    }

    func said(_ key: String) -> String { model.strings.r(key) }

    private func use(_ playlist: String?) {
        model.setBackupPlaylist(mainId, playlist)
        choices = nil
        open(.list)
        Task { await load() }
    }

    private func save(_ list: [String]?) {
        choices?.choice = list
        model.setBackupChoice(mainId, channel.key, list)
    }

    private func find() {
        finding?.cancel()
        finding = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled, let self, let choices = self.choices else { return }
            self.results = self.model.searchBackup(choices, self.query, except: self.channel.key)
        }
    }

    // MARK: Onde se está

    /// O que há agora em [page].
    func settle(_ page: Page) {
        let rows = self.rows(page.kind), before = page.keys, keys = rows.map(\.id)
        page.keys = keys
        page.list.lay(keys, now: page.clock.start())
        if keys.isEmpty {
            if page.kind == .list { leave(page) }
        } else if page.kind == .add, keys != before {
            // Outra pesquisa: fica na primeira que ainda se pode juntar.
            go(page, rows.firstIndex { !$0.dim } ?? 0)
        } else if before.isEmpty && !page.touched || page.at < 0 && buttons(page.kind).isEmpty {
            go(page, 0)
        } else if page.at >= keys.count {
            go(page, keys.count - 1)
        }
    }

    func point(_ row: Int) {
        page.touched = true
        go(page, row)
    }

    private func go(_ page: Page, _ row: Int) {
        guard !page.list.lifted, page.keys.indices.contains(row) else { return }
        page.at = row
        page.list.choose(row, now: page.clock.start())
        page.choice.show(false)
    }

    /// Passa para os botões por baixo da lista.
    func below() {
        page.touched = true
        leave(page)
    }

    private func leave(_ page: Page) {
        guard page.at != -1 else { return }
        page.at = -1
        _ = page.clock.start()
        page.choice.show(true)
    }

    // MARK: As teclas

    func move(_ dx: Int, _ dy: Int) -> Bool {
        let page = self.page
        page.touched = true
        if dx != 0 {
            if page.at < 0 { _ = page.choice.move(dx, 0) }
            return true
        }
        if page.list.lifted {
            shift(dy)
        } else if page.at < 0 {
            if !page.choice.move(0, dy), dy < 0 { go(page, page.keys.count - 1) }
        } else if page.keys.indices.contains(page.at + dy) {
            go(page, page.at + dy)
        } else if dy > 0, !buttons(page.kind).isEmpty {
            leave(page)
        }
        return true
    }

    func ok() {
        let page = self.page
        if page.at < 0 { return page.choice.pick() }
        let rows = self.rows(page.kind)
        guard rows.indices.contains(page.at) else { return }
        page.list.press(page.clock.start())
        if lifts(page.kind) { page.list.lift(!page.list.lifted, now: page.clock.start()) } else { rows[page.at].act() }
    }

    /// OK mantido, ou o apagar de um teclado: tira a linha em que se está.
    func hold() -> Bool {
        guard lifts(page.kind), page.at >= 0 else { return false }
        remove(page.at)
        return true
    }

    func erase() -> Bool { hold() }

    var spot: (id: String, spoken: String) {
        let page = self.page, rows = self.rows(page.kind)
        if page.at < 0 {
            let buttons = page.choice.buttons, chosen = page.choice.chosen
            return ("sources:button:\(chosen)", buttons.indices.contains(chosen) ? buttons[chosen].label : "")
        }
        guard rows.indices.contains(page.at) else { return ("sources:" + page.kind.rawValue, head(page.kind).title) }
        let row = rows[page.at]
        return ("sources:" + (page.list.lifted ? "held:" : "") + "\(page.at)", [row.title, row.sub, row.tag].compactMap { $0 }.joined(separator: ", "))
    }

    // MARK: Mudar a ordem

    func remove(_ row: Int) {
        guard page.keys.indices.contains(row), let failovers = choices?.failovers else { return }
        let key = page.keys[row]
        page.list.lift(false, now: page.clock.start())
        save(failovers.filter { $0 != key })
    }

    /// A linha da mão passa [by] lugares.
    private func shift(_ by: Int) {
        guard page.keys.indices.contains(page.at), let list = choices?.moved(page.keys[page.at], by: by) else { return }
        let key = page.keys[page.at]
        save(list)
        page.keys = list
        page.list.lay(list, now: page.clock.start())
        page.at = list.firstIndex(of: key) ?? 0
    }

    /// A linha [row] vai com o rato ou o dedo, que já andou [to] linhas desde que pegou nela.
    func carry(_ row: Int, _ to: CGFloat) {
        if !page.list.lifted {
            carried = 0
            point(row)
            page.list.lift(true, now: page.clock.start())
        }
        let step = page.list.drag(to - carried)
        carried = to
        _ = page.clock.start()
        if step != 0 { shift(step) }
    }

    func drop() {
        carried = 0
        page.list.lift(false, now: page.clock.start())
    }
}

/// Os canais de reserva de [channel], enquanto estiver no ecrã: a ilha abre-se com a lista deles.
struct SourcesNotice: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    var onTry: (([String]) -> Void)?
    var onAddPlaylist: (() -> Void)?
    let onClose: () -> Void
    @State private var card: SourcesCard?

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .task(id: channel.key) {
                guard let id = model.content?.playlist.id else { return onClose() }
                let made = SourcesCard(model, channel, mainId: id, onTry: onTry, onAddPlaylist: onAddPlaylist, onClose: onClose)
                card = made
                await made.start()
            }
            .onDisappear { model.island.finish(SourcesCard.key) }
    }
}

// MARK: Como se vê

private struct SourcesView: View {
    @Environment(\.islandFit) private var fit
    let card: SourcesCard
    let page: SourcesCard.Page

    static let dim = Color.white.opacity(0.6)
    /// À volta das linhas (e da pílula), nos números da TV.
    static let side: CGFloat = 18

    var body: some View {
        let width = min(fit(990), max(fit.card, fit.screen - 2 * fit.side)), rows = card.rows(page.kind), buttons = card.buttons(page.kind)
        VStack(alignment: .leading, spacing: 0) {
            head
            #if !os(tvOS)
            if page.kind == .add { SourceField(card: card).padding(.horizontal, fit(Self.side + 10)).padding(.bottom, fit(12)) }
            #endif
            if page.kind == .add {
                Text(card.said(card.blank ? "backup_suggested" : "backup_channel_results")).font(.goat(size: fit(24), weight: .medium)).foregroundStyle(Self.dim)
                    .padding(.horizontal, fit(Self.side + 28)).padding(.vertical, fit(10))
            }
            SourceRows(card: card, page: page, rows: rows, lifts: card.lifts(page.kind), width: width)
            if buttons.isEmpty {
                Color.clear.frame(height: fit(Self.side))
            } else {
                PopButtons(choice: page.choice, buttons: buttons, width: width - 2 * fit(Self.side + 18))
                    .padding(.horizontal, fit(Self.side + 18)).padding(.top, fit(20)).padding(.bottom, fit(36))
                    #if !os(tvOS)
                    .onHover { if $0 { card.below() } }
                    #endif
                    // (Acabados de medir, a pílula aparecia no primeiro.)
                    .task(id: buttons.count) { if page.at >= 0 { page.choice.show(false) } }
            }
        }
        .frame(width: width, alignment: .leading)
        .foregroundStyle(.white)
        .onChange(of: rows.map(\.id), initial: true) { card.settle(page) }
        // O rato ou o dedo está num dos botões.
        .onChange(of: page.choice.chosen) { if fit.touch { card.below() } }
    }

    private var head: some View {
        let head = card.head(page.kind), back = page.kind == .add || page.kind == .playlist && card.backup != nil
        let title = HStack(spacing: fit(18)) {
            if back { Image(systemName: "chevron.backward").font(.system(size: fit(26), weight: .bold)).foregroundStyle(Self.dim) }
            Text(head.title).font(.goat(size: fit(33), weight: .bold)).lineLimit(2)
        }
        .frame(maxWidth: .infinity, minHeight: fit(88), alignment: .leading)
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: fit(24)) {
                #if os(tvOS)
                title
                #else
                if back { Button { card.back() } label: { title.contentShape(Rectangle()) }.buttonStyle(.plain) } else { title }
                #endif
                if let state = head.state { Text(state).font(.goat(size: fit(24))).foregroundStyle(Self.dim).lineLimit(1) }
            }
            // (Num telemóvel o título ocupa duas linhas.)
            .padding(.vertical, fit(18))
            .frame(minHeight: fit(108))
            if let note = head.note { Text(note).font(.goat(size: fit(26))).foregroundStyle(Self.dim).fixedSize(horizontal: false, vertical: true).padding(.bottom, fit(24)) }
        }
        .padding(.horizontal, fit(Self.side + 26))
    }
}

/// As linhas, com a pílula branca naquela em que se está. Mais do que cinco e meia deslizam.
private struct SourceRows: View {
    @Environment(\.islandFit) private var fit
    @Environment(\.accessibilityReduceMotion) private var still
    let card: SourcesCard
    let page: SourcesCard.Page
    let rows: [SourceRow]
    let lifts: Bool
    let width: CGFloat

    /// (Num telemóvel cada linha tem de ter lugar para o dedo.)
    private var high: CGFloat { max(fit(96), !fit.touch ? 0 : fit.screen < 600 ? 54 : 48) }

    var body: some View {
        let pitch = high + fit(3), whole = pitch * CGFloat(rows.count), seen = min(whole, pitch * 5.5)
        if !rows.isEmpty {
            ScrollViewReader { scroll in
                // (No Mac há outro com este nome, ver Mac/Look.)
                SwiftUI.ScrollView(showsIndicators: false) {
                    ZStack(alignment: .topLeading) {
                        SourceInk(card: card, page: page, rows: rows, lifts: lifts, size: CGSize(width: width, height: whole), high: high, pitch: pitch)
                        VStack(spacing: 0) { ForEach(rows.indices, id: \.self) { Color.clear.frame(height: pitch).id($0) } }.allowsHitTesting(false).accessibilityHidden(true)
                    }
                    .frame(width: width, height: whole, alignment: .topLeading)
                }
                #if os(tvOS)
                .scrollDisabled(true)
                #else
                .scrollDisabled(whole <= seen + 1)
                #endif
                .frame(height: seen)
                .onChange(of: page.at) { _, at in if at >= 0 { withAnimation(.smooth(duration: 0.3)) { scroll.scrollTo(at) } } }
            }
            .onAppear { page.list.still = still }
        }
    }
}

private struct SourceInk: View {
    @Environment(\.islandFit) private var fit
    let card: SourcesCard
    let page: SourcesCard.Page
    let rows: [SourceRow]
    let lifts: Bool
    let size: CGSize
    let high: CGFloat
    let pitch: CGFloat

    /// Quanto cresce a linha que se tem na mão.
    private static let lift: CGFloat = 0.022

    var body: some View {
        let now = page.clock.now, list = page.list, held = list.held(now), chosen = list.chosen
        let grown = (1 + Self.lift * held) * (1 - list.sunk(now)), wide = (size.width - 2 * fit(SourcesView.side)) * grown, tall = high * grown
        let pill = CGRect(x: (size.width - wide) / 2, y: list.pill(now) * pitch - (tall - high) / 2, width: wide, height: tall)
        // (Com o dedo ou o rato não se está numa linha em que não se pode carregar.)
        let here = page.at >= 0 && !(fit.touch && rows.indices.contains(page.at) && rows[page.at].dim)
        PopInk(window: CGRect(origin: .zero, size: size), round: 0, pill: pill, pillSeen: here ? 1 : 0) { color in
            ZStack(alignment: .topLeading) {
                ForEach(Array(rows.enumerated()), id: \.element.id) { i, row in
                    // (Por baixo da que vai na mão não se veem as letras das outras.)
                    if color == .white || held < 0.01 || i == chosen {
                        SourceLine(card: card, row: row, index: i, chosen: page.at == i, lifts: lifts, color: color, pitch: pitch)
                            .frame(width: size.width, height: high)
                            .scaleEffect(i == chosen ? 1 + Self.lift * held : 1)
                            .opacity(list.dim(row.id, now) * (row.dim ? 0.45 : 1))
                            .offset(y: list.place(row.id, now) * pitch)
                    }
                }
            }
        }
    }
}

private struct SourceLine: View {
    @Environment(\.islandFit) private var fit
    let card: SourcesCard
    let row: SourceRow
    let index: Int
    let chosen: Bool
    let lifts: Bool
    let color: Color
    let pitch: CGFloat

    /// O que se escreve em branco também se carrega; por baixo da pílula é só o desenho.
    private var live: Bool { fit.touch && color == .white }
    /// Num telemóvel ao alto: a lista de onde vem fica por baixo do nome, que com ela ao lado não cabia, e as letras são maiores.
    private var narrow: Bool { fit.touch && fit.screen < 600 }
    private var grown: CGFloat { narrow ? 1.14 : 1 }

    var body: some View {
        HStack(spacing: 0) {
            #if os(tvOS)
            words.accessibilityHidden(true)
            #else
            if live {
                Button {
                    card.point(index)
                    if !lifts { row.act() }
                } label: { words.contentShape(Rectangle()) }
                    .buttonStyle(.plain)
                    .simultaneousGesture(LongPressGesture(minimumDuration: 0.5).onEnded { _ in if lifts { card.remove(index) } })
                    .onHover { if $0 { card.point(index) } }
                    .accessibilityLabel([row.title, row.sub, row.tag].compactMap { $0 }.joined(separator: ", "))
                    .accessibilityAddTraits(row.on ? .isSelected : [])
            } else {
                words.accessibilityHidden(true)
            }
            if lifts { handles }
            #endif
        }
    }

    private var words: some View {
        let under = narrow ? [row.sub, row.tag].compactMap { $0 }.joined(separator: " · ") : row.sub ?? ""
        return HStack(spacing: fit(24)) {
            if row.numbered { Text("\(index + 1)").font(.goat(size: fit(28) * grown, weight: .medium).monospacedDigit()).foregroundStyle(color.opacity(0.5)).frame(width: fit(30) * grown) }
            if let icon = row.icon { Image(systemName: icon).font(.system(size: fit(28) * grown, weight: .semibold)).frame(width: fit(36) * grown) }
            VStack(alignment: .leading, spacing: 0) {
                Text(row.title).font(.goat(size: fit(29) * grown, weight: .semibold))
                if !under.isEmpty { Text(under).font(.goat(size: fit(23) * grown).monospacedDigit()).foregroundStyle(color.opacity(0.64)) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if !narrow, let tag = row.tag {
                Text(tag).font(.goat(size: fit(22.5), weight: .medium)).foregroundStyle(color.opacity(0.78)).padding(.horizontal, fit(20)).padding(.vertical, fit(6))
                    .background(Color(red: 0x80 / 255, green: 0x82 / 255, blue: 0x8C / 255).opacity(0.26), in: Capsule())
            }
            if row.on { Image(systemName: "checkmark").font(.system(size: fit(27), weight: .bold)) }
        }
        .lineLimit(1)
        .foregroundStyle(color)
        .padding(.leading, fit(SourcesView.side + 32))
        .padding(.trailing, fit(SourcesView.side + (lifts && fit.touch ? 12 : 30)))
        .frame(maxHeight: .infinity)
    }

    #if !os(tvOS)
    /// Por onde se leva uma linha com o rato ou o dedo, e o que a tira. (Sem rato a pega vê-se em todas.)
    private var handles: some View {
        HStack(spacing: 0) {
            grip
            cross.frame(width: max(fit(68), Desktop.touch(34)))
        }
        .padding(.trailing, fit(SourcesView.side + 8))
        .accessibilityHidden(!live)
    }

    @ViewBuilder private var grip: some View {
        let lines = ZStack {
            if chosen || !Desktop.on { Image(systemName: "line.3.horizontal").font(.system(size: fit(30), weight: .semibold)).foregroundStyle(color.opacity(chosen ? 1 : 0.5)) }
        }
        .frame(width: max(fit(76), Desktop.touch(34))).frame(maxHeight: .infinity).contentShape(Rectangle())
        if live {
            // (Conta-se do ecrã: a linha anda com o dedo.)
            lines.highPriorityGesture(DragGesture(minimumDistance: 2, coordinateSpace: .global).onChanged { card.carry(index, $0.translation.height / pitch) }.onEnded { _ in card.drop() })
                .accessibilityLabel(card.said("backup_failovers_hint_phone"))
        } else {
            lines
        }
    }

    @ViewBuilder private var cross: some View {
        let mark = Image(systemName: "xmark").font(.system(size: fit(26), weight: .bold)).foregroundStyle(color).frame(maxWidth: .infinity, maxHeight: .infinity)
        if !chosen {
            Color.clear
        } else if live {
            Button { card.remove(index) } label: { mark.contentShape(Rectangle()) }.buttonStyle(.plain).accessibilityLabel(card.said("backup_failover_remove"))
        } else {
            mark
        }
    }
    #endif
}

#if !os(tvOS)
/// O campo da procura: escreve-se logo nele.
private struct SourceField: View {
    @Environment(\.islandFit) private var fit
    @Bindable var card: SourcesCard
    @FocusState private var writing: Bool

    var body: some View {
        HStack(spacing: fit(18)) {
            Image(systemName: "magnifyingglass").font(.system(size: fit(28), weight: .semibold)).foregroundStyle(SourcesView.dim)
            TextField("", text: $card.query, prompt: Text(card.said("backup_channel_search_all")).foregroundStyle(Color.white.opacity(0.45)))
                .textFieldStyle(.plain).font(.goat(size: fit(30))).focused($writing).autocorrectionDisabled()
                #if os(iOS)
                .textInputAutocapitalization(.never).submitLabel(.search)
                #endif
        }
        .padding(.horizontal, fit(26)).frame(height: max(fit(84), Desktop.touch(40)))
        .background(Color.white.opacity(0.11), in: Capsule())
        .onAppear { if Desktop.on { writing = true } }
    }
}
#endif

#if os(tvOS)
/// O teclado do sistema por cima de tudo, para escrever uma coisa: na TV só um campo do UIKit o abre a pedido.
@MainActor
final class TvKeyboard: NSObject, UITextFieldDelegate {
    static let shared = TvKeyboard()
    private var field: UITextField?
    private var done: (String) -> Void = { _ in }

    func ask(_ text: String, done: @escaping (String) -> Void) {
        guard field == nil, let window = UIApplication.shared.connectedScenes.compactMap({ ($0 as? UIWindowScene)?.keyWindow }).first else { return }
        let field = UITextField(frame: CGRect(x: 0, y: -100, width: 10, height: 10))
        field.text = text
        field.autocorrectionType = .no
        field.autocapitalizationType = .none
        field.returnKeyType = .search
        field.delegate = self
        window.addSubview(field)
        (self.field, self.done) = (field, done)
        field.becomeFirstResponder()
    }

    func textFieldShouldReturn(_ field: UITextField) -> Bool {
        field.resignFirstResponder()
        return true
    }

    func textFieldDidEndEditing(_ field: UITextField) {
        let text = field.text ?? ""
        field.removeFromSuperview()
        self.field = nil
        done(text)
    }
}
#endif
