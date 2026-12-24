import GoatCore
import SwiftUI

/// O ecrã inicial: em cima, até às pontas, o último canal (a dar mesmo ali, se estiver a dar), a desaparecer para baixo e para a
/// esquerda; por baixo os canais vistos há pouco e os da pessoa.
struct MacHome: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    /// O vídeo a dar aparece aqui. (Com vários canais fica no mini-leitor, e numa janela pequena, lá.)
    let live: Bool
    /// A janela inteira, e o que fica à direita do menu.
    let width: CGFloat
    @Binding var epgFor: Channel?
    let onOpen: (PadPage) -> Void
    /// Fecha o canal que está a dar.
    let onStop: () -> Void

    var body: some View {
        let s = model.strings, room = width - 48, cards = CardColumns(room)
        // Para os minutos e as barras andarem.
        TimelineView(.periodic(from: .now, by: 30)) { _ in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    HomeHero(live: live, width: width, onWatch: { onOpen(.watch) }, onGuide: { onOpen(.guide) }, onStop: onStop)
                    VStack(alignment: .leading, spacing: 26) {
                        let recent = model.channels(in: SpecialCategory.recent).filter { $0.key != model.current?.key }
                        if !recent.isEmpty {
                            row(s.r("watched_lately"), s.r("tv_guide"), { onOpen(.guide) }, Array(recent.prefix(cards.count)), SpecialCategory.recent, cards)
                        }
                        let favorites = model.channels(in: SpecialCategory.favorites), own = !favorites.isEmpty
                        let group = own ? SpecialCategory.favorites : SpecialCategory.all
                        row(s.r("your_channels"), s.r("all_channels"), { onOpen(.group(SpecialCategory.all)) },
                            Array((own ? favorites : model.channels(in: SpecialCategory.all)).prefix(cards.count * 3)), group, cards)
                    }
                    .padding(.horizontal, 24).padding(.bottom, 28)
                }
            }
            .ignoresSafeArea(edges: .top)
        }
    }

    private func row(_ title: String, _ link: String, _ onLink: @escaping () -> Void, _ channels: [Channel], _ group: String, _ cards: CardColumns) -> some View {
        VStack(alignment: .leading, spacing: 13) {
            RowTitle(title: title, link: link, action: onLink)
            LazyVGrid(columns: Array(repeating: GridItem(.fixed(cards.width), spacing: CardColumns.gap, alignment: .topLeading), count: cards.count), alignment: .leading, spacing: 20) {
                ForEach(channels) { channel in
                    PictureCard(channel: channel, group: group, width: cards.width, epgFor: $epgFor) {
                        model.play(channel, from: group)
                        played()
                    }
                }
            }
        }
    }
}

/// O último canal, em grande.
private struct HomeHero: View {
    @Environment(AppModel.self) private var model
    let live: Bool
    let width: CGFloat
    let onWatch: () -> Void
    let onGuide: () -> Void
    let onStop: () -> Void

    private static let height: CGFloat = 440

