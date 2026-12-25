import SwiftUI

/// Primeira vez: ligar uma conta GOAT (recomendado) ou usar listas só nesta TV (como no GoatTV Android).
struct WelcomeView: View {
    @Environment(AppModel.self) private var model
    @FocusState private var focus: String?

    var body: some View {
        let s = model.strings
        VStack(spacing: 30) {
            // O logótipo já diz o nome da app: por baixo dele, só a pergunta.
            BrandMark(scale: 0.72).padding(.bottom, 22)
            Text(s.t("How do you want to add your channels?", "Como queres juntar os teus canais?"))
                .font(.goat(size: 44, weight: .bold)).multilineTextAlignment(.center)
                .padding(.bottom, 26)
            HStack(alignment: .top, spacing: 34) {
                card(
                    id: "account",
                    badge: s.t("RECOMMENDED", "RECOMENDADO"),
                    title: s.t("GOAT account", "Conta GOAT"),
                    body: s.t("Your playlists, favourites and settings stay in your account and are the same on every device. You add playlists at thegoat.systems.",
                              "As listas, os favoritos e as definições ficam na conta e são os mesmos em todos os aparelhos. As listas juntam-se em thegoat.systems.")
                ) { model.connectAccount() }
                card(
                    id: "local",
                    badge: nil,
                    title: s.t("Playlists on this TV", "Listas nesta TV"),
                    body: s.t("No account: add Xtream or M3U playlists here with the remote. Everything stays on this TV only.",
                              "Sem conta: junta listas Xtream ou M3U aqui com o comando. Fica tudo só nesta TV.")
                ) { model.startLocal() }
            }
        }
        // Só a página, sem painel, como nos computadores: o logótipo, a pergunta e os dois cartões.
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.background.ignoresSafeArea())
        .task {
            try? await Task.sleep(for: .milliseconds(80))
            focus = "account"
        }
    }

    private func card(id: String, badge: String?, title: String, body: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 16) {
                if let badge {
                    Text(badge)
                        .font(.goat(size: 20, weight: .heavy))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 4)
                        .background(RoundedRectangle(cornerRadius: Corners.side.small, style: .continuous).fill(Theme.accent))
                }
                Text(title).font(.goat(size: 38, weight: .bold))
                Text(body).font(.goat(size: 26)).opacity(0.8).fixedSize(horizontal: false, vertical: true)
            }
            .frame(width: 640, alignment: .topLeading)
        }
        .buttonStyle(CardButtonStyle())
        .focused($focus, equals: id)
    }
}

/// Cartão de escolha: com foco fica branco com texto escuro, como as linhas das listas.
struct CardButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View { Card(configuration: configuration) }

    private struct Card: View {
        let configuration: Configuration
        @Environment(\.isFocused) private var focused

        var body: some View {
            configuration.label
                .foregroundStyle(focused ? Color.black : Theme.text)
                .padding(36)
                .frame(minHeight: 300, alignment: .topLeading)
                .background(RoundedRectangle(cornerRadius: Corners.side.panel, style: .continuous).fill(focused ? Color.white : Color.white.opacity(0.08)))
                .scaleEffect(focused ? 1.03 : 1)
                .animation(.easeOut(duration: 0.15), value: focused)
        }
    }
}
