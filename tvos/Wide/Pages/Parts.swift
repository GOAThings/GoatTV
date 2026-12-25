import GoatCore
import SwiftUI

/*
 * As peças das páginas do iPad e do Mac: os botões, o cartão de um canal e o que se pode fazer a ele.
 */

/// Um botão: o principal da página, cheio, ou um dos outros.
struct WideButton: View {
    let symbol: String
    let title: String
    var main = false
    var tint: Color?
    var height: CGFloat = 44
    let action: () -> Void

    var body: some View {
        Button(action: action) { WideButtonLabel(symbol: symbol, title: title, main: main, tint: tint, height: height) }.buttonStyle(.plain)
    }
}

struct WideButtonLabel: View {
    @Environment(\.touchCorners) private var corners
    let symbol: String
    let title: String
    var main = false
    var tint: Color?
    var height: CGFloat = 44
    @State private var over = false

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: corners.button(height), style: .continuous)
        HStack(spacing: 9) {
            Image(systemName: symbol).font(.system(size: height * 0.34, weight: .semibold)).foregroundStyle(tint ?? (main ? Theme.onSolid : Theme.text))
            Text(title).font(.goat(size: height * 0.35, weight: .semibold)).lineLimit(1)
        }
        .foregroundStyle(main ? Theme.onSolid : Theme.text)
        .padding(.horizontal, height * 0.42).frame(height: height)
        .background { if main { shape.fill(Theme.solid.opacity(over ? 0.88 : 1)) } else { shape.fill(Theme.ink.opacity(over ? 0.18 : 0.12)) } }
        .contentShape(Rectangle())
        .onHover { over = $0 }
    }
}

/// Um botão quadrado só com o ícone (com um rato, o nome aparece ao pará-lo em cima).
struct IconButton: View {
    let symbol: String
    let title: String
    var tint: Color?
    var size: CGFloat = 46
    let action: () -> Void

    var body: some View {
        Button(action: action) { IconButtonLabel(symbol: symbol, tint: tint, size: size) }
            .buttonStyle(.plain)
            .help(title)
            .accessibilityLabel(title)
    }
}

/// A estrela de um canal, só com o ícone: sem listas de favoritos muda-se já; com elas, saem dela.
struct StarIcon: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let channel: Channel
    var size: CGFloat = 46
    @State private var spot = RowSpot()

    var body: some View {
        let on = model.isFavorite(channel)
        IconButton(symbol: on ? "star.fill" : "star", title: model.strings.r(on ? "remove_favorite" : "add_favorite"), tint: on ? Theme.star : nil, size: size) { rows.star(channel, model, from: spot) }
            .rowSpot(spot, round: size / 2)
    }
}

struct IconButtonLabel: View {
    @Environment(\.touchCorners) private var corners
    let symbol: String
    var tint: Color?
    var size: CGFloat = 46
    @State private var over = false

    var body: some View {
        Image(systemName: symbol).font(.system(size: size * 0.36, weight: .semibold)).foregroundStyle(tint ?? Theme.text)
            .frame(width: size, height: size)
            .background(Theme.ink.opacity(over ? 0.16 : 0.08), in: RoundedRectangle(cornerRadius: corners.button(size), style: .continuous))
            .contentShape(Rectangle())
            .onHover { over = $0 }
    }
}

/// O título de uma fila, com um atalho à direita.
struct RowTitle: View {
    let title: String
    let link: String
    let action: () -> Void
    @State private var over = false

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title).font(.goat(size: 21, weight: .bold)).lineLimit(1)
            Spacer(minLength: 12)
            Button(action: action) { Text(link).font(.goat(size: 14.5, weight: .semibold)).foregroundStyle(over ? Theme.text : Theme.textDim).contentShape(Rectangle().inset(by: Desktop.on ? 0 : -12)) }
                .buttonStyle(.plain)
                .onHover { over = $0 }
        }
    }
}

/// O nome do grupo de uma página. [picks]: um toque mostra os outros grupos, num balão.
struct GroupTitle: View {
    @Environment(AppModel.self) private var model
    let id: String
    var picks = true
    let onPick: (ChannelGroup) -> Void
    @State private var picking = false

    var body: some View {
        // (Os Favoritos podem não ser um dos grupos à vista.)
        let title = id == SpecialCategory.favorites ? model.strings.r("favorites") : model.groups.first { $0.id == id }?.name ?? ""
        let name = Text(title).font(.goat(size: 28, weight: .bold)).lineLimit(1)
        if picks {
            Button { picking = true } label: {
                HStack(spacing: 9) {
                    name
                    Image(systemName: "chevron.down").font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.textFaint)
                }
                .contentShape(Rectangle().inset(by: Desktop.on ? 0 : -6))
            }
            .buttonStyle(.plain)
            .popover(isPresented: $picking, arrowEdge: Desktop.below) {
                GroupPicker(selected: id) { g in
                    picking = false
                    onPick(g)
                }
                .balloonLook()
            }
        } else {
            name
        }
    }
}

/// Quantos cartões cabem numa largura: uma janela maior mostra mais, e não maiores (de 200 pontos para cima, como nos tablets Android).
struct CardColumns {
    static let gap: CGFloat = 20
    let count: Int
    let width: CGFloat

    init(_ room: CGFloat) {
        count = max(2, Int((room + Self.gap) / (200 + Self.gap)))
        width = max(80, ((room - CGFloat(count - 1) * Self.gap) / CGFloat(count)).rounded(.down))
    }
}

