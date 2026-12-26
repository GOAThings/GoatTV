import GoatCore
import SwiftUI

/// O que está por cima do canal em pequeno: a pausa e o X. (A imagem é a mesma do leitor grande, por trás disto: ver PhonePull.) Um toque abre-o em grande; com o
/// dedo vai para outro canto da página.
struct PhoneMini: View {
    @Environment(AppModel.self) private var model
    let pull: PhonePull
    /// O canal está em grande: isto não se vê.
    let open: Bool
    let onOpen: () -> Void
    let onClose: () -> Void
    @GestureState private var carried = false

    var body: some View {
        let s = model.strings, player = model.player, shape = RoundedRectangle(cornerRadius: PulledCorners.small, style: .continuous)
        ZStack {
            // (Para quem ouve o ecrã: o canal, que se abre.)
            Color.clear.accessibilityElement().accessibilityLabel(model.channelShown?.name ?? "").accessibilityAddTraits(.isButton).accessibilityAction { onOpen() }
            LinearGradient(stops: [.init(color: .black.opacity(0.55), location: 0), .init(color: .clear, location: 0.5)], startPoint: .top, endPoint: .bottom)
            if player.state == .failed {
                Image(systemName: "exclamationmark.triangle.fill").font(.title2).foregroundStyle(.yellow)
            } else if player.state == .opening || (player.state == .playing && !player.hasPicture && !model.isRadio) {
                ProgressView().tint(.white)
            }
            HStack {
                button(model.halted ? "play.fill" : "pause.fill", 20, s.r(model.halted ? "resume" : "pause_live").capitalizedFirst) { model.pauseOrResume() }
                Spacer(minLength: 0)
                button("xmark", 18, s.r("close"), onClose)
            }
            .frame(maxHeight: .infinity, alignment: .top)
        }
        .clipShape(shape)
        .overlay(shape.strokeBorder(.white.opacity(0.14), lineWidth: 1).allowsHitTesting(false))
        .foregroundStyle(.white)
        .environment(\.colorScheme, .dark)
        .contentShape(Rectangle())
        .onTapGesture { if !pull.justLeft { onOpen() } }
        .gesture(DragGesture(minimumDistance: PlayerPull.slop, coordinateSpace: .global)
            .updating($carried) { _, on, _ in on = true }
            .onChanged { pull.carry($0) }
            .onEnded { pull.settle($0.velocity) })
        // (O sistema ficou com o dedo.)
        .onChange(of: carried) { _, on in if !on { pull.settle(.zero) } }
        .onDisappear { pull.settle(.zero) }
        .allowsHitTesting(!open)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("mini:player")
        .accessibilityHidden(open)
    }

    private func button(_ symbol: String, _ size: CGFloat, _ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).font(.system(size: size, weight: .semibold)).frame(width: 46, height: 46).contentShape(Rectangle()) }
            .buttonStyle(.plain).accessibilityLabel(title)
    }
}
