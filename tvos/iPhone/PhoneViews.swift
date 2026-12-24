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
private let cardShape = RoundedRectangle(cornerRadius: 18, style: .continuous)

private let listShape = RoundedRectangle(cornerRadius: 12, style: .continuous)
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

    var body: some View {
        ZStack {
            RootBackdrop()
            switch model.screen {
            case .starting:
                GoatLogoView(intro: false)
            case .loading(let name):
                // O mesmo logo da abertura, no mesmo sítio, com o que se está a carregar por baixo.
                GoatLogoView(intro: false, message: name.isEmpty ? nil : model.strings.loading(name))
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
                .transition(.opacity)
                // Ao sair, o SwiftUI punha-a por baixo do resto, e ela cortava em vez de se desvanecer.
                .zIndex(1)
            }
            // Versão nova: uma folha em baixo (na TV é um cartão no player).
            if introDone {
                PhoneUpdateSheet { sharedIPA = $0 }
            }
            if let toast = model.toast {
                VStack {
                    Text(toast).font(.goat(.subheadline)).padding(.horizontal, 18).padding(.vertical, 10)
                        .background(SystemGlass(shape: Capsule()))
                    Spacer()
                }
                .padding(.top, 8)
                .allowsHitTesting(false)
                .zIndex(2)
            }
        }
        // Terminou a sessão: as últimas imagens dos canais vão com ela (ver LastPictures).
        .onChange(of: model.screen) { _, screen in
            if screen == .welcome { LastPictures.shared.clear() }
        }
        .sheet(item: $sharedIPA) { ShareSheet(url: $0.url) }
        // Várias listas de favoritos: a estrela pergunta para que lista vai o canal.
        .favoritePicker()
        // The app closed on its own last time: offer to send the report.
        .crashPrompt()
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
                        .background(Theme.accent(model.prefs.accent), in: RoundedRectangle(cornerRadius: 6))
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

private struct PhoneError: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    @State private var adding = false
    @State private var askingSignOut = false
    @State private var showingSettings = false

    var body: some View {
        let s = model.strings
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text(info.title).font(.title2.bold())
                if let cause = info.cause { Text(cause).foregroundStyle(Theme.textDim) }
                ForEach(info.fixes, id: \.self) { Text("• \($0)").font(.goat(.subheadline)).foregroundStyle(Theme.textDim) }
                Group {
                    if model.isLocal || model.playlists.isEmpty { MenuRow(s.r("add_playlist")) { adding = true } }
                    MenuRow(s.r("retry")) { model.retry() }
                    // Como na TV: com listas, as Definições (mudar de lista, editá-la, removê-la); sem conta, ligar uma.
                    if !model.playlists.isEmpty { MenuRow(s.r("settings")) { showingSettings = true } }
                    if model.hasAccount {
                        MenuRow(s.r("logout")) {
                            if model.signOutNeedsPin { askingSignOut = true } else { model.signOut() }
                        }
                    } else {
                        MenuRow(s.r("connect_account")) { model.connectAccount() }
                    }
                }
                .background(cardFill, in: cardShape)
            }
            .padding(20)
            .padColumn()
        }
        .sheet(isPresented: $adding) { PlaylistFormPage { adding = false } }
        .sheet(isPresented: $showingSettings) { MenuTab().presentationDetents([.large]) }
        .modifier(SignOutPrompt(isPresented: $askingSignOut))
    }
}

/// Terminar sessão pede o PIN, quando há um (em todos os botões, como na TV).
private struct SignOutPrompt: ViewModifier {
    @Environment(AppModel.self) private var model
    @Binding var isPresented: Bool
    @State private var pin = ""

    func body(content: Content) -> some View {
        content.alert(model.strings.r("enter_pin"), isPresented: $isPresented) {
            SecureField("PIN", text: $pin).keyboardType(.numberPad)
            Button("OK") {
                if model.checkPin(pin) { model.signOut() } else { model.showToast(model.pinRejected()) }
                pin = ""
            }
            Button(model.strings.r("cancel"), role: .cancel) { pin = "" }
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
    @State private var homePinFor: ChannelGroup?
    @State private var homePin = ""
    @State private var channelPinText = ""
    /// Áudio, legendas ou temporizador, cada um no seu botão (por baixo do vídeo).
    @State private var playerOption: PlayerOption?
    @State private var showRecordings = PhoneMain.startRecordings
    @State private var showSports = false
    /// iPad: o ecrã inteiro é um botão (lá não se roda para o ter).
    @State private var expanded = false
    /// A app está numa janela do iPad (ver windowButtons).
    @State private var windowed = false
    /// O canal extra que se ouve (o leitor dele, ver AppModel.extraPlayers); nil = o principal.
    @State private var focus: Int?
    /// Um programa com lembrete vai começar (o cartão em cima, como no Android); com a definição, os segundos até mudar.
    @State private var reminder: AppModel.Reminder?
    @State private var reminderLeft: Int?

    /// O desenho do iPad (PadMain): só com espaço. Numa janela estreita (Split View) fica o do iPhone.
    private var wide: Bool { Self.isPad && horizontal == .regular && vertical != .compact }
    private static var isPad: Bool { UIDevice.current.userInterfaceIdiom == .pad }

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

    /// Abriu-se um canal: sai do ecrã inicial.
    private func played() {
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
                    onOption: { playerOption = $0 }, onLockedGroup: { homePinFor = $0 }, onSports: { showSports = true })
                // Em árabe, os ecrãs largos ficam ao contrário (a língua é a da app, e não só a do sistema).
                .environment(\.layoutDirection, model.strings.lang == "ar" ? .rightToLeft : .leftToRight)
        } else {
            phone
        }
    }

