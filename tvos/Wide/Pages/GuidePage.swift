import GoatCore
import SwiftUI

/*
 * O guia: os canais à esquerda, as horas por cima e, por cima delas, uma linha das próximas 24 horas com a parte que se vê mais
 * clara (arrasta-se, e a grelha vai atrás). O rato parado num programa, ou um toque, abre um balão com o que é e o que se pode
 * fazer.
 *
 * A grelha tem o tamanho todo (os dias do guia por todos os canais do grupo), mas só se montam as linhas e as horas à vista: há
 * listas com dezenas de milhares de canais. Os nomes e as horas não estão dentro dela: andam com ela.
 */

/// Onde fica cada hora na grelha.
struct GuideScale: Equatable {
    static let row: CGFloat = 58
    static let cell: CGFloat = 52
    static let head: CGFloat = 34
    static let slot: Int64 = 1_800_000
    /// A largura de um minuto.
    static let minute: CGFloat = 5.7
    let start: Int64

    func x(_ time: Int64) -> CGFloat { CGFloat(time - start) / 60_000 * Self.minute }
    func time(_ x: CGFloat) -> Int64 { start + Int64(x / Self.minute * 60_000) }
}

/// O que está aberto no guia, e onde ele vai.
@MainActor @Observable
final class GuideState {
    struct Open: Equatable {
        let channel: Channel
        let entry: EpgEntry
        /// Na grelha.
        let frame: CGRect
        /// Com um clique: fica até outro.
        var pinned: Bool
    }

    /// O grupo escolhido; nil: o do canal a dar.
    var group: String?
    fileprivate(set) var open: Open?
    fileprivate(set) var offset = CGPoint.zero
    fileprivate(set) var size = CGSize.zero
    @ObservationIgnored fileprivate let scroll = GuideScroll()
    @ObservationIgnored private var task: Task<Void, Never>?

    fileprivate func over(_ next: Open) {
        guard open?.pinned != true else { return }
        after(.milliseconds(450)) { $0.open = next }
    }

    /// O rato saiu do programa (ou do balão): dá-se tempo de ir de um para o outro.
    fileprivate func left() {
        guard open?.pinned != true else { return }
        after(.milliseconds(260)) { $0.open = nil }
    }

    fileprivate func stay() { task?.cancel() }

    fileprivate func pin(_ next: Open) {
        task?.cancel()
        open = next
    }

    func close() {
        task?.cancel()
        open = nil
    }

    private func after(_ wait: Duration, _ action: @escaping @MainActor (GuideState) -> Void) {
        task?.cancel()
        task = Task { [weak self] in
            try? await Task.sleep(for: wait)
            if let self, !Task.isCancelled { action(self) }
        }
    }

    fileprivate func moved(_ to: CGPoint) {
        guard to != offset else { return }
        offset = to
        if open != nil { close() }
    }

    fileprivate func sized(_ to: CGSize) { if to != size { size = to } }
}

