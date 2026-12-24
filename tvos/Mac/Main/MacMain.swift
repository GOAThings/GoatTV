import GoatCore
import SwiftUI

/*
 * O ecrã principal da GoatTV no Mac, no lugar do PadMain do iPad e com o mesmo nome (é o PhoneMain que o abre): o menu à esquerda,
 * a página ao lado, com a procura em cima, e o vídeo. O vídeo é sempre a mesma vista, por cima das páginas: ao lado da lista, a
 * encher o ecrã ou no mini-leitor só muda de tamanho e de sítio, por isso não pára nem pisca ao mudar de página.
 */

/// O que está à direita do menu.
enum PadPage: Hashable { case watch, home, group(String), guide, favorites, recordings, search, settings }

private struct WindowButtonsKey: EnvironmentKey {
    static let defaultValue = CGSize.zero
}

private struct WindowTopKey: EnvironmentKey {
    static let defaultValue: CGFloat = 0
}

extension EnvironmentValues {
    /// O espaço dos três botões redondos da janela, no canto de cima à esquerda (zero em ecrã inteiro).
    var windowButtons: CGSize {
        get { self[WindowButtonsKey.self] }
        set { self[WindowButtonsKey.self] = newValue }
    }

    /// (Só numa janela do iPad: o que a barra das horas tapa.)
    var windowTop: CGFloat {
        get { self[WindowTopKey.self] }
        set { self[WindowTopKey.self] = newValue }
    }
}

/// As medidas da janela, em pontos, e onde fica o vídeo em cada sítio.
struct PadFrame {
    static let menu: CGFloat = 216
    static let rail: CGFloat = 68

    let screen: CGSize
    /// A largura do menu ao lado da página.
    var docked: CGFloat = 0

    /// O que sobra para o canal e a lista.
    private var room: CGFloat { screen.width - docked }
    /// A lista dos canais fica ao lado do vídeo; numa janela muito alta e estreita, por baixo.
    var beside: Bool { room > screen.height && room >= 620 }
    /// Há espaço para o menu inteiro; senão ficam só os ícones.
    var roomForMenu: Bool { screen.width >= 1000 }

    private var tallest: CGFloat { screen.height * 0.7 }

    /// A lista ao lado do vídeo. Numa janela muito larga, é ela que fica com o que o vídeo não enche, em vez de duas barras pretas.
    private var list: CGFloat { min(520, max(min(400, max(270, (room * 0.32).rounded())), room - tallest * 16 / 9)) }

    var video: CGRect {
        let width = beside ? room - list : room
        return CGRect(x: docked, y: Desktop.bar, width: width, height: min(width * 9 / 16, tallest).rounded())
    }

    var full: CGRect { CGRect(origin: .zero, size: screen) }

    /// O mini-leitor, num dos cantos. [lift]: o que está em baixo e não se deve tapar.
    func mini(left: Bool, top: Bool, lift: CGFloat) -> CGRect {
        let width: CGFloat = screen.width >= 1000 ? 304 : 272, height = width * 9 / 16
        return CGRect(x: left ? docked + 18 : screen.width - width - 18, y: top ? Desktop.bar + 8 : screen.height - 22 - height - lift, width: width, height: height)
    }
}

struct PadMain: View {
    @Environment(AppModel.self) private var model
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

