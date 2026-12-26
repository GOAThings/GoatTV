import GoatCore
import SwiftUI

/*
 * O ecrã principal da GoatTV no iPad e no Mac (é o PhoneMain que o abre; numa janela estreita do iPad fica o do iPhone): o menu à esquerda, a
 * página ao lado, com a procura em cima, e o vídeo. O vídeo é sempre a mesma vista, por cima das páginas: ao lado da lista, a encher o
 * ecrã ou no mini-leitor só muda de tamanho e de sítio, por isso não pára nem pisca ao mudar de página. O que cada um dos dois faz à
 * sua maneira está em iPhone/PadPlatform.swift e Mac/MacPlatform.swift, com os mesmos nomes.
 */

/// O que está à direita do menu.
enum PadPage: Hashable { case watch, home, group(String), guide, favorites, recordings, search, settings }

private struct WindowButtonsKey: EnvironmentKey {
    static let defaultValue = CGSize.zero
}

extension EnvironmentValues {
    /// O espaço dos três botões redondos da janela (no iPad, desde o iPadOS 26), no canto de cima à esquerda. Zero em ecrã inteiro e no
    /// iPhone.
    var windowButtons: CGSize {
        get { self[WindowButtonsKey.self] }
        set { self[WindowButtonsKey.self] = newValue }
    }
}

/// As medidas da janela, em pontos, e onde fica o vídeo em cada sítio.
struct PadFrame {
    let screen: CGSize
    /// As margens seguras: a barra das horas do iPad, ou no Mac a faixa da procura.
    var insets = EdgeInsets()
    /// A largura do menu ao lado da página.
    var docked: CGFloat = 0

    /// O que sobra para o canal e a lista.
    private var room: CGFloat { screen.width - docked }
    /// A lista dos canais fica ao lado do vídeo; numa janela mais alta do que larga, ou estreita, por baixo.
    var beside: Bool { screen.width > screen.height && screen.width >= Desktop.beside }
    /// Há espaço para o menu inteiro; senão ficam só os ícones.
    var roomForMenu: Bool { beside && screen.width >= 1000 }

    private var tallest: CGFloat { screen.height * 0.7 }

    /// A lista ao lado do vídeo. Numa janela muito larga, é ela que fica com o que o vídeo não enche, em vez de duas barras pretas.
    var list: CGFloat { min(520, max(Desktop.list(screen.width), room - tallest * 16 / 9)) }

    var video: CGRect {
        let width = beside ? room - list : room
        // (No iPad, por baixo da barra das horas; no Mac, até ao cimo da janela.)
        return CGRect(x: docked, y: Desktop.on ? 0 : insets.top, width: width, height: min(width * 9 / 16, tallest).rounded())
    }

    var full: CGRect { CGRect(origin: .zero, size: screen) }

    /// O mini-leitor, num dos cantos.
    func mini(left: Bool, top: Bool) -> CGRect {
        let width: CGFloat = roomForMenu ? 304 : 272, height = width * 9 / 16
        return CGRect(x: left ? docked + 18 : screen.width - width - 18, y: top ? insets.top + Desktop.strip + 8 : screen.height - max(insets.bottom, 18) - 4 - height,
                      width: width, height: height)
    }
}

