import GoatCore
import SwiftUI
#if os(macOS)
import AppKit
#else
import UIKit
#endif
#if os(iOS)
import UIKit.UIGestureRecognizerSubclass
#endif

/*
 * O que sai de uma linha (um canal, um programa, uma gravação): mantendo o dedo nela, com o botão direito do rato ou mantendo OK no comando, cresce dela uma
 * forma preta com o que se pode fazer, e volta para lá. Num ecrã há um só menu para todas as linhas. (A forma e o que se mexe são os do "Mais": ver GrowMenu.)
 */
@MainActor @Observable
final class RowMenu {
    let menu = GrowMenu()
    /// O que se pediu para abrir: quem sabe onde fica o canto do ecrã abre-o (ver RowMenuLayer).
    fileprivate var asked: Asked?
    /// O que está escrito na linha, numa cor: fica no cimo da forma (ou no pé, se ela crescer para cima).
    @ObservationIgnored fileprivate var face: (Color) -> AnyView = { _ in AnyView(EmptyView()) }
    /// Fechou-se (ainda a recolher-se): na TV, o foco volta para de onde ele saiu.
    @ObservationIgnored fileprivate var back: () -> Void = {}
    @ObservationIgnored private var last = 0
    /// O que se abriu por último saiu do sítio da ilha.
    @ObservationIgnored fileprivate var fromIsland = false

    fileprivate struct Asked: Equatable {
        let id: Int
        let kind: GrowMenu.Kind
        /// nil: não há de onde sair, e sai do sítio da ilha.
        let box: CGRect?
        let round: CGFloat
    }

    /// Sai de [box], a contar do canto do ecrã, com os cantos que lá tem. [back]: fechou-se (na TV, para o foco voltar); [gone]: já se recolheu.
    func open<Face: View>(_ kind: GrowMenu.Kind = .row, from box: CGRect, round: CGFloat, page: @escaping (String?) -> PopPage, back: @escaping () -> Void = {},
                          gone: @escaping () -> Void = {}, @ViewBuilder face: @escaping (Color) -> Face) {
        guard box.width > 1 else { return }
        ask(kind, box, round, page, back, gone) { AnyView(face($0)) }
    }

    /// O mesmo com uma tecla, sem nada à vista de onde sair: sai do sítio da ilha, com o ícone no cimo.
    func open(icon: String, page: @escaping (String?) -> PopPage, back: @escaping () -> Void = {}) {
        ask(.row, nil, 0, page, back, {}) { color in
            AnyView(Image(systemName: icon).font(.system(size: PopSizes.here.symbol, weight: .semibold)).foregroundStyle(color).frame(maxWidth: .infinity))
        }
    }

    private func ask(_ kind: GrowMenu.Kind, _ box: CGRect?, _ round: CGFloat, _ page: @escaping (String?) -> PopPage, _ back: @escaping () -> Void, _ gone: @escaping () -> Void,
                     _ face: @escaping (Color) -> AnyView) {
        guard !menu.open else { return }
        // (O de outra linha, ainda a recolher-se, sai da frente.)
        menu.shut()
        (menu.page, menu.gone, self.back, self.face) = (page, gone, back, face)
        last += 1
        fromIsland = box == nil
        asked = Asked(id: last, kind: kind, box: box, round: round)
    }

    /// A estrela de um canal: sem listas de favoritos muda-se já; com elas, saem dela.
    func star(_ channel: Channel, _ model: AppModel, from spot: RowSpot) {
        guard model.prefs.favoriteListsOn else { return model.toggleFavorite(channel) }
        open(.icon, from: spot.box(), round: spot.round, page: { _ in ChannelRows.lists(channel, model) }) { color in
            Image(systemName: "star.fill").font(.system(size: PopSizes.here.symbol, weight: .semibold)).foregroundStyle(color).frame(maxWidth: .infinity)
        }
    }

    /// Respondeu-se a uma pergunta que uma escolha do menu trouxe: o foco volta à linha dele.
    func refocus() { back() }

    /// Carregou-se na linha. (Largar o dedo que abriu o menu dela não é carregar nela.)
    func tap(_ act: () -> Void) { if !menu.alive, asked == nil { act() } }
}

