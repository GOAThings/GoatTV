import GoatCore
import SwiftUI

#if os(tvOS)
struct RootView: View {
    @Environment(AppModel.self) private var model
    /// A abertura (o logo animado) só passa uma vez, ao abrir a app.
    @State private var introDone = OpeningChoice.style == Prefs.Opening.off
    private let opening = OpeningChoice.style
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack {
            Theme.backdrop.ignoresSafeArea()
            switch model.screen {
            case .starting:
                loading(nil)
            case .welcome:
                WelcomeView()
            case .newPlaylist:
                SettingsPanel(start: .newPlaylistType, onClose: { model.leaveNewPlaylist() })
                    .frame(height: 900)
            case .activation:
                ActivationView()
                    .onExitCommand { model.leaveActivation() }
            case .loading(let name):
                // O mesmo logo da abertura, no mesmo sítio, com o que se está a carregar por baixo.
                loading(name.isEmpty ? nil : model.strings.loading(name))
            case .player:
                PlayerScreen()
            case .noPlaylists:
                ErrorScreen(info: model.strings.errNoPlaylists(), addPlaylist: true)
            case .error(let info):
                ErrorScreen(info: info, addPlaylist: false)
            }
            // zIndex: ao sair, o SwiftUI punha-a por baixo do player, e ela cortava em vez de se desvanecer.
            if !introDone {
                if opening == Prefs.Opening.original {
                    GoatLogoView(intro: true) {
                        withAnimation(.easeOut(duration: 0.45)) { introDone = true }
                    }
                    .transition(.opacity)
                    .zIndex(1)
                } else if reduceMotion {
                    StillOpening { withAnimation(.easeOut(duration: 0.45)) { introDone = true } }.transition(.opacity).zIndex(1)
                } else if opening == Prefs.Opening.oldTv || opening == Prefs.Opening.oldTvSilent {
                    OldTvOpening(sound: opening == Prefs.Opening.oldTv) { introDone = true }.zIndex(1)
                } else {
                    // Já acaba transparente: não precisa de se desvanecer.
                    TvOpening(style: opening) { introDone = true }.zIndex(1)
                }
            }
            ToastView().zIndex(2)
        }
        .onChange(of: model.prefs.openingShown, initial: true) { _, style in
            if model.screen != .starting { OpeningChoice.remember(style) }
        }
        .onChange(of: model.screen) { _, screen in
            if screen != .starting { OpeningChoice.remember(model.prefs.openingShown) }
        }
        // O Auto frame rate espera que ela acabe: a TV a mudar de modo fica preta uns segundos.
        .onChange(of: introDone, initial: true) { _, done in model.player.openingMoving = !done }
        // Várias listas de favoritos: a estrela pergunta para que lista vai o canal.
        .favoritePicker()
        // The app closed on its own last time: offer to send the report.
        .crashPrompt()
        // O tema dos painéis (Definições → Aspeto → Tema) chega a todas as caixas e listas.
        .environment(\.panelLook, model.prefs.panelLook)
        .environment(\.rail, model.prefs.usesRail ? Theme.railColor(model.prefs.outlineColor, accent: model.prefs.accent) : nil)
    }

    /// O logo da abertura, no mesmo sítio, com o que se está a carregar por baixo.
    @ViewBuilder
    private func loading(_ message: String?) -> some View {
        if opening == Prefs.Opening.original { GoatLogoView(intro: false, message: message) } else { TvLoading(message: message) }
    }
}

#endif

/// "Juntar a…": com várias listas de favoritos ligadas, a estrela (o Menu, o manter OK…) pergunta para que lista vai
/// o canal — os Favoritos, uma das listas ou uma lista nova (o nome muda-se nas Definições). Na Apple TV e no iPhone.
private struct FavoritePickerModifier: ViewModifier {
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        let s = model.strings
        let channel = model.favoritePicker
        content.confirmationDialog(
            channel.map { s.r("favorite_list_add_to", $0.name) } ?? "",
            isPresented: Binding(get: { model.favoritePicker != nil }, set: { if !$0 { model.favoritePicker = nil } }),
            titleVisibility: .visible,
            presenting: channel
        ) { ch in
            Button(mark(model.isFavorite(ch)) + s.r("favorites")) { model.toggleMainFavorite(ch) }
            ForEach(model.favoriteLists) { l in
                Button(mark(l.keys.contains(ch.key)) + l.name) { model.toggleInFavoriteList(ch, l.id) }
            }
            if model.favoriteLists.count < FavoriteLists.maxLists {
                Button(s.r("favorite_list_new")) { model.addFavoriteList(with: ch) }
            }
            Button(s.r("cancel"), role: .cancel) {}
        }
    }

    /// O canal já está nesta lista: um visto antes do nome (os botões do sistema não têm outro sítio para ele).
    private func mark(_ on: Bool) -> String { on ? "✓ " : "" }
}

