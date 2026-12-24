import GoatCore
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// Email mascarado para o ecrã ("a••••••@exemplo.com"), como no resto da GoatTV.
private func phoneMaskEmail(_ email: String) -> String {
    guard let at = email.firstIndex(of: "@"), at > email.startIndex, let first = email.first else { return email }
    return "\(first)••••••\(email[at...])"
}

private var cardFill: Color { Theme.ink.opacity(0.08) }
private let cardShape = RoundedRectangle(cornerRadius: TouchCorners.rest.own(18), style: .continuous)

private let listShape = RoundedRectangle(cornerRadius: TouchCorners.rest.own(12), style: .continuous)
private var selectedFill: Color { Theme.sky.opacity(0.13) }

private let timeFormatter: DateFormatter = {
    let formatter = DateFormatter()
    formatter.dateFormat = "HH:mm"
    return formatter
}()

private func phoneTime(_ ms: Int64) -> String {
    timeFormatter.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
}

struct PhoneRoot: View {
    @Environment(AppModel.self) private var model
    /// A abertura (o logo animado) só passa uma vez, ao abrir a app.
    @State private var introDone = false
    /// A IPA descarregada pela folha de versão nova, para a folha de partilha.
    @State private var sharedIPA: DownloadedIPA?
    /// O menu que sai de uma linha (um canal): um só para todas.
    @State private var rows = RowMenu()

    /// Durante a abertura, e por trás do logótipo a carregar, os avisos esperam.
    private var quiet: Bool {
        switch model.screen {
        case .starting, .loading: return true
        default: return !introDone
        }
    }

    var body: some View {
        ZStack {
            RootBackdrop()
            switch model.screen {
            case .starting:
                GoatLogoView(intro: false).environment(\.layoutDirection, .leftToRight)
            case .loading(let name):
                // O mesmo logo da abertura, no mesmo sítio, com o que se está a carregar por baixo.
                GoatLogoView(intro: false, message: name.isEmpty ? nil : model.strings.loading(name))
                    .environment(\.layoutDirection, .leftToRight)
            case .welcome:
                PhoneWelcome()
            case .newPlaylist:
                PlaylistFormPage { model.leaveNewPlaylist() }.desktopPage()
            case .activation:
                PhoneActivation()
            case .player:
                PhoneMain()
            case .noPlaylists:
                PhoneError(info: model.strings.errNoPlaylists())
            case .error(let info):
                PhoneError(info: info)
            }
            if !introDone {
                GoatLogoView(intro: true) {
                    withAnimation(.easeOut(duration: 0.45)) { introDone = true }
                }
                .environment(\.layoutDirection, .leftToRight)
                .transition(.opacity)
                // Ao sair, o SwiftUI punha-a por baixo do resto, e ela cortava em vez de se desvanecer.
                .zIndex(1)
            }
            // O menu das linhas (o de um canal, com o dedo parado nele), por baixo só dos avisos.
            RowMenuLayer(rows: rows).zIndex(1.5)
            // Os avisos da app, todos no mesmo sítio; durante a abertura esperam.
            IslandLayer().zIndex(2)
            CrashNotice()
            UpdateNotice { Task { sharedIPA = await PhoneUpdate.downloadIPA() } }
        }
        // Terminou a sessão: as últimas imagens dos canais vão com ela (ver LastPictures).
        .onChange(of: model.screen) { _, screen in
            if screen == .welcome { LastPictures.shared.clear() }
        }
        .sheet(item: $sharedIPA) { ShareSheet(url: $0.url) }
        .environment(rows)
        .onChange(of: quiet, initial: true) { _, quiet in model.island.hush(quiet) }
        // Em árabe está tudo ao contrário (a língua é a da app, e não só a do sistema), menos as letras GOAT TV.
        .environment(\.layoutDirection, model.strings.lang == "ar" ? .rightToLeft : .leftToRight)
    }
}

private struct PhoneWelcome: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let s = model.strings
        let pad = UIDevice.current.userInterfaceIdiom == .pad
        GeometryReader { geo in
        // No iPad as duas escolhas ficam lado a lado, como na TV; no iPhone e numa janela estreita, uma por baixo da outra.
        let beside = pad && geo.size.width >= 700
        let choices = beside ? AnyLayout(HStackLayout(alignment: .top, spacing: 18)) : AnyLayout(VStackLayout(spacing: 14))
        ScrollView {
            VStack(spacing: 14) {
                // O logótipo já diz o nome da app: por baixo dele, só a pergunta.
                BrandMark(scale: beside ? 0.5 : 0.4).padding(.top, pad ? 0 : 30).padding(.bottom, beside ? 26 : 16)
                Text(s.r("welcome_sub")).font(beside ? .title.bold() : .title2.bold()).multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true).padding(.bottom, beside ? 24 : 12)
                choices {
                choice(s.r("welcome_account"), s.r("welcome_account_sub"), badge: s.r("recommended"), model.connectAccount)
                if Desktop.on {
                    choice(s.t("Playlists on this Mac", "Listas neste Mac"), s.t("No account: add Xtream or M3U playlists here. Everything stays on this Mac only.", "Sem conta: adiciona listas Xtream ou M3U aqui. Tudo fica só neste Mac."), model.startLocal)
                } else if pad {
                    choice(s.t("Playlists on this iPad", "Listas neste iPad"), s.t("No account: add Xtream or M3U playlists here. Everything stays on this iPad only.", "Sem conta: adiciona listas Xtream ou M3U aqui. Tudo fica só neste iPad."), model.startLocal)
                } else {
                    choice(s.t("Playlists on this phone", "Listas neste telemóvel"), s.t("No account: add Xtream or M3U playlists here. Everything stays on this phone only.", "Sem conta: adiciona listas Xtream ou M3U aqui. Tudo fica só neste telemóvel."), model.startLocal)
                }
                }
                // Os dois cartões com a mesma altura (a do texto mais longo).
                .fixedSize(horizontal: false, vertical: true)
            }
            .padding(20)
            .padColumn(beside ? 860 : 560)
            // No iPad sobra ecrã: fica ao meio. No iPhone começa em cima.
            .frame(minHeight: pad ? geo.size.height : nil)
        }
        }
    }

    private func choice(_ title: String, _ body: String, badge: String? = nil, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 4) {
                if let badge {
                    Text(badge.capitals).font(.caption2.weight(.semibold)).foregroundStyle(Theme.onAccent)
                        .padding(.horizontal, 8).padding(.vertical, 3)
                        .background(Theme.accent(model.prefs.accent), in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(6), style: .continuous))
                        .padding(.bottom, 6)
                }
                Text(title).font(.goat(.headline)).foregroundStyle(Theme.text)
                Text(body).font(.goat(.subheadline)).foregroundStyle(Theme.textDim).multilineTextAlignment(.leading)
                    // Todas as linhas: ao meio do ecrã do iPad, a altura é dada e a última cortava-se.
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(18)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(cardFill, in: cardShape)
        }
    }
}

private struct PhoneActivation: View {
    @Environment(AppModel.self) private var model
    @State private var copied = false

    var body: some View {
        let s = model.strings
        let a = model.activation
        VStack(spacing: 0) {
            Spacer()
            BrandMark(scale: 0.35).frame(maxWidth: .infinity).padding(.bottom, 28)
            VStack(spacing: 8) {
                Text(s.t("Connect your GOAT account", "Liga a tua conta GOAT")).font(.title2.bold()).multilineTextAlignment(.center)
                Text(s.t("Your playlists, favourites and settings, on every device.", "As tuas listas, favoritos e definições, em todos os dispositivos."))
                    .font(.goat(.subheadline)).foregroundStyle(Theme.textDim).multilineTextAlignment(.center)
            }
            Button {
                guard let code = a.code else { return }
                UIPasteboard.general.string = code
                copied = true
            } label: {
                VStack(spacing: 8) {
                    Text(a.code ?? "······")
                        .font(.goat(size: 42, weight: .bold, design: .monospaced))
                        .minimumScaleFactor(0.6).lineLimit(1)
                        .foregroundStyle(Theme.accent)
                    Label(copied ? s.t("Copied", "Copiado") : s.t("Copy code", "Copiar código"), systemImage: copied ? "checkmark" : "doc.on.doc")
                        .font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 20)
                .background(cardFill, in: cardShape)
            }
            .buttonStyle(.plain)
            .disabled(a.code == nil)
            .padding(.top, 24)
            Group {
                if let error = a.error {
                    Text(error).foregroundStyle(Theme.error)
                } else if let expires = a.expires {
                    TimelineView(.periodic(from: .now, by: 1)) { context in
                        let left = max(0, Int(expires.timeIntervalSince(context.date)))
                        Text(s.r("activate_expires_text", "\(left / 60)").replacingOccurrences(of: "%2$02d", with: String(format: "%02d", left % 60)))
                            .foregroundStyle(Theme.textFaint)
                    }
                } else {
                    ProgressView()
                }
            }
            .font(.goat(.footnote)).multilineTextAlignment(.center).padding(.top, 12).padding(.bottom, 24)
            if let text = a.qrText ?? a.url, let url = URL(string: text.contains("://") ? text : "https://\(text)") {
                Link(destination: url) {
                    Text(s.t("Sign in to approve", "Entrar para aprovar"))
                        .font(.goat(.headline)).foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity).padding(.vertical, 15)
                        .background(Theme.accent(model.prefs.accent), in: cardShape)
                }
                // A página de aprovar também cria a conta (com signup=1 abre já nesse separador).
                if let signup = URL(string: url.absoluteString + (url.query == nil ? "?" : "&") + "signup=1") {
                    Link(destination: signup) {
                        Text(s.r("create_account"))
                            .font(.subheadline.weight(.semibold)).foregroundStyle(Theme.text)
                            .padding(.horizontal, 16).padding(.vertical, 10)
                    }
                    .padding(.top, 4)
                }
                Text(a.url ?? text).font(.goat(.caption1)).foregroundStyle(Theme.textFaint)
            }
            Spacer()
            Button(model.isLocal ? s.r("back_key_name") : s.r("use_without_account")) { model.leaveActivation() }
                .font(.goat(.subheadline)).foregroundStyle(Theme.textDim).padding(.top, 16)
        }
        .padding(24)
        .padColumn(480)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .onChange(of: a.code) { copied = false }
    }
}

/// A lista não carrega, ou ainda não há nenhuma: di-lo a ilha, no meio do ecrã, com o que se pode fazer.
private struct PhoneError: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    @State private var adding = false
    @State private var askingSignOut = false
    @State private var showingSettings = false

    var body: some View {
        Color.clear
            .background { MiddleNotice(key: "load", question: adding || askingSignOut || showingSettings ? nil : question) }
            .sheet(isPresented: $adding) { PlaylistFormPage { adding = false } }
            .sheet(isPresented: $showingSettings) { MenuTab().presentationDetents([.large]) }
            .modifier(SignOutPrompt(isPresented: $askingSignOut))
    }

    private var question: MiddleQuestion {
        let s = model.strings, app = model
        var buttons: [PopButton] = []
        if model.isLocal || model.playlists.isEmpty { buttons.append(PopButton(label: s.r("add_playlist")) { adding = true }) }
        buttons.append(PopButton(label: s.r("retry")) { app.retry() })
        // Como na TV: com listas, as Definições (mudar de lista, editá-la, removê-la); sem conta, ligar uma.
        if !model.playlists.isEmpty { buttons.append(PopButton(label: s.r("settings")) { showingSettings = true }) }
        if model.hasAccount {
            buttons.append(PopButton(label: s.r("logout")) { if app.signOutNeedsPin { askingSignOut = true } else { app.signOut() } })
        } else {
            buttons.append(PopButton(label: s.r("connect_account")) { app.connectAccount() })
        }
        return MiddleQuestion(title: info.title, icon: "exclamationmark.triangle.fill", color: IslandColors.failed, text: info.cause.map { [$0] } ?? [], points: info.fixes,
                              detail: info.detail, buttons: buttons)
    }
}

/// Terminar sessão pede o PIN, quando há um (em todos os botões, como na TV).
private struct SignOutPrompt: ViewModifier {
    @Environment(AppModel.self) private var model
    @Binding var isPresented: Bool

    func body(content: Content) -> some View {
        content.background {
            if isPresented {
                PinNotice(name: model.strings.r("logout"), channel: nil, onClose: { isPresented = false }) { pin in
                    guard model.checkPin(pin) else { return false }
                    isPresented = false
                    model.signOut()
                    return true
                }
            }
        }
    }
}

/// Os separadores. As gravações só são uma página no iPad (no iPhone abrem por cima do início).
enum PhoneTab: String { case tv, guide, favorites, search, menu, recordings }

/// O ecrã principal: abre logo a dar o último canal, com a lista por baixo.
struct PhoneMain: View {
    @Environment(AppModel.self) private var model
    @Environment(\.verticalSizeClass) private var vertical
    @Environment(\.horizontalSizeClass) private var horizontal
    @Environment(\.scenePhase) private var scenePhase
    @State private var tab = PhoneMain.startTab
    @State private var epgFor: Channel?
    /// O ecrã inicial (recentes e grupos), sem nada a dar; o vídeo só aparece quando se escolhe um canal.
    @State private var home = true
    /// Nada a dar (ao abrir no ecrã inicial, ou depois de fechar o mini-leitor).
    @State private var stopped = true
    @State private var homeGroup: String?
    /// A página por trás do canal em grande: a de onde se veio.
    @State private var from = Place()
    @State private var pull = PhonePull()
    /// As duas páginas estão feitas; e a altura da barra dos separadores.
    @State private var prepared = false
    @State private var tabsHeight: CGFloat = 50
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var homePinFor: ChannelGroup?
    /// À espera do PIN de um canal: com ele certo, sai-se do ecrã inicial.
    @State private var afterPin = false
    /// Uma opção do leitor (o áudio, as legendas, o temporizador…), na folha dela.
    @State private var playerOption: PlayerOption?
    /// A folha do "Mais" do leitor, e o que fazer quando ela acabar de sair (ver PhoneMore).
    @State private var more = false
    @State private var afterMore: (() -> Void)?
    /// A escolher um canal para juntar, ou para o lugar do que se diz.
    @State private var picking: PickedPlace?
    /// Quantas vezes se pediu para a lista ir ao canal a dar.
    @State private var toPlaying = 0
    @State private var showRecordings = PhoneMain.startRecordings
    @State private var showSports = false
    /// iPad: o ecrã inteiro é um botão (lá não se roda para o ter).
    @State private var expanded = false
    /// A app está numa janela do iPad (ver windowButtons).
    @State private var windowed = false
    /// O canal extra que se ouve (o leitor dele, ver AppModel.extraPlayers); nil = o principal.
    @State private var focus: Int?
    /// O que se pode fazer quando o canal não abre (di-lo a ilha, por cima da imagem dele).
    @State private var trouble = ChannelTrouble()
    /// Os números do canal, no canto da imagem: quem os pede só diz quais.
    @State private var numbers = ChannelNumbers()
    /// Um programa com lembrete que vai começar.
    @State private var reminder: AppModel.Reminder?