    /// O menu inteiro por cima da página, quando ao lado dela só há os ícones.
    @State private var menuOpen = false
    @State private var addingList = false
    @State private var addingChannel = false
    /// De onde se veio para o canal: o botão de encolher volta para lá.
    @State private var back = PadPage.home
    /// O último grupo aberto: é o que o "Canais" do menu mostra.
    @State private var lastGroup: String?
    /// O programa aberto em baixo no guia: o mini-leitor sobe, para não o tapar.
    @State private var guideBar = false
    @State private var miniDrag = CGSize.zero
    @State private var miniLeft = UserDefaults.standard.bool(forKey: "pad_mini_left")
    @State private var miniTop = UserDefaults.standard.bool(forKey: "pad_mini_top")
    /// O que se escreveu na procura, e a página onde se estava.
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
        // A última imagem do canal, para o início.
        if page == .watch, next != .watch { LastPictures.shared.keep(model) }
        if next != .search { searching = "" } else if page != .search { beforeSearch = page }
        menuOpen = false
        expanded = false
        switch next {
        case .watch:
            // Sem nenhum canal a dar, abre-se o último.
            if stopped, let current = model.current {
                model.play(current, from: model.groupId)
                played()
            } else {
                (tab, home) = (.tv, false)
            }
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

    /// O menu fica inteiro ao lado das páginas quando há espaço, e só com os ícones ao lado do canal.
    private func compact(_ screen: CGSize) -> Bool { page == .watch || !PadFrame(screen: screen).roomForMenu }

    private func measures(_ geo: GeometryProxy) -> PadFrame {
        let i = geo.safeAreaInsets
        let screen = CGSize(width: geo.size.width + i.leading + i.trailing, height: geo.size.height + i.top + i.bottom)
        return PadFrame(screen: screen, docked: compact(screen) ? PadFrame.rail : PadFrame.menu)
    }

    private func miniRect(_ f: PadFrame) -> CGRect {
        f.mini(left: miniLeft, top: miniTop, lift: guideBar && page == .guide ? PadGuide.barHeight : 0)
    }

    var body: some View {
        GeometryReader { geo in
            let buttons = geo.windowButtons, frame = measures(geo)
            // O espaço que as páginas deixam no fim, para o mini-leitor não tapar as últimas linhas.
            let room = !stopped && page != .watch && !miniTop ? miniRect(frame).height + 24 : 0
            ZStack(alignment: .topLeading) {
                HStack(spacing: 0) {
                    side(compact: compact(frame.screen)).frame(width: frame.docked)
                    // O guia trata do espaço dele: o programa aberto fica mesmo em baixo.
                    content(frame, room)
                        .pageRoom(page == .guide ? 0 : room)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                if !(page == .watch && expanded) {
                    DesktopStrip(text: Binding(get: { searching }, set: search), results: page == .search,
                                 onLeave: { search(""); if page == .search { open(beforeSearch) } })
                        .padding(.leading, frame.docked)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                        .ignoresSafeArea(edges: .top)
                }
                if !stopped { stage(frame, buttons) }
                if !(page == .watch && expanded) { overMenu }
            }
            .environment(\.windowButtons, buttons)
        }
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
        .onChange(of: model.content?.playlist.id) { _, _ in (homeGroup, lastGroup) = (nil, nil) }
        .onChange(of: page) { old, new in
            if new == .watch { back = old } else { expanded = false }
            if new != .search { searching = "" }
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

    private func side(compact: Bool) -> some View {
        MacSide(compact: compact, page: page, onOpen: open, onChannels: openChannels,
                onLockedGroup: { menuOpen = false; onLockedGroup($0) },
                onSports: { menuOpen = false; onSports() },
                onAddList: { menuOpen = false; addingList = true },
                onHover: { if compact, $0 { menuOpen = true } })
    }

    /// O menu inteiro por cima da página: abre com o rato nos ícones e fecha quando ele sai.
    private var overMenu: some View {
        ZStack(alignment: .leading) {
            if menuOpen {
                side(compact: false)
                    .frame(width: PadFrame.menu)
                    .background(Theme.sheet.ignoresSafeArea())
                    .shadow(color: .black.opacity(0.45), radius: 24, x: 6)
                    .onHover { if !$0 { menuOpen = false } }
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
        return VideoPane(place: place, focus: $focus, onGuide: { epgFor = model.current }, onExpand: { expanded.toggle() }, onMinimize: { open(back) })
            // Os botões da janela estão por cima do menu: só tapam o vídeo quando ele a enche.
            .environment(\.windowButtons, place == .full ? buttons : .zero)
            .allowsHitTesting(!mini)
            .overlay(alignment: .topLeading) {
                if place == .page { PhoneRecBadge().padding(.top, 52).padding(.leading, 4) }
            }
            .overlay { if mini { MacMini(focus: focus, onOpen: { open(.watch) }, onClose: stop) } }
            .frame(width: rect.width, height: rect.height)
            .clipShape(shape)
            // A sombra é de uma forma à parte: a do vídeo refazia-se a cada imagem.
            .background { if mini { shape.fill(Color.black).shadow(color: .black.opacity(0.45), radius: 20, y: 8) } }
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
                    miniLeft = x < (f.screen.width + f.docked) / 2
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
            PadGuide(epgFor: $epgFor, barOpen: $guideBar, narrow: f.screen.width < 1000, room: room)
        case .favorites:
            PhoneFavorites(epgFor: $epgFor).padding(.horizontal, 6).padding(.top, 6)
        case .recordings:
            PhoneRecordings(page: true)
        case .search:
            PhoneSearch(epgFor: $epgFor, typed: $searching) { open(.group($0)) }.padding(.horizontal, 6).padding(.top, 6)
        case .settings:
            MenuTab(pad: true)
        }
    }
}
