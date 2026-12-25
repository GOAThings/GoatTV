import GoatCore
import SwiftUI

/*
 * As cores da app com os nomes que os ecrãs usam. No iPad e no Mac vêm das que se escolheram (ver Looks); no iPhone são sempre as
 * mesmas, iguais às da TV. Ocupa o lugar do "enum Theme" da Apple TV; o resto desse ficheiro (o vidro, as linhas…) é o mesmo: o
 * scripts/shared-parts.sh copia-o para Shared/ ao gerar os projetos.
 */

enum Theme {
    private static var look: Look { Looks.shared.now }
    /// No iPhone as cores não mudam.
    private static var phone: Bool { Looks.phone }

    static var background: Color { look.background.color }
    /// O fundo de uma página: nenhum. O que está por trás de todas (RootBackdrop) vê-se.
    static var page: Color { phone ? background : .clear }
    static var sheet: Color { look.sheet.color }
    static var balloon: Color { look.balloon.color }

    static var text: Color { look.text.color }
    static var textDim: Color { phone ? OnPicture.phoneDim : look.text.color.opacity(look.light ? 0.72 : 0.70) }
    static var textFaint: Color { phone ? OnPicture.phoneFaint : look.text.color.opacity(look.light ? 0.54 : 0.48) }
    /// O que clareia (ou, no claro, escurece) o fundo, sempre translúcido: os traços, os trilhos.
    static var ink: Color { phone ? .white : look.text.color }
    static var selected: Color { (look.selected ?? look.text).color }

    static var card: Color { look.light ? look.sheet.color : ink.opacity(0.06) }
    static var plate: Color { look.plate.color }
    /// Por trás de um logótipo num cartão.
    static var logoTile: Color { phone ? .black.opacity(0.3) : plate }
    static var line: Color { ink.opacity(0.08) }
    /// O botão principal e a opção escolhida, e o que está escrito neles.
    static var solid: Color { look.solid.color }
    static var onSolid: Color { look.onSolid.color }

    static var sky: Color { look.accent[0].color }
    static var indigo: Color { look.accent[1].color }
    /// O que está escrito por cima da cor de destaque.
    static func onAccent(_ id: String) -> Color {
        guard AccentColours.all[id] != nil, let start = tones(id).first else { return look.onAccent.color }
        // (Por cima do dourado, do verde e do branco, a preto: o branco não se lia.)
        return AccentColours.contrast(AccentColours.RGB(start.red, start.green, start.blue), AccentColours.rgb(0xFFFFFF)) < 2 ? hex(0x111114) : .white
    }
    static var accent: LinearGradient { gradient(look.accent) }

    static var error: Color { look.light ? hex(0xD8342B) : hex(0xFF6961) }
    static var warning: Color { look.light ? hex(0xB7791F) : hex(0xE5B454) }
    static let star = hex(0xF5C04A)
    /// O cartão da lista em uso, nas Definições.
    static var listCard: AnyShapeStyle {
        phone ? AnyShapeStyle(LinearGradient(colors: [hex(0x1D2236), hex(0x12151D)], startPoint: .topLeading, endPoint: .bottomTrailing)) : AnyShapeStyle(card)
    }
    /// A barra dos separadores e o mini-leitor por cima dela (o desenho do iPhone, também numa janela estreita do iPad).
    static var tabs: Color { phone ? hex(0x0C0E13) : sheet }
    static var mini: Color { phone ? hex(0x1A1E2A) : balloon }

    /// A cor de destaque escolhida na conta; com a de sempre, a destas cores.
    static func accent(_ id: String) -> LinearGradient { gradient(tones(id)) }
    static func accentStart(_ id: String) -> Color { tones(id)[0].color }

    private static func tones(_ id: String) -> [Tone] { (look.light ? onLight : onDark)[id] ?? look.accent }

    private static let onDark = AccentColours.all.mapValues { $0.map(Tone.init(rgb:)) }
    /// No claro, as mesmas mais escuras, para se lerem; o branco passa a preto, como os botões.
    private static let onLight: [String: [Tone]] = {
        let light = Look.light, ground = light.background
        var all = AccentColours.all.mapValues { $0.map { Tone(rgb: AccentColours.readable($0, on: AccentColours.RGB(ground.red, ground.green, ground.blue))) } }
        all["white"] = [light.solid, ground.under(light.text, 0.72)]
        return all
    }()

    private static func gradient(_ tones: [Tone]) -> LinearGradient {
        LinearGradient(colors: tones.map(\.color), startPoint: .leading, endPoint: .trailing)
    }

    static func hex(_ v: UInt32) -> Color { Tone(v).color }

    // Só para os painéis da Apple TV, que vêm nos mesmos ficheiros e aqui não aparecem.
    static let shadowFocus = Color.white.opacity(0.22)
    static let shadowCard = hex(0x121317).opacity(0.92)
    static let solidFrameTop = hex(0x1C2026).opacity(0.9)
    static let solidFrameBottom = hex(0x121519).opacity(0.94)
    static let solidRow = Color.white.opacity(0.08)
    static func outline(_ id: String, accent accentId: String) -> AnyShapeStyle { AnyShapeStyle(accent(accentId)) }
}

/// As dos ecrãs largos.
enum PadTheme {
    /// A hora de agora, no guia.
    static let tag = Theme.hex(0xFF5A5F)
}

/// O que está escrito ou desenhado por cima de uma imagem fica branco em todas as cores.
enum OnPicture {
    static let text = Color.white
    static let dim = Color.white.opacity(0.78)
    static let faint = Color.white.opacity(0.58)
    /// Os cinzentos do iPhone (e do leitor dele, também numa janela estreita do iPad).
    static let phoneDim = Theme.hex(0xEBEBF5).opacity(0.85)
    static let phoneFaint = Theme.hex(0xEBEBF5).opacity(0.6)
    static let phoneText = Theme.hex(0xF5F5F7)
}

private struct OnPictureKey: EnvironmentKey {
    static let defaultValue = false
}

extension EnvironmentValues {
    /// Por cima de um vídeo ou de uma imagem: tudo a branco, em todas as cores.
    var onPicture: Bool {
        get { self[OnPictureKey.self] }
        set { self[OnPictureKey.self] = newValue }
    }
}
