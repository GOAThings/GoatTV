import Foundation

/// As cores de destaque que se escolhem na conta (`accent`), cada uma do princípio ao fim. São para o escuro: no claro escurecem até se lerem, como no Android
/// (ui/theme/Looks.kt). A de sempre não está aqui: é a das cores da app.
public enum AccentColours {
    /// Vermelho, verde e azul, de 0 a 1.
    public typealias RGB = SIMD3<Double>

    public static let all: [String: [RGB]] = [
        "violet": [rgb(0xA78BFA), rgb(0xF472B6)],
        "mint": [rgb(0x34D399), rgb(0x22D3EE)],
        "sunset": [rgb(0xFB923C), rgb(0xF43F5E)],
        "gold": [rgb(0xFDE68A), rgb(0xF59E0B)],
        "white": [rgb(0xFFFFFF), rgb(0xCBD5E1)],
    ]

    public static func rgb(_ hex: UInt32) -> RGB { RGB(Double((hex >> 16) & 0xFF), Double((hex >> 8) & 0xFF), Double(hex & 0xFF)) / 255 }

    /// Quanto uma cor se distingue da outra: de 1 (nada) a 21.
    public static func contrast(_ a: RGB, _ b: RGB) -> Double {
        let (x, y) = (luminance(a), luminance(b))
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /// A mesma cor mais escura, até se ler em cima de [background] (tanto como o azul do claro).
    public static func readable(_ color: RGB, on background: RGB) -> RGB {
        let high = color.max(), low = color.min(), d = high - low
        var light = (high + low) / 2, now = color
        let saturation = d < 0.0001 ? 0 : min(1, d / max(0.0001, 1 - abs(2 * light - 1)))
        var hue = 0.0
        if d >= 0.0001 {
            hue = high == color.x ? (color.y - color.z) / d : high == color.y ? (color.z - color.x) / d + 2 : (color.x - color.y) / d + 4
            if hue < 0 { hue += 6 }
        }
        while contrast(now, background) < enough, light > 0 {
            light = max(0, light - 0.01)
            now = shade(hue, saturation, light)
        }
        return now
    }

    private static let enough = 3.3

    /// A cor de um tom ([hue], de 0 a 6), com esta cor e esta luz.
    private static func shade(_ hue: Double, _ saturation: Double, _ light: Double) -> RGB {
        let c = (1 - abs(2 * light - 1)) * saturation, x = c * (1 - abs(hue.truncatingRemainder(dividingBy: 2) - 1)), m = light - c / 2
        let parts: RGB
        switch Int(hue) % 6 {
        case 0: parts = RGB(c, x, 0)
        case 1: parts = RGB(x, c, 0)
        case 2: parts = RGB(0, c, x)
        case 3: parts = RGB(0, x, c)
        case 4: parts = RGB(x, 0, c)
        default: parts = RGB(c, 0, x)
        }
        return parts + m
    }

    private static func luminance(_ c: RGB) -> Double {
        func linear(_ v: Double) -> Double { v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * linear(c.x) + 0.7152 * linear(c.y) + 0.0722 * linear(c.z)
    }
}