struct GuidePage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    @Environment(\.layoutDirection) private var direction
    let state: GuideState
    let width: CGFloat
    /// O espaço em baixo para o mini-leitor não tapar os últimos canais.
    let room: CGFloat
    @Binding var epgFor: Channel?
    let onGroup: (ChannelGroup) -> Void
    /// O guia não anda com o relógio enquanto se está nele: só a parte que já passou.
    @State private var opened = nowMs()
    @State private var window = Window(rows: 0..<20, slots: 0..<20)

    /// As linhas e as meias horas montadas: algumas a mais do que se vê, para não aparecerem vazias ao deslizar.
    private struct Window: Equatable {
        var rows = 0..<1
        var slots = 0..<1
    }

    private struct Line: Identifiable {
        let index: Int
        let channel: Channel
        var id: Int { channel.uid }
    }

    private var scale: GuideScale {
        let from = opened - Int64(model.prefs.epgPastHours) * 3_600_000
        return GuideScale(start: from - from % GuideScale.slot)
    }

    private var end: Int64 { opened + Int64(model.prefs.epgFutureHours) * 3_600_000 }
    private var column: CGFloat { width < 760 ? 150 : 206 }

    /// O grupo aberto: o escolhido, ou o do canal a dar (que pode não estar à vista).
    static func shown(_ model: AppModel, _ group: String?) -> String {
        model.shownGroup(group)
    }

    var body: some View {
        let id = Self.shown(model, state.group), channels = model.channels(in: id)
        TimelineView(.everyMinute) { _ in
            let now = nowMs()
            VStack(alignment: .leading, spacing: 0) {
                top(id, now)
                GuideDay(state: state, scale: scale, now: now) { go($0, animated: false) }.padding(.top, 12)
                if channels.isEmpty {
                    Text(model.strings.r("no_channels_in_group")).font(.goat(size: 16)).foregroundStyle(Theme.textDim)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    // (O tempo anda para a direita em todas as línguas.)
                    VStack(spacing: 0) {
                        GuideHours(state: state, scale: scale, now: now).guideHandle(state.scroll, .horizontal).padding(.leading, column + 6)
                        HStack(spacing: 6) {
                            GuideNames(state: state, channels: channels, group: id, width: column, epgFor: $epgFor) { watch($0, id) }
                                .guideHandle(state.scroll, .vertical)
                            GeometryReader { grid(channels, id, now, tall: $0.size.height) }
                        }
                    }
                    .environment(\.layoutDirection, .leftToRight)
                }
            }
            .padding(.horizontal, 24)
        }
        .onAppear { state.scroll.move(to: CGPoint(x: left(nowMs()), y: 0)) }
        .onDisappear { state.close() }
        .onChange(of: id) {
            state.close()
            state.scroll.move(to: CGPoint(x: state.offset.x, y: 0))
        }
    }

    private func watch(_ channel: Channel, _ group: String) {
        model.play(channel, from: group)
        played()
    }

    // MARK: O grupo e os dias

    private func top(_ id: String, _ now: Int64) -> some View {
        HStack(spacing: 10) {
            GroupTitle(id: id, onPick: onGroup)
            Spacer(minLength: 12)
            GuideTabs(state: state, scale: scale, now: now, end: end, narrow: width < 760) { go($0, animated: true) }
        }
        .frame(height: 44)
    }

    /// Onde fica a grelha para se ver a hora [time]: a meia hora em que está encosta-se à esquerda.
    private func left(_ time: Int64) -> CGFloat { max(0, scale.x(time - time % GuideScale.slot)) }

    private func go(_ time: Int64, animated: Bool) {
        state.close()
        if animated {
            state.scroll.scrollTo(point: CGPoint(x: left(time), y: state.offset.y))
        } else {
            state.scroll.move(to: CGPoint(x: max(0, scale.x(time)), y: state.offset.y))
        }
    }

    // MARK: A grelha

    /// [tall]: a altura que ela tem. (Com poucos canais enche-a na mesma: o iPad punha-os ao meio, longe dos nomes.)
    private func grid(_ channels: [Channel], _ group: String, _ now: Int64, tall: CGFloat) -> some View {
        let scale = self.scale
        let upper = min(channels.count, window.rows.upperBound), lower = min(window.rows.lowerBound, upper)
        let from = scale.start + Int64(window.slots.lowerBound) * GuideScale.slot
        let to = min(end, scale.start + Int64(window.slots.upperBound) * GuideScale.slot)
        return SwiftUI.ScrollView([.horizontal, .vertical], showsIndicators: false) {
            ZStack(alignment: .topLeading) {
                // Um clique ao lado dos programas fecha o balão.
                Color.clear.frame(width: scale.x(end), height: max(tall, CGFloat(channels.count) * GuideScale.row + room + 20))
                    .contentShape(Rectangle())
                    .onTapGesture { state.close() }
                ForEach((lower..<upper).map { Line(index: $0, channel: channels[$0]) }) { line in
                    GuideLine(channel: line.channel, scale: scale, from: from, to: to, now: now, version: model.guideVersion,
                              open: state.open?.channel.uid == line.channel.uid ? state.open?.entry.startMs : nil,
                              onOver: { entry, on in if on { state.over(opening(line, entry, pinned: false)) } else { state.left() } },
                              onPick: { pick(line, $0, group) }, onWatch: { watch(line.channel, group) })
                        .equatable()
                        .offset(y: CGFloat(line.index) * GuideScale.row)
                }
            }
            .guideContent(state.scroll)
        }
        .defaultScrollAnchor(.topLeading)
        .guideScroll(state.scroll) { r in
            guard r.minX.isFinite, r.minY.isFinite, r.maxX.isFinite, r.maxY.isFinite else { return Window() }
            let half = 30 * GuideScale.minute
            // As horas montam-se de duas em duas: ao deslizar para o lado as linhas refazem-se menos vezes.
            let left = max(0, (Int((r.minX / half).rounded(.down)) / 4) * 4 - 4), right = ((Int((r.maxX / half).rounded(.up)) / 4) + 2) * 4
            let top = max(0, Int((r.minY / GuideScale.row).rounded(.down)) - 2)
            return Window(rows: top..<max(top + 1, Int((r.maxY / GuideScale.row).rounded(.up)) + 2), slots: left..<max(left + 1, right))
        } onShown: { new in
            window = new
        } onMove: { state.moved($0) }
        .onGeometryChange(for: CGSize.self) { $0.size } action: { state.sized($0) }
        .overlay(alignment: .topLeading) {
            GuideBalloon(state: state, now: now, direction: direction, onWatch: { watch($0, group) }, onAgain: { again($0, $1) })
        }
    }

    private func opening(_ line: Line, _ entry: EpgEntry, pinned: Bool) -> GuideState.Open {
        let x = scale.x(entry.startMs)
        let frame = CGRect(x: x, y: CGFloat(line.index) * GuideScale.row, width: scale.x(entry.endMs) - x, height: GuideScale.cell)
        return GuideState.Open(channel: line.channel, entry: entry, frame: frame, pinned: pinned)
    }

    /// Um clique abre o balão; outro no programa que está a dar abre o canal.
    private func pick(_ line: Line, _ entry: EpgEntry, _ group: String) {
        let next = opening(line, entry, pinned: true)
        if state.open == next {
            if entry.isOn(at: nowMs()) { watch(line.channel, group) } else { state.close() }
        } else {
            state.pin(next)
        }
    }

    /// Do princípio: um programa que o fornecedor ainda guarda.
    private func again(_ channel: Channel, _ entry: EpgEntry) {
        model.playCatchup(channel, entry)
        played()
    }
}