extension View {
    func favoritePicker() -> some View { modifier(FavoritePickerModifier()) }
}

/// O logótipo GOAT TV com uma mensagem por baixo (arranque e a carregar).
struct BrandView: View {
    let caption: String?

    var body: some View {
        VStack(spacing: 40) {
            BrandMark()
            if let caption {
                HStack(spacing: 20) {
                    ProgressView()
                    Text(caption).font(.title3).foregroundStyle(Theme.textDim)
                }
            } else {
                ProgressView()
            }
        }
    }
}

/// O logótipo da marca: a imagem da abertura, igual à do Android, sem brilho à volta.
struct BrandMark: View {
    var scale: CGFloat = 1

    var body: some View {
        Image("opening_logo").resizable().interpolation(.high).scaledToFit()
            .frame(height: 196 * scale)
            .accessibilityLabel("GOAT TV")
    }
}

#if os(tvOS)
/// Ecrã de erro (arranque, listas): o erro explicado e os botões do Android (Juntar lista, Tentar de novo,
/// Definições, Terminar sessão). As Definições abrem por cima, à direita.
struct ErrorScreen: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    let addPlaylist: Bool
    @State private var settings: SettingsPanel.Page?
    @FocusState private var focus: String?

    init(info: ErrorInfo, addPlaylist: Bool) {
        self.info = info
        self.addPlaylist = addPlaylist
    }

    var body: some View {
        let s = model.strings
        ZStack {
            ErrorPanel(info: info) {
                HStack(spacing: 24) {
                    if addPlaylist {
                        Button(s.r("add_playlist")) { settings = .newPlaylistType }.focused($focus, equals: "add")
                    }
                    Button(s.r("retry")) { model.retry() }.focused($focus, equals: "retry")
                    if model.content != nil || !model.playlists.isEmpty {
                        Button(s.r("settings")) { settings = .root }
                    }
                    if model.hasAccount {
                        Button(s.r("logout")) {
                            if model.signOutNeedsPin { settings = .signOutGate } else { model.signOut() }
                        }
                    }
                }
                .buttonStyle(PillButtonStyle())
                .disabled(settings != nil)
            }
            if let page = settings {
                // À esquerda, como no player, em todos os temas.
                HStack {
                    SettingsPanel(start: page) {
                        settings = nil
                    }
                    .id(page)
                    Spacer()
                }
                .padding(40)
                .ignoresSafeArea()
            }
        }
        .task {
            try? await Task.sleep(for: .milliseconds(80))
            focus = addPlaylist ? "add" : "retry"
        }
    }
}

struct ToastView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        VStack {
            if let toast = model.toast {
                Text(toast)
                    .font(.goat(.headline))
                    .padding(.horizontal, 36)
                    .padding(.vertical, 20)
                    .glass(radius: 40, notice: true)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
            Spacer()
        }
        .padding(.top, 40)
        .animation(.easeOut(duration: 0.2), value: model.toast)
        .allowsHitTesting(false)
    }
}
#endif

/// The app closed on its own last time (CrashCapture): offers to send the report at once, since a crash can come back
/// before anyone reaches Settings → Account → Send report.
struct CrashPrompt: ViewModifier {
    @Environment(AppModel.self) private var model
    @State private var asked = false

    func body(content: Content) -> some View {
        @Bindable var model = model
        let s = model.strings
        content
            .alert(s.t("GoatTV closed unexpectedly", "O GoatTV fechou inesperadamente"), isPresented: $model.crashPrompt) {
                Button(s.t("Send report", "Enviar relatório")) {
                    asked = true
                    model.sendReport("App closed unexpectedly (sent from the prompt at launch)")
                }
                Button(s.t("Not now", "Agora não"), role: .cancel) {}
            } message: {
                Text(s.t("Send a report so it can be fixed?", "Enviar um relatório para se poder corrigir?"))
            }
            .onChange(of: model.report) { _, state in
                guard asked else { return }
                switch state {
                case .sent(let id):
                    asked = false
                    model.showToast(s.t("Report %@ sent", "Relatório %@ enviado", id))
                case .failed(let why):
                    asked = false
                    model.showToast(why)
                default:
                    break
                }
            }
    }
}

extension View {
    func crashPrompt() -> some View { modifier(CrashPrompt()) }
}
