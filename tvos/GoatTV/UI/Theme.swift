import GoatCore
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// Os cantos da app da TV: uma só tabela, com um nome para cada coisa (a do Android é ItvShapes; aqui em pontos, o dobro) e dois conjuntos
/// de números, os redondos como os da ilha dos avisos ([round]) e os de sempre ([ours]). Qual deles usa cada zona diz-se no núcleo, para
/// todas as apps (CornerChoice). Quem desenha diz de que zona é, [player] ou [side]; uma peça que serve nas duas usa os da zona onde está
/// (o `corners` do ambiente). Não há outros números de cantos no código da TV, e o que for novo leva um destes nomes.
enum Corners {
    /// Mais do que metade de qualquer altura: fica uma cápsula.
    private static let half: CGFloat = 1000

    /// Como a ilha dos avisos. O canto de dentro é o de fora menos a distância entre os dois, e nunca menos de 12. (Uma linha com menos de 72
    /// de altura fica uma cápsula.)
    static let round = CornerSet(panel: 56, inset: 20, card: 40, row: 36, control: half, bar: half, picture: 28, smallPicture: 20, small: 16, cell: 20, split: 40, pip: 32,
                                 island: 56, islandCard: 54, islandSmall: 30, islandDot: 33, islandButton: half, islandLogo: half, islandMark: half)

    /// Os de sempre: arredondados, mas discretos.
    static let ours = CornerSet(panel: 28, inset: 12, card: 20, row: 18, control: 16, bar: 24, picture: 16, smallPicture: 16, small: 8, cell: 14, split: 30, pip: 24,
                                island: 24, islandCard: 24, islandSmall: 16, islandDot: 16, islandButton: 16, islandLogo: 14, islandMark: 14)

    /// O leitor: a barra, os menus dela, os avisos e os cartões por cima da imagem, e os canais lado a lado.
    static let player = of(CornerChoice.playerRound, test: 0)
    /// O resto: as listas dos canais e dos grupos, o guia, a procura, as gravações, as Definições, o PIN e a entrada.
    static let side = of(CornerChoice.restRound, test: 1)

    private static func of(_ round: Bool, test place: Int) -> CornerSet {
        #if DEBUG
        // Testes: -UITestCorners round (o leitor) ou round,ours (o leitor e o resto), para comparar sem compilar outra vez.
        let asked = (UserDefaults.standard.string(forKey: "UITestCorners") ?? "").split(separator: ",")
        if place < asked.count { return asked[place] == "round" ? Self.round : ours }
        #endif
        return round ? Self.round : ours
    }
}

/// Um conjunto de cantos (ver [Corners]).
struct CornerSet: Sendable {
    /// Painéis ao lado, o balão do "Mais", os outros menus do leitor, Definições, cartões com texto (erro, atualização, rede).
    let panel: CGFloat
    /// A folga entre a borda de um balão e as linhas dele.
    let inset: CGFloat
    /// Cartões pequenos, balões de texto e os quadrados dos ícones.
    let card: CGFloat
    /// Linhas das listas (canais, grupos, programas, Definições) e dos menus.
    let row: CGFloat
    /// Botões, campos de texto e etiquetas com texto.
    let control: CGFloat
    /// A barra de botões do leitor, à volta deles.
    let bar: CGFloat
    /// Imagens dos programas e as placas dos logótipos: a partir de 180 de largura, e as mais pequenas (ver [picture(_:)]).
    let picture: CGFloat
    let smallPicture: CGFloat
    /// Etiquetas pequenas e teclas.
    let small: CGFloat
    /// Os programas na grelha do guia.
    let cell: CGFloat
    /// Os canais lado a lado, e os pequenos por cima do grande (também o vídeo por cima do guia).
    let split: CGFloat
    let pip: CGFloat
    /// A ilha dos avisos: com uma linha (112 de altura), em cartão, as pequenas (60) e o ponto de onde sai (66).
    let island: CGFloat
    let islandCard: CGFloat
    let islandSmall: CGFloat
    let islandDot: CGFloat
    /// Dentro dela: os botões, a placa do logótipo e a dos símbolos.
    let islandButton: CGFloat
    let islandLogo: CGFloat
    let islandMark: CGFloat

    /// Uma imagem com [width] de largura.
    func picture(_ width: CGFloat) -> CGFloat { width >= 180 ? picture : smallPicture }
}

private struct CornersKey: EnvironmentKey {
    static let defaultValue = Corners.side
}

extension EnvironmentValues {
    /// Os cantos da zona onde se está; fora do leitor ([playerCorners]), os do resto.
    var corners: CornerSet {
        get { self[CornersKey.self] }
        set { self[CornersKey.self] = newValue }
    }
}

extension View {
    /// Isto é do leitor, com os cantos dele.
    func playerCorners() -> some View { environment(\.corners, Corners.player) }
}

