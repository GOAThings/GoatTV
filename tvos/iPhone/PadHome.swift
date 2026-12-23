import CryptoKit
import GoatCore
import SwiftUI

// MARK: Início

/// O início no iPad: o último canal num cartão grande, com a última imagem que se viu dele, e o que está a dar agora
/// (os favoritos, depois os recentes e os primeiros da lista). Não abre nenhum canal sozinho.
struct PadHome: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    @Binding var epgFor: Channel?
    /// O último canal já está a dar no mini-leitor: "Ver" só o abre em grande.
    let playing: Bool
    let onOpen: (PadPage) -> Void

    var body: some View {
        let s = model.strings
        let last = lastChannel
        let cards = onNow(except: last)
        let favorites = !model.channels(in: SpecialCategory.favorites).isEmpty
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text(greeting).font(.goat(size: 30, weight: .heavy)).lineLimit(1)
                    .padding(.bottom, 16)
                if let last {
                    ContinueCard(channel: last, onGuide: { onOpen(.guide) }) {
                        if playing, model.current?.key == last.key { onOpen(.watch) } else { play(last) }
                    }
                    .padding(.bottom, 24)
                }
                if !cards.isEmpty {
                    HStack {
                        Text(s.r("home_on_now")).font(.goat(size: 20, weight: .bold))
                        Spacer()
                        Button { onOpen(favorites ? .favorites : .group(SpecialCategory.all)) } label: {
                            Text(favorites ? s.r("favorites") : s.r("all")).font(.goat(size: 15, weight: .semibold)).foregroundStyle(Theme.textFaint)
                                .padding(.vertical, 6).padding(.leading, 12).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.bottom, 8)
                    PadCards(channels: cards, epgFor: $epgFor, onPlay: play)
                }
            }
            .padding(.horizontal, 28).padding(.top, 18).padding(.bottom, 28)
        }
    }

    private func play(_ channel: Channel) {
        model.play(channel, from: channel.key == model.current?.key ? model.groupId : model.groupFor(channel))
        played()
    }

    /// Sem os canais e os grupos com PIN: o início está sempre à vista.
    private func open(_ c: Channel) -> Bool { !model.isGroupLocked(c.categoryId) && model.library?.isChannelLocked(c) != true }

    private var lastChannel: Channel? {
        ([model.current].compactMap { $0 } + model.channels(in: SpecialCategory.recent)).first(where: open)
    }

    private func onNow(except last: Channel?) -> [Channel] {
        var seen: Set<String> = last.map { [$0.key] } ?? []
        // Só se percorrem as que cabem: "Todos" pode ter dezenas de milhares.
        let from = model.channels(in: SpecialCategory.favorites).lazy.filter(open).prefix(12)
        let recent = model.channels(in: SpecialCategory.recent).lazy.filter(open).prefix(12)
        let all = model.channels(in: SpecialCategory.all).lazy.filter(open).prefix(24)
        return (Array(from) + Array(recent) + Array(all)).filter { seen.insert($0.key).inserted }.prefix(12).map { $0 }
    }

    private var greeting: String {
        let s = model.strings
        switch Calendar.current.component(.hour, from: Date()) {
        case 5...11: return s.r("greeting_morning")
        case 12...19: return s.r("greeting_afternoon")
        default: return s.r("greeting_evening")
        }
    }
}

