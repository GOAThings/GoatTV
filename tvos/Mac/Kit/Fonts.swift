import CoreText
import SwiftUI

/*
 * Os tamanhos de letra do iPad. Os estilos de texto do macOS são bem mais pequenos (o texto normal tem 13 pontos, e não
 * 17), e os ecrãs são os do iPad, com medidas feitas para as letras dele.
 */

/// Os estilos com que o GoatFont pergunta o tamanho.
enum UIFont {
    enum TextStyle { case largeTitle, title1, title2, title3, headline, subheadline, body, callout, footnote, caption1, caption2 }

    struct Sized { let pointSize: CGFloat }

    static func preferredFont(forTextStyle style: TextStyle) -> Sized {
        switch style {
        case .largeTitle: Sized(pointSize: 34)
        case .title1: Sized(pointSize: 28)
        case .title2: Sized(pointSize: 22)
        case .title3: Sized(pointSize: 20)
        case .headline, .body: Sized(pointSize: 17)
        case .callout: Sized(pointSize: 16)
        case .subheadline: Sized(pointSize: 15)
        case .footnote: Sized(pointSize: 13)
        case .caption1: Sized(pointSize: 12)
        case .caption2: Sized(pointSize: 11)
        }
    }
}

/// Os do SwiftUI (".font(.subheadline)"): nesta app, os nomes de sempre dão estes.
extension Font {
    static var largeTitle: Font { .system(size: 34) }
    static var title: Font { .system(size: 28) }
    static var title2: Font { .system(size: 22) }
    static var title3: Font { .system(size: 20) }
    static var headline: Font { .system(size: 17, weight: .semibold) }
    static var subheadline: Font { .system(size: 15) }
    static var body: Font { .system(size: 17) }
    static var callout: Font { .system(size: 16) }
    static var footnote: Font { .system(size: 13) }
    static var caption: Font { .system(size: 12) }
    static var caption2: Font { .system(size: 11) }
}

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
