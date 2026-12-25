import GoatCore
import SwiftUI

/*
 * O menu do iPhone (desenho 95): uma barra de vidro a flutuar por cima da página, que encolhe para um botão redondo a ler para baixo, com o leitor pequeno por
 * cima dela ou ao lado do botão. Os sítios, os movimentos e o que o dedo quer dizer são os partilhados com o Android (PhoneMenu); aqui só se desenha. Enquanto
 * alguma coisa se mexe só mudam sítios, tamanhos e opacidades: quem lê a hora são os modificadores do fim.
 */
@MainActor @Observable
final class MenuMotion {
    let clock = PopClock()
    /// Só o botão, ou vai para lá.
    private(set) var small = false
    /// O separador com a cor de destaque: o que está debaixo da cápsula. E se ela é (ou ainda é) uma lente.
    private(set) var lit = 0
    private(set) var lensed = false
    /// Quantas vezes a lente chegou a um separador: cada uma sente-se.
    private(set) var ticks = 0
    @ObservationIgnored private let menu = PhoneMenu(count: PhoneTab.row.count)
    @ObservationIgnored private var last: (at: Double, frame: PhoneMenu.Frame)?
    @ObservationIgnored private var down = false

    init() {
        clock.tick = { [weak self] now in
            guard let self else { return false }
            if self.menu.linger(now) { self.ticks += 1 }
            self.last = nil
            self.look(self.menu.frame(now))
            return !self.menu.rests(now)
        }
    }

    /// O que muda poucas vezes diz-se à parte, para o resto não se refazer em cada frame.
    private func look(_ frame: PhoneMenu.Frame) {
        if lit != frame.lit { lit = frame.lit }
        let lens = menu.holding || frame.held > 0.01
        if lensed != lens { lensed = lens }
        if small != menu.small { small = menu.small }
    }

    /// (Perguntam-no muitos em cada frame: faz-se uma vez.)
    var frame: PhoneMenu.Frame {
        let now = clock.now
        if let last, last.at == now { return last.frame }
        let frame = menu.frame(now)
        last = (now, frame)
        return frame
    }

    /// Onde: numa página com esta largura, com o fim da barra em [bottom]. [still]: com as animações reduzidas.
    func place(_ place: MenuPlace) {
        menu.place(width: place.width, bottom: place.bottom, rtl: place.rtl)
        menu.still = place.still
        moved()
        #if DEBUG
        hold()
        #endif
    }

    /// A página andou. (A meio de um deslizar só se faz a conta: nada se redesenha se a barra não muda.)
    func scrolled(_ top: CGFloat, room: CGFloat) {
        if menu.scrolled(top, room: room, now: clock.peek()) { moved() }
    }

    /// (Para quem ouve o ecrã: o botão redondo só a abre.)
    func open() {
        menu.go(menu.page, now: clock.start())
        moved()
        #if DEBUG
        trace("open()")
        #endif
    }

    /// Outro separador, ou outra página dele.
    func go(_ tab: PhoneTab, jump: Bool = false) {
        guard let i = PhoneTab.row.firstIndex(of: tab) else { return }
        menu.go(i, now: clock.start(), jump: jump)
        moved()
        #if DEBUG
        trace("go(\(tab))")
        #endif
    }

    func touched(_ at: CGPoint) {
        let now = clock.start()
        if !down {
            down = true
            menu.press(at, now: now)
        } else if menu.drag(at, now: now) {
            ticks += 1
        }
        moved()
    }

    /// O dedo saiu: o separador que ele escolheu.
    func released(_ at: CGPoint) -> PhoneTab? {
        touched(at)
        down = false
        let to = menu.release(clock.start())
        moved()
        return to.map { PhoneTab.row[$0] }
    }

    /// O sistema ficou com o dedo.
    func cancelled() {
        guard down else { return }
        down = false
        menu.cancel(clock.start())
        moved()
    }

    private func moved() {
        last = nil
        look(menu.frame(clock.start()))
    }

    #if DEBUG
    /// ("-MenuTrace /tmp/x": o que a página anda e o que a barra faz com isso, para um teste o ler.)
    func trace(_ words: String) {
        guard let path = UserDefaults.standard.string(forKey: "MenuTrace") else { return }
        if !FileManager.default.fileExists(atPath: path) { FileManager.default.createFile(atPath: path, contents: nil) }
        guard let file = FileHandle(forWritingAtPath: path) else { return }
        file.seekToEndOfFile()
        file.write(Data("\(small ? "small" : "whole") \(words)\n".utf8))
        try? file.close()
    }

