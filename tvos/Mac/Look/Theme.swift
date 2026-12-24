import GoatCore
import SwiftUI

/*
 * As cores da app com os nomes que os ecrãs partilhados usam, vindas das que se escolheram (ver Looks). Ocupa o lugar do "enum
 * Theme" da Apple TV e do iPhone; o resto desse ficheiro (o vidro, os logótipos dos canais…) é o mesmo: o
 * scripts/mac-theme.sh copia-o para ThemeParts.swift ao gerar o projeto.
 */

enum Theme {
    private static var look: Look { Looks.shared.now }

    static var background: Color { look.background.color }
    /// O fundo de uma página: nenhum. O que está por trás de todas (RootBackdrop) vê-se.
    static var page: Color { .clear }
    static var sheet: Color { look.sheet.color }
    static var balloon: Color { look.balloon.color }

    static var text: Color { look.text.color }
    static var textDim: Color { look.text.color.opacity(look.light ? 0.72 : 0.70) }
    static var textFaint: Color { look.text.color.opacity(look.light ? 0.54 : 0.48) }
    /// O que clareia (ou, no claro, escurece) o fundo, sempre translúcido: os traços, os trilhos.
    static var ink: Color { look.text.color }
    static var selected: Color { (look.selected ?? look.text).color }

    static var card: Color { look.light ? look.sheet.color : ink.opacity(0.06) }
    static var plate: Color { look.plate.color }
    static var line: Color { ink.opacity(0.08) }
    /// O botão principal e a opção escolhida, e o que está escrito neles.
    static var solid: Color { look.solid.color }
    static var onSolid: Color { look.onSolid.color }

    static var sky: Color { look.accent[0].color }
    static var indigo: Color { look.accent[1].color }
    static var onAccent: Color { look.onAccent.color }
    static var accent: LinearGradient { gradient(look.accent) }

    static var error: Color { look.light ? hex(0xD8342B) : hex(0xFF6961) }
    static var warning: Color { look.light ? hex(0xB7791F) : hex(0xE5B454) }
    static let star = hex(0xF5C04A)
    static var notice: Color { balloon }
    static var updateSheet: Color { sheet }
    static var listCard: Color { card }

    /// A cor de destaque escolhida na conta; com a de sempre, a destas cores.
    static func accent(_ id: String) -> LinearGradient { gradient(tones(id)) }
    static func accentStart(_ id: String) -> Color { tones(id)[0].color }

    private static func tones(_ id: String) -> [Tone] {
        switch id {
        case "violet": [Tone(0xA78BFA), Tone(0xF472B6)]
        case "mint": [Tone(0x34D399), Tone(0x22D3EE)]
        case "sunset": [Tone(0xFB923C), Tone(0xF43F5E)]
        case "gold": [Tone(0xFDE68A), Tone(0xF59E0B)]
        case "white": [Tone(0xFFFFFF), Tone(0xCBD5E1)]
        default: look.accent
        }
    }

    private static func gradient(_ tones: [Tone]) -> LinearGradient {
        LinearGradient(colors: tones.map(\.color), startPoint: .leading, endPoint: .trailing)
    }

    static func hex(_ v: UInt32) -> Color { Tone(v).color }

    // Só para os painéis da Apple TV, que vêm nos mesmos ficheiros e num Mac não aparecem.
    static let shadowFocus = Color.white.opacity(0.22)
    static let shadowCard = hex(0x121317).opacity(0.92)
    static let solidFrameTop = hex(0x1C2026).opacity(0.9)
    static let solidFrameBottom = hex(0x121519).opacity(0.94)
    static let solidRow = Color.white.opacity(0.08)
    static func outline(_ id: String, accent accentId: String) -> AnyShapeStyle { AnyShapeStyle(accent(accentId)) }
}

/// As dos ecrãs do iPad.
enum PadTheme {
    static var side: Color { Theme.background }
    static var card: Color { Theme.card }
    static var raised: Color { Theme.ink.opacity(0.1) }
    static var pill: Color { Theme.ink.opacity(0.09) }
    static var line: Color { Theme.line }
    static let live = Theme.hex(0xF2777E)
    /// A hora de agora, no guia.
    static let tag = Theme.hex(0xFF5A5F)
}

/// O que está escrito ou desenhado por cima de uma imagem fica branco em todas as cores.
enum OnPicture {
    static let text = Color.white
    static let dim = Color.white.opacity(0.78)
    static let faint = Color.white.opacity(0.58)
}
