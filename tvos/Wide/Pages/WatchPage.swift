import GoatCore
import SwiftUI

/// O canal em grande: por baixo da imagem, o canal, o que está a dar e o que vem a seguir; ao lado, os canais do grupo. A imagem é
/// do PadMain, que a põe no espaço vazio daqui.
struct WatchPage: View {
    @Environment(\.layoutDirection) private var direction
    let frame: PadFrame
    let tiles: Tiles
    let actions: PlayerActions
    @Binding var epgFor: Channel?
    /// A altura do que está por baixo da imagem.
    @State private var tall: CGFloat = 180

    var body: some View {
        let gap = Color.clear.frame(height: frame.video.height)
        // (Os botões e a placa por baixo da imagem têm os cantos do leitor.)
        let now = ChannelNow(width: frame.video.width, tiles: tiles, actions: actions).environment(\.touchCorners, .player)
        Group {
            if frame.beside {
                HStack(spacing: 0) {
                    VStack(spacing: 0) {
                        gap
                        ScrollView { now.padding(.horizontal, 24).padding(.top, 24).padding(.bottom, 24) }
                    }
                    .frame(width: frame.video.width)
                    list
                }
            } else {
                VStack(spacing: 0) {
                    gap
                    // (Numa janela baixa desliza: a lista fica sempre com umas linhas.)
                    ScrollView {
                        now.padding(.horizontal, 24).padding(.vertical, 18).onGeometryChange(for: CGFloat.self) { $0.size.height } action: { tall = $0 }
                    }
                    .scrollBounceBehavior(.basedOnSize)
                    .frame(height: min(tall, max(110, frame.screen.height - frame.video.maxY - 230)))
                    list
                }
            }
        }
        // (Num Mac, até ao cimo da janela.)
        .ignoresSafeArea(edges: Desktop.on ? .top : [])
    }

    private var list: some View {
        ChannelsBeside(tiles: tiles, small: frame.beside && frame.list < 290, epgFor: $epgFor)
            // (Em árabe fica do lado dos botões da janela: por baixo deles.)
            .padding(.top, frame.beside ? (direction == .rightToLeft ? 34 : 10) : 0)
            .background(alignment: .top) { if frame.beside { WindowDrag().frame(height: 40) } }
            .background { if let side = Looks.shared.now.side { side.color.ignoresSafeArea() } }
            .overlay(alignment: frame.beside ? .leading : .top) {
                if Looks.shared.now.side == nil { Theme.line.frame(width: frame.beside ? 1 : nil, height: frame.beside ? nil : 1) }
            }
    }
}

/// O que está a dar no canal que se ouve (o principal, ou um dos extra): o canal primeiro, com o programa por baixo e os botões ao
/// lado; e o que vem a seguir, com um sino para lembrar.
private struct ChannelNow: View {
    @Environment(AppModel.self) private var model
    @Environment(\.touchCorners) private var corners
    let width: CGFloat
    let tiles: Tiles
    let actions: PlayerActions
    @AppStorage("pad_multi_big") private var big = false

    var body: some View {
        if let slot = tiles.slot, model.extras.indices.contains(slot) {
            // De um canal de outra lista não se conhece o guia.
            let view = model.extras[slot]
            now(view.channel, known: view.content.playlist.id == model.content?.playlist.id, extra: true)
        } else if let channel = model.current {
            now(channel, known: true, extra: false).task(id: channel.key) { model.requestShortEpg(channel) }
        }
    }