    var body: some View {
        if let channel = model.current {
            let s = model.strings, entry = model.nowNext(for: channel).now
            ZStack(alignment: .bottomLeading) {
                picture(channel, entry)
                VStack(alignment: .leading, spacing: 0) {
                    HStack(spacing: 18) {
                        if model.prefs.showLogos, let url = model.logo(for: channel) {
                            ChannelLogo(url: url, name: channel.name, size: CGSize(width: 104, height: 50), plate: !Looks.shared.now.light)
                        }
                        Text(channel.name).font(.goat(size: 52, weight: .bold)).lineLimit(1).minimumScaleFactor(0.5)
                    }
                    if let entry {
                        Text(entry.title).font(.goat(size: 19, weight: .semibold)).lineLimit(1).padding(.top, 12)
                        HStack(spacing: 12) {
                            Text(hhmm(entry.start))
                            ProgressBarLine(value: entry.progress(now: nowMs()), tint: AnyShapeStyle(Theme.accent(model.prefs.accent)), height: 4).frame(width: 190)
                            Text(hhmm(entry.end))
                            Text(ProgrammeText.minutes(entry, s))
                        }
                        .font(.goat(size: 15)).monospacedDigit().foregroundStyle(Theme.textDim).lineLimit(1).padding(.top, 9)
                    } else {
                        Text(s.r("no_guide")).font(.goat(size: 16)).foregroundStyle(Theme.textDim).padding(.top, 10)
                    }
                    HStack(spacing: 10) {
                        MacButton(symbol: "play.fill", title: s.r("watch"), main: true, action: onWatch)
                        MacButton(symbol: "calendar", title: s.r("tv_guide"), action: onGuide)
                        if live { IconButton(symbol: "stop.fill", title: s.r("close_this_channel"), size: 44, action: onStop) }
                    }
                    .padding(.top, 18)
                }
                .frame(maxWidth: min(width - 48, 700), alignment: .leading)
                .padding(.horizontal, 24).padding(.bottom, 28)
            }
            .frame(width: width, height: Self.height, alignment: .bottomLeading)
            .task(id: channel.key) { model.requestShortEpg(channel) }
        } else {
            Color.clear.frame(height: Desktop.bar)
        }
    }

    /// A imagem, da ponta do menu à da janela: some-se para baixo e para a esquerda, sem borda nenhuma, sobre qualquer fundo.
    private func picture(_ channel: Channel, _ entry: EpgEntry?) -> some View {
        let height = max(Self.height, width * 9 / 16)
        return HomePicture(channel: channel, entry: entry, live: live, size: CGSize(width: width, height: height))
            // (A parte de cima da imagem é a que tem as caras.)
            .frame(width: width, height: Self.height, alignment: .top)
            .clipped()
            .mask {
                LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.5), .init(color: .black.opacity(0.35), location: 0.8),
                                       .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom)
            }
            .mask {
                LinearGradient(stops: [.init(color: .black.opacity(0.06), location: 0), .init(color: .black.opacity(0.16), location: 0.2), .init(color: .black.opacity(0.7), location: 0.46),
                                       .init(color: .black, location: 0.62)], startPoint: .leading, endPoint: .trailing)
            }
            .contentShape(Rectangle())
            .onTapGesture(perform: onWatch)
            .accessibilityHidden(true)
    }
}

/// O que aparece no cimo do início: o canal a dar; enquanto não tem imagem, ou parado, a última que se viu dele; senão a que o guia
/// traz do programa. Sem nenhuma, nada (o logótipo já está ao lado do nome).
private struct HomePicture: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let entry: EpgEntry?
    let live: Bool
    let size: CGSize
    @State private var still: CGImage?
    @State private var ratio: Double = 16 / 9

    var body: some View {
        ZStack(alignment: .top) {
            Color.clear
            if let still {
                Image(decorative: still, scale: 1).resizable().interpolation(.high)
                    .frame(width: max(size.width, size.height * ratio), height: max(size.height, size.width / ratio))
            }
            if live, model.player.hasPicture { VideoSurface(view: model.player.view).allowsHitTesting(false) }
        }
        .frame(width: size.width, height: size.height, alignment: .top)
        .task(id: "\(channel.key)|\(entry?.info?.image ?? "")|\(live ? 0 : LastPictures.shared.version)") {
            if let last = await LastPictures.shared.image(model.content?.playlist.id, channel)?.cgImage {
                if !Task.isCancelled { (still, ratio) = (last, Double(last.width) / Double(max(1, last.height))) }
            } else if let url = entry?.info?.image.flatMap({ URL(string: $0) }), let image = await Pictures.shared.load(url, size) {
                // (Um cartaz não enche esta largura.)
                let shape = entry?.pictureRatio(width: image.width, height: image.height) ?? 16 / 9
                if !Task.isCancelled { (still, ratio) = (shape >= 1.2 ? image : nil, shape) }
            } else if !Task.isCancelled {
                still = nil
            }
        }
    }
}