    /// O desenho do iPad (PadMain): só com espaço. Numa janela estreita (Split View) fica o do iPhone.
    private var wide: Bool { Self.isPad && horizontal == .regular && vertical != .compact }
    private static var isPad: Bool { UIDevice.current.userInterfaceIdiom == .pad }

    private struct PickedPlace: Identifiable {
        let slot: Int?
        var id: Int { slot ?? -1 }
    }

    /// O que os botões por cima do vídeo do iPhone mudam fora dele.
    private var actions: PhoneActions {
        PhoneActions(player: PlayerActions(guide: { epgFor = model.current },
                                           search: { tab = .search },
                                           recordings: { showRecordings = true },
                                           option: option,
                                           pick: { picking = PickedPlace(slot: $0) },
                                           guideChannel: { epgFor = $0 },
                                           smallWindow: { SmallWindow.shared.show(model, onBack: {}, onClose: {}) },
                                           fullScreen: fill),
                     back: back,
                     channels: { toPlaying += 1 },
                     more: { more = true })
    }

    /// Uma opção do canal, na folha dela; os números e o teste dele são no canto da imagem.
    private func option(_ option: PlayerOption) {
        switch option {
        case .info: numbers.show()
        case .test: numbers.show(test: true)
        default: playerOption = option
        }
    }

    /// O leitor pequeno volta a ser grande, por cima da página em que se está.
    private func enlarge() {
        // (Das Definições não se vem: lá o canal fecha-se.)
        from = tab == .menu ? Place() : Place(tab: tab, group: homeGroup)
        (tab, home) = (.tv, false)
    }

    /// Sai do ecrã inteiro; ao alto, o canal fica pequeno, por cima da página de onde se veio.
    private func back() {
        guard !filled else {
            fill()
            return pull.go(small: false)
        }
        (tab, home, homeGroup) = (from.tab, true, from.group)
    }

    /// Entra no ecrã inteiro ou sai dele: o iPhone roda, o iPad só muda o tamanho do vídeo.
    private func fill() {
        if Self.isPad { expanded.toggle() } else { PhoneOrientation.force(filled ? .portrait : .landscape) }
    }

    /// O cartão do lembrete: ver o programa (muda de canal) ou ignorar.
    private func answerReminder(_ r: AppModel.Reminder, watch: Bool) {
        model.consumeReminder(r, watch: watch)
        reminder = nil
        if watch { played() }
    }

    /// O canal foi para uma TV ("Enviar para a TV"): para aqui (larga a ligação ao fornecedor) e volta ao ecrã inicial.
    private func sentToTv() {
        stopped = true
        home = true
        homeGroup = nil
        tab = .tv
        model.closeSecond()
        model.player.stop()
    }

    /// Abriu-se um canal: sai do ecrã inicial. Se ele pede o PIN, só depois de o dizer.
    private func played() {
        guard model.channelPin == nil else { return afterPin = true }
        // (Das Definições não: lá o canal fecha-se.)
        if tab != .tv || home { from = tab == .menu ? Place() : Place(tab: tab, group: homeGroup) }
        stopped = false
        home = false
        homeGroup = nil
        tab = .tv
    }

    private static var startRecordings: Bool {
        #if DEBUG
        return UserDefaults.standard.string(forKey: "PhoneTab") == "recordings"
        #else
        return false
        #endif
    }

    private static var startTab: PhoneTab {
        #if DEBUG
        if let t = UserDefaults.standard.string(forKey: "PhoneTab").flatMap(PhoneTab.init) { return t }
        #endif
        return .tv
    }

    /// Nada deve estar a dar. (Num computador a app já está à frente quando lhe pedem um canal de fora: ele começa logo, e não
    /// ao voltar à app, como num telemóvel.)
    private var silent: Bool { stopped && !(Desktop.on && model.openedFromOutside) }

    /// O vídeo no ecrã todo: o iPhone deitado, ou o botão no iPad.
    private var filled: Bool { !stopped && tab == .tv && !home && (vertical == .compact || (Self.isPad && expanded)) }

    @ViewBuilder private var layout: some View {
        if wide {
            PadMain(tab: $tab, home: $home, stopped: $stopped, homeGroup: $homeGroup, expanded: $expanded, focus: $focus, epgFor: $epgFor,
                    onOption: option, onLockedGroup: { homePinFor = $0 }, onSports: { showSports = true })
        } else {
            phone
                .sheet(isPresented: $more, onDismiss: {
                    let next = afterMore
                    afterMore = nil
                    next?()
                }) { moreSheet }
                .sheet(item: $picking) { secondPicker($0.slot) }
        }
    }

    @ViewBuilder private var moreSheet: some View {
        if let channel = model.current {
            PhoneMore(channel: channel, tiles: Tiles(model: model, focus: $focus), actions: actions.player) { next in
                afterMore = next
                more = false
            }
        }
    }

    private func secondPicker(_ slot: Int?) -> some View {
        PhoneSecondPicker(slot: slot) { content, channel, group in
            model.openExtra(content, channel, groupId: group, slot: slot)
            picking = nil
        } onClose: { picking = nil }
    }

    // MARK: O telemóvel

    /// Uma das páginas por trás do canal: o separador e, no da TV, o grupo aberto.
    private struct Place: Equatable {
        var tab = PhoneTab.tv
        var group: String?
    }

