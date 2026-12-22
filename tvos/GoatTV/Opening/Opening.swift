import GoatCore
import GoatShared
import SwiftUI

/// A abertura escolhida (Definições → Aspeto → Abertura), guardada à parte: decide-se ao abrir a app, antes de as
/// definições virem do disco ou da conta (como no Android, OpeningChoice).
enum OpeningChoice {
    private static let key = "openingStyle"

    static var style: String {
        let s = UserDefaults.standard.string(forKey: key) ?? ""
        return Prefs.Opening.all.contains(s) ? s : Prefs.Opening.doors
    }

    static func remember(_ style: String) {
        if self.style != style { UserDefaults.standard.set(style, forKey: key) }
    }

    /// Testes: `-openingSlow 4` mostra-a 4 vezes mais devagar.
    static var slow: Double {
        #if DEBUG
        return max(1, UserDefaults.standard.double(forKey: "openingSlow"))
        #else
        return 1
        #endif
    }
}

/// Uma tecla no player com o logo ainda no canto: ele sai da frente.
@MainActor
enum OpeningTouch {
    static var onTouch: (() -> Void)?
}

/// A abertura por cima do que se monta por baixo: a mesma linha do tempo do Android (OpeningTimeline) e o mesmo desenho
/// (OpeningPainter). Abre para o canal quando ele tem imagem; sem canal desvanece-se.
struct TvOpening: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase
    let onDone: () -> Void

    @State private var timeline: OpeningTimeline
    @State private var start: Date?
    private let slow = OpeningChoice.slow

    init(style: String, onDone: @escaping () -> Void) {
        self.onDone = onDone
        _timeline = State(initialValue: OpeningTimeline(style: style))
    }

    private func seconds(_ now: Date) -> Double { start.map { max(0, now.timeIntervalSince($0) / slow) } ?? 0 }

    var body: some View {
        TimelineView(.animation) { context in
            let t = timeline.moment(t: seconds(context.date))
            Canvas { canvas, size in
                OpeningPainter.draw(canvas, size: size, frame: OpeningFrame(timeline: timeline, t: t), solid: timeline.covers(t: t))
            }
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
        .onChange(of: phase) { _, now in
            // A app saiu da frente: acaba já.
            if now == .background { skip() }
        }
        .task {
            // Um instante para a primeira imagem do ecrã de baixo se montar.
            try? await Task.sleep(for: .milliseconds(150))
            start = Date()
            await run()
        }
    }

    private func skip() { timeline.skip(t: seconds(Date())) }

    /// Diz à linha do tempo o que se passa por baixo, até ela acabar.
    @MainActor
    private func run() async {
        while !Task.isCancelled {
            let t = seconds(Date())
            timeline.player = model.screen == .player
            timeline.nothing = nothing
            timeline.ready = model.screen == .player && (model.player.state == .playing || model.player.state == .failed)
            timeline.step(t: t)
            if timeline.landed(t: t), OpeningTouch.onTouch == nil { OpeningTouch.onTouch = { skip() } }
            if timeline.finished(t: t) { break }
            try? await Task.sleep(for: .milliseconds(16))
        }
        OpeningTouch.onTouch = nil
        onDone()
    }

    private var nothing: Bool {
        if model.channelPin != nil { return true }
        switch model.screen {
        case .starting, .loading, .player: return false
        default: return true
        }
    }
}

/// Com "Reduzir movimento" ligado: o logo parado um momento.
struct StillOpening: View {
    let onDone: () -> Void

    var body: some View {
        Canvas { canvas, size in OpeningPainter.draw(canvas, size: size, frame: OpeningFrame(sweep: -1)) }
            .ignoresSafeArea()
            .task {
                try? await Task.sleep(for: .milliseconds(1_500))
                onDone()
            }
    }
}

/// O ecrã de carregamento da TV: o logo da abertura no mesmo sítio, com a luz e a linha de progresso, e [message] por baixo.
struct TvLoading: View {
    var message: String?
    @State private var start = Date()

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .top) {
                TimelineView(.animation) { context in
                    let t = context.date.timeIntervalSince(start)
                    Canvas { canvas, size in
                        let p = t.truncatingRemainder(dividingBy: 1.8) / 1.8
                        OpeningPainter.draw(canvas, size: size, frame: OpeningFrame(sweep: p < 0.6 ? p / 0.6 : -1))
                        let s = size.width / 1920
                        GoatLogoView.progress(canvas, x0: 764 * s, x1: 1162 * s, y: size.height / 2 + (Self.lineY - 540) * s, h: max(2, 4 * s), t: t)
                    }
                }
                if let message, !message.isEmpty {
                    Text(message)
                        .font(.goat(size: 32, weight: .medium))
                        .foregroundStyle(Theme.textDim)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)
                        .padding(.horizontal, 96)
                        .padding(.top, geo.size.height / 2 + (Self.lineY - 540) * geo.size.width / 1920 + 56)
                }
            }
        }
        .ignoresSafeArea()
    }

    /// A linha de progresso, num ecrã de 1080.
    private static let lineY: CGFloat = 850
}