    private var phone: some View {
        let settings = tab == .menu
        // A dar: em grande no separador TV, ou no mini-leitor por cima dos separadores (no início, no guia...).
        let video = !settings && !stopped
        let big = video && tab == .tv && !home
        let landscape = filled
        return GeometryReader { geo in
        let buttons = geo.windowButtons
        VStack(spacing: 0) {
            if big {
                // Ao alto, 16:9 com a largura toda; deitado, o ecrã todo.
                VideoPane(place: landscape ? .full : .phone, focus: $focus, onGuide: { epgFor = model.current },
                          onExpand: Self.isPad ? { expanded.toggle() } : nil)
                    .overlay(alignment: .topLeading) { PhoneRecBadge().padding(.top, landscape ? 0 : buttons.height) }
                    .frame(maxWidth: .infinity, maxHeight: landscape ? .infinity : nil)
                    .frame(height: landscape ? nil : geo.size.width * 9 / (model.second == nil ? 16 : 8))
            }
            if !landscape {
                Group {
                    switch tab {
                    case .tv:
                        if !home {
                            VStack(spacing: 0) {
                                if let current = model.current {
                                    NowStrip(channel: current, onGuide: { epgFor = current }, onOption: { playerOption = $0 }) { home = true }
                                }
                                ChannelsTab(epgFor: $epgFor)
                            }
                        } else if let id = homeGroup {
                            VStack(spacing: 0) {
                                ZStack {
                                    Text(model.groups.first { $0.id == id }?.name ?? "").font(.goat(.headline)).lineLimit(1).padding(.horizontal, 70)
                                    HStack {
                                        Button { homeGroup = nil } label: {
                                            HStack(spacing: 2) { Image(systemName: "chevron.left").font(.body.weight(.semibold)); Text("TV") }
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
                .frame(maxHeight: .infinity)
                // Numa janela do iPad, as páginas começam por baixo dos botões dela (a barra das Definições já os evita).
                .safeAreaInset(edge: .top, spacing: 0) { Color.clear.frame(height: big || settings ? 0 : buttons.height) }
                // A barra fica colada ao fundo do ecrã, por baixo da lista.
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    VStack(spacing: 0) {
                        if video, !big {
                            MiniPlayer(onOpen: { tab = .tv; home = false }, onClose: { stopped = true; model.player.stop() })
                                .padding(.horizontal, 8).padding(.bottom, 8)
                        }
                        // Tocar em "TV" já na TV volta ao ecrã inicial (o canal continua no mini-leitor).
                        TabRow(tab: $tab) { if $0 == .tv { home = true; homeGroup = nil } }
                    }
                }
            }
        }
        .environment(\.windowButtons, buttons)
        }
    }

    var body: some View {
        layout
        .sheet(item: $epgFor) { GuideSheet(channel: $0).environment(\.played, played) }
        .sheet(item: $playerOption) {
            PlayerOptionsSheet(player: focus.map { model.extraPlayers[$0] } ?? model.player, option: $0).environment(\.sentToTv, sentToTv)
        }
        .sheet(isPresented: $showRecordings) { PhoneRecordings().environment(\.played, played) }
        .sheet(isPresented: $showSports) { PhoneSports().environment(\.played, played) }
        // Mudar de canal com uma gravação a decorrer: o fornecedor só deixa uma ligação.
        // Em pausa ou atrás do direto, o mesmo cartão com outras palavras: o que está guardado apaga-se.
        .alert(model.switchPrompt.map { $0.live ? model.strings.r("behind_switch_title") : model.strings.r("recording_switch_title", $0.title) } ?? "",
               isPresented: Binding(get: { model.switchPrompt != nil }, set: { if !$0, model.switchPrompt != nil { model.answerSwitch(stop: false) } })) {
            let live = model.switchPrompt?.live == true
            Button(model.strings.r(live ? "behind_switch_go" : "recording_stop_and_switch"), role: .destructive) { model.answerSwitch(stop: true) }
            Button(model.strings.r(live ? "behind_switch_stay" : "recording_keep"), role: .cancel) { model.answerSwitch(stop: false) }
        } message: {
            Text(model.strings.r(model.switchPrompt?.live == true ? "behind_switch_text" : "recording_switch_text"))
        }
        // Uma marcada noutro canal quase a começar: mudar para gravar, ou não gravar (sem resposta, muda à hora).
        .alert(model.recordings.prompt.map { model.strings.r("recording_soon", $0.channelName) } ?? "",
               isPresented: Binding(get: { model.recordings.prompt != nil && model.switchPrompt == nil }, set: { _ in })) {
            if let r = model.recordings.prompt {
                Button(model.strings.r("recording_switch_to", r.channelName)) { model.answerRecordingPrompt(r.id, switchChannel: true) }
                Button(model.strings.r("recording_skip"), role: .cancel) { model.answerRecordingPrompt(r.id, switchChannel: false) }
            }
        } message: {
            Text(model.recordings.prompt?.title ?? "")
        }
        .environment(\.played, played)
        .environment(\.sentToTv, sentToTv)
        .alert(model.strings.r("enter_pin"), isPresented: Binding(get: { homePinFor != nil }, set: { if !$0 { homePinFor = nil } })) {
            SecureField("PIN", text: $homePin).keyboardType(.numberPad)
            Button("OK") {
                if let g = homePinFor {
                    if model.unlockGroup(g.id, pin: homePin) { homeGroup = g.id } else { model.showToast(model.pinRejected()) }
                }
                homePin = ""
            }
            Button(model.strings.r("cancel"), role: .cancel) { homePin = "" }
        }
        // Um canal com PIN pedido (lista, guia, lembrete): o PIN, e depois abre (ou, do cadeado, tira-lhe o PIN).
        .alert(model.channelPin.map { $0.removeLock ? model.strings.r("enter_pin") : model.strings.r("group_locked", $0.channel.name) } ?? "",
               isPresented: Binding(get: { model.channelPin != nil }, set: { if !$0 { model.channelPin = nil } })) {
            let request = model.channelPin
            SecureField("PIN", text: $channelPinText).keyboardType(.numberPad)
            Button("OK") {
                if !model.unlockChannel(channelPinText, for: request) { model.showToast(model.pinRejected()) }
                channelPinText = ""
            }
            Button(model.strings.r("cancel"), role: .cancel) { channelPinText = "" }
        }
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
        // Temporizador: aviso no último minuto; ao acabar, para e sai da app.
        .task(id: model.sleepAt) {
            var warned = false
            while let at = model.sleepAt, !Task.isCancelled {
                let left = at.timeIntervalSinceNow
                if left <= 0 {
                    model.sleepNow()
                    return
                }
                if left <= 60, !warned {
                    warned = true
                    model.showToast(model.strings.r("sleep_soon", "\(Int(left.rounded(.up)))"))
                }
                try? await Task.sleep(for: .seconds(left <= 61 ? 1 : min(left - 60, 30)))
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
        // Com "os lembretes mudam de canal": muda sozinho ao fim de uns segundos (o X fica neste canal).
        .task(id: reminder?.id) {
            reminderLeft = nil
            guard let r = reminder, model.prefs.reminderSwitch else { return }
            for s in stride(from: AppModel.reminderSwitchSeconds, through: 1, by: -1) {
                reminderLeft = s
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled { return }
            }
            answerReminder(r, watch: true)
        }
        .overlay(alignment: .top) {
            if let r = reminder {
                HStack(spacing: 8) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(r.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                        Text(reminderLeft.map { "\(r.channelName) · \(model.strings.r("recording_switching_in", "\($0)"))" } ?? r.channelName)
                            .font(.goat(.footnote)).foregroundStyle(Theme.textDim).monospacedDigit()
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Button { answerReminder(r, watch: true) } label: { Image(systemName: "play.fill").frame(width: 40, height: 40) }
                    Button { answerReminder(r, watch: false) } label: { Image(systemName: "xmark").frame(width: 40, height: 40) }
                }
                .foregroundStyle(Theme.text)
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 16).fill(Theme.notice))
                .frame(maxWidth: Self.isPad ? 520 : .infinity)
                .padding(12)
                .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .animation(.easeOut(duration: 0.2), value: reminder?.id)
    }
}

struct VideoPane: View {
    /// Onde está o vídeo: ao alto por cima da lista (`phone`), no ecrã todo (`full`), no iPad com a lista ao lado (`page`)
    /// ou no canto do iPad (`mini`, sem botões nenhuns aqui: ver PadMini).
    enum Place { case phone, full, page, mini }

    @Environment(AppModel.self) private var model
    @Environment(\.sentToTv) private var sentToTv
    @Environment(\.windowButtons) private var windowButtons
    @Environment(\.windowTop) private var windowTop
    let place: Place
    /// O canal extra que se ouve (o leitor dele); nil = o principal. A lista do iPad muda o canal que se ouve.
    @Binding var focus: Int?
    let onGuide: () -> Void
    /// iPad: entra no ecrã inteiro e sai dele. No iPhone é nil: roda-se.
    var onExpand: (() -> Void)?
    /// iPad: abre o menu por cima do vídeo.
    var onMenu: (() -> Void)?
    /// iPad: encolhe para o mini-leitor e volta à página de onde se veio.
    var onMinimize: (() -> Void)?
    @State private var option: PlayerOption?
    @State private var seekDelta: Int64 = 0
    @State private var seekBase: Int64 = 0
    @State private var seekTask: Task<Void, Never>?
    @State private var scrub: Double?
    @State private var controls = true
    @State private var touched = 0
    /// A escolher o canal de um lugar: o do extra que muda, ou nil para juntar mais um.
    @State private var pickSlot: Int?
    @State private var pickingSecond = false
    @State private var explaining = false
    /// iPad, com vários canais: o que se ouve fica na imagem grande e os outros por baixo (senão, todos iguais).
    @AppStorage("pad_multi_big") private var multiBig = false

    private var fullscreen: Bool { place == .full }
    private var pad: Bool { onExpand != nil }
    /// Mais do que um canal no ecrã.
    private var multi: Bool { !model.extras.isEmpty }
    /// O canal que se ouve é um extra.
    private var focusSecond: Bool { focus != nil }
    /// O lugar do extra que se ouve (nil: o principal).
    private var focusSlot: Int? { focus.flatMap { e in model.extras.firstIndex { $0.engine == e } } }

    /// Um vídeo. O vídeo é uma vista UIKit: sem desligar os toques, fica com eles e os gestos nem sempre os recebem.
    /// Com vários canais, tocar num que está em silêncio passa-lhe o som.
    private func videoTile(_ view: UIView, engine: Int?, name: String, status: String?) -> some View {
        let audible = focus == engine
        let framed = pad && multi && place != .mini
        let shape = RoundedRectangle(cornerRadius: framed ? 12 : 0, style: .continuous)
        return ZStack {
            VideoSurface(view: view).allowsHitTesting(false)
            if multi, let status {
                Text(status).font(.goat(.footnote)).foregroundStyle(OnPicture.phoneDim)
                    .padding(.horizontal, pad ? 12 : 0).padding(.vertical, pad ? 6 : 0)
                    .background(pad ? Color.black.opacity(0.6) : .clear, in: Capsule())
            }
            if multi, audible, place != .mini {
                shape.strokeBorder(Theme.accent(model.prefs.accent), lineWidth: pad ? 3 : 2).allowsHitTesting(false)
            }
        }
        .clipShape(shape)
        .overlay(alignment: .bottomLeading) {
            if framed, controls {
                HStack(spacing: 6) {
                    if audible { Image(systemName: "speaker.wave.2.fill").font(.system(size: 11, weight: .semibold)) }
                    Text(name).font(.goat(size: 13, weight: .semibold)).lineLimit(1)
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 10).padding(.vertical, 6)
                .background(Color.black.opacity(0.6), in: Capsule())
                .padding(10)
                .allowsHitTesting(false)
            }
        }
        // Em baixo: em cima estão os botões do leitor.
        .overlay(alignment: .bottomTrailing) {
            // O principal só se fecha se outro da mesma lista puder ficar no lugar dele.
            if framed, controls, engine != nil || heir != nil {
                Button { closeTile(engine) } label: {
                    Image(systemName: "xmark").font(.system(size: 12, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 30, height: 30)
                        .background(Color.black.opacity(0.6), in: Circle())
                        .padding(8).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(model.strings.r("close_this_channel"))
            }
        }
        .contentShape(Rectangle())
        .onTapGesture {
            if multi, !audible {
                focus = engine
                controls = true
            } else {
                controls.toggle()
            }
            touched += 1
        }
    }

    /// Enquanto um canal não dá: a sintonizar, ou sem sinal (a voltar a tentar). No iPhone, o nome dele.
    private func tileStatus(_ p: PlayerEngine, name: String) -> String? {
        if !pad { return p === model.player || p.state == .playing ? nil : name }
        switch p.state {
        case .playing: return p.reconnects > 0 ? model.strings.r("no_signal") : nil
        case .failed: return model.strings.r("no_signal")
        default: return p.reconnects > 0 ? model.strings.r("no_signal") : model.strings.r("tuning")
        }
    }

    /// O extra que pode passar a principal: o primeiro da lista aberta.
    private var heir: Int? { model.extras.firstIndex { $0.content.playlist.id == model.content?.playlist.id } }

    /// Fecha um canal; ao fechar o principal, o primeiro extra da mesma lista fica no lugar dele.
    private func closeTile(_ engine: Int?) {
        touched += 1
        if let engine {
            if let slot = model.extras.firstIndex(where: { $0.engine == engine }) { model.closeExtra(slot) }
        } else if let heir {
            let channel = model.extras[heir].channel
            model.closeExtra(heir)
            model.play(channel, from: model.groupFor(channel))
        }
    }

    private func applyAudio() {
        if focus != nil, focusSlot == nil { focus = nil }
        model.player.setMuted(multi && focus != nil)
        for (i, p) in model.extraPlayers.enumerated() { p.setMuted(i != focus) }
    }

    private func zap(_ delta: Int) {
        if let slot = focusSlot { model.zapExtra(slot, delta) } else { model.zap(delta) }
    }

    /// Com dois canais no iPhone: lado a lado deitado, um por cima do outro ao alto. No iPad, até quatro (TileGrid).
    private var tileLayout: AnyLayout {
        if pad { return AnyLayout(TileGrid(big: multiBig ? (focusSlot.map { $0 + 1 } ?? 0) : nil, gap: place == .mini ? 2 : 6)) }
        return fullscreen ? AnyLayout(HStackLayout(spacing: 2)) : AnyLayout(VStackLayout(spacing: 2))
    }

    private var tiles: some View {
        tileLayout {
            let main = model.current?.name ?? ""
            videoTile(model.player.view, engine: nil, name: main, status: tileStatus(model.player, name: main))
            ForEach(Array(model.extras.enumerated()), id: \.element.engine) { _, extra in
                let p = model.player(of: extra)
                videoTile(p.view, engine: extra.engine, name: extra.channel.name, status: tileStatus(p, name: extra.channel.name))
            }
        }
    }

    /// Os vídeos do iPad não encostam às pontas (nem aos cantos redondos do ecrã), e mudam de sítio devagar.
    @ViewBuilder private var arranged: some View {
        if pad {
            tiles
                .padding(multi && place != .mini ? (fullscreen ? 12 : 8) : 0)
                .animation(.smooth(duration: 0.35), value: multiBig)
                .animation(.smooth(duration: 0.35), value: focus)
                .animation(.smooth(duration: 0.35), value: model.extras.map(\.engine))
        } else {
            tiles
        }
    }

    /// O que se diz por cima do vídeo quando ele não está a dar: a abrir, a voltar a ligar, um failover, ou o erro.
    @ViewBuilder private var notices: some View {
        if model.playbackError != nil, model.player.state == .failed {
            // O erro explicado fica por cima de tudo (mais abaixo): aqui não há nada a carregar.
        } else if !controls, (model.player.state == .playing && !model.player.hasPicture) {
            ProgressView().tint(.white)
        } else if !controls, model.player.state != .playing, model.player.reconnects == 0, let current = model.current {
            // A abrir: que está a carregar, e o quê (a voltar a ligar diz-o a pílula, mais abaixo).
            VStack(spacing: 10) {
                ProgressView().tint(.white)
                Text(model.strings.loading(current.name)).font(.goat(.subheadline)).foregroundStyle(OnPicture.phoneDim)
            }
        }
    }

    @ViewBuilder private var warnings: some View {
        // Não abriu: o erro explicado logo à primeira falha (como na TV), com a tentativa seguinte por baixo. Antes
        // só aparecia o título ao fim de todas as tentativas, e até lá parecia que estava a carregar.
        if let error = model.playbackError, model.player.state == .failed {
            PlaybackErrorCard(info: error, status: model.playbackStatus) { explaining = true }
        }
        // A abrir um failover (o canal não abriu): o mesmo, a dizer qual.
        if let failover = model.failoverConnecting, let current = model.current {
            VStack {
                if fullscreen {
                    TuningPill(channel: current.name, reconnecting: false, attempt: 0, nextTryAt: nil, waitSeconds: 0, scale: 0.55, failover: failover)
                        .padding(.top, 12)
                } else {
                    ReconnectIsland(channel: model.failoverConnectingParts?.name ?? failover, nextTryAt: nil, waitSeconds: 0,
                                    label: model.strings.r("backup_connecting"), badge: model.failoverConnectingParts?.position)
                        .padding(.top, 8)
                }
                Spacer()
            }
            .allowsHitTesting(false)
        }
        // Caiu e está a voltar a ligar: ao alto a pílula no topo; em ecrã inteiro a cápsula da TV.
        if model.player.reconnects > 0, let current = model.current {
            VStack {
                if fullscreen {
                    TuningPill(channel: current.name, reconnecting: true, attempt: model.player.reconnects,
                               nextTryAt: model.player.nextTryAt, waitSeconds: model.player.retryDelay, scale: 0.55)
                        .padding(.top, 12)
                } else {
                    ReconnectIsland(channel: current.name, nextTryAt: model.player.nextTryAt, waitSeconds: model.player.retryDelay)
                        .padding(.top, 8)
                }
                Spacer()
            }
            .allowsHitTesting(false)
        }
    }

    private var layers: some View {
        // No iPad o tamanho já vem certo de fora (até às pontas do ecrã).
        let edges: Edge.Set = fullscreen && !pad ? .all : []
        return ZStack {
            Color.black.ignoresSafeArea(edges: edges)
            arranged.ignoresSafeArea(edges: edges)
            // Uma rádio (só som): o logótipo, o nome e o programa no lugar da imagem preta.
            if model.isRadio, !multi, model.player.state != .failed, let channel = model.current {
                RadioView(channel: channel, logo: model.logo(for: channel), programme: model.currentProgramme,
                          label: model.strings.r("radio_label"), playing: model.player.state == .playing && !model.player.paused,
                          accent: model.prefs.accent, compact: !fullscreen)
                    .ignoresSafeArea(edges: edges)
                    .allowsHitTesting(false)
            }
            if place != .mini {
                // Com vários canais no iPad, cada imagem diz o que se passa com ela.
                if !(pad && multi) { notices }
                if controls { if pad && multi { multiOverlay } else { overlay } }
                if !(pad && multi) { warnings }
            }
        }
    }

    var body: some View {
        layers
        // (Por cima do vídeo é sempre escuro, também com as cores claras do iPad.)
        .environment(\.colorScheme, .dark)
        .contentShape(Rectangle())
        .onTapGesture { controls.toggle(); touched += 1 }
        .gesture(DragGesture(minimumDistance: 40).onEnded { v in
            guard abs(v.translation.height) > abs(v.translation.width) else { return }
            zap(v.translation.height < 0 ? 1 : -1)
        })
        .background { if pad, place != .mini { keys } }
        .task(id: touched) {
            try? await Task.sleep(for: .seconds(4))
            if !Task.isCancelled, scrub == nil { controls = false }
        }
        // Ao mudar de sítio (iPad), os botões mostram-se um bocadinho.
        .onChange(of: place) { controls = true; touched += 1 }
        .onChange(of: focus) { applyAudio() }
        .onChange(of: model.extras.map(\.channel.key)) { applyAudio() }
        .onChange(of: model.current?.key) { applyAudio() }
        .sheet(isPresented: $pickingSecond) {
            PhoneSecondPicker(slot: pickSlot) { content, channel, group in
                model.openExtra(content, channel, groupId: group, slot: pickSlot)
                pickingSecond = false
            } onClose: { pickingSecond = false }
        }
        .sheet(item: $option) {
            PlayerOptionsSheet(player: focus.map { model.extraPlayers[$0] } ?? model.player, option: $0)
                .environment(\.sentToTv, sentToTv)
        }
        .sheet(isPresented: $explaining) {
            if let error = model.playbackError { PlaybackErrorSheet(info: error) { explaining = false } }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIDevice.orientationDidChangeNotification)) { _ in
            PhoneOrientation.deviceMoved()
        }
    }

    /// Com um teclado ligado ao iPad: espaço pára e continua, ⌘↑ ⌘↓ mudam de canal (as setas sozinhas são do sistema), F
    /// enche o ecrã e Esc sai dele.
    private var keys: some View {
        ZStack {
            Button("") { pauseOrResume() }.keyboardShortcut(.space, modifiers: [])
            Button("") { zap(-1) }.keyboardShortcut(.upArrow, modifiers: .command)
            Button("") { zap(1) }.keyboardShortcut(.downArrow, modifiers: .command)
            Button("") { onExpand?() }.keyboardShortcut("f", modifiers: [])
            if fullscreen { Button("") { onExpand?() }.keyboardShortcut(.escape, modifiers: []) }
        }
        .opacity(0)
        .accessibilityHidden(true)
    }

    private func pauseOrResume() {
        // Parado pelo ecrã bloqueado ou pelo centro de controlo (sem pausa do direto): volta ao direto.
        if model.remoteStopped { model.remotePlay() } else { model.player.togglePause() }
        touched += 1
    }

    /// Escolher um canal para juntar ([slot] nil) ou para o lugar de um extra.
    private func pickChannel(_ slot: Int?) {
        pickSlot = slot
        pickingSecond = true
        touched += 1
    }

    /// As margens dos botões de cima: numa janela do iPad, ficam ao lado dos botões dela, que estão nesse canto.
    private func leading(_ margin: CGFloat) -> CGFloat { max(margin, windowButtons.width + 6) }
    private func top(_ margin: CGFloat) -> CGFloat { windowTop + (windowButtons == .zero ? margin : 2) }

    /// Os botões do iPad no canto de cima, à esquerda: sair do ecrã inteiro, ou o menu e o mini-leitor.
    @ViewBuilder private var padCorner: some View {
        if fullscreen {
            hudButton("arrow.down.right.and.arrow.up.left", action: rotate)
        } else {
            if let onMenu { hudButton("sidebar.left") { onMenu(); touched += 1 }.accessibilityLabel("Menu") }
            if let onMinimize { hudButton("chevron.down") { onMinimize() }.accessibilityLabel(model.strings.r("picture_in_picture")) }
        }
    }

    /// iPad com vários canais: por cima, só os botões do conjunto (cada imagem tem o nome e o X dela).
    private var multiOverlay: some View {
        VStack {
            HStack(spacing: 10) {
                padCorner
                Spacer()
                AirPlayButton()
                    .frame(width: 40, height: 40)
                    .background(buttonFill, in: Circle())
                // Com a lista ao lado, o resto está nos botões por baixo do vídeo.
                if fullscreen {
                    hudButton(multiBig ? "rectangle.split.2x2" : "rectangle.bottomthird.inset.filled") { multiBig.toggle(); touched += 1 }
                        .accessibilityLabel(model.strings.r("split_screen"))
                    if let slot = focusSlot {
                        hudButton("rectangle.2.swap") { pickChannel(slot) }.accessibilityLabel(model.strings.r("change_this_channel"))
                    }
                    if model.extras.count < AppModel.maxExtras {
                        hudButton("plus") { pickChannel(nil) }.accessibilityLabel(model.strings.r("add_channel"))
                    }
                } else {
                    hudButton("arrow.up.left.and.arrow.down.right", action: rotate)
                }
            }
            .padding(.top, top(fullscreen ? 22 : 16)).padding(.leading, leading(fullscreen ? 22 : 16)).padding(.trailing, fullscreen ? 22 : 16)
            Spacer()
        }
        .foregroundStyle(.white)
    }

    /// Como o HUD da TV: em baixo o logótipo, o canal, o programa, as horas, o seguinte e a barra larga; ao meio
    /// pausa e ±30 s. Em ecrã inteiro também a hora e os botões; ao alto, os botões ficam por baixo do vídeo.
    private var overlay: some View {
        ZStack {
            // O vídeo escurece um pouco, para os botões se verem mesmo num vídeo claro.
            Color.black.opacity(0.28).allowsHitTesting(false)
            // No iPad ficam mesmo ao meio da imagem (o que está em baixo é mais alto do que o que está em cima).
            if pad { transport }
            VStack(spacing: 0) {
                HStack(spacing: 10) {
                    if pad {
                        padCorner
                    } else if fullscreen {
                        hudButton("arrow.down.right.and.arrow.up.left", action: rotate)
                    }
                    Spacer()
                    if fullscreen { Text(Date(), style: .time).font(.subheadline.weight(.semibold)) }
                    // AirPlay: o som vai para outro aparelho (colunas, uma Apple TV); ver AirPlayButton.
                    AirPlayButton()
                        .frame(width: 40, height: 40)
                        .background(buttonFill, in: Circle())
                    // Mais canais ao mesmo tempo (dois no iPhone, até quatro no iPad).
                    if model.second == nil {
                        hudButton(pad ? "rectangle.split.2x2" : "rectangle.split.2x1") { pickChannel(nil) }
                            .accessibilityLabel(model.strings.r("add_channel"))
                    } else {
                        hudButton("rectangle.2.swap") { pickChannel(0) }
                        hudButton("xmark") { model.closeSecond(); touched += 1 }
                    }
                }
                .padding(.leading, leading(fullscreen ? 20 : 10)).padding(.trailing, fullscreen ? 20 : 10).padding(.top, top(fullscreen ? 10 : 8))
                Spacer()
                if !pad { transport }
                Spacer()
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    if place == .page { pageBar } else { hud }
                }
                    .padding(.horizontal, fullscreen ? 24 : 12)
                    .padding(.top, fullscreen ? 50 : 26)
                    .padding(.bottom, fullscreen ? (pad ? 22 : 12) : 2)
                    .background(LinearGradient(colors: [.clear, OnPicture.phoneShade.opacity(0.6), OnPicture.phoneShade.opacity(0.92)], startPoint: .top, endPoint: .bottom))
            }
        }
        .foregroundStyle(.white)
    }

    /// Pausa e ±30 s.
    private var transport: some View {
        HStack(spacing: 28) {
            // Em direto, recua-se no disco (a pausa do direto) ou para o catch-up do programa a dar; à frente do
            // direto não há nada.
            let ts = model.player.timeshift
            let canSeek = barState?.seekable == true || (model.catchup == nil && ts.available)
            if canSeek { seekButton("gobackward.30", -seekStep) }
            // A abrir, a pausa não faz nada: fica o indicador no lugar dela, sem mexer nos outros botões. Na pausa
            // do direto, continuar é do sítio onde parou (o disco continuou a gravar).
            if model.player.state == .opening || (model.player.state == .playing && !model.player.hasPicture) {
                ProgressView().tint(.white).frame(width: 60, height: 60)
            } else {
                Button { pauseOrResume() } label: {
                    Image(systemName: model.player.paused || model.remoteStopped ? "play.fill" : "pause.fill").font(.title2)
                        .frame(width: 60, height: 60)
                        .background(Color.white.opacity(0.14), in: Circle())
                }
            }
            if canSeek {
                let forward = model.catchup != nil || ts.shifted
                seekButton("goforward.30", seekStep)
                    .disabled(!forward)
                    .opacity(forward ? 1 : 0.35)
            }
        }
        // Por cima dos botões, sem os mexer.
        .overlay(alignment: .top) {
            if seekDelta != 0 {
                Text(seekLabel).font(.footnote.weight(.semibold))
                    .padding(.horizontal, 12).padding(.vertical, 5)
                    .background(Color.black.opacity(0.55), in: Capsule())
                    .fixedSize()
                    .offset(y: -32)
            }
        }
    }

    /// iPad com a lista ao lado: o programa já está escrito por baixo do vídeo, aqui fica só o direto, a barra e o ecrã
    /// inteiro.
    private var pageBar: some View {
        HStack(spacing: 12) {
            liveButton
            progressRow.frame(maxWidth: .infinity)
            hudButton("arrow.up.left.and.arrow.down.right", action: rotate)
        }
        .padding(.bottom, 6)
    }

    /// O programa a dar (ou o do catch-up), o seguinte e a barra; em ecrã inteiro também os botões.
    @ViewBuilder private var hud: some View {
        if let channel = model.current {
            let s = model.strings
            let now = Int64(Date().timeIntervalSince1970 * 1000)
            let pair = model.nowNext(for: channel)
            let programme: EpgEntry? = model.catchup.map { EpgEntry(title: $0.title, startMs: $0.startMs, endMs: $0.endMs) } ?? pair.now
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .bottom, spacing: fullscreen ? 16 : 10) {
                    if model.prefs.showLogos {
                        ChannelLogo(url: model.logo(for: channel), name: channel.name,
                                    size: fullscreen ? (pad ? CGSize(width: 116, height: 68) : CGSize(width: 92, height: 52)) : CGSize(width: 56, height: 32))
                            .shadow(color: .black.opacity(0.6), radius: 6)
                    }
                    VStack(alignment: .leading, spacing: 1) {
                        if fullscreen {
                            Text((model.prefs.showNumbers ? "\(channel.num)  " : "") + channel.name + (model.isFavorite(channel) ? "  ★" : ""))
                                .font((pad ? Font.subheadline : .caption).weight(.semibold)).foregroundStyle(OnPicture.phoneDim).lineLimit(1)
                        }
                        Text(programme?.title ?? channel.name).font(.goat(size: fullscreen ? (pad ? 30 : 22) : 16, weight: .heavy)).lineLimit(1)
                        if let programme {
                            let left = model.catchup == nil ? " · " + s.r("minutes_left", "\(max(0, (programme.endMs - now + 59_999) / 60_000))") : ""
                            Text("\(hhmm(programme.start)) — \(hhmm(programme.end))" + left)
                                .font(.goat(size: fullscreen ? (pad ? 15 : 13) : 12)).foregroundStyle(OnPicture.phoneDim).lineLimit(1)
                        }
                    }
                    Spacer(minLength: 0)
                    if fullscreen, model.catchup == nil, let next = pair.next {
                        VStack(alignment: .trailing, spacing: 1) {
                            Text(s.r("next", hhmm(next.start))).font(.caption2).foregroundStyle(OnPicture.phoneDim)
                            Text(next.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                        }
                        .frame(maxWidth: pad ? 340 : 220, alignment: .trailing)
                    }
                    if !fullscreen {
                        hudButton("arrow.up.left.and.arrow.down.right", action: rotate)
                    }
                }
                progressRow
                if fullscreen {
                    HStack(spacing: 8) {
                        // Num ecrã estreito (ou com textos compridos) as pílulas deslizam; os botões da direita ficam.
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                liveButton
                                // Catch-up ou atrás do direto: a velocidade (1× → 1,25× → 1,5× → 2×).
                                if model.catchup != nil || model.player.timeshift.shifted {
                                    hudPill("gauge.with.dots.needle.67percent", "\(s.r("playback_speed")) \(speedLabel(model.player.speed))") {
                                        model.player.speed = PlaybackSpeed.next(model.player.speed)
                                        touched += 1
                                    }
                                }
                                hudPill("calendar", s.r("tab_guide")) { onGuide(); touched += 1 }
                                hudPill(model.isFavorite(channel) ? "star.fill" : "star", s.r("favorite")) {
                                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                    model.toggleFavorite(channel)
                                    touched += 1
                                }
                                hudPill("list.bullet", s.r("search_channels"), action: rotate)
                            }
                        }
                        // O Picture in Picture (no motor GoatCore): o canal continua num canto fora da app.
                        if let pip = model.player.pictureInPicture {
                            hudButton("pip.enter") { pip.startPictureInPicture(); touched += 1 }
                        }
                        // A imagem do canal, sem os botões, para a fototeca.
                        if !model.isRadio {
                            hudButton("camera") { PhonePicture.save(model, channel: channel); touched += 1 }
                        }
                        ForEach(PlayerOption.shown(model)) { o in
                            hudButton(o.symbol) { option = o; touched += 1 }
                        }
                    }
                    .padding(.top, 4)
                }
            }
        }
    }

    /// Onde vai e quanto dura: o catch-up, ou o programa a dar. Em direto, só se pode arrastar com a pausa do direto
    /// ou com catch-up; na pausa do direto, o ponto fica onde está o que se vê.
    private var barState: (position: Int64, duration: Int64, seekable: Bool)? {
        if let catchup = model.catchup { return (model.catchupPosition, catchup.durationMs, true) }
        guard let channel = model.current, let entry = model.nowNext(for: channel).now, entry.endMs > entry.startMs else { return nil }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let ts = model.player.timeshift
        return (now - entry.startMs - (ts.available ? ts.behindMs : 0), entry.endMs - entry.startMs, ts.available || model.canCatchup(channel, entry))
    }

    /// Em direto, as posições contam-se desde o início do programa a dar (ou desde agora, sem guia).
    private func liveBase(_ now: Int64) -> Int64 {
        model.current.flatMap { model.nowNext(for: $0).now?.startMs } ?? now
    }

    /// Onde vai agora: no catch-up, no programa; em direto, desde o início do programa a dar (atrás do direto, na
    /// pausa do direto).
    private var currentPosition: Int64 {
        if model.catchup != nil { return model.catchupPosition }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let ts = model.player.timeshift
        return now - (ts.available ? ts.behindMs : 0) - liveBase(now)
    }

    /// Em direto: quanto [target] fica atrás do direto, se for a pausa do direto (no disco) a lá chegar; senão nil
    /// (catch-up, ou sem pausa do direto).
    private func tsBehind(_ target: Int64) -> Int64? {
        let ts = model.player.timeshift
        guard model.catchup == nil, ts.available, let channel = model.current else { return nil }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let behind = now - liveBase(now) - target
        // Mais atrás do que o disco guarda: o catch-up do programa, se houver.
        if behind <= ts.windowMs { return max(0, behind) }
        guard let entry = model.nowNext(for: channel).now, model.canCatchup(channel, entry) else { return ts.windowMs }
        return nil
    }

    @ViewBuilder private var progressRow: some View {
        if let bar = barState {
            let fraction = scrub ?? min(max(Double(bar.position) / Double(bar.duration), 0), 1)
            HStack(spacing: 8) {
                // No catch-up conta onde vai; em direto, as horas já estão por cima (atrás do direto, quanto).
                if model.catchup != nil { Text(durationText(Int64(fraction * Double(bar.duration)))) }
                if model.catchup == nil, model.player.timeshift.shifted, scrub == nil { Text(behindLabel(model.player.timeshift.behindMs)) }
                PlayerBar(progress: fraction, seekable: bar.seekable) { value in
                    scrub = value
                    touched += 1
                } onEnd: { value in
                    scrub = nil
                    goTo(Int64(value * Double(bar.duration)), livePosition: bar.position)
                }
                if model.catchup != nil { Text(durationText(bar.duration)) }
            }
            .font(.caption2.monospacedDigit())
        }
    }

    /// O botão do direto: em direto só avisa; em catch-up ou na pausa do direto, volta (e diz quanto vai atrás).
    private var liveButton: some View {
        let ts = model.player.timeshift
        let live = model.catchup == nil && !ts.shifted
        return Button {
            if model.catchup != nil { model.exitCatchup() } else { model.player.timeshiftGoLive() }
        } label: {
            HStack(spacing: 6) {
                Circle().fill(live ? Color.red : Color.white.opacity(0.6)).frame(width: 8, height: 8)
                Text(live ? model.strings.r("player_live") : model.strings.r("player_go_live"))
                    .font(.footnote.weight(.semibold))
                if !live, model.catchup == nil {
                    Text(behindLabel(ts.behindMs)).font(.footnote.weight(.semibold).monospacedDigit()).foregroundStyle(.white.opacity(0.7))
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 7)
            .background(live ? Color.clear : Color.white.opacity(0.16), in: Capsule())
        }
        .disabled(live)
    }

    private func durationText(_ ms: Int64) -> String {
        let total = max(ms, 0) / 1000
        let hours = total / 3600
        let minutes = total / 60 % 60
        let seconds = total % 60
        return hours > 0 ? String(format: "%d:%02d:%02d", hours, minutes, seconds) : String(format: "%d:%02d", minutes, seconds)
    }

    /// Larguei a barra: no catch-up, vai para lá; em direto, entra no catch-up do programa a dar.
    private func goTo(_ target: Int64, livePosition: Int64) {
        seekTask?.cancel()
        seekDelta = 0
        touched += 1
        if let behind = tsBehind(target) {
            model.player.timeshiftSeek(behindMs: behind)
            return
        }
        if model.catchup != nil {
            model.seekCatchup(target)
        } else if target < livePosition - 5_000, let channel = model.current, let entry = model.nowNext(for: channel).now {
            model.playCatchup(channel, entry, positionMs: liveLanding(target, livePosition: livePosition, entry: entry))
        }
    }

    /// Onde um salto a partir do direto vai parar: os últimos minutos ainda não estão no arquivo do servidor, e o
    /// servidor só abre em minutos certos.
    private func liveLanding(_ target: Int64, livePosition: Int64, entry: EpgEntry) -> Int64 {
        let wanted = max(0, min(target, livePosition - Catchup.minAgeMs - seekStep))
        return max(0, wanted - (entry.startMs + wanted) % 60_000)
    }

    /// Para onde vão os toques em ±30 s.
    private var seekLabel: String {
        let target = seekBase + seekDelta
        if model.catchup != nil {
            if model.catchupGoesLive(target) { return model.strings.t("Go live", "Ir para o direto") }
            return "→ " + durationText(model.catchupLanding(target))
        }
        if let behind = tsBehind(target) {
            return behind <= Timeshift.liveSnapMs ? model.strings.r("player_go_live") : behindLabel(behind)
        }
        guard let channel = model.current, let entry = model.nowNext(for: channel).now else { return "" }
        return "→ " + durationText(liveLanding(target, livePosition: seekBase, entry: entry))
    }

    private var seekStep: Int64 { 30_000 }

    private func seekButton(_ name: String, _ delta: Int64) -> some View {
        Button { seek(delta) } label: { Image(systemName: name).font(.title).frame(width: 52, height: 52) }
    }

    /// Vários toques seguidos somam-se, e só depois se pede a posição nova: cada pedido reabre o stream.
    private func seek(_ delta: Int64) {
        if seekDelta == 0 { seekBase = currentPosition }
        seekDelta += delta
        touched += 1
        seekTask?.cancel()
        seekTask = Task {
            try? await Task.sleep(for: .milliseconds(700))
            guard !Task.isCancelled else { return }
            let target = seekBase + seekDelta
            seekDelta = 0
            goTo(target, livePosition: seekBase)
        }
    }

    /// Entra no ecrã inteiro ou sai dele: o iPhone roda, o iPad só muda o tamanho do vídeo.
    private func rotate() {
        touched += 1
        if let onExpand { onExpand() } else { PhoneOrientation.force(fullscreen ? .portrait : .landscape) }
    }

    /// O fundo dos botões redondos: no iPad com a lista ao lado (ou com vários canais) o vídeo não escurece tanto.
    private var buttonFill: Color { pad && (multi || !fullscreen) ? Theme.hex(0x1B1C21).opacity(0.8) : Color.white.opacity(0.14) }

    private func hudButton(_ name: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: name).font(.system(size: 16, weight: .semibold)).frame(width: 40, height: 40)
                .background(buttonFill, in: Circle())
        }
    }

    /// Um botão com texto por cima do vídeo (ecrã inteiro).
    private func hudPill(_ symbol: String, _ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: symbol).font(.system(size: 14, weight: .semibold))
                Text(title).font(.footnote.weight(.semibold)).lineLimit(1)
            }
            .padding(.horizontal, 13).padding(.vertical, 8)
            .background(Color.white.opacity(0.14), in: Capsule())
        }
    }
}

/// A barra de progresso do leitor, para arrastar.
/// O canal não abriu: o que se passou e a causa por cima do vídeo, com "Tentar de novo" e "Como resolver".
private struct PlaybackErrorCard: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    let status: String?
    let onExplain: () -> Void