    /// Ao alto a imagem do canal está em cima, com a lista por baixo, ou pequena por cima dos separadores; é sempre a mesma, e vai de um sítio ao outro (ver
    /// PhonePull). Deitado, enche o ecrã.
    private var phone: some View {
        let video = tab != .menu && !stopped, big = video && tab == .tv && !home, lying = filled
        return GeometryReader { geo in
            let buttons = geo.windowButtons, high = geo.size.width * 9 / (model.second == nil ? 16 : 8)
            let tall = lying ? geo.size.height : high
            let row = CGRect(x: 8, y: geo.size.height - tabsHeight - 8 - MiniPlayer.height, width: geo.size.width - 16, height: MiniPlayer.height)
            ZStack(alignment: .topLeading) {
                if !lying {
                    // Por trás do canal em grande está a página de onde se veio, já feita: ao puxá-lo para baixo só tem de aparecer.
                    if !big || pull.moving || prepared {
                        page(big ? from : Place(tab: tab, group: homeGroup), room: video, buttons).modifier(PulledBehind(pull: pull, covered: big && !pull.moving))
                    }
                    if big || video && (pull.moving || prepared) {
                        channelPage(high).modifier(PulledPage(pull: pull, bottom: high, covered: !big && !pull.moving))
                    }
                    tabs.frame(maxHeight: .infinity, alignment: .bottom).environment(\.layoutDirection, direction)
                    if video { mini(row, big: big) }
                }
                if video {
                    VideoPane(full: lying, tiles: Tiles(model: model, focus: $focus), actions: actions, pull: pull)
                        .environment(\.layoutDirection, direction)
                        .frame(width: geo.size.width, height: tall)
                        .modifier(PulledPicture(pull: pull))
                        // (Pequena, os toques são da barra dela; com o dedo a puxá-la, ainda são dela.)
                        .allowsHitTesting(big || pull.moving)
                }
                if big, !pull.moving { NumbersLayer(numbers: numbers, player: focus.map { model.extraPlayers[$0] } ?? model.player).environment(\.layoutDirection, direction) }
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            // (Os sítios contam-se da esquerda, em todas as línguas.)
            .environment(\.layoutDirection, .leftToRight)
            .environment(\.windowButtons, buttons)
            .onChange(of: PulledPlaces(size: geo.size, high: tall, row: row, lying: lying, rtl: direction == .rightToLeft), initial: true) { _, places in
                pull.place(big: places.big, little: places.little)
            }
            // A ilha dos avisos fica por cima da imagem grande, e é lá que diz o que se pode fazer quando o canal não abre.
            .onChange(of: big ? CGPoint(x: geo.frame(in: .global).midX, y: geo.frame(in: .global).minY + tall / 2) : nil, initial: true) { _, at in
                model.island.set(middle: at?.x, deep: at?.y)
            }
        }
        .onAppear { pull.snap(small: !big) }
        // De grande a pequena vai sozinha, venha isso de onde vier: o botão de voltar, um separador, um canal que se abriu. Sem nada a dar antes, já lá está.
        .onChange(of: [video, big]) { was, now in
            guard now[0] else { return }
            if was[0] { pull.go(small: !now[1]) } else { pull.snap(small: !now[1]) }
        }
        .onChange(of: still, initial: true) { _, still in pull.still = still }
        // As duas páginas ficam feitas um bocado depois, quando já não há mais nada a acontecer.
        .task(id: video) {
            prepared = false
            guard video else { return }
            try? await Task.sleep(for: .seconds(1.5))
            if !Task.isCancelled { prepared = true }
        }
    }

    /// A barra do leitor pequeno. Puxada para cima, ou com um toque, ele volta a ser grande.
    private func mini(_ row: CGRect, big: Bool) -> some View {
        let up = DragGesture(minimumDistance: PlayerPull.slop, coordinateSpace: .global)
            .onChanged { drag in pull.moved(drag) { down in !down } }
            .onEnded { drag in if pull.dropped(drag, width: .greatestFiniteMagnitude) == false { enlarge() } }
        return MiniPlayer(onOpen: enlarge, onClose: { stopped = true; model.player.stop() })
            .environment(\.layoutDirection, direction)
            .frame(width: row.width).offset(x: row.minX, y: row.minY)
            .modifier(PulledBar(pull: pull, middle: row.midY))
            .gesture(up)
            .allowsHitTesting(!big)
            .accessibilityHidden(big)
    }

    /// Por baixo da imagem grande: o canal e o programa, e a lista.
    private func channelPage(_ high: CGFloat) -> some View {
        VStack(spacing: 0) {
            Color.clear.frame(height: high)
            if let current = model.current { PhoneNow(channel: current) { epgFor = current } }
            ChannelsTab(epgFor: $epgFor, toPlaying: toPlaying)
        }
        .safeAreaInset(edge: .bottom, spacing: 0) { Color.clear.frame(height: tabsHeight) }
        .background { Theme.background.ignoresSafeArea() }
        .environment(\.layoutDirection, direction)
    }

    /// A página de um separador. [room]: deixa lugar no fim para o leitor pequeno.
    private func page(_ at: Place, room: Bool, _ buttons: CGSize) -> some View {
        Group {
            switch at.tab {
            case .tv:
                // (Um grupo que voltou a ficar bloqueado não fica aberto.)
                if let id = at.group, !model.isGroupLocked(id) {
                    VStack(spacing: 0) {
                        ZStack {
                            Text(model.groups.first { $0.id == id }?.name ?? "").font(.goat(.headline)).lineLimit(1).padding(.horizontal, 70)
                            HStack {
                                Button { homeGroup = nil } label: {
                                    HStack(spacing: 2) { Image(systemName: "chevron.backward").font(.body.weight(.semibold)); Text("TV") }
                                        .foregroundStyle(Theme.sky)
                                }
                                Spacer()
                            }
                            .padding(.horizontal, 10)
                        }
                        .padding(.vertical, 10)
                        ChannelList(channels: model.channels(in: id), group: id, epgFor: $epgFor)
                    }
                } else {
                    PhoneHome(
                        onPlay: { channel in
                            model.play(channel, from: channel.key == model.current?.key ? model.groupId : model.groupFor(channel))
                            played()
                        },
                        onGroup: { homeGroup = $0 },
                        onLockedGroup: { homePinFor = $0 },
                        onSearch: { tab = .search },
                        onRecordings: { showRecordings = true },
                        onSports: { showSports = true },
                        onFavorites: { tab = .favorites }
                    )
                }
            case .guide: ChannelsTab(epgFor: $epgFor, guide: true)
            case .favorites: PhoneFavorites(epgFor: $epgFor)
            case .search:
                PhoneSearch(epgFor: $epgFor) { id in
                    tab = .tv
                    home = true
                    homeGroup = id
                }
            case .menu: MenuTab()
            case .recordings: PhoneRecordings(page: true)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // Numa janela do iPad, as páginas começam por baixo dos botões dela (a barra das Definições já os evita).
        .safeAreaInset(edge: .top, spacing: 0) { Color.clear.frame(height: at.tab == .menu ? 0 : buttons.height) }
        // Os separadores, e o leitor pequeno por cima deles.
        .safeAreaInset(edge: .bottom, spacing: 0) { Color.clear.frame(height: tabsHeight + (room ? MiniPlayer.height + 8 : 0)) }
        .environment(\.layoutDirection, direction)
    }

    /// A barra dos separadores, colada ao fundo do ecrã: é uma só, e não se mexe enquanto uma página aparece por trás da outra.
    private var tabs: some View {
        // Tocar em "TV" já na TV volta ao ecrã inicial (o canal continua no leitor pequeno).
        TabRow(tab: Binding(get: { tab }, set: { next in
            // (Do guia para a TV, com um canal a dar, volta-se a ele.)
            if next == .tv, tab != .tv, !home { enlarge() } else { tab = next }
        })) {
            guard $0 == .tv else { return }
            (home, homeGroup) = (true, nil)
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { tabsHeight = $0 }
    }

    /// O ecrã com as folhas e as perguntas dele. (À parte do resto do body: tudo junto era de mais para o compilador.)
    private var screens: some View {
        layout
        .sheet(item: $epgFor) { GuideSheet(channel: $0).environment(\.played, played) }
        .sheet(item: $playerOption) {
            PlayerOptionsSheet(player: focus.map { model.extraPlayers[$0] } ?? model.player, option: $0).environment(\.sentToTv, sentToTv)
        }
        .sheet(isPresented: $showRecordings) { PhoneRecordings().environment(\.played, played) }
        .sheet(isPresented: $showSports) { PhoneSports().environment(\.played, played) }
        // O que se diz na ilha enquanto dura. (Os avisos curtos vêm do modelo.)
        .background {
            TouchNotices(watching: tab == .tv && !home && !stopped && !SmallWindow.shared.open, trouble: trouble, reminder: reminder) { watch in reminder.map { answerReminder($0, watch: watch) } }
                .onChange(of: [PlayerOption.shown(model).contains(.backup), wide, filled], initial: true) { _, now in
                    trouble.onBackup = { playerOption = .backup }
                    trouble.set(backup: now[0])
                    // (Nas janelas largas, ver PadMain.) Ao alto, os canais estão por baixo da imagem.
                    guard !now[1] else { return }
                    trouble.onOthers = {
                        fill()
                        toPlaying += 1
                    }
                    trouble.set(others: now[2])
                }
        }
        .environment(trouble)
        .environment(numbers)
        .environment(\.played, played)
        .environment(\.sentToTv, sentToTv)
        // O PIN de um grupo do ecrã inicial.
        .askPin(for: $homePinFor) { homeGroup = $0.id }
        // Um canal com PIN pedido (lista, guia, lembrete): o PIN, e depois abre (ou, do cadeado, tira-lhe o PIN).
        .background {
            if let request = model.channelPin {
                PinNotice(name: request.channel.name, channel: request.channel, onClose: {
                    model.channelPin = nil
                    afterPin = false
                }) { pin in
                    guard model.unlockChannel(pin, for: request) else { return false }
                    if afterPin {
                        afterPin = false
                        played()
                    }
                    return true
                }
                .id(request.id)
            }
        }
    }

    var body: some View {
        screens
        // Ao abrir: o ecrã inicial, ou (nas Definições) já o último canal.
        .onAppear {
            home = model.prefs.phoneStartup == Prefs.PhoneStartup.home
            stopped = home
            if silent { model.player.stop() }
        }
        // O modelo abre canais sozinho (ao carregar a lista, ao voltar à app): sem nada a dar, ficam fechados.
        .onChange(of: model.zapCount) { _, _ in
            if silent { model.player.stop() }
        }
        // Nas Definições o canal fecha-se (e liberta a ligação); ao sair, volta a dar. No iPad fica no mini-leitor.
        .onChange(of: tab) { old, new in
            guard !wide else { return }
            if new == .menu {
                model.closeSecond()
                model.player.stop()
            } else if old == .menu, !stopped, let current = model.current {
                model.play(current, remember: false)
            }
        }
        // iPad: sair do canal também sai do ecrã inteiro.
        .onChange(of: tab == .tv && !home) { _, watching in
            if !watching { expanded = false }
        }
        // Trocar de lista nas Definições abre outro canal: volta à TV para o ver.
        .onChange(of: model.current?.key) { _, _ in
            if tab == .menu, !wide { tab = .tv }
        }
        // iPad: a janela passou a estreita (ou a larga) nas Definições, e o desenho do iPhone só tem lugar para dois canais.
        .onChange(of: wide) { _, now in
            if !now { while model.extras.count > 1 { model.closeExtra(model.extras.count - 1) } }
            guard tab == .menu, !stopped else { return }
            if now, let current = model.current { model.play(current, remember: false) } else if !now { model.closeSecond(); model.player.stop() }
        }
        // Aberto de fora (notificação, Siri): vai para o canal. Com .task corre também ao aparecer (arranque pela notificação).
        .task(id: model.openedFromOutside) {
            if model.openedFromOutside { played(); model.openedFromOutside = false }
        }
        // O lembrete do cartão já foi tratado de fora (aberto pela notificação): o cartão sai.
        .onChange(of: model.reminders) { _, list in
            if let r = reminder, !list.contains(r) { reminder = nil }
        }
        // Ao voltar à app, o modelo retoma o canal: nas Definições fica fechado.
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active, (tab == .menu && !wide) || stopped else { return }
            Task {
                try? await Task.sleep(for: .milliseconds(200))
                if (tab == .menu && !wide) || stopped { model.player.stop() }
            }
        }
        // Em segundo plano o vídeo já parou: o temporizador deixa de fazer falta (uma rádio, ou o som com "Ouvir em
        // segundo plano", continua, e ele também).
        .onChange(of: scenePhase) { _, phase in
            if phase == .background, model.sleepAt != nil, !model.isRadio, !model.backgroundAudioOn { model.setSleepTimer(nil, announce: false) }
        }
        // Temporizador: ao acabar, para e sai da app. (O último minuto conta-se na ilha.)
        .task(id: model.sleepAt) {
            while let at = model.sleepAt, !Task.isCancelled {
                let left = at.timeIntervalSinceNow
                if left <= 0 {
                    model.sleepNow()
                    return
                }
                try? await Task.sleep(for: .seconds(min(left, 30)))
            }
        }
        .sensoryFeedback(.selection, trigger: model.current?.key)
        // "Ainda estás a ver?" e o ecrã de parado (definição idle_stop).
        .overlay { IdleOverlay() }
        // Numa janela do iPad, a barra das horas é do sistema: escondê-la só levava os botões da janela.
        .onGeometryChange(for: Bool.self) { $0.windowButtons != .zero } action: { windowed = $0 }
        .statusBarHidden(filled && !windowed)
        .persistentSystemOverlays(filled ? .hidden : .automatic)
        .task {
            // Um lembrete de um programa que vai começar.
            while !Task.isCancelled {
                let now = Int64(Date().timeIntervalSince1970 * 1000)
                if reminder == nil, let r = model.dueReminder(now) { reminder = r }
                try? await Task.sleep(for: .seconds(15))
            }
        }
    }
}

/// O que se escolhe no canal a dar, cada um no seu botão.
enum PlayerOption: String, CaseIterable, Identifiable {
    case audio, subtitles, aspect, quality, backup, sleep, background, sendTv, info, teletext, test

    var id: String { rawValue }
    var symbol: String {
        switch self {
        case .audio: "music.note"
        case .subtitles: "captions.bubble"
        case .aspect: "aspectratio"
        case .quality: "slider.horizontal.3"
        case .backup: "arrow.left.arrow.right.circle"
        case .sleep: "moon.fill"
        case .background: "headphones"
        case .sendTv: "tv"
        case .info: "info.circle"
        case .teletext: "doc.plaintext"
        case .test: "stethoscope"
        }
    }
    var key: String {
        switch self {
        case .audio: "audio"
        case .subtitles: "subtitles"
        case .aspect: "aspect"
        case .quality: "hls_quality"
        case .backup: "backup_channel"
        case .sleep: "sleep_timer"
        case .background: "background_audio"
        case .sendTv: "send_to_tv"
        case .info: "stream_info"
        case .teletext: "teletext"
        case .test: "probe_test_channel"
        }
    }

    /// O nome do botão: no Modo TV Pro, o canal de reserva são as fontes do canal.
    @MainActor func title(_ model: AppModel) -> String {
        self == .backup && model.proMode ? model.strings.r("pro_sources") : model.strings.r(key)
    }

    /// Os botões a mostrar: o canal de reserva só no direto, numa lista com reserva (ou, no Modo TV Pro, as fontes); a
    /// qualidade só num HLS com mais de uma; o "Ouvir em segundo plano" não numa rádio nem num computador (já continuam); o
    /// teletexto só num canal que o tem (e não só legendas).
    @MainActor static func shown(_ model: AppModel) -> [PlayerOption] {
        let backup = model.catchup == nil && (model.proMode || model.content.flatMap { model.backupOf($0.playlist.id) } != nil)
        let quality = model.player.hlsQuality.map { !$0.options.isEmpty } ?? false
        let radio = model.isRadio
        let teletext = model.player.teletextPages?.available == true
        return allCases.filter { ($0 != .backup || backup) && ($0 != .quality || quality) && ($0 != .background || !(radio || Desktop.on)) && ($0 != .teletext || teletext) }
    }
}

/// O áudio, as legendas ou o temporizador do canal a dar.
struct PlayerOptionsSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let player: PlayerEngine
    let option: PlayerOption

    var body: some View {
        if option == .backup, let channel = model.current {
            if model.proMode {
                NavigationStack { PhoneProSourcesSheet(channel: channel) }
            } else {
                NavigationStack { PhoneBackupChannelSheet(channel: channel) }
            }
        } else if option == .sendTv {
            PhoneSendToTvSheet()
        } else if option == .teletext {
            PhoneTeletextSheet(player: player)
        } else {
            options
        }
    }

    private var options: some View {
        let s = model.strings
        return NavigationStack {
            List {
                switch option {
                case .audio:
                    let tracks = player.audioTracks
                    if tracks.isEmpty { Text(s.r("no_tracks")).foregroundStyle(Theme.textFaint) }
                    ForEach(tracks, id: \.id) { track in
                        row(track.name, track.id == player.currentAudio) { player.selectAudio(track.id) }
                    }
                case .subtitles:
                    let tracks = player.subtitleTracks
                    if tracks.isEmpty { Text(s.r("no_tracks")).foregroundStyle(Theme.textFaint) }
                    ForEach(tracks, id: \.id) { track in
                        row(track.id < 0 ? s.r("subtitles_off") : track.name, track.id == player.currentSubtitle) { player.selectSubtitle(track.id) }
                    }
                    // O atalho do aspeto das legendas: cada linha passa à opção seguinte, sem fechar.
                    Section(s.r("settings_appearance")) {
                        lookRow("subtitle_size", model.prefs.subtitleSize)
                        lookRow("subtitle_style", model.prefs.subtitleStyle)
                        lookRow("subtitle_position", model.prefs.subtitlePosition)
                    }
                case .aspect:
                    // A proporção da imagem só neste canal (fica na memória dele, ver ChannelMemory); a de todos é nas
                    // Definições, e escolher essa outra vez limpa a do canal.
                    ForEach([Prefs.Aspect.fit, Prefs.Aspect.zoom, Prefs.Aspect.fill], id: \.self) { aspect in
                        row(s.r("aspect_\(aspect)"), aspect == model.channelAspect) { model.setChannelAspect(aspect) }
                    }
                case .quality:
                    // Automático (a definição) ou uma qualidade fixa até mudar de canal; por baixo do Automático, a que dá.
                    if let q = player.hlsQuality, !q.options.isEmpty {
                        Button {
                            player.selectHlsQuality(-1)
                            dismiss()
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(s.r("auto")).foregroundStyle(Theme.text)
                                    if let now = q.label { Text(now).font(.goat(.caption1)).foregroundStyle(Theme.textFaint) }
                                }
                                Spacer()
                                if q.selected < 0 { Image(systemName: "checkmark").foregroundStyle(Theme.sky) }
                            }
                        }
                        ForEach(q.options, id: \.index) { o in
                            row(o.label, o.index == q.selected) { player.selectHlsQuality(o.index) }
                        }
                    } else {
                        Text(s.r("no_tracks")).foregroundStyle(Theme.textFaint)
                    }
                case .backup, .sendTv, .info, .teletext, .test:
                    EmptyView()
                case .background:
                    // Só nesta sessão (até a app fechar); para ficar sempre, nas Definições.
                    Toggle(isOn: Binding(get: { model.backgroundAudioOn }, set: { model.setBackgroundAudioSession($0) })) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(s.r("background_audio")).foregroundStyle(Theme.text)
                            Text(s.r("background_audio_sub")).font(.goat(.caption1)).foregroundStyle(Theme.textFaint)
                        }
                    }
                    .tint(Theme.sky)
                case .sleep:
                    row(s.r("subtitles_off"), model.sleepAt == nil) { model.setSleepTimer(nil) }
                    ForEach([15, 30, 45, 60, 90, 120], id: \.self) { minutes in
                        row("\(minutes) min", false) { model.setSleepTimer(minutes) }
                    }
                }
            }
            .navigationTitle(option == .sleep ? model.sleepAt.map { s.r("sleep_remaining", "\(Int($0.timeIntervalSinceNow / 60) + 1)") } ?? s.r("sleep_timer") : option.title(model))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(s.r("cancel")) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .playerSheet()
    }

    /// Uma linha do aspeto das legendas: mostra a opção escolhida e passa à seguinte.
    private func lookRow(_ key: String, _ current: String) -> some View {
        let s = model.strings
        let options = s.subtitleLookOptions(key)
        let i = options.firstIndex { $0.value == current } ?? 0
        return Button {
            model.setPref(key, .string(options[(i + 1) % options.count].value))
        } label: {
            HStack {
                Text(s.r(key)).foregroundStyle(Theme.text)
                Spacer()
                Text(options[i].label).foregroundStyle(Theme.textFaint)
            }
        }
    }

    private func row(_ title: String, _ checked: Bool, action: @escaping () -> Void) -> some View {
        Button {
            action()
            dismiss()
        } label: {
            HStack {
                Text(title).foregroundStyle(Theme.text)
                Spacer()
                if checked { Image(systemName: "checkmark").foregroundStyle(Theme.sky) }
            }
        }
    }
}

private struct ChannelsTab: View {
    @Environment(AppModel.self) private var model
    @Binding var epgFor: Channel?
    var guide = false
    /// Muda de cada vez que se pede para ir ao canal a dar (ver PhoneActions).
    var toPlaying = 0
    @State private var group: String?
    @State private var pinFor: ChannelGroup?

    var body: some View {
        let groups = model.groups
        let shown = model.shownGroup(group)
        VStack(spacing: 0) {
            ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                // Só os separadores à vista: há listas com centenas de grupos, e montá-los todos parava o ecrã.
                LazyHStack(spacing: 0) {
                    ForEach(groups, id: \.id) { g in
                        let locked = model.isGroupLocked(g.id)
                        let on = g.id == shown
                        Button {
                            if locked { pinFor = g } else { group = g.id }
                        } label: {
                            Text(locked ? "🔒 \(g.name)" : g.name)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(on ? Theme.sky : Theme.textFaint)
                                .padding(.horizontal, 12).padding(.vertical, 8)
                                .background(on ? selectedFill : .clear, in: listShape)
                        }
                        .id(g.id)
                    }
                }
                .padding(.horizontal, 4).padding(.vertical, 8)
            }
            // (Uma LazyHStack fica com a altura toda que lhe derem.)
            .fixedSize(horizontal: false, vertical: true)
            // O grupo em uso fica sempre à vista, mesmo com muitos grupos antes dele.
            .onAppear { proxy.scrollTo(shown, anchor: .center) }
            .onChange(of: shown) { _, id in withAnimation { proxy.scrollTo(id, anchor: .center) } }
            }
            if guide {
                PhoneGuideList(channels: model.channels(in: shown), group: shown, epgFor: $epgFor)
            } else {
                ChannelList(channels: model.channels(in: shown), group: shown, epgFor: $epgFor, toPlaying: toPlaying)
            }
        }
        .onChange(of: toPlaying) { group = nil }
        .askPin(for: $pinFor) { group = $0.id }
    }
}