/// As cores do GoatTV (as mesmas do Android).
enum Theme {
    static let sky = Color(red: 0x38 / 255, green: 0xBD / 255, blue: 0xF8 / 255)
    static let indigo = Color(red: 0x81 / 255, green: 0x8C / 255, blue: 0xF8 / 255)
    static let background = Color(red: 0x05 / 255, green: 0x07 / 255, blue: 0x0D / 255)
    static let text = Color(red: 0xF5 / 255, green: 0xF5 / 255, blue: 0xF7 / 255)
    static let textDim = Color(red: 0xEB / 255, green: 0xEB / 255, blue: 0xF5 / 255).opacity(0.85)
    static let textFaint = Color(red: 0xEB / 255, green: 0xEB / 255, blue: 0xF5 / 255).opacity(0.6)
    static let error = Color(red: 1, green: 0x69 / 255, blue: 0x61 / 255)
    /// O vermelho do que está a dar e das gravações (GoatPalette.Live no Android).
    static let live = Color(red: 0xF2 / 255, green: 0x77 / 255, blue: 0x7E / 255)
    /// Âmbar dos avisos (GoatPalette.Warning no Android): a pílula "A reconectar…" do telemóvel.
    static let warning = Color(red: 0xE5 / 255, green: 0xB4 / 255, blue: 0x54 / 255)

    static let accent = LinearGradient(colors: [sky, indigo], startPoint: .leading, endPoint: .trailing)

    /// Tema Sombra: o fundo da linha com foco (sem placa branca nem contorno).
    static let shadowFocus = Color.white.opacity(0.22)
    /// Tema Sombra: as caixas são um cartão escuro, sem vidro.
    static let shadowCard = hex(0x121317).opacity(0.92)
    /// Modo TV Pro (como no Android): o preto translúcido dos painéis, mais escuro em baixo, e o cartão de cada linha.
    static let solidFrameTop = hex(0x1C2026).opacity(0.9)
    static let solidFrameBottom = hex(0x121519).opacity(0.94)
    static let solidRow = Color.white.opacity(0.08)
    /// Tema Sombra: a sombra à esquerda do ecrã por baixo das listas e das Definições (some antes do meio).
    static let panelShadow = LinearGradient(
        stops: [
            .init(color: .black.opacity(0.8), location: 0),
            .init(color: .black.opacity(0.66), location: 0.24),
            .init(color: .black.opacity(0.36), location: 0.4),
            .init(color: .black.opacity(0.12), location: 0.54),
            .init(color: .clear, location: 0.66),
        ],
        startPoint: .leading, endPoint: .trailing
    )

    /// O que falta à [panelShadow] para o guia de um canal se ler ao lado da lista: escuro até ao fim dele, e some na margem direita.
    static let guideShadow = LinearGradient(
        stops: [
            .init(color: .black.opacity(0.3), location: 0),
            .init(color: .black.opacity(0.53), location: 0.24),
            .init(color: .black.opacity(0.72), location: 0.4),
            .init(color: .black.opacity(0.78), location: 0.54),
            .init(color: .black.opacity(0.78), location: 0.7),
            .init(color: .black.opacity(0.6), location: 0.84),
            .init(color: .clear, location: 1),
        ],
        startPoint: .leading, endPoint: .trailing
    )

    static let backdrop = RadialGradient(
        colors: [Color(red: 0x16 / 255, green: 0x20 / 255, blue: 0x48 / 255), background],
        center: .center, startRadius: 0, endRadius: 1100
    )

    /// A cor de destaque escolhida na conta (`accent`).
    static func accent(_ id: String) -> LinearGradient {
        let pair: (Color, Color)
        switch id {
        case "violet": pair = (hex(0xA78BFA), hex(0xF472B6))
        case "mint": pair = (hex(0x34D399), hex(0x22D3EE))
        case "sunset": pair = (hex(0xFB923C), hex(0xF43F5E))
        case "gold": pair = (hex(0xFDE68A), hex(0xF59E0B))
        case "white": pair = (hex(0xFFFFFF), hex(0xCBD5E1))
        default: pair = (sky, indigo)
        }
        return LinearGradient(colors: [pair.0, pair.1], startPoint: .leading, endPoint: .trailing)
    }

    /// O contorno da linha com foco (`outline_color`).
    static func outline(_ id: String, accent accentId: String) -> AnyShapeStyle {
        switch id {
        case "accent": return AnyShapeStyle(accent(accentId))
        case "blue": return AnyShapeStyle(hex(0x7DD3FC))
        case "violet": return AnyShapeStyle(hex(0xC4B5FD))
        case "pink": return AnyShapeStyle(hex(0xF9A8D4))
        case "red": return AnyShapeStyle(hex(0xFCA5A5))
        case "orange": return AnyShapeStyle(hex(0xFDBA74))
        case "yellow": return AnyShapeStyle(hex(0xFDE047))
        case "green": return AnyShapeStyle(hex(0x86EFAC))
        default: return AnyShapeStyle(Color.white)
        }
    }

    /// Goat blue: a cor da barra de luz por omissão (como RailGoatBlue no Android).
    static let railGoatBlue = hex(0x7A93F8)