struct PadMain: View {
    @Environment(AppModel.self) private var model
    @Environment(ChannelTrouble.self) private var trouble
    @Environment(ChannelNumbers.self) private var numbers
    @Environment(RowMenu.self) private var rows
    @Environment(\.played) private var played
    @Environment(\.layoutDirection) private var direction
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.accessibilityReduceMotion) private var still
    @Binding var tab: PhoneTab
    @Binding var home: Bool
    @Binding var stopped: Bool
    @Binding var homeGroup: String?
    @Binding var expanded: Bool
    @Binding var focus: Int?
    @Binding var epgFor: Channel?
    let onOption: (PlayerOption) -> Void
    let onLockedGroup: (ChannelGroup) -> Void
    let onSports: () -> Void

    /// O que se abre numa folha a partir daqui.
    private enum Opened: Identifiable {
        case playlist, guide(Channel)

        var id: String {
            switch self {
            case .playlist: "playlist"
            case .guide(let channel): "guide \(channel.key)"
            }
        }
    }

    @State private var hud = HudModel()
    /// O menu inteiro por cima da página, quando ao lado dela só há os ícones.
    @State private var menuOpen = false
    /// O rato está no menu inteiro.
    @State private var menuOver = false
    @State private var menuTask: Task<Void, Never>?
    /// Quando se escolheu uma página no menu: o rato fica em cima dele.
    @State private var chosen = Date.distantPast
    @State private var opened: Opened?
    /// De onde se veio para o canal: a janela pequena volta para lá.
    @State private var back = PadPage.home
    /// O último grupo aberto: é o que o "Canais" do menu mostra.
    @State private var lastGroup: String?
    @State private var guide = GuideState()
    /// Um grupo com PIN pedido no guia.
    @State private var pinFor: ChannelGroup?
    @State private var miniDrag = CGSize.zero
    @State private var miniLeft = UserDefaults.standard.bool(forKey: "pad_mini_left")
    @State private var miniTop = UserDefaults.standard.bool(forKey: "pad_mini_top")
    /// O que se escreveu na procura, e a página onde se estava. [asked]: pôr o teclado nela.
    @State private var searching = ""
    @State private var beforeSearch = PadPage.home
    @State private var asked = false
    @State private var number = NumberEntry()
    /// O vídeo a ir com o dedo (só no iPad). [prepared]: a página de trás está feita; [cornered]: pôs-se o canal num canto com o dedo, e lá fica até se ir a outro
    /// lado, também no início.
    @State private var pull = PadPull()
    @State private var prepared = false
    @State private var cornered = false

    private var page: PadPage {
        switch tab {
        case .tv:
            if !stopped, !home { return .watch }
            // (Um grupo que voltou a ficar bloqueado não fica aberto.)
            return homeGroup.flatMap { model.isGroupLocked($0) ? nil : PadPage.group($0) } ?? .home
        case .guide: return .guide
        case .favorites: return .favorites
        case .recordings: return .recordings
        case .search: return .search
        case .menu: return .settings
        }
    }

    private func open(_ next: PadPage) {
        // A última imagem do canal, para o início.
        if page == .watch, next != .watch { LastPictures.shared.keep(model) }
        if next != .search { searching = "" } else if page != .search { beforeSearch = page }
        closeMenu()
        expanded = false
        // Sem nenhum canal a dar, abre-se o último.
        if next == .watch, stopped, let current = model.current {
            model.play(current, from: model.groupId)
            played()
        } else {
            show(next)
        }
    }

    private func show(_ next: PadPage) {
        switch next {
        case .watch: (tab, home) = (.tv, false)
        case .home: (tab, home, homeGroup) = (.tv, true, nil)
        case .group(let id): (tab, home, homeGroup, lastGroup) = (.tv, true, id, id)
        case .guide: tab = .guide
        case .favorites: tab = .favorites
        case .recordings: tab = .recordings
        case .search: tab = .search
        case .settings: tab = .menu
        }
    }

    /// Os canais: o último grupo que se abriu, ou o do canal a dar.
    private func openChannels() {
        let wanted = lastGroup ?? model.groupId
        let open = model.groups.filter { !model.isGroupLocked($0.id) }
        self.open(.group(open.contains { $0.id == wanted } ? wanted : open.first?.id ?? SpecialCategory.all))
    }

    // MARK: O canal a dar

    private var tiles: Tiles { Tiles(model: model, focus: $focus) }

    private var actions: PlayerActions {
        PlayerActions(guide: { open(.guide) },
                      search: askSearch,
                      recordings: { open(.recordings) },
                      option: onOption,
                      guideChannel: { opened = .guide($0) },
                      smallWindow: smallWindow,
                      fullScreen: { expanded.toggle() })
    }

    /// A procura não está ao lado do canal em grande: abre-se a página dela.
    private func askSearch() {
        if page == .watch { open(.search) }
        asked = true
    }

    /// O canal passa para a janela pequena, e a app fica na página de onde ele se abriu.
    private func smallWindow() {
        // (No iPad a janela pequena é a do sistema, e a página fica como está.)
        if Desktop.on, page == .watch { open(back == .watch ? .home : back) }
        SmallWindow.shared.show(model, onBack: { open(.watch) }, onClose: stop)
    }

    /// Fecha tudo o que está a dar (o X do mini-leitor).
    private func stop() {
        LastPictures.shared.keep(model)
        SmallWindow.shared.close()
        stopped = true
        focus = nil
        model.closeExtras()
        model.player.stop()
    }

    /// As teclas: as setas, a lista e o ecrã inteiro só com o canal em grande; as outras em qualquer página, com um canal a dar.
    /// [typed]: com o teclado, e não num menu.
    private func pressed(_ key: PlayerKey, typed: Bool = true) -> Bool {
        let watching = page == .watch
        // Um menu que cresceu de uma linha ou de um botão, por cima de tudo: as teclas são dele. (As outras não fazem nada: o que está por trás não muda.)
        if rows.menu.open {
            if let pop = PopKey(key) { rows.menu.key(pop) }
            return true
        }
        // As letras só no canal ou no início: noutra página podia estar-se a escrever, com o teclado ainda a caminho do campo.
        if typed, [.record, .fullScreen, .smallWindow, .channels, .guide].contains(key), !watching, page != .home { return false }
        if key == .guide {
            open(.guide)
            return true
        }
        if model.island.press(key) { return true }
        // O cartão dos números está aberto.
        if numbers.open {
            if let pop = PopKey(key) { numbers.key(pop) }
            return true
        }
        // Com um popup aberto as teclas são dele. (As outras não fazem nada: o que está por trás dele não muda.)
        if hud.busy {
            if let pop = PopKey(key) { hud.press(pop, rtl: direction == .rightToLeft) }
            return true
        }
        if number.typing, key == .choose || key == .leave {
            if key == .choose { number.enter(model, open: openByNumber) } else { number.clear(model) }
            return true
        }
        if case .digit(let digit) = key {
            guard watching || page == .home else { return false }
            number.type(digit, model, open: openByNumber)
            return true
        }
        if key == .leave, page == .guide, guide.open != nil {
            guide.close()
            return true
        }
        guard !stopped else { return false }
        // Com a fila dos canais aberta, as setas e o Enter são dela.
        if watching, hud.channels, hud.strip?(key) == true { return true }
        switch key {
        case .pause:
            model.pauseOrResume()
        case .back, .forward:
            guard watching else { return false }
            hud.jumps.jump(model, forward: key == .forward)
        case .louder, .quieter:
            guard watching else { return false }
            return soundKey(key)
        case .mute: return soundKey(key)
        case .previousChannel: tiles.zap(-1)
        case .nextChannel: tiles.zap(1)
        case .lastChannel: model.playPrevious()
        case .record:
            guard model.catchup == nil, let channel = model.current else { return false }
            if model.recordingOf(channel) != nil { model.stopRecording(channel) } else { model.recordNow(channel) }
        case .fullScreen:
            if watching { expanded.toggle() } else { open(.watch); expanded = true }
        case .smallWindow: smallWindow()
        // (Na página, os canais já estão ao lado da imagem.)
        case .channels:
            guard watching, expanded else { return false }
            hud.channels.toggle()
        case .leave:
            guard watching, hud.channels || expanded else { return false }
            if hud.channels { hud.channels = false } else { expanded = false }
        case .choose: return false
        case .guide, .digit: break
        }
        if watching { hud.touch() }
        return true
    }

    private func openByNumber(_ channel: Channel) {
        model.play(channel, from: model.groupFor(channel))
        played()
    }

    // MARK: A janela

    /// O menu fica inteiro ao lado das páginas quando há espaço, e só com os ícones ao lado do canal. (A grelha do guia precisa de mais.)
    private func compact(_ screen: CGSize, _ page: PadPage) -> Bool { page == .watch || !PadFrame(screen: screen).roomForMenu || page == .guide && screen.width < 1240 }

    private func measures(_ geo: GeometryProxy, _ page: PadPage) -> PadFrame {
        let i = geo.safeAreaInsets
        let screen = CGSize(width: geo.size.width + i.leading + i.trailing, height: geo.size.height + i.top + i.bottom)
        return PadFrame(screen: screen, insets: i, docked: compact(screen, page) ? Desktop.rail : Desktop.menu)
    }

    /// A página que está, ou a que o canal em grande tapa: a de onde se veio.
    private var under: PadPage {
        guard page == .watch else { return page }
        if case .group(let id) = back, model.isGroupLocked(id) { return .home }
        return back
    }

    /// Onde a imagem está e para onde pode ir.
    private func places(_ geo: GeometryProxy) -> PadPlaces {
        let channel = measures(geo, .watch), other = measures(geo, under)
        let one = turned(other.mini(left: true, top: false), other), two = turned(other.mini(left: false, top: false), other)
        return PadPlaces(page: turned(channel.video, channel), full: channel.full, left: mirrored ? two : one, right: mirrored ? one : two,
                         from: mirrored ? 0 : other.docked, to: other.screen.width - (mirrored ? other.docked : 0))
    }

    private var mirrored: Bool { direction == .rightToLeft }

    /// Da direita para a esquerda, o que estava a contar de um lado conta-se do outro.
    private func turned(_ r: CGRect, _ f: PadFrame) -> CGRect { mirrored ? CGRect(x: f.screen.width - r.maxX, y: r.minY, width: r.width, height: r.height) : r }

    private func miniRect(_ f: PadFrame) -> CGRect {
        f.mini(left: miniLeft, top: miniTop)
    }

    /// No início, um canal só dá na imagem grande de lá (um com PIN não: fica no mini-leitor).
    private var liveAtHome: Bool {
        page == .home && !cornered && !stopped && !tiles.several && !model.isRadio && !SmallWindow.shared.open && model.current.map { HomePage.open($0, model) } == true
    }

    /// O vídeo por cima das páginas: com o canal em grande, ou no mini-leitor. (Na janela pequena não está aqui.)
    private var staged: Bool { !stopped && !liveAtHome && !SmallWindow.shared.open }

    var body: some View {
        GeometryReader { geo in
            let buttons = geo.windowButtons, frame = measures(geo, page), mini = staged && page != .watch
            // O espaço que as páginas deixam no fim, para o mini-leitor não tapar as últimas linhas.
            let room = mini && !miniTop ? miniRect(frame).height + 24 : 0
            ZStack(alignment: .topLeading) {
                if Desktop.on {
                    layer(page, frame, room)
                } else {
                    // A página de onde se veio está por trás da do canal, já feita: puxado para um canto, é ela que aparece.
                    let watching = page == .watch
                    // (Com um leitor de ecrã só se faz na altura.)
                    if !watching || (prepared && !ScreenReader.on) || pull.way == .corner {
                        let below = measures(geo, under), covered = watching && pull.way != .corner
                        ZStack(alignment: .topLeading) { layer(under, below, watching ? miniRect(below).height + 24 : room, hidden: covered) }
                            .modifier(PadBehind(pull: pull, covered: covered))
                    }
                    if watching || pull.way == .corner {
                        ZStack(alignment: .topLeading) { layer(.watch, measures(geo, .watch), 0, hidden: !watching) }
                            .modifier(PadLeaving(pull: pull)).allowsHitTesting(watching)
                    }
                }
                if staged { stage(frame) }
                // Os números do canal, no canto da imagem dele; o cartão pode passar para baixo dela.
                if staged, page == .watch {
                    let box = turned(expanded ? frame.full : frame.video, frame)
                    // (Por cima, sem contar para o tamanho da página: tem a altura do ecrã todo, e fazia-a mais alta do que a janela.)
                    Color.clear.allowsHitTesting(false).overlay(alignment: .topLeading) {
                        NumbersLayer(numbers: numbers, player: tiles.player, stays: model.prefs.netGraph)
                            .environment(\.layoutDirection, direction)
                            .frame(width: box.width, height: max(1, frame.screen.height - box.minY)).offset(x: box.minX, y: box.minY)
                    }
                    .ignoresSafeArea()
                    .environment(\.layoutDirection, .leftToRight)
                    .opacity(pull.way == nil ? 1 : 0)
                }
                if !(page == .watch && expanded) { wholeMenu }
            }
            .hudPops(hud, tiles, actions)
            .onChange(of: Desktop.on ? PadPlaces() : places(geo), initial: true) { _, places in pull.place(places) }
            // A ilha dos avisos fica por cima da imagem, e não do meio da janela, quando ela não a enche.
            .onChange(of: page == .watch && !expanded && staged ? turned(frame.video, frame) : nil, initial: true) { _, box in model.island.set(middle: box?.midX, deep: box?.midY) }
            // O teclado é dela quando não há mais nada aberto.
            .onChange(of: page == .watch && staged && !hud.busy && !hud.channels, initial: true) { _, free in model.island.set(free: free) }
            // Um canal que não abre: em ecrã inteiro os outros estão na fila por baixo dos botões; senão, já se veem ao lado.
            .onChange(of: [expanded, expanded && hud.channels && hud.shown], initial: true) { _, now in
                trouble.onOthers = {
                    hud.channels = true
                    hud.touch()
                }
                trouble.set(others: now[0], busy: now[1])
            }
            .environment(\.windowButtons, buttons)
        }
        // O teclado do iPad (na procura) não encolhe o ecrã todo: o mini-leitor saltava.
        .ignoresSafeArea(.keyboard)
        .foregroundStyle(Theme.text)
        .appVolume(model)
        .background(PlayerKeys(on: page == .watch || model.island.modal || rows.menu.open, pop: hud.busy || numbers.open || rows.menu.open || model.island.hasKeys,
                               digits: model.island.modal, field: hud.busy || rows.menu.open || model.island.modal) { pressed($0) })
        .menuBar(press: { pressed($0, typed: false) }, open: open, search: askSearch)
        .background {
            // (Nas outras páginas é a própria procura que a tem.)
            if page == .watch { Button("", action: askSearch).keyboardShortcut("k", modifiers: .command).opacity(0).accessibilityHidden(true) }
        }
        .sheet(item: $opened) { view(of: $0) }
        .desktopFullScreen($expanded)
        .askPin(for: $pinFor) { guide.group = $0.id }
        // Outra lista (o menu troca-a em qualquer página): o grupo aberto era da anterior.
        .onChange(of: model.content?.playlist.id) { _, _ in (homeGroup, lastGroup, guide.group) = (nil, nil, nil) }
        .onChange(of: page) { old, new in
            if new == .watch { SmallWindow.shared.close() } else { expanded = false }
            // (Do canal volta-se aos resultados com o dedo: o que se escreveu fica.)
            if new != .search, Desktop.on || new != .watch { searching = "" }
            if new == .watch || old != .watch { cornered = false }
        }
        // (Já se sabe ao sair dela: por trás do canal fica a mesma, sem se refazer.)
        .onChange(of: page, initial: true) { _, page in if page != .watch { back = page } }
        .onChange(of: still, initial: true) { _, still in pull.still = still }
        // A página de onde se veio fica por trás do canal, como estava. Se a app abriu logo nele, faz-se um bocado depois, quando já não há mais nada a acontecer.
        .task(id: page == .watch) {
            if page == .watch, !prepared { try? await Task.sleep(for: .seconds(1.5)) }
            if !Task.isCancelled { prepared = true }
        }
        #if DEBUG
        .task(id: "\(page == .watch && !stopped)|\(expanded)") { if page == .watch, !stopped { await pull.hold(full: expanded) } }
        #endif
        .onChange(of: scenePhase) { _, phase in
            if phase == .inactive, !stopped { LastPictures.shared.keep(model) }
        }
        // A última imagem do canal: uns segundos depois de abrir, e de vez em quando.
        .task(id: "\(stopped)|\(model.current?.key ?? "")") {
            guard !stopped else { return }
            try? await Task.sleep(for: .seconds(8))
            while !Task.isCancelled {
                LastPictures.shared.keep(model)
                try? await Task.sleep(for: .seconds(90))
            }
        }
    }

    @ViewBuilder private func view(of what: Opened) -> some View {
        switch what {
        case .playlist: PlaylistFormPage { opened = nil }
        case .guide(let channel): NavigationStack { PhoneEpgPick(channel: channel, logo: false) { opened = nil } }.presentationDetents([.large])
        }
    }

    /// Um grupo do menu: no guia muda-se o grupo dele; nas outras páginas abrem-se os canais.
    private func openGroup(_ g: ChannelGroup) {
        closeMenu()
        if model.isGroupLocked(g.id) {
            if page == .guide { pinFor = g } else { onLockedGroup(g) }
        } else if page == .guide {
            guide.group = g.id
        } else {
            open(.group(g.id))
        }
    }

    /// O grupo aceso no menu.
    private func litGroup(_ page: PadPage) -> String? {
        switch page {
        case .group(let id): id
        case .guide: GuidePage.shown(model, guide.group)
        default: nil
        }
    }

    /// Uma página inteira: o menu ao lado dela, e a procura por cima. ([watch]: a do canal, sem ela.) [hidden]: outra tapa-a.
    @ViewBuilder private func layer(_ page: PadPage, _ frame: PadFrame, _ room: CGFloat, hidden: Bool = false) -> some View {
        // (Com o vídeo a encher o ecrã, o que está por trás dele não se lê em voz alta nem se toca. O accessibilityHidden não chega: nos testes, o menu e a
        // procura tapados continuavam lá. Por isso, com um leitor de ecrã, o que está tapado não se faz.)
        let behind = hidden || (page == .watch && expanded), empty = behind && ScreenReader.on
        HStack(spacing: 0) {
            Group { if empty { Color.clear } else { side(page, compact: compact(frame.screen, page)) } }
                .frame(width: frame.docked)
                // (Nem por baixo do menu inteiro.)
                .accessibilityHidden(behind || menuOpen)
            // O guia trata do espaço dele.
            Group { if empty { Color.clear } else { content(page, frame, room) } }
                // (No iPad, por baixo da procura; o início vai até ao cimo.)
                .padding(.top, page == .watch || page == .home ? 0 : Desktop.strip)
                .pageRoom(page == .guide ? 0 : room)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                // O que desliza sai por baixo da procura, e não por trás dela.
                .clipShape(PageClip(top: page == .watch || page == .home ? -400 : Desktop.strip))
                .accessibilityHidden(behind)
        }
        if page != .watch, !empty {
            SearchStrip(text: Binding(get: { searching }, set: search), results: page == .search, hidden: behind, asked: $asked, onOpen: { open(.search) },
                        onLeave: { search(""); if page == .search { open(beforeSearch) } })
                .padding(.leading, frame.docked)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .ignoresSafeArea(edges: Desktop.on ? .top : [])
        }
    }

    private func side(_ page: PadPage, compact: Bool) -> some View {
        SideMenu(compact: compact, page: page, group: litGroup(page), onOpen: open, onChannels: openChannels, onGroup: openGroup, onSearch: askSearch,
                onSports: { closeMenu(); onSports() },
                onAddList: { closeMenu(); opened = .playlist },
                onHover: { if compact, Desktop.on { overIcons($0) } }, onWhole: { menuOpen = true })
    }

    /// Escolhida a página, o menu sai de cima dela, e só volta a abrir-se depois de o rato sair dos ícones.
    private func closeMenu() {
        menuTask?.cancel()
        menuOpen = false
        chosen = .now
    }

    /// O rato parado nos ícones abre o menu inteiro (e não só ao passar por eles).
    private func overIcons(_ on: Bool) {
        menuTask?.cancel()
        // (O menu inteiro a sair de baixo do rato parado também conta como entrar nos ícones.)
        guard on, Date.now.timeIntervalSince(chosen) > 0.6 else { return }
        menuTask = Task {
            try? await Task.sleep(for: .milliseconds(160))
            if !Task.isCancelled { menuOpen = true }
        }
    }

    /// Ao sair dele, fecha-se; com o menu das listas aberto, só depois de ele fechar.
    private func overMenu(_ on: Bool) {
        menuOver = on
        menuTask?.cancel()
        guard !on else { return }
        menuTask = Task {
            repeat { try? await Task.sleep(for: .milliseconds(140)) } while OpenMenus.shared.open && !Task.isCancelled
            if !Task.isCancelled, !menuOver { menuOpen = false }
        }
    }

    /// O menu inteiro por cima da página: abre com o rato nos ícones e fecha quando ele sai; no iPad abre com um botão e fecha com um toque
    /// fora dele.
    private var wholeMenu: some View {
        ZStack(alignment: .leading) {
            if menuOpen {
                if !Desktop.on { Color.black.opacity(0.45).ignoresSafeArea().onTapGesture { menuOpen = false }.transition(.opacity) }
                side(page, compact: false)
                    .frame(width: Desktop.menu)
                    .background(Theme.sheet.ignoresSafeArea())
                    .shadow(color: .black.opacity(0.45), radius: 24, x: 6)
                    .onHover { if Desktop.on { overMenu($0) } }
                    .transition(.move(edge: .leading).combined(with: .opacity))
            }
        }
        .frame(maxHeight: .infinity)
        .animation(.smooth(duration: 0.22), value: menuOpen)
    }

    /// O que se escreve na procura abre a página dos resultados.
    private func search(_ text: String) {
        if !text.isEmpty, page != .search { open(.search) }
        searching = text
    }

    // MARK: O vídeo

    private func stage(_ f: PadFrame) -> some View {
        // (A ir com o dedo, e até chegar, é a mesma imagem do sítio de onde saiu: só se estica.)
        let there: Stage.Place = page == .watch ? (expanded ? .full : .page) : .mini
        let place = switch pull.way { case nil: there; case .corner: Stage.Place.page; case .out: Stage.Place.full }
        let mini = place == .mini
        let rect = pull.way == nil ? turned(mini ? miniRect(f) : (place == .full ? f.full : f.video), f) : pull.base
        return Stage(place: place, hud: hud, tiles: tiles, actions: actions, pull: pull, onDrop: dropped)
            .allowsHitTesting(!mini)
            .overlay { if mini { MiniControls(focus: focus, onOpen: { open(.watch) }, onClose: stop) } }
            .frame(width: rect.width, height: rect.height)
            .gesture(moveMini(f, rect), including: mini ? .all : .subviews)
            .environment(\.layoutDirection, direction)
            .modifier(PadPlaced(pull: pull, rect: rect, round: mini ? TouchCorners.player.mini : 0, drag: miniDrag, last: TouchCorners.player.mini))
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .ignoresSafeArea()
            // (As contas são a partir da esquerda, em todas as línguas.)
            .environment(\.layoutDirection, .leftToRight)
            .animation(pull.arrived ? nil : .smooth(duration: 0.38), value: place)
    }

    /// O dedo largou a imagem do canal. Levada para baixo fica no canto para onde ele a levou, por cima da página de onde se veio; em ecrã inteiro sai dele; e
    /// deslizada para um lado muda de canal.
    private func dropped(_ translation: CGSize, _ speed: CGSize) {
        let last = under
        let drop = pull.dropped(translation, speed: speed, rtl: mirrored) { if page != .watch { LastPictures.shared.keep(model) } }
        switch drop {
        case .channel(let to): tiles.zap(to)
        case .out: expanded = false
        case .corner(let left):
            // ("Esquerda" é o lado do menu.)
            (miniLeft, miniTop, cornered) = (left != mirrored, false, true)
            UserDefaults.standard.set(miniLeft, forKey: "pad_mini_left")
            UserDefaults.standard.set(false, forKey: "pad_mini_top")
            // (Sem o que "open" faz a mais: a página já lá está, e fica como estava.)
            show(last)
        case .back: hud.touch()
        case .nothing: break
        }
    }

    /// Arrastar o mini-leitor leva-o para o canto mais perto de onde se largou.
    private func moveMini(_ f: PadFrame, _ rect: CGRect) -> some Gesture {
        DragGesture(minimumDistance: 8, coordinateSpace: .global)
            .onChanged { miniDrag = $0.translation }
            .onEnded { v in
                let x = rect.midX + v.predictedEndTranslation.width, y = rect.midY + v.predictedEndTranslation.height
                withAnimation(.snappy(duration: 0.32)) {
                    // ("Esquerda" é o lado do menu.)
                    miniLeft = (mirrored ? f.screen.width - x : x) < (f.screen.width + f.docked) / 2
                    miniTop = y < f.screen.height / 2
                    miniDrag = .zero
                }
                UserDefaults.standard.set(miniLeft, forKey: "pad_mini_left")
                UserDefaults.standard.set(miniTop, forKey: "pad_mini_top")
            }
    }

    // MARK: As páginas

    @ViewBuilder private func content(_ page: PadPage, _ f: PadFrame, _ room: CGFloat) -> some View {
        let width = f.screen.width - f.docked
        switch page {
        case .watch:
            WatchPage(frame: f, tiles: tiles, actions: actions, epgFor: $epgFor)
        case .home:
            HomePage(playing: !stopped, live: liveAtHome, size: CGSize(width: width, height: f.screen.height), top: f.insets.top + Desktop.strip, epgFor: $epgFor,
                     onOpen: open, onStop: stop)
        case .group(let id):
            ChannelsPage(id: id, width: width, picker: compact(f.screen, page), epgFor: $epgFor, onGroup: openGroup)
        case .guide:
            GuidePage(state: guide, width: width, room: room, epgFor: $epgFor, onGroup: openGroup)
        case .favorites:
            ChannelsPage(id: SpecialCategory.favorites, width: width, picker: false, epgFor: $epgFor, onGroup: openGroup)
        case .recordings:
            PhoneRecordings(page: true)
        case .search:
            PhoneSearch(epgFor: $epgFor, typed: $searching) { open(.group($0)) }.padding(.horizontal, 6)
        case .settings:
            MenuTab(pad: true)
        }
    }
}

/// Uma página acaba onde começa a procura, a [top] da margem de cima (ou vai até ao cimo da janela).
private struct PageClip: Shape {
    let top: CGFloat

    func path(in rect: CGRect) -> Path { Path(CGRect(x: rect.minX, y: rect.minY + top, width: rect.width, height: rect.height + 800)) }
}