private struct ChannelList: View {
    @Environment(AppModel.self) private var model
    let channels: [Channel]
    let group: String
    @Binding var epgFor: Channel?
    var toPlaying = 0

    var body: some View {
        if channels.isEmpty {
            Text(model.strings.r("no_channels_in_group")).foregroundStyle(Theme.textFaint)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(channels) { channel in
                            ChannelCard(channel: channel, group: group, epgFor: $epgFor)
                        }
                    }
                    .padding(.horizontal, 6).padding(.bottom, 12)
                }
                // O botão "Canais" do leitor: a lista abre no grupo do canal a dar, e vai a ele.
                .onChange(of: "\(toPlaying)|\(group)") {
                    guard toPlaying > 0, let playing = channels.first(where: { $0.key == model.current?.key }) else { return }
                    withAnimation(.smooth(duration: 0.3)) { proxy.scrollTo(playing.id, anchor: .top) }
                }
            }
        }
    }
}

struct ChannelCard: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let channel: Channel
    let group: String
    /// O programa encontrado na pesquisa, em vez do que está a dar.
    var found: EpgEntry?
    @Binding var epgFor: Channel?
    @Environment(\.played) private var played
    @State private var spot = RowSpot()

    var body: some View {
        let playing = model.current?.key == channel.key
        let time = Int64(Date().timeIntervalSince1970 * 1000)
        let now = found ?? (model.prefs.epgInList ? model.nowNext(for: channel).now : nil)
        Button {
            rows.tap {
                if let found, found.startMs > time {
                    epgFor = channel
                } else {
                    model.play(channel, from: group)
                    played()
                }
            }
        } label: {
            face(now, time, playing: playing, ink: nil)
                .background(playing ? selectedFill : .clear, in: listShape)
                .rowSpot(spot, round: TouchCorners.rest.row)
                .contentShape(listShape)
        }
        .channelMenu(channel, group, from: spot, epgFor: $epgFor) { face(now, time, playing: false, ink: $0) }
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }

    /// O que está escrito na linha. [ink]: no cimo do menu do canal, numa cor.
    private func face(_ now: EpgEntry?, _ time: Int64, playing: Bool, ink: Color?) -> some View {
        let faint = ink?.opacity(0.6) ?? Theme.textFaint
        return HStack(spacing: 14) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 56, height: 38)).holdRing(ink == nil ? spot : RowSpot(), round: 10, color: Theme.text)
            }
            VStack(alignment: .leading, spacing: 3) {
                HStack(alignment: .firstTextBaseline) {
                    Text(channel.name).font(.body.weight(.semibold)).foregroundStyle(ink ?? (playing ? Theme.sky : Theme.text)).lineLimit(1)
                    Spacer(minLength: 8)
                    // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                    if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.footnote).foregroundStyle(faint) }
                    if model.prefs.showNumbers {
                        Text(verbatim: "\(channel.num)").font(.goat(.footnote)).monospacedDigit().foregroundStyle(faint.opacity(0.6))
                    }
                }
                if let now {
                    Text(found == nil ? now.title : "\(phoneTime(now.startMs))  \(now.title)").font(.goat(.footnote)).foregroundStyle(faint).lineLimit(1)
                    if now.startMs <= time {
                        ThinProgress(value: Double(now.progress(now: time)), color: playing ? Theme.sky : (ink ?? Theme.ink).opacity(0.34)).padding(.top, 5)
                    }
                }
            }
        }
        .padding(.horizontal, 10).padding(.vertical, 11)
    }
}

/// A barra do programa a dar: fina, para não pesar em cada linha.
private struct ThinProgress: View {
    let value: Double
    let color: Color

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.ink.opacity(0.08))
                Capsule().fill(color).frame(width: geo.size.width * min(max(value, 0), 1))
            }
        }
        .frame(height: 2)
    }
}

