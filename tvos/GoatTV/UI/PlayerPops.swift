import GoatCore
import SwiftUI

/*
 * O que os botões da barra completa da TV abrem, tudo com a mesma forma preta (ver Shared/Popups): o "Mais" cresce do botão dele; o áudio, a qualidade e as
 * fontes são a barra a passar a ser as escolhas; e as legendas e a imagem afastam o vídeo para o lado, para se ver logo o que se escolhe.
 */

@MainActor @Observable
final class PlayerPops {
    enum Page { case more, audio, quality, sources, subtitles, picture, lists, add, change }

    /// Como um botão está na barra: o lugar dele, com o nome ou sem ele, e o que tem antes do ícone.
    struct Face {
        var place = 0
        var named = true
        var leading: CGFloat = 0
        var trailing: CGFloat = 0
    }

    let more = GrowMenu(), bar = BarMenu(), room = RoomMenu()
    /// Os números do canal, no canto da imagem (não saem da barra: ver ChannelNumbers).
    let numbers = ChannelNumbers()
    /// As páginas em que se escolhe um canal, no "Mais" que está aberto.
    @ObservationIgnored var pages: ChannelPages?
    /// O que se pediu para abrir: quem sabe onde está o botão abre-o.
    var asked: Page?
    /// O botão de onde saiu o que está aberto: ao fechar, o foco volta a ele.
    private(set) var from = HudButton.more
    @ObservationIgnored private var faces: [HudButton: Face] = [:]

    /// Há um aberto: as teclas são dele, e a barra não se esconde.
    var open: Bool { more.open || bar.open || room.open }

    func placed(_ button: HudButton, _ face: Face) { faces[button] = face }
    func face(_ button: HudButton) -> Face { faces[button] ?? Face() }

    func ask(_ page: Page) {
        switch page {
        case .audio: from = .audio
        case .subtitles: from = .subtitles
        case .lists: from = .favorite
        case .add: from = .addChannel
        case .change: from = .changeChannel
        default: from = .more
        }
        asked = page
    }

    /// O que estiver aberto volta para dentro do botão dele.
    func close() {
        asked = nil
        more.close()
        bar.close()
        room.close()
    }

    /// Sem animação: a barra de onde saíam já não está.
    func shut() {
        asked = nil
        more.shut()
        bar.shut()
        room.shut()
    }
}

/// Os sítios da barra de onde eles saem: os botões, e ela toda (nil).
struct HudPlaces: PreferenceKey {
    static let defaultValue: [HudButton?: Anchor<CGRect>] = [:]
    static func reduce(value: inout [HudButton?: Anchor<CGRect>], nextValue: () -> [HudButton?: Anchor<CGRect>]) { value.merge(nextValue()) { $1 } }
}

