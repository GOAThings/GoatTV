import AppIntents
import Foundation

/// Siri e Atalhos: "Play a channel in GoatTV" → a Siri pergunta qual → a app abre nesse canal (pelo nome, como o "Enviar
/// para a TV": o nome igual, ou o que a comparação das listas de reserva acha sem dúvida; ver AppModel.playByName).
struct PlayChannelIntent: AppIntent {
    static var title: LocalizedStringResource = "Play a channel"
    static var description = IntentDescription("Opens GoatTV on a channel, by its name.")
    static var openAppWhenRun = true

    @Parameter(title: "Channel", requestValueDialog: "Which channel?")
    var channel: String

    @MainActor
    func perform() async throws -> some IntentResult {
        var link = URLComponents()
        link.scheme = "goattv"
        link.host = "play"
        link.queryItems = [URLQueryItem(name: "name", value: channel)]
        if let url = link.url { PhoneLinks.open(url) }
        return .result()
    }
}

/// As frases que a Siri conhece sem configurar nada (cada uma tem de dizer o nome da app).
struct GoatShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: PlayChannelIntent(),
            phrases: [
                "Play a channel in \(.applicationName)",
                "Watch a channel in \(.applicationName)",
                "Open a channel in \(.applicationName)",
            ],
            shortTitle: "Play a channel",
            systemImageName: "play.tv"
        )
    }
}
