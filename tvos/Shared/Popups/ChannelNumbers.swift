import GoatCore
import SwiftUI

/// Os números do canal a dar, no canto da imagem: uma linha pequena que se abre num cartão, com o gráfico do último minuto, o que se está a ver e a ouvir, e o
/// teste do canal. Fechado, volta a ser a linha, que fica mais um bocado. (Tudo o que se mexe: ver CornerCard.)
@MainActor @Observable
final class ChannelNumbers {
    let clock = PopClock()
    /// O cartão está aberto; fechado, a linha pequena ainda fica. Escrito no ecrã, também enquanto se apaga.
    private(set) var open = false
    private(set) var lingers = false
    private(set) var alive = false
    /// Todos os números, e não só os principais; e o teste do canal, em vez deles.
    var whole = false
    var testing = false
    /// Quanto o cartão está deslizado, em terços do que se vê (com o comando, que não tem mais nada com que o deslizar).
    fileprivate(set) var slid = 0
    @ObservationIgnored fileprivate var most = 0
    @ObservationIgnored let choice = PopChoice()
    @ObservationIgnored let card = CornerCard(small: NumbersSize.line, round: NumbersSize.round)
    @ObservationIgnored private var size = CGSize(width: NumbersSize.card, height: NumbersSize.card)

    init() {
        clock.tick = { [weak self] now in
            guard let self else { return false }
            if self.alive, self.card.closed(now) { self.alive = false }
            return !self.card.rests(now)
        }
    }

    func show(whole: Bool = false, test: Bool = false) {
        (self.whole, testing, lingers, slid, open, alive) = (whole, test, false, 0, true, true)
        card.open(size, now: clock.start())
    }

    /// Volta a ser a linha pequena.
    func close() {
        guard open else { return }
        (open, lingers) = (false, true)
        card.shrink(clock.start())
    }

    func leave() { if lingers { lingers = false } }

    /// [on]: há alguma coisa para mostrar, o cartão ou a linha.
    func appear(_ on: Bool, still: Bool) {
        card.still = still
        if on {
            alive = true
            card.show(clock.start())
        } else if alive {
            card.hide(clock.start())
        }
    }

    fileprivate func fit(_ now: CGSize) {
        guard now != size else { return }
        size = now
        if open { card.fit(now, now: clock.start()) }
    }

    /// Uma tecla, com o cartão aberto: entre os botões; não havendo nenhum para esse lado, ↑ ↓ deslizam o cartão.
    func key(_ key: PopKey) {
        switch key {
        case .left: _ = choice.move(-1, 0)
        case .right: _ = choice.move(1, 0)
        case .up: if !choice.move(0, -1) { slid = max(0, slid - 1) }
        case .down: if !choice.move(0, 1) { slid = min(most, slid + 1) }
        case .enter: choice.pick()
        case .back: close()
        }
    }
}

/// As medidas: as do desenho do telemóvel e, na TV, a dobrar.
enum NumbersSize {
    #if os(tvOS)
    static let unit: CGFloat = 2
    #else
    static let unit: CGFloat = 1
    #endif
    static let line = CGSize(width: 222 * unit, height: 42 * unit)
    static let card: CGFloat = 322.5 * unit
    static let round: CGFloat = 30 * unit
    static let margin: CGFloat = 20 * unit
    static let blue = Color(red: 0x5F / 255, green: 0xB4 / 255, blue: 0xFA / 255)
}