/// O menu das linhas, por cima de tudo o que há no ecrã.
struct RowMenuLayer: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    let rows: RowMenu
    /// O das linhas do ecrã, e não o de uma folha: é este que responde a uma tecla (ver AppModel.favoritePicker).
    var main = true
    private let sizes = PopSizes.here

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                Color.clear.allowsHitTesting(false).accessibilityHidden(true)
                GrowMenuLayer(menu: rows.menu, name: "row") { rows.face($0) }
            }
            .onChange(of: rows.asked) { _, asked in
                guard let asked else { return }
                rows.asked = nil
                let corner = geo.frame(in: .global).origin, room = area(geo), dot = sizes.pill, middle = model.island.middle.map { $0 - corner.x } ?? geo.size.width / 2
                let box = asked.box.map { $0.offsetBy(dx: -corner.x, dy: -corner.y) } ?? CGRect(x: middle - dot / 2, y: room.minY, width: dot, height: dot)
                rows.menu.show(asked.kind, from: box, round: asked.box == nil ? dot / 2 : asked.round, in: room, sizes: sizes, rtl: direction == .rightToLeft, still: still)
            }
            .onChange(of: rows.menu.open) { _, open in
                if !open { rows.back() }
                // (Com ele aberto os avisos esperam: na TV só quando sai do sítio da ilha; nos outros ele chega quase sempre ao cimo.)
                #if os(tvOS)
                if !open || rows.fromIsland { model.island.lend(open) }
                #else
                if main { model.island.lend(open) }
                #endif
            }
            // Uma pergunta não espera: é o menu que se recolhe.
            .onChange(of: model.island.asks) { _, asks in if asks { rows.menu.close() } }
            // As listas de favoritos, pedidas com uma tecla.
            .onChange(of: main ? model.favoritePicker?.key : nil) {
                guard main, let channel = model.favoritePicker else { return }
                let app = model
                app.favoritePicker = nil
                rows.open(icon: "star.fill", page: { _ in ChannelRows.lists(channel, app) })
            }
            .onChange(of: geo.size) { rows.menu.shut() }
        }
        .ignoresSafeArea()
    }

    /// Onde as formas podem ficar.
    private func area(_ geo: GeometryProxy) -> CGRect {
        let edges = geo.safeAreaInsets, side = max(sizes.edge, edges.leading, edges.trailing), top = max(sizes.edge, edges.top)
        return CGRect(x: side, y: top, width: geo.size.width - 2 * side, height: geo.size.height - top - max(sizes.edge, edges.bottom))
    }
}

// MARK: A linha

/// O que de uma linha fica no cimo do menu dela, e se o dedo está parado nela.
@MainActor @Observable
final class RowSpot {
    fileprivate(set) var held = false
    @ObservationIgnored fileprivate(set) var box: () -> CGRect = { .zero }
    @ObservationIgnored fileprivate(set) var round: CGFloat = 0

    /// Quanto tempo se mantém o dedo (ou OK) até o menu se abrir.
    static let time = 0.45

    fileprivate func mark(_ round: CGFloat, _ box: @escaping () -> CGRect) { (self.round, self.box) = (round, box) }
}

extension View {
    /// É daqui que o menu da linha sai, com estes cantos.
    func rowSpot(_ spot: RowSpot, round: CGFloat) -> some View {
        background {
            GeometryReader { geo in
                // (O sítio só se pergunta ao abrir: a deslizar não se refaz nada.)
                let _ = spot.mark(round) { geo.frame(in: .global) }
                Color.clear
            }
            .accessibilityHidden(true)
        }
    }

    /// Mantendo o dedo nesta linha, com o botão direito do rato ou mantendo OK, abre-se o menu dela. [name]: como se chama a quem ouve o ecrã.
    func holds(_ spot: RowSpot, _ name: String, open: @escaping () -> Void) -> some View { modifier(RowHold(spot: spot, name: name, open: open)) }

    /// Enquanto se mantém o dedo na linha, corre um traço à volta disto (o logótipo do canal); chegado ao fim, abre-se o menu.
    func holdRing(_ spot: RowSpot, round: CGFloat, color: Color) -> some View { modifier(HoldRing(spot: spot, round: round, color: color)) }

    /// O menu desta linha, que sai dela toda. [when]: há alguma coisa que se possa fazer. (Quem está dentro dela sabe do dedo parado por @Environment(RowSpot.self).)
    func rowMenu<Face: View>(round: CGFloat, when: Bool = true, page: @escaping (String?) -> PopPage, back: @escaping () -> Void = {},
                             @ViewBuilder face: @escaping (Color) -> Face) -> some View {
        modifier(WholeRow(round: round, when: when, page: page, back: back, face: face))
    }
}

