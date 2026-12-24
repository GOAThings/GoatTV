import GoatCore
import SwiftUI

/// Os canais de um grupo: em cartões com a imagem do que está a dar, ou numa lista simples (a escolha fica guardada). Os favoritos são um
/// grupo como os outros, que se pode pôr por ordem. Com o rato parado num cartão abre-se um maior por cima dele, com o que vem a seguir e o
/// que se pode fazer ao canal; com o dedo parado, o menu dele.
struct ChannelsPage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    let id: String
    let width: CGFloat
    /// O menu ao lado só tem os ícones: os grupos escolhem-se no título.
    let picker: Bool
    @Binding var epgFor: Channel?
    let onGroup: (ChannelGroup) -> Void
    @AppStorage("channels_as_list") private var asList = false
    @State private var ordering = false

    var body: some View {
        let s = model.strings, channels = model.channels(in: id), favorites = id == SpecialCategory.favorites
        let arranging = favorites && ordering && channels.count > 1
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                GroupTitle(id: id, picks: picker, onPick: onGroup)
                Text(channelCount(s, channels.count)).font(.goat(size: 15)).foregroundStyle(Theme.textDim).fixedSize()
                Spacer(minLength: 12)
                Group {
                    if favorites, channels.count > 1 {
                        Button { ordering = !arranging } label: {
                            Text(s.r(arranging ? "done" : "favorites_reorder")).font(.goat(size: 15, weight: .semibold)).foregroundStyle(Theme.sky).lineLimit(1)
                                .frame(height: Desktop.on ? 30 : 38).padding(.horizontal, 10).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                    if !arranging { PicturesOrList(asList: $asList) }
                }
                .alignmentGuide(.firstTextBaseline) { $0[VerticalAlignment.center] + 9 }
            }
            .padding(.horizontal, 24).padding(.top, 8).padding(.bottom, 16)
            if channels.isEmpty {
                Text(s.r(favorites ? "favorites_hint" : "no_channels_in_group")).font(.goat(size: 16)).foregroundStyle(Theme.textDim)
                    .multilineTextAlignment(.center).frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if arranging {
                FavoriteOrder(channels: channels)
            } else {
                TimelineView(.periodic(from: .now, by: 30)) { _ in
                    if asList {
                        ChannelTable(channels: channels, group: id, width: width - 48, epgFor: $epgFor, onPlay: play)
                    } else {
                        ChannelPictures(channels: channels, group: id, width: width - 48, epgFor: $epgFor, onPlay: play)
                    }
                }
                // Outro grupo começa no princípio.
                .id("\(id)|\(asList)")
            }
        }
    }

    private func play(_ channel: Channel) {
        model.play(channel, from: id)
        played()
    }
}

/// Pôr os favoritos por ordem, um passo de cada vez.
private struct FavoriteOrder: View {
    @Environment(AppModel.self) private var model
    let channels: [Channel]

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 0) {
                ForEach(Array(channels.enumerated()), id: \.element.uid) { at, channel in
                    HStack(spacing: 14) {
                        Text(verbatim: "\(at + 1)").font(.goat(size: 14)).monospacedDigit().foregroundStyle(Theme.textFaint).frame(width: 30, alignment: .trailing)
                        ChannelLogo(url: model.prefs.showLogos ? model.logo(for: channel) : nil, name: channel.name, size: CGSize(width: 46, height: 28), plate: true)
                            .frame(width: 62, height: 42)
                            .background(Theme.plate, in: RoundedRectangle(cornerRadius: TouchCorners.rest.plate(42), style: .continuous))
                        Text(channel.name).font(.goat(size: 15.5, weight: .semibold)).lineLimit(1)
                        Spacer(minLength: 12)
                        step(channel, -1, "chevron.up", at > 0)
                        step(channel, 1, "chevron.down", at < channels.count - 1)
                    }
                    .frame(height: 62)
                    .overlay(alignment: .bottom) { Theme.line.frame(height: 1) }
                }
            }
            .padding(.horizontal, 24).padding(.bottom, 28)
        }
        .animation(.snappy(duration: 0.25), value: channels.map(\.uid))
    }

    private func step(_ channel: Channel, _ by: Int, _ symbol: String, _ on: Bool) -> some View {
        IconButton(symbol: symbol, title: model.strings.r("favorites_reorder") + (by < 0 ? " ↑" : " ↓"), size: Desktop.touch(38)) { model.moveFavorite(channel, by: by) }
            .disabled(!on)
            .opacity(on ? 1 : 0.35)
    }
}

