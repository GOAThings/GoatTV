import GoatCore
import SwiftUI

/// O que uma janela de computador tem a mais do que um iPad (no iPad é o iPhone/PadDesktop.swift, sempre "não"). Os ecrãs
/// são os mesmos; onde o desenho muda, perguntam por isto, como os dos tablets no Windows (ui/tablet/Desktop.kt).
enum Desktop {
    static let on = true
    /// A altura da faixa de cima da janela: a procura, e por onde se arrasta.
    static let bar: CGFloat = 48
}

/// A faixa de cima, ao lado do menu: a procura (escrever nela abre a página dos resultados, o Esc sai dela). O resto dela
/// arrasta a janela.
struct DesktopStrip: View {
    @Environment(AppModel.self) private var model
    @Binding var text: String
    /// A página dos resultados está aberta: ao sair dela (abriu-se um canal), o teclado volta a ser do vídeo.
    let results: Bool
    let onLeave: () -> Void
    @FocusState private var typing: Bool

    var body: some View {
        HStack(spacing: 0) {
            field
            Spacer(minLength: 60)
        }
        .padding(.horizontal, 18)
        .frame(height: Desktop.bar)
        .background(WindowDrag())
        .background {
            Button("", action: focus).keyboardShortcut("k", modifiers: .command).opacity(0).accessibilityHidden(true)
        }
        .onChange(of: results) { _, open in if !open { typing = false } }
    }

    /// ⌘K: a procura, com o que lá está escrito escolhido (o que se escrever fica no lugar dele).
    private func focus() {
        typing = true
        DispatchQueue.main.async { NSApp.sendAction(#selector(NSText.selectAll(_:)), to: nil, from: nil) }
    }

    private var field: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.textFaint)
            TextField(model.strings.r("search_hint"), text: $text)
                .textFieldStyle(.plain).font(.goat(size: 14.5))
                .focused($typing)
                .onExitCommand {
                    typing = false
                    onLeave()
                }
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.textFaint) }
                    .accessibilityLabel(model.strings.r("close"))
            } else if !typing {
                Text(verbatim: "⌘ K").font(.goat(size: 12, weight: .semibold)).foregroundStyle(Theme.textFaint)
                    .padding(.horizontal, 7).padding(.vertical, 2)
                    .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 5, style: .continuous))
            }
        }
        .padding(.horizontal, 12)
        .frame(maxWidth: 460).frame(height: 34)
        .background(Color.white.opacity(typing ? 0.1 : 0.065), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
        .overlay { if typing { RoundedRectangle(cornerRadius: 9, style: .continuous).strokeBorder(Color.white.opacity(0.22), lineWidth: 1) } }
        .contentShape(Rectangle())
        .onTapGesture { typing = true }
    }
}

extension View {
    /// Uma página que ocupa a janela sozinha (juntar a primeira lista) fica numa coluna, com o título e os botões dela.
    func desktopPage() -> some View { frame(maxWidth: 720).frame(maxWidth: .infinity) }

    /// O vídeo a encher a janela é o ecrã inteiro do Mac; sair dele (também pelo botão verde ou pelo Esc) volta à página.
    func desktopFullScreen(_ expanded: Binding<Bool>) -> some View { modifier(FullScreen(expanded: expanded)) }
}

private struct FullScreen: ViewModifier {
    @Binding var expanded: Bool

    func body(content: Content) -> some View {
        content
            .onChange(of: expanded) { _, on in MacWindow.shared.setFull(on) }
            .onChange(of: MacWindow.shared.full) { _, on in if !on { expanded = false } }
    }
}