// MARK: Os dias

/// Agora, logo à noite, amanhã e o dia a seguir; os outros dias do guia (também os que já passaram), num menu.
private struct GuideTabs: View {
    @Environment(AppModel.self) private var model
    let state: GuideState
    let scale: GuideScale
    let now: Int64
    let end: Int64
    let narrow: Bool
    let onGo: (Int64) -> Void

    private struct Tab: Hashable {
        let name: String
        let time: Int64
    }

    /// Quando começa a noite na televisão, no dia que vem [days] depois de hoje.
    private func evening(_ days: Int) -> Int64 {
        let cal = Calendar.current, day = cal.date(byAdding: .day, value: days, to: Date()) ?? Date()
        return Int64((cal.date(bySettingHour: 20, minute: 30, second: 0, of: day) ?? day).timeIntervalSince1970 * 1000)
    }

    private func name(_ time: Int64) -> String {
        let s = model.strings, date = Date(timeIntervalSince1970: Double(time) / 1000), cal = Calendar.current
        if cal.isDateInToday(date) { return s.r("today") }
        if cal.isDateInTomorrow(date) { return s.r("tomorrow") }
        if cal.isDateInYesterday(date) { return s.r("yesterday") }
        return date.formatted(.dateTime.weekday(.wide).locale(s.locale)).capitalizedFirst
    }

    private var tabs: [Tab] {
        let s = model.strings
        var list = [Tab(name: s.r("guide_now"), time: now)]
        if evening(0) > now + 2 * GuideScale.slot { list.append(Tab(name: s.r("tonight"), time: evening(0))) }
        for day in [1, 2] where evening(day) < end { list.append(Tab(name: name(evening(day)), time: evening(day))) }
        return list
    }

    /// O que está à vista: agora; senão, a noite de hoje ou o dia da primeira hora que se vê.
    private func chosen(_ tabs: [Tab]) -> Tab? {
        let x = scale.x(now)
        if state.size.width == 0 || x >= state.offset.x - 1 && x <= state.offset.x + state.size.width { return tabs.first }
        let left = scale.time(state.offset.x) + GuideScale.slot
        guard left > now else { return nil }
        func day(_ time: Int64) -> Date { Calendar.current.startOfDay(for: Date(timeIntervalSince1970: Double(time) / 1000)) }
        return tabs.dropFirst().last { day($0.time) == day(left) && (day(left) != day(now) || left >= $0.time - 2 * GuideScale.slot) }
    }

