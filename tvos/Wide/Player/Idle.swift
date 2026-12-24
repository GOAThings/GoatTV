import GoatCore
import SwiftUI

/// O ecrã de parado (definição idle_stop, ver AppModel.noteInput): ninguém respondeu ao "Ainda estás a ver?" da ilha, e o canal parou. "Ver
/// outra vez" volta a abri-lo. Escuro e a branco em todas as cores.
struct IdleOverlay: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.idlePhase == .stopped {
            let s = model.strings
            ZStack {
                Color.black.opacity(0.92).ignoresSafeArea()
                VStack(spacing: 14) {
                    Image(systemName: "moon.zzz.fill").font(.system(size: 38)).foregroundStyle(OnPicture.dim)
                    Text(s.r("idle_stopped_title")).font(.goat(size: 26, weight: .bold)).multilineTextAlignment(.center)
                    HudBarButton(symbol: "play.fill", title: s.r("idle_watch_again"), size: .full, main: true) { model.watchAgain() }
                        .keyboardShortcut(.defaultAction).padding(.top, 12)
                }
                .foregroundStyle(OnPicture.text)
                .padding(40)
                .frame(maxWidth: 620)
            }
            .contentShape(Rectangle())
            .onTapGesture {}
        }
    }
}