    @ObservationIgnored private var asked = false

    /// ("-MenuHold 1.5": uns segundos depois de abrir, a lente fica entre esses dois separadores, para uma imagem.)
    private func hold() {
        guard !asked, let at = UserDefaults.standard.string(forKey: "MenuHold").flatMap(Double.init) else { return }
        asked = true
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(6))
            let tabs = frame.tabs, i = Int(at), y = frame.bar.midY
            touched(CGPoint(x: tabs[0].midX, y: y))
            touched(CGPoint(x: tabs[i].midX + (tabs[min(i + 1, tabs.count - 1)].midX - tabs[i].midX) * (at - Double(i)), y: y))
        }
    }
    #endif
}

struct MenuPlace: Equatable {
    let width: CGFloat
    let bottom: CGFloat
    let rtl: Bool
    let still: Bool
}

extension PhoneTab {
    /// Os do menu do iPhone, do lado por onde se começa a ler.
    static let row: [PhoneTab] = [.tv, .guide, .favorites, .search, .menu]

    var symbol: String {
        switch self {
        case .tv: "tv"
        case .guide: "calendar"
        case .favorites: "star"
        case .search: "magnifyingglass"
        case .menu: "gearshape"
        case .recordings: "record.circle"
        }
    }

    /// (Estes não têm outro desenho, cheio.)
    var filled: String { self == .guide || self == .search ? symbol : symbol + ".fill" }

    @MainActor func name(_ s: Strings) -> String {
        switch self {
        case .tv: "TV"
        case .guide: s.t("Guide", "Guia")
        case .favorites: s.r("favorites")
        case .search: s.r("search")
        case .menu: s.r("settings")
        case .recordings: s.r("recordings")
        }
    }
}

// MARK: A barra

/// O vidro da barra e do leitor pequeno, os separadores, e o que está escrito no leitor. (A imagem do canal pousa nele: ver PhonePull.) Ocupa a página toda, até
/// ao fim do ecrã ([height]).
struct PhoneMenuBar: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    let menu: MenuMotion
    let pull: PhonePull
    let width: CGFloat
    let height: CGFloat
    /// Há um canal a dar: o leitor pequeno está lá (ou à espera dele). [open]: o canal está em grande.
    let playing: Bool
    let open: Bool
    let tab: PhoneTab
    let choose: (PhoneTab) -> Void
    let player: MenuPlayer.Actions
    @ScaledMetric(relativeTo: .caption2) private var letters: CGFloat = 11
    @Environment(\.accessibilityReduceTransparency) private var opaque

    var body: some View {
        let plain = MenuRim.plain || opaque
        ZStack(alignment: .topLeading) {
            Color.clear.accessibilityHidden(true)
            MenuGlassGroup {
                ZStack(alignment: .topLeading) {
                    Color.clear.allowsHitTesting(false)
                    MenuTouch(menu: menu, choose: choose)
                    if playing { MenuGlass { menu.frame.playerRound }.modifier(PlayerPlaced(menu: menu, pull: pull)).allowsHitTesting(false) }
                }
            }
            .accessibilityHidden(true)
            // (Mais escura do que o vidro, como na barra do sistema; onde ele não há, mais clara do que o escuro.)
            Capsule().fill(plain ? Color.white.opacity(0.13) : Color.black.opacity(0.5)).modifier(LensLight(menu: menu, on: false)).modifier(LensPlaced(menu: menu))
                .allowsHitTesting(false).accessibilityHidden(true)
            if menu.lensed { MenuLens().modifier(LensLight(menu: menu, on: true)).modifier(LensPlaced(menu: menu)).allowsHitTesting(false).accessibilityHidden(true) }
            tabs
            if playing {
                MenuPlayer(menu: menu, pull: pull, open: open, actions: player).environment(\.layoutDirection, direction).modifier(PlayerPlaced(menu: menu, pull: pull))
            }
        }
        .frame(maxWidth: .infinity, alignment: .topLeading).frame(height: height, alignment: .topLeading)
        // (Os sítios contam-se da esquerda, em todas as línguas; e é sempre escuro.)
        .environment(\.layoutDirection, .leftToRight)
        .environment(\.colorScheme, .dark)
        .environment(\.plainMenu, plain)
        .coordinateSpace(.named(Self.space))
        .sensoryFeedback(.selection, trigger: menu.ticks)
    }

    fileprivate static let space = "phone menu"

    /// Os separadores, numa faixa no fim do ecrã com lugar para a lente. (Só essa: do tamanho da página, tapava-a a quem a ouve.)
    private var tabs: some View {
        let s = model.strings, top = height - Self.strip, all = Array(PhoneTab.row.enumerated()), size = nameSize
        return ZStack(alignment: .topLeading) {
            ZStack(alignment: .topLeading) {
                Color.clear

                ForEach(all, id: \.element) { i, t in
                    // Há versão nova: as Definições dizem onde a ir buscar.
                    MenuTabFace(menu: menu, index: i, tab: t, name: t.name(s), size: size, dot: t == .menu && model.updateVersion != nil, accent: Theme.accentStart(model.prefs.accent))
                        .modifier(TabPlaced(menu: menu, index: i, top: top))
                }
            }
            .modifier(MenuBent(menu: menu, top: top))
            .accessibilityHidden(true)
            // Para quem ouve o ecrã, à parte: com a barra encolhida só lá está o botão redondo, que a abre.
            ForEach(all.filter { !menu.small || $0.element == tab }, id: \.element) { i, t in
                Color.clear.modifier(TabPlaced(menu: menu, index: i, top: top, seen: true))
                    .accessibilityElement()
                    .accessibilityLabel(t.name(s))
                    .accessibilityIdentifier("menu:" + t.rawValue)
                    .accessibilityAddTraits(t == tab ? [.isButton, .isSelected] : .isButton)
                    .accessibilityAction { if menu.small { menu.open() } else { choose(t) } }
            }
        }
        .frame(height: Self.strip)
        .allowsHitTesting(false)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("menu:bar")
        .accessibilityAddTraits(.isTabBar)
        .offset(y: top)
    }

    /// Com letras grandes no sistema as dos nomes também crescem, até um quarto a mais; e são todas do mesmo tamanho, o do nome mais comprido que caiba.
    private var nameSize: CGFloat {
        let size = min(letters, 11 * 1.25), room = (width - 2 * (PhoneMenu.side + PhoneMenu.inset)) / CGFloat(PhoneTab.row.count) - 6
        let longest = PhoneTab.row.map { GoatFont.width($0.name(model.strings), size: size, weight: .semibold) }.max() ?? 1
        return size * min(1, max(0.3, room / max(1, longest)))
    }

    private static let strip = PhoneMenu.room(player: false) + 12
}

