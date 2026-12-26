import GoatCore
import UIKit

/// Mostra as linhas ao lado da imagem do canal com as camadas do sistema: cada coisa é uma imagem já pintada, e em cada frame só muda de sítio, de tamanho ou
/// de transparência. Nada se pinta nem se mede enquanto as linhas se mexem.
@MainActor
final class ListStage: UIView {
    /// Uma imagem para uma coisa da cena, o tamanho com que se vê (1: o dela), o ponto dela que a cena diz onde fica, e quanto se vê.
    struct Shown {
        enum Anchor { case middle, start, top }

        let picture: ListPicture
        var scale: CGFloat = 1
        var anchor = Anchor.start
        var alpha: CGFloat = 1

        /// Um nome que cresce: parado, a imagem feita para esse tamanho; pelo caminho, a grande esticada. [near]: quanto é o escolhido.
        static func name(_ name: ListPainter.Name, _ near: Double) -> Shown {
            if near < 0.004 { return Shown(picture: name.small) }
            if near > 0.996 { return Shown(picture: name.big) }
            return Shown(picture: name.big, scale: (name.least + (name.fits - name.least) * CGFloat(near)) / name.fits)
        }
    }

    private struct Key: Hashable {
        let kind: SceneSprite.Kind
        let index: Int
        let part: Int
    }

    /// Um ponto do desenho em pontos daqui, e a direção da escrita.
    var unit: CGFloat = 1.5
    var rtl = false
    /// As imagens de cada coisa, de trás para a frente; nenhuma: ainda não está pintada, e não se vê.
    var picture: (SceneSprite) -> [Shown] = { _ in [] }

    private let glow = CAGradientLayer()
    private let free = CALayer()
    private let around = [CALayer(), CALayer(), CALayer(), CALayer()]
    private var sprites: [Key: CALayer] = [:]
    private var spare: [CALayer] = []

    /// O raio com que se pintam os cantos por fora da imagem (medidas do desenho).
    static let round: CGFloat = 30

    override init(frame: CGRect) {
        super.init(frame: frame)
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        glow.type = .radial
        glow.locations = [0, 0.55, 1]
        glow.colors = Self.colours(nil)
        for one in [glow, free] + around { layer.addSublayer(one) }
        isHidden = true
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError("sem storyboard") }

    /// O canto de cima à esquerda ([ListPainter.corner]); os outros são ele virado.
    func use(corner: CGImage?) {
        quietly {
            for (i, layer) in around.enumerated() {
                layer.contents = corner
                layer.setAffineTransform(CGAffineTransform(scaleX: i % 2 == 0 ? 1 : -1, y: i < 2 ? 1 : -1))
            }
        }
    }

    /// A cor à volta da lista (0xRRGGBB); nil: só preto. Muda devagar.
    func tint(_ colour: Int?) {
        CATransaction.begin()
        CATransaction.setAnimationDuration(0.42)
        glow.colors = Self.colours(colour)
        CATransaction.commit()
    }

    private static func colours(_ colour: Int?) -> [CGColor] {
        let c = colour ?? 0, strength = colour == nil ? 0 : CGFloat(BesideGlow.strength)
        return [strength, strength * 0.36, 0].map { UIColor(red: CGFloat(c >> 16 & 255) / 255, green: CGFloat(c >> 8 & 255) / 255, blue: CGFloat(c & 255) / 255, alpha: $0).cgColor }
    }