/// Por cima da imagem do canal, no canto dela. [stays]: a linha pequena está sempre à vista (Ligação → Gráfico no vídeo).
struct NumbersLayer: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    let numbers: ChannelNumbers
    let player: PlayerEngine
    var stays = false
    /// A que distância do cimo: num telemóvel, por baixo dos botões que lá estão.
    var top = NumbersSize.margin
    @State private var stats = StreamStatsMonitor()

    var body: some View {
        let wanted = numbers.open || numbers.lingers || stays
        GeometryReader { geo in
            ZStack(alignment: .topTrailing) {
                Color.clear.allowsHitTesting(false).accessibilityHidden(true)
                if numbers.alive {
                    #if !os(tvOS)
                    // Um toque fora volta a pô-lo pequeno.
                    if numbers.open { Color.clear.contentShape(Rectangle()).onTapGesture { numbers.close() }.accessibilityHidden(true) }
                    #endif
                    NumbersForm(numbers: numbers, line: NumbersLine(numbers: numbers, rate: stats.value("stats_frame_rate")),
                                card: NumbersCard(numbers: numbers, player: player, stats: stats, most: geo.size.height - top - NumbersSize.margin))
                        .padding(NumbersSize.margin).padding(.top, top - NumbersSize.margin)
                    #if os(tvOS)
                    if numbers.open { PopRemote(id: "numbers:\(numbers.choice.chosen)", spoken: model.strings.r("stream_info"), key: numbers.key) }
                    #endif
                }
            }
        }
        .onChange(of: wanted, initial: true) { _, wanted in numbers.appear(wanted, still: still) }
        // Fechado o cartão, a linha pequena fica uns segundos.
        .task(id: numbers.lingers) {
            guard numbers.lingers else { return }
            try? await Task.sleep(for: .seconds(6))
            if !Task.isCancelled { numbers.leave() }
        }
        .task(id: "\(numbers.alive)|\(model.current?.key ?? "")") {
            stats.reset()
            while numbers.alive, !Task.isCancelled {
                stats.update(model)
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }
}

private extension StreamStatsMonitor {
    static let nothing = "—"

    /// O que se sabe de [key]; nil se ainda nada.
    func value(_ key: String) -> String? { rows.first { $0.key == key }.flatMap { $0.value.isEmpty || $0.value == Self.nothing ? nil : $0.value } }
}

/// A forma preta, que cresce do canto, e o que está escrito nela. (Só isto se refaz em cada frame: a linha e o cartão são os mesmos.)
private struct NumbersForm<Line: View, Card: View>: View {
    let numbers: ChannelNumbers
    let line: Line
    let card: Card

    var body: some View {
        let f = numbers.card.frame(numbers.clock.now), shape = RoundedRectangle(cornerRadius: max(0, f.round), style: .continuous)
        ZStack(alignment: .topTrailing) {
            shape.fill(Color.black)
                .overlay { shape.strokeBorder(Color.white.opacity(0.11), lineWidth: 1) }
                .shadow(color: .black.opacity(0.42), radius: 20, y: 9)
                .frame(width: max(1, f.width), height: max(1, f.height))
                .opacity(f.seen)
                .accessibilityHidden(true)
            ZStack(alignment: .topTrailing) {
                line.opacity(f.line).allowsHitTesting(!numbers.open).accessibilityHidden(numbers.open)
                card.opacity(f.card).allowsHitTesting(numbers.open).accessibilityHidden(!numbers.open)
            }
            .frame(width: max(1, f.width), height: max(1, f.height), alignment: .topTrailing)
            .clipShape(shape)
        }
        .foregroundStyle(.white)
    }
}

/// A linha pequena: a velocidade dos últimos segundos, a de agora, e quantas imagens por segundo.
private struct NumbersLine: View {
    @Environment(AppModel.self) private var model
    let numbers: ChannelNumbers
    let rate: String?

    var body: some View {
        let u = NumbersSize.unit, s = model.strings
        let words = HStack(spacing: 10 * u) {
            NumbersBars(history: model.net.state.history).frame(width: 52 * u, height: 21 * u)
            // (Nalgumas línguas a unidade é comprida: as letras encolhem até caber.)
            Text(s.r("net_mbit", NumbersText.speed(model.net.state))).font(.goat(size: 13.1 * u, weight: .semibold).monospacedDigit()).lineLimit(1).minimumScaleFactor(0.7)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let rate { Text(verbatim: rate).font(.goat(size: 12 * u).monospacedDigit()).foregroundStyle(Color.white.opacity(0.6)).lineLimit(1).fixedSize() }
        }
        .padding(.leading, 15 * u).padding(.trailing, 16 * u)
        .frame(width: NumbersSize.line.width, height: NumbersSize.line.height)
        .contentShape(Rectangle())
        #if os(tvOS)
        words.accessibilityElement(children: .combine)
        #else
        Button { numbers.show() } label: { words }.buttonStyle(.plain).accessibilityLabel(s.r("stream_info"))
        #endif
    }
}

private enum NumbersText {
    static func speed(_ net: NetState) -> String { net.history.last.map { String(format: "%.1f", $0) } ?? "—" }
}

/// Uma barra por segundo. De um para o outro mexem-se depressa e param: isto pode ficar à vista o tempo todo, e não deve gastar nada.
private struct NumbersBars: View {
    let history: [Double]
    private static let count = 12

    var body: some View {
        let last = Array(history.suffix(Self.count)), all = Array(repeating: 0, count: Self.count - last.count) + last, top = max(1, (all.max() ?? 0) * 1.1)
        GeometryReader { geo in
            let step = geo.size.width / CGFloat(Self.count)
            HStack(alignment: .bottom, spacing: step * 0.4) {
                ForEach(0..<Self.count, id: \.self) { i in
                    Capsule().fill(NumbersSize.blue).frame(width: step * 0.6, height: geo.size.height * (0.10 + 0.90 * CGFloat(min(1, all[i] / top))))
                }
            }
            .frame(maxHeight: .infinity, alignment: .bottom)
        }
        .animation(.easeOut(duration: 0.28), value: all)
        .accessibilityHidden(true)
    }
}

/// O cartão, não mais alto do que [most].
private struct NumbersCard: View {
    @Environment(AppModel.self) private var model
    let numbers: ChannelNumbers
    let player: PlayerEngine
    let stats: StreamStatsMonitor
    let most: CGFloat
    @State private var tall: CGFloat = 0

    var body: some View {
        let u = NumbersSize.unit, seen = min(max(1, tall), max(60, most))
        content
            .padding(.horizontal, 22.5 * u).padding(.vertical, 19 * u)
            .frame(width: NumbersSize.card, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height in
                tall = height
                numbers.fit(CGSize(width: NumbersSize.card, height: min(height, max(60, most))))
                numbers.most = height > most ? Int(((height - most) / max(1, most / 3)).rounded(.up)) : 0
            }
            .modifier(NumbersScroll(tall: tall, seen: seen, slid: numbers.slid))
            .environment(\.islandFit, fit)
    }

    /// Os botões são os da ilha, um pouco mais pequenos.
    private var fit: IslandFit {
        #if os(tvOS)
        IslandFit(size: 0.92, button: 0, touch: false)
        #else
        IslandFit(size: 0.46, button: Desktop.touch(34), touch: true)
        #endif
    }

    @ViewBuilder private var content: some View { if numbers.testing { NumbersTest(numbers: numbers, player: player) } else { values } }

    private var values: some View {
        let u = NumbersSize.unit, s = model.strings, net = model.net.state, tone = net.verdict.tone
        return VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: 9 * u) {
                Text(NumbersText.speed(net)).font(.goat(size: 25.5 * u, weight: .bold).monospacedDigit())
                Text(s.r("net_mbit", "").trimmingCharacters(in: .whitespaces)).font(.goat(size: 12.8 * u)).foregroundStyle(Color.white.opacity(0.62)).frame(maxWidth: .infinity, alignment: .leading)
                Circle().fill(tone).frame(width: 7.5 * u, height: 7.5 * u)
                Text(s.netShort(net.verdict)).font(.goat(size: 12.4 * u, weight: .semibold)).foregroundStyle(tone)
            }
            .lineLimit(1)
            NumbersGraph(history: net.history, needs: net.needsKbps.map { Double($0) / 1000 }, moves: numbers.open).frame(height: 72 * u).padding(.vertical, 10 * u)
            if net.verdict != .good, net.verdict != .measuring {
                Text(s.netText(net)).font(.goat(size: 12.4 * u)).foregroundStyle(Color.white.opacity(0.72)).fixedSize(horizontal: false, vertical: true).padding(.bottom, 8 * u)
            }
            line(s.r("picture_section"), of("resolution", "stats_frame_rate"))
            // (O nome do formato; o resto que se sabe dele está com os outros números.)
            line(s.r("probe_format"), [stats.value("video")?.split(separator: " ").first.map(String.init), stats.value("probe_format")].compactMap { $0 }.joined(separator: " · "))
            line(s.r("audio"), of("audio"))
            line(s.r("buffer"), of("buffer"))
            if numbers.whole { rest }
            PopButtons(choice: numbers.choice, buttons: buttons, width: NumbersSize.card - 45 * u).padding(.top, 12 * u)
        }
    }

    /// Os que já estão nas primeiras linhas.
    private static let shown: Set<String> = ["resolution", "stats_frame_rate", "probe_format", "audio", "buffer"]

    @ViewBuilder private var rest: some View {
        let s = model.strings, net = model.net.state
        ForEach(stats.rows.filter { !Self.shown.contains($0.key) }) { row in line(s.r(row.key), row.value) }
        line(s.r("net_needs"), net.needsKbps.map { s.r("net_mbit", mbps($0)) } ?? "")
        line(s.r("net_reply"), net.replyMs.map { "\($0) ms" } ?? "")
        line(s.r("net_stops"), "\(net.stops)")
        if net.link.cable || net.link.wifi { line(s.r("net_network"), s.netLink(net.link)) }
    }

    private func of(_ keys: String...) -> String { keys.compactMap { stats.value($0) }.joined(separator: " · ") }

    private var buttons: [PopButton] {
        let s = model.strings, app = model, numbers = self.numbers
        let test = PopButton(label: s.r("probe_test_channel")) { numbers.testing = true }
        guard numbers.whole else { return [test, PopButton(label: s.r("more")) { numbers.whole = true }] }
        let on = model.prefs.netGraph
        return [test, PopButton(label: s.r("net_graph"), icon: on ? "checkmark" : nil) { app.setPref("net_graph", .bool(!on)) }]
    }

    private func line(_ label: String, _ value: String) -> some View { NumbersRow(label: label, value: value.isEmpty ? "—" : value) }
}