    /// A cor da barra de luz para a cor do seletor escolhida ("default" = azul Goat; "accent" = a primeira cor do destaque).
    static func railColor(_ id: String, accent accentId: String) -> Color {
        switch id {
        case "accent": return accentStart(accentId)
        case "blue": return hex(0x7DD3FC)
        case "violet": return hex(0xC4B5FD)
        case "pink": return hex(0xF9A8D4)
        case "red": return hex(0xFCA5A5)
        case "orange": return hex(0xFDBA74)
        case "yellow": return hex(0xFDE047)
        case "green": return hex(0x86EFAC)
        case "white": return .white
        default: return railGoatBlue
        }
    }

    /// A primeira cor de cada destaque (as mesmas de [accent]).
    static func accentStart(_ id: String) -> Color {
        switch id {
        case "violet": return hex(0xA78BFA)
        case "mint": return hex(0x34D399)
        case "sunset": return hex(0xFB923C)
        case "gold": return hex(0xFDE68A)
        case "white": return .white
        default: return sky
        }
    }

    /// A segunda cor de cada destaque.
    static func accentEnd(_ id: String) -> Color {
        switch id {
        case "violet": return hex(0xF472B6)
        case "mint": return hex(0x22D3EE)
        case "sunset": return hex(0xF43F5E)
        case "gold": return hex(0xF59E0B)
        case "white": return hex(0xCBD5E1)
        default: return indigo
        }
    }

    static func hex(_ v: UInt32) -> Color {
        Color(red: Double((v >> 16) & 0xFF) / 255, green: Double((v >> 8) & 0xFF) / 255, blue: Double(v & 0xFF) / 255)
    }
}

/// Painel de vidro (desfoca o vídeo por trás). A opacidade é a das definições (0 = só desfocado, 100 = escuro).
/// No tema Sombra é um cartão escuro sólido com um contorno muito leve.
struct Glass: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.panelLook) private var look
    @Environment(\.corners) private var corners
    /// Sem ele, os cantos dos painéis da zona onde está.
    var radius: CGFloat?
    /// Um aviso (erro, atualização, lembrete…): o vidro nunca fica abaixo de 75% de opacidade.
    var notice = false

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius ?? corners.panel, style: .continuous)
        if look == Prefs.PanelLook.solid {
            // Modo TV Pro: um preto translúcido sobre o vídeo, mais escuro em baixo (como no Android).
            content
                .background(LinearGradient(colors: [Theme.solidFrameTop, Theme.solidFrameBottom], startPoint: .top, endPoint: .bottom), in: shape)
                .overlay(shape.strokeBorder(Color.white.opacity(0.12), lineWidth: 1))
        } else if look != Prefs.PanelLook.glass {
            content
                .background(Theme.shadowCard, in: shape)
                .overlay(shape.strokeBorder(Color.white.opacity(0.07), lineWidth: 1))
        } else if #available(iOS 26, tvOS 26, macOS 26, *), model.prefs.glassBlur {
            // O vidro a sério: o Liquid Glass normal da Apple, que desfoca um pouco e dobra a borda (o transparente parecia
            // só o véu do vidro limpo). Já escurece sozinho, por isso o véu vai a metade: com ele todo, perdia o brilho.
            content
                .background(Theme.hex(0x0A0D16).opacity(opacity / 100 * 0.5), in: shape)
                .background(SystemGlass(shape: shape))
        } else {
            // Vidro limpo: só o véu, na opacidade escolhida, sobre o vídeo nítido (como no Android).
            content
                .background(Theme.hex(0x0A0D16).opacity(opacity / 100), in: shape)
                .overlay(shape.strokeBorder(Color.white.opacity(0.12), lineWidth: 1))
        }
    }

    /// A opacidade em %: a das definições; os avisos nunca abaixo de [noticeMinOpacity] (lêem-se sobre qualquer vídeo).
    private var opacity: Double {
        let chosen = Double(model.prefs.glassOpacity)
        return notice ? max(chosen, Glass.noticeMinOpacity) : chosen
    }

    static let noticeMinOpacity: Double = 75
}

/// O vidro a sério dos painéis só existe no iOS e tvOS 26; antes deles é sempre o limpo, e a escolha não aparece.
enum RealGlass {
    static var available: Bool {
        if #available(iOS 26, tvOS 26, macOS 26, *) { return true }
        return false
    }
}

/// O vidro desfocado do sistema, só o fundo, para o texto solto por cima da app (os avisos do iPhone): o Liquid Glass
/// no iOS e tvOS 26; antes dele, o material desfocado.
struct SystemGlass<S: InsettableShape>: View {
    let shape: S

    var body: some View {
        if #available(iOS 26, tvOS 26, macOS 26, *) {
            Color.clear.glassEffect(.regular, in: shape)
        } else {
            shape.fill(.ultraThinMaterial)
        }
    }
}

/// O fundo dos painéis laterais (listas, Definições): vidro no tema Vidro; no Sombra nada (ficam por cima da sombra)
/// e o texto ganha uma sombra leve para se ler sobre o vídeo.
struct PanelBackground: ViewModifier {
    @Environment(\.panelLook) private var look