private struct WholeRow<Face: View>: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let round: CGFloat
    let when: Bool
    let page: (String?) -> PopPage
    let back: () -> Void
    @ViewBuilder let face: (Color) -> Face
    @State private var spot = RowSpot()

    func body(content: Content) -> some View {
        content.environment(spot).rowSpot(spot, round: round).holds(spot, model.strings.r("more")) {
            if when { rows.open(from: spot.box(), round: round, page: page, back: back, face: face) }
        }
    }
}

private struct RowHold: ViewModifier {
    let spot: RowSpot
    let name: String
    let open: () -> Void
    #if os(tvOS)
    @GestureState private var down = false
    #endif

    func body(content: Content) -> some View {
        #if os(macOS)
        content.overlay { RightClick(act: open).accessibilityHidden(true) }.accessibilityAction(named: name, open)
        #elseif os(iOS)
        content
            .gesture(RestingFinger(held: { spot.held = $0 }, open: open))
            .background { SecondClick(act: open).accessibilityHidden(true) }
            .accessibilityAction(named: name, open)
        #else
        content
            .simultaneousGesture(LongPressGesture(minimumDuration: RowSpot.time).updating($down) { now, down, _ in down = now }.onEnded { _ in open() })
            .onChange(of: down) { _, down in spot.held = down }
            .accessibilityAction(named: name, open)
        #endif
    }
}

#if os(iOS)
/// O dedo parado numa linha. (É do UIKit: com o LongPressGesture do SwiftUI, no iOS 26, a lista não andava quando o dedo começava numa linha.)
private struct RestingFinger: UIGestureRecognizerRepresentable {
    /// Está lá parado, a caminho de abrir o menu.
    let held: (Bool) -> Void
    let open: () -> Void

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Others { Others() }

    func makeUIGestureRecognizer(context: Context) -> Press {
        let press = Press()
        press.minimumPressDuration = RowSpot.time
        press.delegate = context.coordinator
        press.held = held
        return press
    }

    func updateUIGestureRecognizer(_ press: Press, context: Context) { press.held = held }
    func handleUIGestureRecognizerAction(_ press: Press, context: Context) { if press.state == .began { open() } }

    final class Press: UILongPressGestureRecognizer {
        var held: (Bool) -> Void = { _ in }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
            super.touchesBegan(touches, with: event)
            held(true)
        }

        override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
            super.touchesMoved(touches, with: event)
            if state == .failed { held(false) }
        }

        override func reset() {
            super.reset()
            held(false)
        }
    }

    /// O toque da linha vai com ele; a lista a andar é uma coisa ou outra.
    final class Others: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizer(_ press: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { !(other is UIPanGestureRecognizer) }
    }
}
#endif

private struct HoldRing: ViewModifier {
    let spot: RowSpot
    let round: CGFloat
    let color: Color
    @State private var run: CGFloat = 0
    @State private var seen = 0.0

    #if os(tvOS)
    private static let thick: CGFloat = 5, out: CGFloat = 4
    #else
    private static let thick: CGFloat = 2.6, out: CGFloat = 2
    #endif

    func body(content: Content) -> some View {
        #if os(macOS)
        // (Com o rato não se espera.)
        content
        #else
        content
            .overlay {
                RoundedRectangle(cornerRadius: round + Self.out, style: .continuous)
                    .trim(from: 0, to: run).stroke(color, style: StrokeStyle(lineWidth: Self.thick, lineCap: .round))
                    .padding(-Self.out).opacity(seen).allowsHitTesting(false).accessibilityHidden(true)
            }
            .task(id: spot.held) {
                guard spot.held else {
                    if seen > 0 { withAnimation(.easeOut(duration: 0.18)) { seen = 0 } }
                    return
                }
                run = 0
                // (Um toque não chega a mostrá-lo.)
                try? await Task.sleep(for: .milliseconds(110))
                guard !Task.isCancelled else { return }
                seen = 1
                withAnimation(.linear(duration: RowSpot.time - 0.11)) { run = 1 }
            }
        #endif
    }
}

/// O traço à volta do logótipo de uma linha com rowMenu (de quem ela é sabe-se pelo ambiente; fora de uma, não faz nada).
struct RowRing: ViewModifier {
    @Environment(RowSpot.self) private var spot: RowSpot?
    let round: CGFloat
    let color: Color

    func body(content: Content) -> some View {
        if let spot { content.holdRing(spot, round: round, color: color) } else { content }
    }
}

#if os(macOS)
/// O botão direito do rato, ou um clique com Control. Os outros são de quem está por baixo.
private struct RightClick: NSViewRepresentable {
    let act: () -> Void