/// Os números de um instante da abertura (OpeningTimeline.frame).
struct OpeningFrame {
    private let values: [Float]

    init(timeline: OpeningTimeline, t: Double) { values = AppleOpening.shared.frame(timeline: timeline, t: t).floats }

    /// O logo montado e parado, com a luz em [sweep] (-1: sem luz).
    init(sweep: Double) { values = AppleOpening.shared.still(sweep: sweep).floats }

    subscript(_ i: Int32) -> CGFloat { CGFloat(values[Int(i)]) }

    /// x, y e opacidade da letra [i] (T, V, G, O, A, T).
    func letter(_ i: Int) -> (x: CGFloat, y: CGFloat, alpha: Double) {
        let at = Int(OpeningTimeline.companion.F_LETTER) + i * 3
        return (CGFloat(values[at]), CGFloat(values[at + 1]), Double(values[at + 2]))
    }
}

private extension Data {
    var floats: [Float] { withUnsafeBytes { Array($0.bindMemory(to: Float.self)) } }
}

/// Desenha as aberturas num ecrã de 1920×1080, como o OpeningPainter do Android.
enum OpeningPainter {
    private static let f = OpeningTimeline.companion
    private static let split = CGFloat(OpeningTimeline.companion.SPLIT_Y)
    private static let edge = Color(red: 0xCF / 255, green: 0xE3 / 255, blue: 1)
    private static let box = CGRect(x: 624, y: 276, width: 678, height: 512)
    private static let letterBoxes: [CGRect] = AppleOpening.shared.letters().floats.chunks(4).map {
        CGRect(x: $0[0], y: $0[1], width: $0[2] - $0[0], height: $0[3] - $0[1])
    }
    private static let t = polygon(AppleOpening.shared.outline(v: false).floats)
    private static let v = polygon(AppleOpening.shared.outline(v: true).floats)
    private static let night = Gradient(stops: [
        .init(color: Color(red: 0x14 / 255, green: 0x22 / 255, blue: 0x48 / 255), location: 0),
        .init(color: Color(red: 0x0C / 255, green: 0x15 / 255, blue: 0x30 / 255), location: 0.35),
        .init(color: Color(red: 0x07 / 255, green: 0x0B / 255, blue: 0x1A / 255), location: 0.75),
        .init(color: Color(red: 0x04 / 255, green: 0x06 / 255, blue: 0x0F / 255), location: 1),
    ])
    private static let background = GraphicsContext.Shading.radialGradient(night, center: CGPoint(x: 384, y: 0), startRadius: 0, endRadius: 2208)

    private static func polygon(_ p: [Float]) -> Path {
        var path = Path()
        path.addLines(stride(from: 0, to: p.count, by: 2).map { CGPoint(x: CGFloat(p[$0]), y: CGFloat(p[$0 + 1])) })
        path.closeSubpath()
        return path
    }

    /// [solid]: não há nada por baixo, o fundo acende-se do preto.
    static func draw(_ canvas: GraphicsContext, size: CGSize, frame: OpeningFrame, solid: Bool = false) {
        var c = canvas
        if solid { c.fill(Path(CGRect(origin: .zero, size: size)), with: .color(.black)) }
        let s = size.width / 1920
        let top = (size.height / s - 1080) / 2
        c.scaleBy(x: s, y: s)
        c.translateBy(x: 0, y: top)
        c.opacity = Double(frame[f.F_ALPHA])
        let screen = CGRect(x: 0, y: -top, width: 1920, height: 1080 + 2 * top)

        if frame[f.F_DOOR_TOP] > 0 {
            let up = frame[f.F_DOOR_TOP] * (split - screen.minY) / split
            let down = frame[f.F_DOOR_BOTTOM] * (screen.maxY - split) / (1080 - split)
            half(c, frame, from: screen.minY, to: split - up, dy: -up, screen)
            half(c, frame, from: split + down, to: screen.maxY, dy: down, screen)
            line(c, frame, y: split - up)
            line(c, frame, y: split + down)
        } else if frame[f.F_INSIDE] > 0 {
            var place = CGAffineTransform.identity
            place = place.translatedBy(x: frame[f.F_CAM_X], y: frame[f.F_CAM_Y]).scaledBy(x: frame[f.F_ZOOM], y: frame[f.F_ZOOM])
                .translatedBy(x: -frame[f.F_ANCHOR_X], y: -frame[f.F_ANCHOR_Y])
            let holes = [t.applying(place), v.applying(place)]
            var around = Path(screen)
            holes.forEach { around.addPath($0) }
            c.fill(around, with: background, style: FillStyle(eoFill: true))
            letters(c, frame)
            let a = Double(frame[f.F_EDGE])
            if a > 0 { holes.forEach { c.stroke($0, with: .color(edge.opacity(a)), lineWidth: 2.4) } }
        } else {
            var b = c
            b.opacity *= Double(frame[f.F_BG] * (solid ? frame[f.F_LIGHT] : 1))
            if b.opacity > 0 { b.fill(Path(screen), with: background) }
            shade(c, frame)
            letters(c, frame)
            line(c, frame, y: split)
        }
    }

