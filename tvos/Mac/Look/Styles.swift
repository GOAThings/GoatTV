import SwiftUI

/*
 * O aspeto dos botões, dos menus e dos campos: o do iPad (só o que está escrito, sem as caixas cinzentas do macOS), a
 * responder ao rato.
 */

extension View {
    /// Na raiz da app: vale para tudo o que está dentro, folhas incluídas.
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

/// Um botão sem caixa: carrega-se em toda a área dele, e escurece enquanto se carrega.
struct MacButtonStyle: ButtonStyle {
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(Rectangle())
            .opacity(configuration.isPressed ? 0.6 : (enabled ? 1 : 0.4))
    }
}

/// Um interruptor na ponta da linha, com o texto à esquerda (no macOS ficavam os dois encostados).
struct MacToggle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            configuration.label.frame(maxWidth: .infinity, alignment: .leading)
            Toggle("", isOn: configuration.$isOn).labelsHidden().toggleStyle(.switch)
        }
    }
}

/// Um nome à esquerda e o valor dele à direita.
struct MacPair: LabeledContentStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            configuration.label.frame(maxWidth: .infinity, alignment: .leading)
            configuration.content.foregroundStyle(Theme.textFaint)
        }
        .contentShape(Rectangle())
    }
}

/// O anel a rodar da app (o do macOS são riscos cinzentos, que mal se vêem por cima de um vídeo).
struct MacSpinner: ProgressViewStyle {
    func makeBody(configuration: Configuration) -> some View {
        TimelineView(.animation) { timeline in
            SpinnerRing(date: timeline.date, lineWidth: 2.5).frame(width: 22, height: 22)
        }
    }
}