/// O interruptor entre as imagens e a lista.
private struct PicturesOrList: View {
    @Environment(AppModel.self) private var model
    @Binding var asList: Bool

    var body: some View {
        HStack(spacing: 2) {
            half("square.grid.2x2", model.strings.r("show_pictures"), on: !asList) { asList = false }
            half("list.bullet", model.strings.r("favorite_list_base"), on: asList) { asList = true }
        }
        .padding(3)
        .background(Theme.ink.opacity(0.07), in: RoundedRectangle(cornerRadius: TouchCorners.rest.box, style: .continuous))
    }

    private func half(_ symbol: String, _ title: String, on: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.system(size: 14, weight: .semibold)).foregroundStyle(on ? Theme.text : Theme.textFaint)
                .frame(width: Desktop.touch(44), height: Desktop.on ? 30 : 38)
                .background(Theme.ink.opacity(on ? 0.14 : 0), in: RoundedRectangle(cornerRadius: TouchCorners.inside(TouchCorners.rest.box, 3), style: .continuous))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .help(title)
        .accessibilityLabel(title)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

// MARK: Em imagens

private struct ChannelPictures: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    let channels: [Channel]
    let group: String
    let width: CGFloat
    @Binding var epgFor: Channel?
    let onPlay: (Channel) -> Void
    @State private var rested = Rested()
    @State private var height: CGFloat = 0

    var body: some View {
        let cards = CardColumns(width)
        ScrollView {
            LazyVGrid(columns: Array(repeating: GridItem(.fixed(cards.width), spacing: CardColumns.gap, alignment: .topLeading), count: cards.count), alignment: .leading, spacing: 20) {
                ForEach(channels) { channel in
                    PictureCard(channel: channel, group: group, width: cards.width, epgFor: $epgFor) { onPlay(channel) }
                        .modifier(Resting(channel: channel, rested: rested))
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .overlay {
                // (As contas são a partir da esquerda, em todas as línguas.)
                ZStack(alignment: .topLeading) {
                    Color.clear.allowsHitTesting(false)
                    if let open = rested.open {
                        let size = BigCard.size, x = min(max(0, open.frame.midX - size.width / 2), max(0, width - size.width))
                        BigCard(channel: open.channel, group: group, epgFor: $epgFor, onPlay: { onPlay(open.channel) }, onDone: { rested.close() })
                            .id(open.channel.key)
                            .environment(\.layoutDirection, direction)
                            .onHover { rested.inside($0) }
                            // Por cima do cartão, sem sair do princípio nem do fim da página.
                            .offset(x: x, y: max(0, min(open.frame.minY - 34, height - 350)))
                            .transition(.scale(scale: 0.94).combined(with: .opacity))
                    }
                }
                .environment(\.layoutDirection, .leftToRight)
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
            .animation(.smooth(duration: 0.18), value: rested.open?.channel.key)
            .coordinateSpace(.named(Resting.space))
            .padding(.horizontal, 24).padding(.bottom, 28)
        }
    }
}

/// O cartão onde o rato parou.
@MainActor @Observable
private final class Rested {
    struct Open: Equatable {
        let channel: Channel
        let frame: CGRect
    }

    private(set) var open: Open?
    @ObservationIgnored private var waiting: Task<Void, Never>?
    @ObservationIgnored private var entered = false

    func over(_ channel: Channel, _ frame: CGRect) {
        waiting?.cancel()
        waiting = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(550))
            guard let self, !Task.isCancelled else { return }
            self.entered = false
            self.open = Open(channel: channel, frame: frame)
            // O rato já não estava lá quando ele abriu.
            try? await Task.sleep(for: .milliseconds(500))
            if !Task.isCancelled, !self.entered { self.open = nil }
        }
    }

    func left() { if open == nil { waiting?.cancel() } }

    func inside(_ on: Bool) { if on { entered = true } else { close() } }

    func close() {
        waiting?.cancel()
        open = nil
    }
}

private struct Resting: ViewModifier {
    static let space = "channels"
    let channel: Channel
    let rested: Rested
    @State private var frame = CGRect.zero