/// A barra, que responde ao dedo: um toque, ou parado e a andar com a lente. (O vidro do sistema também o sente, e acende-se por baixo dele.)
private struct MenuTouch: View {
    let menu: MenuMotion
    let choose: (PhoneTab) -> Void
    @GestureState private var down = false

    var body: some View {
        // (O botão redondo é mais escuro: o ícone dele, com a cor de destaque, tem de se ver em cima de qualquer logótipo.)
        MenuGlass(alive: true, dark: { 0.38 * min(1, max(0, menu.frame.shrunk)) }) { menu.frame.bar.height / 2 }
            .contentShape(Capsule())
            .gesture(DragGesture(minimumDistance: 0, coordinateSpace: .named(PhoneMenuBar.space))
                .updating($down) { _, down, _ in down = true }
                .onChanged { menu.touched($0.location) }
                .onEnded { if let tab = menu.released($0.location) { choose(tab) } })
            .onChange(of: down) { _, down in if !down { menu.cancelled() } }
            .modifier(BarPlaced(menu: menu))
    }
}

private struct MenuTabFace: View {
    let menu: MenuMotion
    let index: Int
    let tab: PhoneTab
    let name: String
    let size: CGFloat
    let dot: Bool
    let accent: Color

    var body: some View {
        let on = menu.lit == index
        VStack(spacing: 2) {
            Image(systemName: on ? tab.filled : tab.symbol).font(.system(size: 20, weight: .medium)).frame(width: 30, height: 24)
                .overlay(alignment: .topTrailing) { if dot { Circle().fill(accent).frame(width: 8, height: 8).offset(x: 1, y: -1) } }
                .modifier(IconDown(menu: menu))
            Text(name).font(.goat(size: size, weight: .semibold)).lineLimit(1).fixedSize().frame(height: 17)
                .modifier(WordSeen(menu: menu))
        }
        .foregroundStyle(on ? accent : Color(red: 0.949, green: 0.957, blue: 0.973))
    }
}