    var body: some View {
        let s = model.strings
        VStack(spacing: 6) {
            Text(info.title).font(.subheadline.weight(.semibold)).multilineTextAlignment(.center).lineLimit(2)
            if let cause = info.cause {
                Text(cause).font(.goat(.caption1)).foregroundStyle(OnPicture.phoneDim).multilineTextAlignment(.center).lineLimit(3)
            }
            if let status { Text(status).font(.goat(.caption1)).foregroundStyle(OnPicture.phoneFaint) }
            HStack(spacing: 10) {
                Button(s.r("retry")) { model.retryPlayback() }
                    .font(.footnote.weight(.semibold)).foregroundStyle(.white)
                    .padding(.horizontal, 14).padding(.vertical, 7)
                    .background(Theme.accent(model.prefs.accent), in: Capsule())
                if !info.fixes.isEmpty {
                    Button(s.r("how_to_fix"), action: onExplain)
                        .font(.footnote.weight(.semibold)).foregroundStyle(.white)
                        .padding(.horizontal, 14).padding(.vertical, 7)
                        .background(Color.white.opacity(0.14), in: Capsule())
                }
            }
            .buttonStyle(.plain)
            .padding(.top, 4)
        }
        .padding(14)
        .frame(maxWidth: 420)
        .background(Color.black.opacity(0.72), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .padding(.horizontal, 16)
    }
}

/// "Como resolver": o erro por inteiro, com os passos e o código técnico (o que a TV mostra no ecrã do erro).
struct PlaybackErrorSheet: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    let onClose: () -> Void

