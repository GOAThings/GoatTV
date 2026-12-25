import GoatCore
import SwiftUI

/*
 * O que os botões da barra abrem, tudo com a mesma forma preta (ver Shared/Popups): o "Mais" e os grupos crescem do seu botão; o áudio e a qualidade são a
 * barra a passar a ser as escolhas; e as legendas e a imagem afastam-na para o lado, para se ver logo o que se escolhe.
 */

enum HudPage: Hashable { case more, audio, quality, subtitles, picture, groups }

/// Os sítios da barra de onde eles saem.
enum HudSpot: Hashable { case bar, more, audio, groups }

private struct HudPlaces: PreferenceKey {
    static var defaultValue: [HudSpot: Anchor<CGRect>] { [:] }
    static func reduce(value: inout [HudSpot: Anchor<CGRect>], nextValue: () -> [HudSpot: Anchor<CGRect>]) { value.merge(nextValue()) { $1 } }
}

/// Como um botão está na barra: o lugar dele, com o nome ou sem ele, e o espaço de cada lado.
struct HudFace {
    var place = 0
    var named = true
    var edge: CGFloat = 0
    var size = HudSize.page
}

extension View {
    /// Isto é o sítio [spot]; nil: nenhum. (Junta-se aos que estão dentro dele: a barra é um, com os botões dela.)
    func hudSpot(_ spot: HudSpot?) -> some View { transformAnchorPreference(key: HudPlaces.self, value: .bounds) { places, place in if let spot { places[spot] = place } } }

    /// Os popups que saem dos botões da barra, por cima de tudo o que aqui está.
    func hudPops(_ hud: HudModel, _ tiles: Tiles, _ actions: PlayerActions) -> some View {
        overlayPreferenceValue(HudPlaces.self) { places in
            GeometryReader { geo in
                HudPops(hud: hud, tiles: tiles, actions: actions, places: places.mapValues { geo[$0] }, size: geo.size, insets: geo.safeAreaInsets)
            }
        }
    }
}

private struct HudPops: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    let hud: HudModel
    let tiles: Tiles
    let actions: PlayerActions
    let places: [HudSpot: CGRect]
    let size: CGSize
    let insets: EdgeInsets
    @AppStorage("pad_multi_big") private var big = false

    /// Onde podem ficar: a janela toda menos uma margem (e, num iPad, a barra das horas).
    private var area: CGRect {
        let edge = PopSizes.here.edge, top = Desktop.on ? -insets.top : 0
        return CGRect(x: edge - insets.leading, y: top + edge, width: size.width + insets.leading + insets.trailing - 2 * edge, height: size.height - top - 2 * edge)
    }

    private var items: PlayerItems {
        PlayerItems(model: model, tiles: tiles, actions: actions, big: $big, onQuality: { hud.asked = .quality }, onPicture: { hud.asked = .picture })
    }

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.clear.allowsHitTesting(false).accessibilityHidden(true)
            GrowMenuLayer(menu: hud.more) { color in
                let face = hud.faces[.more] ?? HudFace()
                HudBarFace(symbol: "ellipsis", title: model.strings.r("more"), face: face, color: color)
            }
            GrowMenuLayer(menu: hud.groups) { HudGroupName(name: HudGroups(model: model, hud: hud).name, color: $0) }
        }
        .environment(\.layoutDirection, .leftToRight)
        .onChange(of: hud.asked) { _, asked in if let asked { show(asked) } }
        .onChange(of: places[.more]) { _, place in if let place { hud.more.moved(place, in: area) } }
        .onChange(of: places[.groups]) { _, place in if let place { hud.groups.moved(place, in: area) } else { hud.groups.shut() } }
        .onChange(of: size) { [hud.more, hud.groups].forEach { $0.shut() } }
        // (Chegam quase ao cimo da imagem, onde estão os avisos: com um aberto, eles esperam.)
        .onChange(of: hud.more.open || hud.groups.open) { _, open in model.island.lend(open) }
        .onChange(of: model.island.asks) { _, asks in if asks { hud.closePops() } }
        .onDisappear { model.island.lend(false) }
    }

    private func show(_ page: HudPage) {
        let rtl = direction == .rightToLeft
        switch page {
        case .more:
            guard let button = places[.more] else { break }
            let pages = items.pages
            hud.more.page = { items.page($0, pages) }
            hud.more.gone = { pages.reset() }
            hud.more.show(from: button, in: area, span: places[.bar].map { $0.minX...$0.maxX }, rtl: rtl, still: still)
        case .groups:
            guard let button = places[.groups] else { break }
            hud.groups.page = { _ in groups }
            hud.groups.show(.name, from: button, in: area, rtl: rtl, still: still)
        case .subtitles, .picture:
            hud.room.page = { page == .subtitles ? items.subtitlesPage(tiles.player) : items.picturePage }
            hud.room.show(still: still)
        // (Esses são da própria barra: ver HudBarMenu.)
        case .audio, .quality: return
        }
        hud.asked = nil
    }

    /// Os grupos da fila dos canais.
    private var groups: PopPage {
        let groups = HudGroups(model: model, hud: hud), shown = groups.shown, all = groups.all
        return PopPage(title: groups.name, icon: nil, items: all.map { group in
            PopItem(id: group.id, title: group.name, on: group.id == shown, after: .show) { hud.group = group.id }
        }, start: all.firstIndex { $0.id == shown } ?? 0)
    }
}