/// O número e o nome de um canal, e por baixo o que está a dar.
struct ChannelName: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let entry: EpgEntry?
    var size: CGFloat = 15
    /// Está a dar: o nome fica com a cor de destaque.
    var playing = false
    /// No cimo do menu dele: tudo numa cor.
    var ink: Color?

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(alignment: .firstTextBaseline, spacing: 7) {
                if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").monospacedDigit().foregroundStyle(ink?.opacity(0.5) ?? Theme.textFaint) }
                Text(channel.name).foregroundStyle(ink ?? (playing ? Theme.sky : Theme.text))
                if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: size * 0.7)).foregroundStyle(ink?.opacity(0.5) ?? Theme.textFaint) }
            }
            .font(.goat(size: size, weight: .bold))
            Text(entry?.title ?? model.strings.r("no_guide_info")).font(.goat(size: size - 1.5)).foregroundStyle(ink?.opacity(0.62) ?? Theme.textDim)
        }
        .lineLimit(1)
    }
}

/// Quanto passou do programa, dentro da imagem.
struct PictureProgress: View {
    let entry: EpgEntry
    var inset: CGFloat = 10

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(OnPicture.text.opacity(0.3))
                Capsule().fill(OnPicture.text).frame(width: geo.size.width * entry.progress(now: nowMs()))
            }
        }
        .frame(height: 3)
        .padding(.horizontal, inset).padding(.bottom, inset)
        .frame(maxHeight: .infinity, alignment: .bottom)
        .allowsHitTesting(false)
    }
}

/// O cartão de um canal: a imagem do que está a dar, com o logótipo no canto, e por baixo o canal e o programa.
struct PictureCard: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let channel: Channel
    let group: String
    let width: CGFloat
    @Binding var epgFor: Channel?
    let onPlay: () -> Void
    @State private var over = false
    @State private var spot = RowSpot()

    var body: some View {
        let entry = model.onNow(channel).now
        let shape = RoundedRectangle(cornerRadius: TouchCorners.rest.picture, style: .continuous)
        Button { rows.tap(onPlay) } label: {
            VStack(alignment: .leading, spacing: 4) {
                ChannelPicture(channel: channel, entry: entry, size: CGSize(width: width, height: (width * 9 / 16).rounded()))
                    .overlay { if let entry { PictureProgress(entry: entry) } }
                    .clipShape(shape)
                    .overlay { shape.strokeBorder(Theme.ink.opacity(over ? 0.4 : 0.07), lineWidth: over ? 2 : 1) }
                    .holdRing(spot, round: TouchCorners.rest.picture, color: Theme.text)
                ChannelName(channel: channel, entry: entry, playing: model.current?.key == channel.key && model.player.state != .idle)
                    .padding(.horizontal, 3).padding(.vertical, 6).frame(maxWidth: .infinity, alignment: .leading).rowSpot(spot, round: 14).padding(.bottom, -6)
            }
            .frame(width: width, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { over = $0 }
        .channelMenu(channel, group, from: spot, epgFor: $epgFor) { ChannelName(channel: channel, entry: entry, ink: $0).padding(.horizontal, 3) }
        .task(id: channel.key) { model.requestShortEpg(channel) }
        .accessibilityLabel([channel.name, entry?.title].compactMap { $0 }.joined(separator: ", "))
    }
}

/// O menu de um canal, igual em todas as listas e cartões: vê-lo, juntá-lo aos que estão a dar, os favoritos, gravar o programa, o guia dele e o PIN.
/// Sai da linha dele (ver RowMenu), com o dedo parado nela ou com o botão direito do rato.
private struct ChannelMenu<Face: View>: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    @Environment(\.played) private var played
    let channel: Channel
    let group: String
    let spot: RowSpot
    @Binding var epgFor: Channel?
    @ViewBuilder let face: (Color) -> Face

    func body(content: Content) -> some View {
        content.holds(spot, model.strings.r("more")) {
            let (model, channel, group, played) = (self.model, self.channel, self.group, self.played)
            // (O que ele diz é sempre o de agora: a página pergunta-se outra vez a cada mudança.)
            rows.open(from: spot.box(), round: spot.round, page: { at in
                ChannelRows.page(at, channel, group, model, watch: { model.play(channel, from: group); played() }, guide: { epgFor = channel }, added: played)
            }, face: face)
        }
    }
}

extension View {
    /// O menu do canal, que sai de [spot]; [face]: o que lá está escrito, numa cor.
    func channelMenu<Face: View>(_ channel: Channel, _ group: String, from spot: RowSpot, epgFor: Binding<Channel?>, @ViewBuilder face: @escaping (Color) -> Face) -> some View {
        modifier(ChannelMenu(channel: channel, group: group, spot: spot, epgFor: epgFor, face: face))
    }
}

extension View {
    /// Pede o PIN de um grupo e, com ele certo, segue.
    func askPin(for group: Binding<ChannelGroup?>, _ onOpen: @escaping (ChannelGroup) -> Void) -> some View { modifier(PinQuestion(group: group, onOpen: onOpen)) }
}

private struct PinQuestion: ViewModifier {
    @Environment(AppModel.self) private var model
    @Binding var group: ChannelGroup?
    let onOpen: (ChannelGroup) -> Void

    func body(content: Content) -> some View {
        content.background {
            if let asked = group {
                PinNotice(name: asked.name, channel: nil, onClose: { group = nil }) { pin in
                    guard model.unlockGroup(asked.id, pin: pin) else { return false }
                    group = nil
                    onOpen(asked)
                    return true
                }
                .id(asked.id)
            }
        }
    }
}

/// O guia, para um ecrã: lê também a versão dele, para o ecrã se refazer quando o guia chega (ou muda).
extension AppModel {
    func onNow(_ channel: Channel) -> (now: EpgEntry?, next: EpgEntry?) {
        _ = guideVersion
        return nowNext(for: channel)
    }

    func schedule(_ channel: Channel) -> [EpgEntry] {
        _ = guideVersion
        return programmes(for: channel)
    }
}
