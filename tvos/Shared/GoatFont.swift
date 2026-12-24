import CoreText
import SwiftUI
#if canImport(UIKit)
import UIKit
#else
import AppKit
#endif

/// The system's font class, to measure text with.
#if canImport(UIKit)
private typealias PlainFont = UIFont
#else
private typealias PlainFont = NSFont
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
        let font = core(size, weight).map { Font($0) } ?? .system(size: size, weight: weight)
        cache[key] = font
        return font
    }

    private static func core(_ size: CGFloat, _ weight: Font.Weight) -> CTFont? {
        guard let descriptor else { return nil }
        let weighted = CTFontDescriptorCreateCopyWithVariation(descriptor, NSNumber(value: weightAxis) as CFNumber, value(weight))
        let varied = CTFontDescriptorCreateCopyWithVariation(weighted, NSNumber(value: opticalSizeAxis) as CFNumber, min(max(size, 14), 32))
        return CTFontCreateWithFontDescriptor(varied, size, nil)
    }

    #if canImport(UIKit)
    /// The same font for UIKit, with any weight in between (670) and, for numbers that change, digits of the same width.
    static func ui(_ size: CGFloat, weight: CGFloat, digits: Bool = false) -> UIFont {
        let key = "\(size)/\(weight)/\(digits)"
        lock.lock(); defer { lock.unlock() }
        if let font = fonts[key] { return font }
        var font = UIFont.systemFont(ofSize: size, weight: weight >= 600 ? .semibold : .medium)
        if let descriptor {
            let weighted = CTFontDescriptorCreateCopyWithVariation(descriptor, NSNumber(value: weightAxis) as CFNumber, weight)
            let varied = CTFontDescriptorCreateCopyWithVariation(weighted, NSNumber(value: opticalSizeAxis) as CFNumber, min(max(size, 14), 32))
            font = CTFontCreateWithFontDescriptor(varied, size, nil) as UIFont
        }
        if digits {
            let same: [UIFontDescriptor.FeatureKey: Int] = [.type: kNumberSpacingType, .selector: kMonospacedNumbersSelector]
            font = UIFont(descriptor: font.fontDescriptor.addingAttributes([.featureSettings: [same]]), size: size)
        }
        fonts[key] = font
        return font
    }

    nonisolated(unsafe) private static var fonts: [String: UIFont] = [:]
    #endif

    private static func plain(_ size: CGFloat, _ weight: Font.Weight) -> PlainFont {
        core(size, weight).map { $0 as PlainFont } ?? PlainFont.systemFont(ofSize: size, weight: weight == .semibold ? .semibold : .regular)
    }

    /// How wide a line of text is in this font.
    static func width(_ text: String, size: CGFloat, weight: Font.Weight) -> CGFloat {
        let font = plain(size, weight)
        return (text as NSString).size(withAttributes: [.font: font]).width
    }

    nonisolated(unsafe) private static var measured: [String: CGFloat?] = [:]

    /// The narrowest width at which a sentence still takes two lines (so both are about as long); nil when it fits on one within [most].
    static func twoLines(_ text: String, size: CGFloat, weight: Font.Weight, most: CGFloat) -> CGFloat? {
        let key = "\(size)/\(value(weight))/\(most)/\(text)"
        lock.lock(); defer { lock.unlock() }
        if let known = measured[key] { return known }
        if measured.count > 40 { measured.removeAll() }
        let found = balanced(text, size: size, weight: weight, most: most)
        measured[key] = .some(found)
        return found
    }

    private static func balanced(_ text: String, size: CGFloat, weight: Font.Weight, most: CGFloat) -> CGFloat? {
        let one = width(text, size: size, weight: weight)
        if one <= most { return nil }
        if one / 2 >= most { return most }
        let font = plain(size, weight)
        func height(_ width: CGFloat) -> CGFloat {
            (text as NSString).boundingRect(with: CGSize(width: width, height: 10_000), options: [.usesLineFragmentOrigin, .usesFontLeading],
                                            attributes: [.font: font], context: nil).height
        }
        let two = height(100_000) * 2.2
        var low = one / 2, high = most
        for _ in 0..<7 {
            let middle = (low + high) / 2
            if height(middle) <= two { high = middle } else { low = middle }
        }
        return high.rounded(.up) + 4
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
