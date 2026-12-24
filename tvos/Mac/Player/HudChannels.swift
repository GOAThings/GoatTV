import GoatCore
import SwiftUI

/// Os canais à volta do que está a dar, em cartões por baixo dos botões: um clique muda de canal, e a fila fica aberta. São os do
/// grupo aberto, pela ordem da lista.
struct HudChannels: View {
    @Environment(AppModel.self) private var model
    let full: Bool
    let hud: HudState

    var body: some View {
        let width: CGFloat = full ? 168 : 128
        SideRow(items: model.channels(in: model.groupId), start: model.current?.id, spacing: full ? 16 : 12, step: full ? 5 : 3) { channel in
            HudChannelCard(channel: channel, width: width, on: channel.key == model.current?.key) {
                model.play(channel, from: model.groupId)
                hud.touch()
            }
        }
        .frame(height: width * 9 / 16 + (full ? 36 : 31))
    }
}

private struct HudChannelCard: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let width: CGFloat
    let on: Bool
    let action: () -> Void
    @State private var over = false

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 10, style: .continuous)
        Button(action: action) {
            VStack(alignment: .leading, spacing: 8) {
                ChannelPicture(channel: channel, entry: model.nowNext(for: channel).now, size: CGSize(width: width, height: width * 9 / 16), chip: CGSize(width: 42, height: 28))
                    .clipShape(shape)
                    .overlay { shape.strokeBorder(OnPicture.text.opacity(on ? 1 : (over ? 0.55 : 0)), lineWidth: on ? 3 : 2) }
                HStack(spacing: 6) {
                    if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").foregroundStyle(OnPicture.faint).monospacedDigit() }
                    Text(channel.name).lineLimit(1)
                    Spacer(minLength: 0)
                }
                .font(.goat(size: 13, weight: .semibold))
            }
            .frame(width: width)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { over = $0 }
        .task(id: channel.key) { model.requestShortEpg(channel) }
        .accessibilityLabel(channel.name)
    }
}
