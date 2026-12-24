import GoatCore
import SwiftUI

/*
 * A GoatTV no iPad: o menu com os grupos à esquerda, o canal com a lista ao lado, o guia em grelha e até quatro canais
 * ao mesmo tempo. O vídeo é sempre a mesma vista, por cima das páginas: grande com a lista ao lado, no ecrã todo ou no
 * mini-leitor, só muda de tamanho e de sítio, por isso não pára nem pisca ao mudar de página. Numa janela estreita
 * (Split View) fica o desenho do iPhone (ver PhoneMain).
 */

enum PadTheme {
    static let side = Theme.hex(0x0E0F13)
    static let card = Theme.hex(0x15161A)
    static let raised = Color.white.opacity(0.1)
    static let pill = Color.white.opacity(0.09)
    static let line = Color.white.opacity(0.07)
    static let live = Theme.hex(0xF2777E)
}

/// O que está à direita do menu.
enum PadPage: Hashable { case watch, home, group(String), guide, favorites, recordings, search, settings }

// MARK: Os botões da janela

private struct WindowButtonsKey: EnvironmentKey {
    static let defaultValue = CGSize.zero
}

private struct WindowTopKey: EnvironmentKey {
    static let defaultValue: CGFloat = 0
}

extension EnvironmentValues {
    /// Numa janela do iPad (iPadOS 26), o canto de cima à esquerda é dos botões dela (fechar, minimizar, ampliar): o espaço
    /// que ocupam, para nada nosso ficar por baixo. Zero no ecrã inteiro e no iPhone.
    var windowButtons: CGSize {
        get { self[WindowButtonsKey.self] }
        set { self[WindowButtonsKey.self] = newValue }
    }

    /// Numa janela do iPad com o vídeo a enchê-la: o que a barra das horas (do sistema) tapa em cima.
    var windowTop: CGFloat {
        get { self[WindowTopKey.self] }
        set { self[WindowTopKey.self] = newValue }
    }
}

/// As medidas do ecrã todo (com as margens seguras lá dentro) e onde fica o vídeo em cada sítio.
struct PadFrame {
    static let menu: CGFloat = 236
    static let rail: CGFloat = 76

    let screen: CGSize
    let insets: EdgeInsets
    /// A largura do menu que fica ao lado do canal em grande (só num computador: no iPad abre-se por cima dele).
    var docked: CGFloat = 0

    /// O que sobra para o canal e a lista.
    private var room: CGFloat { screen.width - docked }

    /// Deitado: a lista dos canais fica ao lado do vídeo. Ao alto, por baixo. (Uma janela de computador pode ser larga e muito
    /// baixa: com a lista por baixo não sobrava nada para ela.)
    var beside: Bool { room > screen.height && room >= (docked > 0 ? 620 : 900) }
    /// Há espaço para o menu inteiro; senão ficam só os ícones. (Conta-se o ecrã todo: a largura do menu depende disto.)
    var roomForMenu: Bool { screen.width > screen.height && screen.width >= 1000 }

    /// A altura que o vídeo grande pode ter: por baixo fica o programa. Num computador há mais ecrã para ele.
    private var tallest: CGFloat { screen.height * (docked > 0 ? 0.7 : 0.64) }

    /// A lista ao lado do vídeo. Numa janela de computador muito larga, é ela que fica com o que o vídeo não enche, em vez
    /// de duas barras pretas.
    private var list: CGFloat {
        let usual = min(400, max(docked > 0 ? 270 : 330, (room * 0.32).rounded()))
        return docked > 0 ? min(520, max(usual, room - tallest * 16 / 9)) : usual
    }

    /// O vídeo grande, com a lista ao lado ou por baixo.
    var video: CGRect {
        let width = beside ? room - list : room
        return CGRect(x: docked, y: insets.top, width: width, height: min(width * 9 / 16, tallest).rounded())
    }

    var full: CGRect { CGRect(origin: .zero, size: screen) }

