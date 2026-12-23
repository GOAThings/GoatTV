import GoatCore
import SwiftUI

/// O guia do iPad: os canais à esquerda e as horas por cima, os dois presos enquanto a grelha desliza para todos os lados.
/// Tocar num programa abre-o em baixo (ver, gravar, lembrar); tocar outra vez, ou no canal, abre o canal.
///
/// A grelha tem o tamanho todo (os dias do guia por todos os canais do grupo), mas só se montam as linhas e as horas à
/// vista: há listas com dezenas de milhares de canais.
struct PadGuide: View {
    static let barHeight: CGFloat = 128

    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    @Binding var epgFor: Channel?
    /// Há um programa aberto em baixo (o mini-leitor sobe).
    @Binding var barOpen: Bool
    /// Ao alto, a coluna dos canais é mais estreita.
    let narrow: Bool
    /// O espaço em baixo para o mini-leitor não tapar os últimos canais.
    let room: CGFloat
    @State private var group: String?
    @State private var pinFor: ChannelGroup?
    @State private var pin = ""
    @State private var picked: Picked?
    @State private var window: Window?
    @State private var position = ScrollPosition()
    /// Onde a grelha está. Numa classe, para andar com o dedo sem redesenhar nada: ir para uma hora ou para um grupo dá os
    /// dois lados (só com um, o outro voltava ao princípio).
    @State private var place = Place()
    /// O guia não anda com o relógio enquanto se está nele: só a linha do agora.
    @State private var opened = nowMs()

    private struct Picked: Equatable {
        let channel: Channel
        let entry: EpgEntry
        let group: String
    }

    /// As linhas e as meias horas montadas (algumas a mais do que se vê, para não aparecerem vazias ao deslizar).
    private struct Window: Equatable {
        var rows: Range<Int>
        var slots: Range<Int>
        /// A primeira meia hora à vista (o dia escrito no canto).
        var first: Int
    }

    private final class Place {
        var offset = CGPoint.zero
    }

    private struct Line: Identifiable {
        let index: Int
        let channel: Channel
        var id: Int { channel.uid }
    }

    private static let slot: Int64 = 1_800_000

    private var scale: GuideScale {
        let past = Int64(model.prefs.epgPastHours) * 3_600_000
        let from = opened - past
        return GuideScale(start: from - from % Self.slot, column: narrow ? 154 : 218)
    }

    private var end: Int64 { opened + Int64(model.prefs.epgFutureHours) * 3_600_000 }

    var body: some View {
        let groups = model.groups
        // O grupo pode não estar à vista (ex.: "Todos" escondido): fica o do canal a dar, ou o primeiro.
        let wanted = group ?? model.groupId
        let shown = groups.contains { $0.id == wanted } ? wanted
            : groups.first { $0.id == model.current?.categoryId }?.id
            ?? groups.first { !model.isGroupLocked($0.id) }?.id ?? wanted
        let channels = model.channels(in: shown)
        TimelineView(.everyMinute) { context in
            let now = Int64(context.date.timeIntervalSince1970 * 1000)
            VStack(spacing: 0) {
                top(groups, shown, now: now)
                if channels.isEmpty {
                    Text(model.strings.r("no_channels_in_group")).foregroundStyle(Theme.textFaint)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    grid(channels, shown, now: now)
                }
            }
            .overlay(alignment: .bottom) {
                if let picked {
                    PadProgramme(channel: picked.channel, entry: picked.entry, now: now, onWatch: { watch(picked.channel, picked.group) }, onCatchup: {
                        model.playCatchup(picked.channel, picked.entry)
                        played()
                    }, onClose: { self.picked = nil })
                        .frame(height: Self.barHeight)
                        .background(PadTheme.side.ignoresSafeArea(edges: [.bottom, .trailing]))
                        .overlay(alignment: .top) { Rectangle().fill(PadTheme.line).frame(height: 1) }
                        .transition(.move(edge: .bottom))
                }
            }
            .animation(.smooth(duration: 0.28), value: picked != nil)
        }
        .onChange(of: picked != nil) { _, open in barOpen = open }
        .onDisappear { barOpen = false }
        .onChange(of: shown) {
            picked = nil
            position.scrollTo(point: CGPoint(x: place.offset.x, y: 0))
        }
        .alert(model.strings.r("enter_pin"), isPresented: Binding(get: { pinFor != nil }, set: { if !$0 { pinFor = nil } })) {
            SecureField("PIN", text: $pin).keyboardType(.numberPad)
            Button("OK") {
                if let g = pinFor {
                    if model.unlockGroup(g.id, pin: pin) { group = g.id } else { model.showToast(model.pinRejected()) }
                }
                pin = ""
            }
            Button(model.strings.r("cancel"), role: .cancel) { pin = "" }
        }
    }

