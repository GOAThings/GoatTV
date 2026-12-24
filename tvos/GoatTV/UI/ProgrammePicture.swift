import GoatCore
import ImageIO
import SwiftUI
import UIKit

/// A imagem que o guia traz de um programa, num cartão deitado de [size]: uma cena enche-o; um cartaz fica inteiro ao meio,
/// por cima de uma cópia dele desfocada. A forma verdadeira da imagem é a da regra partilhada com o Android (ProgrammeImage).
/// [onMissing]: não se conseguiu ir buscar (quem chama põe outra coisa).
struct ProgrammePicture: View {
    let url: URL
    /// Ver ProgrammeImage.isFilm.
    let film: Bool
    let size: CGSize
    var onMissing: () -> Void = {}
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            // Até chegar não se mostra nada (a que já está em memória aparece logo).
            if let image = image ?? PictureStore.cached(url, for: size) {
                let ratio = CGFloat(ProgrammeImage.ratio(width: Int(image.size.width), height: Int(image.size.height), film: film))
                if ratio < 1 {
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFill()
                        .frame(width: size.width, height: size.height)
                        .clipped()
                        .blur(radius: 24, opaque: true)
                        .overlay(Color.black.opacity(0.45))
                    Image(uiImage: image).resizable().frame(width: size.height * ratio, height: size.height)
                } else {
                    let height = max(size.height, size.width / ratio)
                    Image(uiImage: image).resizable().frame(width: height * ratio, height: height)
                }
            }
        }
        .frame(width: size.width, height: size.height)
        .clipped()
        .task(id: url) {
            image = nil
            let found = await PictureStore.load(url, for: size)
            guard !Task.isCancelled else { return }
            if let found { image = found } else { onMissing() }
        }
    }
}

/// As imagens dos programas, já do tamanho do cartão: leem-se e encolhem-se fora da thread principal (há guias que mandam
/// fotografias de vários megapíxeis) e ficam em memória enquanto couberem.
@MainActor
enum PictureStore {
    private static let memory: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.totalCostLimit = 24 * 1024 * 1024
        return cache
    }()

    /// O lado maior, em píxeis: chega para encher o cartão mesmo com uma imagem ao alto.
    private static func side(_ size: CGSize) -> Int { Int(max(size.width, size.height) * 1.3 * UIScreen.main.scale) }

    private static func key(_ url: URL, _ pixels: Int) -> NSString { "\(pixels)|\(url.absoluteString)" as NSString }

    static func cached(_ url: URL, for size: CGSize) -> UIImage? { memory.object(forKey: key(url, side(size))) }

    static func load(_ url: URL, for size: CGSize) async -> UIImage? {
        let pixels = side(size)
        let name = key(url, pixels)
        if let known = memory.object(forKey: name) { return known }
        guard let (data, response) = try? await URLSession.shared.data(from: url),
              (response as? HTTPURLResponse).map({ (200..<300).contains($0.statusCode) }) ?? true else { return nil }
        let made = await Task.detached(priority: .userInitiated) { shrink(data, side: pixels) }.value
        if let made { memory.setObject(made, forKey: name, cost: Int(made.size.width * made.size.height * 4)) }
        return made
    }

    nonisolated private static func shrink(_ data: Data, side: Int) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            // Descodificada já aqui, e não ao desenhar.
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: side,
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary).map { UIImage(cgImage: $0) }
    }
}
