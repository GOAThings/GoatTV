import GoatCore
import SwiftUI

/// Os botões do mini-leitor. Um clique abre o canal em grande; arrastar muda-o de canto (ver PadMain).
struct MiniControls: View {
    @Environment(AppModel.self) private var model
    let focus: Int?
    let onOpen: () -> Void
    let onClose: () -> Void

    var body: some View {
        let s = model.strings
        let extra = focus.flatMap { e in model.extras.first { $0.engine == e } }
        let player = extra.map { model.player(of: $0) } ?? model.player
        let channel = extra?.channel ?? model.current
        ZStack {
            LinearGradient(stops: [.init(color: .black.opacity(0.35), location: 0), .init(color: .clear, location: 0.35),
                                   .init(color: .clear, location: 0.5), .init(color: .black.opacity(0.78), location: 1)], startPoint: .top, endPoint: .bottom)
            if player.state == .failed {
                Image(systemName: "exclamationmark.triangle.fill").font(.title2).foregroundStyle(.yellow)
            } else if player.state == .opening || (player.state == .playing && !player.hasPicture && !model.isRadio) {
                ProgressView().tint(OnPicture.text)
            }
            VStack(spacing: 0) {
                HStack {
                    Spacer()
                    button("xmark", 13, s.r("close"), onClose)
                }
                Spacer(minLength: 0)
                HStack(alignment: .bottom, spacing: 8) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(channel?.name ?? "").font(.goat(size: 14, weight: .bold)).lineLimit(1)
                        // O programa muda com as horas, sem mais nada mudar.
                        if extra == nil {
                            TimelineView(.periodic(from: .now, by: 30)) { _ in
                                if let title = model.currentProgramme { Text(title).font(.goat(size: 12)).foregroundStyle(OnPicture.dim).lineLimit(1) }
                            }
                        }
                    }
                    .padding(.bottom, 10)
                    Spacer(minLength: 0)
                    if extra == nil {
                        let halted = model.player.paused || model.remoteStopped
                        button(halted ? "play.fill" : "pause.fill", 15, s.r(halted ? "resume" : "pause_live")) {
                            if model.remoteStopped { model.remotePlay() } else { model.player.togglePause() }
                        }
                    }
                }
                .padding(.leading, 12)
            }
        }
        .foregroundStyle(OnPicture.text)
        .contentShape(Rectangle())
        .onTapGesture(perform: onOpen)
    }

    private func button(_ symbol: String, _ size: CGFloat, _ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.system(size: size, weight: .bold))
                .frame(width: 32, height: 32)
                .background(Color.black.opacity(0.5), in: Circle())
                .padding(7)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .help(title)
        .accessibilityLabel(title)
    }
}