/// O último canal: o que está a dar nele, "Ver" e o guia, com a última imagem vista à direita.
private struct ContinueCard: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let onGuide: () -> Void
    let onWatch: () -> Void
    @State private var picture: UIImage?

    var body: some View {
        let s = model.strings
        TimelineView(.periodic(from: .now, by: 30)) { context in
            let now = Int64(context.date.timeIntervalSince1970 * 1000)
            let current = model.nowNext(for: channel).now
            VStack(alignment: .leading, spacing: 0) {
                ChannelLogo(url: model.prefs.showLogos ? model.logo(for: channel) : nil, name: channel.name, size: CGSize(width: 92, height: 60))
                Spacer(minLength: 10)
                Text(current == nil ? s.r("home_continue") : "\(s.r("home_continue")) · \(channel.name)")
                    .font(.goat(size: 14, weight: .semibold)).foregroundStyle(Theme.textDim).lineLimit(1)
                Text(current?.title ?? channel.name).font(.goat(size: 34, weight: .heavy)).lineLimit(2).minimumScaleFactor(0.7).padding(.top, 4)
                if let current {
                    Text("\(hhmm(current.start)) – \(hhmm(current.end)) · \(s.r("minutes_left", "\(max(0, (current.endMs - now + 59_999) / 60_000))"))")
                        .font(.goat(size: 15)).foregroundStyle(Theme.textDim).lineLimit(1).padding(.top, 6)
                    ProgressBarLine(value: Double(current.progress(now: now)), tint: AnyShapeStyle(Theme.accent(model.prefs.accent)), height: 4)
                        .frame(maxWidth: 300).padding(.top, 12)
                }
                HStack(spacing: 12) {
                    PadButton(symbol: "play.fill", title: s.r("watch"), filled: true, action: onWatch)
                    PadButton(symbol: "calendar", title: s.t("TV guide", "Guia TV"), action: onGuide)
                }
                .padding(.top, 22)
            }
            .padding(26)
            .frame(maxWidth: 460, maxHeight: .infinity, alignment: .topLeading)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(height: 304)
        .background {
            GeometryReader { g in
                if let picture {
                    let width = min(g.size.width * 0.72, g.size.height * 2.15)
                    Image(uiImage: picture).resizable().scaledToFill()
                        .frame(width: width, height: g.size.height)
                        .clipped()
                        .overlay(LinearGradient(colors: [PadTheme.card, PadTheme.card.opacity(0)], startPoint: .leading, endPoint: UnitPoint(x: 0.6, y: 0.5)))
                        .frame(maxWidth: .infinity, alignment: .trailing)
                } else {
                    // Ainda sem imagem: um brilho da cor de destaque, para o cartão não ser um bloco liso.
                    RadialGradient(colors: [Theme.sky.opacity(0.24), .clear], center: UnitPoint(x: 0.85, y: 0.2), startRadius: 0, endRadius: g.size.width * 0.5)
                }
            }
            .background(PadTheme.card)
        }
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .onTapGesture(perform: onWatch)
        .task(id: "\(channel.key)|\(LastPictures.shared.version)") {
            picture = await LastPictures.shared.image(model.content?.playlist.id, channel)
        }
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }
}

/// Um botão do iPad: branco (o principal) ou cinzento.
struct PadButton: View {
    let symbol: String
    let title: String
    var filled = false
    var tint: Color?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            PadButtonLabel(symbol: symbol, title: title, filled: filled, tint: tint)
        }
        .buttonStyle(.plain)
    }
}

struct PadButtonLabel: View {
    let symbol: String
    let title: String
    var filled = false
    var tint: Color?

    var body: some View {
        HStack(spacing: 9) {
            Image(systemName: symbol).font(.system(size: 15, weight: .semibold)).foregroundStyle(tint ?? (filled ? Color.black : Theme.text))
            Text(title).font(.goat(size: 15, weight: .semibold)).lineLimit(1)
        }
        .foregroundStyle(filled ? Color.black : Theme.text)
        .padding(.horizontal, 18).frame(height: 44)
        .background(filled ? Color.white : PadTheme.pill, in: RoundedRectangle(cornerRadius: 13, style: .continuous))
        .contentShape(Rectangle())
    }
}

// MARK: Um grupo

/// Os canais de um grupo em cartões, com o que está a dar.
struct PadGroup: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    let id: String
    @Binding var epgFor: Channel?

    var body: some View {
        let s = model.strings
        let channels = model.channels(in: id)
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text(model.groups.first { $0.id == id }?.name ?? "").font(.goat(size: 30, weight: .heavy)).lineLimit(1)
                Text(channelCount(s, channels.count)).font(.goat(size: 14)).foregroundStyle(Theme.textFaint)
                    .padding(.top, 2).padding(.bottom, 16)
                if channels.isEmpty {
                    Text(s.r("no_channels_in_group")).foregroundStyle(Theme.textFaint).frame(maxWidth: .infinity).padding(.top, 80)
                } else {
                    PadCards(channels: channels, epgFor: $epgFor) { channel in
                        model.play(channel, from: id)
                        played()
                    }
                }
            }
            .padding(.horizontal, 28).padding(.top, 18).padding(.bottom, 28)
        }
        // Outro grupo começa no princípio.
        .id(id)
    }
}

/// Canais em cartões, duas a quatro colunas conforme a largura.
struct PadCards: View {
    let channels: [Channel]
    @Binding var epgFor: Channel?
    let onPlay: (Channel) -> Void

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 250), spacing: 12)], spacing: 12) {
            ForEach(channels) { channel in
                PadCard(channel: channel, epgFor: $epgFor) { onPlay(channel) }
            }
        }
    }
}