private struct NumbersRow: View {
    let label: String
    let value: String

    var body: some View {
        let u = NumbersSize.unit, wide = NumbersSize.card - 45 * u - 12 * u
        HStack(spacing: 12 * u) {
            Text(label).font(.goat(size: 13 * u)).foregroundStyle(Color.white.opacity(0.55)).frame(width: wide * 0.46, alignment: .leading)
            // (As medidas leem-se da esquerda, também em árabe: 1920×1080 ao contrário era outra coisa.)
            Text(verbatim: "\u{200E}\(value)").font(.goat(size: 13 * u, weight: .medium).monospacedDigit()).frame(width: wide * 0.54, alignment: .leading)
        }
        .lineLimit(2)
        .padding(.vertical, 3 * u)
        .frame(minHeight: 28.5 * u)
        .accessibilityElement(children: .combine)
    }
}

/// "Testar este canal": começa sozinho, e diz o que achou.
private struct NumbersTest: View {
    @Environment(AppModel.self) private var model
    let numbers: ChannelNumbers
    let player: PlayerEngine
    @State private var probe = ChannelProbe()

    var body: some View {
        let u = NumbersSize.unit, s = model.strings, done = report
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 13 * u) {
                if let done {
                    CardMark(icon: done.good ? "checkmark" : "exclamationmark.triangle.fill", color: done.good ? IslandColors.green : IslandColors.amber, size: 30 * u)
                } else if case .unsupported = probe.phase {
                    CardMark(icon: "exclamationmark.triangle.fill", color: IslandColors.amber, size: 30 * u)
                } else {
                    SpinningRing(color: IslandColors.blue, size: 30 * u)
                }
                Text(says).font(.goat(size: 14 * u, weight: .semibold).monospacedDigit()).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
            }
            if let done { VStack(spacing: 0) { ForEach(Array(done.rows.enumerated()), id: \.offset) { NumbersRow(label: $1.0, value: $1.1) } }.padding(.top, 10 * u) }
            if !probe.isRunning {
                PopButtons(choice: numbers.choice, buttons: [PopButton(label: s.r("probe_again"), act: run), PopButton(label: s.r("stream_info")) { numbers.testing = false }],
                           width: NumbersSize.card - 45 * u).padding(.top, 12 * u)
            }
        }
        .task { run() }
        .onDisappear { probe.clear() }
    }

    private var report: ChannelProbe.Lines? { if case .done(let found) = probe.phase { ChannelProbe.lines(found, model.strings) } else { nil } }

    private var says: String {
        let s = model.strings
        switch probe.phase {
        case .idle: return s.r("probe_testing", "0")
        case .unsupported: return s.r("probe_unsupported")
        case .running(let second): return s.r("probe_testing", "\(second)")
        case .done: return report?.verdict ?? ""
        }
    }

    private func run() {
        let s = model.strings
        probe.clear()
        probe.start(player, interlacedWord: s.r("probe_interlaced"), hdrWord: s.r("probe_hdr"))
    }
}

