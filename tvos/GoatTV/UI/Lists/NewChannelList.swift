import GoatCore
import SwiftUI
import UIKit

/// Uma das listas de canais novas (Definições → Aspeto → Lista de canais), por cima do vídeo. Fica sempre montada, já com tudo pronto, e só se vê quando se
/// abre: aqui enche-se com o que o modelo sabe e recebem-se as teclas; o resto é do ListController. Faz o que a clássica faz, e é preta em todos os temas.
struct NewChannelList: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var menus
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.displayScale) private var pixels

    let controller: ListController
    /// O que está aberto; nil: fechada.
    let level: ListDriver.Level?
    /// O grupo que se percorre.
    let group: String
    /// O canal de quem se vê o guia.
    let guide: Channel?
    let now: Int64
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    /// Os botões ao pé dos grupos, em duas filas.
    let buttons: [[ListRow]]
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
    @State private var held: ListController.Piece?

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

    /// As medidas e as cores com que se pinta.
    private struct Look: Equatable {
        let size: CGSize
        let scale: Int
        let text: Double
        let accent: String
        let logos: Bool
        let still: Bool
        let rtl: Bool
        let guide: CGFloat
    }

    private var rtl: Bool { direction == .rightToLeft }
    /// Um ponto do desenho (1280 na largura do ecrã), com a interface no tamanho escolhido.
    private var unit: CGFloat { 1.5 * CGFloat(model.prefs.uiScale) / 100 }
    private var channels: [Channel] { model.switching ? [] : model.channels(in: group) }

    private var facts: Facts {
        let prefs = model.prefs, id = model.content?.playlist.id
        return Facts(playlist: id, group: group, count: channels.count, playing: model.current?.uid, guide: model.guideVersion, minute: now / 60_000,
                     favorites: id.flatMap { model.favorites[$0] } ?? [], numbers: prefs.showNumbers, programmes: prefs.epgInList, locks: prefs.pinHash == nil ? [] : [prefs.lockedChannels, prefs.lockedGroups, model.unlocked],
                     language: model.strings.watchingNow)
    }

    private func look(_ size: CGSize) -> Look {
        let prefs = model.prefs
        // A mesma largura que o guia tem ao lado da lista clássica, sem passar do ecrã.
        let guide = min(model.panelPoints(prefs.panelWidth + 150), size.width - 260 * unit)
        return Look(size: size, scale: prefs.uiScale, text: Self.text(prefs.textSize), accent: prefs.accent, logos: prefs.showLogos, still: still, rtl: rtl, guide: guide)
    }

    private static func text(_ size: String) -> Double { size == "small" ? 0.9 : size == "large" ? 1.15 : 1 }

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                StageSurface(stage: controller.stage)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
                if let logo = held?.logo {
                    Color.clear.holdRing(spot, round: held?.logoRound ?? 0, color: .white).frame(width: logo.width, height: logo.height).offset(x: logo.minX, y: logo.minY).allowsHitTesting(false)
                }
                if level != nil { keys }
                if let channel = guide ?? (controller.guideBox == nil ? nil : last) { panel(channel) }
            }
            .onChange(of: look(geo.size), initial: true) { _, look in fit(look) }
        }
        .ignoresSafeArea()
        // O sítio de cada coisa conta-se da esquerda; quem troca os lados em árabe é a própria lista.
        .onChange(of: facts, initial: true) { _, _ in fill() }
        .onChange(of: rows, initial: true) { _, rows in fill(rows) }
        .onChange(of: level) { was, now in turn(was, now) }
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
            if let order = controller.move(direction, rtl: rtl) { run(order) }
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
        menus.open(from: piece.box, round: piece.round, page: page, gone: { focus.wrappedValue = .list }) { _ in
            if let image = piece.image { Image(uiImage: image).resizable() }
        }
    }

    /// O que o VoiceOver diz do canal em que se está.
    private var spoken: String {
        guard level == .channels, let channel = controller.chosen else { return "" }
        let text = self.text(of: channel)
        return [text.number, text.name, text.programme, text.left].compactMap { $0 }.joined(separator: ", ")
    }

    /// O guia do canal, no sítio que a forma preta lhe abre: só se vê o que já está aberto.
    private func panel(_ channel: Channel) -> some View {
        let place = controller.driver.guidePlace, size = CGSize(width: CGFloat(place.width) * unit, height: CGFloat(place.height) * unit)
        return GuideWindow(controller: controller, place: place, unit: unit) {
            ChannelGuidePanel(channel: channel, now: now, focus: focus, focusValue: { PlayerScreen.Focus.programme($0) }, onPlay: { onPlay(channel) },
                              onCatchup: { onCatchup(channel, $0) }, onBack: onGuideBack, bare: size)
        }
    }

    // MARK: Encher

    private func fit(_ look: Look) {
        controller.fit(size: look.size, unit: unit, pixels: pixels, text: CGFloat(look.text), rtl: look.rtl, accent: look.accent, guide: look.guide, still: look.still, logos: look.logos)
    }

    private func fill() {
        let model = self.model
        controller.textOf = { Self.text(of: $0, model) }
        controller.logoOf = { model.logo(for: $0) }
        controller.set(channels: channels, playing: model.current)
    }

    private func text(of channel: Channel) -> ListChannelText { Self.text(of: channel, model) }

    private static func text(of channel: Channel, _ model: AppModel) -> ListChannelText {
        let prefs = model.prefs, s = model.strings, now = nowMs(), playing = channel.uid == model.current?.uid
        let programme = prefs.epgInList ? Guide.nowNext(model.programmes(for: channel), now: now).now : nil
        var text = ListChannelText(name: channel.name)
        if prefs.showNumbers { text.number = "\(channel.num)" }
        if let programme {
            let minutes = "\(max(0, (programme.endMs - now + 59_999) / 60_000))"
            text.programme = programme.title
            text.left = s.r("minutes_left", minutes)
            text.minutes = s.r("minutes", minutes)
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
            return model.playlists.map { ListRow(id: $0.id, name: $0.name, end: $0.type.label, more: $0.type.label, check: $0.id == model.content?.playlist.id) } +
                [ListRow(id: Self.add, name: s.r("add_playlist"), icon: "plus")]
        }
        return model.groups.map { group in
            let count = model.channels(in: group.id).count, special = group.id == SpecialCategory.favorites || FavoriteLists.listId(of: group.id) != nil
            let lock: ListRow.Lock = !model.isGroupLockable(group.id) ? .none : model.isGroupLocked(group.id) ? .closed : .open
            return ListRow(id: group.id, name: group.name, end: "\(count)", more: s.channelCount(count),
                           icon: special ? "star.fill" : group.id == SpecialCategory.recent ? "clock.arrow.circlepath" : "list.bullet", lock: lock)
        }
    }

    /// A linha "Adicionar lista".
    static let add = "add"

    private func fill(_ rows: [ListRow]) {
        let lists = level == .playlists
        let chosen = rows.firstIndex { lists ? $0.check : $0.id == group } ?? 0
        controller.set(rows: rows, chosen: chosen, buttons: lists ? [] : buttons, heading: lists ? model.strings.r("playlists") : nil,
                       hint: lists ? model.strings.r("playlist_hold_hint") : nil)
    }

    private func turn(_ was: ListDriver.Level?, _ now: ListDriver.Level?) {
        guard let now else { return controller.close() }
        if was == nil { controller.open() }
        fill(rows)
        controller.turn(to: now)
    }
}

