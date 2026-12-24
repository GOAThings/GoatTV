import AppKit
import ImageIO

/// As imagens que vêm da rede (os logótipos, as dos programas), lidas fora da thread principal e já do tamanho em que se mostram. As
/// que se viram há pouco ficam na memória: ao deslizar uma lista aparecem logo.
final class Pictures: @unchecked Sendable {
    static let shared = Pictures()

    private final class Held {
        let image: CGImage
        init(_ image: CGImage) { self.image = image }
    }

    private let held = NSCache<NSString, Held>()
    private let lock = NSLock()
    private var loading: [NSString: Task<CGImage?, Never>] = [:]
    /// As que não deram: não se pedem outra vez a cada linha que aparece.
    private var broken: [NSString: Date] = [:]

    private init() { held.totalCostLimit = 160 << 20 }

    private func key(_ url: URL, _ size: CGSize) -> NSString { "\(Int(max(size.width, size.height)))|\(url.absoluteString)" as NSString }

    /// Já na memória (sem esperar).
    func ready(_ url: URL, _ size: CGSize) -> CGImage? { held.object(forKey: key(url, size))?.image }

    func load(_ url: URL, _ size: CGSize) async -> CGImage? {
        let key = key(url, size)
        if let image = held.object(forKey: key)?.image { return image }
        let task: Task<CGImage?, Never>? = lock.withLock {
            if let known = loading[key] { return known }
            if let at = broken[key], Date().timeIntervalSince(at) < 300 { return nil }
            let new = Task.detached(priority: .utility) { [self] in
                let image = await Self.read(url, Int(max(size.width, size.height) * 2))
                if let image { held.setObject(Held(image), forKey: key, cost: image.bytesPerRow * image.height) }
                lock.withLock {
                    loading[key] = nil
                    broken[key] = image == nil ? Date() : nil
                }
                return image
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
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) ?? NSImage(data: data)?.cgImage(forProposedRect: nil, context: nil, hints: nil)
    }
}
