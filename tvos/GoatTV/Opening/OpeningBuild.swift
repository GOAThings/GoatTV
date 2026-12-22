import GoatShared
import QuartzCore
import SwiftUI
import UIKit

/// O relógio da abertura: o mesmo para o Core Animation e para o Canvas. O tempo conta desde [start].
@MainActor
final class OpeningClock {
    private(set) var start: Date?
    let slow = OpeningChoice.slow

    /// Começa daqui a [lead] segundos.
    func begin(lead: Double) { if start == nil { start = Date().addingTimeInterval(lead) } }

    func seconds(_ now: Date) -> Double { start.map { max(0, now.timeIntervalSince($0) / slow) } ?? 0 }
}

/// O logo a montar-se, e a luz a passar enquanto se espera pelo canal, entregues de uma vez ao Core Animation: ele
/// continua a andar com a app ocupada a montar o player (no Canvas, o logo parava nesse meio segundo e saltava para o
/// fim). Os números são os da mesma linha do tempo (OpeningTimeline.frame), por isso o Canvas pega nele em qualquer altura.
struct OpeningBuild: UIViewRepresentable {
    let style: String
    let clock: OpeningClock

    func makeUIView(context: Context) -> OpeningBuildView { OpeningBuildView(style: style, clock: clock) }
    func updateUIView(_ view: OpeningBuildView, context: Context) {}
}

final class OpeningBuildView: UIView {
    /// Um instante para a primeira imagem chegar ao ecrã.
    private static let lead = 0.15
    /// Até aqui a linha do tempo já decidiu para onde sai (OpeningTimeline.MAX_CHANNEL).
    private static let length = 5.0
    private static let rate = 60.0
    /// A luz: um quadrado, para o declive ser o do desenho do Canvas.
    private static let bandSide: CGFloat = 700

    private let style: String
    private let clock: OpeningClock
    private let night = CAGradientLayer()
    /// Um ecrã de 1920×1080.
    private let stage = CALayer()
    private var letters: [CALayer] = []
    private let tv = CALayer()
    private let band = CAGradientLayer()

    init(style: String, clock: OpeningClock) {
        self.style = style
        self.clock = clock
        super.init(frame: .zero)
        backgroundColor = .black
        isUserInteractionEnabled = false
        build()
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    private func build() {
        night.type = .radial
        night.colors = OpeningPainter.nightColors.map { UIColor($0).cgColor }
        night.locations = OpeningPainter.nightStops.map { NSNumber(value: $0) }
        layer.addSublayer(night)

        stage.anchorPoint = .zero
        stage.bounds = CGRect(x: 0, y: 0, width: 1920, height: 1080)
        layer.addSublayer(stage)

        let box = OpeningPainter.box
        let logo = UIImage(named: "opening_logo")?.cgImage
        for b in OpeningPainter.letterBoxes {
            let l = CALayer()
            l.frame = b
            l.contents = logo
            l.contentsRect = CGRect(x: (b.minX - box.minX) / box.width, y: (b.minY - box.minY) / box.height, width: b.width / box.width, height: b.height / box.height)
            stage.addSublayer(l)
            letters.append(l)
        }

        // A luz só se vê dentro do T e do V.
        let area = OpeningPainter.tvArea
        tv.frame = area
        tv.opacity = Float(OpeningPainter.sweepAlpha)
        let shape = CAShapeLayer()
        shape.frame = tv.bounds
        shape.contentsScale = traitCollection.displayScale
        shape.path = OpeningPainter.tvPath.applying(CGAffineTransform(translationX: -area.minX, y: -area.minY)).cgPath
        tv.mask = shape
        let side = Self.bandSide, slope = OpeningPainter.sweepVector
        band.bounds = CGRect(x: 0, y: 0, width: side, height: side)
        band.colors = [0, 1, 0].map { UIColor(OpeningPainter.sweepColor.opacity($0)).cgColor }
        band.startPoint = CGPoint(x: 0.5 - slope.dx / side / 2, y: 0.5 - slope.dy / side / 2)
        band.endPoint = CGPoint(x: 0.5 + slope.dx / side / 2, y: 0.5 + slope.dy / side / 2)
        band.opacity = 0
        tv.addSublayer(band)
        stage.addSublayer(tv)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.width > 0 else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        let s = bounds.width / 1920, top = (bounds.height / s - 1080) / 2
        stage.setAffineTransform(CGAffineTransform(scaleX: s, y: s).translatedBy(x: 0, y: top))
        night.frame = bounds
        let h = bounds.height / s, c = OpeningPainter.nightCentre, r = OpeningPainter.nightRadius
        night.startPoint = CGPoint(x: c.x / 1920, y: (c.y + top) / h)
        night.endPoint = CGPoint(x: (c.x + r) / 1920, y: (c.y + top + r) / h)
        CATransaction.commit()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        guard window != nil, clock.start == nil else { return }
        clock.begin(lead: Self.lead)
        animate(from: CACurrentMediaTime() + Self.lead)
    }

    /// Todas as imagens até a abertura sair para o canal, uma por cada 1/60 de segundo.
    private func animate(from begin: CFTimeInterval) {
        let f = OpeningTimeline.companion
        let timeline = OpeningTimeline(style: style)
        let count = Int(Self.length * Self.rate)
        let frames = (0...count).map { OpeningFrame(timeline: timeline, t: Double($0) / Self.rate) }
        let area = OpeningPainter.tvArea

        func run(_ layer: CALayer, _ key: String, _ values: [Any]) {
            let a = CAKeyframeAnimation(keyPath: key)
            a.values = values
            a.duration = Self.length * clock.slow
            a.beginTime = begin
            a.fillMode = .both
            a.isRemovedOnCompletion = false
            layer.add(a, forKey: key)
        }

        run(night, "opacity", frames.map { $0[f.F_LIGHT] })
        for (i, l) in letters.enumerated() {
            let centre = l.position
            run(l, "opacity", frames.map { $0.letter(i).alpha })
            run(l, "position", frames.map { NSValue(cgPoint: CGPoint(x: centre.x + $0.letter(i).x, y: centre.y + $0.letter(i).y)) })
        }
        // Entre duas passagens a luz volta ao princípio, apagada: a primeira imagem sem luz fica onde ela acabou.
        var last: CGFloat = 0, lit = false
        var places: [NSValue] = [], shown: [Double] = []
        for frame in frames {
            let p = frame[f.F_SWEEP]
            let on = p >= 0 && p <= 1
            if on { last = p } else if !lit { last = 0 }
            lit = on
            let middle = OpeningPainter.sweepMiddle(last)
            places.append(NSValue(cgPoint: CGPoint(x: middle.x - area.minX, y: middle.y - area.minY)))
            shown.append(on ? 1 : 0)
        }
        run(band, "position", places)
        run(band, "opacity", shown)
    }
}
