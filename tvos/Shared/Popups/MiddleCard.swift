import Accessibility
import GoatCore
import SwiftUI

/// Um botão de um popup. [icon]: antes do nome (o visto, num que se liga e desliga).
struct PopButton {
    let label: String
    var icon: String?
    let act: () -> Void
}

/// Os botões de um popup: em qual se está, e a pílula branca que lá está. Para o comando e o teclado: [move] e [pick].
@MainActor @Observable
final class PopChoice {
    let clock = PopClock()
    private(set) var chosen = 0
    @ObservationIgnored let pill = SlidingPill()
    @ObservationIgnored var buttons: [PopButton] = []
    /// Onde ficou cada um.
    @ObservationIgnored private var spots: [CGRect] = []

    init() { clock.tick = { [weak self] now in self.map { !$0.pill.rests(now) } ?? false } }

    /// Uma seta; false: para esse lado não há nenhum.
    func move(_ dx: Int, _ dy: Int) -> Bool {
        guard let to = IslandRule.button(spots.map { CGPoint(x: $0.midX, y: $0.minY) }, from: chosen, dx: dx, dy: dy) else { return false }
        point(to)
        if buttons.indices.contains(to) { AccessibilityNotification.Announcement(buttons[to].label).post() }
        return true
    }

    /// O rato está por cima do botão [i], ou a seta chegou a ele.
    func point(_ i: Int) {
        guard i != chosen, spots.indices.contains(i) else { return }
        chosen = i
        pill.go(spots[i], now: clock.start())
    }

    /// A pílula vê-se ou não: com o resto do popup a ter as teclas, não está em nenhum botão.
    func show(_ on: Bool) { pill.show(on, now: clock.start()) }

    func pick(_ i: Int? = nil) {
        let i = i ?? chosen
        guard buttons.indices.contains(i) else { return }
        point(i)
        pill.press(clock.start())
        buttons[i].act()
    }

    /// Medidos: onde ficou cada um.
    func settle(_ now: [CGRect]) {
        guard now != spots else { return }
        spots = now
        guard !now.isEmpty else { return }
        chosen = min(chosen, now.count - 1)
        pill.go(now[chosen], jump: true, now: clock.start())
    }
}

/// Lado a lado (ou em mais filas, se não couberem em [width]), com a pílula branca no escolhido.
struct PopButtons: View {
    @Environment(\.islandFit) private var fit
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    let choice: PopChoice
    let buttons: [PopButton]
    let width: CGFloat

    /// Os números da ilha são os da TV.
    private var high: CGFloat { max(fit(76), fit.button) }
    private var text: CGFloat { fit(27) }
    private var gap: CGFloat { fit(16) }

    private var spots: [CGRect] {
        var all: [CGRect] = [], x: CGFloat = 0, y: CGFloat = 0
        for button in buttons {
            let icon: CGFloat = button.icon == nil ? 0 : text * 1.5
            let wide = min(width, (GoatFont.width(button.label, size: text, weight: .semibold) + icon + 2 * fit(36)).rounded(.up))
            if x > 0, x + wide > width { (x, y) = (0, y + high + gap) }
            all.append(CGRect(x: x, y: y, width: wide, height: high))
            x += wide + gap
        }
        // (Em árabe começam à direita.)
        return direction == .rightToLeft ? all.map { CGRect(x: width - $0.maxX, y: $0.minY, width: $0.width, height: $0.height) } : all
    }

    var body: some View {
        let spots = self.spots, tall = spots.last?.maxY ?? 0
        PopPills(choice: choice, spots: spots, size: CGSize(width: width, height: tall), direction: direction, buttons: buttons, text: text, live: fit.touch)
            .frame(width: width, height: tall, alignment: .topLeading)
            .environment(\.layoutDirection, .leftToRight)
            .onChange(of: spots, initial: true) { _, now in
                choice.pill.still = still
                choice.buttons = buttons
                choice.settle(now)
            }
            // (O que cada um faz pode mudar sem mudar o nome.)
            .onChange(of: buttons.map(\.label)) { choice.buttons = buttons }
    }
}

private struct PopPills: View {
    let choice: PopChoice
    let spots: [CGRect]
    let size: CGSize
    let direction: LayoutDirection
    let buttons: [PopButton]
    let text: CGFloat
    let live: Bool