private struct PadCard: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    @Binding var epgFor: Channel?
    let action: () -> Void

    var body: some View {
        let s = model.strings
        let now = nowMs()
        let entry = model.nowNext(for: channel).now
        let playing = model.current?.key == channel.key && model.player.state == .playing
        Button(action: action) {
            HStack(spacing: 14) {
                // Com os logos desligados, só as iniciais (um buraco ficava mal no cartão).
                ChannelLogo(url: model.prefs.showLogos ? model.logo(for: channel) : nil, name: channel.name, size: CGSize(width: 62, height: 42))
                VStack(alignment: .leading, spacing: 3) {
                    Text(entry?.title ?? channel.name).font(.goat(size: 16, weight: .semibold)).lineLimit(1)
                        .foregroundStyle(playing ? Theme.sky : Theme.text)
                    HStack(spacing: 5) {
                        Text(entry == nil ? s.r("no_guide_info") : channel.name).lineLimit(1)
                        if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: 10)) }
                    }
                    .font(.goat(size: 13)).foregroundStyle(Theme.textFaint)
                    ProgressBarLine(value: entry.map { Double($0.progress(now: now)) } ?? 0,
                                    tint: playing ? AnyShapeStyle(Theme.accent(model.prefs.accent)) : AnyShapeStyle(Color.white.opacity(0.6)), height: 3)
                        .opacity(entry == nil ? 0 : 1)
                        .padding(.top, 6)
                }
            }
            .padding(.horizontal, 16).frame(height: 94)
            .background(PadTheme.card, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
        .contentShape(.contextMenuPreview, RoundedRectangle(cornerRadius: 16, style: .continuous))
        .contextMenu { PadChannelMenu(channel: channel, group: model.groupFor(channel), epgFor: $epgFor) }
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }
}

/// Manter o dedo num canal: juntá-lo aos que estão a dar (até quatro), os favoritos e o guia dele.
struct PadChannelMenu: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    let channel: Channel
    let group: String
    @Binding var epgFor: Channel?

    var body: some View {
        let s = model.strings
        if let content = model.content, model.player.state != .idle, model.extras.count < AppModel.maxExtras, model.current?.key != channel.key {
            Button {
                model.openExtra(content, channel, groupId: group)
                played()
            } label: { Label(s.r("add_channel"), systemImage: "rectangle.split.2x2") }
        }
        Button { model.toggleFavorite(channel) } label: {
            Label(s.r("favorite"), systemImage: model.isFavorite(channel) ? "star.fill" : "star")
        }
        Button { epgFor = channel } label: { Label(s.t("TV guide", "Guia TV"), systemImage: "calendar") }
    }
}

// MARK: A última imagem

/// A última imagem que se viu em cada canal, para o cartão "Continuar" (não é em direto: não gasta a ligação da lista).
/// Fica só neste iPad, na pasta que o sistema pode limpar. Os canais e os grupos com PIN nunca se guardam.
@MainActor @Observable
final class LastPictures {
    static let shared = LastPictures()
    private static let limit = 12
    private(set) var version = 0
    @ObservationIgnored private let folder = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("last-pictures")

    /// O nome do ficheiro não diz a lista nem o canal.
    private func file(_ playlist: String, _ channel: Channel) -> URL {
        let hash = SHA256.hash(data: Data("\(playlist)|\(channel.key)".utf8)).prefix(12).map { String(format: "%02x", $0) }.joined()
        return folder.appendingPathComponent(hash + ".jpg")
    }

    /// Guarda a imagem do canal a dar, se houver uma para guardar.
    func keep(_ model: AppModel) {
        guard let playlist = model.content?.playlist.id, let channel = model.current, model.catchup == nil, !model.isRadio,
              model.player.state == .playing, model.player.hasPicture,
              !model.prefs.isLocked(playlist, channel.categoryId), !model.isChannelLockedSetting(channel) else { return }
        let target = file(playlist, channel), folder = self.folder, limit = Self.limit
        model.player.snapshot { image in
            // Fora da thread principal (ver VideoSnapshot).
            guard let image else { return }
            let scale = min(1, 1280 / CGFloat(max(image.width, 1)))
            let size = CGSize(width: CGFloat(image.width) * scale, height: CGFloat(image.height) * scale)
            guard let data = UIImage(cgImage: image).preparingThumbnail(of: size)?.jpegData(compressionQuality: 0.8) else { return }
            let files = FileManager.default
            try? files.createDirectory(at: folder, withIntermediateDirectories: true)
            guard (try? data.write(to: target, options: .atomic)) != nil else { return }
            // Só as dos últimos canais.
            let saved = (try? files.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
            func date(_ url: URL) -> Date { (try? url.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate) ?? .distantPast }
            for old in saved.sorted(by: { date($0) > date($1) }).dropFirst(limit) { try? files.removeItem(at: old) }
            Task { @MainActor in LastPictures.shared.version += 1 }
        }
    }

    /// Apaga todas.
    func clear() {
        try? FileManager.default.removeItem(at: folder)
        version += 1
    }

    func image(_ playlist: String?, _ channel: Channel) async -> UIImage? {
        guard let playlist else { return nil }
        let path = file(playlist, channel).path
        return await Task.detached(priority: .userInitiated) { UIImage(contentsOfFile: path)?.preparingForDisplay() }.value
    }
}
