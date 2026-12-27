import GoatCore
import SwiftUI

/// O ecrã de parado (definição idle_stop, ver AppModel.noteInput): ninguém respondeu ao "Ainda estás a ver?" da ilha, e o canal parou. "Ver
/// outra vez" volta a abri-lo. Escuro e a branco em todas as cores.
///
/// Parado para gravar um programa que já deu, só se vê no lugar do canal ([watching]), que se pode minimizar para se andar pela app enquanto grava.
struct IdleOverlay: View {
    @Environment(AppModel.self) private var model
    var watching = true
    var onMinimize: () -> Void = {}

    var body: some View {
        if model.idlePhase == .stopped, watching || model.airedHold == nil {
            let s = model.strings, held = model.airedHeld
            ZStack {
                Color.black.opacity(0.92).ignoresSafeArea()
                VStack(spacing: 14) {
                    // Parou-se para gravar um programa que já deu (quanto falta), ou por não estar ninguém a ver.
                    Image(systemName: held.map { $0.on ? "record.circle" : "checkmark.circle.fill" } ?? "moon.zzz.fill").font(.system(size: 38))
                        .foregroundStyle(held.map { $0.on ? IslandColors.red : IslandColors.green } ?? OnPicture.dim)
                    Text(held?.title ?? s.r("idle_stopped_title")).font(.goat(size: 26, weight: .bold)).multilineTextAlignment(.center)
                    if let percent = held?.percent { Text(percent).font(.goat(size: 19, weight: .semibold)).monospacedDigit().foregroundStyle(OnPicture.dim) }
                    HStack(spacing: 10) {
                        HudBarButton(symbol: "play.fill", title: s.r("idle_watch_again"), size: .full, main: true) { model.watchAgain() }
                            .keyboardShortcut(.defaultAction)
                        if held != nil { HudBarButton(symbol: "chevron.down", title: s.r("minimize_player"), size: .full, action: onMinimize).keyboardShortcut(.cancelAction) }
                    }
                    .padding(.top, 12)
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