/// O guia de um canal (manter o dedo no cartão): o passado para catch-up, o futuro para lembretes.
private struct GuideSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.played) private var played
    let channel: Channel
    @State private var pickingLogo: Bool?
    /// A mudar o nome do canal (o texto escrito; vazio volta ao da lista).
    @State private var renaming = false
    @State private var newName = ""

    var body: some View {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let entries = model.programmes(for: channel)
        NavigationStack {
            ScrollViewReader { proxy in
                List(entries, id: \.startMs) { e in
                    let catchup = model.canCatchup(channel, e)
                    let future = e.startMs > now
                    Button {
                        if catchup {
                            model.playCatchup(channel, e)
                            played()
                            dismiss()
                        } else if future {
                            model.toggleReminder(channel, e)
                        }
                    } label: {
                        HStack {
                            Text(Date(timeIntervalSince1970: Double(e.startMs) / 1000), style: .time).foregroundStyle(Theme.textFaint)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(e.title).foregroundStyle(e.endMs <= now ? Theme.textFaint : Theme.text)
                                // O que o guia diz do programa: episódio · género e o começo da descrição (como no Android).
                                if let line = e.info?.line { Text(line).font(.goat(.caption1)).foregroundStyle(Theme.textFaint).lineLimit(1) }
                                if let summary = e.info?.summary { Text(summary).font(.goat(.caption1)).foregroundStyle(Theme.textFaint).lineLimit(2) }
                            }
                            Spacer()
                            if catchup { Image(systemName: "gobackward") }
                            if future, model.hasReminder(channel, e) { Image(systemName: "bell.fill").foregroundStyle(Theme.sky) }
                            // Gravar → gravar a série → desmarcar (como o botão do Android).
                            if e.endMs > now {
                                let mark = model.recordMark(channel, e)
                                Button { model.cycleRecording(channel, e) } label: {
                                    Image(systemName: mark == .series ? "record.circle.fill" : "record.circle")
                                        .foregroundStyle(mark == .unmarked ? Theme.textFaint : Color.red)
                                }
                                .buttonStyle(.borderless)
                                .accessibilityLabel(model.strings.r("record"))
                            }
                        }
                    }
                }
                .overlay { if entries.isEmpty { Text(model.strings.r("no_guide")).foregroundStyle(Theme.textFaint) } }
                .onAppear {
                    if let e = entries.first(where: { $0.endMs > now }) { proxy.scrollTo(e.startMs, anchor: .top) }
                }
            }
            .navigationTitle(model.content?.byKey[channel.key]?.name ?? channel.name)
            .navigationBarTitleDisplayMode(.inline)
            .alert(model.strings.r("channel_rename"), isPresented: $renaming) {
                TextField(channel.name, text: $newName)
                Button(model.strings.t("Save", "Gravar")) { model.setChannelName(channel, newName) }
                Button(model.strings.r("cancel"), role: .cancel) {}
            } message: {
                Text(model.strings.r("channel_name_sub"))
            }
            .toolbar {
                Button {
                    newName = model.channelNameChoice(channel) ?? ""
                    renaming = true
                } label: { Image(systemName: "pencil") }
                if model.hasAccount {
                    Menu {
                        Button(model.strings.t("Guide channel", "Canal do guia")) { pickingLogo = false }
                        Button(model.strings.t("Channel logo", "Logótipo do canal")) { pickingLogo = true }
                    } label: { Image(systemName: "ellipsis.circle") }
                }
                Button { model.toggleFavorite(channel) } label: { Image(systemName: model.isFavorite(channel) ? "star.fill" : "star") }
            }
            .navigationDestination(item: $pickingLogo) { logo in
                PhoneEpgPick(channel: channel, logo: logo) { dismiss() }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

private struct TabRow: View {
    @Environment(AppModel.self) private var model
    @Binding var tab: PhoneTab
    /// Toque no separador que já está aberto.
    var reselect: (PhoneTab) -> Void = { _ in }

    var body: some View {
        let s = model.strings
        HStack(spacing: 0) {
            item(.tv, "TV", "tv")
            item(.guide, s.t("Guide", "Guia"), "calendar")
            item(.favorites, s.r("favorites"), "star")
            item(.search, s.r("search"), "magnifyingglass")
            item(.menu, s.r("settings"), "gearshape")
        }
        .padding(.horizontal, 8).padding(.top, 6)
        .background { Theme.tabs.ignoresSafeArea(edges: .bottom) }
        .overlay(alignment: .top) { Rectangle().fill(Theme.ink.opacity(0.1)).frame(height: 0.5) }
    }

    private func item(_ t: PhoneTab, _ label: String, _ icon: String) -> some View {
        let on = tab == t
        return Button {
            if tab == t { reselect(t) }
            tab = t
        } label: {
            VStack(spacing: 2) {
                Image(systemName: on && icon != "magnifyingglass" && icon != "calendar" ? "\(icon).fill" : icon).font(.system(size: 19))
                    .overlay(alignment: .topTrailing) {
                        // Há versão nova: as Definições dizem onde a ir buscar.
                        if t == .menu, model.updateVersion != nil {
                            Circle().fill(Theme.sky).frame(width: 8, height: 8).offset(x: 4, y: -2)
                        }
                    }
                Text(label).font(.caption2).lineLimit(1)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 4)
            .foregroundStyle(on ? Theme.sky : Theme.textFaint)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

private extension View {
    /// A linha fina por baixo de uma fila das Definições.
    func rowLine(leading: CGFloat = 16) -> some View {
        overlay(alignment: .bottom) {
            Rectangle().fill(Theme.ink.opacity(0.08)).frame(height: 0.5).padding(.leading, leading)
        }
    }
}

/// O valor numa fila: as explicações longas ficam para a lista de opções.
private func shortLabel(_ label: String) -> String {
    label.count > 24 ? (label.components(separatedBy: " (").first ?? label) : label
}

private struct MenuRowLabel: View {
    let title: String
    var value: String?
    var icon: String?
    var chevron = false
    var checked = false

    var body: some View {
        HStack(spacing: 0) {
            if let icon {
                Image(systemName: icon).font(.system(size: 16)).foregroundStyle(Theme.textDim)
                    .frame(width: 34, height: 34)
                    .background(Theme.ink.opacity(0.07), in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(10), style: .continuous))
                    .padding(.trailing, 14)
            }
            Text(title).foregroundStyle(Theme.text).lineLimit(1).layoutPriority(1)
            Spacer(minLength: 8)
            if let value { Text(value).foregroundStyle(Theme.textFaint).lineLimit(1) }
            if checked { Image(systemName: "checkmark").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sky) }
            if chevron {
                Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(Theme.textFaint.opacity(0.7)).padding(.leading, 8)
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 14)
        .contentShape(Rectangle())
        .rowLine(leading: icon == nil ? 16 : 64)
    }
}

private struct MenuRow: View {
    let title: String
    var value: String?
    var chevron = false
    var checked = false
    let action: () -> Void

    init(_ title: String, value: String? = nil, chevron: Bool = false, checked: Bool = false, action: @escaping () -> Void) {
        self.title = title
        self.value = value
        self.chevron = chevron
        self.checked = checked
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            MenuRowLabel(title: title, value: value, chevron: chevron, checked: checked)
        }
    }
}

/// Definições do telemóvel: um ecrã curto com as categorias, e uma página para cada.
struct MenuTab: View {
    @Environment(AppModel.self) private var model
    /// iPad: as categorias à esquerda e a página escolhida ao lado, com as opções que a TV tem a mais do que o telemóvel.
    var pad = false
    @State private var page = Page.playback
    /// A lista a que se está a dar um guia extra, e o endereço escrito.
    @State private var extraGuideFor: Playlist?
    @State private var extraGuide = ""
    @State private var adding = false
    @State private var choosingPin = false
    @State private var pinText = ""
    @State private var unlocked = false
    /// Com PIN, a página do controlo parental e o terminar sessão pedem-no sempre (como na TV).
    @State private var path = NavigationPath()
    @State private var askingParental = false
    @State private var askingSignOut = false
    @State private var reporting = false
    @State private var message = ""
    @State private var picking: Picking?
    @State private var downloadingUpdate = false
    @State private var downloadedIPA: DownloadedIPA?

    /// Descarrega a IPA da release e abre a folha de partilha, para a passar à app que a assina e instala.
    /// Sem conseguir, abre a página da release no navegador (ver PhoneUpdate).
    private func downloadUpdate() {
        guard !downloadingUpdate else { return }
        downloadingUpdate = true
        Task {
            downloadedIPA = await PhoneUpdate.downloadIPA()
            downloadingUpdate = false
        }
    }
    @State private var managingGroups = false
    @State private var managingFavoriteLists = false
    /// A lista tocada (usar, recarregar, editar, remover), a que se edita e a que se vai remover.
    @State private var openedPlaylist: Playlist?
    @State private var editingPlaylist: Playlist?
    /// A lista cuja lista de reserva se está a escolher.
    @State private var backupPlaylistFor: Playlist?
    @State private var removingPlaylist: Playlist?
    @State private var testingPlaylist: Playlist?
    @State private var confirmingSignOut = false
    @State private var confirmingPinOff = false
    @State private var pickingGuideCountry = false
    @State private var confirmingEpgReset = false
    @State private var pickingLogoSource = false
    @State private var editingAgent = false
    @State private var agentText = ""

    private enum Page: Hashable {
        case playback, channels, guide, appearance, parental
        // Só no iPad (no telemóvel são folhas, ou não há).
        case history, licences, playlist(String), groups, channelGroups, channelsOf(String)
    }

    /// Uma escolha aberta numa página própria, com as opções todas à vista.
    struct Picking: Identifiable {
        let id: String
        let title: String
        let options: [(JSON?, String)]
        let current: JSON?
    }

    private var refreshOptions: [(JSON?, String)] {
        let s = model.strings
        return Prefs.refreshChoices.map { h in
            (.number(Double(h)), h == 0 ? s.t("Every time the app opens", "Sempre que a app abre") : s.t("Every %1$@ h", "De %1$@ em %1$@ h", "\(h)"))
        }
    }

    private var formatOptions: [(JSON?, String)] {
        [(nil, "Auto"), (.string("ts"), "TS (MPEG-TS)"), (.string("m3u8"), "HLS (m3u8)")]
    }

    private var bufferOptions: [(String, String)] {
        let s = model.strings
        return [("auto", s.r("buffer_auto")), ("live", s.r("buffer_live")), ("small", s.r("buffer_small")), ("normal", s.r("buffer_normal")), ("large", s.r("buffer_large"))]
    }

    private var startupOptions: [(String, String)] {
        let s = model.strings
        return [(Prefs.PhoneStartup.home, s.r("home_screen")), (Prefs.PhoneStartup.last, s.r("startup_last"))]
    }

    private var languageOptions: [(String, String)] {
        [("auto", model.strings.r("language_auto"))] + Strings.languages.map { ($0.code, $0.name) }
    }

    private var accentOptions: [(String, String)] {
        let s = model.strings
        return [("itv", "GoatTV"), ("violet", s.t("Violet", "Violeta")), ("mint", s.t("Mint", "Menta")), ("sunset", s.t("Sunset", "Pôr do sol")), ("gold", s.t("Gold", "Dourado")), ("white", s.t("White", "Branco"))]
    }

    private var languageCode: String {
        model.prefs.language == "pt" ? "pt-PT" : model.prefs.language
    }

    private func label(_ options: [(String, String)], _ value: String) -> String {
        options.first { $0.0 == value }?.1 ?? ""
    }

    private func title(of page: Page) -> String {
        let s = model.strings
        switch page {
        case .playback: return s.r("playback")
        case .channels: return s.t("Channels", "Canais")
        case .guide: return s.t("TV guide", "Guia de programação")
        case .appearance: return s.t("Appearance", "Aparência")
        case .parental: return s.r("parental")
        case .history: return s.r("playback_history")
        case .licences: return s.r("licenses")
        case .playlist(let id): return model.playlists.first { $0.id == id }?.name ?? s.r("playlists")
        case .groups: return s.r("groups")
        case .channelGroups: return s.t("Channels", "Canais")
        case .channelsOf(let id): return model.allGroups.first { $0.id == id }?.name ?? s.t("Channels", "Canais")
        }
    }

    /// Abre uma página: por cima desta, ou ao lado no iPad.
    private func open(_ next: Page) {
        if pad {
            path = NavigationPath()
            page = next
        } else {
            path.append(next)
        }
    }

    @ViewBuilder private func pageRow(_ target: Page, value: String?, icon: String) -> some View {
        if pad {
            Button { open(target) } label: {
                MenuRowLabel(title: title(of: target), value: value, icon: icon)
                    .background(page == target ? Theme.ink.opacity(0.09) : .clear)
            }
            .buttonStyle(.plain)
        } else {
            NavigationLink(value: target) {
                MenuRowLabel(title: title(of: target), value: value, icon: icon, chevron: true)
            }
            .buttonStyle(.plain)
        }
    }

    private var stack: some View {
        NavigationStack(path: $path) {
            ScrollView {
                VStack(spacing: 14) { rootRows }.padding(.vertical, 8)
            }
            .pageGround()
            .navigationTitle(model.strings.r("settings"))
            .navigationDestination(for: Page.self) { opened($0) }
        }
    }

    /// iPad: a lista em uso, as outras e as categorias à esquerda; o que se escolheu à direita.
    private var split: some View {
        GeometryReader { geo in
            HStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        Text(model.strings.r("settings")).font(.goat(size: 30, weight: .heavy)).padding(.horizontal, 20)
                        rootRows
                    }
                    .padding(.top, 18).padding(.bottom, 24)
                }
                .frame(width: min(370, max(300, geo.size.width * 0.38)))
                // (Num computador, por cima está a faixa da janela.)
                Rectangle().fill(Theme.ink.opacity(0.07)).frame(width: 1).ignoresSafeArea(edges: Desktop.on ? .bottom : .all)
                NavigationStack(path: $path) {
                    opened(page).navigationDestination(for: Page.self) { opened($0) }
                }
                // Outra página começa no princípio.
                .id(page)
            }
        }
        .onChange(of: model.playlists.map(\.id)) { _, ids in
            if case .playlist(let id) = page, !ids.contains(id) { page = .playback }
        }
    }

    @ViewBuilder private func opened(_ page: Page) -> some View {
        Group {
            switch page {
            case .history: PhonePlaybackHistory()
            case .groups: PadGroupsPage { PhoneGroupCountries() }
            case .channelGroups:
                List(model.allGroups, id: \.id) { g in
                    let all = model.groupChannels(g.id, includeHidden: true)
                    let visible = all.filter { !model.isChannelHidden($0) }.count
                    NavigationLink(value: Page.channelsOf(g.id)) {
                        LabeledContent(g.name, value: visible == all.count ? "\(all.count)" : "\(visible) / \(all.count)")
                    }
                }
            case .channelsOf(let group): PadChannelsPage(group: group)
            default:
                ScrollView {
                    VStack(spacing: 14) { rows(of: page) }.padding(.vertical, 8)
                        // As páginas abertas por cima não recebem o espaço da barra de separadores (safeAreaInset de
                        // fora do NavigationStack): sem esta margem, as últimas linhas ficavam por baixo dela. No iPad,
                        // o do mini-leitor. (Num computador é o da página, ver pageRoom.)
                        .padding(.bottom, pad ? (Desktop.on ? 24 : 210) : 72)
                }
                .background(Theme.page)
            }
        }
        .scrollContentBackground(.hidden)
        .pageGround()
        .navigationTitle(title(of: page))
        .navigationBarTitleDisplayMode(.inline)
    }

    var body: some View {
        let s = model.strings
        Group { if pad { split } else { stack } }
        // Modo TV Pro: os países sem tabela saem das listas em cache (ver AppModel.proLineupChoices).
        .onAppear { model.scanProCountries() }
        .tint(Theme.sky)
        .alert(s.t("Extra guide", "Guia extra"), isPresented: Binding(get: { extraGuideFor != nil }, set: { if !$0 { extraGuideFor = nil } }), presenting: extraGuideFor) { pl in
            TextField("https://", text: $extraGuide).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("OK") { model.setExtraEpg(pl.id, extraGuide) }
            Button(s.r("cancel"), role: .cancel) {}
        } message: { _ in
            Text(s.t("For the channels this playlist's guide doesn't have", "Para os canais que o guia da lista não tem"))
        }
        .sheet(isPresented: $adding) { PlaylistFormPage { adding = false } }
        .sheet(item: $downloadedIPA) { ShareSheet(url: $0.url) }
        .sheet(item: $picking) { pick in
            NavigationStack {
                List(pick.options.indices, id: \.self) { i in
                    Button {
                        // O Modo TV Pro abre (ou fecha) a lista única: não é só gravar a definição.
                        if pick.id == "pro_lineup" { model.setProLineup(pick.options[i].0?.text) } else { model.setPref(pick.id, pick.options[i].0) }
                        picking = nil
                    } label: {
                        HStack {
                            Text(pick.options[i].1).foregroundStyle(Theme.text)
                            Spacer()
                            if pick.options[i].0 == pick.current { Image(systemName: "checkmark").foregroundStyle(Theme.sky) }
                        }
                    }
                }
                .navigationTitle(pick.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button(s.r("cancel")) { picking = nil } } }
            }
        }
        .sheet(isPresented: $pickingGuideCountry) { PhoneEpgCountries(logo: false) { pickingGuideCountry = false } }
        .confirmationDialog(openedPlaylist?.name ?? "", isPresented: Binding(get: { openedPlaylist != nil }, set: { if !$0 { openedPlaylist = nil } }), titleVisibility: .visible, presenting: openedPlaylist) { pl in
            let current = pl.id == model.content?.playlist.id
            // No Modo TV Pro, "Usar esta lista" desliga-o.
            if !current { Button(s.r("use_playlist")) { model.switchPlaylist(pl, leavePro: true) } }
            if model.prefs.proLineup != nil {
                let used = !model.prefs.proSkip.contains(pl.id)
                Button(s.r("pro_use_list") + ": " + (used ? s.t("On", "Ligado") : s.t("Off", "Desligado"))) { model.setProMember(pl.id, !used) }
            }
            Button(s.r("reload_channels")) { if current { model.reloadPlaylist() } else { model.switchPlaylist(pl) } }
            // A lista de reserva (como na TV): o mesmo canal de outra lista quando um canal em direto não abre nesta.
            if model.playlists.count > 1 {
                Button(s.r("backup_playlist") + ": " + (model.backupOf(pl.id)?.name ?? s.r("backup_playlist_none"))) { backupPlaylistFor = pl }
            }
            // Juntar as versões do mesmo canal (HD, SD, FHD…) numa linha: liga e desliga.
            let merged = model.prefs.mergeVariants.contains(pl.id)
            Button(s.r("merge_variants") + ": " + (merged ? s.t("On", "Ligado") : s.t("Off", "Desligado"))) { model.setMergeVariants(pl.id, !merged) }
            Button(s.r("probe_test_list")) { testingPlaylist = pl }
            Button(s.r("edit")) { editingPlaylist = pl }
            Button(s.r("remove_playlist"), role: .destructive) { removingPlaylist = pl }
            Button(s.r("cancel"), role: .cancel) {}
        } message: { pl in
            // A assinatura da conta Xtream (só da lista aberta: é a que tem a conta lida).
            if pl.id == model.content?.playlist.id, let until = s.subscription(of: model.content?.account) {
                Text(s.r("subscription") + ": " + until)
            }
        }
        .alert(s.r("remove_playlist"), isPresented: Binding(get: { removingPlaylist != nil }, set: { if !$0 { removingPlaylist = nil } }), presenting: removingPlaylist) { pl in
            Button(s.r("remove_playlist"), role: .destructive) {
                Task {
                    let error = await model.deletePlaylist(pl)
                    model.showToast(error ?? s.r("playlist_removed"))
                }
            }
            Button(s.r("cancel"), role: .cancel) {}
        } message: { pl in
            Text(model.hasAccount ? s.r("remove_playlist_account_sub") : pl.name)
        }
        .sheet(isPresented: Binding(get: { editingPlaylist != nil }, set: { if !$0 { editingPlaylist = nil } })) {
            if let pl = editingPlaylist { PlaylistFormPage(editing: pl) { editingPlaylist = nil } }
        }
        .sheet(isPresented: Binding(get: { testingPlaylist != nil }, set: { if !$0 { testingPlaylist = nil } })) {
            if let pl = testingPlaylist { PhoneListTestSheet(playlist: pl) }
        }
        .sheet(isPresented: Binding(get: { backupPlaylistFor != nil }, set: { if !$0 { backupPlaylistFor = nil } })) {
            if let pl = backupPlaylistFor { PhoneBackupPlaylistPicker(playlist: pl) { backupPlaylistFor = nil } }
        }
        .alert(s.r("logout"), isPresented: $confirmingSignOut) {
            Button(s.r("logout"), role: .destructive) {
                if model.signOutNeedsPin { askingSignOut = true } else { model.signOut() }
            }
            Button(s.r("cancel"), role: .cancel) {}
        } message: {
            Text(model.email.map(phoneMaskEmail) ?? "")
        }
        .alert(s.r("parental_off"), isPresented: $confirmingPinOff) {
            Button(s.t("Remove PIN", "Tirar o PIN"), role: .destructive) {
                model.setPin(nil)
                model.showToast(s.r("parental_off_toast"))
            }
            Button(s.r("cancel"), role: .cancel) {}
        }
        .sheet(isPresented: $pickingLogoSource) { PhoneEpgCountries(logo: true) { pickingLogoSource = false } }
        .sheet(isPresented: $managingFavoriteLists) { PhoneFavoriteListsSheet { managingFavoriteLists = false } }
        .sheet(isPresented: $managingGroups) {
            NavigationStack {
                List {
                    Section {
                        Toggle(s.r("favorites_star"), isOn: Binding(get: { model.prefs.showFavoritesGroup }, set: { model.setPref("show_favorites_group", .bool($0)) }))
                        Toggle(s.r("all"), isOn: Binding(get: { model.prefs.showAllGroup }, set: { model.setPref("show_all_group", .bool($0)) }))
                        Toggle(s.r("recents"), isOn: Binding(get: { model.prefs.showRecentGroup }, set: { model.setPref("show_recent_group", .bool($0)) }))
                    }
                    // Com muitos países na lista (quando os grupos se percebem), primeiro os países.
                    if model.groupCountryCounts.filter({ $0.code != GroupCountry.none }).count > 1 {
                        Section {
                            NavigationLink { PhoneGroupCountries() } label: {
                                LabeledContent(s.r("countries"), value: model.groupCountries.isEmpty
                                    ? s.r("countries_all") : s.r("countries_some", "\(model.groupCountries.count)", "\(model.groupCountryCounts.count)"))
                            }
                        }
                    }
                    Section {
                        ForEach(model.allGroups, id: \.id) { g in
                            Toggle(g.name, isOn: Binding(get: { !model.isGroupHidden(g.id) }, set: { model.setGroupHidden(g.id, !$0) }))
                        }
                    }
                }
                .navigationTitle(s.t("Visible groups", "Grupos visíveis"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("OK") { managingGroups = false } } }
            }
        }
        .alert(s.r("user_agent"), isPresented: $editingAgent) {
            TextField("", text: $agentText).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("OK") {
                let text = agentText.trimmingCharacters(in: .whitespaces)
                model.setPref("user_agent", text.isEmpty ? nil : .string(text))
            }
            Button(s.r("cancel"), role: .cancel) {}
        }
        .background {
            if askingParental {
                PinNotice(name: s.t("Parental controls", "Controlo parental"), channel: nil, onClose: { askingParental = false }) { pin in
                    guard model.checkPin(pin) else { return false }
                    askingParental = false
                    open(.parental)
                    return true
                }
            }
        }
        .modifier(SignOutPrompt(isPresented: $askingSignOut))
        .alert(s.r("choose_pin"), isPresented: $choosingPin) {
            SecureField("PIN", text: $pinText).keyboardType(.numberPad)
            Button("OK") {
                if pinText.count == 4 { model.setPin(pinText) }
                pinText = ""
            }
            Button(s.r("cancel"), role: .cancel) { pinText = "" }
        }
        .alert(s.r("send_report"), isPresented: $reporting) {
            TextField(s.r("report_what"), text: $message)
            Button(s.r("report_send")) {
                model.sendReport(message)
                message = ""
            }
            Button(s.r("cancel"), role: .cancel) {}
        }
        .overlay {
            ZStack {
                if model.settingsNeedPin, !unlocked {
                    VStack(spacing: 12) {
                        Text(s.r("enter_pin")).font(.goat(.headline))
                        SecureField("PIN", text: $pinText).keyboardType(.numberPad)
                            .multilineTextAlignment(.center)
                            .padding(14).background(cardFill, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(14), style: .continuous))
                            .frame(width: 180)
                            .onChange(of: pinText) { _, new in
                                guard new.count == 4 else { return }
                                unlocked = model.unlockSettings(new)
                                if !unlocked { model.showToast(model.pinRejected()) }
                                pinText = ""
                            }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Theme.background)
                }
            }
            // Voltou-se à app muito depois: o que estava aberto por trás de um PIN fecha-se.
            .onChange(of: model.relocks) {
                (unlocked, choosingPin, confirmingPinOff, path) = (false, false, false, NavigationPath())
                if page == .parental { page = .playback }
            }
        }
    }

    /// O ecrã principal: as listas, as categorias e a conta.
    @ViewBuilder private var rootRows: some View {
        let s = model.strings
        let p = model.prefs
        if let version = model.updateVersion {
            Button {
                downloadUpdate()
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "arrow.down.circle.fill").font(.title2).foregroundStyle(Theme.sky)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(s.t("Version %@ is available", "Há uma versão nova: %@", version)).foregroundStyle(Theme.text)
                        Text(downloadingUpdate ? s.t("Downloading…", "A descarregar…") : (Desktop.on ? s.r("update_now") : s.t("Tap to download", "Toca para descarregar"))).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                    }
                    Spacer(minLength: 0)
                    if downloadingUpdate { ProgressView() }
                }
                .padding(.horizontal, 16).padding(.vertical, 8)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        // A lista em uso em destaque, como o canal atual nas Definições da TV; as outras por baixo.
        if let content = model.content {
            HStack(spacing: 14) {
                Image(systemName: "list.bullet").font(.system(size: 20, weight: .semibold)).foregroundStyle(Theme.onAccent)
                    .frame(width: 48, height: 48)
                    .background(Theme.accent(p.accent), in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(14), style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(content.playlist.name).font(.goat(.headline)).foregroundStyle(Theme.text).lineLimit(1)
                    Text("\(playlistTypeName(content.playlist.type)) · \(channelCount(s, content.channels.count))").font(.goat(.footnote)).foregroundStyle(Theme.textDim).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .padding(16)
            .background(Theme.listCard, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(18), style: .continuous))
            .overlay {
                if pad, page == .playlist(content.playlist.id) {
                    RoundedRectangle(cornerRadius: TouchCorners.rest.own(18), style: .continuous).strokeBorder(Theme.ink.opacity(0.3), lineWidth: 1)
                }
            }
            .contentShape(Rectangle())
            // A lista única do Modo TV Pro não é uma lista da pessoa: não se edita nem se apaga.
            .onTapGesture {
                guard !model.proMode else { return }
                if pad { open(.playlist(content.playlist.id)) } else { openedPlaylist = content.playlist }
            }
            .padding(.horizontal, 12)
        }
        // Como na TV: cada lista abre-se (usar, recarregar, editar, remover) e há sempre "Adicionar lista".
        let others = model.playlists.filter { $0.id != model.content?.playlist.id }
        section(s.r("playlists")) {
            // Modo TV Pro: uma lista só, feita com todas estas (como na TV).
            pick(s.r("pro_mode"), "pro_lineup", p.proLineup.map { JSON.string($0) },
                 [(nil, s.r("off"))] + model.proLineupChoices().map { (JSON.string($0), ProContent.lineupName($0, s)) })
            ForEach(others, id: \.id) { pl in
                Button { if pad { open(.playlist(pl.id)) } else { openedPlaylist = pl } } label: {
                    MenuRowLabel(title: pl.name, value: playlistTypeName(pl.type), icon: "list.bullet", chevron: !pad)
                        .background(pad && page == .playlist(pl.id) ? Theme.ink.opacity(0.09) : .clear)
                }
                .buttonStyle(.plain)
            }
            Button { adding = true } label: { MenuRowLabel(title: s.addPlaylist, icon: "plus", chevron: true) }.buttonStyle(.plain)
        }
        section(s.r("section_watching")) {
            let format = formatOptions.first { $0.0 == p.streamFormat.map { JSON.string($0) } }?.1 ?? ""
            let buffer = label(bufferOptions, p.buffer).components(separatedBy: " (").first ?? ""
            pageRow(.playback, value: "\(format.components(separatedBy: " ").first ?? ""), \(buffer)", icon: "play.circle")
            pageRow(.channels, value: label(startupOptions, p.phoneStartup), icon: "arrow.up.arrow.down")
            pageRow(.guide, value: refreshOptions.first { $0.0 == .number(Double(p.epgRefreshHours)) }?.1 ?? "", icon: "calendar")
        }
        section(s.r("section_interface")) {
            pageRow(.appearance, value: "\(label(languageOptions, languageCode)), \(label(accentOptions, p.accent))", icon: "paintpalette")
        }
        section(s.r("section_library")) {
            if p.pinHash == nil {
                pageRow(.parental, value: s.t("Off", "Desligado"), icon: "lock")
            } else {
                Button {
                    askingParental = true
                } label: {
                    MenuRowLabel(title: title(of: .parental), value: s.t("On", "Ligado"), icon: "lock", chevron: !pad)
                        .background(pad && page == .parental ? Theme.ink.opacity(0.09) : .clear)
                }
                .buttonStyle(.plain)
            }
            // O que o player fez nos últimos dias, para ler aqui (vai também no relatório).
            if pad {
                pageRow(.history, value: nil, icon: "clock.arrow.circlepath")
            } else {
                NavigationLink { PhonePlaybackHistory() } label: {
                    MenuRowLabel(title: s.r("playback_history"), icon: "clock.arrow.circlepath", chevron: true)
                }
                .buttonStyle(.plain)
            }
            Button {
                reporting = true
            } label: {
                MenuRowLabel(title: s.r("send_report"), icon: "bubble.left", chevron: true)
            }
            if model.updateVersion == nil {
                MenuRow(s.r("check_updates"), value: model.appVersion) { model.checkForUpdate(force: true) }
            }
            if model.hasAccount {
                // Pede confirmação (na TV é carregar outra vez).
                MenuRow(s.r("logout"), value: model.email.map(phoneMaskEmail)) { confirmingSignOut = true }
            } else {
                // Sem conta: ligar a conta passa as definições deste telemóvel para lá e sincroniza tudo.
                Button { model.connectAccount() } label: {
                    MenuRowLabel(title: s.r("connect_account"), icon: "person.crop.circle", chevron: true)
                }
                .buttonStyle(.plain)
            }
            // Abrem no Safari: o site tem o seu próprio login.
            Button { UIApplication.shared.open(Backend.privacyURL) } label: {
                MenuRowLabel(title: s.r("privacy_policy"), icon: "hand.raised", chevron: true)
            }
            .buttonStyle(.plain)
            if pad { pageRow(.licences, value: nil, icon: "doc.text") }
            if model.hasAccount {
                Button { UIApplication.shared.open(Backend.deleteAccountURL) } label: {
                    MenuRowLabel(title: s.r("delete_account"), icon: "person.crop.circle.badge.xmark", chevron: true)
                }
                .buttonStyle(.plain)
            }
        }
        Text("GoatTV \(model.appVersion)").font(.goat(.caption1)).foregroundStyle(Theme.textFaint).frame(maxWidth: .infinity).padding(.top, 4)
    }

    private func playlistTypeName(_ type: PlaylistType) -> String {
        switch type {
        case .xtream: return "Xtream"
        case .stalker: return "Stalker"
        default: return "M3U"
        }
    }

    /// O que fica dentro de cada categoria.
    @ViewBuilder private func rows(of page: Page) -> some View {
        let s = model.strings
        let p = model.prefs
        switch page {
        case .playback:
            section(s.t("Picture and sound", "Imagem e som")) {
                pick(s.r("aspect"), "aspect", p.aspect, [("fit", s.r("aspect_fit")), ("zoom", s.r("aspect_zoom")), ("fill", s.r("aspect_fill"))])
                toggle(s.r("auto_crop"), "auto_crop", p.autoCrop)
                // Com a app em segundo plano ou o ecrã bloqueado, qualquer canal continua só com o som. (Num computador continua sempre.)
                if !Desktop.on { toggle(s.r("background_audio"), "background_audio", p.backgroundAudio) }
                toggle(s.r("surround_default"), "surround_default", p.surroundDefault)
                pick(s.r("audio_language"), "audio_language", .string(p.audioLanguage), [(.string(""), s.r("auto"))] + phoneLanguageOptions)
                pick(s.r("audio_delay"), "audio_delay_ms", .number(Double(p.audioDelayMs)),
                     Prefs.audioDelayOptions.map { (.number(Double($0)), $0 == 0 ? s.r("off") : String(format: "%+d ms", $0)) })
            }
            // A imagem (como no Android): não se aplica ao HDR, aos 10 bits nem ao 4K.
            section(s.r("picture_section")) {
                ForEach(Prefs.pictureKeys, id: \.self) { key in
                    pick(s.r(key), key, .number(Double(p.pictureValue(key))),
                         s.pictureOptions(key).map { (o: (value: Int, label: String)) -> (JSON?, String) in (.number(Double(o.value)), o.label) })
                }
                // Aumentar a imagem: na Apple é o MetalFX, ligado ou não (guarda-se "sharp", um dos valores do Android).
                switchRow(s.r("upscale"), p.upscale != "off") { model.setPref("upscale", .string($0 ? "sharp" : "off")) }
                MenuRow(s.r("picture_reset")) { model.setPrefs(Prefs.pictureReset) }
                Text(s.r("picture_sub_apple")).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 16).padding(.vertical, 8)
                Text(s.r("upscale_sub_apple")).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 16).padding(.bottom, 8)
            }
            // As legendas: a língua e o aspeto (como no Android, ver SettingsCatalog).
            section(s.r("subtitles")) {
                pick(s.r("audio_level"), "audio_level", p.audioLevel,
                     [("off", s.r("off")), ("level", s.r("audio_level_level")), ("night", s.r("audio_level_night"))])
                pick(s.r("audio_voices"), "audio_voices", p.audioVoices, [("off", s.r("off")), ("on", s.r("on"))])
                pick(s.r("subtitle_language"), "subtitle_language", .string(p.subtitleLanguage), [(.string(""), s.r("subtitles_off"))] + phoneLanguageOptions)
                pick(s.r("subtitle_size"), "subtitle_size", p.subtitleSize, s.subtitleLookOptions("subtitle_size").map { ($0.value, $0.label) })
                pick(s.r("subtitle_style"), "subtitle_style", p.subtitleStyle, s.subtitleLookOptions("subtitle_style").map { ($0.value, $0.label) })
                pick(s.r("subtitle_position"), "subtitle_position", p.subtitlePosition, s.subtitleLookOptions("subtitle_position").map { ($0.value, $0.label) })
            }
            section(s.t("Connection", "Ligação")) {
                pick(s.r("buffer"), "buffer", p.buffer, bufferOptions)
                pick(s.r("hls_quality_title"), "hls_quality", p.hlsQuality,
                     [("auto", s.r("auto")), ("best", s.r("hls_quality_best")), ("data_saver", s.r("hls_quality_data_saver")), ("lowest", s.r("hls_quality_lowest"))])
                // Só nos telemóveis: com dados móveis os HLS com várias qualidades poupam dados (os TS simples não mudam).
                if !Desktop.on {
                    pick(s.r("mobile_data_quality"), "mobile_data_quality", p.mobileDataQuality,
                         [("auto", s.r("mobile_data_quality_auto")), ("same", s.r("mobile_data_quality_same"))])
                    Text(s.r("mobile_data_quality_sub")).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                        .padding(.horizontal, 16).padding(.vertical, 6)
                }
                pick(s.t("Reconnect if the stream fails", "Reconectar se a stream falhar"), "reconnect_seconds", .number(Double(p.reconnectSeconds)), [(.number(0), s.t("No", "Não"))] + [2, 5, 10, 30].map { (.number(Double($0)), s.t("After %@ s", "Ao fim de %@ s", "\($0)")) })
                // Esquece as fontes que falharam: os canais voltam a abrir primeiro pela lista principal.
                MenuRow(s.r("failovers_clear")) { model.clearFailovers() }
                toggle(s.r("timeshift"), "timeshift", p.timeshift)
                toggle(s.r("protect_paused"), "protect_paused", p.protectPaused)
                if pad { toggle(s.r("freeze_frame"), "freeze_frame", p.freezeFrame) }
                pick(s.r("zap_delay"), "zap_delay_ms", .number(Double(p.zapDelayMs)),
                     zapDelayOptions)
                pick(s.r("idle_stop"), "idle_stop", p.idleStop,
                     [("off", s.r("off")), ("2h", s.r("idle_stop_2h")), ("4h", s.r("idle_stop_4h")), ("6h", s.r("idle_stop_6h"))])
                Text(s.r("idle_stop_sub")).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                    .padding(.horizontal, 16).padding(.vertical, 6)
            }
            section(s.t("Advanced", "Avançado")) {
                pick(s.t("Stream format", "Formato do stream"), "stream_format", p.streamFormat.map { .string($0) }, formatOptions)
                pick(s.r("deinterlace"), "deinterlace", p.deinterlace, [("yadif2x", s.r("deinterlace_smooth")), ("yadif", s.r("deinterlace_normal")), ("off", s.r("off"))])
                MenuRow(s.r("user_agent"), value: p.userAgent.isEmpty ? s.r("user_agent_default") : p.userAgent, chevron: true) {
                    agentText = p.userAgent
                    editingAgent = true
                }
            }
            section(s.r("recordings")) {
                pick(s.r("recording_padding_before"), "record_padding_before_min", .number(Double(p.recordPaddingBeforeMin)), paddingOptions)
                pick(s.r("recording_padding_after"), "record_padding_after_min", .number(Double(p.recordPaddingAfterMin)), paddingOptions)
            }
        case .channels:
            section(nil) {
                pick(s.r("on_startup"), "phone_startup", p.phoneStartup, startupOptions)
                pick(s.t("Sort channels", "Ordenar canais"), "sort", p.sort, [("number", s.t("Playlist order", "Pela ordem da lista")), ("name", s.t("By name (A–Z)", "Por nome (A–Z)"))])
                toggle(s.t("Channel numbers", "Números dos canais"), "show_numbers", p.showNumbers)
                toggle(s.t("Channel logos", "Logos dos canais"), "show_logos", p.showLogos)
                toggle(s.t("Current show in the list", "Programa atual na lista"), "epg_in_list", p.epgInList)
                if model.hasAccount { MenuRow(s.t("Logo source", "Origem dos logótipos"), chevron: true) { pickingLogoSource = true } }
                if pad {
                    // Deslizar no vídeo, ou ↑ ↓ num teclado.
                    toggle(s.t("Reverse ↑/↓", "Inverter ↑/↓"), "reverse_zap", p.reverseZap)
                    MenuRow(s.r("groups"), chevron: true) { path.append(Page.groups) }
                    MenuRow(s.t("Hide channels", "Esconder canais"), chevron: true) { path.append(Page.channelGroups) }
                } else {
                    MenuRow(s.t("Visible groups", "Grupos visíveis"), chevron: true) { managingGroups = true }
                }
                MenuRow(s.r("favorite_lists"), value: s.r(p.favoriteListsOn ? "on" : "off"), chevron: true) { managingFavoriteLists = true }
            }
        case .guide:
            section(nil) {
                pick(s.t("Update TV guide", "Atualizar guia"), "epg_refresh_hours", .number(Double(p.epgRefreshHours)), refreshOptions)
                pick(s.t("Update playlists", "Atualizar listas"), "playlist_refresh_hours", .number(Double(p.playlistRefreshHours)), refreshOptions)
                pick(s.t("Time offset", "Desvio horário"), "epg_offset_min", .number(Double(p.epgOffsetMin)), stride(from: -180, through: 180, by: 30).map { (.number(Double($0)), $0 == 0 ? "0" : String(format: "%+d min", $0)) })
                pick(s.r("catchup_offset"), "catchup_offset_min", .number(Double(p.catchupOffsetMin)),
                     (-12...12).map { (h: Int) -> (JSON?, String) in (.number(Double(h * 60)), h == 0 ? "0" : String(format: "%+d h", h)) })
                pick(s.r("epg_past"), "epg_past_hours", .number(Double(p.epgPastHours)), GuideWindow.pastHours.map { (.number(Double($0)), guideDays(s, $0)) })
                pick(s.r("epg_future"), "epg_future_hours", .number(Double(p.epgFutureHours)), GuideWindow.futureHours.map { (.number(Double($0)), guideDays(s, $0)) })
                toggle(s.r("reminder_switch"), "reminder_switch", p.reminderSwitch)
                if model.hasAccount { MenuRow(s.t("Guide by country", "Guia por país"), chevron: true) { pickingGuideCountry = true } }
                if model.hasAccount, !model.epgMappings.isEmpty {
                    MenuRow(confirmingEpgReset ? s.t("Press again to confirm", "Carrega outra vez para confirmar") : s.r("epg_reset_all")) {
                        if confirmingEpgReset { model.resetEpgMappings() }
                        confirmingEpgReset.toggle()
                    }
                }
                MenuRow(s.t("Update TV guide now", "Atualizar o guia agora")) { model.refreshEpg() }
            }
        case .appearance:
            section(nil) {
                LookRows()
                pick(s.r("language"), "language", languageCode, languageOptions)
                pick(s.r("accent"), "accent", p.accent, accentOptions)
            }
        case .parental:
            section(nil) {
                if p.pinHash == nil {
                    MenuRow(s.r("new_pin")) { choosingPin = true }
                } else {
                    toggle(s.t("Protect settings", "Proteger as Definições"), "settings_pin", p.settingsPin)
                    MenuRow(s.t("Change PIN", "Mudar o PIN")) { choosingPin = true }
                    MenuRow(s.t("Remove PIN", "Tirar o PIN")) { confirmingPinOff = true }
                }
            }
            // Os canais com PIN (bloqueiam-se no botão do cadeado, por baixo do vídeo): tocar tira o PIN.
            if p.pinHash != nil {
                section(s.t("Locked groups", "Grupos bloqueados")) {
                    ForEach(model.allGroups, id: \.id) { g in
                        // (O cadeado é o da definição, também num grupo que já se abriu com o PIN.)
                        MenuRow(g.name, value: model.isGroupLockable(g.id) ? "🔒" : nil) { model.toggleGroupLock(g.id) }
                    }
                }
                section(s.r("locked_channels")) {
                    let locked = model.lockedChannels()
                    if locked.isEmpty { MenuRowLabel(title: s.r("locked_channels_empty")).foregroundStyle(Theme.textFaint) }
                    ForEach(locked, id: \.key) { ch in
                        MenuRow(ch.name, value: "🔒") { model.toggleChannelLock(ch) }
                    }
                }
            }
        case .playlist(let id):
            if let playlist = model.playlists.first(where: { $0.id == id }) { playlistRows(playlist) }
        case .licences:
            section(nil) {
                ForEach([("GoatTV", "GPL-3.0"), ("FFmpeg (FFmpegBuild)", "LGPL-2.1"), ("libdovi", "MIT")], id: \.0) { item in
                    MenuRowLabel(title: item.0, value: item.1)
                }
            }
        case .history, .groups, .channelGroups, .channelsOf:
            EmptyView()
        }
    }

    /// Uma lista no iPad: o que no telemóvel é o menu dela, e o que a TV deixa arrumar.
    @ViewBuilder private func playlistRows(_ pl: Playlist) -> some View {
        let s = model.strings
        let current = pl.id == model.content?.playlist.id
        section(nil) {
            if !current { MenuRow(s.r("use_playlist")) { model.switchPlaylist(pl, leavePro: true) } }
            // A assinatura da conta Xtream (só da lista aberta: é a que tem a conta lida).
            if current, let until = s.subscription(of: model.content?.account) { MenuRowLabel(title: s.r("subscription"), value: until) }
            if model.prefs.proLineup != nil {
                switchRow(s.r("pro_use_list"), !model.prefs.proSkip.contains(pl.id)) { model.setProMember(pl.id, $0) }
            }
            MenuRow(s.r("reload_channels")) { if current { model.reloadPlaylist() } else { model.switchPlaylist(pl) } }
            if model.playlists.count > 1 {
                MenuRow(s.r("backup_playlist"), value: model.backupOf(pl.id)?.name ?? s.r("backup_playlist_none"), chevron: true) { backupPlaylistFor = pl }
            }
            MenuRow(s.r("probe_test_list"), chevron: true) { testingPlaylist = pl }
        }
        section(s.t("Organise", "Organizar")) {
            switchRow(s.r("merge_variants"), model.prefs.mergeVariants.contains(pl.id)) { model.setMergeVariants(pl.id, $0) }
            if let rules = model.prefs.nameRules[pl.id] { MenuRowLabel(title: s.r("name_rules"), value: "\(rules.count) · thegoat.systems") }
            if current {
                let hidden = model.prefs.hiddenGroups.filter { $0.hasPrefix(pl.id + ":") }.count
                MenuRow(s.r("groups"), value: hidden == 0 ? s.t("All visible", "Todos visíveis") : s.t("%@ hidden", "%@ escondidos", "\(hidden)"), chevron: true) { path.append(Page.groups) }
                MenuRow(s.t("Hide channels", "Esconder canais"), chevron: true) { path.append(Page.channelGroups) }
            } else {
                MenuRowLabel(title: s.t("Use this playlist to organise it", "Usa esta lista para a organizar"))
            }
        }
        section(s.t("TV guide", "Guia de programação")) {
            let extra = model.prefs.extraEpg[pl.id]
            MenuRow(s.t("Extra guide", "Guia extra"), value: extra.flatMap { URL(string: $0)?.host } ?? s.t("None", "Nenhum"), chevron: true) {
                extraGuide = extra ?? ""
                extraGuideFor = pl
            }
            if extra != nil { MenuRow(s.t("Remove extra guide", "Tirar o guia extra")) { model.setExtraEpg(pl.id, nil) } }
        }
        section(nil) {
            MenuRow(s.r("edit"), chevron: true) { editingPlaylist = pl }
            MenuRow(s.r("remove_playlist"), chevron: true) { removingPlaylist = pl }
        }
    }

    private func switchRow(_ title: String, _ on: Bool, _ change: @escaping (Bool) -> Void) -> some View {
        Toggle(title, isOn: Binding(get: { on }, set: change))
            .foregroundStyle(Theme.text).tint(Theme.sky)
            .padding(.horizontal, 16).padding(.vertical, 8)
            .rowLine()
    }

    /// As margens das gravações: desligada ou 1, 2, 5, 10 min (como no Android).
    private var paddingOptions: [(JSON?, String)] {
        let s = model.strings
        return Prefs.paddingOptions.map { m -> (JSON?, String) in (.number(Double(m)), m == 0 ? s.r("off") : s.r("minutes", "\(m)")) }
    }

    /// O atraso ao mudar de canal: automático, desligado, 1 ou 2 s (como no Android).
    private var zapDelayOptions: [(JSON?, String)] {
        let s = model.strings
        var list: [(JSON?, String)] = [(.number(Double(Prefs.ZapDelay.auto)), s.r("auto")), (.number(Double(Prefs.ZapDelay.off)), s.r("off"))]
        for seconds in [1, 2] { list.append((.number(Double(seconds * 1_000)), s.r("seconds_short", "\(seconds)"))) }
        return list
    }

    /// As línguas do áudio e das legendas, com o nome na língua da app e por ordem alfabética dela.
    private var phoneLanguageOptions: [(JSON?, String)] {
        let s = model.strings
        return Languages.choices.map { (code: $0, name: Languages.displayName($0, locale: s.lang)) }
            .sorted { $0.name.compare($1.name, locale: s.locale) == .orderedAscending }
            .map { item -> (JSON?, String) in (.string(item.code), item.name) }
    }

    private func section<Rows: View>(_ title: String?, @ViewBuilder rows: () -> Rows) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            if let title {
                Text(title.capitals).font(.caption.weight(.bold)).tracking(0.6).foregroundStyle(Theme.textFaint).padding(.leading, 20)
            }
            // Num cartão, como nas Definições da TV. A linha por baixo da última fila fica de fora.
            VStack(spacing: 0) { rows() }.padding(.bottom, -0.5)
                .background(Theme.ink.opacity(0.05))
                .clipShape(RoundedRectangle(cornerRadius: TouchCorners.rest.own(16), style: .continuous))
                .padding(.horizontal, 12)
        }
    }

    private func pick(_ title: String, _ key: String, _ value: String, _ options: [(String, String)]) -> some View {
        pick(title, key, .string(value), options.map { (.string($0.0), $0.1) })
    }

    private func pick(_ title: String, _ key: String, _ value: JSON?, _ options: [(JSON?, String)]) -> some View {
        MenuRow(title, value: (options.first { $0.0 == value }?.1).map(shortLabel), chevron: true) {
            picking = Picking(id: key, title: title, options: options, current: value)
        }
    }

    private func toggle(_ title: String, _ key: String, _ on: Bool) -> some View {
        Toggle(title, isOn: Binding(get: { on }, set: { model.setPref(key, .bool($0)) }))
            .foregroundStyle(Theme.text).tint(Theme.sky)
            .padding(.horizontal, 16).padding(.vertical, 8)
            .rowLine()
    }
}