    func body(content: Content) -> some View {
        if look == Prefs.PanelLook.glass || look == Prefs.PanelLook.solid {
            content.glass()
        } else {
            content.shadow(color: .black.opacity(0.5), radius: 2, y: 1)
        }
    }
}

extension View {
    func glass(radius: CGFloat? = nil, notice: Bool = false) -> some View { modifier(Glass(radius: radius, notice: notice)) }
    func panelBackground() -> some View { modifier(PanelBackground()) }
}

/// Linha de uma lista: sem fundo, com contorno quando tem foco (como no GoatTV Android).
struct RowButtonStyle: ButtonStyle {
    var outline: AnyShapeStyle = AnyShapeStyle(Color.white)
    /// A lista desenha um só destaque que desliza entre as linhas ([slidingHighlight]): a linha não desenha o seu.
    var sliding = false
    /// A linha do canal a dar (ver [rowTick]).
    var marked = false
    /// A folga por cima e por baixo do conteúdo da linha.
    static let edge: CGFloat = 10

    func makeBody(configuration: Configuration) -> some View {
        RowButton(configuration: configuration, outline: outline, sliding: sliding, marked: marked)
    }

    private struct RowButton: View {
        let configuration: Configuration
        let outline: AnyShapeStyle
        let sliding: Bool
        let marked: Bool
        @Environment(\.isFocused) private var focused
        @Environment(\.panelLook) private var look
        @Environment(\.rail) private var rail
        @Environment(\.corners) private var corners

        var body: some View {
            if sliding {
                configuration.label
                    .padding(.horizontal, 18)
                    .padding(.vertical, RowButtonStyle.edge)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    // Modo TV Pro: cada linha num cartão cinzento.
                    .background(RoundedRectangle(cornerRadius: corners.row, style: .continuous).fill(look == Prefs.PanelLook.solid ? Theme.solidRow : .clear))
                    .rowTick(marked, focused: focused)
                    .contentShape(Rectangle())
                    .rowFocusAnchor(focused)
            } else if let rail {
                railRow(rail)
            } else {
                plain
            }
        }

        /// Com a barra de luz: a barra por trás da linha com foco, sem contorno nem a linha crescer.
        private func railRow(_ rail: Color) -> some View {
            configuration.label
                .padding(.horizontal, 18)
                .padding(.vertical, RowButtonStyle.edge)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background {
                    if focused {
                        RailHighlight(color: rail)
                    } else {
                        RoundedRectangle(cornerRadius: corners.row, style: .continuous)
                            .fill(configuration.isPressed ? Color.white.opacity(0.2) : (look == Prefs.PanelLook.solid ? Theme.solidRow : .clear))
                    }
                }
                .animation(.easeOut(duration: 0.12), value: focused)
        }

        private var plain: some View {
            let soft = look == Prefs.PanelLook.shadow
            return configuration.label
                .padding(.horizontal, 18)
                .padding(.vertical, RowButtonStyle.edge)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: corners.row, style: .continuous)
                        .fill(focused ? (soft ? Theme.shadowFocus : Color.white.opacity(0.12))
                              : (configuration.isPressed ? Color.white.opacity(0.2) : (look == Prefs.PanelLook.solid ? Theme.solidRow : .clear)))
                )
                .overlay(
                    RoundedRectangle(cornerRadius: corners.row, style: .continuous)
                        .strokeBorder(outline, lineWidth: focused && !soft ? 3 : 0)
                )
                .scaleEffect(focused && look == Prefs.PanelLook.glass ? 1.02 : 1)
                .animation(.easeOut(duration: 0.12), value: focused)
        }
    }
}

/// Botão normal da app (ecrãs de erro, ativação).
struct PillButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        PillButton(configuration: configuration)
    }

    private struct PillButton: View {
        let configuration: Configuration
        @Environment(\.isFocused) private var focused

        var body: some View {
            configuration.label
                .font(.goat(.headline))
                .foregroundStyle(focused ? Color.black : Theme.text)
                .padding(.horizontal, 40)
                .padding(.vertical, 18)
                .background(Capsule().fill(focused ? Color.white : Color.white.opacity(0.12)))
                .scaleEffect(focused ? 1.06 : 1)
                .animation(.easeOut(duration: 0.12), value: focused)
        }
    }
}

/// Logótipo de um canal (vem da lista; sem logótipo, as iniciais).
struct ChannelLogo: View {
    let url: URL?
    let name: String
    var size = CGSize(width: 96, height: 60)
    /// Por cima do vídeo (HUD, zapping): uma sombra suave com a forma do logótipo, para se separar da imagem. Os escuros
    /// sem fundo próprio levam antes um brilho claro (uma sombra escura não os salvava), como no Android.
    var shadow = false
    @State private var measured = false
    /// Escuro: o que já se sabia deste url (logo ao aparecer) ou o que se acabou de medir.
    private var dark: Bool { measured || (shadow && url.flatMap(LogoTone.cached) == true) }

