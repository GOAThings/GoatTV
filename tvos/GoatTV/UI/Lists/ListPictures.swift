import GoatCore
import SwiftUI
import UIKit

/// O que se diz de um canal.
struct ListChannelText: Equatable, Sendable {
    var name: String
    var number: String?
    var programme: String?
    /// "24 min left"; nada sem guia.
    var left: String?
    /// Quanto do programa já passou (0 a 1).
    var done = 0.0
    var favorite = false
    var locked = false
    var live = false
    /// Modo TV Pro: a melhor qualidade que ele tem.
    var quality: String?
}

/// Uma linha de palavras: um grupo, uma lista de canais ou uma opção.
struct ListRow: Equatable, Sendable {
    enum Lock: Sendable { case none, closed, open }

    let id: String
    let name: String
    /// O que se diz por baixo do nome quando ele cresce ("21 channels").
    var more: String?
    var lock = Lock.none
    var check = false
}

/// Um atalho, à esquerda dos grupos. [about]: o que se diz dele por baixo da imagem.
struct ListShortcut: Equatable, Sendable {
    let id: String
    let name: String
    let icon: String
    var about: String?
}

/// O que uma linha do guia de um canal ou de uma página das definições tem no lugar do logótipo.
enum WheelTile: Hashable, @unchecked Sendable {
    /// Um símbolo numa placa; [brand]: nas cores da app.
    case sign(String, brand: Bool = false)
    case toggle(Bool)
    /// As duas pontas de uma cor.
    case colour(UIColor, UIColor)
    case logo(URL?, name: String)
    /// A imagem de um programa; sem ela, o logótipo do canal.
    case picture(URL, logo: URL?, name: String)
}

/// Uma linha do guia de um canal ou de uma página das definições.
struct WheelRow: Equatable, Sendable {
    let id: String
    var name: String
    /// Antes do nome, mais apagada: a hora de um programa.
    var number: String?
    /// Por baixo do nome, quando é a escolhida; e a barra, com quanto falta.
    var more: String?
    var left: String?
    var done = 0.0
    var tile: WheelTile?
    /// Os símbolos a seguir ao nome.
    var signs: [String] = []
    /// Já passou, ou não se pode escolher.
    var faint = false
}

/// As medidas e as cores com que se pinta: [unit], os pontos de uma medida do desenho (1280 na largura do ecrã); [pixels], os píxeis de cada ponto; [text],
/// quanto cresce a letra.
struct BesideLook: Equatable {
    var size = CGSize.zero
    var unit: CGFloat = 1.5
    var pixels: CGFloat = 1
    var text: CGFloat = 1
    var rtl = false
    var accent = ""
    var logos = true
    var still = false

    /// A largura e a altura do ecrã nas medidas do desenho.
    var wide: Double { Double(size.width / unit) }
    var high: Double { Double(size.height / unit) }
    /// O sítio da imagem do canal.
    var picture: BesidePicture { BesidePicture(wide: wide, high: high) }

    @MainActor var painter: ListPainter {
        ListPainter(unit: unit, pixels: pixels, text: text, rtl: rtl, accent: UIColor(Theme.accentStart(accent)), accentEnd: UIColor(Theme.accentEnd(accent)))
    }
}

/// Pinta as imagens da lista ao lado da imagem, com as medidas do desenho do Android (ver BesideText.kt) em [unit] pontos. Não toca em nada do ecrã: pode-se
/// usar fora da thread principal.
struct ListPainter: Sendable {
    /// Um ponto do desenho (1280 na largura do ecrã) em pontos daqui, e os píxeis de cada um destes.
    let unit: CGFloat
    let pixels: CGFloat
    /// Quanto cresce a letra (Definições → Aspeto → Tamanho do texto).
    let text: CGFloat
    let rtl: Bool
    /// As duas pontas da cor de destaque.
    let accent: UIColor
    let accentEnd: UIColor

    private static let gold = UIColor(red: 1, green: 0.784, blue: 0.239, alpha: 1)
    private static let live = UIColor(red: 0.949, green: 0.467, blue: 0.494, alpha: 1)
    private static let dark = UIColor(red: 0.043, green: 0.047, blue: 0.063, alpha: 1)
    /// A placa de um símbolo, e a de um mosaico que ainda não chegou.
    private static let plate = 0x1B1E26
    private static func white(_ alpha: CGFloat) -> UIColor { UIColor(white: 1, alpha: alpha) }