    func body(content: Content) -> some View {
        content
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(Self.space)) } action: { frame = $0 }
            .onHover { if $0 { rested.over(channel, frame) } else { rested.left() } }
    }
}

/// O cartão maior: a imagem, o que está a dar, o que vem a seguir e os botões.
private struct BigCard: View {
    static let size = CGSize(width: 326, height: 183)
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    @Environment(RowMenu.self) private var rows
    let channel: Channel
    let group: String
    @Binding var epgFor: Channel?
    let onPlay: () -> Void
    let onDone: () -> Void
    @State private var spot = RowSpot()

    var body: some View {
        let s = model.strings, pair = model.onNow(channel), shape = RoundedRectangle(cornerRadius: TouchCorners.rest.card, style: .continuous)
        VStack(alignment: .leading, spacing: 0) {
            Button { rows.tap(onPlay) } label: {
                ChannelPicture(channel: channel, entry: pair.now, size: Self.size, chip: CGSize(width: 62, height: 42))
                    .overlay(alignment: .bottom) {
                        if let now = pair.now {
                            GeometryReader { geo in
                                ZStack(alignment: .leading) {
                                    OnPicture.text.opacity(0.25)
                                    Rectangle().fill(Theme.accent(model.prefs.accent)).frame(width: geo.size.width * now.progress(now: nowMs()))
                                }
                            }
                            .frame(height: 4)
                        }
                    }
            }
            .buttonStyle(.plain)
            VStack(alignment: .leading, spacing: 5) {
                name(nil).padding(.vertical, 6).frame(maxWidth: .infinity, alignment: .leading).rowSpot(spot, round: 14).padding(.top, -6).padding(.bottom, -3)
                if let now = pair.now { line(now, now: true, s) } else { Text(s.r("no_guide")).font(.goat(size: 14.5)).foregroundStyle(Theme.textDim) }
                if let next = pair.next { line(next, now: false, s) }
                HStack(spacing: 7) {
                    WideButton(symbol: "play.fill", title: s.r("watch"), main: true, height: 38, action: onPlay)
                    IconButton(symbol: model.isFavorite(channel) ? "star.fill" : "star", title: s.r("favorite"), tint: model.isFavorite(channel) ? Theme.star : nil, size: 38) { model.toggleFavorite(channel) }
                    if let now = pair.now {
                        let marked = ChannelRows.recording(channel, now, model)
                        IconButton(symbol: marked ? "stop.circle.fill" : "record.circle", title: s.r(marked ? "cancel_recording" : "record"), tint: marked ? .red : nil, size: 38) {
                            ChannelRows.record(channel, now, model)
                        }
                    }
                    if ChannelRows.canAdd(channel, model) {
                        IconButton(symbol: "rectangle.split.2x2", title: s.r("add_channel"), size: 38) { ChannelRows.add(channel, group, model); played() }
                    }
                    IconButton(symbol: "calendar", title: s.r("tv_guide"), size: 38) { onDone(); epgFor = channel }
                }
                .padding(.top, 10)
            }
            .lineLimit(1)
            .padding(.horizontal, 17).padding(.top, 13).padding(.bottom, 16)
        }
        .frame(width: Self.size.width)
        .background(Theme.balloon)
        .clipShape(shape)
        .overlay { shape.strokeBorder(Theme.ink.opacity(0.1), lineWidth: 1).allowsHitTesting(false) }
        .shadow(color: .black.opacity(Looks.shared.now.light ? 0.25 : 0.6), radius: 28, y: 14)
        .channelMenu(channel, group, from: spot, epgFor: $epgFor) { name($0) }
    }

    /// O número e o nome. [ink]: no cimo do menu dele, numa cor.
    private func name(_ ink: Color?) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 9) {
            if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").monospacedDigit().foregroundStyle(ink?.opacity(0.5) ?? Theme.textFaint) }
            Text(channel.name).foregroundStyle(ink ?? Theme.text)
        }
        .font(.goat(size: 19, weight: .bold)).lineLimit(1)
    }

    private func line(_ e: EpgEntry, now: Bool, _ s: Strings) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 7) {
            Text(hhmm(e.start)).monospacedDigit().foregroundStyle(Theme.textDim).fixedSize()
            Text(e.title).font(.goat(size: 14.5, weight: now ? .medium : .regular)).foregroundStyle(now ? Theme.text : Theme.textDim)
            if now { Text(ProgrammeText.minutes(e, s)).foregroundStyle(Theme.textDim).fixedSize() }
        }
        .font(.goat(size: 14.5))
    }
}