/// O "Mais", por cima do ecrã todo.
struct PlayerPopsLayer: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var menus
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    let pops: PlayerPops
    let channel: Channel
    let rows: [HudButton]
    let look: HudLook
    /// O tema "ao lado da imagem": o segundo canal escolhe-se numa página dele, e não aqui.
    let beside: Bool
    /// Onde está cada botão, a contar do ecrã.
    let places: [HudButton?: CGRect]
    let screen: CGSize
    let act: (HudButton) -> Void
    /// O foco volta ao botão de onde saiu o que se fechou.
    let refocus: () -> Void
    /// O lugar do canal extra que se pode mudar, e o que fazer depois de se escolher um.
    let extra: () -> Int?
    let picked: (Int?) -> Void
    @State private var ready = false

    var body: some View {
        let _ = keep()
        ZStack(alignment: .topLeading) {
            Color.clear.accessibilityHidden(true)
            // (Com a barra parada, o que os menus vão dizer já fica escrito uma vez: ao carregar só falta mexerem-se.)
            if ready, !pops.open {
                VStack(spacing: 0) { ForEach(page(nil).items + PopPages.audio(model, model.player, nil).items) { PopRow(item: $0, sizes: Self.sizes, color: .white) } }
                    .fixedSize().frame(width: 1, height: 1, alignment: .topLeading).clipped().opacity(0.01).allowsHitTesting(false).accessibilityHidden(true)
            }
            GrowMenuLayer(menu: pops.more, name: "more") { HudFaceView(icon: "ellipsis", name: model.strings.r("more"), face: pops.face(.more), color: $0) }
        }
        .environment(\.layoutDirection, .leftToRight)
        .task {
            try? await Task.sleep(for: .milliseconds(600))
            if !Task.isCancelled { ready = true }
        }
        .onChange(of: pops.asked) { _, asked in if let asked { show(asked) } }
        .onChange(of: places[.more]) { _, place in if let place { pops.more.moved(place, in: area) } }
    }

    /// Aberto, o que as linhas dizem é o de agora.
    private func keep() { if pops.more.alive { pops.more.page = { self.page($0) } } }

    private var area: CGRect { CGRect(origin: .zero, size: screen).insetBy(dx: 96, dy: PopSizes.remote.edge) }

    private func show(_ page: PlayerPops.Page) {
        switch page {
        case .more:
            guard let button = places[.more] else { break }
            let pages = channels()
            pops.pages = pages
            pops.more.gone = { pages.reset() }
            pops.more.page = { self.page($0) }
            pops.more.show(from: button, in: area, sizes: Self.sizes, rtl: direction == .rightToLeft, still: still)
        case .subtitles, .picture:
            let player = model.player
            pops.room.page = { page == .subtitles ? PopPages.subtitles(model, player) : PopPages.picture(model) }
            pops.room.show(still: still)
        // As listas de favoritos saem da estrela.
        case .lists:
            guard let button = places[.favorite] else { break }
            let model = model, channel = channel, look = look
            menus.open(.button, from: button, round: button.height / 2, page: { _ in ChannelRows.lists(channel, model) }, back: refocus) {
                HudFaceView(icon: look.icon(.favorite), name: look.label(.favorite, model.strings), face: pops.face(.favorite), color: $0)
            }
        // Com vários canais, os botões de juntar e de mudar um estão na barra: as listas, os grupos e os canais crescem deles.
        case .add, .change:
            let key: HudButton = page == .add ? .addChannel : .changeChannel, first = page == .add ? ChannelPages.root : ChannelPages.change
            guard let button = places[key] else { break }
            let pages = channels(), title = look.label(key, model.strings), icon = look.icon(key)
            menus.open(.button, from: button, round: button.height / 2, page: { pages.page($0 ?? first, title: title, icon: icon) ?? PopPage(title: title, items: []) }, back: refocus, gone: {
                pages.reset()
            }) { HudFaceView(icon: icon, name: title, face: pops.face(key), color: $0) }
        // (Esses são da própria barra: ver HudBarMenu.)
        case .audio, .quality, .sources: return
        }
        pops.asked = nil
    }

    private func channels() -> ChannelPages {
        let pages = ChannelPages(model, extra: extra)
        pages.picked = picked
        return pages
    }

    /// Com o texto em grande, as linhas crescem com ele.
    private static var sizes: PopSizes {
        var sizes = PopSizes.remote
        (sizes.text, sizes.value) = (sizes.text * Fonts.scale, sizes.value * Fonts.scale)
        return sizes
    }

    /// As linhas do "Mais": a primeira é a mais perto do botão. Umas têm as escolhas delas, que se abrem na mesma forma.
    private func page(_ at: String?) -> PopPage {
        let s = model.strings, changes = at == ChannelPages.change
        if let page = pops.pages?.page(at, title: s.r(changes ? "change_this_channel" : "second_channel"), icon: changes ? "rectangle.2.swap" : "rectangle.inset.topright.filled") { return page }
        func title(_ row: HudButton) -> PopPage { PopPage(title: look.label(row, s), icon: look.icon(row), items: []) }
        if at == HudButton.pictureFit.rawValue {
            var page = title(.pictureFit)
            let now = model.channelAspect
            page.items = SideActions.aspects.map { value in
                PopItem(id: value, title: SideActions.valueName(SideActions.aspect, value, s), on: value == now, after: .show) { model.setChannelAspect(value) }
            }
            return page
        }
        if at == ChannelRows.lists { return ChannelRows.lists(channel, model) }
        if at == HudButton.sleep.rawValue {
            var page = title(.sleep)
            page.items = PopPages.sleep(model).items
            return page
        }
        var items = rows.map { row -> PopItem in
            let into: String? = switch row {
            case .pictureFit, .sleep: row.rawValue
            case .secondChannel where beside: nil
            case .secondChannel, .addChannel: ChannelPages.root
            case .changeChannel: ChannelPages.change
            case .favorite where model.prefs.favoriteListsOn: ChannelRows.lists
            default: nil
            }
            // Modo TV Pro: as fontes do canal são a barra a passar a ser elas.
            if row == .backup, look.pro { return PopItem(id: row.rawValue.lowercased(), title: look.label(row, s), icon: look.icon(row), after: .then) { pops.ask(.sources) } }
            return PopItem(id: row.rawValue.lowercased(), title: look.label(row, s), icon: look.icon(row), value: look.value(row, s), into: into) { act(row) }
        }
        // A qualidade (só num HLS com mais de uma), e o brilho e as cores.
        var more: [PopItem] = []
        if let quality = model.player.hlsQuality, quality.options.count > 1 {
            more.append(PopItem(id: "quality", title: s.r("hls_quality"), icon: "slider.horizontal.below.rectangle", value: PlayerPopPages.qualityName(quality, s), after: .then) { pops.ask(.quality) })
        }
        if !model.isRadio { more.append(PopItem(id: "picture", title: s.r("picture_section"), icon: "slider.horizontal.3", after: .then) { pops.ask(.picture) }) }
        items.insert(contentsOf: more, at: rows.firstIndex(of: .settings) ?? items.count)
        return PopPage(title: s.r("more"), icon: "ellipsis", items: items)
    }
}