    var body: some View {
        let s = model.strings
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text(info.title).font(.title3.bold())
                if let cause = info.cause { Text(cause).foregroundStyle(Theme.textDim) }
                Text(s.r("how_to_fix").capitals).font(.caption.weight(.bold)).foregroundStyle(Theme.textFaint).padding(.top, 8)
                ForEach(Array(info.fixes.enumerated()), id: \.offset) { i, fix in
                    HStack(alignment: .firstTextBaseline, spacing: 10) {
                        Text("\(i + 1)").font(.footnote.weight(.semibold))
                            .frame(width: 24, height: 24)
                            .background(Theme.ink.opacity(0.10), in: Circle())
                        Text(fix).font(.goat(.subheadline))
                    }
                }
                if let detail = info.detail { Text(detail).font(.goat(.caption1)).foregroundStyle(Theme.textFaint).padding(.top, 8) }
                Button(s.r("retry")) { onClose(); model.retryPlayback() }
                    .font(.goat(.headline)).foregroundStyle(Theme.onAccent)
                    .frame(maxWidth: .infinity).padding(.vertical, 12)
                    .background(Theme.accent(model.prefs.accent), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .buttonStyle(.plain)
                    .padding(.top, 12)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(20)
        }
        .foregroundStyle(Theme.text)
        .background(Theme.background)
        .presentationDetents([.medium, .large])
    }
}

