import GoatCore
import UIKit

/// Mostra uma das listas de canais novas com as camadas do sistema: cada coisa é uma imagem já pintada (ou uma forma preta), e em cada frame só muda de
/// sítio, de tamanho ou de transparência. Nada se pinta nem se mede enquanto a lista se mexe.
@MainActor
final class ListStage: UIView {
    /// Uma imagem para uma coisa da cena, o tamanho com que se vê (1: o dela) e o ponto dela que a cena diz onde fica.
    struct Shown {
        enum Anchor { case middle, start, top }

        let picture: ListPicture
        var scale: CGFloat = 1
        var anchor = Anchor.start
    }

    private struct Key: Hashable {
        let kind: SceneSprite.Kind
        let index: Int
    }

    /// Um ponto do desenho em pontos daqui, e a direção da escrita.
    var unit: CGFloat = 1.5
    var rtl = false
    /// A imagem de cada coisa; nil: ainda não está pintada, e não se vê.
    var picture: (SceneSprite) -> Shown? = { _ in nil }

    private let shade = CALayer()
    private let shadows = [CALayer(), CALayer()]
    private let shadowHole = CALayer()
    private let lines = [CALayer(), CALayer()]
    private let blacks = [CALayer(), CALayer()]
    private let cornerLine = CAShapeLayer()
    private let cornerBlack = CAShapeLayer()
    private let plate = CALayer()
    private let holes = [CALayer(), CALayer()]
    private let caps = [CALayer(), CALayer()]
    private let free = CALayer()
    private let around = [CALayer(), CALayer(), CALayer(), CALayer()]
    private var sprites: [Key: CALayer] = [:]
    private var spare: [CALayer] = []
    private var corner: [Double] = []

    private var smallShadow: CGImage?
    private var bigShadow: CGImage?
    private var reach: CGFloat = 0
    private var shadeTall = false