    var body: some View {
        let now = choice.clock.now, pill = choice.pill.box(now)
        ZStack(alignment: .topLeading) {
            ForEach(Array(spots.enumerated()), id: \.offset) { _, spot in
                Capsule().fill(Color.white.opacity(0.13)).frame(width: spot.width, height: spot.height).offset(x: spot.minX, y: spot.minY)
            }
            PopInk(window: CGRect(origin: .zero, size: size), round: 0, pill: pill, pillSeen: choice.pill.seen(now)) { color in
                ZStack(alignment: .topLeading) {
                    ForEach(Array(zip(buttons, spots).enumerated()), id: \.offset) { i, one in
                        button(one.0, i, color).frame(width: one.1.width, height: one.1.height).offset(x: one.1.minX, y: one.1.minY)
                    }
                }
            }
        }
    }

    @ViewBuilder private func button(_ button: PopButton, _ i: Int, _ color: Color) -> some View {
        let words = HStack(spacing: text * 0.5) {
            if let icon = button.icon { Image(systemName: icon).font(.system(size: text * 0.9, weight: .bold)) }
            Text(button.label).font(.goat(size: text, weight: .semibold)).lineLimit(1)
        }
        .foregroundStyle(color)
        .environment(\.layoutDirection, direction)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        if live, color == .white {
            #if os(tvOS)
            words
            #else
            Button { choice.pick(i) } label: { words }
                .buttonStyle(PopTouch { choice.point(i) })
                .onHover { if $0 { choice.point(i) } }
                .accessibilityLabel(button.label)
            #endif
        } else {
            // (Na TV as teclas passam pelo leitor; os testes veem qual é o escolhido.)
            words
                .accessibilityElement()
                .accessibilityLabel(button.label)
                .accessibilityIdentifier("island:button:\(i)")
                .accessibilityAddTraits(i == choice.chosen ? [.isButton, .isSelected] : .isButton)
                .accessibilityHidden(color != .white)
        }
    }
}

/// O cartão com que a ilha desce para o meio da imagem: um anel ou um símbolo à esquerda ([lead], do tamanho que lhe derem), o título, o que explica e os
/// botões.
struct MiddleCard<Lead: View, Info: View>: View {
    @Environment(\.islandFit) private var fit
    let title: String
    let choice: PopChoice
    let buttons: [PopButton]
    @ViewBuilder let lead: (CGFloat) -> Lead
    @ViewBuilder let info: Info

    var body: some View {
        let narrow = fit.screen < 600, side = narrow ? 20 : fit(54), mark = narrow ? 48 : fit(126), gap = narrow ? 16 : fit(44)
        // (Num iPhone ao alto ocupa o que houver.)
        let width = max(fit.card, min(fit(buttons.count > 3 ? 1200 : 1020), fit.screen - 2 * fit.side))
        VStack(alignment: .leading, spacing: fit(40)) {
            HStack(alignment: .top, spacing: gap) {
                lead(mark).frame(width: mark, height: mark)
                VStack(alignment: .leading, spacing: 0) {
                    Text(title).font(.goat(size: fit(37), weight: .bold)).lineLimit(3).fixedSize(horizontal: false, vertical: true)
                    info
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            if !buttons.isEmpty { PopButtons(choice: choice, buttons: buttons, width: width - 2 * side) }
        }
        .padding(side)
        .frame(width: width)
        .foregroundStyle(.white)
    }
}

/// O que explica, por baixo do título.
struct CardText: View {
    @Environment(\.islandFit) private var fit
    let text: String
    var first = false

    var body: some View {
        Text(text).font(.goat(size: fit(27))).lineSpacing(fit(5)).foregroundStyle(Color.white.opacity(0.72)).fixedSize(horizontal: false, vertical: true)
            .padding(.top, first ? fit(10) : fit(2))
    }
}

/// O que se pode fazer, um passo em cada linha.
struct CardPoint: View {
    @Environment(\.islandFit) private var fit
    let text: String

    var body: some View {
        Text("• " + text).font(.goat(size: fit(27))).lineSpacing(fit(4)).foregroundStyle(.white).fixedSize(horizontal: false, vertical: true).padding(.top, fit(10))
    }
}

/// Um símbolo grande, sobre um fundo leve da cor dele.
struct CardMark: View {
    let icon: String
    let color: Color
    let size: CGFloat

    var body: some View {
        Image(systemName: icon).font(.system(size: size * 0.42, weight: .semibold)).foregroundStyle(color)
            .frame(width: size, height: size).background(color.opacity(0.18), in: Circle())
    }
}

/// Um pedaço de anel às voltas, sobre o anel todo mais apagado.
struct SpinningRing: View {
    let color: Color
    let size: CGFloat
    /// A grossura, parte do tamanho.
    var thick: CGFloat = 0.09

    var body: some View {
        TimelineView(.animation) { timeline in
            PopRing(color: color, part: 104 / 360, size: size, thick: thick).rotationEffect(.degrees(timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.09) / 1.09 * 360))
        }
    }
}

/// Um anel, com [part] dele (0 a 1) na cor.
struct PopRing: View {
    let color: Color
    let part: CGFloat
    let size: CGFloat
    var thick: CGFloat = 0.09

