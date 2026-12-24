import AppKit
import SwiftUI

// As imagens e o desenho com os nomes do UIKit (ver Views.swift).

typealias UIImage = NSImage
typealias UIColor = NSColor
typealias UIBezierPath = NSBezierPath

extension NSImage {
    convenience init(cgImage: CGImage) {
        self.init(cgImage: cgImage, size: CGSize(width: cgImage.width, height: cgImage.height))
    }

    var cgImage: CGImage? { cgImage(forProposedRect: nil, context: nil, hints: nil) }

    func pngData() -> Data? { encoded(.png, [:]) }

    func jpegData(compressionQuality: CGFloat) -> Data? { encoded(.jpeg, [.compressionFactor: compressionQuality]) }

    private func encoded(_ type: NSBitmapImageRep.FileType, _ options: [NSBitmapImageRep.PropertyKey: Any]) -> Data? {
        let picture: CGImage? = cgImage
        return picture.flatMap { NSBitmapImageRep(cgImage: $0).representation(using: type, properties: options) }
    }

    /// Uma cópia deste tamanho (em píxeis), já descodificada. Pode ser fora da thread principal.
    func preparingThumbnail(of size: CGSize) -> NSImage? {
        let picture: CGImage? = cgImage
        guard let picture, let context = CGContext(data: nil, width: Int(size.width), height: Int(size.height), bitsPerComponent: 8, bytesPerRow: 0,
                                                   space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        context.interpolationQuality = .high
        context.draw(picture, in: CGRect(origin: .zero, size: size))
        return context.makeImage().map { NSImage(cgImage: $0) }
    }

    /// A imagem já descodificada: não pára o ecrã quando aparece.
    func preparingForDisplay() -> NSImage? {
        let picture: CGImage? = cgImage
        return picture.flatMap { preparingThumbnail(of: CGSize(width: $0.width, height: $0.height)) }
    }
}

extension Image {
    init(uiImage: NSImage) { self.init(nsImage: uiImage) }
}

extension NSBezierPath {
    convenience init(roundedRect rect: CGRect, cornerRadius: CGFloat) {
        self.init(roundedRect: rect, xRadius: cornerRadius, yRadius: cornerRadius)
    }
}

final class UIGraphicsImageRendererFormat {
    var scale: CGFloat = 1
}

/// Desenhar uma imagem à mão, a contar de cima (a placa dos logótipos nas notificações). Pode ser fora da thread principal.
struct UIGraphicsImageRenderer {
    let size: CGSize
    let format: UIGraphicsImageRendererFormat

    func image(_ draw: (NSGraphicsContext) -> Void) -> NSImage {
        let scale = format.scale
        guard let context = CGContext(data: nil, width: Int(size.width * scale), height: Int(size.height * scale), bitsPerComponent: 8, bytesPerRow: 0,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return NSImage(size: size) }
        context.translateBy(x: 0, y: size.height * scale)
        context.scaleBy(x: scale, y: -scale)
        let pen = NSGraphicsContext(cgContext: context, flipped: true)
        let before = NSGraphicsContext.current
        NSGraphicsContext.current = pen
        draw(pen)
        NSGraphicsContext.current = before
        return context.makeImage().map { NSImage(cgImage: $0) } ?? NSImage(size: size)
    }
}