/// Nova lista neste aparelho (sem conta).
struct PlaylistFormPage: View {
    @Environment(AppModel.self) private var model
    /// A lista a editar (nil: uma nova).
    let editing: Playlist?
    let onDone: () -> Void
    @State private var form: PlaylistForm
    @State private var error: String?

    init(editing: Playlist? = nil, onDone: @escaping () -> Void) {
        self.editing = editing
        self.onDone = onDone
        _form = State(initialValue: editing.map { PlaylistForm($0) } ?? PlaylistForm())
    }

    var body: some View {
        let s = model.strings
        NavigationStack {
            Form {
                // Na conta, o tipo de uma lista não muda (como na TV: para outro tipo cria-se uma lista nova).
                if editing == nil || !model.hasAccount {
                    Picker("", selection: Binding(get: { form.type }, set: { form.setType($0, deviceMac: model.deviceMac) })) {
                        Text("Xtream").tag(PlaylistType.xtream)
                        Text("M3U").tag(PlaylistType.m3u)
                        if !model.hasAccount || form.type == .stalker { Text("Stalker").tag(PlaylistType.stalker) }
                    }
                    .pickerStyle(.segmented)
                }
                TextField(s.r("name"), text: $form.name)
                if form.type == .xtream {
                    TextField(s.r("server"), text: $form.server).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField(s.r("username"), text: $form.username).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField(s.r("password"), text: $form.password)
                } else if form.type == .stalker {
                    TextField(s.t("Portal URL", "URL do portal"), text: $form.server).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField(s.t("MAC address", "Endereço MAC"), text: $form.username).textInputAutocapitalization(.characters).autocorrectionDisabled()
                    Text(s.t("Give this MAC to your provider so they can activate it, or enter the one they gave you.", "Dá este MAC ao teu fornecedor para ele o ativar, ou escreve o que ele te deu.")).font(.goat(.footnote)).foregroundStyle(.secondary)
                    TextField("Serial", text: $form.serial).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Device ID", text: $form.deviceId).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Device ID 2", text: $form.deviceId2).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Signature", text: $form.signature).textInputAutocapitalization(.never).autocorrectionDisabled()
                } else {
                    TextField(s.r("playlist_url"), text: $form.url).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                }
                TextField(s.r("epg_url"), text: $form.epgUrl).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                if let error { Text(error).foregroundStyle(Theme.error) }
            }
            // No arranque, no iPad, enche o ecrã todo (nas outras é uma folha, mais estreita do que isto).
            .padColumn(680)
            .navigationTitle(editing == nil ? s.addPlaylist : s.r("edit"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(s.r("cancel"), action: onDone) }
                ToolbarItem(placement: .confirmationAction) {
                    Button(s.r("save")) {
                        Task {
                            error = await model.savePlaylist(id: editing?.id, form: form)
                            if error == nil { onDone() }
                        }
                    }
                }
            }
        }
    }
}

