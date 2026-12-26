import GoatCore
import SwiftUI
import UIKit

/// A lista de canais do tema "ao lado da imagem", por cima do vídeo. Fica sempre montada, já com tudo pronto, e só se vê quando se abre: aqui enche-se com o que
/// o modelo sabe e recebem-se as teclas; o resto é do ListController. Faz o que a clássica faz.
struct NewChannelList: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var menus
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.displayScale) private var pixels

    let controller: ListController
    /// O que está aberto; nil: fechada.
    let level: ListDriver.Level?
    /// As definições (ou as gravações) estão abertas: a imagem fica ao lado para elas.
    let aside: Bool
    /// O grupo que se percorre.
    let group: String
    /// O canal de quem se vê o guia.
    let guide: Channel?
    let now: Int64
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    /// Os atalhos à esquerda dos grupos: os da app e, a partir de [own], os escolhidos nas definições.
    let shortcuts: [ListShortcut]
    let own: Int
    let run: (ListController.Order) -> Void
    let back: () -> Void
    let touch: () -> Void
    let onPlay: (Channel) -> Void
    let onCatchup: (Channel, EpgEntry) -> Void
    let onGuideBack: () -> Void

    /// O canal do guia, também enquanto ele se fecha.
    @State private var last: Channel?
    /// OK mantido na linha em que se está, e onde está o logótipo dela: corre um traço à volta dele.
    @State private var spot = RowSpot()
    @State private var held: ListStage.Piece?
    @State private var look = BesideLook()

    /// O que muda o que a lista diz.
    private struct Facts: Equatable {
        let playlist: String?
        let group: String
        let count: Int
        let playing: Int?
        let guide: Int
        let minute: Int64
        let favorites: [String]
        let numbers: Bool
        let programmes: Bool
        /// O que pede o PIN: os canais, os grupos, o que já se abriu, e se há PIN.
        let locks: [Set<String>]
        let language: String
    }

    private var channels: [Channel] { model.switching ? [] : model.channels(in: group) }

    private var facts: Facts {
        let prefs = model.prefs, id = model.content?.playlist.id
        return Facts(playlist: id, group: group, count: channels.count, playing: model.current?.uid, guide: model.guideVersion, minute: now / 60_000,
                     favorites: id.flatMap { model.favorites[$0] } ?? [], numbers: prefs.showNumbers, programmes: prefs.epgInList, locks: prefs.pinHash == nil ? [] : [prefs.lockedChannels, prefs.lockedGroups, model.unlocked],
                     language: model.strings.watchingNow)
    }

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                StageSurface(stage: controller.stage)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
                BesideUnder(controller: controller, look: look, now: now, empty: level == .channels && !model.switching && channels.isEmpty ? group : nil)
                if let logo = held?.logo {
                    // (Os sítios contam-se da esquerda.)
                    Color.clear.holdRing(spot, round: held?.logoRound ?? 0, color: .white).frame(width: logo.width, height: logo.height).offset(x: logo.minX, y: logo.minY)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                        .environment(\.layoutDirection, .leftToRight)
                        .allowsHitTesting(false)
                }
                if level != nil { keys }
                if let channel = guide ?? (controller.guideAlpha > 0 ? last : nil) {
                    BesideGuide(channel: channel, list: controller, look: look, now: now, open: guide != nil, focus: focus, touch: touch, onPlay: { onPlay(channel) },
                                onCatchup: { onCatchup(channel, $0) }, onBack: onGuideBack)
                        .id(channel.uid)
                }
            }
            .onChange(of: BesideLook(model.prefs, size: geo.size, pixels: pixels, rtl: direction == .rightToLeft, still: still), initial: true) { _, new in
                look = new
                controller.fit(new)
            }
        }
        .ignoresSafeArea()
        .onChange(of: facts, initial: true) { _, _ in fill() }
        .onChange(of: rows, initial: true) { _, rows in fill(rows) }
        .onChange(of: shortcuts, initial: true) { _, _ in controller.set(shortcuts: shortcuts, own: own, home: own - 1, title: model.strings.r("beside_own")) }
        .onChange(of: model.prefs.besideColor, initial: true) { _, on in controller.glow(on) }
        .onChange(of: level, initial: true) { was, now in turn(was == now ? nil : was, now) }
        .onChange(of: aside, initial: true) { _, on in if on || controller.shown { controller.keep(on) } }
        .onChange(of: guide?.uid) { _, uid in
            if let guide { last = guide }
            controller.guide(uid != nil)
        }
        // O guia do canal em que se está, se faltar (Xtream).
        .task(id: "\(controller.driver.at)|\(level == .channels)") {
            guard level == .channels, model.prefs.epgInList else { return }
            try? await Task.sleep(for: .milliseconds(250))
            if !Task.isCancelled, let channel = controller.chosen, model.programmes(for: channel).isEmpty { model.requestShortEpg(channel) }
        }
    }

    /// Fica com o foco enquanto a lista está aberta: as teclas são dela, sem uma vista por canal.
    private var keys: some View {
        // (Para o menu e o VoiceOver saberem o canal em que se parou.)
        let _ = controller.rested
        return Button {
            menus.tap {
                touch()
                if let order = controller.select() { run(order) }
            }
        } label: {
            Color.black.opacity(0.001).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(InvisibleButtonStyle())
        .focused(focus, equals: .list)
        .disabled(guide != nil)
        .accessibilityIdentifier("newlist")
        .accessibilityLabel(spoken)
        .onMoveCommand { direction in
            touch()
            if let order = controller.move(direction) { run(order) }
        }
        .onExitCommand(perform: back)
        .holds(spot, model.strings.r("more"), open: hold)
        .onChange(of: spot.held) { _, on in if on { held = controller.piece(picture: false) } }
        .task {
            try? await Task.sleep(for: .milliseconds(30))
            focus.wrappedValue = .list
        }
    }

    /// Manter OK: o menu do canal em que se está, ou o de uma lista de canais, sai da linha dele, tal como está pintada.
    private func hold() {
        touch()
        let model = self.model, group = self.group, focus = self.focus
        guard level == .channels || level == .playlists, let piece = controller.piece(picture: true) else { return }
        let page: (String?) -> PopPage
        if level == .channels {
            guard let channel = controller.chosen else { return }
            page = { ChannelRows.page($0, channel, group, model) }
        } else {
            guard let id = controller.row?.id, let playlist = model.playlists.first(where: { $0.id == id }) else { return }
            page = { _ in ChannelRows.playlist(playlist, model, before: back) }
        }
        menus.open(from: piece.box, round: piece.round, page: page, back: { focus.wrappedValue = .list }) { _ in
            if let image = piece.image { Image(uiImage: image).resizable() }
        }
    }

    /// O que o VoiceOver diz de onde se está.
    private var spoken: String {
        guard let level else { return "" }
        if level == .channels {
            guard let channel = controller.chosen else { return "" }
            let text = Self.text(of: channel, model)
            return [text.number, text.name, text.programme, text.left].compactMap { $0 }.joined(separator: ", ")
        }
        if let it = controller.spot?.shortcut { return [it.name, it.about].compactMap { $0 }.joined(separator: ", ") }
        return [controller.row?.name, controller.row?.more].compactMap { $0 }.joined(separator: ", ")
    }

    // MARK: Encher

    private func fill() {
        let model = self.model
        controller.textOf = { Self.text(of: $0, model) }
        controller.logoOf = { model.logo(for: $0) }
        controller.set(channels: channels, playing: model.current)
    }

    private static func text(of channel: Channel, _ model: AppModel) -> ListChannelText {
        let prefs = model.prefs, s = model.strings, now = nowMs(), playing = channel.uid == model.current?.uid
        let programme = prefs.epgInList ? Guide.nowNext(model.programmes(for: channel), now: now).now : nil
        var text = ListChannelText(name: channel.name)
        if prefs.showNumbers { text.number = "\(channel.num)" }
        if let programme {
            text.programme = programme.title
            text.left = s.minutesLeft(programme, now)
            text.done = programme.progress(now: now)
        } else if playing {
            text.programme = s.watchingNow
        } else if prefs.epgInList {
            text.programme = s.noGuideInfo
        }
        text.favorite = model.isFavorite(channel)
        text.locked = model.hasPadlock(channel)
        text.live = playing
        text.quality = model.proQualityLabel(channel)
        return text
    }

    /// Os grupos ou, com o menu das listas aberto, as listas de canais.
    private var rows: [ListRow] {
        let s = model.strings
        if level == .playlists {
            return model.playlists.map { ListRow(id: $0.id, name: $0.name, more: $0.type.label, check: $0.id == model.content?.playlist.id) } + [ListRow(id: Self.add, name: s.r("add_playlist"))]
        }
        return model.groups.map { group in
            let lock: ListRow.Lock = !model.isGroupLockable(group.id) ? .none : model.isGroupLocked(group.id) ? .closed : .open
            return ListRow(id: group.id, name: group.name, more: s.channelCount(model.channels(in: group.id).count), lock: lock)
        }
    }

    /// A linha "Adicionar lista".
    static let add = "add"

    private func fill(_ rows: [ListRow]) {
        let lists = level == .playlists
        controller.set(rows: rows, chosen: rows.firstIndex { lists ? $0.check : $0.id == group } ?? 0, heading: lists ? model.strings.r("playlists") : nil,
                       hint: lists ? model.strings.r("playlist_hold_hint") : nil)
    }

    private func turn(_ was: ListDriver.Level?, _ now: ListDriver.Level?) {
        guard let now else { return controller.close() }
        if was == nil { controller.open() }
        fill(rows)
        controller.turn(to: now)
    }
}

