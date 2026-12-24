import GoatCore
import SwiftUI

/// O ecrã inicial: em cima, até às pontas, o último canal (a dar mesmo ali, se estiver a dar), a desaparecer para baixo e para a
/// esquerda; por baixo os canais vistos há pouco e os da pessoa. Só canais: o programa é sempre a segunda linha.
struct HomePage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    /// Há um canal a dar; [live]: a imagem dele aparece aqui. (Com vários fica no mini-leitor, e na janela pequena, lá.)
    let playing: Bool
    let live: Bool
    /// O que fica à direita do menu, e a altura da janela.
    let size: CGSize
    /// Até onde vai a faixa da procura.
    let top: CGFloat
    @Binding var epgFor: Channel?
    let onOpen: (PadPage) -> Void
    /// Fecha o canal que está a dar.
    let onStop: () -> Void

    /// Quantos dos favoritos (ou dos primeiros da lista) aparecem.
    private static let own = 40
    /// A página já deslizou para cima.
    @State private var moved = false

    /// Sem os canais e os grupos com PIN (o início está sempre à vista) nem os separadores da lista.
    static func open(_ channel: Channel, _ model: AppModel) -> Bool { !model.hasPadlock(channel) && !model.isGroupLocked(channel.categoryId) && !channel.isDivider }
    private func open(_ channel: Channel) -> Bool { Self.open(channel, model) }

    /// A altura da imagem grande: metade da janela; ao alto (um iPad de pé) não tanto, era quase quadrada.
    private var hero: CGFloat { max(360, min(660, size.height * 0.537, size.width * 0.72)) }

    private func play(_ channel: Channel) {
        model.play(channel, from: channel.key == model.current?.key ? model.groupId : model.groupFor(channel))
        played()
    }

    var body: some View {
        let s = model.strings, cards = CardColumns(size.width - 48)
        let seen = model.channels(in: SpecialCategory.recent).filter(open)
        // O canal aberto por omissão pode nunca se ter visto (é o primeiro da lista): os vistos há pouco contam antes dele.
        let current = model.current.flatMap { open($0) ? $0 : nil }
        let last = playing || seen.contains(where: { $0.key == current?.key }) ? current ?? seen.first : seen.first ?? current
        // Para os minutos e as barras andarem.
        TimelineView(.periodic(from: .now, by: 30)) { _ in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if let last {
                        let on = playing && last.key == model.current?.key
                        HomeHero(channel: last, live: live && on, size: CGSize(width: size.width, height: hero),
                                 onWatch: { if on { onOpen(.watch) } else { play(last) } }, onGuide: { onOpen(.guide) }, onStop: on ? onStop : nil)
                    } else {
                        Color.clear.frame(height: top)
                    }
                    VStack(alignment: .leading, spacing: 26) {
                        let lately = seen.filter { $0.key != last?.key }
                        if !lately.isEmpty { row(s.r("watched_lately"), s.r("tv_guide"), { onOpen(.guide) }, Array(lately.prefix(cards.count)), cards) }
                        let favorites = model.channels(in: SpecialCategory.favorites).filter(open)
                        // (Sem favoritos, os primeiros da lista: só se percorrem os que cabem, podem ser dezenas de milhares.)
                        let mine = favorites.isEmpty ? Array(model.channels(in: SpecialCategory.all).lazy.filter(open).prefix(Self.own)) : Array(favorites.prefix(Self.own))
                        if !mine.isEmpty { row(s.r("your_channels"), s.r("all_channels"), { onOpen(.group(SpecialCategory.all)) }, mine, cards) }
                    }
                    .padding(.horizontal, 24).padding(.bottom, 28)
                }
                .onGeometryChange(for: Bool.self) { $0.frame(in: .scrollView).minY < -40 } action: { moved = $0 }
            }
            // O que desliza passa por baixo da procura (e das horas de um iPad) sem se ver.
            .overlay(alignment: .top) { if moved { Theme.background.opacity(0.88).frame(height: top).allowsHitTesting(false).transition(.opacity) } }
            .animation(.easeOut(duration: 0.15), value: moved)
            .ignoresSafeArea(edges: .top)
        }
    }

    private func row(_ title: String, _ link: String, _ onLink: @escaping () -> Void, _ channels: [Channel], _ cards: CardColumns) -> some View {
        VStack(alignment: .leading, spacing: 13) {
            RowTitle(title: title, link: link, action: onLink)
            LazyVGrid(columns: Array(repeating: GridItem(.fixed(cards.width), spacing: CardColumns.gap, alignment: .topLeading), count: cards.count), alignment: .leading, spacing: 20) {
                ForEach(channels) { channel in
                    PictureCard(channel: channel, group: model.groupFor(channel), width: cards.width, epgFor: $epgFor) { play(channel) }
                }
            }
        }
    }
}