/// Por cima dos botões da barra, com o tamanho dela: as escolhas do áudio ou da qualidade, enquanto ela é que é o menu.
private struct HudBarMenu: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    let hud: HudModel
    let tiles: Tiles
    let actions: PlayerActions
    let places: [HudSpot: Anchor<CGRect>]
    @AppStorage("pad_multi_big") private var big = false

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Color.clear.allowsHitTesting(false).accessibilityHidden(true)
                BarMenuLayer(menu: hud.bar)
            }
            .onChange(of: hud.asked) { _, asked in
                guard let asked, asked == .audio || asked == .quality else { return }
                hud.asked = nil
                if let place = places[asked == .audio ? .audio : .more] { show(asked, button: geo[place], width: geo.size.width) }
            }
            .onChange(of: geo.size) { hud.bar.shut() }
        }
    }

    /// Abre-se do botão que está em [button], a contar da barra.
    private func show(_ page: HudPage, button: CGRect, width: CGFloat) {
        let face = hud.faces[page == .audio ? .audio : .more] ?? HudFace(), size = face.size
        let sizes = BarSizes(pill: size.button, icon: size.glyph, symbol: size.icon, beside: HudSize.beside, text: size.text, inset: Desktop.on ? 10 : 13, chevron: 14,
                             option: size.roomy + 2, check: 18, k: Desktop.on ? 0.86 : 1)
        let items = PlayerItems(model: model, tiles: tiles, actions: actions, big: $big), player = tiles.player
        hud.bar.page = { at in page == .audio ? items.audioPage(player, at) : items.qualityPage }
        hud.bar.show(place: face.place, named: face.named, button: button, inside: face.edge, width: width, sizes: sizes, rtl: direction == .rightToLeft, still: still)
    }
}

extension View {
    /// A barra que passa ela a ser as escolhas de um dos botões dela.
    func hudBarMenu(_ hud: HudModel, _ tiles: Tiles, _ actions: PlayerActions) -> some View {
        overlayPreferenceValue(HudPlaces.self) { HudBarMenu(hud: hud, tiles: tiles, actions: actions, places: $0) }
    }
}

/// O que está escrito num botão da barra, todo numa cor.
struct HudBarFace: View {
    let symbol: String
    let title: String
    let face: HudFace
    let color: Color

    var body: some View {
        HStack(spacing: HudSize.beside) {
            Image(systemName: symbol).font(.system(size: face.size.icon, weight: .semibold)).frame(width: face.size.glyph)
            if face.named { Text(title).font(.goat(size: face.size.text, weight: .semibold)).lineLimit(1).fixedSize() }
        }
        .foregroundStyle(color)
        .padding(.horizontal, face.edge)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

/// O nome do grupo da fila dos canais, com a seta de abrir.
struct HudGroupName: View {
    let name: String
    let color: Color

    var body: some View {
        HStack(spacing: 6) {
            Text(name).font(.goat(size: 14.5, weight: .semibold)).lineLimit(1).fixedSize()
            Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold))
        }
        .foregroundStyle(color)
    }
}

// MARK: O que está em cada um

extension PlayerItem {
    /// Numa linha de um popup. (Sem ícone é uma de várias escolhas: vê-se o visto a passar para ela.)
    var pop: PopItem {
        PopItem(id: title, title: title, icon: symbol.isEmpty ? nil : symbol, value: value, on: checked, into: into ?? (items.isEmpty ? nil : title),
                after: after ?? (stays ? .stay : symbol.isEmpty ? .show : .close), act: action)
    }
}

extension PlayerItems {
    /// As páginas em que se escolhe um canal, para um "Mais" que se abre.
    var pages: ChannelPages {
        let tiles = tiles
        return ChannelPages(model) { tiles.slot ?? 0 }
    }

    /// O "Mais", ou as escolhas de uma linha dele: a primeira é a mais perto do botão.
    func page(_ at: String?, _ pages: ChannelPages) -> PopPage {
        let change = at == ChannelPages.change, title = s.r(change ? (phone ? "change_second" : "change_this_channel") : tiles.several ? "add_channel" : "second_channel")
        if let page = pages.page(at, title: title, icon: change ? "rectangle.2.swap" : "rectangle.split.2x2") { return page }
        let all = more.joined()
        if let at, let item = all.first(where: { $0.title == at }) { return PopPage(title: item.title, icon: item.symbol, items: item.items.map(\.pop)) }
        return PopPage(title: model.strings.r("more"), icon: "ellipsis", items: all.map(\.pop))
    }

    /// As faixas de som e, numa página delas, o atraso do som.
    func audioPage(_ player: PlayerEngine, _ at: String?) -> PopPage { PopPages.audio(model, player, at) }

    /// Automática (a que está a dar) ou uma fixa, até mudar de canal.
    var qualityPage: PopPage {
        let item = quality
        return PopPage(title: item.title, icon: item.symbol, items: item.items.map(\.pop))
    }

    func subtitlesPage(_ player: PlayerEngine) -> RoomPage { PopPages.subtitles(model, player) }
    var picturePage: RoomPage { PopPages.picture(model) }
}