extension BesideLook {
    /// O ecrã como está, com a interface e o texto no tamanho escolhido.
    init(_ prefs: Prefs, size: CGSize, pixels: CGFloat, rtl: Bool, still: Bool) {
        self.init(size: size, unit: 1.5 * CGFloat(prefs.uiScale) / 100, pixels: pixels, text: CGFloat(Prefs.TextSize.scale(prefs.textSize)), rtl: rtl, accent: prefs.accent, logos: prefs.showLogos, still: still)
    }
}

extension Strings {
    /// Quanto falta de um programa.
    func minutesLeft(_ programme: EpgEntry, _ now: Int64) -> String { r("minutes_left", "\(max(0, (programme.endMs - now + 59_999) / 60_000))") }

    /// "Agora": a etiqueta da app está em maiúsculas em algumas línguas, e aqui é uma palavra como a hora ao lado.
    var nowWord: String {
        let word = r("now").lowercased(with: locale)
        return word.prefix(1).uppercased(with: locale) + word.dropFirst()
    }
}

/// O que se vê por baixo da imagem com a lista aberta: o que dá a seguir no canal em que se está, o que está a dar nos canais do grupo, ou o que o atalho faz.
private struct BesideUnder: View {
    @Environment(AppModel.self) private var model
    let controller: ListController
    let look: BesideLook
    let now: Int64
    /// O grupo aberto, se não tem canais.
    let empty: String?