    // MARK: Letras

    /// Texto já medido (pontos).
    struct Line {
        let text: NSAttributedString
        let size: CGSize

        func draw(_ x: CGFloat, _ y: CGFloat) {
            text.draw(with: CGRect(x: x, y: y, width: size.width + 1, height: size.height), options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine], context: nil)
        }
    }

    /// [size], [height] e [tracking] nas medidas do desenho; [most]: a largura máxima, em pontos.
    private func line(_ string: String, _ size: CGFloat, _ weight: CGFloat, _ height: CGFloat, _ tracking: CGFloat = 0, color: UIColor = .white,
                      digits: Bool = false, most: CGFloat = 100_000, lines: Int = 1, middle: Bool = false) -> Line {
        let k = unit * text
        let paragraph = NSMutableParagraphStyle()
        paragraph.lineBreakMode = lines == 1 ? .byTruncatingTail : .byWordWrapping
        paragraph.minimumLineHeight = height * k
        paragraph.maximumLineHeight = height * k
        paragraph.alignment = middle ? .center : (rtl ? .right : .left)
        let font = GoatFont.ui(size * k, weight: weight, digits: digits)
        let attributes: [NSAttributedString.Key: Any] = [
            .font: font,
            .foregroundColor: color,
            .kern: tracking * k,
            .paragraphStyle: paragraph,
            // As letras ficam a meio da linha, e não em baixo dela.
            .baselineOffset: (height * k - font.lineHeight) / 2,
        ]
        let words = NSAttributedString(string: string, attributes: attributes)
        let room = CGSize(width: lines == 1 ? 100_000 : most, height: 100_000)
        let needs = words.boundingRect(with: room, options: [.usesLineFragmentOrigin], context: nil).size
        let high = lines == 1 ? height * k : min(needs.height, height * k * CGFloat(lines))
        return Line(text: words, size: CGSize(width: min(needs.width.rounded(.up), most), height: high))
    }

    /// Desenha uma linha a [at] pontos do lado de onde se lê, num bloco com [all] de largura.
    private func put(_ line: Line?, _ at: CGFloat, _ y: CGFloat, all: CGFloat) {
        guard let line else { return }
        line.draw(rtl ? all - at - line.size.width : at, y)
    }

    /// Uma imagem com [size] pontos (e a margem à volta), pintada com [scale] de tamanho.
    private func picture(_ size: CGSize, scale: CGFloat = 1, _ paint: (CGContext) -> Void) -> ListPicture? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = pixels
        format.opaque = false
        let inside = CGSize(width: size.width * scale, height: size.height * scale), pad = ListPicture.pad
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: inside.width + 2 * pad, height: inside.height + 2 * pad), format: format)
        let image = renderer.image { renderer in
            renderer.cgContext.translateBy(x: pad, y: pad)
            renderer.cgContext.scaleBy(x: scale, y: scale)
            paint(renderer.cgContext)
        }
        guard let cg = image.cgImage else { return nil }
        return ListPicture(image: cg, size: inside)
    }

    /// Um símbolo do sistema de uma cor, num quadrado de [side] pontos com o meio em [x], [y].
    private func symbol(_ name: String, _ side: CGFloat, _ x: CGFloat, _ y: CGFloat, _ color: UIColor) {
        let look = UIImage.SymbolConfiguration(pointSize: side * 0.8, weight: .semibold)
        guard let image = UIImage(systemName: name, withConfiguration: look)?.withTintColor(color, renderingMode: .alwaysOriginal) else { return }
        let fit = min(side / image.size.width, side / image.size.height, 1)
        let size = CGSize(width: image.size.width * fit, height: image.size.height * fit)
        image.draw(in: CGRect(x: x - size.width / 2, y: y - size.height / 2, width: size.width, height: size.height))
    }

    /// O nome de um canal, com o número antes e os sinais depois. [k]: os sinais são os desenhados para uma letra de 26.
    private struct Title {
        let number: Line?
        let name: Line
        let quality: Line?
        let before: CGFloat
        let width: CGFloat
        let height: CGFloat
        let k: CGFloat
    }

    private func title(_ info: ListChannelText, _ size: CGFloat, _ weight: CGFloat, _ height: CGFloat, _ tracking: CGFloat, most: CGFloat) -> Title {
        let k = unit * text * size / 26
        let number = info.number.map { line($0, size, 500, height, tracking * 0.6, color: Self.white(0.46), digits: true) }
        let quality = info.quality.map { line($0, 12.5 * size / 26, 800, 15 * size / 26, 0.6, color: Self.white(0.74)) }
        var signs: CGFloat = 0
        if info.favorite { signs += 30 * k }
        if info.locked { signs += 28 * k }
        if let quality { signs += quality.size.width + 26 * k }
        if info.live { signs += 20 * k }
        var before: CGFloat = 0
        if let number { before = number.size.width + 11 * k }
        let name = line(info.name, size, weight, height, tracking, most: max(most - before - signs, 4.6 * size * unit))
        return Title(number: number, name: name, quality: quality, before: before, width: before + name.size.width + signs, height: name.size.height, k: k)
    }

    /// [all]: a largura do bloco em que está, a começar do lado de onde se lê.
    private func draw(_ title: Title, _ info: ListChannelText, _ context: CGContext, all: CGFloat) {
        let k = title.k, middle = title.height / 2
        func from(_ at: CGFloat, _ width: CGFloat) -> CGFloat { rtl ? all - at - width : at }
        put(title.number, 0, 0, all: all)
        put(title.name, title.before, 0, all: all)
        var at = title.before + title.name.size.width
        if info.favorite {
            symbol("star.fill", 21 * k, from(at + 9 * k, 21 * k) + 10.5 * k, middle, Self.gold)
            at += 30 * k
        }
        if info.locked {
            symbol("lock.fill", 19 * k, from(at + 9 * k, 19 * k) + 9.5 * k, middle, Self.white(0.74))
            at += 28 * k
        }
        if let quality = title.quality {
            let width = quality.size.width + 14 * k, height = quality.size.height + 5 * k, x = from(at + 12 * k, width)
            Self.white(0.41).setStroke()
            let frame = UIBezierPath(roundedRect: CGRect(x: x, y: middle - height / 2, width: width, height: height), cornerRadius: 6 * k)
            frame.lineWidth = 1.4 * unit
            frame.stroke()
            quality.draw(x + 7 * k, middle - quality.size.height / 2)
            at += width + 12 * k
        }
        if info.live {
            Self.live.setFill()
            context.fillEllipse(in: CGRect(x: from(at + 11 * k, 9 * k), y: middle - 4.5 * k, width: 9 * k, height: 9 * k))
        }
    }

    /// A barra do programa: o que já passou na cor de destaque.
    private func bar(_ context: CGContext, _ rect: CGRect, _ done: Double) {
        Self.white(0.20).setFill()
        UIBezierPath(roundedRect: rect, cornerRadius: rect.height / 2).fill()
        guard done > 0 else { return }
        let long = max(rect.height, rect.width * CGFloat(min(done, 1)))
        context.saveGState()
        UIBezierPath(roundedRect: CGRect(x: rtl ? rect.maxX - long : rect.minX, y: rect.minY, width: long, height: rect.height), cornerRadius: rect.height / 2).addClip()
        if let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [accent.cgColor, accentEnd.cgColor] as CFArray, locations: nil) {
            let start = CGPoint(x: rtl ? rect.maxX : rect.minX, y: 0), end = CGPoint(x: rtl ? rect.minX : rect.maxX, y: 0)
            context.drawLinearGradient(gradient, start: start, end: end, options: [])
        }
        context.restoreGState()
    }

    // MARK: As palavras de uma linha

    /// Um nome que cresce quando é o escolhido, pintado nos dois tamanhos em que fica parado: [least], e [fits], aquele com que cabe quando é o escolhido.
    struct Name: Sendable {
        let small: ListPicture
        let big: ListPicture
        var least = CGFloat(BesideSize.smallName)
        let fits: CGFloat
    }

    func name(_ info: ListChannelText) -> Name? { grown(info, room: CGFloat(BesideSize.nameWidth), signs: []) }

    func rowName(_ row: ListRow) -> Name? {
        var signs: [(String, CGFloat)] = []
        if row.lock != .none { signs.append((row.lock == .open ? "lock.open.fill" : "lock.fill", 22)) }
        if row.check { signs.append(("checkmark", 26)) }
        return grown(ListChannelText(name: row.name), room: CGFloat(BesideSize.rowNameWidth), signs: signs)
    }

    func name(_ row: WheelRow) -> Name? {
        grown(ListChannelText(name: row.name, number: row.number), room: CGFloat(row.tile == nil ? BesideSize.rowNameWidth : BesideSize.nameWidth), signs: row.signs.map { ($0, 22) })
    }

    /// [signs]: os símbolos a seguir ao nome, e o lado de cada um quando ele é o escolhido.
    private func grown(_ info: ListChannelText, room: CGFloat, signs: [(String, CGFloat)]) -> Name? {
        let least = CGFloat(BesideSize.smallName), after: CGFloat = signs.reduce(0) { $0 + $1.1 + 10 }
        let room = (room - (after == 0 ? 0 : after + 4)) * unit
        let name = title(info, 31, 660, 40, -0.9, most: room / least)
        let fits = max(min(1, room / name.width), least)
        let size = CGSize(width: name.width + (after == 0 ? 0 : after + 14) * unit, height: name.height)
        let paint: (CGContext) -> Void = { context in
            draw(name, info, context, all: size.width)
            var at = name.width + 14 * unit
            for (sign, side) in signs {
                let side = side * unit
                symbol(sign, side, rtl ? size.width - at - side / 2 : at + side / 2, name.height / 2, Self.white(0.74))
                at += side + 10 * unit
            }
        }
        guard let small = picture(size, scale: least, paint), let big = picture(size, scale: fits, paint) else { return nil }
        return Name(small: small, big: big, fits: fits)
    }

    /// O nome de um atalho: cresce um pouco.
    func shortcutName(_ name: String) -> Name? {
        let most: CGFloat = 1.2, line = self.line(name, 22, 660, 28, -0.4, most: CGFloat(BesideSize.shortcutWidth) / most * unit)
        guard let small = picture(line.size, { _ in line.draw(0, 0) }), let big = picture(line.size, scale: most, { _ in line.draw(0, 0) }) else { return nil }
        return Name(small: small, big: big, least: 1, fits: most)
    }

    /// Por baixo desse nome: o que está a dar e a barra com o que falta.
    func more(_ info: ListChannelText) -> ListPicture? { more(info.programme, info.left, info.done, room: CGFloat(BesideSize.nameWidth)) }
    func more(_ row: ListRow) -> ListPicture? { more(row.more, nil, 0, room: CGFloat(BesideSize.rowNameWidth)) }
    func more(_ row: WheelRow) -> ListPicture? { more(row.more, row.left, row.done, room: CGFloat(row.tile == nil ? BesideSize.rowNameWidth : BesideSize.nameWidth)) }

    private func more(_ text: String?, _ left: String?, _ done: Double, room: CGFloat) -> ListPicture? {
        let width = room * unit
        let first = text.map { line($0, 18, 470, 23, -0.15, color: Self.white(0.82), digits: true, most: width) }
        let left = left.map { line($0, 15.5, 500, 19, color: Self.white(0.62), digits: true) }
        var top: CGFloat = 0
        if let first { top = first.size.height + 9 * unit * self.text }
        let height = left.map { top + $0.size.height } ?? first?.size.height ?? 0
        guard height > 0 else { return nil }
        return picture(CGSize(width: width, height: height)) { context in
            put(first, 0, 0, all: width)
            guard let left else { return }
            let long = 150 * unit
            bar(context, CGRect(x: rtl ? width - long : 0, y: top + left.size.height / 2 - 2 * unit, width: long, height: 4 * unit), done)
            put(left, long + 13 * unit, top, all: width)
        }
    }

    private func only(_ line: Line) -> ListPicture? { picture(line.size) { _ in line.draw(0, 0) } }
    /// O título dos atalhos escolhidos nas definições.
    func own(_ string: String) -> ListPicture? { only(line(string, 15, 600, 19, most: 292 * unit)) }
    func heading(_ string: String) -> ListPicture? { only(line(string, 16, 600, 20, most: 272 * unit)) }
    func hint(_ string: String) -> ListPicture? { only(line(string, 14.5, 500, 18, most: 272 * unit, lines: 2)) }

    // MARK: Mosaicos

    /// O tamanho de um mosaico (medidas do desenho), e o maior a que chega.
    struct Shape: Sendable {
        var width = CGFloat(BesideSize.tileWidth), height = CGFloat(BesideSize.tileHeight), radius = CGFloat(BesideSize.tileRadius), largest = CGFloat(BesideSize.largest)

        /// Num canto da imagem de um programa.
        static let badge = Shape(width: 46, height: 32, radius: 9, largest: 1)
    }

    /// O mosaico de um canal, e a cor dele (0xRRGGBB).
    struct Tile: Sendable {
        let picture: ListPicture?
        let color: Int
    }

    /// O mosaico de um canal ([logo]: nil sem logótipo) no maior tamanho a que chega; com os logótipos desligados ([logos]), o nome no lugar dele.
    func tile(_ shape: Shape = Shape(), logo: CGImage?, name: String, logos: Bool) -> Tile {
        let tile = logo.flatMap(Self.measure), color = tile?.color ?? LogoTile.graphite
        let picture = box(shape, color: color) { context, size in
            let most = shape.largest * shape.width / CGFloat(BesideSize.tileWidth)
            if let logo, let tile { return draw(logo, tile, context, size) }
            // (Os mosaicos não crescem com o tamanho do texto.)
            let k = most / text, room = size.width * 0.84
            let words = logos
                ? line(LogoTile.initials(name), 25 * k, 700, 28 * k, -0.4, color: Self.white(0.90), middle: true)
                : line(name, 15.5 * k, 600, 18 * k, -0.2, color: Self.white(0.94), most: room, lines: 2, middle: true)
            // As iniciais que não cabem encolhem.
            let fit = min(1, room / max(words.size.width, 1))
            context.translateBy(x: (size.width - words.size.width * fit) / 2, y: (size.height - words.size.height * fit) / 2)
            context.scaleBy(x: fit, y: fit)
            words.draw(0, 0)
        }
        return Tile(picture: picture, color: color)
    }

    /// Um mosaico que não é de um canal nem de um programa.
    func plate(_ tile: WheelTile) -> ListPicture? {
        let k = CGFloat(BesideSize.largest) * unit
        switch tile {
        case .sign(let icon, let brand):
            return box(Shape(), color: Self.plate, edge: false) { context, size in
                if brand { gradient(context, CGRect(origin: .zero, size: size), accent, accentEnd) }
                symbol(icon, 27 * k, size.width / 2, size.height / 2, Self.white(0.92))
            }
        case .toggle(let on):
            return box(Shape(), color: Self.plate, edge: false) { context, size in
                let place = CGRect(x: size.width / 2 - 21 * k, y: size.height / 2 - 12 * k, width: 42 * k, height: 24 * k), round = place.height / 2, knob = round - 3 * k
                context.saveGState()
                UIBezierPath(roundedRect: place, cornerRadius: round).addClip()
                if on { gradient(context, place, accent, accentEnd) } else {
                    Self.white(0.22).setFill()
                    context.fill(place)
                }
                context.restoreGState()
                UIColor.white.setFill()
                context.fillEllipse(in: CGRect(x: (on != rtl ? place.maxX - round : place.minX + round) - knob, y: place.midY - knob, width: 2 * knob, height: 2 * knob))
            }
        case .colour(let start, let end):
            return box(Shape(), color: Self.plate, edge: false) { context, size in
                let dot = CGRect(x: size.width / 2 - 13 * k, y: size.height / 2 - 13 * k, width: 26 * k, height: 26 * k)
                context.addEllipse(in: dot)
                context.clip()
                gradient(context, dot, start, end)
            }
        default: return nil
        }
    }

    /// A imagem de um programa: enche o mosaico.
    func photo(_ image: CGImage) -> ListPicture? {
        box(Shape(), color: Self.plate, edge: false) { _, size in
            let wide = CGFloat(image.width), high = CGFloat(image.height), k = max(size.width / wide, size.height / high)
            UIImage(cgImage: image).draw(in: CGRect(x: (size.width - wide * k) / 2, y: (size.height - high * k) / 2, width: wide * k, height: high * k))
        }
    }

    /// O círculo de um atalho, no maior tamanho a que chega: branco com o símbolo escuro quando é o escolhido.
    func shortcut(_ icon: String, on: Bool) -> ListPicture? {
        let k = Self.shortcutMost * unit, side = CGFloat(BesideSize.shortcutSide) * k
        return picture(CGSize(width: side, height: side)) { context in
            Self.white(on ? 1 : 0.13).setFill()
            context.fillEllipse(in: CGRect(x: 0, y: 0, width: side, height: side))
            symbol(icon, 25 * k, side / 2, side / 2, on ? Self.dark : .white)
        }
    }

    static let shortcutMost: CGFloat = 1.12

    private func gradient(_ context: CGContext, _ rect: CGRect, _ start: UIColor, _ end: UIColor) {
        guard let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [start.cgColor, end.cgColor] as CFArray, locations: nil) else { return }
        context.drawLinearGradient(gradient, start: CGPoint(x: rect.minX, y: 0), end: CGPoint(x: rect.maxX, y: 0), options: [])
    }

    private func box(_ shape: Shape, color: Int, edge: Bool = true, _ paint: (CGContext, CGSize) -> Void) -> ListPicture? {
        let k = unit * shape.largest, round = shape.radius * k, size = CGSize(width: shape.width * k, height: shape.height * k)
        return picture(size) { context in
            context.saveGState()
            UIBezierPath(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: round).addClip()
            UIColor(red: CGFloat(color >> 16 & 255) / 255, green: CGFloat(color >> 8 & 255) / 255, blue: CGFloat(color & 255) / 255, alpha: 1).setFill()
            context.fill(CGRect(origin: .zero, size: size))
            paint(context, size)
            context.restoreGState()
            guard edge else { return }
            let line = UIBezierPath(roundedRect: CGRect(origin: .zero, size: size).insetBy(dx: unit / 2, dy: unit / 2), cornerRadius: round - unit / 2)
            line.lineWidth = unit
            Self.white(0.10).setStroke()
            line.stroke()
        }
    }

    private func draw(_ logo: CGImage, _ tile: LogoTile, _ context: CGContext, _ size: CGSize) {
        let wide = CGFloat(logo.width), high = CGFloat(logo.height)
        let part = CGRect(x: CGFloat(tile.left) * wide, y: CGFloat(tile.top) * high, width: CGFloat(tile.right - tile.left) * wide,
                          height: CGFloat(tile.bottom - tile.top) * high).integral
        guard part.width >= 1, part.height >= 1, let cut = logo.cropping(to: part) else { return }
        let across = size.width / part.width, down = size.height / part.height
        let scale = tile.ink == .cover ? max(across, down) : min(across * CGFloat(tile.room.width), down * CGFloat(tile.room.height))
        let w = part.width * scale, h = part.height * scale, place = CGRect(x: (size.width - w) / 2, y: (size.height - h) / 2, width: w, height: h)
        let image = UIImage(cgImage: cut)
        switch tile.ink {
        case .white: image.withTintColor(.white, renderingMode: .alwaysOriginal).draw(in: place)
        case .black: image.withTintColor(Self.dark, renderingMode: .alwaysOriginal).draw(in: place)
        default: image.draw(in: place)
        }
    }

    /// Uma cópia pequena basta para a regra partilhada decidir.
    private static func measure(_ logo: CGImage) -> LogoTile? {
        let k = min(1, CGFloat(LogoTile.sample) / CGFloat(max(logo.width, logo.height)))
        let width = max(1, Int((CGFloat(logo.width) * k).rounded())), height = max(1, Int((CGFloat(logo.height) * k).rounded()))
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let drawn = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                                          space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            context.interpolationQuality = .high
            context.draw(logo, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drawn else { return nil }
        // A regra quer a cor sem estar multiplicada pela transparência.
        var pixels = [UInt32](repeating: 0, count: width * height)
        for i in 0..<width * height {
            let alpha = UInt32(bytes[i * 4 + 3])
            guard alpha > 0 else { continue }
            let red = min(255, UInt32(bytes[i * 4]) * 255 / alpha)
            let green = min(255, UInt32(bytes[i * 4 + 1]) * 255 / alpha)
            let blue = min(255, UInt32(bytes[i * 4 + 2]) * 255 / alpha)
            pixels[i] = alpha << 24 | red << 16 | green << 8 | blue
        }
        return LogoTile.of(pixels, width: width, height: height)
    }

    /// Preto por fora de um quarto de círculo (o de cima à esquerda) com [radius] pontos: os cantos da imagem do canal.
    static func corner(_ radius: CGFloat) -> CGImage? {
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