    private func now(_ channel: Channel, known: Bool, extra: Bool) -> some View {
        TimelineView(.periodic(from: .now, by: 30)) { _ in
            let time = nowMs(), list = known ? model.schedule(channel) : []
            let live = known ? (list.first(where: { $0.isOn(at: time) }) ?? model.onNow(channel).now) : nil
            let again: EpgEntry? = extra ? nil : model.catchup.map { c in
                list.first(where: { $0.startMs == c.startMs }) ?? EpgEntry(title: c.title, startMs: c.startMs, endMs: c.endMs)
            }
            let later = again == nil ? Array(list.filter { $0.startMs >= (live?.endMs ?? time) }.prefix(4)) : []
            let narrow = width < 700
            VStack(alignment: .leading, spacing: 0) {
                if narrow {
                    heading(channel, again ?? live, live: again == nil)
                    buttons(channel, extra: extra, known: known).padding(.top, 14)
                } else {
                    HStack(spacing: 20) {
                        heading(channel, again ?? live, live: again == nil)
                        Spacer(minLength: 0)
                        // (Os botões ficam inteiros; o nome e as horas é que cedem.)
                        buttons(channel, extra: extra, known: known).fixedSize(horizontal: true, vertical: false)
                    }
                }
                details(channel, again ?? live, later).padding(.top, 24)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func heading(_ channel: Channel, _ entry: EpgEntry?, live: Bool) -> some View {
        let s = model.strings
        return HStack(spacing: 18) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 74, height: 44), plate: true)
                    .frame(width: 98, height: 66)
                    .background(Theme.plate, in: RoundedRectangle(cornerRadius: corners.plate(66), style: .continuous))
            }
            VStack(alignment: .leading, spacing: 5) {
                HStack(alignment: .firstTextBaseline, spacing: 11) {
                    if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").font(.goat(size: 24, weight: .medium)).monospacedDigit().foregroundStyle(Theme.textFaint) }
                    Text(channel.name).font(.goat(size: 33, weight: .bold)).minimumScaleFactor(0.6)
                }
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    if let entry {
                        Text(entry.title).font(.goat(size: 16.5, weight: .semibold))
                        Text(ProgrammeText.times(entry, s, left: live)).font(.goat(size: 15.5)).monospacedDigit().foregroundStyle(Theme.textDim).minimumScaleFactor(0.85).layoutPriority(-1)
                    } else {
                        Text(s.r("no_guide")).font(.goat(size: 16)).foregroundStyle(Theme.textDim)
                    }
                }
            }
            .lineLimit(1)
        }
    }

    /// Os mais usados à vista; os outros no botão dos três pontos.
    private func buttons(_ channel: Channel, extra: Bool, known: Bool) -> some View {
        let s = model.strings, ts = model.player.timeshift
        return HStack(spacing: 9) {
            // Atrás do direto, ou num catch-up: voltar a ele.
            if !extra, model.catchup != nil || ts.shifted {
                WideButton(symbol: "forward.end.fill", title: s.r("player_go_live") + (model.catchup == nil ? "  " + behindLabel(ts.behindMs) : ""), height: 46) { PlayerClock(model).goLive() }
            }
            // Com o temporizador ligado, quanto falta; desligado, está nos três pontos.
            if let at = model.sleepAt {
                SleepButton(at: at)
            }
            if known { StarIcon(channel: channel) }
            if !extra, model.recordingOf(channel) != nil {
                IconButton(symbol: "stop.circle.fill", title: s.r("stop_recording"), tint: .red) { model.stopRecording(channel) }
            } else if !extra, model.canRecord(soon: true) {
                IconButton(symbol: "record.circle", title: s.r("record")) { model.recordNow(channel) }
                    .disabled(!model.canRecord())
            }
            if model.extras.count < AppModel.maxExtras { PickIcon(title: s.r("add_channel"), symbol: tiles.several ? "plus" : "rectangle.split.2x2") }
            if tiles.several { IconButton(symbol: big ? "rectangle.split.2x2" : "rectangle.bottomthird.inset.filled", title: s.r("split_screen")) { big.toggle() } }
            if extra {
                // (A lista ao lado muda-o por um da mesma lista; aqui também por um de outra.)
                PickIcon(slot: tiles.slot, title: s.r("change_this_channel"), symbol: "rectangle.2.swap")
                IconButton(symbol: "xmark", title: s.r("close_this_channel")) { tiles.close(tiles.focus) }
            } else {
                if PlayerOption.shown(model).contains(.backup) {
                    IconButton(symbol: "arrow.left.arrow.right", title: PlayerOption.backup.title(model)) { actions.option(.backup) }
                }
                MoreIcon(tiles: tiles, actions: actions)
            }
        }
    }

    /// Agora, com o que o guia diz do programa, e os seguintes: tantos quantos cabem.
    @ViewBuilder private func details(_ channel: Channel, _ shown: EpgEntry?, _ later: [EpgEntry]) -> some View {
        let s = model.strings
        let about = shown?.info?.text, kind = shown?.info?.line, first = about != nil || kind != nil
        let count = width < 620 ? 2 : (width < 860 ? 3 : 4), shownLater = later.prefix(count - (first ? 1 : 0))
        // Com mais do que o nome, o programa de agora fica com um pouco mais de espaço do que cada um dos seguintes.
        let gap: CGFloat = 26, room = width - 48, lead = shownLater.isEmpty ? room : max(room * 0.3, (room - gap * CGFloat(shownLater.count)) / CGFloat(shownLater.count + 1))
        HStack(alignment: .top, spacing: gap) {
            if first {
                column(s.r("guide_now")) {
                    if let kind { Text(kind).font(.goat(size: 14.5, weight: .medium)).foregroundStyle(Theme.textDim).lineLimit(1) }
                    if let about { Text(about).font(.goat(size: 14.5)).foregroundStyle(Theme.textDim).lineSpacing(3).lineLimit(5) }
                }
                .frame(width: lead)
            }
            ForEach(shownLater, id: \.startMs) { e in
                let reminded = model.hasReminder(channel, e)
                Button { model.toggleReminder(channel, e) } label: {
                    column(hhmm(e.start)) {
                        HStack(alignment: .firstTextBaseline, spacing: 8) {
                            Text(e.title).font(.goat(size: 15.5, weight: .semibold)).lineLimit(2).multilineTextAlignment(.leading)
                            Spacer(minLength: 0)
                            Image(systemName: reminded ? "bell.fill" : "bell").font(.system(size: 14)).foregroundStyle(reminded ? Theme.sky : Theme.textFaint)
                        }
                    }
                }
                .buttonStyle(.plain)
                .help(s.r(reminded ? "remove_reminder" : "set_reminder"))
                .accessibilityLabel("\(hhmm(e.start)) \(e.title), \(s.r("set_reminder"))")
            }
        }
    }

    private func column(_ title: String, @ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Theme.line.frame(height: 1).padding(.bottom, 7)
            Text(title).font(.goat(size: 14, weight: .medium)).monospacedDigit().foregroundStyle(Theme.textFaint)
            content()
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
        .contentShape(Rectangle())
    }
}