// MARK: Em lista

/// Uma tabela: o número, o logótipo, o nome, o que está a dar com o que falta, e o que vem a seguir. Os botões aparecem na linha que
/// tem o rato.
private struct ChannelTable: View {
    @Environment(AppModel.self) private var model
    let channels: [Channel]
    let group: String
    let width: CGFloat
    @Binding var epgFor: Channel?
    let onPlay: (Channel) -> Void

    var body: some View {
        let s = model.strings, columns = Columns(width: width, numbers: model.prefs.showNumbers, logos: model.prefs.showLogos)
        VStack(spacing: 0) {
            HStack(spacing: Columns.gap) {
                Color.clear.frame(width: columns.lead, height: 1)
                head(s.r("guide_now"), columns.now)
                head("", Columns.left)
                if columns.next > 0 { head(s.r("column_next"), columns.next) }
                if columns.later > 0 { head(s.r("search_later"), columns.later) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 24 + Columns.edge).padding(.bottom, 8)
            Rectangle().fill(Theme.line).frame(height: 1).padding(.horizontal, 24)
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(channels) { channel in
                        ChannelLine(channel: channel, group: group, columns: columns, epgFor: $epgFor) { onPlay(channel) }
                    }
                }
                .padding(.horizontal, 24).padding(.bottom, 28)
            }
        }
    }

    private func head(_ title: String, _ width: CGFloat) -> some View {
        Text(title).font(.goat(size: 13, weight: .medium)).foregroundStyle(Theme.textFaint).lineLimit(1).frame(width: width, alignment: .leading)
    }

    /// As larguras: numa janela estreita saem primeiro o "Mais tarde" e depois o "A seguir".
    fileprivate struct Columns: Equatable {
        static let gap: CGFloat = 18, edge: CGFloat = 12, left: CGFloat = 150
        /// O número, o logótipo e o nome.
        let lead: CGFloat
        let now: CGFloat
        let next: CGFloat
        let later: CGFloat

        init(width: CGFloat, numbers: Bool, logos: Bool) {
            lead = (numbers ? 46 : 0) + (logos ? 72 : 0) + (width > 820 ? 190 : 140)
            let room = width - 2 * Self.edge - lead - Self.left - 2 * Self.gap
            if room > 540 {
                let each = (room - 2 * Self.gap) / 3.2
                (now, next, later) = (each * 1.2, each, each)
            } else if room > 380 {
                let each = (room - Self.gap) / 2.2
                (now, next, later) = (each * 1.2, each, 0)
            } else {
                (now, next, later) = (max(90, room), 0, 0)
            }
        }
    }
}