    var body: some View {
        let tabs = self.tabs, on = chosen(tabs)
        let days = (-7...7).map { $0 == 0 ? now : evening($0) }.filter { $0 >= scale.start && $0 < end }
        HStack(spacing: 2) {
            ForEach(narrow ? Array(tabs.prefix(2)) : tabs, id: \.self) { tab in
                Button { onGo(tab.time) } label: { label(tab.name, on: tab == on) }.buttonStyle(.plain)
            }
            NamePicker(kind: .icon, title: model.strings.r("tv_guide"), items: {
                days.map { day in PopItem(id: "\(day)", title: name(day)) { onGo(day) } }
                    + [PopItem(id: "refresh", title: model.strings.r("refresh_epg"), icon: "arrow.clockwise") { model.refreshEpg() }]
            }) { ink in
                Image(systemName: "calendar.badge.clock").font(.system(size: 15, weight: .semibold)).foregroundStyle(ink ?? Theme.textDim)
                    .frame(width: Desktop.touch(42), height: Desktop.touch(34)).contentShape(Rectangle())
            }
            .accessibilityLabel(model.strings.r("tv_guide"))
        }
    }

    private func label(_ title: String, on: Bool) -> some View {
        Text(title).font(.goat(size: 15, weight: .semibold)).foregroundStyle(on ? Theme.onSolid : Theme.textDim).lineLimit(1).fixedSize()
            .padding(.horizontal, 15).frame(height: Desktop.on ? 34 : 38)
            .background { if on { RoundedRectangle(cornerRadius: TouchCorners.rest.button(34), style: .continuous).fill(Theme.solid) } }
            .contentShape(Rectangle().inset(by: Desktop.on ? 0 : -3))
    }
}

/// 24 horas numa linha: a parte clara são as que se veem na grelha. Arrasta-se; um clique noutro sítio leva-a para lá.
private struct GuideDay: View {
    let state: GuideState
    let scale: GuideScale
    let now: Int64
    let onGo: (Int64) -> Void
    /// A arrastar: onde se pegou na parte clara, e o princípio da linha (que não muda de dia por baixo do rato).
    @State private var held: Held?

    private struct Held {
        let grab: CGFloat
        let base: Int64
    }

    private static let day: Int64 = 86_400_000, height = Desktop.touch(38)

    /// O princípio da linha: agora; com a grelha noutro dia, o princípio desse dia.
    private func base(_ left: Int64, _ right: Int64) -> Int64 {
        if let held { return held.base }
        let from = now - now % GuideScale.slot
        if left >= from - GuideScale.slot, right <= from + Self.day + GuideScale.slot { return from }
        return Int64(Calendar.current.startOfDay(for: Date(timeIntervalSince1970: Double((left + right) / 2) / 1000)).timeIntervalSince1970 * 1000)
    }

    /// De três em três horas.
    private func hours(_ base: Int64) -> [Int64] {
        let cal = Calendar.current, first = cal.startOfDay(for: Date(timeIntervalSince1970: Double(base) / 1000))
        let all = stride(from: 0, through: 48, by: 3).compactMap { cal.date(byAdding: .hour, value: $0, to: first) }
        return all.map { Int64($0.timeIntervalSince1970 * 1000) }.filter { $0 > base && $0 < base + Self.day }
    }

    private func clock(_ time: Int64) -> String { hhmm(Date(timeIntervalSince1970: Double(time) / 1000)) }

    /// O que se escreve na parte clara, com a largura [width]: "01:30 – 04:00" ("3:30 – 6:05 AM") ou, não cabendo, só a primeira hora. De cinco
    /// em cinco minutos: a arrastar, os minutos não correm.
    private func seen(_ from: Int64, _ to: Int64, _ width: CGFloat) -> String {
        func date(_ time: Int64) -> Date { Date(timeIntervalSince1970: Double((time + 150_000) / 300_000 * 300)) }
        let both = (date(from)..<max(date(to), date(from).addingTimeInterval(60))).formatted(.interval.hour().minute())
        return [both, hhmm(date(from))].first { TextWidth.of($0, size: 13.5, weight: 700) + 16 < width } ?? ""
    }

