import GoatCore
import SwiftUI
import UIKit

/// Uma imagem já pintada das listas de canais novas, com o tamanho do que lá está (pontos), sem a margem à volta.
struct ListPicture: @unchecked Sendable {
    /// A margem, para as letras que saem um pouco da linha (pontos).
    static let pad: CGFloat = 4

    let image: CGImage
    let size: CGSize
}

/// O que se diz de um canal.
struct ListChannelText: Equatable, Sendable {
    var name: String
    var number: String?
    var programme: String?
    /// "24 min left", e só o tempo ("24 min"); nada sem guia.
    var left: String?
    var minutes: String?
    /// Quanto do programa já passou (0 a 1).
    var done = 0.0
    var favorite = false
    var locked = false
    var live = false
    /// Modo TV Pro: a melhor qualidade que ele tem.
    var quality: String?
}

/// Uma linha de palavras: um grupo, uma lista de canais, uma opção, ou (na lista da ilha) um botão.
struct ListRow: Equatable, Sendable {
    enum Lock: Sendable { case none, closed, open }

    let id: String
    let name: String
    /// O que se diz no fim da linha ("21"), e por baixo do nome quando ele cresce ("21 channels").
    var end: String?
    var more: String?
    /// O símbolo no lugar do mosaico.
    var icon = "list.bullet"
    var lock = Lock.none
    var check = false
}