    private func watch(_ channel: Channel, _ group: String) {
        model.play(channel, from: group)
        played()
    }

    private func pick(_ channel: Channel, _ entry: EpgEntry, _ group: String) {
        let next = Picked(channel: channel, entry: entry, group: group)
        // Tocar outra vez no programa a dar abre o canal.
        if picked == next, entry.isOn(at: nowMs()) { watch(channel, group) } else { picked = next }
    }

    // MARK: Por cima: os grupos, Agora e o dia

    private func top(_ groups: [ChannelGroup], _ shown: String, now: Int64) -> some View {
        let s = model.strings
        let here = window.map { $0.slots.contains(Int((now - scale.start) / Self.slot)) && abs($0.first - Int((now - scale.start) / Self.slot)) <= 3 } ?? true
        return HStack(spacing: 10) {
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    // Só os separadores à vista: há listas com centenas de grupos.
                    LazyHStack(spacing: 2) {
                        ForEach(groups, id: \.id) { g in
                            let on = g.id == shown
                            Button {
                                if model.isGroupLocked(g.id) { pinFor = g } else { group = g.id }
                            } label: {
                                Text(model.isGroupLocked(g.id) ? "🔒 \(g.name)" : g.name).font(.goat(size: 15, weight: .semibold)).lineLimit(1)
                                    .foregroundStyle(on ? Theme.text : Theme.textFaint)
                                    .padding(.horizontal, 16).frame(height: 38)
                                    .background(on ? PadTheme.raised : .clear, in: Capsule())
                                    .contentShape(Capsule())
                            }
                            .buttonStyle(.plain)
                            .id(g.id)
                        }
                    }
                    .padding(.horizontal, 12)
                }
                .fixedSize(horizontal: false, vertical: true)
                .onAppear { proxy.scrollTo(shown, anchor: .center) }
                .onChange(of: shown) { _, id in withAnimation { proxy.scrollTo(id, anchor: .center) } }
            }
            Button { go(to: nowMs()) } label: {
                Text(s.r("guide_now")).font(.goat(size: 15, weight: .semibold)).foregroundStyle(here ? Color.black : Theme.text)
                    .padding(.horizontal, 16).frame(height: 38)
                    .background(here ? Color.white : PadTheme.pill, in: Capsule())
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            Menu {
                ForEach(days, id: \.self) { day in
                    Button(phoneDayLabel(s, day)) { go(to: day) }
                }
            } label: {
                HStack(spacing: 6) {
                    Text(phoneDayLabel(s, visibleStart)).font(.goat(size: 15, weight: .semibold)).lineLimit(1)
                    Image(systemName: "chevron.down").font(.system(size: 11, weight: .bold))
                }
                .foregroundStyle(Theme.text)
                .padding(.horizontal, 16).frame(height: 38)
                .background(PadTheme.pill, in: Capsule())
                .contentShape(Capsule())
            }
            .buttonStyle(.plain)
        }
        .padding(.trailing, 18).padding(.vertical, 12)
    }

    /// A hora no meio do que se vê (o dia do botão muda quando a maior parte do ecrã já é do outro).
    private var visibleStart: Int64 { window.map { scale.start + Int64($0.first + 2) * Self.slot } ?? opened }

    /// Os dias que o guia tem, cada um a esta hora.
    private var days: [Int64] {
        let day: Int64 = 86_400_000
        return (-7...7).map { opened + Int64($0) * day }.filter { $0 >= scale.start && $0 < end }
    }

    /// Onde fica a grelha para se ver a hora [time]: a meia hora em que está encosta-se à coluna dos canais.
    private func left(of time: Int64) -> CGFloat { max(0, scale.x(time - time % Self.slot) - scale.column - 2) }

    private func go(to time: Int64) {
        withAnimation(.smooth(duration: 0.4)) { position.scrollTo(point: CGPoint(x: left(of: time), y: place.offset.y)) }
    }

    // MARK: A grelha

    private func grid(_ channels: [Channel], _ group: String, now: Int64) -> some View {
        let scale = self.scale
        let height = GuideScale.head + CGFloat(channels.count) * GuideScale.row + room + (picked == nil ? 0 : Self.barHeight)
        let nowSlot = Int((opened - scale.start) / Self.slot)
        let shown = window ?? Window(rows: 0..<20, slots: max(0, nowSlot - 4)..<(nowSlot + 12), first: nowSlot)
        let upper = min(channels.count, shown.rows.upperBound), lower = min(shown.rows.lowerBound, upper)
        let from = scale.start + Int64(shown.slots.lowerBound) * Self.slot, to = scale.start + Int64(shown.slots.upperBound) * Self.slot
        return ScrollView([.horizontal, .vertical], showsIndicators: false) {
            ZStack(alignment: .topLeading) {
                Color.clear.frame(width: scale.x(end) + 12, height: height)
                // A linha do agora fica por trás dos programas: vê-se nos intervalos entre as linhas.
                Rectangle().fill(PadTheme.live).frame(width: 2, height: CGFloat(upper - lower) * GuideScale.row)
                    .offset(x: scale.x(now) - 1, y: GuideScale.head + CGFloat(lower) * GuideScale.row)
                ForEach((lower..<upper).map { Line(index: $0, channel: channels[$0]) }) { line in
                    PadGuideRow(channel: line.channel, scale: scale, from: from, to: to, now: now,
                                picked: picked?.channel.uid == line.channel.uid ? picked?.entry.startMs : nil,
                                playing: model.current?.key == line.channel.key,
                                onPick: { pick(line.channel, $0, group) }, onWatch: { watch(line.channel, group) }, onHold: { epgFor = line.channel })
                        .equatable()
                        .offset(y: GuideScale.head + CGFloat(line.index) * GuideScale.row)
                }
                hours(scale, from: from, to: to, now: now)
            }
            .background(DirectionLock())
        }
        .defaultScrollAnchor(.topLeading)
        .scrollPosition($position)
        .onScrollGeometryChange(for: Window.self) { g in
            let r = g.visibleRect
            // Antes de haver tamanho pode vir sem números.
            guard r.minX.isFinite, r.minY.isFinite, r.maxX.isFinite, r.maxY.isFinite else { return Window(rows: 0..<1, slots: 0..<1, first: 0) }
            let half = 30 * GuideScale.minute
            let first = max(0, Int((r.minX / half).rounded(.down)))
            // As horas montam-se de duas em duas: ao deslizar para o lado as linhas refazem-se menos vezes.
            let left = max(0, (first / 4) * 4 - 4), right = ((Int((r.maxX / half).rounded(.up)) / 4) + 2) * 4
            let top = max(0, Int((r.minY / GuideScale.row).rounded(.down)) - 2)
            return Window(rows: top..<max(top + 1, Int((r.maxY / GuideScale.row).rounded(.up)) + 2), slots: left..<max(left + 1, right), first: first)
        } action: { _, new in
            window = new
        }
        .onScrollGeometryChange(for: CGPoint.self) { $0.contentOffset } action: { _, new in place.offset = new }
        .onAppear { position.scrollTo(point: CGPoint(x: left(of: nowMs()), y: 0)) }
    }

    /// As horas, presas em cima (e o dia, preso no canto).
    private func hours(_ scale: GuideScale, from: Int64, to: Int64, now: Int64) -> some View {
        ZStack(alignment: .topLeading) {
            Rectangle().fill(Theme.background)
                .frame(width: scale.x(to) - scale.x(from) + scale.column, height: GuideScale.head)
                .offset(x: scale.x(from) - scale.column)
            ForEach(Array(stride(from: from, to: to, by: Int(Self.slot))), id: \.self) { t in
                Text(hhmm(Date(timeIntervalSince1970: Double(t) / 1000))).font(.goat(size: 14, weight: .semibold)).foregroundStyle(Theme.textDim)
                    .fixedSize()
                    .frame(height: GuideScale.head)
                    .offset(x: scale.x(t) + 4)
            }
            Circle().fill(PadTheme.live).frame(width: 9, height: 9).offset(x: scale.x(now) - 4.5, y: GuideScale.head - 8)
            Rectangle().fill(Theme.background).frame(width: scale.column, height: GuideScale.head)
                .visualEffect { content, proxy in content.offset(x: max(0, -proxy.frame(in: .scrollView).minX)) }
        }
        .visualEffect { content, proxy in content.offset(y: max(0, -proxy.frame(in: .scrollView).minY)) }
    }
}