    /// O mini-leitor, num dos cantos. [menu]: a largura do menu à vista. [lift]: o que está em baixo e não se deve tapar.
    func mini(left: Bool, top: Bool, menu: CGFloat, lift: CGFloat) -> CGRect {
        let width: CGFloat = beside ? 304 : 272, height = width * 9 / 16
        return CGRect(x: left ? menu + 18 : screen.width - width - 18,
                      y: top ? insets.top + 12 : screen.height - max(insets.bottom, 18) - 4 - height - lift, width: width, height: height)
    }
}

struct PadMain: View {
    private enum Menu { case hidden, icons, full }

    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.played) private var played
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

    @State private var menuOpen = false
    @State private var addingList = false
    @State private var addingChannel = false
    /// De onde se veio para o canal: o botão de encolher volta para lá.
    @State private var back = PadPage.home
    /// O programa aberto em baixo no guia: o mini-leitor sobe, para não o tapar.
    @State private var guideBar = false
    @State private var miniDrag = CGSize.zero
    @State private var miniLeft = UserDefaults.standard.bool(forKey: "pad_mini_left")
    @State private var miniTop = UserDefaults.standard.bool(forKey: "pad_mini_top")
    /// Num computador procura-se na faixa de cima da janela: o texto, e a página onde se estava.
    @State private var searching = ""
    @State private var beforeSearch = PadPage.home

    private var page: PadPage {
        switch tab {
        case .tv:
            if !stopped, !home { return .watch }
            return homeGroup.map(PadPage.group) ?? .home
        case .guide: return .guide
        case .favorites: return .favorites
        case .recordings: return .recordings
        case .search: return .search
        case .menu: return .settings
        }
    }

    private func open(_ next: PadPage) {
        // A última imagem do canal, para o cartão "Continuar" do início.
        if page == .watch, next != .watch { LastPictures.shared.keep(model) }
        if next != .search { searching = "" } else if page != .search { beforeSearch = page }
        menuOpen = false
        expanded = false
        switch next {
        case .watch:
            // No menu de um computador, sem nenhum canal a dar: abre-se o último.
            if stopped, let current = model.current {
                model.play(current, from: model.groupId)
                played()
            } else {
                (tab, home) = (.tv, false)
            }
        case .home: (tab, home, homeGroup) = (.tv, true, nil)
        case .group(let id): (tab, home, homeGroup) = (.tv, true, id)
        case .guide: tab = .guide
        case .favorites: tab = .favorites
        case .recordings: tab = .recordings
        case .search: tab = .search
        case .settings: tab = .menu
        }
    }

    /// O menu à vista em cada página: inteiro quando há espaço, só os ícones no guia (a grelha precisa da largura) e ao
    /// alto, nenhum com o canal em grande (abre-se por cima dele). Num computador está sempre à vista: há espaço, e com o
    /// rato fica à mão.
    private func menu(_ f: PadFrame) -> Menu {
        if page == .watch, !Desktop.on { return .hidden }
        let whole = page != .guide && page != .watch || Desktop.on && f.screen.width >= 1240
        return f.roomForMenu && whole ? .full : .icons
    }

    private func menuWidth(_ f: PadFrame) -> CGFloat {
        switch menu(f) {
        case .hidden: 0
        case .icons: PadFrame.rail
        case .full: PadFrame.menu
        }
    }

    private func measures(_ geo: GeometryProxy) -> PadFrame {
        let i = geo.safeAreaInsets
        var frame = PadFrame(screen: CGSize(width: geo.size.width + i.leading + i.trailing, height: geo.size.height + i.top + i.bottom), insets: i)
        if page == .watch { frame.docked = menuWidth(frame) }
        return frame
    }

    private func miniRect(_ f: PadFrame) -> CGRect {
        f.mini(left: miniLeft, top: miniTop, menu: menuWidth(f), lift: guideBar && page == .guide ? PadGuide.barHeight : 0)
    }

    var body: some View {
        GeometryReader { geo in
            let buttons = geo.windowButtons, frame = measures(geo)
            // O espaço que as páginas deixam no fim, para o mini-leitor não tapar as últimas linhas.
            let room = !stopped && page != .watch && !miniTop ? miniRect(frame).height + 24 : 0
            ZStack(alignment: .topLeading) {
                HStack(spacing: 0) {
                    if menu(frame) != .hidden {
                        side(compact: menu(frame) == .icons).frame(width: menuWidth(frame))
                    }
                    // O guia trata do espaço dele: o programa aberto fica mesmo em baixo.
                    content(frame, room)
                        // (No macOS, um vazio por cima das linhas ficava-lhes com os cliques.)
                        .safeAreaInset(edge: .bottom, spacing: 0) { Color.clear.frame(height: page == .guide ? 0 : room).allowsHitTesting(false) }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                if Desktop.on, !(page == .watch && expanded) {
                    DesktopStrip(text: Binding(get: { searching }, set: search), results: page == .search,
                                 onLeave: { search(""); if page == .search { open(beforeSearch) } })
                        .padding(.leading, menuWidth(frame))
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                        .ignoresSafeArea(edges: .top)
                }
                if !stopped { stage(frame, buttons) }
                ZStack(alignment: .leading) {
                    if menuOpen {
                        Color.black.opacity(0.55).ignoresSafeArea()
                            .onTapGesture { menuOpen = false }
                            .transition(.opacity)
                        side(compact: false).frame(width: PadFrame.menu + 24)
                            .transition(.move(edge: .leading))
                    }
                }
                .animation(.smooth(duration: 0.28), value: menuOpen)
            }
            .environment(\.windowButtons, buttons)
        }
        // O teclado (na procura) não encolhe o ecrã todo: o mini-leitor saltava.
        .ignoresSafeArea(.keyboard)
        .foregroundStyle(Theme.text)
        .sheet(isPresented: $addingList) { PlaylistFormPage { addingList = false } }
        .sheet(isPresented: $addingChannel) {
            PhoneSecondPicker(slot: nil) { content, channel, group in
                model.openExtra(content, channel, groupId: group)
                addingChannel = false
            } onClose: { addingChannel = false }
        }
        .desktopFullScreen($expanded)
        // Outra lista (o menu troca-a em qualquer página): o grupo aberto era da anterior.
        .onChange(of: model.content?.playlist.id) { _, _ in homeGroup = nil }
        .onChange(of: page) { old, new in
            if new == .watch { back = old } else { expanded = false }
            if new != .search { searching = "" }
        }
        // A imagem do cartão "Continuar": uns segundos depois de abrir, e de vez em quando.
        .task(id: "\(stopped)|\(model.current?.key ?? "")") {
            guard !stopped else { return }
            try? await Task.sleep(for: .seconds(8))
            while !Task.isCancelled {
                LastPictures.shared.keep(model)
                try? await Task.sleep(for: .seconds(90))
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .inactive, !stopped { LastPictures.shared.keep(model) }
        }
    }

    private func side(compact: Bool) -> some View {
        PadSide(compact: compact, page: page, onOpen: open,
                onLockedGroup: { menuOpen = false; onLockedGroup($0) },
                onSports: { menuOpen = false; onSports() },
                onAddList: { menuOpen = false; addingList = true },
                onExpand: { menuOpen = true })
    }

    /// O que se escreve na faixa de cima (só num computador): abre a página dos resultados.
    private func search(_ text: String) {
        if !text.isEmpty, page != .search { open(.search) }
        searching = text
    }

    /// Fecha tudo o que está a dar (o X do mini-leitor).
    private func stop() {
        LastPictures.shared.keep(model)
        stopped = true
        focus = nil
        model.closeExtras()
        model.player.stop()
    }

    // MARK: O vídeo

    private func stage(_ f: PadFrame, _ buttons: CGSize) -> some View {
        let place: VideoPane.Place = page == .watch ? (expanded ? .full : .page) : .mini
        let mini = place == .mini
        let rect = mini ? miniRect(f) : (place == .full ? f.full : f.video)
        let shape = RoundedRectangle(cornerRadius: mini ? 14 : 0, style: .continuous)
        return VideoPane(place: place, focus: $focus, onGuide: { epgFor = model.current },
                         onExpand: { expanded.toggle() }, onMenu: Desktop.on ? nil : { menuOpen = true }, onMinimize: { open(back) })
            .environment(\.windowTop, buttons != .zero && place == .full && !Desktop.on ? f.insets.top : 0)
            // Num computador os botões da janela estão por cima do menu: só tapam o vídeo quando ele a enche.
            .environment(\.windowButtons, Desktop.on && place != .full ? .zero : buttons)
            .allowsHitTesting(!mini)
            .overlay(alignment: .topLeading) {
                if place == .page { PhoneRecBadge().padding(.top, 52).padding(.leading, 4) }
            }
            .overlay { if mini { PadMini(focus: focus, onOpen: { open(.watch) }, onClose: stop) } }
            .frame(width: rect.width, height: rect.height)
            .clipShape(shape)
            // A sombra é de uma forma à parte: a do vídeo refazia-se a cada imagem.
            .background { if mini { shape.fill(Color.black).shadow(color: .black.opacity(0.65), radius: 20, y: 8) } }
            .overlay { if mini { shape.strokeBorder(Color.white.opacity(0.14), lineWidth: 1).allowsHitTesting(false) } }
            .gesture(moveMini(f, rect), including: mini ? .all : .subviews)
            .offset(x: rect.minX + miniDrag.width, y: rect.minY + miniDrag.height)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .ignoresSafeArea()
            .animation(.smooth(duration: 0.38), value: place)
            .animation(.smooth(duration: 0.3), value: guideBar)
    }

    /// Arrastar o mini-leitor leva-o para o canto mais perto de onde se largou.
    private func moveMini(_ f: PadFrame, _ rect: CGRect) -> some Gesture {
        DragGesture(minimumDistance: 8, coordinateSpace: .global)
            .onChanged { miniDrag = $0.translation }
            .onEnded { v in
                let x = rect.midX + v.predictedEndTranslation.width, y = rect.midY + v.predictedEndTranslation.height
                withAnimation(.snappy(duration: 0.32)) {
                    miniLeft = x < (f.screen.width + menuWidth(f)) / 2
                    miniTop = y < f.screen.height / 2
                    miniDrag = .zero
                }
                UserDefaults.standard.set(miniLeft, forKey: "pad_mini_left")
                UserDefaults.standard.set(miniTop, forKey: "pad_mini_top")
            }
    }

    // MARK: As páginas

    @ViewBuilder private func content(_ f: PadFrame, _ room: CGFloat) -> some View {
        switch page {
        case .watch:
            PadWatch(frame: f, focus: $focus, epgFor: $epgFor, onOption: onOption, onAdd: { addingChannel = true })
        case .home:
            PadHome(epgFor: $epgFor, playing: !stopped, onOpen: open)
        case .group(let id):
            PadGroup(id: id, epgFor: $epgFor)
        case .guide:
            PadGuide(epgFor: $epgFor, barOpen: $guideBar, narrow: !f.beside, room: room)
        case .favorites:
            PhoneFavorites(epgFor: $epgFor).padding(.horizontal, 10).padding(.top, 14)
        case .recordings:
            PhoneRecordings(page: true)
        case .search:
            PhoneSearch(epgFor: $epgFor, typed: Desktop.on ? $searching : nil) { open(.group($0)) }.padding(.horizontal, 10).padding(.top, 14)
        case .settings:
            MenuTab(pad: true)
        }
    }
}

// MARK: Mini-leitor

/// Os botões do mini-leitor do iPad. Tocar abre o canal em grande; arrastar muda-o de canto (ver PadMain).
private struct PadMini: View {
    @Environment(AppModel.self) private var model
    let focus: Int?
    let onOpen: () -> Void
    let onClose: () -> Void

    var body: some View {
        let extra = focus.flatMap { e in model.extras.first { $0.engine == e } }
        let player = extra.map { model.player(of: $0) } ?? model.player
        let channel = extra?.channel ?? model.current
        ZStack {
            LinearGradient(stops: [.init(color: .black.opacity(0.35), location: 0), .init(color: .clear, location: 0.35),
                                   .init(color: .clear, location: 0.5), .init(color: .black.opacity(0.78), location: 1)],
                           startPoint: .top, endPoint: .bottom)
            if player.state == .failed {
                Image(systemName: "exclamationmark.triangle.fill").font(.title2).foregroundStyle(Theme.warning)
            } else if player.state == .opening || (player.state == .playing && !player.hasPicture && !model.isRadio) {
                ProgressView().tint(.white)
            }
            VStack(spacing: 0) {
                HStack {
                    Spacer()
                    button("xmark", 13, onClose).accessibilityLabel(model.strings.r("close"))
                }
                Spacer(minLength: 0)
                HStack(alignment: .bottom, spacing: 8) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(channel?.name ?? "").font(.goat(size: 14, weight: .bold)).lineLimit(1)
                        // O programa muda com as horas, sem mais nada mudar.
                        if extra == nil {
                            TimelineView(.periodic(from: .now, by: 30)) { _ in
                                if let title = model.currentProgramme {
                                    Text(title).font(.goat(size: 12)).foregroundStyle(Theme.textDim).lineLimit(1)
                                }
                            }
                        }
                    }
                    .padding(.bottom, 10)
                    Spacer(minLength: 0)
                    if extra == nil {
                        button(model.player.paused || model.remoteStopped ? "play.fill" : "pause.fill", 15) {
                            if model.remoteStopped { model.remotePlay() } else { model.player.togglePause() }
                        }
                    }
                }
                .padding(.leading, 12)
            }
        }
        .foregroundStyle(.white)
        .contentShape(Rectangle())
        .onTapGesture(perform: onOpen)
    }

    private func button(_ symbol: String, _ size: CGFloat, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.system(size: size, weight: .bold))
                .frame(width: 32, height: 32)
                .background(Color.black.opacity(0.5), in: Circle())
                .padding(7)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

