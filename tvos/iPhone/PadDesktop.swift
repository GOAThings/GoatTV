import SwiftUI

/// O que uma janela de computador tem a mais do que um iPad: os ecrãs são os mesmos e, onde o desenho muda, perguntam por
/// isto. No iPad é sempre "não"; o do Mac está em Mac/MacDesktop.swift, com os mesmos nomes.
enum Desktop {
    static let on = false
    /// A altura da faixa de cima da janela: a procura, e por onde se arrasta.
    static let bar: CGFloat = 0
}

/// A faixa de cima (só num computador).
struct DesktopStrip: View {
    @Binding var text: String
    /// A página dos resultados está aberta.
    let results: Bool
    let onLeave: () -> Void

    var body: some View { EmptyView() }
}

extension View {
    /// O espaço que uma página deixa no fim, para o mini-leitor não tapar as últimas linhas.
    func pageRoom(_ height: CGFloat) -> some View {
        safeAreaInset(edge: .bottom, spacing: 0) { Color.clear.frame(height: height) }
    }

    /// Uma página que ocupa a janela sozinha (juntar a primeira lista): num computador fica numa coluna, com os botões dela.
    func desktopPage() -> some View { self }

    /// O vídeo a encher a janela leva-a para o ecrã inteiro (só num computador).
    func desktopFullScreen(_ expanded: Binding<Bool>) -> some View { self }
}

extension VideoPane {
    /// Os botões por cima do vídeo num computador (num iPad são o overlay e o multiOverlay).
    var desktopControls: some View { EmptyView() }
}

/// As linhas das Definições → Aspeto que só um computador tem.
struct DesktopAppearanceRows: View {
    var body: some View { EmptyView() }
}