/// Com o dedo parado na cápsula do separador ela é um vidro que cresce e vai com ele. (Os ícones são desenhados por cima e dobrados por nós, ver MenuBent: por
/// baixo, o vidro do sistema desfazia-os.)
private struct MenuLens: View {
    @Environment(\.plainMenu) private var plain

    var body: some View {
        if #available(iOS 26, macOS 26, *), !plain {
            Color.clear.glassEffect(.clear, in: Capsule()).background { MenuEdge(shape: RoundedRectangle(cornerRadius: 100, style: .circular)) }
        } else {
            Capsule().fill(.white.opacity(0.07)).overlay(Capsule().strokeBorder(MenuRim.light, lineWidth: 1.2))
        }
    }
}

// MARK: O leitor pequeno

/// O que está escrito no leitor pequeno, com o lugar da imagem. Puxado para cima, ou com um toque, o canal volta a ser grande.
struct MenuPlayer: View {
    @Environment(AppModel.self) private var model
    let menu: MenuMotion
    let pull: PhonePull
    let open: Bool
    let actions: Actions

    struct Actions {
        let enlarge: () -> Void
        let close: () -> Void
    }

    /// Do fim do vidro à imagem.
    static let edge: CGFloat = 7
    /// A imagem que cabe num leitor com esta altura.
    static func picture(_ height: CGFloat) -> CGSize { CGSize(width: (height - 2 * edge) * 16 / 9, height: height - 2 * edge) }

    var body: some View {
        let up = DragGesture(minimumDistance: PlayerPull.slop, coordinateSpace: .global)
            .onChanged { drag in pull.moved(drag) { down in !down } }
            .onEnded { drag in if pull.dropped(drag, width: .greatestFiniteMagnitude) == false { actions.enlarge() } }
        // (O programa e os minutos que faltam andam com as horas.)
        TimelineView(.periodic(from: .now, by: 30)) { _ in bar }
            .contentShape(Rectangle())
            .onTapGesture(perform: actions.enlarge)
            .gesture(up)
            .allowsHitTesting(!open)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("menu:player")
            .accessibilityHidden(open)
    }

    private var bar: some View {
        let s = model.strings, now = nowMs()
        let current = model.catchup == nil ? model.current.flatMap { model.nowNext(for: $0).now } : nil
        let left = current.map { " · " + s.r("minutes_left", "\(max(0, ($0.endMs - now + 59_999) / 60_000))") }
        return HStack(spacing: 11) {
            Color.black.aspectRatio(16 / 9, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: PulledCorners.menu, style: .continuous))
                .padding(.vertical, Self.edge)
            VStack(alignment: .leading, spacing: 1) {
                Text(model.channelShown?.name ?? "").font(.goat(size: 14.5, weight: .bold)).foregroundStyle(Theme.text)
                if let title = current?.title ?? model.currentProgramme {
                    // Ao lado do botão não há lugar para os minutos.
                    Text(title + (menu.small ? "" : left ?? "")).font(.goat(size: 12)).foregroundStyle(Theme.textDim)
                }
            }
            .lineLimit(1)
            Spacer(minLength: 0)
            HStack(spacing: 2) {
                Button { model.pauseOrResume() } label: { Image(systemName: model.halted ? "play.fill" : "pause.fill").font(.system(size: 19)).frame(width: 40, height: 44) }
                    .accessibilityLabel(s.r(model.halted ? "resume" : "pause_live"))
                Button(action: actions.close) { Image(systemName: "xmark").font(.system(size: 16, weight: .semibold)).frame(width: 36, height: 44) }
                    .accessibilityLabel(s.r("close"))
            }
            .buttonStyle(.plain).foregroundStyle(Theme.text)
        }
        .padding(.leading, Self.edge).padding(.trailing, 6)
    }
}

// MARK: O vidro

/// "Reduzir transparência", ou um iPhone de antes do vidro: a página por trás só escurece.
private struct PlainMenuKey: EnvironmentKey { static let defaultValue = false }

extension EnvironmentValues {
    var plainMenu: Bool {
        get { self[PlainMenuKey.self] }
        set { self[PlainMenuKey.self] = newValue }
    }
}

/// Os vidros da barra e do leitor, que o sistema desenha de uma vez.
private struct MenuGlassGroup<Content: View>: View {
    @Environment(\.plainMenu) private var plain
    @ViewBuilder let content: Content

    var body: some View {
        // (Encostados ou por cima um do outro, os vidros são uma gota só: é assim que o leitor e o botão se separam ao encolher.)
        if #available(iOS 26, macOS 26, *), !plain { GlassEffectContainer(spacing: 6) { content } } else { content }
    }
}

