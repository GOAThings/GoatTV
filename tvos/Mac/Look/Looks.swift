import AppKit
import SwiftUI

/// Uma cor em números, para as misturar com contas (no SwiftUI só se misturam ao desenhar).
struct Tone: Equatable {
    var red, green, blue: Double

    init(_ red: Double, _ green: Double, _ blue: Double) { (self.red, self.green, self.blue) = (red, green, blue) }

    init(_ hex: UInt32) { self.init(Double((hex >> 16) & 0xFF) / 255, Double((hex >> 8) & 0xFF) / 255, Double(hex & 0xFF) / 255) }

    var color: Color { Color(.sRGB, red: red, green: green, blue: blue) }

    /// Esta com [top] por cima, translúcida.
    func under(_ top: Tone, _ alpha: Double) -> Tone {
        Tone(red + (top.red - red) * alpha, green + (top.green - green) * alpha, blue + (top.blue - blue) * alpha)
    }
}

/// Um conjunto de cores da app (ver Looks). Os valores são os do Windows (desktop/Looks.kt).
struct Look: Equatable {
    var background: Tone
    /// Folhas por cima da página, e os menus em balão.
    var sheet: Tone
    var balloon: Tone
    /// O menu ao lado das páginas; nil: o fundo é o mesmo.
    var side: Tone?
    var text = Tone(0xF5F5F7)
    /// O que está escrito na página do menu em que se está; nil: a cor da escrita.
    var selected: Tone?
    var accent = [Tone(0x46B3F8), Tone(0x7A93F8)]
    /// O que está escrito por cima da cor de destaque.
    var onAccent = Tone(0xFFFFFF)
    /// O botão principal e a opção escolhida, e o que está escrito neles.
    var solid = Tone(0xFFFFFF)
    var onSolid = Tone(0x0B0C10)
    /// Por trás dos logótipos: escura também no claro, porque muitos são brancos.
    var plate: Tone
    /// Claro, com a escrita escura.
    var light = false
    /// Por trás de tudo, de cima à esquerda para baixo à direita; nil: a cor do fundo.
    var wash: [Tone]?

    static let black = Look(background: Tone(0x0B0C10), sheet: Tone(0x16171C), balloon: Tone(0x1C1D24), plate: Tone(0x24272F))
    static let navy = Look(background: Tone(0x0B1433), sheet: Tone(0x121C3F), balloon: Tone(0x18244C), text: Tone(0xE6ECFF), selected: Tone(0x8FD0FF),
                           plate: Tone(0x1D2B58), wash: [Tone(0x132352), Tone(0x0B1433), Tone(0x070C20)])
    static let graphite = Look(background: Tone(0x212227), sheet: Tone(0x2A2B31), balloon: Tone(0x313239), side: Tone(0x17181C),
                               accent: [Tone(0xFFFFFF), Tone(0xD5D8DF)], onAccent: Tone(0x15161A), plate: Tone(0x363841))
    static let light = Look(background: Tone(0xF2F3F6), sheet: Tone(0xFFFFFF), balloon: Tone(0xFFFFFF), side: Tone(0xFFFFFF), text: Tone(0x14171F),
                            selected: Tone(0x1668D8), accent: [Tone(0x2F86F6), Tone(0x5B6CF5)], solid: Tone(0x14161C), onSolid: Tone(0xFFFFFF),
                            plate: Tone(0x20232B), light: true)
    static let warm = Look(background: Tone(0x15110C), sheet: Tone(0x221C14), balloon: Tone(0x2A2319), text: Tone(0xF8F0E4), selected: Tone(0xFFC76B),
                           accent: [Tone(0xFFB648), Tone(0xFF8A4C)], onAccent: Tone(0x1A1206), solid: Tone(0xFFC056), onSolid: Tone(0x1A1206), plate: Tone(0x2F271C))

    var card: Tone { light ? Tone(0xFFFFFF) : background.under(text, 0.05) }
}

/// As cores da app no Mac: uma definição da conta (Prefs.desktopColors), a mesma do Windows. Por omissão seguem o modo do sistema
/// (preto no escuro, claro no claro) e mudam com ele. Os ecrãs leem-nas pelos nomes de sempre (Theme, PadTheme), que aqui vêm de
/// [now]: mudar de cores redesenha-os.
@Observable
final class Looks: @unchecked Sendable {
    enum Choice: String, CaseIterable { case system, black, navy, graphite, channel, light, warm }

    static let shared = Looks()
    private static let key = "desktop_colors"
    /// Nas versões de teste, "-DesktopColors navy" manda nas definições.
    @ObservationIgnored private var forced = false

    private(set) var choice: Choice
    private var systemLight = Looks.readSystem()
    /// As do canal ([Choice.channel]): vêm da última imagem dele (ver ChannelLook), que fica desfocada por trás de tudo.
    private var channel: Look?
    private(set) var picture: CGImage?

    /// (As da última vez, para a primeira imagem da janela: as definições da conta só chegam a seguir.)
    private init() {
        choice = UserDefaults.standard.string(forKey: Self.key).flatMap(Choice.init) ?? .system
        #if DEBUG
        if let wanted = UserDefaults.standard.string(forKey: "DesktopColors").flatMap(Choice.init) { (choice, forced) = (wanted, true) }
        #endif
    }

    var now: Look { look(choice) }

    func look(_ choice: Choice) -> Look {
        switch choice {
        case .system: systemLight ? .light : .black
        case .black: .black
        case .navy: .navy
        case .graphite: .graphite
        case .channel: channel ?? .black
        case .light: .light
        case .warm: .warm
        }
    }

    /// As que estão nas definições.
    func use(_ id: String) {
        guard let next = Choice(rawValue: id), next != choice, !forced else { return }
        choice = next
        UserDefaults.standard.set(next.rawValue, forKey: Self.key)
    }

    /// As cores da imagem de outro canal.
    func follow(_ look: Look, picture: CGImage) {
        (channel, self.picture) = (look, picture)
    }

    // MARK: O modo do sistema

    /// (Pergunta-se ao sistema e não à janela: a janela tem o modo das cores escolhidas.)
    private static func readSystem() -> Bool { UserDefaults.standard.string(forKey: "AppleInterfaceStyle") != "Dark" }

    /// Segue o modo do sistema enquanto a app está aberta.
    func followSystem() {
        let changed = Notification.Name("AppleInterfaceThemeChangedNotification")
        DistributedNotificationCenter.default().addObserver(forName: changed, object: nil, queue: .main) { [weak self] _ in
            // (O valor novo só se lê um instante depois do aviso.)
            for wait in [0.05, 0.5] {
                DispatchQueue.main.asyncAfter(deadline: .now() + wait) {
                    let light = Looks.readSystem()
                    if let self, self.systemLight != light { self.systemLight = light }
                }
            }
        }
    }
}