private struct PlayerBar: View {
    @Environment(AppModel.self) private var model
    let progress: Double
    let seekable: Bool
    let onChange: (Double) -> Void
    let onEnd: (Double) -> Void

    var body: some View {
        GeometryReader { geo in
            let width = geo.size.width
            let fraction = { (x: CGFloat) in Double(min(max(x / max(width, 1), 0), 1)) }
            ZStack(alignment: .leading) {
                Capsule().fill(Color.white.opacity(0.22)).frame(height: 4)
                Capsule().fill(Theme.accent(model.prefs.accent)).frame(width: width * progress, height: 4)
                // O ponto onde vai, como na barra larga da TV.
                Circle().fill(Color.white).frame(width: 10, height: 10)
                    .background(Circle().fill(Color.white.opacity(0.25)).frame(width: 18, height: 18))
                    .offset(x: width * progress - 5)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(seekable ? DragGesture(minimumDistance: 0)
                .onChanged { onChange(fraction($0.location.x)) }
                .onEnded { onEnd(fraction($0.location.x)) } : nil)
        }
        .frame(height: 30)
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
        } else if option == .info {
            PhoneStreamInfoSheet()
        } else if option == .teletext {
            PhoneTeletextSheet(player: player)
        } else if option == .test {
            PhoneChannelTestSheet(player: player)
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
    @State private var group: String?
    @State private var pinFor: ChannelGroup?
    @State private var pin = ""

    var body: some View {
        let groups = model.groups
        // O grupo pode não estar à vista (ex.: "Todos" escondido): fica o do canal a dar, ou o primeiro.
        let wanted = group ?? model.groupId
        let shown = groups.contains { $0.id == wanted } ? wanted
            : groups.first { $0.id == model.current?.categoryId }?.id
            ?? groups.first { !model.isGroupLocked($0.id) }?.id ?? wanted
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
                ChannelList(channels: model.channels(in: shown), group: shown, epgFor: $epgFor)
            }
        }
        .alert(model.strings.r("enter_pin"), isPresented: Binding(get: { pinFor != nil }, set: { if !$0 { pinFor = nil } })) {
            SecureField("PIN", text: $pin).keyboardType(.numberPad)
            Button("OK") {
                if let g = pinFor {
                    if model.unlockGroup(g.id, pin: pin) { group = g.id } else { model.showToast(model.pinRejected()) }
                }
                pin = ""
            }
            Button(model.strings.r("cancel"), role: .cancel) { pin = "" }
        }
    }
}