    var body: some View {
        let left = scale.time(state.offset.x), right = scale.time(state.offset.x + state.size.width), base = self.base(left, right)
        GeometryReader { geo in
            let width = geo.size.width, perMs = max(0.000_000_1, width / CGFloat(Self.day))
            let from = min(width, max(0, CGFloat(left - base) * perMs)), to = min(width, max(0, CGFloat(right - base) * perMs))
            let shape = RoundedRectangle(cornerRadius: TouchCorners.rest.row, style: .continuous), light = Looks.shared.now.light
            ZStack(alignment: .leading) {
                shape.fill(Theme.ink.opacity(0.055))
                ForEach(hours(base), id: \.self) { time in
                    let at = CGFloat(time - base) * perMs
                    if at + 28 < from || at - 28 > to, at > 26, at < width - 28 {
                        Text(clock(time)).font(.goat(size: 13.5, weight: .medium)).foregroundStyle(Theme.textFaint).fixedSize().frame(width: 0).offset(x: at)
                    }
                }
                Text(seen(left, right, to - from)).font(.goat(size: 13.5, weight: .bold)).foregroundStyle(Theme.text).lineLimit(1).fixedSize()
                    .frame(width: max(0, to - from), height: Self.height)
                    .background(light ? Theme.sheet : Theme.ink.opacity(held == nil ? 0.17 : 0.24), in: shape)
                    .overlay { shape.strokeBorder(Theme.ink.opacity(light ? 0.3 : 0.42), lineWidth: 1.5) }
                    .offset(x: from)
                // Agora.
                if now >= base, now < base + Self.day {
                    Capsule().fill(PadTheme.tag).frame(width: 2.5, height: 7).offset(x: min(width - 6, max(3.5, CGFloat(now - base) * perMs)), y: Self.height / 2 - 6)
                }
            }
            .monospacedDigit()
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { drag in
                    // Pega-se na parte clara por onde se carregou; fora dela, ela vem pôr-se ao meio do rato.
                    let start = drag.startLocation.x, inside = start >= from && start <= to
                    let hold = held ?? Held(grab: inside ? start - from : (to - from) / 2, base: base)
                    held = hold
                    if inside, abs(drag.translation.width) < 1 { return }
                    onGo(hold.base + Int64((drag.location.x - hold.grab) / perMs))
                }
                .onEnded { _ in held = nil })
        }
        .frame(height: Self.height)
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityHidden(true)
    }
}

/// As horas por cima da grelha, e a de agora numa etiqueta vermelha. (Com a grelha a deslizar só se mexem: refazem-se quando entra ou sai
/// uma; o mesmo nos canais.)
private struct GuideHours: View {
    let state: GuideState
    let scale: GuideScale
    let now: Int64

    var body: some View {
        let half = 30 * GuideScale.minute, offset = state.offset.x, first = Int((offset / half).rounded(.down))
        let x = scale.x(now) - offset, tag = GuideMarks.tag
        ZStack(alignment: .topLeading) {
            Color.clear
            GuideMarks(scale: scale, first: first, count: Int(state.size.width / half) + 2, now: now).equatable().offset(x: CGFloat(first) * half - offset)
            GuideMarks.hour(now).foregroundStyle(.white).padding(.horizontal, 8).background(PadTheme.tag, in: RoundedRectangle(cornerRadius: TouchCorners.rest.tag, style: .continuous))
                .fixedSize().frame(width: tag)
                // (Encostada à ponta, a etiqueta fica inteira.)
                .offset(x: x < 0 ? x - tag / 2 : max(0, x - tag / 2))
        }
        .frame(height: GuideScale.head)
        .clipped()
        .contentShape(Rectangle())
    }
}

/// As meias horas à vista, a partir da número [first].
private struct GuideMarks: View, Equatable {
    static let tag: CGFloat = 70
    let scale: GuideScale
    let first: Int
    let count: Int
    let now: Int64

    nonisolated static func == (a: GuideMarks, b: GuideMarks) -> Bool { a.scale == b.scale && a.first == b.first && a.count == b.count && a.now == b.now }

    var body: some View {
        ZStack(alignment: .topLeading) {
            ForEach(0..<count, id: \.self) { i in
                let time = scale.start + Int64(first + i) * GuideScale.slot
                // (A etiqueta de agora tapava esta.)
                if abs(scale.x(time) + 34 - scale.x(now)) > 34 + Self.tag / 2 {
                    Self.hour(time).foregroundStyle(Theme.textDim).offset(x: CGFloat(i) * 30 * GuideScale.minute + 13)
                }
            }
        }
    }

    static func hour(_ time: Int64) -> some View {
        Text(hhmm(Date(timeIntervalSince1970: Double(time) / 1000))).font(.goat(size: 13.5, weight: .semibold)).monospacedDigit().fixedSize()
            .frame(height: 24).padding(.vertical, 5)
    }
}

/// Os canais, à esquerda. Um toque abre o canal.
private struct GuideNames: View {
    @Environment(AppModel.self) private var model
    let state: GuideState
    let channels: [Channel]
    let group: String
    let width: CGFloat
    @Binding var epgFor: Channel?
    let onWatch: (Channel) -> Void