    /// O nome de um atalho (ou do grupo sem canais) e o que há a dizer dele.
    private struct Said: Equatable {
        let title: String
        let text: String?
    }

    private func said(_ shortcut: ListShortcut?) -> Said? {
        if let shortcut { return Said(title: shortcut.name, text: shortcut.about) }
        return empty.map { id in Said(title: model.groups.first { $0.id == id }?.name ?? "", text: model.strings.nothing(in: id)) }
    }

    var body: some View {
        let spot = controller.spot, shortcut = spot?.shortcut, picture = look.picture
        if look.size.width > 0 {
            ZStack(alignment: .topLeading) {
                UnderPicture(look: look, top: picture.cardsTop) {
                    AtRest(value: shortcut == nil ? spot : nil) { spot in
                        ProgrammeCards(cards: cards(spot), look: look, badge: controller.badge)
                    }
                }
                UnderPicture(look: look, top: picture.wordsTop) {
                    AtRest(value: said(shortcut), rest: .milliseconds(60)) { UnderWords(look: look, title: $0.title, text: $0.text) }
                }
            }
            .modifier(Seen(controller: controller))
        }
    }

    /// (Só isto muda em cada frame.)
    private struct Seen: ViewModifier {
        let controller: ListController
        func body(content: Content) -> some View { content.opacity(controller.under) }
    }

    private func cards(_ spot: ListController.Spot) -> [ProgrammeCard] {
        let _ = model.guideVersion
        let s = model.strings, now = max(self.now, nowMs())
        func card(_ channel: Channel, _ programme: EpgEntry?, _ top: String, named: Bool) -> ProgrammeCard {
            ProgrammeCard(id: "\(channel.uid)|\(programme?.startMs ?? 0)", channel: channel, programme: programme, top: top, title: programme?.title ?? s.noGuideInfo,
                          done: programme.flatMap { $0.isOn(at: now) ? $0.progress(now: now) : nil }, named: named)
        }
        switch spot {
        case .channel(let channel):
            return Array(model.programmes(for: channel).filter { $0.endMs > now }.prefix(BesideSize.cards)).map { card(channel, $0, $0.isOn(at: now) ? s.nowWord : hhmm($0.start), named: false) }
        case .group(let id):
            if model.isGroupLocked(id) { return [] }
            return Array(model.channels(in: id).prefix(BesideSize.cards)).map { card($0, Guide.nowNext(model.programmes(for: $0), now: now).now, $0.name, named: true) }
        case .shortcut: return []
        }
    }
}