/// A lista de reserva de uma lista: nenhuma ou outra das listas; por baixo, quantos canais ela tem (como na TV).
private struct PhoneBackupPlaylistPicker: View {
    @Environment(AppModel.self) private var model
    let playlist: Playlist
    let onClose: () -> Void

    var body: some View {
        let s = model.strings
        let current = model.backupOf(playlist.id)?.id
        NavigationStack {
            List {
                Section {
                    row(s.r("backup_playlist_none"), current == nil) { model.setBackupPlaylist(playlist.id, nil) }
                    ForEach(model.playlists.filter { $0.id != playlist.id }) { p in
                        row(p.name, current == p.id) { model.setBackupPlaylist(playlist.id, p.id) }
                    }
                } footer: {
                    Text(model.backupSubtitle(playlist.id))
                }
                if current != nil {
                    // Automático (com as escolhas à mão por cima) ou só os canais escolhidos à mão.
                    Section(s.r("backup_mode")) {
                        let manual = model.backupManual(playlist.id)
                        row(s.r("backup_channel_auto"), !manual) { model.setBackupManual(playlist.id, false) }
                        row(s.r("backup_mode_manual"), manual) { model.setBackupManual(playlist.id, true) }
                    }
                    Section {
                        NavigationLink {
                            PhoneBackupChannelsList(playlistId: playlist.id)
                        } label: {
                            VStack(alignment: .leading) {
                                Text(s.r("backup_channels")).foregroundStyle(Theme.text)
                                Text(s.r("backup_channels_sub")).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                            }
                        }
                    }
                }
            }
            .navigationTitle(s.r("backup_playlist"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button(s.r("done")) { onClose() } } }
        }
        .task(id: "\(current ?? "")|\(model.backupManual(playlist.id))|\(model.prefs.backupChannels.description)") { model.checkBackupCoverage(playlist.id) }
    }