    private func quietly(_ change: () -> Void) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        change()
        CATransaction.commit()
    }

    /// Um retângulo do desenho em pontos daqui (em árabe, do outro lado).
    func place(_ box: CGRect) -> CGRect {
        let width = box.width * unit, x = box.minX * unit
        return CGRect(x: rtl ? bounds.width - x - width : x, y: box.minY * unit, width: width, height: box.height * unit)
    }

    func place(_ box: SceneBox) -> CGRect { place(CGRect(x: box.x, y: box.y, width: box.width, height: box.height)) }

    /// [still]: nada se mexe, e as letras ficam num píxel certo.
    func show(_ scene: ListScene, still: Bool) {
        quietly {
            isHidden = scene.picture == nil && scene.sprites.isEmpty
            guard !isHidden else { return clear() }
            alpha = CGFloat(scene.alpha)
            edges(scene.picture)
            light(scene.around)
            free.frame = bounds
            things(scene, still)
        }
    }

    private func clear() {
        for layer in sprites.values { put(away: layer) }
        sprites.removeAll()
    }

    /// A luz, a meio da margem do lado da lista. (Acaba antes da imagem.)
    private func light(_ seen: Double) {
        glow.opacity = Float(seen)
        let wide = CGFloat(BesideGlow.wide) * unit
        glow.frame = CGRect(x: rtl ? bounds.width - wide : 0, y: 0, width: wide, height: bounds.height)
        glow.startPoint = CGPoint(x: rtl ? 1 : 0, y: 0.5)
        glow.endPoint = CGPoint(x: rtl ? 0 : 1, y: 0.5 + wide / max(1, bounds.height))
    }

    /// A imagem do canal encolhida: os quatro cantos dela, em preto, por cima do vídeo.
    private func edges(_ box: SceneBox?) {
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
            for (part, shown) in picture(sprite).enumerated() where shown.alpha > 0.004 {
                let key = Key(kind: sprite.kind, index: sprite.index, part: part)
                let layer: CALayer
                if let known = left.removeValue(forKey: key) {
                    layer = known
                } else {
                    layer = spare.popLast() ?? CALayer()
                    sprites[key] = layer
                    free.addSublayer(layer)
                }
                if layer.contents == nil || (layer.contents as! CGImage) !== shown.picture.image {
                    layer.contents = shown.picture.image
                    layer.minificationFilter = .trilinear
                }
                layer.opacity = Float(min(sprite.alpha, 1) * Double(shown.alpha))
                layer.frame = spot(sprite, shown, still)
            }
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

    // MARK: A linha escolhida, para o menu que sai dela

    /// A linha em que se está, tal como está pintada: onde (em pontos, a contar do canto do ecrã), os cantos dela, o logótipo, e uma imagem dela.
    struct Piece {
        var box = CGRect.zero, round: CGFloat = 0
        var logo: CGRect?, logoRound: CGFloat = 0
        var image: UIImage?
    }

    /// A da linha [index] de uma cena. [picture]: com a imagem.
    func piece(_ scene: ListScene, _ index: Int, picture: Bool) -> Piece? {
        let here = scene.sprites.filter { $0.index == index }
        var piece = Piece(), box = CGRect.zero
        if let logo = here.first(where: { $0.kind == .tile }) {
            let wide = BesideSize.tileWidth * logo.scale, high = BesideSize.tileHeight * logo.scale, place = CGRect(x: logo.x - wide / 2, y: logo.y - high / 2, width: wide, height: high)
            piece.logo = self.place(place)
            piece.logoRound = CGFloat(BesideSize.tileRadius * logo.scale) * unit
            box = CGRect(x: place.minX - 14, y: place.minY - 14, width: CGFloat(BesideSize.nameLeft + BesideSize.nameWidth) - place.minX + 28, height: CGFloat(high) + 28)
            piece.round = piece.logoRound + 14 * unit
        } else {
            // (Só o nome, com uma folga à volta.)
            guard let name = here.first(where: { $0.kind == .rowName }) else { return nil }
            box = CGRect(x: name.x - 20, y: name.y - 32, width: BesideSize.rowNameWidth + 40, height: 64)
            piece.round = 24 * unit
        }
        piece.box = place(box)
        if picture {
            let corner = piece.box.origin
            piece.image = UIGraphicsImageRenderer(size: piece.box.size).image { _ in
                _ = drawHierarchy(in: CGRect(x: -corner.x, y: -corner.y, width: bounds.width, height: bounds.height), afterScreenUpdates: false)
            }
        }
        return piece
    }
}