    func makeNSView(context: Context) -> Catcher { Catcher() }
    func updateNSView(_ view: Catcher, context: Context) { view.act = act }

    final class Catcher: NSView {
        var act: () -> Void = {}

        override func hitTest(_ point: NSPoint) -> NSView? {
            guard let event = NSApp.currentEvent, event.type == .rightMouseDown || event.type == .leftMouseDown && event.modifierFlags.contains(.control) else { return nil }
            return super.hitTest(point)
        }

        override func rightMouseDown(with event: NSEvent) { act() }
        override func mouseDown(with event: NSEvent) { act() }
    }
}
#elseif os(iOS)
/// O botão direito de um rato ligado ao iPad.
private struct SecondClick: UIViewRepresentable {
    let act: () -> Void

    func makeUIView(context: Context) -> Catcher { Catcher() }
    func updateUIView(_ view: Catcher, context: Context) { view.act = act }

    final class Catcher: UIView, UIGestureRecognizerDelegate {
        var act: () -> Void = {}
        private var click: UITapGestureRecognizer?

        // (A linha não recebe os toques daqui: quem os vê é a janela.)
        override func didMoveToWindow() {
            super.didMoveToWindow()
            if let click { click.view?.removeGestureRecognizer(click) }
            click = nil
            guard let window else { return }
            let click = UITapGestureRecognizer(target: self, action: #selector(clicked))
            click.buttonMaskRequired = .secondary
            click.allowedTouchTypes = [NSNumber(value: UITouch.TouchType.indirectPointer.rawValue)]
            click.delegate = self
            window.addGestureRecognizer(click)
            self.click = click
        }

        /// Em cima desta linha, e com ela à vista (uma folha por cima dela não conta).
        override func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
            guard let window, bounds.contains(recognizer.location(in: self)), let hit = window.hitTest(recognizer.location(in: window), with: nil) else { return false }
            return isDescendant(of: hit) || hit.superview.map { isDescendant(of: $0) } ?? false
        }

        @objc private func clicked() { act() }
    }
}
#endif

// MARK: O que se faz a um canal

@MainActor
enum ChannelRows {
    /// A página das listas de favoritos, dentro de outro menu.
    static let lists = "lists"

    /// O menu de um canal, igual em todas as listas e cartões: vê-lo, juntá-lo aos que estão a dar, os favoritos, gravar o programa, o guia dele e o PIN.
    /// [watch], [guide]: nil, onde isso já é uma tecla. [added]: juntou-se um canal.
    static func page(_ at: String?, _ channel: Channel, _ group: String, _ model: AppModel, watch: (() -> Void)? = nil, guide: (() -> Void)? = nil, added: @escaping () -> Void = {}) -> PopPage {
        if at == lists { return lists(channel, model) }
        let s = model.strings
        var items: [PopItem] = []
        if let watch { items.append(PopItem(id: "watch", title: s.r("watch"), icon: "play.fill", act: watch)) }
        if canAdd(channel, model) { items.append(PopItem(id: "add", title: s.r("add_channel"), icon: "rectangle.split.2x2") { add(channel, group, model); added() }) }
        items.append(favorite(channel, model))
        if let entry = Guide.nowNext(model.programmes(for: channel), now: nowMs()).now {
            let marked = recording(channel, entry, model)
            items.append(PopItem(id: "record", title: s.r(marked ? "cancel_recording" : "record"), icon: marked ? "stop.circle" : "record.circle") { record(channel, entry, model) })
        }
        if let guide { items.append(PopItem(id: "guide", title: s.r("tv_guide"), icon: "calendar", after: .then, act: guide)) }
        // Com um PIN definido: o canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
        if model.prefs.pinHash != nil {
            let locked = model.isChannelLockedSetting(channel)
            items.append(PopItem(id: "lock", title: s.r("lock_channel"), icon: locked ? "lock.fill" : "lock", on: locked, after: locked ? .then : .show) {
                if locked { model.askToRemoveLock(channel) } else { model.toggleChannelLock(channel) }
            })
        }
        return PopPage(title: channel.name, items: items)
    }

    /// Juntá-lo aos que estão a dar (até quatro).
    static func canAdd(_ channel: Channel, _ model: AppModel) -> Bool {
        guard let playlist = model.content?.playlist, model.player.state != .idle, model.extras.count < AppModel.maxExtras else { return false }
        return model.current?.key != channel.key && model.secondAllowed(playlist)
    }

    static func add(_ channel: Channel, _ group: String, _ model: AppModel) {
        if let content = model.content { model.openExtra(content, channel, groupId: group) }
    }

