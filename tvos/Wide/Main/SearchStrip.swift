import GoatCore
import SwiftUI

/// O princípio de uma página: a procura. Escrever nela abre a página dos resultados. Num Mac o Esc sai dela, e o resto da faixa arrasta a
/// janela; num iPad basta tocar-lhe para a abrir, e o X sai dela.
struct SearchStrip: View {
    @Environment(AppModel.self) private var model
    @Binding var text: String
    /// A página dos resultados está aberta: ao sair dela (abriu-se um canal), o teclado volta a ser do vídeo.
    let results: Bool
    /// Outra página tapa esta.
    var hidden = false
    /// Pedido do leitor (ou de outra página): o teclado vem para aqui.
    @Binding var asked: Bool
    let onOpen: () -> Void
    let onLeave: () -> Void
    @FocusState private var typing: Bool

    var body: some View {
        HStack(spacing: 0) {
            // (Só isto: por fora de tudo, punha à vista de um leitor de ecrã o botão escondido do ⌘K.)
            field.accessibilityHidden(hidden)
            Spacer(minLength: 40)
        }
        .padding(.leading, 24).padding(.trailing, 18)
        .frame(height: Desktop.bar)
        .background(WindowDrag())
        .background {
            Button("", action: focus).keyboardShortcut("k", modifiers: .command).opacity(0).accessibilityHidden(true)
        }
        .onChange(of: results) { _, open in if !open { typing = false } }
        .onChange(of: typing) { _, on in if on, !results, !Desktop.on { onOpen() } }
        .onChange(of: asked, initial: true) { _, on in
            guard on else { return }
            asked = false
            focus()
        }
    }

    /// A procura (também com ⌘K), com o que lá está escrito escolhido: o que se escrever fica no lugar dele.
    private func focus() {
        func select() { DispatchQueue.main.async { selectAllText() } }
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

    private func leave() {
        typing = false
        onLeave()
    }

    private var field: some View {
        let height = Desktop.touch(36), shape = RoundedRectangle(cornerRadius: TouchCorners.rest.button(height), style: .continuous)
        return HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").font(.system(size: 13.5, weight: .semibold)).foregroundStyle(Theme.textFaint)
            TextField(model.strings.r("search_hint"), text: $text)
                .textFieldStyle(.plain).font(.goat(size: Desktop.on ? 14 : 16))
                .searchKeyboard()
                .focused($typing)
                .onEscape(leave)
            if !text.isEmpty || (results && !Desktop.on) {
                Button { if text.isEmpty { leave() } else { text = "" } } label: {
                    Image(systemName: "xmark").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.textFaint)
                        .frame(width: 24, height: height).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .help(model.strings.r("close"))
                .accessibilityLabel(model.strings.r("close"))
            } else if !typing, Desktop.on {
                Text(verbatim: "⌘ K").font(.goat(size: 11.5, weight: .semibold)).foregroundStyle(Theme.textFaint)
                    .padding(.horizontal, 7).padding(.vertical, 2)
                    .background(Theme.ink.opacity(0.08), in: RoundedRectangle(cornerRadius: TouchCorners.rest.tag, style: .continuous))
            }
        }
        .padding(.horizontal, 12)
        .frame(maxWidth: Desktop.on ? 340 : 380).frame(height: height)
        .background {
            // (No início está por cima da imagem do canal.)
            shape.fill(Theme.background.opacity(0.55))
            shape.fill(Theme.ink.opacity(typing ? 0.1 : 0.06))
        }
        .overlay { if typing { shape.strokeBorder(Theme.ink.opacity(0.22), lineWidth: 1) } }
        .contentShape(Rectangle())
        .onTapGesture { typing = true }
    }
}