/// O que está nas escolhas em que a barra se transforma.
@MainActor
enum PlayerPopPages {
    static func qualityName(_ quality: HlsQualityControl.Now, _ s: Strings) -> String {
        quality.selected < 0 ? s.r("auto") : quality.options.first { $0.index == quality.selected }?.label ?? ""
    }

    static func bar(_ page: PlayerPops.Page, _ at: String?, _ model: AppModel, _ channel: Channel) -> PopPage {
        let s = model.strings, player = model.player
        switch page {
        case .quality:
            guard let quality = player.hlsQuality else { return PopPage(title: s.r("hls_quality"), icon: nil, items: [], note: s.r("no_tracks")) }
            let auto = PopItem(id: "auto", title: s.r("auto"), on: quality.selected < 0, after: .show) { player.selectHlsQuality(-1) }
            return PopPage(title: s.r("hls_quality"), icon: "slider.horizontal.below.rectangle", items: [auto] + quality.options.map { option in
                PopItem(id: "q\(option.index)", title: option.label, on: option.index == quality.selected, after: .show) { player.selectHlsQuality(option.index) }
            })
        case .sources:
            return PopPage(title: s.r("pro_sources"), icon: "arrow.left.arrow.right.circle", items: model.proSources(channel).map { source in
                PopItem(id: "source\(source.index)", title: [AppModel.qualityLabel(source.quality), source.playlistName].compactMap { $0 }.joined(separator: " · "),
                        value: source.down ? s.r("pro_source_down") : nil, after: .show) { model.tryProSource(source.index) }
            }, note: s.r("none"))
        default: return PopPages.audio(model, player, at)
        }
    }
}

/// Por cima dos botões da barra, com o tamanho dela: as escolhas, enquanto ela é que é o menu.
struct HudBarMenu: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    let pops: PlayerPops
    let channel: Channel
    let places: [HudButton?: Anchor<CGRect>]

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Color.clear.accessibilityHidden(true)
                BarMenuLayer(menu: pops.bar, name: "bar")
            }
            .onChange(of: pops.asked) { _, asked in
                guard let asked, asked == .audio || asked == .quality || asked == .sources else { return }
                pops.asked = nil
                if let place = places[asked == .audio ? .audio : .more] { show(asked, geo[place], geo.size.width) }
            }
        }
    }

    private func show(_ page: PlayerPops.Page, _ button: CGRect, _ width: CGFloat) {
        let face = pops.face(page == .audio ? .audio : .more), model = self.model, channel = self.channel
        let sizes = BarSizes(pill: button.height, icon: 34, symbol: 25, beside: 14, text: 26, inset: 18, chevron: 22, option: 28, check: 30, k: 1.5)
        pops.bar.page = { PlayerPopPages.bar(page, $0, model, channel) }
        pops.bar.show(place: face.place, named: face.named, button: button, inside: face.leading, width: width, sizes: sizes, rtl: direction == .rightToLeft, still: still)
    }
}

/// O que está escrito num botão da barra, todo numa cor.
struct HudFaceView: View {
    let icon: String
    let name: String
    let face: PlayerPops.Face
    let color: Color

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: icon).frame(width: 34)
            Text(name).lineLimit(1).fixedSize()
        }
        .font(.goat(size: 26, weight: .semibold))
        .foregroundStyle(color)
        .padding(.leading, face.leading)
        .frame(maxHeight: .infinity)
    }
}