// MARK: A lista ao lado

/// Um botão que escolhe um canal, só com o ícone (ver ChannelPicker).
private struct PickIcon: View {
    var slot: Int?
    let title: String
    let symbol: String

    var body: some View { ChannelPicker(slot: slot, title: title, symbol: symbol) { IconButtonLabel(symbol: symbol) } }
}

/// Os três pontos da página do canal: o "Mais" da barra, que aqui cresce deles.
private struct MoreIcon: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let tiles: Tiles
    let actions: PlayerActions
    @AppStorage("pad_multi_big") private var big = false
    @State private var spot = RowSpot()

    var body: some View {
        let title = model.strings.r("more")
        IconButton(symbol: "ellipsis", title: title) {
            let items = PlayerItems(model: model, tiles: tiles, actions: actions, big: $big), pages = items.pages
            rows.open(.icon, from: spot.box(), round: spot.round, page: { items.page($0, pages) }, gone: { pages.reset() }) { color in
                Image(systemName: "ellipsis").font(.system(size: PopSizes.here.symbol, weight: .semibold)).foregroundStyle(color).frame(maxWidth: .infinity)
            }
        }
        .rowSpot(spot, round: 23)
    }
}

/// O temporizador, com o que falta: as escolhas dele crescem do botão.
private struct SleepButton: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let at: Date
    @State private var spot = RowSpot()

    var body: some View {
        let left = "\(Int(at.timeIntervalSinceNow / 60) + 1) min"
        WideButton(symbol: "moon.fill", title: left, tint: Theme.sky, height: 46) {
            let model = model
            rows.open(.button, from: spot.box(), round: spot.round, page: { _ in PopPages.sleep(model) }) { color in
                HStack(spacing: 8) {
                    Image(systemName: "moon.fill")
                    Text(left)
                }
                .font(.goat(size: 15, weight: .semibold)).lineLimit(1).foregroundStyle(color).frame(maxWidth: .infinity)
            }
        }
        .rowSpot(spot, round: 23)
    }
}

/// Os canais de um grupo ao lado da imagem. Um toque muda o canal que se ouve (com vários no ecrã, o que tem a moldura).
private struct ChannelsBeside: View {
    @Environment(AppModel.self) private var model
    let tiles: Tiles
    /// Numa janela pequena, os logótipos são mais pequenos: o nome fica inteiro.
    let small: Bool
    @Binding var epgFor: Channel?
    @State private var group: String?
    @State private var picking = false
    @State private var searching = false
    @State private var query = ""
    @State private var found: [Channel]?
    @State private var pinFor: ChannelGroup?
    @FocusState private var typing: Bool

    /// O grupo pode não estar à vista (ex.: "Todos" escondido): fica o do canal a dar, ou o primeiro.
    private var shown: String {
        model.shownGroup(group)
    }

    private var heard: String? { tiles.slot.map { model.extras[$0].channel.key } ?? model.current?.key }

