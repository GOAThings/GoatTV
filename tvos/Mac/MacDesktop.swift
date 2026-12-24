import SwiftUI

/// O que uma janela de computador tem a mais do que um iPad (no iPad é o iPhone/PadPlatform.swift, sempre "não"). Onde os ecrãs
/// partilhados mudam, perguntam por isto.
enum Desktop {
    static let on = true
    static let system = "macOS"
    /// A altura do princípio de cada página, com a procura; por ali também se arrasta a janela.
    static let bar: CGFloat = 60
    /// O que essa faixa acrescenta à margem de cima da página: nada, já conta como margem da janela (ver MacRoot).
    static let strip: CGFloat = 0
    /// A largura do menu: inteiro, e só com os ícones.
    static let menu: CGFloat = 216
    static let rail: CGFloat = 68
    /// A partir de que largura da janela a lista dos canais fica ao lado da imagem, e quanto ocupa.
    static let beside: CGFloat = 690
    static func list(_ window: CGFloat) -> CGFloat { window < 1180 ? 250 : 292 }
    /// O tamanho de um botão: para um rato, o do desenho.
    static func touch(_ size: CGFloat) -> CGFloat { size }
    /// Um balão que se abre por baixo do botão dele (no iPad diz-se ao contrário, ver PadPlatform).
    static let below: Edge = .bottom
}

extension View {
    /// Uma página que ocupa a janela sozinha (juntar a primeira lista) fica numa coluna, com o título e os botões dela.
    func desktopPage() -> some View { frame(maxWidth: 720).frame(maxWidth: .infinity) }

    /// O vídeo a encher a janela é o ecrã inteiro do Mac; sair dele (também pelo botão verde ou pelo Esc) volta à página.
    func desktopFullScreen(_ expanded: Binding<Bool>) -> some View { modifier(FullScreen(expanded: expanded)) }

    /// Os menus da barra do Mac: quem sabe o que fazem é o ecrã principal.
    func menuBar(press: @escaping (PlayerKey) -> Bool, open: @escaping (PadPage) -> Void, search: @escaping () -> Void) -> some View {
        onAppear {
            MacCommand.shared.press = press
            MacCommand.shared.open = open
            MacCommand.shared.search = search
        }
        .onDisappear { MacCommand.shared.press = nil }
    }

    /// O Esc a escrever num campo.
    func onEscape(_ action: @escaping () -> Void) -> some View { onExitCommand(perform: action) }

    /// (Só para o teclado do ecrã de um iPad.)
    func searchKeyboard() -> some View { self }
}

private struct FullScreen: ViewModifier {
    @Binding var expanded: Bool

    func body(content: Content) -> some View {
        content
            .onChange(of: expanded) { _, on in MacWindow.shared.setFull(on) }
            .onChange(of: MacWindow.shared.full) { _, on in if !on { expanded = false } }
    }
}