    var body: some View {
        ZStack {
            if let url {
                AsyncImage(url: url, transaction: Transaction(animation: nil)) { phase in
                    switch phase {
                    case .success(let image):
                        image.resizable().scaledToFit()
                            .shadow(color: shadow ? (dark ? .white.opacity(0.55) : .black.opacity(0.7)) : .clear,
                                    radius: shadow ? (dark ? 12 : 4) : 0, y: shadow && !dark ? 1 : 0)
                            // O brilho dos escuros: um segundo, mais perto, para se ver em cima de imagens claras (o do Android
                            // desfoca-se numa cópia pequena e fica largo ao crescer).
                            .shadow(color: shadow && dark ? .white.opacity(0.45) : .clear, radius: shadow && dark ? 4 : 0)
                    default: initials
                    }
                }
            } else {
                initials
            }
        }
        .frame(width: size.width, height: size.height)
        .task(id: shadow ? url : nil) {
            measured = false
            guard shadow, let url else { return }
            measured = await LogoTone.isDark(url)
        }
    }

    private var initials: some View {
        Text(String(name.split(separator: " ").prefix(2).compactMap(\.first)).uppercased())
            .font(.goat(size: size.height * 0.36, weight: .bold))
            .foregroundStyle(Theme.textFaint)
    }
}

/// Barra de progresso do programa.
struct ProgressLine: View {
    let value: Double
    var height: CGFloat = 4
    /// A cor da barra (escura numa linha com a placa branca do seletor branco).
    var tint: Color = .white

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(tint.opacity(0.18))
                Capsule().fill(tint.opacity(0.85)).frame(width: geo.size.width * value)
            }
        }
        .frame(height: height)
    }
}

/// Tamanhos de letra dos painéis (os do Android a dobrar: o tvOS desenha 1920×1080 pontos).
enum Fonts {
    /// Tamanho do texto das definições (pequeno 0,9, normal 1, grande 1,15).
    static var scale: CGFloat = 1

    static var panelTitle: Font { .goat(size: 42 * scale, weight: .bold) }
    static var panelSubtitle: Font { .goat(size: 23 * scale) }
    static var rowTitle: Font { .goat(size: 29 * scale, weight: .semibold) }
    /// A altura de uma linha de texto do [rowTitle] (o Inter tem 1,21 vezes o tamanho da letra).
    static var rowTitleHeight: CGFloat { (29 * scale * 1.21).rounded(.up) }
    static var rowSubtitle: Font { .goat(size: 23 * scale) }
    static var rowValue: Font { .goat(size: 25 * scale) }
    static var section: Font { .goat(size: 22 * scale, weight: .bold) }
}

/// Linha dos painéis como no Android: com foco fica branca e o texto escuro; a selecionada (ex.: o grupo em que se
/// está) tem um fundo claro translúcido.
struct FillRowStyle: ButtonStyle {
    var selected = false
    /// Nas listas com o destaque a deslizar: a linha atual (o grupo aberto) leva o traço da esquerda, sem fundo (ver [rowTick]).
    var marked = false
    /// A lista desenha um só destaque que desliza ([slidingHighlight]): a linha só diz onde está quando tem foco.
    var sliding = false
    /// A folga por cima e por baixo do conteúdo da linha.
    static let edge: CGFloat = 14

    func makeBody(configuration: Configuration) -> some View {
        FillRow(configuration: configuration, selected: selected, marked: marked, sliding: sliding)
    }

    private struct FillRow: View {
        let configuration: Configuration
        let selected: Bool
        let marked: Bool
        let sliding: Bool
        @Environment(\.isFocused) private var focused
        @Environment(\.panelLook) private var look
        @Environment(\.rail) private var rail
        @Environment(\.corners) private var corners

        /// Tema Sombra suave: o foco é um fundo claro e o item atual não leva fundo (pareceria um segundo foco).
        private var soft: Bool { look == Prefs.PanelLook.shadow }

        var body: some View {
            if sliding {
                configuration.label
                    .foregroundStyle(Theme.text)
                    .padding(.horizontal, 24)
                    .padding(.vertical, FillRowStyle.edge)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(
                        RoundedRectangle(cornerRadius: corners.row, style: .continuous)
                            .fill(selected && !focused && !soft ? Color.white.opacity(0.16) : (look == Prefs.PanelLook.solid ? Theme.solidRow : .clear))
                    )
                    .rowTick(marked && !soft, focused: focused)
                    .contentShape(Rectangle())
                    .rowFocusAnchor(focused)
            } else if let rail {
                railRow(rail)
            } else {
                plain
            }
        }