/// Onde fica cada hora na grelha do guia.
struct GuideScale: Equatable, Sendable {
    static let row: CGFloat = 62
    static let head: CGFloat = 34
    /// A largura de um minuto (meia hora dá para um nome curto).
    static let minute: CGFloat = 5.2
    let start: Int64
    /// A largura da coluna dos canais.
    let column: CGFloat

    func x(_ time: Int64) -> CGFloat { column + CGFloat(time - start) / 60_000 * Self.minute }
}

/// Um canal no guia. Só se refaz quando muda alguma coisa dele: ao deslizar, a grelha refaz-se muitas vezes.
private struct PadGuideRow: View, Equatable {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let scale: GuideScale
    let from: Int64
    let to: Int64
    let now: Int64
    /// O programa aberto em baixo, se for deste canal (quando começa).
    let picked: Int64?
    let playing: Bool
    let onPick: (EpgEntry) -> Void
    let onWatch: () -> Void
    let onHold: () -> Void

    nonisolated static func == (a: PadGuideRow, b: PadGuideRow) -> Bool {
        a.channel == b.channel && a.scale == b.scale && a.from == b.from && a.to == b.to && a.now == b.now && a.picked == b.picked && a.playing == b.playing
    }

    var body: some View {
        let entries = model.programmes(for: channel).filter { $0.endMs > from && $0.startMs < to }
        ZStack(alignment: .topLeading) {
            Color.clear.frame(width: 1, height: GuideScale.row)
            ForEach(entries, id: \.startMs) { e in
                cell(e).offset(x: scale.x(e.startMs), y: 3)
            }
            if entries.isEmpty {
                sticky(Text(model.strings.r("no_guide")).font(.goat(size: 14)).foregroundStyle(Theme.textFaint), width: scale.x(to) - scale.x(from))
                    .frame(width: scale.x(to) - scale.x(from), height: GuideScale.row - 6, alignment: .leading)
                    .background(Theme.hex(0x101114), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                    .contentShape(Rectangle())
                    .onTapGesture { if from <= now, now < to { onWatch() } }
                    .offset(x: scale.x(from), y: 3)
            }
            label
        }
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }

    private func cell(_ e: EpgEntry) -> some View {
        let width = max(4, CGFloat(e.endMs - e.startMs) / 60_000 * GuideScale.minute - 5)
        let on = picked == e.startMs
        let past = e.endMs <= now
        let coming = e.startMs > now
        let marked = e.endMs > now && model.recordMark(channel, e) != .unmarked
        let reminded = coming && model.hasReminder(channel, e)
        let text = on ? Color.black : (past ? Theme.textFaint : Theme.text)
        return ZStack(alignment: .leading) {
            if width > 34 {
                sticky(VStack(alignment: .leading, spacing: 1) {
                    Text(e.title).font(.goat(size: 15, weight: .semibold)).foregroundStyle(text).lineLimit(1)
                    HStack(spacing: 5) {
                        Text(hhmm(e.start)).font(.goat(size: 12)).foregroundStyle(on ? Color.black.opacity(0.6) : Theme.textFaint)
                        if marked { Circle().fill(Color.red).frame(width: 7, height: 7) }
                        if reminded { Image(systemName: "bell.fill").font(.system(size: 9)).foregroundStyle(on ? Color.black : Theme.sky) }
                        if past, model.canCatchup(channel, e) {
                            Image(systemName: "gobackward").font(.system(size: 9, weight: .semibold)).foregroundStyle(on ? Color.black : Theme.textFaint)
                        }
                    }
                }, width: width)
            }
        }
        .frame(width: width, height: GuideScale.row - 6, alignment: .leading)
        .background(on ? Theme.hex(0xF2F2F3) : Theme.hex(past ? 0x121316 : 0x1C1D21), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
        .contentShape(Rectangle())
        .onTapGesture { onPick(e) }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(channel.name), \(e.title), \(hhmm(e.start))")
        .accessibilityAddTraits(.isButton)
    }

    /// O texto de um programa comprido acompanha o que se vê dele: quando o princípio já saiu do ecrã, encosta-se à coluna
    /// dos canais.
    private func sticky(_ text: some View, width: CGFloat) -> some View {
        let column = scale.column
        return text
            .padding(.horizontal, width > 60 ? 13 : 7)
            .visualEffect { content, proxy in
                content.offset(x: min(max(0, column + 4 - proxy.frame(in: .scrollView).minX), max(0, width - 120)))
            }
    }

    /// O canal, preso à esquerda. Tocar abre-o; manter mostra o guia dele.
    private var label: some View {
        let wide = scale.column > 180
        return HStack(spacing: wide ? 12 : 9) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: wide ? CGSize(width: 58, height: 40) : CGSize(width: 46, height: 32))
            }
            Text(channel.name).font(.goat(size: wide ? 15 : 13, weight: .semibold)).lineLimit(2).multilineTextAlignment(.leading)
                .foregroundStyle(playing ? Theme.sky : Theme.text)
            Spacer(minLength: 0)
            if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: 10)).foregroundStyle(Theme.textFaint) }
        }
        .padding(.leading, wide ? 14 : 10).padding(.trailing, 8)
        .frame(width: scale.column - 8, height: GuideScale.row - 6)
        .background(playing ? PadTheme.raised : .clear, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
        .padding(.leading, 2).padding(.trailing, 6).padding(.vertical, 3)
        .background(Theme.background)
        .contentShape(Rectangle())
        .onTapGesture(perform: onWatch)
        .onLongPressGesture(perform: onHold)
        .visualEffect { content, proxy in content.offset(x: max(0, -proxy.frame(in: .scrollView).minX)) }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(channel.name)
        .accessibilityAddTraits(.isButton)
    }
}