    var body: some View {
        let line = size * thick
        ZStack {
            Circle().strokeBorder(Color.white.opacity(0.15), lineWidth: line)
            Circle().inset(by: line / 2).trim(from: 0, to: min(1, max(0, part))).stroke(color, style: StrokeStyle(lineWidth: line, lineCap: .round)).rotationEffect(.degrees(-90))
        }
        .frame(width: size, height: size)
    }
}

/// Uma pergunta da app no meio da imagem ("ainda estás a ver?", a app fechou-se sozinha, a lista não carrega).
struct MiddleQuestion: Equatable {
    let title: String
    let icon: String
    var color = IslandColors.blue
    var text: [String] = []
    /// O que se pode fazer, um passo em cada linha.
    var points: [String] = []
    /// O pormenor técnico, por baixo de tudo.
    var detail: String?
    let buttons: [PopButton]
    /// Quanto escurece o que está por trás; nil: não espera por ela.
    var shade: Double?
    /// Voltar, ou tocar fora.
    var onBack: (() -> Void)?

    static func == (a: MiddleQuestion, b: MiddleQuestion) -> Bool {
        a.title == b.title && a.icon == b.icon && a.color == b.color && a.text == b.text && a.points == b.points && a.detail == b.detail && a.shade == b.shade
            && a.buttons.map(\.label) == b.buttons.map(\.label)
    }
}

@MainActor @Observable
private final class MiddleAsk: IslandKeys {
    @ObservationIgnored let choice = PopChoice()
    var says: MiddleQuestion?

    /// (Numa pergunta a que é preciso responder, as setas não passam para o que está por trás.)
    func move(_ dx: Int, _ dy: Int) -> Bool { choice.move(dx, dy) || says?.shade != nil }
    func ok() { choice.pick() }
}

/// Diz [question] na ilha enquanto não for nil.
struct MiddleNotice: View {
    @Environment(AppModel.self) private var model
    let key: String
    var kind = IslandKind.question
    /// Ainda por abrir: só esta linha.
    var line: IslandPart?
    let question: MiddleQuestion?
    @State private var ask = MiddleAsk()

    var body: some View {
        // (O que cada botão faz pode mudar sem mudar o que está escrito.)
        let _ = question.map { ask.choice.buttons = $0.buttons }
        Lasting(key: key, kind: kind, part: part)
            .onChange(of: question, initial: true) { _, now in if let now { ask.says = now } }
            .onChange(of: question == nil) { _, gone in if gone { ask = MiddleAsk() } }
    }

    private var part: IslandPart? {
        guard let question else { return nil }
        if let line { return line }
        let panel = IslandPanel(form: key, middle: true, shade: question.shade, keys: ask, onBack: question.onBack, content: AnyView(MiddleNoticeCard(ask: ask, first: question)))
        return IslandPart(key: key, title: question.title, sub: question.text.first, panel: panel, spring: IslandSpring(response: 0.54, damping: 0.80))
    }
}

private struct MiddleNoticeCard: View {
    @Environment(\.islandFit) private var fit
    let ask: MiddleAsk
    let first: MiddleQuestion

    var body: some View {
        let says = ask.says ?? first
        MiddleCard(title: says.title, choice: ask.choice, buttons: says.buttons) { CardMark(icon: says.icon, color: says.color, size: $0) } info: {
            ForEach(Array(says.text.enumerated()), id: \.offset) { CardText(text: $1, first: $0 == 0) }
            ForEach(Array(says.points.enumerated()), id: \.offset) { CardPoint(text: $1) }
            if let detail = says.detail {
                Text(detail).font(.goat(size: fit(23))).foregroundStyle(Color.white.opacity(0.5)).fixedSize(horizontal: false, vertical: true).padding(.top, fit(16))
            }
        }
    }
}