private struct ChannelList: View {
    @Environment(AppModel.self) private var model
    let channels: [Channel]
    let group: String
    @Binding var epgFor: Channel?

    var body: some View {
        if channels.isEmpty {
            Text(model.strings.r("no_channels_in_group")).foregroundStyle(Theme.textFaint)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(channels) { channel in
                        ChannelCard(channel: channel, group: group, epgFor: $epgFor)
                    }
                }
                .padding(.horizontal, 6).padding(.bottom, 12)
            }
        }
    }
}

struct ChannelCard: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let group: String
    /// O programa encontrado na pesquisa, em vez do que está a dar.
    var found: EpgEntry?
    @Binding var epgFor: Channel?
    @Environment(\.played) private var played

    var body: some View {
        let playing = model.current?.key == channel.key
        let time = Int64(Date().timeIntervalSince1970 * 1000)
        let now = found ?? (model.prefs.epgInList ? model.nowNext(for: channel).now : nil)
        Button {
            if let found, found.startMs > time {
                epgFor = channel
            } else {
                model.play(channel, from: group)
                played()
            }
        } label: {
            HStack(spacing: 14) {
                if model.prefs.showLogos {
                    ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 56, height: 38))
                }
                VStack(alignment: .leading, spacing: 3) {
                    HStack(alignment: .firstTextBaseline) {
                        Text(channel.name).font(.body.weight(.semibold)).foregroundStyle(playing ? Theme.sky : Theme.text).lineLimit(1)
                        Spacer(minLength: 8)
                        // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                        if model.hasPadlock(channel) {
                            Image(systemName: "lock.fill").font(.footnote).foregroundStyle(Theme.textFaint)
                        }
                        if model.prefs.showNumbers {
                            Text(verbatim: "\(channel.num)").font(.goat(.footnote)).monospacedDigit().foregroundStyle(Theme.textFaint.opacity(0.6))
                        }
                    }
                    if let now {
                        Text(found == nil ? now.title : "\(phoneTime(now.startMs))  \(now.title)").font(.goat(.footnote)).foregroundStyle(Theme.textFaint).lineLimit(1)
                        if now.startMs <= time {
                            ThinProgress(value: Double(now.progress(now: time)), color: playing ? Theme.sky : Theme.ink.opacity(0.34))
                                .padding(.top, 5)
                        }
                    }
                }
            }
            .padding(.horizontal, 10).padding(.vertical, 11)
            .background(playing ? selectedFill : .clear, in: listShape)
            .contentShape(listShape)
        }
        .simultaneousGesture(LongPressGesture().onEnded { _ in epgFor = channel })
        .task(id: channel.key) { model.requestShortEpg(channel) }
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
                    .background(Theme.ink.opacity(0.07), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .padding(.trailing, 14)
            }
            Text(title).foregroundStyle(Theme.text).lineLimit(1).layoutPriority(1)
            Spacer(minLength: 8)
            if let value { Text(value).foregroundStyle(Theme.textFaint).lineLimit(1) }
            if checked { Image(systemName: "checkmark").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sky) }
            if chevron {
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.textFaint.opacity(0.7)).padding(.leading, 8)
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
    @State private var parentalPin = ""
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
        .alert(s.r("enter_pin"), isPresented: $askingParental) {
            SecureField("PIN", text: $parentalPin).keyboardType(.numberPad)
            Button("OK") {
                if model.checkPin(parentalPin) { open(.parental) } else { model.showToast(model.pinRejected()) }
                parentalPin = ""
            }
            Button(s.r("cancel"), role: .cancel) { parentalPin = "" }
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
            if model.settingsNeedPin, !unlocked {
                VStack(spacing: 12) {
                    Text(s.r("enter_pin")).font(.goat(.headline))
                    SecureField("PIN", text: $pinText).keyboardType(.numberPad)
                        .multilineTextAlignment(.center)
                        .padding(14).background(cardFill, in: RoundedRectangle(cornerRadius: 14))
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
                        Text(downloadingUpdate ? s.t("Downloading…", "A descarregar…") : s.t("Tap to download", "Toca para descarregar")).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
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
                    .background(Theme.accent(p.accent), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(content.playlist.name).font(.goat(.headline)).foregroundStyle(Theme.text).lineLimit(1)
                    Text("\(playlistTypeName(content.playlist.type)) · \(channelCount(s, content.channels.count))").font(.goat(.footnote)).foregroundStyle(Theme.textDim).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .padding(16)
            .background(Theme.listCard, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay {
                if pad, page == .playlist(content.playlist.id) {
                    RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Theme.ink.opacity(0.3), lineWidth: 1)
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
                        MenuRow(g.name, value: model.isGroupLocked(g.id) ? "🔒" : nil) { model.toggleGroupLock(g.id) }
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
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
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
                            if src.down { Text(s.r("pro_source_down")).font(.goat(.footnote)).foregroundStyle(Color(red: 1, green: 0.42, blue: 0.42)) }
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
/// tocar muda o nome, deslizar apaga — e juntar uma. Como a página das listas de favoritos do Android.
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