/// A ListStage no ecrã do SwiftUI. É sempre a mesma: não se faz outra quando o ecrã se refaz.
private struct StageSurface: UIViewRepresentable {
    let stage: ListStage

    func makeUIView(context: Context) -> UIView {
        let host = StageHost()
        host.isUserInteractionEnabled = false
        host.addSubview(stage)
        return host
    }

    func updateUIView(_ view: UIView, context: Context) {
        if stage.superview !== view { view.addSubview(stage) }
        view.setNeedsLayout()
    }

    private final class StageHost: UIView {
        override func layoutSubviews() {
            super.layoutSubviews()
            for view in subviews where view.frame != bounds { view.frame = bounds }
        }
    }
}

/// O guia de um canal dentro do que a forma preta já abriu.
private struct GuideWindow<Content: View>: View {
    @Environment(\.layoutDirection) private var direction
    let controller: ListController
    /// O sítio do guia todo aberto (medidas do desenho).
    let place: SceneBox
    let unit: CGFloat
    @ViewBuilder let content: Content

    /// Da esquerda do ecrã (em árabe, a lista está do outro lado).
    private func left(_ box: SceneBox) -> CGFloat {
        direction == .rightToLeft ? controller.stage.bounds.width - CGFloat(box.x + box.width) * unit : CGFloat(box.x) * unit
    }

    var body: some View {
        let box = controller.guideBox
        content
            .environment(\.layoutDirection, direction)
            .offset(x: left(place), y: CGFloat(place.y) * unit)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .mask(alignment: .topLeading) {
                if let box {
                    RoundedRectangle(cornerRadius: CGFloat(box.radius) * unit)
                        .frame(width: max(1, CGFloat(box.width) * unit), height: max(1, CGFloat(box.height) * unit))
                        .offset(x: left(box), y: CGFloat(box.y) * unit)
                }
            }
            // (A 0 não recebia o foco.)
            .opacity(max(0.02, controller.guideAlpha))
            // Os sítios contam-se da esquerda.
            .environment(\.layoutDirection, .leftToRight)
    }
}