/// Pinta as imagens das listas novas, com as medidas do desenho do Android (ver ListWords.kt e ListPieces.kt) em [unit] pontos. Não toca em nada do ecrã:
/// pode-se usar fora da thread principal.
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

    // MARK: As palavras de um canal

    /// Na gota da ilha ao lado: o nome, o que está a dar, e a barra com o que falta.
    func drop(_ info: ListChannelText) -> ListPicture? {
        let most = CGFloat(ListDriver.dropWords) * unit
        let name = title(info, 26, 700, 31, -0.7, most: most)
        let programme = info.programme.map { line($0, 18, 500, 23, -0.15, color: Self.white(0.80), most: most) }
        let left = info.left.map { line($0, 15.5, 500, 19, color: Self.white(0.62), digits: true) }
        let gap = 13 * unit * text, apart = 9 * unit * text
        var width = name.width, second: CGFloat = 0, third: CGFloat = 0
        if let programme {
            width = max(width, programme.size.width)
            second = programme.size.height + unit
        }
        if let left {
            width = max(width, 150 * unit + gap + left.size.width)
            third = left.size.height + apart
        }
        return picture(CGSize(width: width, height: name.height + second + third)) { context in
            draw(name, info, context, all: width)
            put(programme, 0, name.height + unit, all: width)
            guard let left else { return }
            let top = name.height + second + apart, long = width - left.size.width - gap
            bar(context, CGRect(x: rtl ? width - long : 0, y: top + left.size.height / 2 - 2 * unit, width: long, height: 4 * unit), info.done)
            put(left, width - left.size.width, top, all: width)
        }
    }

    /// Uma linha da lista na ilha: o nome e o programa, e no fim quanto falta com um anel do que já passou.
    func strip(_ info: ListChannelText) -> ListPicture? {
        let width = CGFloat(ListDriver.lineWidth) * unit, edge = CGFloat(ListDriver.lineEnd) * unit, side = 29 * unit
        let left = info.minutes.map { line($0, 16, 500, 20, color: Self.white(0.66), digits: true) }
        var most = width - edge
        if let left { most -= left.size.width + 30 * unit + side }
        let name = title(info, 21, 670, 26, -0.5, most: most)
        let programme = info.programme.map { line($0, 16.5, 450, 21, color: Self.white(0.66), most: most) }
        let height = name.height + (programme?.size.height ?? 0)
        return picture(CGSize(width: width, height: height)) { context in
            draw(name, info, context, all: width)
            put(programme, 0, name.height, all: width)
            guard let left else { return }
            ring(context, CGPoint(x: rtl ? edge + side / 2 : width - edge - side / 2, y: height / 2), side, info.done)
            put(left, width - edge - side - 12 * unit - left.size.width, (height - left.size.height) / 2, all: width)
        }
    }

    private func ring(_ context: CGContext, _ centre: CGPoint, _ side: CGFloat, _ done: Double) {
        let wide = side * 0.12, radius = (side - wide) / 2
        context.setLineWidth(wide)
        context.setStrokeColor(Self.white(0.20).cgColor)
        context.strokeEllipse(in: CGRect(x: centre.x - radius, y: centre.y - radius, width: 2 * radius, height: 2 * radius))
        guard done > 0 else { return }
        let turn = 2 * CGFloat.pi * CGFloat(min(done, 1)), start = -CGFloat.pi / 2
        let arc = UIBezierPath(arcCenter: centre, radius: radius, startAngle: start, endAngle: rtl ? start - turn : start + turn, clockwise: !rtl)
        arc.lineWidth = wide
        arc.lineCapStyle = .round
        accent.setStroke()
        arc.stroke()
    }

    /// Um nome que cresce quando é o escolhido: pintado nos dois tamanhos em que fica parado ([fits]: aquele com que cabe quando é o escolhido).
    struct Name: Sendable {
        let small: ListPicture
        let big: ListPicture
        let fits: CGFloat
    }

    func name(_ info: ListChannelText) -> Name? { grown(info, room: CGFloat(ListDriver.nameWidth) * unit, row: nil) }

    func rowName(_ row: ListRow) -> Name? {
        var room = CGFloat(ListDriver.rowNameWidth)
        if row.lock != .none { room -= 40 }
        if row.check { room -= 44 }
        return grown(ListChannelText(name: row.name), room: room * unit, row: row)
    }

    private func grown(_ info: ListChannelText, room: CGFloat, row: ListRow?) -> Name? {
        let least = CGFloat(ListDriver.smallName)
        let name = title(info, 31, 660, 40, -0.9, most: room / least)
        let fits = max(min(1, room / name.width), least)
        // Os sinais de um grupo a seguir ao nome: o cadeado, e a lista que está a uso.
        var signs: CGFloat = 0
        if let row, row.lock != .none { signs += 36 * unit }
        if let row, row.check { signs += 40 * unit }
        let size = CGSize(width: name.width + signs, height: name.height)
        let paint: (CGContext) -> Void = { context in
            draw(name, info, context, all: size.width)
            guard let row else { return }
            var at = name.width + 14 * unit
            func sign(_ symbolName: String, _ side: CGFloat) {
                symbol(symbolName, side, rtl ? size.width - at - side / 2 : at + side / 2, name.height / 2, Self.white(0.74))
                at += side + 14 * unit
            }
            if row.lock != .none { sign(row.lock == .open ? "lock.open.fill" : "lock.fill", 22 * unit) }
            if row.check { sign("checkmark", 26 * unit) }
        }
        guard let small = picture(size, scale: least, paint), let big = picture(size, scale: fits, paint) else { return nil }
        return Name(small: small, big: big, fits: fits)
    }

    /// Por baixo desse nome: o que está a dar e a barra com o que falta.
    func more(_ info: ListChannelText) -> ListPicture? {
        let width = CGFloat(ListDriver.nameWidth) * unit
        let programme = info.programme.map { line($0, 18, 470, 23, -0.15, color: Self.white(0.82), most: width) }
        let left = info.left.map { line($0, 15.5, 500, 19, color: Self.white(0.62), digits: true) }
        var top: CGFloat = 0
        if let programme { top = programme.size.height + 9 * unit * text }
        let height = top + (left?.size.height ?? 0)
        guard height > 0 else { return nil }
        return picture(CGSize(width: width, height: height)) { context in
            put(programme, 0, 0, all: width)
            guard let left else { return }
            let long = 150 * unit
            bar(context, CGRect(x: rtl ? width - long : 0, y: top + left.size.height / 2 - 2 * unit, width: long, height: 4 * unit), info.done)
            put(left, long + 13 * unit, top, all: width)
        }
    }

    // MARK: As linhas de palavras

    /// Na cápsula: o nome, os sinais, e no fim quantos canais tem.
    func row(_ row: ListRow) -> ListPicture? {
        let width = CGFloat(ListDriver.rowWidth) * unit
        let end = row.end.map { line($0, 15.5, 500, 20, color: Self.white(0.70), digits: true) }
        var taken: CGFloat = 0
        if let end { taken = end.size.width + 12 * unit }
        let signs = (row.lock == .none ? 0 : 26 * unit) + (row.check ? 28 * unit : 0)
        let name = line(row.name, 22, 600, 28, -0.45, most: width - taken - 2 * unit - signs)
        let height = name.size.height
        return picture(CGSize(width: width, height: height)) { _ in
            put(name, 0, 0, all: width)
            if let end { put(end, width - end.size.width, (height - end.size.height) / 2, all: width) }
            marks(row, from: width - taken, middle: height / 2, all: width, lock: 17, check: 20, gap: 9, lockFirst: true)
        }
    }

    /// Na linha da ilha: o nome, e por baixo quantos canais tem.
    func rowStrip(_ row: ListRow) -> ListPicture? {
        let width = CGFloat(ListDriver.lineWidth) * unit, edge = CGFloat(ListDriver.lineEnd) * unit
        let signs = (row.lock == .none ? 0 : 40 * unit) + (row.check ? 44 * unit : 0)
        let name = line(row.name, 21, 670, 26, -0.5, most: width - edge - signs)
        let more = row.more.map { line($0, 16.5, 450, 21, color: Self.white(0.66), digits: true, most: width - edge) }
        let height = name.size.height + (more?.size.height ?? 0)
        return picture(CGSize(width: width, height: height)) { _ in
            put(name, 0, 0, all: width)
            put(more, 0, name.size.height, all: width)
            marks(row, from: width - edge - 4 * unit, middle: height / 2, all: width, lock: 20, check: 24, gap: 14, lockFirst: false)
        }
    }

    /// O cadeado e o visto de uma linha, para trás a partir de [from].
    private func marks(_ row: ListRow, from: CGFloat, middle: CGFloat, all: CGFloat, lock: CGFloat, check: CGFloat, gap: CGFloat, lockFirst: Bool) {
        var at = from
        func mark(_ name: String, _ size: CGFloat) {
            let side = size * unit
            at -= side
            symbol(name, side, rtl ? all - at - side / 2 : at + side / 2, middle, Self.white(0.80))
            at -= gap * unit
        }
        let padlock = row.lock == .open ? "lock.open.fill" : "lock.fill"
        if lockFirst, row.lock != .none { mark(padlock, lock) }
        if row.check { mark("checkmark", check) }
        if !lockFirst, row.lock != .none { mark(padlock, lock) }
    }

    func rowMore(_ row: ListRow) -> ListPicture? {
        guard let more = row.more else { return nil }
        return only(line(more, 18, 470, 23, -0.15, color: Self.white(0.82), digits: true, most: CGFloat(ListDriver.rowNameWidth) * unit))
    }

    private func only(_ line: Line) -> ListPicture? { picture(line.size) { _ in line.draw(0, 0) } }
    func caption(_ string: String) -> ListPicture? { only(line(string, 16, 600, 20, -0.2, most: 292 * unit)) }
    func heading(_ string: String) -> ListPicture? { only(line(string, 16, 600, 20, most: 272 * unit)) }
    func hint(_ string: String) -> ListPicture? { only(line(string, 14.5, 500, 18, most: 272 * unit, lines: 2)) }

    // MARK: Mosaicos

    /// O mosaico de um canal ([logo]: nil sem logótipo) no maior tamanho a que chega; com os logótipos desligados ([logos]), o nome no lugar dele.
    func tile(_ style: String, logo: CGImage?, name: String, logos: Bool) -> ListPicture? {
        let tile = logo.flatMap(Self.measure)
        return box(style, color: tile?.color ?? LogoTile.graphite) { context, size, k in
            if let logo, let tile { return draw(logo, tile, context, size) }
            // (Os mosaicos não crescem com o tamanho do texto.)
            let k = k / text, room = size.width * 0.84
            let words = logos
                ? line(LogoTile.initials(name), 25 * k, 700, 28 * k, -0.4, color: Self.white(0.90), middle: true)
                : line(name, 15.5 * k, 600, 18 * k, -0.2, color: Self.white(0.94), most: room, lines: 2, middle: true)
            // As iniciais que não cabem encolhem.
            let fit = min(1, room / max(words.size.width, 1))
            context.translateBy(x: (size.width - words.size.width * fit) / 2, y: (size.height - words.size.height * fit) / 2)
            context.scaleBy(x: fit, y: fit)
            words.draw(0, 0)
        }
    }

    /// O de um grupo, com um símbolo.
    func rowTile(_ style: String, _ icon: String) -> ListPicture? {
        box(style, color: LogoTile.graphite) { _, size, _ in symbol(icon, 26 * unit, size.width / 2, size.height / 2, Self.white(0.92)) }
    }

    /// Um botão redondo: branco com o símbolo escuro quando é o escolhido.
    func button(_ icon: String, on: Bool) -> ListPicture? {
        let side = 50 * unit
        return picture(CGSize(width: side, height: side)) { context in
            Self.white(on ? 1 : 0.13).setFill()
            context.fillEllipse(in: CGRect(x: 0, y: 0, width: side, height: side))
            symbol(icon, 25 * unit, side / 2, side / 2, on ? Self.dark : Self.white(0.88))
        }
    }

    /// O ponto do canal que está a dar.
    func dot() -> ListPicture? {
        let side = 6.4 * unit
        return picture(CGSize(width: side, height: side)) { context in
            Self.live.setFill()
            context.fillEllipse(in: CGRect(x: 0, y: 0, width: side, height: side))
        }
    }

    private func box(_ style: String, color: Int, _ paint: (CGContext, CGSize, CGFloat) -> Void) -> ListPicture? {
        let shape = ListDriver.tile(style), k = CGFloat(shape.largest), round = CGFloat(shape.radius) * unit * k
        let size = CGSize(width: CGFloat(shape.width) * unit * k, height: CGFloat(shape.height) * unit * k)
        return picture(size) { context in
            context.saveGState()
            UIBezierPath(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: round).addClip()
            UIColor(red: CGFloat(color >> 16 & 255) / 255, green: CGFloat(color >> 8 & 255) / 255, blue: CGFloat(color & 255) / 255, alpha: 1).setFill()
            context.fill(CGRect(origin: .zero, size: size))
            paint(context, size, k)
            context.restoreGState()
            let edge = UIBezierPath(roundedRect: CGRect(origin: .zero, size: size).insetBy(dx: unit / 2, dy: unit / 2), cornerRadius: round - unit / 2)
            edge.lineWidth = unit
            Self.white(0.10).setStroke()
            edge.stroke()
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

    // MARK: As peças

    /// O escurecer do ecrã: uma tira de um píxel, que se estica ([tall]: ao alto). [stops]: em cada sítio (0 a 1), quanto escurece.
    static func shade(_ stops: [(CGFloat, CGFloat)], tall: Bool) -> CGImage? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = false
        let size = tall ? CGSize(width: 1, height: 256) : CGSize(width: 256, height: 1)
        return UIGraphicsImageRenderer(size: size, format: format).image { renderer in
            let colors = stops.map { UIColor(red: 0.016, green: 0.02, blue: 0.031, alpha: $0.1).cgColor }, places = stops.map { $0.0 }
            guard let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors as CFArray, locations: places) else { return }
            renderer.cgContext.drawLinearGradient(gradient, start: .zero, end: tall ? CGPoint(x: 0, y: 256) : CGPoint(x: 256, y: 0), options: [])
        }.cgImage
    }

    /// Até onde chega uma sombra, para fora da forma.
    var shadowReach: CGFloat { 44 * unit }

    /// A sombra de uma forma preta com cantos de [radius] pontos; estica-se pelo meio.
    func shadow(_ radius: CGFloat) -> CGImage? {
        let reach = shadowReach, side = (2 * (radius + reach)).rounded() + 2
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = false
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { renderer in
            let form = UIBezierPath(roundedRect: CGRect(x: reach, y: reach, width: side - 2 * reach, height: side - 2 * reach), cornerRadius: radius)
            renderer.cgContext.setShadow(offset: CGSize(width: 0, height: 14 * unit), blur: 38 * unit, color: UIColor(white: 0, alpha: 0.46).cgColor)
            UIColor.black.setFill()
            form.fill()
        }.cgImage
    }

    /// A ponta de cima da cápsula: preta na ponta, até nada em baixo.
    static func cap(_ width: CGFloat, _ height: CGFloat) -> CGImage? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = false
        return UIGraphicsImageRenderer(size: CGSize(width: width, height: height), format: format).image { renderer in
            UIBezierPath(roundedRect: CGRect(x: 0, y: 0, width: width, height: height + width), cornerRadius: width / 2).addClip()
            let colors = [UIColor.black.cgColor, UIColor.black.cgColor, UIColor(white: 0, alpha: 0).cgColor]
            guard let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors as CFArray, locations: [0, 0.216, 1]) else { return }
            renderer.cgContext.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: 0, y: height), options: [])
        }.cgImage
    }
}
