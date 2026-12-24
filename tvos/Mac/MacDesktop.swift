import GoatCore
import SwiftUI

/// O que uma janela de computador tem a mais do que um iPad (no iPad é o iPhone/PadDesktop.swift, sempre "não"). Onde os ecrãs
/// partilhados mudam, perguntam por isto.
enum Desktop {
    static let on = true
    /// A altura do princípio de cada página, com a procura; por ali também se arrasta a janela.
    static let bar: CGFloat = 60
}

/// O princípio de uma página: a procura (escrever nela abre a página dos resultados, o Esc sai dela). O resto da faixa arrasta a
/// janela.
struct DesktopStrip: View {
    @Environment(AppModel.self) private var model
    @Binding var text: String
    /// A página dos resultados está aberta: ao sair dela (abriu-se um canal), o teclado volta a ser do vídeo.
    let results: Bool
    /// Pedido do leitor (ou de outra página): o teclado vem para aqui.
    @Binding var asked: Bool
    let onLeave: () -> Void
    @FocusState private var typing: Bool

    var body: some View {
        HStack(spacing: 0) {
            field
            Spacer(minLength: 40)
        }
        .padding(.leading, 24).padding(.trailing, 18)
        .frame(height: Desktop.bar)
        .background(WindowDrag())
        .background {
            Button("", action: focus).keyboardShortcut("k", modifiers: .command).opacity(0).accessibilityHidden(true)
        }
        .onChange(of: results) { _, open in if !open { typing = false } }
        .onChange(of: asked, initial: true) { _, on in
            guard on else { return }
            asked = false
            focus()
        }
    }

    /// ⌘K: a procura, com o que lá está escrito escolhido (o que se escrever fica no lugar dele).
    private func focus() {
        func select() { DispatchQueue.main.async { NSApp.sendAction(#selector(NSText.selectAll(_:)), to: nil, from: nil) } }
        if typing { return select() }
        // (Numa página que acabou de abrir, o campo só aceita o teclado um instante depois de aparecer.)
        for wait in [0, 0.06, 0.2] {
            DispatchQueue.main.asyncAfter(deadline: .now() + wait) {
                guard !typing else { return }
                typing = true
                select()
            }
        }
    }

    private var field: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").font(.system(size: 13.5, weight: .semibold)).foregroundStyle(Theme.textFaint)
            TextField(model.strings.r("search_hint"), text: $text)
                .textFieldStyle(.plain).font(.goat(size: 14))
                .focused($typing)
                .onExitCommand {
                    typing = false
                    onLeave()
                }
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.textFaint) }
                    .help(model.strings.r("close"))
                    .accessibilityLabel(model.strings.r("close"))
            } else if !typing {
                Text(verbatim: "⌘ K").font(.goat(size: 11.5, weight: .semibold)).foregroundStyle(Theme.textFaint)
                    .padding(.horizontal, 7).padding(.vertical, 2)
                    .background(Theme.ink.opacity(0.08), in: RoundedRectangle(cornerRadius: 5, style: .continuous))
            }
        }
        .padding(.horizontal, 12)
        .frame(maxWidth: 340).frame(height: 36)
        .background {
            // (No início está por cima da imagem do canal.)
            RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.background.opacity(0.55))
            RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.ink.opacity(typing ? 0.1 : 0.06))
        }
        .overlay { if typing { RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(Theme.ink.opacity(0.22), lineWidth: 1) } }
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