/// O cartão que não cabe desliza: com o dedo ou a roda, ou, na TV, com as setas.
private struct NumbersScroll: ViewModifier {
    let tall: CGFloat
    let seen: CGFloat
    let slid: Int

    func body(content: Content) -> some View {
        #if os(tvOS)
        content.offset(y: -min(max(0, tall - seen), CGFloat(slid) * seen / 3)).animation(.smooth(duration: 0.3), value: slid).frame(height: seen, alignment: .top)
        #else
        // (No Mac há outro com este nome, ver Mac/Look.)
        SwiftUI.ScrollView(showsIndicators: false) { content }.scrollDisabled(tall <= seen + 1).frame(width: NumbersSize.card, height: seen)
        #endif
    }
}

/// A velocidade de segundo a segundo no último minuto, e a que o canal precisa. Aberto, anda sempre.
private struct NumbersGraph: View {
    @Environment(\.accessibilityReduceMotion) private var still
    let history: [Double]
    let needs: Double?
    let moves: Bool
    /// Quanto falta para o último segundo entrar todo.
    @State private var late: CGFloat = 0

    var body: some View {
        let u = NumbersSize.unit, top = max(history.max() ?? 0, needs ?? 0, 1) * 1.2
        GeometryReader { geo in
            let step = geo.size.width / 59, tall = geo.size.height
            ZStack(alignment: .topLeading) {
                if let needs {
                    Path { $0.move(to: CGPoint(x: 0, y: tall * (1 - needs / top))); $0.addLine(to: CGPoint(x: geo.size.width, y: tall * (1 - needs / top))) }
                        .stroke(Color.white.opacity(0.26), style: StrokeStyle(lineWidth: u, dash: [2.4 * u, 4 * u]))
                }
                Canvas { context, size in
                    guard history.count > 1 else { return }
                    let points = history.enumerated().map { CGPoint(x: size.width - step - step * CGFloat(history.count - 1 - $0.offset), y: tall * (1 - $0.element / top)) }
                    var line = Path()
                    line.addLines(points)
                    var area = line
                    area.addLine(to: CGPoint(x: points[points.count - 1].x, y: tall))
                    area.addLine(to: CGPoint(x: points[0].x, y: tall))
                    area.closeSubpath()
                    context.fill(area, with: .linearGradient(Gradient(colors: [NumbersSize.blue.opacity(0.42), NumbersSize.blue.opacity(0)]), startPoint: .zero, endPoint: CGPoint(x: 0, y: tall)))
                    context.stroke(line, with: .color(NumbersSize.blue), style: StrokeStyle(lineWidth: 1.95 * u, lineJoin: .round))
                }
                // (Com um segundo a mais à direita, o que ainda está a entrar.)
                .frame(width: geo.size.width + step)
                .offset(x: step * late)
            }
        }
        .clipped()
        .onChange(of: history) {
            guard moves, !still else { return }
            late = 1
            withAnimation(.linear(duration: 1)) { late = 0 }
        }
        .environment(\.layoutDirection, .leftToRight)
        .accessibilityHidden(true)
    }
}