// MARK: Menu

/// O menu à esquerda: as páginas, os grupos com quantos canais têm e, em baixo, a lista em uso (toca-se para mudar).
struct PadSide: View {
    @Environment(AppModel.self) private var model
    /// Só os ícones (no guia e ao alto); o de cima abre o menu inteiro.
    let compact: Bool
    let page: PadPage
    let onOpen: (PadPage) -> Void
    let onLockedGroup: (ChannelGroup) -> Void
    let onSports: () -> Void
    let onAddList: () -> Void
    let onExpand: () -> Void
    @Environment(\.windowButtons) private var windowButtons

    var body: some View {
        let s = model.strings
        VStack(alignment: compact ? .center : .leading, spacing: 3) {
            if compact {
                Button(action: onExpand) {
                    Image(systemName: "sidebar.left").font(.system(size: 20, weight: .medium)).foregroundStyle(Theme.textDim)
                        .frame(width: 50, height: 46).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(s.r("groups"))
                .padding(.bottom, 12)
            } else {
                // (Num computador, por cima do menu estão os botões da janela.)
                if !Desktop.on { BrandMark(scale: 0.25).padding(.leading, 12).padding(.bottom, 14) }
            }
            item(.home, s.r("home_screen"), "house")
            // Num computador o menu fica ao lado do canal, e a procura está na faixa de cima.
            if Desktop.on { item(.watch, s.r("search_channels"), "tv") }
            item(.guide, s.t("TV guide", "Guia TV"), "calendar")
            item(.favorites, s.r("favorites"), "star")
            item(.recordings, s.r("recordings"), "record.circle", dot: model.recordings.active.isEmpty ? nil : Color.red)
            if !Desktop.on { item(.search, s.r("search"), "magnifyingglass") }
            if SportsEngine.enabled {
                Button(action: onSports) { label(s.r("sports_hub"), "sportscourt", on: false, dot: nil) }.buttonStyle(.plain)
            }
            // Há versão nova: as Definições dizem onde a ir buscar.
            item(.settings, s.r("settings"), "gearshape", dot: model.updateVersion == nil ? nil : Theme.sky)
            if compact {
                Spacer(minLength: 0)
            } else {
                Text(s.r("groups").capitals).font(.goat(size: 12, weight: .bold)).tracking(0.8).foregroundStyle(Theme.textFaint)
                    .padding(.horizontal, 13).padding(.top, 16).padding(.bottom, 4)
                groups
                playlist
            }
        }
        .padding(.horizontal, 13).padding(.top, Desktop.on ? 10 : (compact ? 10 : 16) + windowButtons.height).padding(.bottom, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: compact ? .top : .topLeading)
        .background(PadTheme.side.ignoresSafeArea())
        .overlay(alignment: .trailing) { Rectangle().fill(PadTheme.line).frame(width: 1).ignoresSafeArea() }
        .foregroundStyle(Theme.text)
    }

    private func item(_ target: PadPage, _ title: String, _ icon: String, dot: Color? = nil) -> some View {
        Button { onOpen(target) } label: { label(title, icon, on: page == target, dot: dot) }
            .buttonStyle(.plain)
            .accessibilityLabel(title)
    }

    private func label(_ title: String, _ icon: String, on: Bool, dot: Color?) -> some View {
        HStack(spacing: 13) {
            Image(systemName: on && !["magnifyingglass", "calendar"].contains(icon) ? icon + ".fill" : icon)
                .font(.system(size: compact ? 20 : 17, weight: .medium))
                .frame(width: 24)
                .overlay(alignment: .topTrailing) {
                    if let dot { Circle().fill(dot).frame(width: 8, height: 8).offset(x: 3, y: -3) }
                }
            if !compact {
                Text(title).font(.goat(size: 16, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.8)
                Spacer(minLength: 0)
            }
        }
        .foregroundStyle(on ? Theme.text : Theme.textDim)
        .padding(.horizontal, compact ? 0 : 12)
        .frame(width: compact ? 50 : nil, height: compact ? 48 : 44)
        .background(on ? PadTheme.raised : .clear, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .contentShape(Rectangle())
    }

    /// Os grupos da lista (os Favoritos já estão em cima e os Recentes no início).
    private var groups: some View {
        ScrollView(showsIndicators: false) {
            LazyVStack(spacing: 1) {
                ForEach(model.groups.filter { $0.id != SpecialCategory.recent && $0.id != SpecialCategory.favorites }, id: \.id) { g in
                    let locked = model.isGroupLocked(g.id)
                    let on = page == .group(g.id)
                    Button {
                        if locked { onLockedGroup(g) } else { onOpen(.group(g.id)) }
                    } label: {
                        HStack(spacing: 8) {
                            Text(g.name).font(.goat(size: 15, weight: .semibold)).lineLimit(1)
                                .foregroundStyle(on ? Theme.text : Theme.textDim)
                            Spacer(minLength: 0)
                            if locked {
                                Image(systemName: "lock.fill").font(.caption).foregroundStyle(Theme.textFaint)
                            } else {
                                Text(verbatim: "\(model.channels(in: g.id).count)").font(.goat(size: 13)).monospacedDigit().foregroundStyle(Theme.textFaint)
                            }
                        }
                        .padding(.horizontal, 13).frame(height: 38)
                        .background(on ? PadTheme.raised : .clear, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.bottom, 8)
        }
    }

    /// A lista em uso: tocar mostra as outras.
    private var playlist: some View {
        PlaylistMenu(onAdd: onAddList) {
            HStack(spacing: 11) {
                Image(systemName: "list.bullet").font(.system(size: 16, weight: .medium)).frame(width: 24)
                Text(model.content?.playlist.name ?? model.strings.r("playlists")).font(.goat(size: 15, weight: .semibold)).lineLimit(1)
                Spacer(minLength: 0)
                Image(systemName: "chevron.up.chevron.down").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.textFaint)
            }
            .foregroundStyle(Theme.textDim)
            .padding(.horizontal, 12).frame(height: 48)
            .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .contentShape(Rectangle())
        }
    }
}