    var body: some View {
        let offset = state.offset.y, first = min(channels.count, max(0, Int(offset / GuideScale.row) - 1))
        let last = min(channels.count, first + Int(state.size.height / GuideScale.row) + 4)
        ZStack(alignment: .topLeading) {
            Color.clear
            GuideNameRows(channels: channels, group: group, rows: first..<last, width: width, playing: model.current?.key, epgFor: $epgFor, onWatch: onWatch)
                .equatable()
                .offset(y: CGFloat(first) * GuideScale.row - offset)
        }
        .frame(width: width)
        .frame(maxHeight: .infinity, alignment: .top)
        .clipped()
        .contentShape(Rectangle())
    }
}

/// Os canais à vista.
private struct GuideNameRows: View, Equatable {
    let channels: [Channel]
    let group: String
    let rows: Range<Int>
    let width: CGFloat
    let playing: String?
    @Binding var epgFor: Channel?
    let onWatch: (Channel) -> Void

    nonisolated static func == (a: GuideNameRows, b: GuideNameRows) -> Bool {
        a.rows == b.rows && a.width == b.width && a.playing == b.playing && a.group == b.group && a.channels[a.rows] == b.channels[b.rows]
    }

    var body: some View {
        ZStack(alignment: .topLeading) {
            ForEach(rows, id: \.self) { i in
                GuideName(channel: channels[i], width: width, on: channels[i].key == playing, epgFor: $epgFor) { onWatch(channels[i]) }
                    .offset(y: CGFloat(i - rows.lowerBound) * GuideScale.row)
            }
        }
    }
}

private struct GuideName: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let channel: Channel
    let width: CGFloat
    let on: Bool
    @Binding var epgFor: Channel?
    let action: () -> Void
    @State private var over = false
    @State private var spot = RowSpot()

    var body: some View {
        Button { rows.tap(action) } label: {
            face(Theme.text, faint: Theme.textFaint, ring: true)
                .background(Theme.ink.opacity(on ? 0.12 : (over ? 0.06 : 0)), in: RoundedRectangle(cornerRadius: TouchCorners.rest.row, style: .continuous))
                .rowSpot(spot, round: TouchCorners.rest.row)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { over = $0 }
        .channelMenu(channel, model.groupFor(channel), from: spot, epgFor: $epgFor) { face($0, faint: $0.opacity(0.5), ring: false) }
        .accessibilityLabel(channel.name)
    }

    /// O que está escrito, e que fica no cimo do menu do canal.
    private func face(_ ink: Color, faint: Color, ring: Bool) -> some View {
        let wide = width > 180
        return HStack(spacing: wide ? 11 : 8) {
            if model.prefs.showNumbers, wide {
                Text(verbatim: "\(channel.num)").font(.goat(size: 13)).monospacedDigit().foregroundStyle(faint).lineLimit(1).minimumScaleFactor(0.7)
                    .frame(width: 26, alignment: .trailing)
            }
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 42, height: 30)).holdRing(ring ? spot : RowSpot(), round: 8, color: Theme.text)
            }
            Text(channel.name).font(.goat(size: wide ? 15 : 13.5, weight: .semibold)).foregroundStyle(ink).multilineTextAlignment(.leading).lineLimit(2)
            Spacer(minLength: 0)
            if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: 10)).foregroundStyle(faint) }
        }
        .padding(.leading, wide ? 4 : 8).padding(.trailing, 8)
        .frame(width: width, height: GuideScale.cell)
    }
}

/// Os programas de um canal. Só se refaz quando muda alguma coisa deles: ao deslizar, a grelha refaz-se muitas vezes.
private struct GuideLine: View, Equatable {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let scale: GuideScale
    let from: Int64
    let to: Int64
    let now: Int64
    /// O guia chegou, ou mudou.
    let version: Int
    /// O programa do balão, se for deste canal (quando começa).
    let open: Int64?
    let onOver: (EpgEntry, Bool) -> Void
    let onPick: (EpgEntry) -> Void
    let onWatch: () -> Void

    nonisolated static func == (a: GuideLine, b: GuideLine) -> Bool {
        a.channel == b.channel && a.scale == b.scale && a.from == b.from && a.to == b.to && a.now == b.now && a.version == b.version && a.open == b.open
    }

    var body: some View {
        let entries = model.schedule(channel).filter { $0.endMs > from && $0.startMs < to }
        ZStack(alignment: .topLeading) {
            Color.clear.frame(width: 1, height: GuideScale.row)
            ForEach(entries, id: \.startMs) { e in cell(e).offset(x: scale.x(e.startMs)) }
            if entries.isEmpty {
                let width = scale.x(to) - scale.x(from)
                sticky(Text(model.strings.r("no_guide")).font(.goat(size: 14)).foregroundStyle(Theme.textFaint), width: width)
                    .frame(width: width, height: GuideScale.cell, alignment: .leading)
                    .background(Theme.ink.opacity(0.03), in: RoundedRectangle(cornerRadius: TouchCorners.rest.cell, style: .continuous))
                    .contentShape(Rectangle())
                    .onTapGesture(perform: onWatch)
                    .offset(x: scale.x(from))
            }
        }
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }

    private func cell(_ e: EpgEntry) -> some View {
        let width = max(4, scale.x(e.endMs) - scale.x(e.startMs) - 6), on = open == e.startMs, past = e.endMs <= now
        let shape = RoundedRectangle(cornerRadius: TouchCorners.rest.cell, style: .continuous)
        return ZStack(alignment: .leading) {
            shape.fill(on ? Theme.solid : Theme.ink.opacity(past ? 0.03 : 0.07))
            // O que já passou do programa que está a dar.
            if !on, !past, e.startMs < now { Rectangle().fill(Theme.ink.opacity(0.1)).frame(width: scale.x(now) - scale.x(e.startMs)) }
            if width > 34 {
                if !past, e.startMs < now {
                    // Encostado ao que se vê do programa, o nome pode passar do fim dele: aí apaga-se aos poucos. (Os outros não precisam: acabam em reticências.)
                    sticky(text(e, on: on, past: past), width: width).frame(width: width, alignment: .leading).mask {
                        HStack(spacing: 0) {
                            Color.black
                            LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 14)
                        }
                    }
                } else {
                    sticky(text(e, on: on, past: past), width: width)
                }
            }
        }
        .frame(width: width, height: GuideScale.cell, alignment: .leading)
        .clipShape(shape)
        .contentShape(Rectangle())
        .onHover { onOver(e, $0) }
        .onTapGesture { onPick(e) }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(channel.name), \(e.title), \(hhmm(e.start))")
        .accessibilityAddTraits(.isButton)
    }

    private func text(_ e: EpgEntry, on: Bool, past: Bool) -> some View {
        let ink = on ? Theme.onSolid : (past ? Theme.textFaint : Theme.text), dim = on ? Theme.onSolid.opacity(0.62) : Theme.textFaint
        let marked = e.endMs > now && model.recordMark(channel, e) != .unmarked
        return VStack(alignment: .leading, spacing: 1) {
            Text(e.title).font(.goat(size: 14.5, weight: .semibold)).foregroundStyle(ink)
            HStack(spacing: 5) {
                Text(hhmm(e.start)).font(.goat(size: 12.5)).monospacedDigit().foregroundStyle(dim)
                if marked { Circle().fill(Color.red).frame(width: 7, height: 7) }
                if e.startMs > now, model.hasReminder(channel, e) { Image(systemName: "bell.fill").font(.system(size: 9)).foregroundStyle(on ? Theme.onSolid : Theme.sky) }
                if past, model.canCatchup(channel, e) { Image(systemName: "gobackward").font(.system(size: 9, weight: .semibold)).foregroundStyle(dim) }
            }
        }
        .lineLimit(1)
    }

    /// O texto de um programa comprido acompanha o que se vê dele: quando o princípio já saiu do ecrã, encosta-se à esquerda.
    private func sticky(_ text: some View, width: CGFloat) -> some View {
        text.padding(.horizontal, width > 60 ? 13 : 7)
            .visualEffect { content, proxy in content.offset(x: min(max(0, -proxy.frame(in: .scrollView).minX), max(0, width - 120))) }
    }
}

// MARK: O balão

/// O programa em que o rato parou, ou em que se carregou: o que é, e ver, voltar ao princípio, lembrar ou gravar.
private struct GuideBalloon: View {
    @Environment(AppModel.self) private var model
    let state: GuideState
    let now: Int64
    /// A da app: o que está escrito no balão (o sítio dele conta-se da esquerda, como a grelha).
    let direction: LayoutDirection
    let onWatch: (Channel) -> Void
    let onAgain: (Channel, EpgEntry) -> Void
    @State private var height: CGFloat = 230

    private static let width: CGFloat = 362

    var body: some View {
        if let open = state.open {
            let place = open.frame.offsetBy(dx: -state.offset.x, dy: -state.offset.y)
            // Por baixo do programa; sem espaço, por cima dele.
            let below = place.maxY + 10 + height <= state.size.height, y = below ? place.maxY + 10 : max(-60, place.minY - height - 10)
            let x = min(max(0, state.size.width - Self.width), max(place.minX, 0) + 24)
            card(open)
                .environment(\.layoutDirection, direction)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
                .onHover { if $0 { state.stay() } else { state.left() } }
                .offset(x: x, y: y)
                .id("\(open.channel.key)|\(open.entry.startMs)")
        }
    }

