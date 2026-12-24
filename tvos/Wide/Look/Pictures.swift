import ImageIO
import SwiftUI

/// As imagens que vêm da rede (os logótipos, as dos programas), lidas fora da thread principal e já do tamanho em que se mostram. As
/// que se viram há pouco ficam na memória: ao deslizar uma lista aparecem logo.
final class Pictures: @unchecked Sendable {
    static let shared = Pictures()

    final class Picture: @unchecked Sendable {
        let image: CGImage
        /// Um logótipo escuro sem fundo dele: não se vê em cima do que é escuro.
        let dark: Bool

        init(_ image: CGImage) {
            self.image = image
            dark = Pictures.isDark(image)
        }
    }

    private let held = NSCache<NSString, Picture>()
    /// Só as pequenas, os logótipos: a última de cada um, em qualquer tamanho. Serve enquanto não chega a do tamanho certo.
    private let small = NSCache<NSString, Picture>()
    private let lock = NSLock()
    private var loading: [NSString: Task<Picture?, Never>] = [:]
    /// As que não deram: não se pedem outra vez a cada linha que aparece.
    private var broken: [NSString: Date] = [:]

    private init() { (held.totalCostLimit, small.totalCostLimit) = (160 << 20, 24 << 20) }

    private func key(_ url: URL, _ size: CGSize) -> NSString { "\(Int(max(size.width, size.height)))|\(url.absoluteString)" as NSString }

    /// Já na memória (sem esperar).
    func ready(_ url: URL, _ size: CGSize) -> Picture? { held.object(forKey: key(url, size)) }

    /// Um logótipo, noutro tamanho qualquer.
    func near(_ url: URL) -> Picture? { small.object(forKey: url.absoluteString as NSString) }

    func load(_ url: URL, _ size: CGSize) async -> Picture? {
        let key = key(url, size)
        if let picture = held.object(forKey: key) { return picture }
        let task: Task<Picture?, Never>? = lock.withLock {
            if let known = loading[key] { return known }
            if let at = broken[key], Date().timeIntervalSince(at) < 300 { return nil }
            // (Os logótipos vêm primeiro, também com um canal a gastar o processador.)
            let logo = max(size.width, size.height) < 200
            let new = Task.detached(priority: logo ? .userInitiated : .utility) { [self] in
                let picture = await Self.read(url, Int(max(size.width, size.height) * 2)).map(Picture.init)
                if let picture {
                    let cost = picture.image.bytesPerRow * picture.image.height
                    held.setObject(picture, forKey: key, cost: cost)
                    if logo { small.setObject(picture, forKey: url.absoluteString as NSString, cost: cost) }
                }
                lock.withLock {
                    loading[key] = nil
                    broken[key] = picture == nil ? Date() : nil
                }
                return picture
            }
            loading[key] = new
            return new
        }
        return await task?.value
    }

    /// [pixels]: o lado maior, nos píxeis de um ecrã Retina.
    private static func read(_ url: URL, _ pixels: Int) async -> CGImage? {
        guard let data = try? await URLSession.shared.data(from: url).0, let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let options: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: pixels,
                                        kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceShouldCacheImmediately: true]
        // (Um logótipo desenhado em linhas, SVG ou PDF, não é do ImageIO.)
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) ?? UIImage(data: data)?.cgImage
    }

    /// As contas do LogoTone (as da Apple TV e do Android), aqui na imagem que já se leu.
    private static func isDark(_ image: CGImage) -> Bool {
        guard ![.none, .noneSkipFirst, .noneSkipLast].contains(image.alphaInfo) else { return false }
        let side = 32
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        let drawn = pixels.withUnsafeMutableBytes { buffer -> Bool in
            guard let c = CGContext(data: buffer.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                                    space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            c.interpolationQuality = .medium
            c.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard drawn else { return false }
        var opaque = 0, light = 0.0
        for i in stride(from: 0, to: pixels.count, by: 4) where pixels[i + 3] >= 128 {
            opaque += 1
            // (As cores vêm multiplicadas pelo alfa.)
            let a = Double(pixels[i + 3]), r = Double(pixels[i]) / a, g = Double(pixels[i + 1]) / a, b = Double(pixels[i + 2]) / a
            light += (0.299 * r * r + 0.587 * g * g + 0.114 * b * b).squareRoot()
        }
        // (Quase tudo opaco: tem o fundo dele.)
        return opaque > 0 && opaque <= side * side * 85 / 100 && light / Double(opaque) < 0.38
    }
}
