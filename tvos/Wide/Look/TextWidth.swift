import CoreText
import Foundation

/// A largura de um texto na letra da app (a mesma que o GoatFont desenha), para saber se cabe antes de o mostrar.
enum TextWidth {
    private static let descriptor: CTFontDescriptor? = Bundle.main.url(forResource: "inter", withExtension: "ttf")
        .flatMap { CTFontManagerCreateFontDescriptorsFromURL($0 as CFURL) as? [CTFontDescriptor] }?.first

    /// [weight]: 600 é o semi-negrito.
    static func of(_ text: String, size: CGFloat, weight: CGFloat) -> CGFloat {
        var font = CTFontCreateUIFontForLanguage(.system, size, nil) ?? CTFontCreateWithName("Helvetica" as CFString, size, nil)
        if let descriptor {
            let weighted = CTFontDescriptorCreateCopyWithVariation(descriptor, NSNumber(value: 0x77676874) as CFNumber, weight)
            let varied = CTFontDescriptorCreateCopyWithVariation(weighted, NSNumber(value: 0x6F70737A) as CFNumber, min(max(size, 14), 32))
            font = CTFontCreateWithFontDescriptor(varied, size, nil)
        }
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [NSAttributedString.Key(kCTFontAttributeName as String): font]))
        return CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil)).rounded(.up)
    }
}