private struct ChannelLine: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    @Environment(\.played) private var played
    @Environment(\.layoutDirection) private var direction
    let channel: Channel
    let group: String
    let columns: ChannelTable.Columns
    @Binding var epgFor: Channel?
    let onPlay: () -> Void
    @State private var over = false
    @State private var spot = RowSpot()

    var body: some View {
        let now = nowMs(), list = model.schedule(channel), playing = model.current?.key == channel.key && model.player.state != .idle
        let i = list.firstIndex { $0.endMs > now } ?? list.count
        let entry = i < list.count && list[i].startMs <= now ? list[i] : model.onNow(channel).now
        let after = Array(list.dropFirst(entry == nil ? i : i + 1).prefix(2))
        Button { rows.tap(onPlay) } label: {
            HStack(spacing: ChannelTable.Columns.gap) {
                lead(playing ? Theme.sky : Theme.text, faint: Theme.textFaint, ring: true).frame(width: columns.lead, height: 50, alignment: .leading)
                    .rowSpot(spot, round: TouchCorners.rest.row)
                Text(entry?.title ?? model.strings.r("no_guide_info")).font(.goat(size: 14.5)).foregroundStyle(entry == nil ? Theme.textFaint : Theme.text)
                    .frame(width: columns.now, alignment: .leading)
                HStack(spacing: 10) {
                    if let entry {
                        ProgressBarLine(value: entry.progress(now: now), tint: playing ? AnyShapeStyle(Theme.accent(model.prefs.accent)) : AnyShapeStyle(Theme.ink.opacity(0.6)), height: 3)
                        Text(verbatim: "\(max(0, (entry.endMs - now + 59_999) / 60_000)) min").font(.goat(size: 13)).monospacedDigit().foregroundStyle(Theme.textDim).fixedSize()
                    }
                }
                .frame(width: ChannelTable.Columns.left)
                if columns.next > 0 { coming(after.first, columns.next) }
                if columns.later > 0 { coming(after.dropFirst().first, columns.later) }
            }
            .lineLimit(1)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, ChannelTable.Columns.edge)
            .frame(height: 56)
            .background(Theme.ink.opacity(playing ? 0.1 : (over ? 0.06 : 0)), in: RoundedRectangle(cornerRadius: TouchCorners.rest.row, style: .continuous))
            .overlay(alignment: .bottom) { Rectangle().fill(Theme.line).frame(height: over ? 0 : 1) }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .overlay(alignment: .trailing) { if over { buttons(entry).padding(.trailing, 10) } }
        .onHover { over = $0 }
        .channelMenu(channel, group, from: spot, epgFor: $epgFor) { lead($0, faint: $0.opacity(0.5), ring: false) }
        .task(id: channel.key) { model.requestShortEpg(channel) }
        .accessibilityLabel([channel.name, entry?.title].compactMap { $0 }.joined(separator: ", "))
    }

    /// O número, o logótipo e o nome: é daqui que sai o menu do canal, e ficam no cimo dele.
    private func lead(_ ink: Color, faint: Color, ring: Bool) -> some View {
        HStack(spacing: 14) {
            if model.prefs.showNumbers {
                Text(verbatim: "\(channel.num)").font(.goat(size: 14)).monospacedDigit().foregroundStyle(faint).frame(width: 32, alignment: .trailing)
            }
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 46, height: 28), plate: true)
                    .frame(width: 62, height: 42)
                    .background(Theme.plate, in: RoundedRectangle(cornerRadius: TouchCorners.rest.plate(42), style: .continuous))
                    .holdRing(ring ? spot : RowSpot(), round: TouchCorners.rest.plate(42), color: Theme.text)
            }
            Text(channel.name).font(.goat(size: 15.5, weight: .semibold)).foregroundStyle(ink)
            if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: 11)).foregroundStyle(faint) }
            if model.isFavorite(channel) { Image(systemName: "star.fill").font(.system(size: 11)).foregroundStyle(Theme.star) }
        }
        .lineLimit(1)
    }

    private func coming(_ e: EpgEntry?, _ width: CGFloat) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            if let e {
                Text(hhmm(e.start)).monospacedDigit().foregroundStyle(Theme.textFaint).fixedSize()
                Text(e.title).foregroundStyle(Theme.textDim)
            }
        }
        .font(.goat(size: 14))
        .frame(width: width, alignment: .leading)
    }

    private func buttons(_ entry: EpgEntry?) -> some View {
        let s = model.strings, favorite = model.isFavorite(channel)
        return HStack(spacing: 6) {
            IconButton(symbol: favorite ? "star.fill" : "star", title: s.r("favorite"), tint: favorite ? Theme.star : nil, size: 36) { model.toggleFavorite(channel) }
            if let entry {
                let marked = ChannelRows.recording(channel, entry, model)
                IconButton(symbol: marked ? "stop.circle.fill" : "record.circle", title: s.r(marked ? "cancel_recording" : "record"), tint: marked ? .red : nil, size: 36) {
                    ChannelRows.record(channel, entry, model)
                }
            }
            if ChannelRows.canAdd(channel, model) {
                IconButton(symbol: "rectangle.split.2x2", title: s.r("add_channel"), size: 36) { ChannelRows.add(channel, group, model); played() }
            }
            IconButton(symbol: "calendar", title: s.r("tv_guide"), size: 36) { epgFor = channel }
        }
        .padding(.leading, 34)
        // Por cima do que está escrito na ponta da linha.
        .background {
            LinearGradient(stops: [.init(color: Theme.balloon.opacity(0), location: 0), .init(color: Theme.balloon, location: 0.16)],
                           startPoint: direction == .rightToLeft ? .trailing : .leading, endPoint: direction == .rightToLeft ? .leading : .trailing)
                .clipShape(RoundedRectangle(cornerRadius: TouchCorners.rest.row, style: .continuous))
                .padding(.vertical, -6)
        }
    }
}
