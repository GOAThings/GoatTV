import SwiftUI

/*
 * O aspeto dos botões, dos menus e dos campos: o do iPad (só o que está escrito, sem as caixas cinzentas do macOS), a
 * responder ao rato.
 */

extension View {
    /// Na raiz da app: vale para tudo o que está dentro. (Uma folha é outra janela: ver sheetLook.)
    func macLook() -> some View {
        font(.goat(.body))
            .buttonStyle(MacButtonStyle())
            .menuStyle(.button)
            .menuIndicator(.hidden)
            .toggleStyle(MacToggle())
            .labeledContentStyle(MacPair())
            .textFieldStyle(.plain)
            .formStyle(.grouped)
            .progressViewStyle(MacSpinner())
            .tint(Theme.sky)
            // Para os ecrãs partilhados, a janela é um iPad com espaço (as medidas são as dela, ver PadFrame), e a app está
            // sempre à frente: num Mac o canal continua com a janela atrás das outras.
            .environment(\.horizontalSizeClass, .regular)
            .environment(\.verticalSizeClass, .regular)
            .environment(\.scenePhase, .active)
    }
}

enum MacLook {
    /// As barras de deslocamento finas, por cima do que se vê e só a deslizar, também com um rato ligado (as largas, sempre à
    /// vista, comiam a ponta das listas). Quem as pediu sempre à vista nas Definições do Sistema continua a tê-las. Vale só
    /// enquanto a app está aberta: não fica gravado.
    static func thinScrollBars() {
        let key = "AppleShowScrollBars", defaults = UserDefaults.standard
        guard defaults.string(forKey: key) != "Always" else { return }
        var arguments = defaults.volatileDomain(forName: UserDefaults.argumentDomain)
        arguments[key] = "WhenScrolling"
        defaults.removeVolatileDomain(forName: UserDefaults.argumentDomain)
        defaults.setVolatileDomain(arguments, forName: UserDefaults.argumentDomain)
    }
}

extension View {
    /// A letra do iPad numa linha de uma lista. (A lista do macOS põe a dela, mais pequena, em cada linha: só de dentro é que se muda.)
    @ViewBuilder fileprivate func rowFont(_ row: Bool) -> some View {
        if row { font(.goat(.body)) } else { self }
    }
}

/// Um botão sem caixa: carrega-se em toda a área dele (numa lista, em toda a linha), e escurece enquanto se carrega. O que
/// apaga coisas fica a vermelho.
struct MacButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var enabled
    @Environment(\.listRow) private var row

    func makeBody(configuration: Configuration) -> some View {
        colored(configuration)
            .rowFont(row)
            .frame(maxWidth: row ? .infinity : nil, minHeight: row ? 30 : nil, alignment: .leading)
            .contentShape(Rectangle())
            .opacity(configuration.isPressed ? 0.6 : (enabled ? 1 : 0.4))
    }

    @ViewBuilder private func colored(_ configuration: Configuration) -> some View {
        if configuration.role == .destructive { configuration.label.foregroundStyle(Theme.error) } else { configuration.label }
    }
}

/// Um interruptor na ponta da linha, com o texto à esquerda (no macOS ficavam os dois encostados). Um clique em qualquer sítio da
/// linha muda-o.
struct MacToggle: ToggleStyle {
    @Environment(\.listRow) private var row

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            // (O nome vai no interruptor, para quem usa o VoiceOver.)
            configuration.label.frame(maxWidth: .infinity, alignment: .leading).accessibilityHidden(true)
            Toggle(isOn: configuration.$isOn) { configuration.label }.labelsHidden().toggleStyle(.switch)
        }
        .rowFont(row)
        .contentShape(Rectangle())
        .onTapGesture { configuration.isOn.toggle() }
    }
}

/// Um nome à esquerda e o valor dele à direita.
struct MacPair: LabeledContentStyle {
    @Environment(\.listRow) private var row

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            configuration.label.frame(maxWidth: .infinity, alignment: .leading)
            configuration.content.foregroundStyle(Theme.textFaint)
        }
        .rowFont(row)
        .contentShape(Rectangle())
    }
}

/// O anel a rodar da app (o do macOS são riscos cinzentos, que mal se vêem por cima de um vídeo): da cor da escrita, ou branco por
/// cima de uma imagem.
struct MacSpinner: ProgressViewStyle {
    @Environment(\.onPicture) private var onPicture

    func makeBody(configuration: Configuration) -> some View {
        let color = onPicture ? OnPicture.text : Theme.ink
        TimelineView(.animation) { timeline in
            let turn = timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 0.9) / 0.9 * 360
            ZStack {
                Circle().stroke(color.opacity(0.18), lineWidth: 2.5)
                Circle().trim(from: 0, to: 0.28).stroke(color, style: StrokeStyle(lineWidth: 2.5, lineCap: .round)).rotationEffect(.degrees(turn - 90))
            }
            .padding(1.25)
            .frame(width: 22, height: 22)
        }
    }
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
