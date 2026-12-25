import GoatCore
import SwiftUI

#if os(tvOS)
struct RootView: View {
    @Environment(AppModel.self) private var model
    /// A abertura (o logo animado) só passa uma vez, ao abrir a app.
    @State private var introDone = OpeningChoice.style == Prefs.Opening.off
    private let opening = OpeningChoice.style
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// O menu que sai de uma linha (um canal, um programa): um só para todas.
    @State private var rows = RowMenu()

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
                PlayerScreen().modifier(UnderMenu(rows: rows))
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
            // O menu das linhas (o de um canal, mantendo OK), por baixo só dos avisos.
            RowMenuLayer(rows: rows).zIndex(1.5)
            // Os avisos, por cima de tudo (durante a abertura esperam).
            IslandView().zIndex(2)
        }
        .onChange(of: model.prefs.openingShown, initial: true) { _, style in
            if model.screen != .starting { OpeningChoice.remember(style) }
        }
        .onChange(of: model.screen) { _, screen in
            if screen != .starting { OpeningChoice.remember(model.prefs.openingShown) }
        }
        // O Auto frame rate espera que ela acabe: a TV a mudar de modo fica preta uns segundos.
        .onChange(of: introDone, initial: true) { _, done in model.player.openingMoving = !done }
        .onChange(of: quiet, initial: true) { _, quiet in model.island.hush(quiet) }
        .environment(rows)
        // O tema dos painéis (Definições → Aspeto → Tema) chega a todas as caixas e listas.
        .environment(\.panelLook, model.prefs.panelLook)
        .environment(\.rail, model.prefs.usesRail ? Theme.railColor(model.prefs.outlineColor, accent: model.prefs.accent) : nil)
    }

    /// A abertura, ou o logo dela enquanto se carrega: os avisos esperam.
    private var quiet: Bool {
        switch model.screen {
        case .starting, .loading: true
        default: !introDone
        }
    }

    /// O logo da abertura, no mesmo sítio, com o que se está a carregar por baixo.
    @ViewBuilder
    private func loading(_ message: String?) -> some View {
        if opening == Prefs.Opening.original { GoatLogoView(intro: false, message: message) } else { TvLoading(message: message) }
    }
}

#endif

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
/// Ecrã de erro (arranque, listas): di-lo a ilha, no meio do ecrã, com o que se pode fazer (Juntar lista, Tentar de novo, Definições, Terminar sessão). As
/// Definições abrem por cima, à esquerda.
struct ErrorScreen: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    let addPlaylist: Bool
    @State private var settings: SettingsPanel.Page?

    var body: some View {
        ZStack {
            MiddleNotice(key: "load", question: settings == nil ? question : nil)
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
            } else {
                IslandRemote()
            }
        }
    }

    private var question: MiddleQuestion {
        let s = model.strings, app = model
        var buttons: [PopButton] = []
        if addPlaylist { buttons.append(PopButton(label: s.r("add_playlist")) { settings = .newPlaylistType }) }
        buttons.append(PopButton(label: s.r("retry")) { app.retry() })
        if model.content != nil || !model.playlists.isEmpty { buttons.append(PopButton(label: s.r("settings")) { settings = .root }) }
        if model.hasAccount { buttons.append(PopButton(label: s.r("logout")) { if app.signOutNeedsPin { settings = .signOutGate } else { app.signOut() } }) }
        return MiddleQuestion(title: info.title, icon: "exclamationmark.triangle.fill", color: IslandColors.failed, text: info.cause.map { [$0] } ?? [], points: info.fixes,
                              detail: info.detail, buttons: buttons, shade: 0)
    }
}

#endif