/// O fio escuro por fora do vidro, que o separa de uma página clara.
private struct MenuEdge: View {
    let shape: RoundedRectangle

    var body: some View { shape.inset(by: -0.75).strokeBorder(.black.opacity(0.35), lineWidth: 0.75) }
}

private struct MenuGlass: View {
    @Environment(\.plainMenu) private var plain
    /// Responde ao dedo.
    var alive = false
    /// Quanto preto tem por cima, em cada frame.
    var dark: () -> CGFloat = { 0 }
    /// Os cantos, em cada frame.
    let round: () -> CGFloat

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: max(0, round()), style: .continuous)
        if #available(iOS 26, macOS 26, *), !plain {
            // O vidro transparente do sistema, com cinzento por cima: as nossas páginas quase pretas ficam com a luz das barras do iPhone (medida: 0,70 do que está
            // por trás, mais 36), e um logótipo branco por trás não fica da cor das letras. O outro vidro, .regular, parecia uma chapa escura.
            shape.fill(Color(white: 0.235).opacity(0.35)).overlay(shape.fill(.black.opacity(dark()))).glassEffect(alive ? SwiftUI.Glass.clear.interactive() : SwiftUI.Glass.clear, in: shape).background { MenuEdge(shape: shape) }
        } else {
            shape.fill(.thinMaterial).overlay(shape.fill(MenuRim.shade)).overlay(shape.strokeBorder(MenuRim.light, lineWidth: 1.2))
                .shadow(color: .black.opacity(0.42), radius: 17, y: 10)
        }
    }
}

private enum MenuRim {
    static let shade = LinearGradient(colors: [Color(red: 0.141, green: 0.161, blue: 0.212).opacity(0.56), Color(red: 0.086, green: 0.098, blue: 0.137).opacity(0.62)],
                                      startPoint: .top, endPoint: .bottom)
    /// A luz na beira: forte num canto e no contrário.
    static let light = LinearGradient(stops: [.init(color: .white.opacity(0.6), location: 0), .init(color: .white.opacity(0.12), location: 0.28), .init(color: .white.opacity(0.07), location: 0.62),
                                              .init(color: .white.opacity(0.4), location: 1)], startPoint: .topLeading, endPoint: .bottomTrailing)

    /// Não há vidro neste sistema. ("-PlainMenu YES": como com "Reduzir transparência", que um teste não sabe ligar.)
    static let plain: Bool = {
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "PlainMenu") { return true }
        #endif
        if #available(iOS 26, macOS 26, *) { return false }
        return true
    }()
}

// MARK: Em cada frame

private struct BarPlaced: ViewModifier {
    @Environment(\.plainMenu) private var plain
    let menu: MenuMotion
    func body(content: Content) -> some View {
        // (O vidro do sistema já cresce sozinho por baixo do dedo.)
        let f = menu.frame, at = plain ? f.bar : f.bar.insetBy(dx: PhoneMenu.swell * f.held, dy: 0)
        content.frame(width: at.width, height: at.height).offset(x: at.minX, y: at.minY)
    }
}

/// O leitor pequeno: no sítio dele, ou a caminho com a imagem.
private struct PlayerPlaced: ViewModifier {
    let menu: MenuMotion
    let pull: PhonePull
    func body(content: Content) -> some View {
        let at = menu.frame.player, f = pull.frame
        content.frame(width: at.width, height: at.height).offset(x: at.minX, y: f.picture.midY - at.height / 2).opacity(f.bar)
    }
}

private struct TabPlaced: ViewModifier {
    let menu: MenuMotion
    let index: Int
    let top: CGFloat
    /// Sempre lá, mesmo quando não se vê.
    var seen = false
    func body(content: Content) -> some View {
        let f = menu.frame, at = f.tabs[index]
        content.frame(width: at.width, height: at.height).opacity(seen ? 1 : f.seen[index]).offset(x: at.minX, y: at.minY - top)
    }
}

private struct IconDown: ViewModifier {
    let menu: MenuMotion
    func body(content: Content) -> some View { content.offset(y: 8.5 * menu.frame.shrunk) }
}

private struct WordSeen: ViewModifier {
    let menu: MenuMotion
    func body(content: Content) -> some View { content.opacity(menu.frame.words) }
}

private struct LensPlaced: ViewModifier {
    let menu: MenuMotion
    func body(content: Content) -> some View {
        let f = menu.frame
        content.frame(width: f.lens.width, height: f.lens.height).offset(x: f.lens.minX, y: f.lens.minY).opacity(f.lensSeen)
    }
}