        /// Com a barra de luz: o texto fica branco e a barra vai por trás (a linha atual mantém o fundo claro).
        private func railRow(_ rail: Color) -> some View {
            configuration.label
                .foregroundStyle(Theme.text)
                .padding(.horizontal, 24)
                .padding(.vertical, FillRowStyle.edge)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background {
                    if focused {
                        RailHighlight(color: rail)
                    } else {
                        RoundedRectangle(cornerRadius: corners.row, style: .continuous)
                            .fill(selected ? Color.white.opacity(0.16) : (look == Prefs.PanelLook.solid ? Theme.solidRow : .clear))
                    }
                }
                .animation(.easeOut(duration: 0.12), value: focused)
        }

        private var plain: some View {
            configuration.label
                .foregroundStyle(focused && !soft ? Color.black : Theme.text)
                .padding(.horizontal, 24)
                .padding(.vertical, FillRowStyle.edge)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: corners.row, style: .continuous)
                        .fill(focused ? (soft ? Theme.shadowFocus : Color.white)
                              : (selected && !soft ? Color.white.opacity(0.16) : (look == Prefs.PanelLook.solid ? Theme.solidRow : .clear)))
                )
                // No tema Sombra as linhas não crescem com o foco: só muda a cor.
                .scaleEffect(focused && look == Prefs.PanelLook.glass ? 1.02 : 1)
                .animation(.easeOut(duration: 0.12), value: focused)
        }
    }
}

/// O conteúdo de uma linha: título, subtítulo opcional por baixo e algo à direita.
struct RowContent<Trailing: View>: View {
    let title: String
    var subtitle: String?
    @ViewBuilder var trailing: () -> Trailing

    var body: some View {
        HStack(spacing: 20) {
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(Fonts.rowTitle).lineLimit(1)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle).font(Fonts.rowSubtitle).opacity(0.82).lineLimit(1)
                }
            }
            Spacer(minLength: 12)
            trailing()
        }
    }
}

extension RowContent where Trailing == EmptyView {
    init(title: String, subtitle: String? = nil) {
        self.init(title: title, subtitle: subtitle) { EmptyView() }
    }
}

/// Interruptor desenhado (o Toggle do tvOS ocupa a linha toda).
struct SwitchMark: View {
    let on: Bool

    var body: some View {
        Capsule()
            .fill(on ? AnyShapeStyle(Theme.accent) : AnyShapeStyle(Color.gray.opacity(0.45)))
            .frame(width: 64, height: 36)
            .overlay(alignment: on ? .trailing : .leading) {
                Circle().fill(Color.white).frame(width: 28, height: 28).padding(4).shadow(radius: 2)
            }
            .animation(.easeOut(duration: 0.15), value: on)
    }
}

extension EnvironmentValues {
    /// O aspeto dos painéis (Prefs.panelLook): vidro, sombra, ou sombra com o seletor branco.
    @Entry var panelLook: String = Prefs.PanelLook.glass
    /// A cor da barra de luz das listas (Definições → Aspeto → Seletor), ou nil para o contorno (sempre no tema Sombra).
    @Entry var rail: Color? = nil

    /// Os painéis do player fecham sozinhos sem mexer: cada tecla lá dentro avisa (true enquanto se escreve num
    /// campo, para não fechar a meio).
    @Entry var panelActivity: (_ typing: Bool) -> Void = { _ in }
}

/// Visível (olho) ou escondido (olho riscado, esbatido), como no Android.
struct EyeMark: View {
    let visible: Bool

    var body: some View {
        Image(systemName: visible ? "eye" : "eye.slash")
            .font(.system(size: 28, weight: .semibold))
            .opacity(visible ? 1 : 0.4)
            .frame(width: 64, height: 36)
    }
}

/// Teclado numérico para o PIN parental (4 dígitos).
struct PinPad: View {
    @Environment(AppModel.self) private var model
    @Environment(\.panelActivity) private var panelActivity
    let title: String
    var subtitle: String?
    /// Devolve false se o PIN estiver errado (limpa e avisa).
    let onPin: (String) -> Bool

    @State private var digits = ""
    @State private var wrong = false
    /// Quanto falta para se poder tentar outra vez, depois de demasiadas tentativas.
    @State private var waitMessage: String?
    @FocusState private var focus: String?

    init(title: String, subtitle: String? = nil, onPin: @escaping (String) -> Bool) {
        self.title = title
        self.subtitle = subtitle
        self.onPin = onPin
    }