    static func recording(_ channel: Channel, _ entry: EpgEntry, _ model: AppModel) -> Bool { model.recordMark(channel, entry) != .unmarked }

    /// Grava o programa que está a dar (noutro canal fica marcado), ou deixa de o gravar.
    static func record(_ channel: Channel, _ entry: EpgEntry, _ model: AppModel) {
        if recording(channel, entry, model) { model.cancelRecordMark(channel, entry) } else { model.recordProgramme(channel, entry) }
    }

    /// Gravar um programa, gravar a série, ou deixar de o gravar. (Um que já deu grava-se do servidor, e não tem série.)
    static func programme(_ channel: Channel, _ entry: EpgEntry, _ model: AppModel) -> PopPage {
        let s = model.strings
        let one = PopItem(id: "record", title: s.r("record"), icon: "record.circle") { model.recordProgramme(channel, entry) }
        let series = PopItem(id: "series", title: s.r("record_series"), icon: "repeat") { model.recordSeries(channel, entry) }
        let aired = entry.endMs <= nowMs(), mark = model.recordMark(channel, entry)
        let items: [PopItem] = switch mark {
        case .unmarked where aired: [one]
        case .one where aired: [PopItem(id: "stop", title: s.r("cancel_recording"), icon: "stop.circle") { model.cancelRecordMark(channel, entry) }]
        case .unmarked: [one, series]
        case .one: [series, PopItem(id: "stop", title: s.r("cancel_recording"), icon: "stop.circle") { model.cancelRecordMark(channel, entry) }]
        case .series: [PopItem(id: "stop", title: s.r("cancel_series"), icon: "stop.circle") { model.cancelRecordMark(channel, entry) }]
        }
        return PopPage(title: entry.title, items: items)
    }

    /// Uma lista de canais: voltar a buscar os canais e, na que está aberta, o guia. (Nas outras, escolhê-las já o traz.)
    static func playlist(_ playlist: Playlist, _ model: AppModel, before: @escaping () -> Void = {}) -> PopPage {
        let s = model.strings, open = playlist.id == model.content?.playlist.id
        var items = [PopItem(id: "reload", title: s.r("reload_channels"), icon: "arrow.clockwise", after: .then) {
            before()
            if open { model.reloadPlaylist() } else { model.switchPlaylist(playlist) }
        }]
        if open {
            items.append(PopItem(id: "epg", title: s.r("refresh_epg"), icon: "calendar", after: .then) {
                before()
                model.refreshEpg()
            })
        }
        return PopPage(title: playlist.name, items: items)
    }

    /// Em que listas de favoritos está o canal: cada toque põe-no numa ou tira-o dela, sem fechar.
    static func lists(_ channel: Channel, _ model: AppModel) -> PopPage {
        let s = model.strings, lists = model.favoriteLists
        var items = [PopItem(id: "main", title: s.r("favorites"), on: model.isFavorite(channel), after: .stay) { model.toggleMainFavorite(channel, quiet: true) }]
        items += lists.map { list in
            PopItem(id: list.id, title: list.name, on: list.keys.contains(channel.key), after: .stay) { model.toggleInFavoriteList(channel, list.id, quiet: true) }
        }
        if lists.count < FavoriteLists.maxLists { items.append(PopItem(id: "new", title: s.r("favorite_list_new"), icon: "plus", after: .stay) { model.addFavoriteList(with: channel, quiet: true) }) }
        return PopPage(title: s.r("favorite_lists"), icon: "star", items: items)
    }

    /// A linha dos favoritos: sem listas muda-os já; com elas, abre-as.
    static func favorite(_ channel: Channel, _ model: AppModel) -> PopItem {
        let on = model.isFavorite(channel), lists = model.prefs.favoriteListsOn
        return PopItem(id: "favorite", title: model.strings.r(on && !lists ? "remove_favorite" : "add_favorite"), icon: on ? "star.fill" : "star", into: lists ? Self.lists : nil) {
            model.toggleFavorite(channel)
        }
    }
}

#if os(tvOS)
/// O que está por baixo do menu de uma linha: enquanto ele está aberto nada disto pode ficar com o foco, senão as setas andavam nos dois.
struct UnderMenu: ViewModifier {
    let rows: RowMenu

    func body(content: Content) -> some View { content.disabled(rows.menu.open) }
}

/// A placa branca de onde o menu saiu.
struct WhiteUnderMenu: ViewModifier {
    let rows: RowMenu

    func body(content: Content) -> some View { content.opacity(rows.menu.alive ? 0 : 1) }
}
#endif