/// A cápsula do separador apaga-se enquanto a lente aparece.
private struct LensLight: ViewModifier {
    let menu: MenuMotion
    let on: Bool
    func body(content: Content) -> some View {
        let held = min(1, max(0, Double(menu.frame.held)))
        content.opacity(on ? held : 1 - held)
    }
}

/// Os ícones por baixo da lente, dobrados na beira dela. (Só enquanto ela está lá.)
private struct MenuBent: ViewModifier {
    let menu: MenuMotion
    let top: CGFloat
    func body(content: Content) -> some View {
        let f = menu.frame, held = Float(min(1, max(0, f.held)))
        content.layerEffect(ShaderLibrary.menuLens(.float4(f.lens.minX, f.lens.minY - top, f.lens.width, f.lens.height), .float(held)),
                            maxSampleOffset: CGSize(width: 24, height: 24), isEnabled: held > 0.01)
    }
}

// MARK: As páginas por trás

/// A página está tapada: o que ela andar não é a pessoa a ler.
private struct PageCoveredKey: EnvironmentKey { static let defaultValue = false }
/// O que uma página aberta por cima de outra (num NavigationStack) tem de deixar livre no fim, por causa do menu.
private struct MenuRoomKey: EnvironmentKey { static let defaultValue: CGFloat = 0 }

extension EnvironmentValues {
    var pageCovered: Bool {
        get { self[PageCoveredKey.self] }
        set { self[PageCoveredKey.self] = newValue }
    }
    var menuRoom: CGFloat {
        get { self[MenuRoomKey.self] }
        set { self[MenuRoomKey.self] = newValue }
    }
}

extension View {
    /// É a deslizar isto que o menu do iPhone encolhe e volta.
    func shrinksMenu() -> some View { modifier(ShrinksMenu()) }

    /// Uma página aberta por cima de outra, num NavigationStack: não recebe o espaço do menu do iPhone (que é um safeAreaInset de fora dele), e sem esta margem
    /// as últimas linhas ficavam por baixo dele.
    func overMenu() -> some View { modifier(OverMenu()) }
}

private struct OverMenu: ViewModifier {
    @Environment(\.menuRoom) private var room
    @Environment(MenuMotion.self) private var menu: MenuMotion?

    func body(content: Content) -> some View {
        content.contentMargins(.bottom, room > 0 ? room + 8 : nil, for: .scrollContent).shrinksMenu()
            // (Outra página: a de antes podia estar a meio, e esta pode nem ter para onde andar.)
            .onAppear { menu?.open() }
    }
}

private struct ShrinksMenu: ViewModifier {
    @Environment(MenuMotion.self) private var menu: MenuMotion?
    @Environment(\.pageCovered) private var covered

    private struct Place: Equatable {
        let offset: CGFloat
        let above: CGFloat
        /// O que há para andar, sem o que está por cima da página.
        let rest: CGFloat
        #if DEBUG
        var words = ""
        #endif
    }

    /// O maior espaço que a página teve por cima.
    private final class Above { var most: CGFloat = 0 }
    @State private var above = Above()

    func body(content: Content) -> some View {
        #if os(iOS)
        content.onScrollGeometryChange(for: Place.self) { at in
            // (O que se vê é a altura toda, também por baixo do menu; o tamanho que o sistema chama "bounds" não conta as margens.)
            var place = Place(offset: at.contentOffset.y, above: at.contentInsets.top, rest: at.contentSize.height + at.contentInsets.bottom - at.visibleRect.height)
            #if DEBUG
            place.words = "offset \(Int(at.contentOffset.y)) insets \(Int(at.contentInsets.top)) \(Int(at.contentInsets.bottom)) content \(Int(at.contentSize.height)) "
                + "bounds \(Int(at.bounds.height)) container \(Int(at.containerSize.height)) seen \(Int(at.visibleRect.minY)) \(Int(at.visibleRect.height))"
            #endif
            return place
        } action: { _, now in
            // (Um título grande encolhe com a página: o espaço por cima dela diminui, e parecia que se andava para trás.)
            above.most = max(above.most, now.above)
            #if DEBUG
            menu?.trace("\(covered ? "covered " : "")\(now.words) most \(Int(above.most))")
            #endif
            if !covered { menu?.scrolled(now.offset + above.most, room: now.rest + above.most) }
        }
        #else
        content
        #endif
    }
}