/// O último canal, em grande. A imagem é a do canal a dar; enquanto não a tem, ou parado, a última que se viu dele; senão a que o guia
/// traz do programa. Sem nenhuma, o espaço dela não fica vazio: os canais sobem.
private struct HomeHero: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    let channel: Channel
    let live: Bool
    let size: CGSize
    let onWatch: () -> Void
    let onGuide: () -> Void
    let onStop: (() -> Void)?
    @State private var still: Still?

    private struct Still {
        let image: CGImage
        let ratio: Double
    }

    private var moving: Bool { live && model.player.hasPicture }

    /// A forma da imagem que está a dar. (Um filme largo traz barras pretas por cima e por baixo: aqui ficam de fora.)
    private var shape: CGFloat {
        let video = model.player.view.subviews.lazy.compactMap { $0 as? GoatCoreView }.first?.videoSize ?? .zero
        return video.width > 0 && video.height > 0 ? video.width / video.height : 16 / 9
    }

    var body: some View {
        let entry = model.onNow(channel).now, pictured = moving || still != nil
        ZStack(alignment: .bottomLeading) {
            if pictured { picture } else { glow }
            words(entry)
        }
        .frame(width: size.width, height: pictured ? size.height : min(size.height, 360), alignment: .bottomLeading)
        .task(id: channel.key) { model.requestShortEpg(channel) }
        .task(id: "\(channel.key)|\(entry?.info?.image ?? "")|\(live ? 0 : LastPictures.shared.version)") { await load(entry) }
    }

    private func load(_ entry: EpgEntry?) async {
        if let last = await LastPictures.shared.image(model.content?.playlist.id, channel)?.cgImage {
            if !Task.isCancelled { still = Still(image: last, ratio: Double(last.width) / Double(max(1, last.height))) }
        } else if let url = entry?.info?.image.flatMap({ URL(string: $0) }), let image = await Pictures.shared.load(url, CGSize(width: 1280, height: 720))?.image {
            // (Um cartaz não enche esta largura.)
            let ratio = entry?.pictureRatio(width: image.width, height: image.height) ?? 16 / 9
            if !Task.isCancelled { still = ratio >= 1.2 ? Still(image: image, ratio: ratio) : nil }
        } else if !Task.isCancelled {
            still = nil
        }
    }

    // MARK: A imagem

    /// Da ponta do menu à da janela: some-se para baixo e para o lado do que está escrito, sem borda nenhuma, sobre qualquer fundo.
    private var picture: some View {
        ZStack(alignment: .top) {
            if let still, !moving {
                Image(decorative: still.image, scale: 1).resizable().interpolation(.high)
                    .frame(width: max(size.width, size.height * still.ratio), height: max(size.height, size.width / still.ratio))
            }
            if moving {
                let shape = self.shape, wide = shape > 16 / 9
                let width: CGFloat = max(size.width, wide ? size.height * shape : max(size.width / shape, size.height) * 16 / 9)
                VideoSurface(view: model.player.view).allowsHitTesting(false).frame(width: width, height: width * 9 / 16)
                    .offset(y: wide ? (width / shape - width * 9 / 16) / 2 : 0)
            }
        }
        .frame(width: size.width, height: size.height, alignment: .top)
        .clipped()
        .mask {
            LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.48), .init(color: .black.opacity(0.36), location: 0.78),
                                   .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom)
        }
        .mask {
            LinearGradient(stops: [.init(color: .black.opacity(0.06), location: 0), .init(color: .black.opacity(0.18), location: 0.2), .init(color: .black.opacity(0.7), location: 0.44),
                                   .init(color: .black, location: 0.6)], startPoint: direction == .rightToLeft ? .trailing : .leading,
                           endPoint: direction == .rightToLeft ? .leading : .trailing)
        }
        // No iPad, as horas por cima dela: no claro são escuras, nas outras cores brancas.
        .overlay(alignment: .top) {
            if !Desktop.on {
                LinearGradient(colors: [Theme.background.opacity(Looks.shared.now.light ? 0.85 : 0.45), Theme.background.opacity(0)], startPoint: .top, endPoint: .bottom)
                    .frame(height: size.height * 0.2)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture(perform: onWatch)
        .accessibilityHidden(true)
    }

    private var glow: some View {
        RadialGradient(colors: [Theme.accentStart(model.prefs.accent).opacity(0.16), .clear], center: UnitPoint(x: direction == .rightToLeft ? 0.2 : 0.8, y: 0), startRadius: 0, endRadius: size.width * 0.5)
            .contentShape(Rectangle())
            .onTapGesture(perform: onWatch)
            .accessibilityHidden(true)
    }

    // MARK: O que está escrito

    private func words(_ entry: EpgEntry?) -> some View {
        let s = model.strings
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 18) {
                if model.prefs.showLogos, let url = model.logo(for: channel) {
                    ChannelLogo(url: url, name: channel.name, size: CGSize(width: 104, height: 50))
                }
                Text(channel.name).font(.goat(size: 52, weight: .bold)).lineLimit(1).minimumScaleFactor(0.5)
            }
            if let entry {
                Text(entry.title).font(.goat(size: 19, weight: .semibold)).lineLimit(2).padding(.top, 12)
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
                WideButton(symbol: "play.fill", title: s.r("watch"), main: true, action: onWatch)
                WideButton(symbol: "calendar", title: s.r("tv_guide"), action: onGuide)
                if let onStop { IconButton(symbol: "stop.fill", title: s.r("close_this_channel"), size: 44, action: onStop) }
            }
            .padding(.top, 18)
        }
        .frame(maxWidth: min(size.width - 48, 700), alignment: .leading)
        .padding(.horizontal, 24).padding(.bottom, 28)
    }
}