/// O programa tocado, em baixo: o que é, e ver, gravar ou lembrar.
private struct PadProgramme: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let entry: EpgEntry
    let now: Int64
    let onWatch: () -> Void
    let onCatchup: () -> Void
    let onClose: () -> Void

    var body: some View {
        let s = model.strings
        let on = entry.isOn(at: now), coming = entry.startMs > now
        var line = "\(hhmm(entry.start)) – \(hhmm(entry.end))"
        if on { line += " · " + s.r("minutes_left", "\(max(0, (entry.endMs - now + 59_999) / 60_000))") }
        if !Calendar.current.isDateInToday(entry.start) { line = phoneDayLabel(s, entry.startMs) + " " + line }
        if let info = entry.info?.line { line += " · " + info }
        return HStack(spacing: 18) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 84, height: 58))
            }
            VStack(alignment: .leading, spacing: 5) {
                Text(entry.title).font(.goat(size: 22, weight: .heavy)).lineLimit(1).minimumScaleFactor(0.75)
                Text(line).font(.goat(size: 14)).foregroundStyle(Theme.textDim).lineLimit(1)
                if let text = entry.info?.summary {
                    Text(text).font(.goat(size: 14)).foregroundStyle(Theme.textFaint).lineLimit(2)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if on {
                PadButton(symbol: "play.fill", title: s.r("watch"), filled: true, action: onWatch)
            } else if coming {
                let reminded = model.hasReminder(channel, entry)
                PadButton(symbol: reminded ? "bell.fill" : "bell", title: s.r("set_reminder"), filled: true, tint: nil) { model.toggleReminder(channel, entry) }
            } else if model.canCatchup(channel, entry) {
                PadButton(symbol: "gobackward", title: s.r("watch_again"), filled: true, action: onCatchup)
            }
            if entry.endMs > now { record }
            Button(action: onClose) {
                Image(systemName: "xmark").font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.textDim)
                    .frame(width: 40, height: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(s.r("close"))
        }
        .padding(.leading, 24).padding(.trailing, 14)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .contentShape(Rectangle())
    }

    /// Por marcar, grava este programa; já marcado, abre as escolhas (a série toda, ou desmarcar).
    @ViewBuilder private var record: some View {
        let s = model.strings
        let mark = model.recordMark(channel, entry)
        if mark == .unmarked {
            PadButton(symbol: "record.circle", title: s.r("record")) { model.recordProgramme(channel, entry) }
        } else {
            Menu {
                if mark == .one {
                    Button(s.r("record_series")) { model.recordSeries(channel, entry) }
                    Button(s.r("cancel_recording"), role: .destructive) { model.cancelRecordMark(channel, entry) }
                } else {
                    Button(s.r("cancel_series"), role: .destructive) { model.cancelRecordMark(channel, entry) }
                }
            } label: {
                PadButtonLabel(symbol: "record.circle.fill", title: s.r(mark == .series ? "record_series" : "record"), tint: .red)
            }
            .buttonStyle(.plain)
        }
    }
}

/// Um dedo que desliza para baixo não foge para o lado: a grelha anda numa direção de cada vez.
private struct DirectionLock: UIViewRepresentable {
    final class Finder: UIView {
        override func didMoveToWindow() {
            super.didMoveToWindow()
            var view = superview
            while let v = view {
                if let scroll = v as? UIScrollView {
                    scroll.isDirectionalLockEnabled = true
                    return
                }
                view = v.superview
            }
        }
    }

    func makeUIView(context: Context) -> UIView {
        let view = Finder()
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ uiView: UIView, context: Context) {}
}