    private func pick(_ channel: Channel) {
        let from = found == nil ? shown : model.groupFor(channel)
        if let slot = tiles.slot, let content = model.content {
            model.openExtra(content, channel, groupId: from, slot: slot)
        } else {
            model.play(channel, from: from)
        }
        typing = false
    }

    var body: some View {
        let s = model.strings, id = shown, channels = found ?? model.channels(in: id)
        VStack(spacing: 0) {
            header(id)
            if channels.isEmpty {
                Text(s.r(found == nil ? "no_channels_in_group" : "search_no_results")).font(.goat(size: 15)).foregroundStyle(Theme.textFaint)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(spacing: 4) {
                            ForEach(channels) { channel in
                                ListedChannel(channel: channel, group: id, on: channel.key == heard, small: small, epgFor: $epgFor) { pick(channel) }
                            }
                        }
                        .padding(.horizontal, 12).padding(.bottom, 16)
                    }
                    // O canal a dar fica à vista ao abrir, ao mudar de grupo e ao mudar de canal por outro lado.
                    .onAppear { show(heard, in: channels, proxy) }
                    .onChange(of: id) { show(heard, in: model.channels(in: id), proxy) }
                    .onChange(of: heard) { _, key in withAnimation { show(key, in: channels, proxy, anchor: nil) } }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .task(id: query) {
            let text = query.trimmingCharacters(in: .whitespaces)
            guard text.count >= 2 else { return found = nil }
            // Fora da thread principal: numa lista grande são dezenas de milhares de canais.
            let all = model.channels(in: SpecialCategory.all)
            let hits = await Task.detached(priority: .userInitiated) {
                Array(all.lazy.filter { $0.name.localizedCaseInsensitiveContains(text) }.prefix(200))
            }.value
            if !Task.isCancelled { found = hits }
        }
        .askPin(for: $pinFor) { group = $0.id }
    }

    private func show(_ key: String?, in channels: [Channel], _ proxy: ScrollViewProxy, anchor: UnitPoint? = .center) {
        guard let channel = channels.first(where: { $0.key == key }) else { return }
        proxy.scrollTo(channel.id, anchor: anchor)
    }

    private func header(_ id: String) -> some View {
        let s = model.strings
        return HStack(spacing: 10) {
            if searching {
                Image(systemName: "magnifyingglass").font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.textFaint)
                TextField(s.r("search_channels"), text: $query).font(.goat(size: 15.5)).focused($typing)
                    .onAppear { typing = true }
                    .onEscape(stopSearching)
                icon("xmark", s.r("close"), stopSearching)
            } else {
                Button { picking = true } label: {
                    HStack(spacing: 7) {
                        Text(model.groups.first { $0.id == id }?.name ?? "").font(.goat(size: 18, weight: .bold)).lineLimit(1)
                        Image(systemName: "chevron.down").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.textFaint)
                    }
                    .frame(height: Desktop.touch(36)).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .popover(isPresented: $picking, arrowEdge: Desktop.below) {
                    GroupPicker(selected: id) { g in
                        picking = false
                        if model.isGroupLocked(g.id) { pinFor = g } else { group = g.id }
                    }
                    .balloonLook()
                }
                Spacer(minLength: 0)
                icon("magnifyingglass", s.r("search")) { searching = true }
            }
        }
        .padding(.leading, 22).padding(.trailing, 14).padding(.top, 8).padding(.bottom, 8)
    }

    private func stopSearching() { (searching, query, found) = (false, "", nil) }

    private func icon(_ symbol: String, _ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.textDim).frame(width: Desktop.touch(36), height: Desktop.touch(36)).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .help(title)
        .accessibilityLabel(title)
    }
}