    private static func half(_ canvas: GraphicsContext, _ frame: OpeningFrame, from: CGFloat, to: CGFloat, dy: CGFloat, _ screen: CGRect) {
        guard to > from else { return }
        var c = canvas
        c.clip(to: Path(CGRect(x: 0, y: from, width: 1920, height: to - from)))
        c.translateBy(x: 0, y: dy)
        c.fill(Path(screen.insetBy(dx: 0, dy: -1)), with: background)
        letters(c, frame)
    }

    private static func line(_ c: GraphicsContext, _ frame: OpeningFrame, y: CGFloat) {
        let w = frame[f.F_LINE], h = frame[f.F_LINE_HEIGHT]
        guard w > 0 else { return }
        c.fill(Path(CGRect(x: 960 - w / 2, y: y - h / 2, width: w, height: h)), with: .color(edge.opacity(Double(frame[f.F_LINE_ALPHA]))))
    }

    /// A sombra por trás do logo no canto: num canal claro, o GOAT branco não se lia.
    private static func shade(_ canvas: GraphicsContext, _ frame: OpeningFrame) {
        guard frame[f.F_SHADE] > 0 else { return }
        let centre = CGPoint(x: CGFloat(f.CORNER_X), y: CGFloat(f.CORNER_Y))
        let stops = (0...10).map { i -> Gradient.Stop in
            let k = cos(Double.pi / 2 * Double(i) / 10)
            return .init(color: Color(red: 4 / 255, green: 8 / 255, blue: 22 / 255).opacity(0.34 * k * k), location: CGFloat(i) / 10)
        }
        var c = canvas
        c.opacity *= Double(frame[f.F_SHADE])
        c.fill(Path(CGRect(x: centre.x - 300, y: centre.y - 300, width: 600, height: 600)),
               with: .radialGradient(Gradient(stops: stops), center: centre, startRadius: 0, endRadius: 300))
    }

    private static func letters(_ canvas: GraphicsContext, _ frame: OpeningFrame) {
        var c = canvas
        c.translateBy(x: frame[f.F_CAM_X], y: frame[f.F_CAM_Y])
        c.scaleBy(x: frame[f.F_ZOOM], y: frame[f.F_ZOOM])
        c.translateBy(x: -frame[f.F_ANCHOR_X], y: -frame[f.F_ANCHOR_Y])
        let logo = c.resolve(Image("opening_logo").interpolation(.high))
        let filled = Double(1 - frame[f.F_INSIDE])
        for (i, b) in letterBoxes.enumerated() {
            let l = frame.letter(i)
            let a = l.alpha * (i < 2 ? filled : 1)
            guard a > 0.002 else { continue }
            var one = c
            one.opacity *= a
            one.translateBy(x: l.x, y: l.y)
            one.clip(to: Path(b))
            one.draw(logo, in: box)
        }
        let p = frame[f.F_SWEEP]
        guard p >= 0, p <= 1, filled > 0 else { return }
        var light = c
        light.opacity *= 0.7 * filled
        var tv = t
        tv.addPath(v)
        light.clip(to: tv)
        let x = 631.5 - 190 + p * (663 + 380)
        let white = Color(red: 0xE1 / 255, green: 0xF3 / 255, blue: 1)
        light.fill(Path(CGRect(x: 631.5, y: 448.5, width: 663, height: 331.5)), with: .linearGradient(
            Gradient(stops: [.init(color: white.opacity(0), location: 0), .init(color: white, location: 0.5), .init(color: white.opacity(0), location: 1)]),
            startPoint: CGPoint(x: x - 90, y: 448.5), endPoint: CGPoint(x: x + 75, y: 506.5)))
    }
}

private extension Array {
    func chunks(_ n: Int) -> [[Element]] { stride(from: 0, to: count, by: n).map { Array(self[$0..<Swift.min($0 + n, count)]) } }
}