    private static let hair = UIColor(white: 1, alpha: 0.17).cgColor
    private static let thin = UIColor(white: 1, alpha: 0.10).cgColor
    private nonisolated static let capHeight: CGFloat = 74
    /// O raio com que se pintam os cantos por fora da imagem (medidas do desenho).
    private nonisolated static let round: CGFloat = 30

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        shadowHole.masksToBounds = true
        shadowHole.addSublayer(shadows[1])
        holes.forEach { $0.masksToBounds = true }
        blacks.forEach { $0.backgroundColor = UIColor.black.cgColor }
        cornerBlack.fillColor = UIColor.black.cgColor
        cornerLine.fillColor = nil
        cornerLine.strokeColor = Self.hair
        plate.backgroundColor = UIColor.white.cgColor
        // (Virada ao contrário de cima para baixo.)
        caps[1].setAffineTransform(CGAffineTransform(scaleX: 1, y: -1))
        // De trás para a frente.
        var order: [CALayer] = [shade, shadows[0], shadowHole]
        order += lines
        order.append(cornerLine)
        order += blacks
        order.append(contentsOf: [cornerBlack, plate, holes[0]])
        order += caps
        order.append(contentsOf: [free, holes[1]])
        order += around
        for one in order { layer.addSublayer(one) }
        isHidden = true
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError("sem storyboard") }

    /// As peças que só se pintam uma vez, para o tamanho deste ecrã.
    struct Pieces: @unchecked Sendable {
        var shade: CGImage?
        var shadeTall = false
        var bigShadow: CGImage?
        var smallShadow: CGImage?
        var reach: CGFloat = 0
        var cap: CGImage?
        var corner: CGImage?
    }

    func use(_ pieces: Pieces) {
        quietly {
            shade.contents = pieces.shade
            shadeTall = pieces.shadeTall
            bigShadow = pieces.bigShadow
            smallShadow = pieces.smallShadow
            reach = pieces.reach
            caps.forEach { $0.contents = pieces.cap }
            // O canto de cima à esquerda; os outros são ele virado.
            for (i, layer) in around.enumerated() {
                layer.contents = pieces.corner
                layer.setAffineTransform(CGAffineTransform(scaleX: i % 2 == 0 ? 1 : -1, y: i < 2 ? 1 : -1))
            }
        }
    }

    private func quietly(_ change: () -> Void) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        change()
        CATransaction.commit()
    }

    /// Um retângulo do desenho em pontos daqui (em árabe, do outro lado).
    private func place(_ box: SceneBox) -> CGRect {
        let width = CGFloat(box.width) * unit, x = CGFloat(box.x) * unit
        return CGRect(x: rtl ? bounds.width - x - width : x, y: CGFloat(box.y) * unit, width: width, height: CGFloat(box.height) * unit)
    }

    /// [thinLine]: a lista na ilha tem o fio da ilha, mais apagado; [still]: nada se mexe, e as letras ficam num píxel certo.
    func show(_ scene: ListScene, thinLine: Bool, still: Bool) {
        quietly {
            isHidden = scene.boxes.isEmpty && scene.picture == nil
            guard !isHidden else { return clear() }
            alpha = CGFloat(scene.alpha)
            shapes(scene, thinLine)
            pictureEdges(scene.picture)
            for (i, hole) in holes.enumerated() {
                hole.isHidden = i >= scene.clips.count
                if i < scene.clips.count { hole.frame = place(scene.clips[i]) }
            }
            free.frame = bounds
            things(scene, still)
        }
    }

    private func clear() {
        for layer in sprites.values { put(away: layer) }
        sprites.removeAll()
    }

    // MARK: As formas

    private func shapes(_ scene: ListScene, _ thinLine: Bool) {
        shade.opacity = Float(scene.shade)
        shade.isHidden = scene.shade < 0.004
        let size = shadeTall ? CGSize(width: bounds.width, height: bounds.height * 0.62) : CGSize(width: bounds.width * 0.66, height: bounds.height)
        shade.setAffineTransform(CGAffineTransform(scaleX: rtl && !shadeTall ? -1 : 1, y: 1))
        shade.bounds = CGRect(origin: .zero, size: size)
        shade.position = CGPoint(x: rtl && !shadeTall ? bounds.width - size.width / 2 : size.width / 2, y: size.height / 2)
        shadowHole.isHidden = scene.boxes.count < 2
        for i in 0..<2 {
            let here = i < scene.boxes.count
            for layer in [shadows[i], lines[i], blacks[i]] { layer.isHidden = !here }
            guard here else { continue }
            let box = scene.boxes[i], frame = place(box), radius = CGFloat(box.radius) * unit
            blacks[i].frame = frame
            blacks[i].cornerRadius = radius
            lines[i].backgroundColor = thinLine ? Self.thin : Self.hair
            lines[i].frame = frame.insetBy(dx: -unit, dy: -unit)
            lines[i].cornerRadius = radius + unit
            shadow(i, frame, radius, scene)
        }
        corners(scene)
        plate.isHidden = scene.plateAlpha < 0.004 || scene.plate == nil
        if let box = scene.plate {
            plate.opacity = Float(scene.plateAlpha)
            plate.frame = place(box)
            plate.cornerRadius = CGFloat(box.radius) * unit
        }
        // As pontas da cápsula, por cima dos logótipos.
        for (i, cap) in caps.enumerated() {
            cap.isHidden = scene.capAlpha < 0.01 || scene.boxes.isEmpty
            guard !cap.isHidden else { continue }
            let frame = blacks[0].frame, height = Self.capHeight * unit
            cap.opacity = Float(scene.capAlpha)
            cap.bounds = CGRect(x: 0, y: 0, width: frame.width, height: height)
            cap.position = CGPoint(x: frame.midX, y: i == 0 ? frame.minY + height / 2 : frame.maxY - height / 2)
        }
    }

    private func shadow(_ i: Int, _ frame: CGRect, _ radius: CGFloat, _ scene: ListScene) {
        let layer = shadows[i], image = radius > 50 * unit ? bigShadow : smallShadow ?? bigShadow
        // Dobrada até à altura da gota, a cápsula faz com ela uma sombra só: a da segunda, com as duas lá dentro.
        guard let image, i == 1 || !scene.folded else { return layer.isHidden = true }
        if layer.contents == nil || (layer.contents as! CGImage) !== image {
            layer.contents = image
            // Estica-se só o meio: os cantos ficam como são.
            let one = 2 / CGFloat(image.width)
            layer.contentsCenter = CGRect(x: 0.5 - one / 2, y: 0.5 - one / 2, width: one, height: one)
        }
        var place = (scene.folded ? frame.union(blacks[0].frame) : frame).insetBy(dx: -reach, dy: -reach)
        if i == 1 {
            // Só para lá da primeira: por baixo da outra ficava duas vezes mais escuro. (O guia por baixo da ilha tem a dele inteira.)
            var hole = bounds
            layer.opacity = 1
            if scene.joinedAt > 0, !scene.folded {
                let edge = CGFloat(scene.joinedAt) * unit
                hole = CGRect(x: rtl ? 0 : edge, y: 0, width: bounds.width - edge, height: bounds.height)
                // (Enquanto ainda é curta, fica mais fraca.)
                layer.opacity = Float(min(1, (scene.boxes[1].x + scene.boxes[1].width - scene.joinedAt) / 120))
            }
            shadowHole.frame = hole
            place = place.offsetBy(dx: -hole.minX, dy: -hole.minY)
        }
        layer.frame = place
    }

    /// Os cantos macios entre a cápsula e a gota: o de cima, e ele virado ao contrário em baixo. Só se refazem quando mudam.
    private func corners(_ scene: ListScene) {
        cornerLine.isHidden = scene.corner.count < 6
        cornerBlack.isHidden = cornerLine.isHidden
        guard !cornerLine.isHidden, scene.corner != corner else { return }
        corner = scene.corner
        let n = corner.map { CGFloat($0) * unit }, centre = CGPoint(x: n[0], y: n[1]), radius = n[2], middle = n[5]
        let start = CGFloat(corner[3]) * .pi / 180, end = CGFloat(corner[3] + corner[4]) * .pi / 180
        func at(_ angle: CGFloat) -> CGPoint { CGPoint(x: centre.x + radius * cos(angle), y: centre.y + radius * sin(angle)) }
        let line = UIBezierPath(arcCenter: centre, radius: radius, startAngle: start, endAngle: end, clockwise: false)
        // Do lado da cápsula, pelo arco, até ao cimo da gota; e volta por dentro das duas, que já são pretas.
        let black = UIBezierPath(arcCenter: centre, radius: radius, startAngle: start, endAngle: end, clockwise: false)
        let from = at(start), to = at(end), inside = 4 * unit
        black.addLine(to: CGPoint(x: to.x, y: to.y + inside))
        black.addLine(to: CGPoint(x: from.x - inside, y: to.y + inside))
        black.addLine(to: CGPoint(x: from.x - inside, y: from.y))
        black.close()
        for path in [line, black] {
            if let below = path.copy() as? UIBezierPath {
                below.apply(CGAffineTransform(translationX: 0, y: 2 * middle).scaledBy(x: 1, y: -1))
                path.append(below)
            }
            if rtl { path.apply(CGAffineTransform(translationX: bounds.width, y: 0).scaledBy(x: -1, y: 1)) }
        }
        cornerLine.lineWidth = 2 * unit
        cornerLine.path = line.cgPath
        cornerBlack.path = black.cgPath
    }

    /// A imagem do canal encolhida: os quatro cantos dela, em preto, por cima do vídeo.
    private func pictureEdges(_ box: SceneBox?) {
        around.forEach { $0.isHidden = box == nil }
        guard let box else { return }
        let frame = place(box), side = CGFloat(box.radius) * unit
        for (i, layer) in around.enumerated() {
            // (Um pouco para fora: entre o vídeo e o canto não fica uma risca.)
            layer.bounds = CGRect(x: 0, y: 0, width: side + 1, height: side + 1)
            layer.position = CGPoint(x: i % 2 == 0 ? frame.minX + side / 2 - 0.5 : frame.maxX - side / 2 + 0.5, y: i < 2 ? frame.minY + side / 2 - 0.5 : frame.maxY - side / 2 + 0.5)
        }
    }

    // MARK: As imagens

    private func things(_ scene: ListScene, _ still: Bool) {
        var left = sprites
        for sprite in scene.sprites {
            guard let shown = picture(sprite) else { continue }
            let key = Key(kind: sprite.kind, index: sprite.index)
            let host = sprite.clip == 0 ? free : holes[min(sprite.clip, 2) - 1]
            let layer: CALayer
            if let known = left.removeValue(forKey: key) {
                layer = known
            } else {
                layer = spare.popLast() ?? CALayer()
                sprites[key] = layer
            }
            // (A mesma ordem de sempre: os da ponta por baixo, o do meio por cima.)
            if layer.superlayer !== host { host.addSublayer(layer) }
            layer.isHidden = false
            if layer.contents == nil || (layer.contents as! CGImage) !== shown.picture.image {
                layer.contents = shown.picture.image
                layer.minificationFilter = .trilinear
            }
            layer.opacity = Float(min(sprite.alpha, 1))
            layer.frame = spot(sprite, shown, still).offsetBy(dx: -host.frame.minX, dy: -host.frame.minY)
        }
        for (key, layer) in left {
            sprites[key] = nil
            put(away: layer)
        }
    }

    private func put(away layer: CALayer) {
        layer.removeFromSuperlayer()
        layer.contents = nil
        if spare.count < 40 { spare.append(layer) }
    }

    private func spot(_ sprite: SceneSprite, _ shown: Shown, _ still: Bool) -> CGRect {
        let size = CGSize(width: shown.picture.size.width * shown.scale, height: shown.picture.size.height * shown.scale)
        let x = CGFloat(sprite.x) * unit, y = CGFloat(sprite.y) * unit
        var origin: CGPoint
        switch shown.anchor {
        case .middle: origin = CGPoint(x: (rtl ? bounds.width - x : x) - size.width / 2, y: y - size.height / 2)
        case .start: origin = CGPoint(x: rtl ? bounds.width - x - size.width : x, y: y - size.height / 2)
        case .top: origin = CGPoint(x: rtl ? bounds.width - x - size.width : x, y: y)
        }
        // Parada, num píxel certo: uma imagem a meio de dois ficava baça.
        if still {
            let pixels = window?.screen.scale ?? 1
            origin = CGPoint(x: (origin.x * pixels).rounded() / pixels, y: (origin.y * pixels).rounded() / pixels)
        }
        let pad = ListPicture.pad * shown.scale
        return CGRect(x: origin.x - pad, y: origin.y - pad, width: size.width + 2 * pad, height: size.height + 2 * pad)
    }

    /// As peças de um estilo ([ListDriver.style]) para um ecrã com [unit]; fora da thread principal.
    nonisolated static func pieces(_ style: String, _ painter: ListPainter) -> Pieces {
        var pieces = Pieces()
        switch style {
        case "beside":
            pieces.corner = corner(round * painter.unit)
        case "top":
            pieces.shade = ListPainter.shade([(0, 0.42), (0.71, 0.12), (1, 0)], tall: true)
            pieces.shadeTall = true
            pieces.bigShadow = painter.shadow(46 * painter.unit)
        default:
            pieces.shade = ListPainter.shade([(0, 0.62), (0.455, 0.34), (0.788, 0.10), (1, 0)], tall: false)
            pieces.bigShadow = painter.shadow(60 * painter.unit)
            pieces.smallShadow = painter.shadow(40 * painter.unit)
            pieces.cap = ListPainter.cap(118 * painter.unit, capHeight * painter.unit)
        }
        pieces.reach = painter.shadowReach
        return pieces
    }

    /// Preto por fora de um quarto de círculo (o de cima à esquerda).
    private nonisolated static func corner(_ radius: CGFloat) -> CGImage? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 2
        format.opaque = false
        return UIGraphicsImageRenderer(size: CGSize(width: radius, height: radius), format: format).image { renderer in
            UIColor.black.setFill()
            renderer.cgContext.fill(CGRect(x: 0, y: 0, width: radius, height: radius))
            renderer.cgContext.setBlendMode(.clear)
            renderer.cgContext.fillEllipse(in: CGRect(x: 0, y: 0, width: 2 * radius, height: 2 * radius))
        }.cgImage
    }
}