    var body: some View {
        VStack(spacing: 28) {
            Text(title).font(Fonts.rowTitle)
            if let subtitle { Text(subtitle).font(Fonts.rowSubtitle).foregroundStyle(Theme.textDim) }
            HStack(spacing: 22) {
                ForEach(0..<4, id: \.self) { i in
                    Circle()
                        .fill(i < digits.count ? Color.white : Color.white.opacity(0.18))
                        .frame(width: 22, height: 22)
                }
            }
            .padding(.vertical, 8)
            if wrong {
                Text(waitMessage ?? "✕").font(Fonts.rowTitle).foregroundStyle(Theme.error)
            }
            VStack(spacing: 14) {
                ForEach([["1", "2", "3"], ["4", "5", "6"], ["7", "8", "9"], ["", "0", "⌫"]], id: \.self) { row in
                    HStack(spacing: 14) {
                        ForEach(row, id: \.self) { key in
                            if key.isEmpty {
                                Color.clear.frame(width: 110, height: 80)
                            } else {
                                Button { press(key) } label: {
                                    Text(key).font(.goat(size: 34, weight: .semibold)).frame(width: 110, height: 80)
                                }
                                .buttonStyle(KeyButtonStyle())
                                .focused($focus, equals: key)
                            }
                        }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity)
        .onChange(of: digits) { _, _ in panelActivity(false) }
        .task {
            try? await Task.sleep(for: .milliseconds(60))
            focus = "5"
        }
    }

    private func press(_ key: String) {
        wrong = false
        if key == "⌫" {
            if !digits.isEmpty { digits.removeLast() }
            return
        }
        guard digits.count < 4 else { return }
        digits += key
        if digits.count == 4 {
            if !onPin(digits) {
                wrong = true
                waitMessage = model.pinWaitMessage()
                digits = ""
            }
        }
    }

    private struct KeyButtonStyle: ButtonStyle {
        func makeBody(configuration: Configuration) -> some View { Key(configuration: configuration) }

        private struct Key: View {
            let configuration: Configuration
            @Environment(\.isFocused) private var focused

            var body: some View {
                configuration.label
                    .foregroundStyle(focused ? Color.black : Theme.text)
                    .background(RoundedRectangle(cornerRadius: Corners.side.control).fill(focused ? Color.white : Color.white.opacity(0.1)))
                    .scaleEffect(focused ? 1.06 : 1)
                    .animation(.easeOut(duration: 0.1), value: focused)
            }
        }
    }
}

// MARK: Destaque que desliza

/// Onde está a linha com foco de uma lista (só a que tem foco publica).
struct RowFocusKey: PreferenceKey {
    static let defaultValue: Anchor<CGRect>? = nil
    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) { value = value ?? nextValue() }
}

/// A barra de luz (como drawRail no Android): sem caixa, uma faixa suave da cor a desvanecer para a direita e uma barra
/// curta a brilhar na borda esquerda. Duas formas e um gradiente por trás do texto: o seletor mais leve de mover.
struct RailHighlight: View {
    let color: Color
    @Environment(\.corners) private var corners

    var body: some View {
        let radius = corners.row
        GeometryReader { geo in
            let h = geo.size.height
            let bar = h * 0.56
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .fill(LinearGradient(stops: [
                        .init(color: color.opacity(0.42), location: 0),
                        .init(color: color.opacity(0.14), location: 0.45),
                        .init(color: color.opacity(0), location: 0.85),
                    ], startPoint: .leading, endPoint: .trailing))
                // O brilho à volta da barra.
                Capsule(style: .continuous)
                    .fill(color.opacity(0.35))
                    .frame(width: 18, height: bar + 12)
                    .offset(y: (h - bar) / 2 - 6)
                Capsule(style: .continuous)
                    .fill(color.mix(with: .white, by: 0.25))
                    .frame(width: 12, height: bar)
                    .offset(y: (h - bar) / 2)
            }
            .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
        }
    }
}

/// Como no Android (e na Apple TV): um só destaque que desliza de linha em linha em vez de cada linha acender e apagar.
private let highlightSpring = Animation.spring(response: 0.28, dampingFraction: 1)

struct SlidingHighlight: ViewModifier {
    /// A placa branca dos grupos (pintada em "diferença": o texto por baixo fica escuro); senão contorno e véu.
    let plate: Bool
    let outline: AnyShapeStyle
    @Environment(\.panelLook) private var look
    @Environment(\.rail) private var rail
    @Environment(\.corners) private var corners

