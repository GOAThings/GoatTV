import CoreText
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// Inter 4 (OFL), the font of every Goat app, read from the app's file: weight and optical size (like SF Pro
/// Text / Display) set through the font's variations. Without the file (the Top Shelf), the system font.
enum GoatFont {
    private static let descriptor: CTFontDescriptor? = {
        guard let url = Bundle.main.url(forResource: "inter", withExtension: "ttf"),
              let all = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor] else { return nil }
        return all.first
    }()
    /// The "wght" and "opsz" axes (optical size: 14 for text, 32 for display).
    private static let weightAxis = 0x77676874
    private static let opticalSizeAxis = 0x6F70737A
    private static let lock = NSLock()
    nonisolated(unsafe) private static var cache: [String: Font] = [:]

    static func font(_ size: CGFloat, _ weight: Font.Weight) -> Font {
        let key = "\(size)/\(value(weight))"
        lock.lock(); defer { lock.unlock() }
        if let font = cache[key] { return font }
        let font: Font
        if let descriptor {
            let weighted = CTFontDescriptorCreateCopyWithVariation(descriptor, NSNumber(value: weightAxis) as CFNumber, value(weight))
            let varied = CTFontDescriptorCreateCopyWithVariation(weighted, NSNumber(value: opticalSizeAxis) as CFNumber, min(max(size, 14), 32))
            font = Font(CTFontCreateWithFontDescriptor(varied, size, nil))
        } else {
            font = .system(size: size, weight: weight)
        }
        cache[key] = font
        return font
    }

    private static func value(_ weight: Font.Weight) -> CGFloat {
        switch weight {
        case .ultraLight: return 200
        case .thin, .light: return 300
        case .medium: return 500
        case .semibold: return 600
        case .bold: return 700
        case .heavy: return 800
        case .black: return 900
        default: return 400
        }
    }
}

extension Font {
    /// Inter at a fixed size: the same call as `.system(size:weight:design:)`. Monospaced and rounded stay on the system font.
    static func goat(size: CGFloat, weight: Font.Weight = .regular, design: Font.Design = .default) -> Font {
        design == .default ? GoatFont.font(size, weight) : .system(size: size, weight: weight, design: design)
    }

    /// Inter at the size of a text style on this device (Apple TV or iPhone), growing with Dynamic Type on the iPhone.
    static func goat(_ style: UIFont.TextStyle) -> Font {
        let weight: Font.Weight = style == .headline ? .semibold : .regular
        return GoatFont.font(UIFont.preferredFont(forTextStyle: style).pointSize, weight)
    }
}
