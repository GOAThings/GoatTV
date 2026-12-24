import CoreGraphics
import Foundation

/// As cores do canal, tiradas da última imagem dele (o ChannelLook do Windows, com as mesmas contas): ela mesma, muito desfocada e
/// escura, por trás de tudo; as folhas no mesmo tom; e a cor mais viva nos destaques. Só contas numa imagem minúscula: aumentada
/// até à janela, já vem desfocada, e desenhá-la não custa nada.
enum ChannelLook {
    private static let width = 48, height = 27
    /// Quanto da imagem se vê por trás dos ecrãs (o resto é o fundo).
    private static let shown = 0.46
    private static let hues = 24, radius = 3

    /// Fora da thread principal.
    static func of(_ picture: CGImage) -> (look: Look, picture: CGImage)? {
        guard var pixels = shrink(picture) else { return nil }
        let n = Double(pixels.count)
        let mean = pixels.reduce(Tone(0, 0, 0)) { Tone($0.red + $1.red / n, $0.green + $1.green / n, $0.blue + $1.blue / n) }
        let tone = Hsl(mean), calm = min(tone.saturation, 0.42)
        let background = Hsl(tone.hue, calm, 0.062).tone
        let look = Look(background: background, sheet: Hsl(tone.hue, calm * 0.8, 0.115).tone, balloon: Hsl(tone.hue, calm * 0.75, 0.15).tone,
                        text: Tone(0xF7F6F7), accent: vivid(pixels), onAccent: Tone(0x111114), plate: Hsl(tone.hue, calm * 0.6, 0.19).tone)
        for _ in 0..<3 { blur(&pixels) }
        // Já por cima do fundo, para se desenhar de uma só vez.
        guard let baked = image(pixels.map { background.under($0, shown) }) else { return nil }
        return (look, baked)
    }

    /// A cor mais viva da imagem, clara para se ver no escuro; branco numa imagem sem cor.
    private static func vivid(_ pixels: [Tone]) -> [Tone] {
        var weight = [Double](repeating: 0, count: hues)
        for p in pixels {
            let c = Hsl(p)
            weight[min(hues - 1, Int(c.hue / 360 * Double(hues)))] += c.saturation * c.saturation * max(0, 1 - abs(c.lightness - 0.5) * 1.6)
        }
        guard let best = weight.indices.max(by: { weight[$0] < weight[$1] }), weight[best] >= Double(pixels.count) * 0.004 else { return Look.graphite.accent }
        let hue = (Double(best) + 0.5) * 360 / Double(hues)
        return [Hsl(hue, 0.78, 0.72).tone, Hsl((hue + 26).truncatingRemainder(dividingBy: 360), 0.80, 0.74).tone]
    }

    /// Desfoca de lado e depois ao alto (nas bordas repete-se a última).
    private static func blur(_ pixels: inout [Tone]) {
        for (dx, dy) in [(1, 0), (0, 1)] {
            let from = pixels
            for y in 0..<height {
                for x in 0..<width {
                    var sum = Tone(0, 0, 0)
                    for d in -radius...radius {
                        let p = from[min(height - 1, max(0, y + d * dy)) * width + min(width - 1, max(0, x + d * dx))]
                        sum = Tone(sum.red + p.red, sum.green + p.green, sum.blue + p.blue)
                    }
                    let n = Double(2 * radius + 1)
                    pixels[y * width + x] = Tone(sum.red / n, sum.green / n, sum.blue / n)
                }
            }
        }
    }

    private static func context(_ width: Int, _ height: Int, _ data: UnsafeMutableRawPointer? = nil) -> CGContext? {
        CGContext(data: data, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                  bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
    }

    /// A metade de cada vez: de uma só vez perdiam-se linhas, e as cores tremiam de imagem para imagem.
    private static func shrink(_ picture: CGImage) -> [Tone]? {
        var image = picture
        while image.width / 2 > width, let half = draw(image, image.width / 2, max(1, image.height / 2)) { image = half }
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let drawn = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard let c = context(width, height, buffer.baseAddress) else { return false }
            c.interpolationQuality = .medium
            c.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drawn else { return nil }
        return stride(from: 0, to: bytes.count, by: 4).map { Tone(Double(bytes[$0]) / 255, Double(bytes[$0 + 1]) / 255, Double(bytes[$0 + 2]) / 255) }
    }

    private static func draw(_ image: CGImage, _ width: Int, _ height: Int) -> CGImage? {
        guard let c = context(width, height) else { return nil }
        c.interpolationQuality = .medium
        c.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        return c.makeImage()
    }

    private static func image(_ pixels: [Tone]) -> CGImage? {
        guard let c = context(width, height), let data = c.data?.assumingMemoryBound(to: UInt8.self) else { return nil }
        func byte(_ v: Double) -> UInt8 { UInt8(min(255, max(0, (v * 255).rounded()))) }
        for (i, p) in pixels.enumerated() {
            (data[i * 4], data[i * 4 + 1], data[i * 4 + 2], data[i * 4 + 3]) = (byte(p.red), byte(p.green), byte(p.blue), 255)
        }
        return c.makeImage()
    }
}

/// Uma cor pela tonalidade (em graus), a saturação e a luz.
private struct Hsl {
    let hue, saturation, lightness: Double

    init(_ hue: Double, _ saturation: Double, _ lightness: Double) { (self.hue, self.saturation, self.lightness) = (hue, saturation, lightness) }

    init(_ t: Tone) {
        let high = max(t.red, t.green, t.blue), low = min(t.red, t.green, t.blue), d = high - low
        lightness = (high + low) / 2
        guard d > 0.0001 else { (hue, saturation) = (0, 0); return }
        let turn = high == t.red ? ((t.green - t.blue) / d + 6).truncatingRemainder(dividingBy: 6)
            : (high == t.green ? (t.blue - t.red) / d + 2 : (t.red - t.green) / d + 4)
        hue = min(360, max(0, turn * 60))
        saturation = min(1, d / max(0.0001, 1 - abs(2 * lightness - 1)))
    }

    var tone: Tone {
        let c = (1 - abs(2 * lightness - 1)) * saturation, h = hue / 60
        let x = c * (1 - abs(h.truncatingRemainder(dividingBy: 2) - 1)), m = lightness - c / 2
        let rgb: (Double, Double, Double)
        switch Int(h) % 6 {
        case 0: rgb = (c, x, 0)
        case 1: rgb = (x, c, 0)
        case 2: rgb = (0, c, x)
        case 3: rgb = (0, x, c)
        case 4: rgb = (x, 0, c)
        default: rgb = (c, 0, x)
        }
        return Tone(rgb.0 + m, rgb.1 + m, rgb.2 + m)
    }
}