    private func row(_ title: String, _ checked: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                Text(title).foregroundStyle(Theme.text)
                Spacer()
                if checked { Image(systemName: "checkmark").foregroundStyle(Theme.sky) }
            }
        }
    }
}

/// Os failovers do canal a ver (como o painel da TV, ver BackupChannelPanel): a lista numerada, com a etiqueta da lista
/// de cada um, a pega para os arrastar e, ao manter carregado (ou deslizar), "Tirar"; por baixo, "Juntar um canal" (uma
/// página com a pesquisa nas duas listas e os sugeridos; um toque junta e volta), "Experimentar agora" e "Voltar ao
/// automático" (só com uma escolha à mão).
private struct PhoneBackupChannelSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let channel: Channel
    /// A lista principal (nil = a em uso) e se há "Experimentar agora" (não nas Definições, onde nada está a dar).
    var mainId: String? = nil
    var canTry = true
    @State private var choices: BackupChoices?
    @State private var loading = true
    @State private var adding = false

    var body: some View {
        let s = model.strings
        List {
                if loading {
                    Text(s.r("backup_checking")).foregroundStyle(Theme.textFaint)
                } else if let choices {
                    let failovers = choices.failovers
                    Section {
                        ForEach(Array(failovers.enumerated()), id: \.element) { i, f in
                            HStack(spacing: 12) {
                                Text("\(i + 1)").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textFaint).frame(width: 22)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(choices.channel(of: f)?.name ?? "").foregroundStyle(Theme.text).lineLimit(1)
                                    // O que se passou com a fonte esta semana (ver SourceHistory).
                                    if let history = model.failoverHistory(choices, f) {
                                        Text(history).font(.goat(.footnote)).foregroundStyle(Theme.textFaint).lineLimit(2)
                                    }
                                }
                                Spacer(minLength: 8)
                                PhoneSourceTag(text: model.failoverSource(choices, f))
                            }
                            .contextMenu {
                                Button(role: .destructive) { save(failovers.filter { $0 != f }) } label: {
                                    Label(s.r("backup_failover_remove"), systemImage: "trash")
                                }
                            }
                        }
                        .onMove { from, to in
                            var list = failovers
                            list.move(fromOffsets: from, toOffset: to)
                            save(list)
                        }
                        .onDelete { rows in
                            var list = failovers
                            list.remove(atOffsets: rows)
                            save(list)
                        }
                        Button { adding = true } label: {
                            Label(s.r("backup_add_channel"), systemImage: "plus").foregroundStyle(Theme.text)
                        }
                    } header: {
                        Text(failovers.isEmpty ? s.r("backup_none_note", channel.name) : s.r("backup_failovers_intro", channel.name)).textCase(nil)
                    } footer: {
                        if !failovers.isEmpty { Text(s.r("backup_failovers_hint_phone")) }
                    }
                    if (canTry && !failovers.isEmpty) || !choices.automatic {
                        Section {
                            if canTry, !failovers.isEmpty {
                                Button {
                                    model.tryBackup(failovers)
                                    dismiss()
                                } label: { Label(s.r("backup_channel_try"), systemImage: "play.fill").foregroundStyle(Theme.text) }
                            }
                            if !choices.automatic {
                                Button { save(nil) } label: {
                                    Label {
                                        VStack(alignment: .leading) {
                                            Text(s.r("backup_reset_auto")).foregroundStyle(Theme.text)
                                            Text(model.backupAutoLabel(choices)).font(.footnote).foregroundStyle(Theme.textFaint)
                                        }
                                    } icon: { Image(systemName: "arrow.counterclockwise") }
                                }
                            }
                        }
                    }
                } else {
                    Text(s.r("backup_unavailable", (mainId ?? model.content?.playlist.id).flatMap { model.backupOf($0)?.name } ?? "")).foregroundStyle(Theme.textFaint)
                }
        }
        // As pegas para arrastar os failovers (e o "−" para os tirar) ficam sempre à vista.
        .environment(\.editMode, .constant(.active))
        .navigationTitle(canTry ? s.r("backup_channel") : channel.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { if canTry { ToolbarItem(placement: .cancellationAction) { Button(s.r("close")) { dismiss() } } } }
        .presentationDetents([.medium, .large])
        .playerSheet()
        .navigationDestination(isPresented: $adding) {
            if let choices {
                PhoneBackupAdd(channel: channel, choices: choices) { list in
                    save(list)
                    adding = false
                }
            }
        }
        .task {
            choices = await model.backupChoices(channel, mainId: mainId)
            loading = false
        }
    }

    private func save(_ list: [String]?) {
        guard let main = choices?.mainId else { return }
        choices?.choice = list
        model.setBackupChoice(main, channel.key, list)
    }
}

/// "Juntar um canal" (iPhone): a pesquisa nas duas listas e os sugeridos; um toque junta o canal no fim dos failovers e
/// volta ([onDone] com a lista nova, ou nil se já lá estava).
private struct PhoneBackupAdd: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let choices: BackupChoices
    let onDone: ([String]?) -> Void
    @State private var query = ""
    @State private var results: [BackupHit] = []

    var body: some View {
        let s = model.strings
        let added = Set(choices.failovers)
        let list = query.trimmingCharacters(in: .whitespaces).isEmpty ? choices.suggested : results
        List {
            Section {
                TextField(s.r("backup_channel_search_all"), text: $query)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
            }
            Section(query.isEmpty ? s.r("backup_suggested") : s.r("backup_channel_results")) {
                ForEach(list) { hit in
                    let f = choices.failover(hit.channel, fromMain: hit.fromMain)
                    let already = added.contains(f)
                    Button { onDone(already ? choices.failovers : choices.toggled(f)) } label: {
                        HStack {
                            VStack(alignment: .leading) {
                                Text(hit.channel.name).foregroundStyle(already ? Theme.textFaint : Theme.text)
                                if already { Text(s.r("backup_already_added")).font(.goat(.footnote)).foregroundStyle(Theme.textFaint) }
                            }
                            Spacer(minLength: 8)
                            PhoneSourceTag(text: model.failoverSource(choices, f))
                        }
                    }
                }
            }
        }
        .navigationTitle(s.r("backup_add_channel"))
        .navigationBarTitleDisplayMode(.inline)
        .task(id: query) {
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            results = model.searchBackup(choices, query, except: channel.key)
        }
    }
}

/// A etiqueta pequena com a lista de um failover ("Backup", "Esta lista").
private struct PhoneSourceTag: View {
    let text: String

    var body: some View {
        Text(text).font(.caption.weight(.medium)).foregroundStyle(Theme.textFaint)
            .padding(.horizontal, 8).padding(.vertical, 2)
            .background(Theme.ink.opacity(0.08), in: Capsule())
    }
}

/// A lista "Canais de reserva" no iPhone (como na TV): filtros, pesquisa pelo nome do canal e, ao tocar, a escolha do
/// canal da reserva (sem "Experimentar agora").
private struct PhoneBackupChannelsList: View {
    @Environment(AppModel.self) private var model
    let playlistId: String
    @State private var filter = ChannelMatch.Filter.all
    @State private var query = ""

    var body: some View {
        let s = model.strings
        Group {
            if let review = model.backupReview(playlistId) {
                List {
                    Section {
                        Picker(s.r("backup_channels"), selection: $filter) {
                            ForEach(ChannelMatch.Filter.allCases, id: \.self) { f in
                                Text("\(model.backupFilterLabel(f)) (\(review.rows.filter { $0.passes(f) }.count))").tag(f)
                            }
                        }
                    }
                    Section {
                        ForEach(model.backupRows(review, filter, query), id: \.main) { row in
                            let text = model.backupRowText(review, row)
                            NavigationLink {
                                PhoneBackupChannelSheet(channel: review.main.channels[row.main], mainId: playlistId, canTry: false)
                            } label: {
                                VStack(alignment: .leading) {
                                    Text(text.title).foregroundStyle(Theme.text)
                                    Text(text.subtitle).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                                }
                            }
                        }
                    }
                }
                .searchable(text: $query, prompt: s.r("backup_channel_search", review.main.playlist.name))
            } else {
                Text(s.r("backup_checking")).foregroundStyle(Theme.textFaint)
            }
        }
        .navigationTitle(s.r("backup_channels"))
        .navigationBarTitleDisplayMode(.inline)
        .task(id: model.prefs.backupChannels) { model.checkBackupCoverage(playlistId) }
    }
}

/// O filtro de países da lista em uso: só os grupos dos países marcados ficam à vista (nenhum marcado = todos).
private struct PhoneGroupCountries: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let s = model.strings
        let chosen = model.groupCountries
        let locale = Locale(identifier: s.lang)
        List {
            if !chosen.isEmpty {
                Section { Button(s.r("countries_clear")) { model.clearGroupCountries() } }
            }
            Section(s.r("countries_header")) {
                ForEach(model.groupCountryCounts, id: \.code) { c in
                    Button {
                        model.setGroupCountry(c.code, !chosen.contains(c.code))
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(GroupCountry.name(c.code, locale: locale, noneName: s.r("countries_none"))).foregroundStyle(Theme.text)
                                Text(s.plural("groups_count", c.count)).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                            }
                            Spacer()
                            if chosen.contains(c.code) { Image(systemName: "checkmark").foregroundStyle(Theme.sky) }
                        }
                    }
                }
            }
        }
        .navigationTitle(s.r("countries"))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// O diário do player neste telemóvel (o mesmo que vai no relatório), da linha mais recente para a mais antiga.
private struct PhonePlaybackHistory: View {
    @Environment(AppModel.self) private var model
    @State private var lines = Journal.entries

    var body: some View {
        let s = model.strings
        List {
            if lines.isEmpty {
                Text(s.r("playback_history_empty")).foregroundStyle(.secondary)
            }
            ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                VStack(alignment: .leading, spacing: 2) {
                    Text(line.text).font(.goat(.subheadline))
                    Text(line.time).font(.goat(.caption1)).foregroundStyle(.secondary)
                }
            }
        }
        .navigationTitle(s.r("playback_history"))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Modo TV Pro: as fontes do canal a ver (como o painel da TV, ver ProSourcesPanel), da melhor para a pior. Tocar numa
/// abre-a já (e as seguintes ficam como failovers dela).
private struct PhoneProSourcesSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let channel: Channel

    var body: some View {
        let s = model.strings
        List {
            Section {
                ForEach(model.proSources(channel)) { src in
                    Button {
                        model.tryProSource(src.index)
                        dismiss()
                    } label: {
                        HStack(spacing: 12) {
                            Text("\(src.index + 1)").font(.headline.monospacedDigit()).foregroundStyle(Theme.textFaint).frame(width: 24, alignment: .leading)
                            VStack(alignment: .leading, spacing: 2) {
                                Text([AppModel.qualityLabel(src.quality), src.playlistName].compactMap { $0 }.joined(separator: " · "))
                                    .foregroundStyle(Theme.text).lineLimit(1)
                                Text(src.channelName).font(.goat(.footnote)).foregroundStyle(Theme.textDim).lineLimit(1)
                                // O que se passou com a fonte esta semana (ver SourceHistory).
                                if let history = src.history { Text(history).font(.goat(.footnote)).foregroundStyle(Theme.textFaint).lineLimit(2) }
                            }
                            Spacer(minLength: 0)
                            if src.down { Text(s.r("pro_source_down")).font(.goat(.footnote)).foregroundStyle(Theme.error) }
                        }
                    }
                }
            } footer: {
                Text(s.r("pro_sources_intro"))
            }
        }
        .navigationTitle("\(channel.name) · \(s.r("pro_sources"))")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Várias listas de favoritos (Definições → Canais, desligado por defeito): ligar e, ligado, as listas da lista aberta —
/// tocar muda o nome, deslizar (ou o menu de cada uma) apaga — e juntar uma. Como a página das listas de favoritos do Android.
private struct PhoneFavoriteListsSheet: View {
    @Environment(AppModel.self) private var model
    let onClose: () -> Void
    /// A lista a mudar de nome (e o nome a escrever).
    @State private var renaming: FavoriteList?
    @State private var name = ""

    var body: some View {
        let s = model.strings
        NavigationStack {
            List {
                Section {
                    Toggle(isOn: Binding(get: { model.prefs.favoriteListsOn }, set: { model.setPref(FavoriteLists.onKey, .bool($0)) })) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(s.r("favorite_lists"))
                            Text(s.r("favorite_lists_sub")).font(.goat(.footnote)).foregroundStyle(Theme.textDim)
                        }
                    }
                }
                if model.prefs.favoriteListsOn, let playlist = model.content?.playlist {
                    Section(playlist.name) {
                        ForEach(model.favoriteLists) { l in
                            Button {
                                name = l.name
                                renaming = l
                            } label: {
                                LabeledContent(l.name, value: "\(l.keys.count)")
                            }
                            .contextMenu {
                                Button(role: .destructive) { model.removeFavoriteList(l.id) } label: { Label(s.r("favorite_list_delete"), systemImage: "trash") }
                            }
                        }
                        .onDelete { rows in
                            let lists = model.favoriteLists
                            for i in rows where lists.indices.contains(i) { model.removeFavoriteList(lists[i].id) }
                        }
                        if model.favoriteLists.count < FavoriteLists.maxLists {
                            Button(s.r("favorite_list_new")) { model.addFavoriteList() }
                        }
                    }
                }
            }
            .navigationTitle(s.r("favorite_lists"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("OK", action: onClose) } }
            .alert(s.r("favorite_list_rename"), isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
                TextField("", text: $name)
                Button("OK") {
                    if let l = renaming { model.renameFavoriteList(l.id, to: name) }
                    renaming = nil
                }
                Button(s.r("cancel"), role: .cancel) { renaming = nil }
            }
        }
    }
}
