import GoatCore
import SwiftUI

/// Os grupos da fila dos canais: qual está aberto, e os que se podem escolher (os vistos há pouco são o primeiro).
@MainActor
struct HudGroups {
    let model: AppModel
    let hud: HudModel

    private var recent: ChannelGroup { ChannelGroup(id: SpecialCategory.recent, name: model.strings.r("watched_lately")) }
    /// Os vistos há pouco, sem o que está a dar: o primeiro é o de antes.
    private var lately: [Channel] { model.channels(in: SpecialCategory.recent).filter { $0.key != model.current?.key } }

    var shown: String {
        if hud.group == SpecialCategory.recent, !lately.isEmpty { return SpecialCategory.recent }
        let id = GuidePage.shown(model, hud.group == SpecialCategory.recent ? nil : hud.group)
        return model.isGroupLocked(id) ? SpecialCategory.all : id
    }

    var name: String { shown == SpecialCategory.recent ? recent.name : model.groups.first { $0.id == shown }?.name ?? "" }
    var channels: [Channel] { shown == SpecialCategory.recent ? lately : model.channels(in: shown) }

    /// (Sem os que têm PIN: aqui não há onde o pedir.)
    var all: [ChannelGroup] { (lately.isEmpty ? [] : [recent]) + model.groups.filter { $0.id != SpecialCategory.recent && !model.isGroupLocked($0.id) } }
}

/// Os canais à volta do que está a dar, em cartões por baixo dos botões (o botão "Canais", ou o L): um toque muda de canal, e a fila
/// fica aberta; as setas e o Enter fazem o mesmo. O nome do grupo, por cima, muda para outro, ou para os vistos há pouco (na TV são esses
/// que aparecem ao carregar para baixo).
struct HudChannels: View {
    @Environment(AppModel.self) private var model
    let hud: HudModel
    /// A largura de cada cartão.
    var width: CGFloat = 176
    /// O escolhido com as setas: começa no que está a dar.
    @State private var at = 0

    private var groups: HudGroups { HudGroups(model: model, hud: hud) }

    private func play(_ channel: Channel) {
        model.play(channel, from: groups.shown == SpecialCategory.recent ? model.groupFor(channel) : groups.shown)
        hud.touch()
    }

    private func toCurrent() { at = groups.channels.firstIndex { $0.key == model.current?.key } ?? 0 }

    var body: some View {
        let groups = self.groups, channels = groups.channels
        VStack(alignment: .leading, spacing: 9) {
            Button {
                hud.toggle(.groups)
                hud.touch()
            } label: {
                HStack(spacing: 6) {
                    Text(groups.name).font(.goat(size: 14.5, weight: .semibold))
                    Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold))
                }
                .foregroundStyle(OnPicture.dim).contentShape(Rectangle().inset(by: Desktop.on ? 0 : -12))
            }
            .buttonStyle(.plain)
            .opens(.groups)
            SideRow(items: channels, start: channels.indices.contains(at) ? channels[at].id : nil, spacing: 16, step: 5) { channel in
                HudChannelCard(channel: channel, width: width, on: channels.indices.contains(at) && channels[at].key == channel.key) { play(channel) }
            }
            .frame(height: width * 9 / 16 + 34)
        }
        .onAppear {
            toCurrent()
            hud.strip = { key in
                let channels = self.groups.channels
                switch key {
                case .back: at = max(0, at - 1)
                case .forward: at = min(channels.count - 1, at + 1)
                case .choose: if channels.indices.contains(at) { play(channels[at]) }
                default: return false
                }
                hud.touch()
                return true
            }
        }
        .onDisappear {
            (hud.strip, hud.group) = (nil, nil)
            if hud.open == .groups { hud.open = nil }
        }
        .onChange(of: "\(model.current?.key ?? "")|\(groups.shown)") { toCurrent() }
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
        let shape = RoundedRectangle(cornerRadius: TouchCorners.player.strip, style: .continuous), entry = model.onNow(channel).now
        Button(action: action) {
            VStack(alignment: .leading, spacing: 8) {
                ChannelPicture(channel: channel, entry: entry, size: CGSize(width: width, height: width * 9 / 16), chip: CGSize(width: 44, height: 29))
                    .overlay { if let entry { PictureProgress(entry: entry, inset: 9) } }
                    .clipShape(shape)
                    .overlay { shape.strokeBorder(OnPicture.text.opacity(on ? 1 : (over ? 0.6 : 0.14)), lineWidth: on ? 3 : (over ? 2 : 1)) }
                HStack(spacing: 6) {
                    if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").foregroundStyle(OnPicture.faint).monospacedDigit() }
                    Text(channel.name)
                    Spacer(minLength: 0)
                }
                .font(.goat(size: 13.5, weight: .semibold)).lineLimit(1).padding(.leading, 2)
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