/// Um canal da lista ao lado: o logótipo numa placa, o número e o nome, o programa e quanto passou dele.
private struct ListedChannel: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let channel: Channel
    let group: String
    let on: Bool
    let small: Bool
    @Binding var epgFor: Channel?
    let action: () -> Void
    @State private var over = false
    @State private var spot = RowSpot()

    var body: some View {
        let entry = model.prefs.epgInList ? model.onNow(channel).now : nil
        Button { rows.tap(action) } label: {
            face(entry, nil)
                .background(Theme.ink.opacity(on ? 0.12 : (over ? 0.06 : 0)), in: RoundedRectangle(cornerRadius: TouchCorners.rest.tallRow, style: .continuous))
                .rowSpot(spot, round: TouchCorners.rest.tallRow)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { over = $0 }
        .channelMenu(channel, group, from: spot, epgFor: $epgFor) { face(entry, $0) }
        .task(id: channel.key) { model.requestShortEpg(channel) }
        .accessibilityLabel([channel.name, entry?.title].compactMap { $0 }.joined(separator: ", "))
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    /// O que está escrito na linha. [ink]: no cimo do menu do canal, numa cor.
    private func face(_ entry: EpgEntry?, _ ink: Color?) -> some View {
        let faint = ink?.opacity(0.5) ?? Theme.textFaint
        return HStack(spacing: small ? 11 : 14) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: small ? CGSize(width: 46, height: 30) : CGSize(width: 62, height: 38), plate: true)
                    .frame(width: small ? 58 : 80, height: small ? 44 : 56)
                    .background(Theme.plate, in: RoundedRectangle(cornerRadius: TouchCorners.rest.plate(small ? 44 : 56), style: .continuous))
                    .holdRing(ink == nil ? spot : RowSpot(), round: TouchCorners.rest.plate(small ? 44 : 56), color: Theme.text)
            }
            VStack(alignment: .leading, spacing: 2) {
                HStack(alignment: .firstTextBaseline, spacing: 7) {
                    if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").font(.goat(size: 15)).monospacedDigit().foregroundStyle(faint) }
                    Text(channel.name).font(.goat(size: 15.5, weight: .semibold)).foregroundStyle(ink ?? Theme.text)
                    Spacer(minLength: 0)
                    // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                    if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: 11)).foregroundStyle(faint) }
                }
                if let entry {
                    Text(entry.title).font(.goat(size: 13.5)).foregroundStyle(ink?.opacity(0.62) ?? Theme.textDim)
                    ProgressBarLine(value: entry.progress(now: nowMs()), tint: on ? AnyShapeStyle(Theme.accent(model.prefs.accent)) : AnyShapeStyle((ink ?? Theme.ink).opacity(0.7)), height: 3)
                        .padding(.top, 5)
                }
            }
            .lineLimit(1)
        }
        .padding(.horizontal, 8).frame(height: 76)
    }
}

/// Os grupos, num balão: o nome e quantos canais têm. Com muitos, procura-se pelo nome.
struct GroupPicker: View {
    @Environment(AppModel.self) private var model
    @Environment(\.touchCorners) private var corners
    let selected: String
    var tallest: CGFloat = 460
    /// Os que se mostram; nil: todos os da lista (também os que têm PIN: quem abre o balão pede-o).
    var groups: [ChannelGroup]?
    let onPick: (ChannelGroup) -> Void
    @State private var query = ""

    var body: some View {
        let text = query.trimmingCharacters(in: .whitespaces), groups = self.groups ?? model.groups
        let shown = text.isEmpty ? groups : groups.filter { $0.name.localizedCaseInsensitiveContains(text) }
        let whole = CGFloat(groups.count) * (Desktop.touch(37) + 1) + 2 * corners.menuInset + (groups.count > 12 ? 43 : 0)
        VStack(spacing: 0) {
            if groups.count > 12 {
                HStack(spacing: 9) {
                    Image(systemName: "magnifyingglass").font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.textFaint)
                    TextField(model.strings.r("search"), text: $query).font(.goat(size: 14.5))
                }
                .padding(.horizontal, 14).frame(height: 42)
                Theme.line.frame(height: 1)
            }
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 1) { ForEach(shown, id: \.id) { row($0) } }.padding(corners.menuInset)
                }
                // (Só quando não cabem todos.)
                .onAppear { if whole > tallest { proxy.scrollTo(selected, anchor: .center) } }
            }
        }
        .frame(width: 270, height: min(tallest, whole))
    }

    private func row(_ g: ChannelGroup) -> some View {
        let on = g.id == selected
        return Button { onPick(g) } label: {
            HStack(spacing: 8) {
                Text(g.name).font(.goat(size: 14.5, weight: on ? .semibold : .medium)).foregroundStyle(on ? Theme.selected : Theme.text).lineLimit(1)
                Spacer(minLength: 0)
                if model.isGroupLocked(g.id) {
                    Image(systemName: "lock.fill").font(.system(size: 11)).foregroundStyle(Theme.textFaint)
                } else {
                    Text(verbatim: "\(model.channels(in: g.id).count)").font(.goat(size: 13)).monospacedDigit().foregroundStyle(Theme.textFaint)
                }
            }
            .padding(.horizontal, 11).frame(height: Desktop.touch(37))
            .modifier(MenuRowFill(on: on, radius: corners.menuRow))
        }
        .buttonStyle(.plain)
        .id(g.id)
    }
}