    private func times(_ e: EpgEntry, _ s: Strings) -> String {
        var text = "\(hhmm(e.start)) – \(hhmm(e.end))"
        if !Calendar.current.isDateInToday(e.start) { text = phoneDayLabel(s, e.startMs) + " " + text }
        if e.isOn(at: now) { text += " · " + ProgrammeText.minutes(e, s) }
        if let info = e.info?.line { text += " · " + info }
        return text
    }

    private func card(_ open: GuideState.Open) -> some View {
        let s = model.strings, e = open.entry, channel = open.channel, shape = RoundedRectangle(cornerRadius: TouchCorners.rest.card, style: .continuous)
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 13) {
                if model.prefs.showLogos {
                    ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 44, height: 28), plate: LogoPlate(56, 40, TouchCorners.rest.plate(40)))
                        .frame(width: 56, height: 40)
                        .background(Theme.plate, in: RoundedRectangle(cornerRadius: TouchCorners.rest.plate(40), style: .continuous))
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(channel.name).font(.goat(size: 15.5, weight: .bold))
                    Text(times(e, s)).font(.goat(size: 13.5)).monospacedDigit().foregroundStyle(Theme.textDim)
                }
                .lineLimit(1)
            }
            Text(e.title).font(.goat(size: 17, weight: .bold)).lineLimit(2).padding(.top, 13)
            if let text = e.info?.text { Text(text).font(.goat(size: 14)).foregroundStyle(Theme.textDim).lineSpacing(2).lineLimit(4).padding(.top, 6) }
            buttons(channel, e, s).padding(.top, 15)
        }
        .padding(18)
        .frame(width: Self.width, alignment: .leading)
        .background(Theme.balloon)
        .clipShape(shape)
        .overlay { shape.strokeBorder(Theme.ink.opacity(0.1), lineWidth: 1).allowsHitTesting(false) }
        .shadow(color: .black.opacity(Looks.shared.now.light ? 0.22 : 0.55), radius: 26, y: 12)
        .contentShape(Rectangle())
        .onTapGesture {}
    }

    private func buttons(_ channel: Channel, _ e: EpgEntry, _ s: Strings) -> some View {
        let on = e.isOn(at: now), coming = e.startMs > now, again = !coming && model.canCatchup(channel, e)
        return HStack(spacing: 8) {
            if on { WideButton(symbol: "play.fill", title: s.r("watch"), main: true, height: Desktop.touch(40)) { onWatch(channel) } }
            if again { WideButton(symbol: "gobackward", title: s.r(on ? "start_over" : "watch_again"), main: !on, height: Desktop.touch(40)) { onAgain(channel, e) } }
            if coming {
                let reminded = model.hasReminder(channel, e)
                WideButton(symbol: reminded ? "bell.slash.fill" : "bell", title: s.r(reminded ? "remove_reminder" : "set_reminder"), main: true, height: Desktop.touch(40)) { model.toggleReminder(channel, e) }
            }
            if e.endMs > now { record(channel, e, s, small: on && again) }
        }
    }

    /// Por marcar, grava este programa; já marcado, abre as escolhas (a série toda, ou desmarcar).
    @ViewBuilder private func record(_ channel: Channel, _ e: EpgEntry, _ s: Strings, small: Bool) -> some View {
        let mark = model.recordMark(channel, e)
        if mark == .unmarked {
            if small {
                IconButton(symbol: "record.circle", title: s.r("record"), size: Desktop.touch(40)) { model.recordProgramme(channel, e) }
            } else {
                WideButton(symbol: "record.circle", title: s.r("record"), height: Desktop.touch(40)) { model.recordProgramme(channel, e) }
            }
        } else {
            let title = s.r(mark == .series ? "record_series" : "record")
            NamePicker(kind: small ? .icon : .button, title: title, items: { ChannelRows.programme(channel, e, model).items }) { ink in
                if let ink {
                    HStack(spacing: 8) {
                        Image(systemName: "record.circle.fill")
                        if !small { Text(title).lineLimit(1) }
                    }
                    .font(.goat(size: 15, weight: .semibold)).foregroundStyle(ink).frame(maxWidth: .infinity)
                } else if small {
                    IconButtonLabel(symbol: "record.circle.fill", tint: .red, size: Desktop.touch(40))
                } else {
                    WideButtonLabel(symbol: "record.circle.fill", title: title, tint: .red, height: Desktop.touch(40))
                }
            }
            .fixedSize()
        }
    }
}