    func body(content: Content) -> some View {
        let radius = corners.row
        if let rail {
            // A barra de luz: um só seletor em todas as listas, também nos grupos (sem a placa branca), como no Android.
            content
                .backgroundPreferenceValue(RowFocusKey.self) { anchor in
                    GeometryReader { geo in
                        if let anchor {
                            let r = geo[anchor]
                            RailHighlight(color: rail)
                                .frame(width: r.width, height: r.height)
                                .offset(x: r.minX, y: r.minY)
                                .animation(highlightSpring, value: r)
                        }
                    }
                    .allowsHitTesting(false)
                }
        } else if look == Prefs.PanelLook.shadow {
            // Tema Sombra suave: só um fundo claro por baixo da linha, sem placa nem contorno.
            content
                .backgroundPreferenceValue(RowFocusKey.self) { anchor in
                    GeometryReader { geo in
                        if let anchor {
                            let r = geo[anchor]
                            RoundedRectangle(cornerRadius: radius, style: .continuous)
                                .fill(Theme.shadowFocus)
                                .frame(width: r.width, height: r.height)
                                .offset(x: r.minX, y: r.minY)
                                .animation(highlightSpring, value: r)
                        }
                    }
                    .allowsHitTesting(false)
                }
        } else if plate || look == Prefs.PanelLook.solid {
            // A placa branca (no Modo TV Pro, sempre: como o seletor branco do Android).
            content
                .overlayPreferenceValue(RowFocusKey.self) { anchor in
                    GeometryReader { geo in
                        if let anchor {
                            let r = geo[anchor]
                            RoundedRectangle(cornerRadius: radius, style: .continuous)
                                .fill(Color.white)
                                .frame(width: r.width, height: r.height)
                                .offset(x: r.minX, y: r.minY)
                                .animation(highlightSpring, value: r)
                        }
                    }
                    .blendMode(.difference)
                    .allowsHitTesting(false)
                }
                .compositingGroup()
        } else {
            content
                .backgroundPreferenceValue(RowFocusKey.self) { anchor in
                    GeometryReader { geo in
                        if let anchor {
                            let r = geo[anchor]
                            RoundedRectangle(cornerRadius: radius, style: .continuous)
                                .fill(Color.white.opacity(0.12))
                                .frame(width: r.width, height: r.height)
                                .offset(x: r.minX, y: r.minY)
                                .animation(highlightSpring, value: r)
                        }
                    }
                    .allowsHitTesting(false)
                }
                .overlayPreferenceValue(RowFocusKey.self) { anchor in
                    GeometryReader { geo in
                        if let anchor {
                            let r = geo[anchor]
                            RoundedRectangle(cornerRadius: radius, style: .continuous)
                                .strokeBorder(outline, lineWidth: 3)
                                .frame(width: r.width, height: r.height)
                                .offset(x: r.minX, y: r.minY)
                                .animation(highlightSpring, value: r)
                        }
                    }
                    .allowsHitTesting(false)
                }
        }
    }
}

extension View {
    /// A linha atual (o grupo aberto, o canal a dar): um traço claro e curto à esquerda, no sítio da barra de luz do
    /// seletor, que some quando ele lá chega (o RowMark.Tick do Android).
    func rowTick(_ marked: Bool, focused: Bool) -> some View {
        overlay(alignment: .leading) {
            if marked {
                Capsule(style: .continuous)
                    .fill(Color.white.opacity(0.55))
                    .frame(width: 6, height: 40)
                    .opacity(focused ? 0 : 1)
                    .animation(.easeOut(duration: 0.15), value: focused)
            }
        }
    }

    /// Esta linha é a do destaque enquanto tiver foco.
    func rowFocusAnchor(_ focused: Bool) -> some View {
        anchorPreference(key: RowFocusKey.self, value: .bounds) { focused ? $0 : nil }
    }

    /// Desenha o destaque da lista (ver [SlidingHighlight]); as linhas usam o estilo com `sliding: true`.
    func slidingHighlight(plate: Bool = false, outline: AnyShapeStyle = AnyShapeStyle(Color.white)) -> some View {
        modifier(SlidingHighlight(plate: plate, outline: outline))
    }
}

/// Se um logótipo é escuro e sem fundo próprio (como o isDarkLogo do Android): o brilho médio percebido só das partes
/// não transparentes, numa cópia de 32×32. Com fundo próprio (quase tudo opaco) vê-se sempre. Mede-se uma vez por url.
enum LogoTone {
    @MainActor private static var known: [URL: Bool] = [:]

    @MainActor private static var pending: [URL: Task<Bool, Never>] = [:]

    /// Já medido (sem esperar): um logótipo que volta a aparecer nasce logo com o brilho certo.
    @MainActor static func cached(_ url: URL) -> Bool? { known[url] }

    @MainActor static func isDark(_ url: URL) async -> Bool {
        if let v = known[url] { return v }
        // A medição corre à parte da vista: se ela sair do ecrã a meio (o cartão do zapping fecha), não se perde.
        let task = pending[url] ?? Task { @MainActor in
            let data = try? await URLSession.shared.data(from: url).0
            let v = await Task.detached(priority: .utility) { data.map(measure) ?? false }.value
            if data != nil { known[url] = v }
            pending[url] = nil
            return v
        }
        pending[url] = task
        return await task.value
    }

    private static func measure(_ data: Data) -> Bool {
        guard let image = UIImage(data: data)?.cgImage else { return false }
        let side = 32
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        let drawn = pixels.withUnsafeMutableBytes { buf -> Bool in
            guard let ctx = CGContext(data: buf.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            ctx.interpolationQuality = .medium
            ctx.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard drawn else { return false }
        var opaque = 0
        var light = 0.0
        for i in stride(from: 0, to: pixels.count, by: 4) {
            let a = Double(pixels[i + 3]) / 255
            if a < 0.5 { continue }
            opaque += 1
            // As cores vêm multiplicadas pelo alfa: desfaz-se antes de medir.
            let r = Double(pixels[i]) / 255 / a, g = Double(pixels[i + 1]) / 255 / a, b = Double(pixels[i + 2]) / 255 / a
            light += (0.299 * r * r + 0.587 * g * g + 0.114 * b * b).squareRoot()
        }
        if opaque == 0 || Double(opaque) > Double(side * side) * 0.85 { return false }
        return light / Double(opaque) < 0.38
    }
}
