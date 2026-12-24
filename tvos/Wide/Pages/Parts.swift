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

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(alignment: .firstTextBaseline, spacing: 7) {
                if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").monospacedDigit().foregroundStyle(Theme.textFaint) }
                Text(channel.name).foregroundStyle(playing ? Theme.sky : Theme.text)
                if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: size * 0.7)).foregroundStyle(Theme.textFaint) }
            }
            .font(.goat(size: size, weight: .bold))
            Text(entry?.title ?? model.strings.r("no_guide_info")).font(.goat(size: size - 1.5)).foregroundStyle(Theme.textDim)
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
    let channel: Channel
    let group: String
    let width: CGFloat
    @Binding var epgFor: Channel?
    let onPlay: () -> Void
    @State private var over = false

    var body: some View {
        let entry = model.onNow(channel).now
        let shape = RoundedRectangle(cornerRadius: TouchCorners.rest.picture, style: .continuous)
        Button(action: onPlay) {
            VStack(alignment: .leading, spacing: 10) {
                ChannelPicture(channel: channel, entry: entry, size: CGSize(width: width, height: (width * 9 / 16).rounded()))
                    .overlay { if let entry { PictureProgress(entry: entry) } }
                    .clipShape(shape)
                    .overlay { shape.strokeBorder(Theme.ink.opacity(over ? 0.4 : 0.07), lineWidth: over ? 2 : 1) }
                ChannelName(channel: channel, entry: entry, playing: model.current?.key == channel.key && model.player.state != .idle).padding(.horizontal, 3)
            }
            .frame(width: width, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { over = $0 }
        .contentShape(.contextMenuPreview, RoundedRectangle(cornerRadius: TouchCorners.rest.picture, style: .continuous))
        .contextMenu { ChannelMenu(channel: channel, group: group, epgFor: $epgFor) }
        .task(id: channel.key) { model.requestShortEpg(channel) }
        .accessibilityLabel([channel.name, entry?.title].compactMap { $0 }.joined(separator: ", "))
    }
}

/// O botão direito num canal (ou o dedo parado nele): vê-lo, juntá-lo aos que estão a dar, os favoritos, gravar o programa, o guia dele e o PIN.
struct ChannelMenu: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    let channel: Channel
    let group: String
    @Binding var epgFor: Channel?

    // (Os ícones de um menu são da cor do que está escrito, e não da de destaque.)
    var body: some View { items.tint(.primary) }

    @ViewBuilder private var items: some View {
        let s = model.strings
        Button {
            model.play(channel, from: group)
            played()
        } label: { Label(s.r("watch"), systemImage: "play.fill") }
        if ChannelActions.canAdd(channel, model) {
            Button { ChannelActions.add(channel, group, model); played() } label: { Label(s.r("add_channel"), systemImage: "rectangle.split.2x2") }
        }
        Button { model.toggleFavorite(channel) } label: {
            Label(s.r(model.isFavorite(channel) ? "remove_favorite" : "add_favorite"), systemImage: model.isFavorite(channel) ? "star.slash" : "star")
        }
        if let entry = model.onNow(channel).now {
            let marked = ChannelActions.recording(channel, entry, model)
            Button { ChannelActions.record(channel, entry, model) } label: { Label(s.r(marked ? "cancel_recording" : "record"), systemImage: marked ? "stop.circle" : "record.circle") }
        }
        Button { epgFor = channel } label: { Label(s.r("tv_guide"), systemImage: "calendar") }
        // Com um PIN definido: o canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
        if model.prefs.pinHash != nil {
            let locked = model.isChannelLockedSetting(channel)
            Button { if locked { model.askToRemoveLock(channel) } else { model.toggleChannelLock(channel) } } label: { Label(s.r("lock_channel"), systemImage: locked ? "lock.fill" : "lock") }
        }
    }
}

/// O que se faz a um canal que não é o que está a dar.
@MainActor
enum ChannelActions {
    /// Juntá-lo aos que estão a dar (até quatro).
    static func canAdd(_ channel: Channel, _ model: AppModel) -> Bool {
        model.content != nil && model.player.state != .idle && model.extras.count < AppModel.maxExtras && model.current?.key != channel.key
    }

    static func add(_ channel: Channel, _ group: String, _ model: AppModel) {
        if let content = model.content { model.openExtra(content, channel, groupId: group) }
    }

    static func recording(_ channel: Channel, _ entry: EpgEntry, _ model: AppModel) -> Bool { model.recordMark(channel, entry) != .unmarked }

    /// Grava o programa que está a dar (noutro canal fica marcado), ou deixa de o gravar.
    static func record(_ channel: Channel, _ entry: EpgEntry, _ model: AppModel) {
        if recording(channel, entry, model) { model.cancelRecordMark(channel, entry) } else { model.recordProgramme(channel, entry) }
    }
}

extension View {
    /// Pede o PIN de um grupo e, com ele certo, segue.
    func askPin(for group: Binding<ChannelGroup?>, _ onOpen: @escaping (ChannelGroup) -> Void) -> some View { modifier(PinAlert(group: group, onOpen: onOpen)) }
}

private struct PinAlert: ViewModifier {
    @Environment(AppModel.self) private var model
    @Binding var group: ChannelGroup?
    let onOpen: (ChannelGroup) -> Void
    @State private var pin = ""

    func body(content: Content) -> some View {
        content.alert(model.strings.r("enter_pin"), isPresented: Binding(get: { group != nil }, set: { if !$0 { group = nil } }), presenting: group) { g in
            SecureField("PIN", text: $pin)
            Button("OK") {
                if model.unlockGroup(g.id, pin: pin) { onOpen(g) } else { model.showToast(model.pinRejected()) }
                pin = ""
            }
            Button(model.strings.r("cancel"), role: .cancel) { pin = "" }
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
