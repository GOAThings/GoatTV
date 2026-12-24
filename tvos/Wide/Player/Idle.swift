import GoatCore
import SwiftUI

/// "Ainda estás a ver?" e o ecrã de parado (definição idle_stop, ver AppModel.noteInput): o aviso tem a contagem e fecha-se com qualquer
/// tecla ou toque; depois de parar, "Ver outra vez" volta a abrir o canal. Escuro e a branco em todas as cores. (No iPhone é o da Apple TV.)
struct IdleOverlay: View {
    @Environment(AppModel.self) private var model

    var body: some View { if Looks.phone { PhoneIdle() } else { wide } }

    @ViewBuilder private var wide: some View {
        let s = model.strings
        switch model.idlePhase {
        case .watching: EmptyView()
        case .prompt: card(s.r("idle_prompt_title"), s.r("idle_prompt_sub", "\(model.idleSecondsLeft)"), s.r("idle_keep"), 0.6) { model.noteInput() }
        case .stopped: card(s.r("idle_stopped_title"), nil, s.r("idle_watch_again"), 0.92) { model.watchAgain() }
        }
    }

    private func card(_ title: String, _ text: String?, _ button: String, _ scrim: Double, _ action: @escaping () -> Void) -> some View {
        ZStack {
            Color.black.opacity(scrim).ignoresSafeArea()
            VStack(spacing: 14) {
                Image(systemName: "moon.zzz.fill").font(.system(size: 38)).foregroundStyle(OnPicture.dim)
                Text(title).font(.goat(size: 26, weight: .bold)).multilineTextAlignment(.center)
                if let text { Text(text).font(.goat(size: 16)).monospacedDigit().foregroundStyle(OnPicture.dim).multilineTextAlignment(.center) }
                HudBarButton(symbol: "play.fill", title: button, size: .full, main: true, action: action).keyboardShortcut(.defaultAction).padding(.top, 12)
            }
            .foregroundStyle(OnPicture.text)
            .padding(40)
            .frame(maxWidth: 620)
        }
        .contentShape(Rectangle())
        .onTapGesture {}
    }
}
