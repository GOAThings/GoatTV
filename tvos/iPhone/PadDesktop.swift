import SwiftUI

/*
 * O que uma janela de computador tem a mais, ou de outra maneira. Os ecrãs são os mesmos e, onde mudam, perguntam por isto. No
 * iPhone e no iPad é sempre "não", e as cores são as de sempre; o do Mac tem os mesmos nomes (Mac/MacDesktop.swift e
 * Mac/Look/Theme.swift).
 */

enum Desktop {
    static let on = false
}

extension View {
    /// Uma página que ocupa a janela sozinha (juntar a primeira lista): num computador fica numa coluna, com os botões dela.
    func desktopPage() -> some View { self }
}

extension VideoPane {
    /// Os botões por cima do vídeo num computador (num iPad são o overlay e o multiOverlay).
    var desktopControls: some View { EmptyView() }
}

/// O que está por trás de todos os ecrãs.
struct RootBackdrop: View {
    var body: some View { Theme.background.ignoresSafeArea() }
}

/// As linhas das Definições → Aspeto que só um computador tem.
struct DesktopAppearanceRows: View {
    var body: some View { EmptyView() }
}

/// As cores que num computador mudam com o aspeto escolhido.
extension Theme {
    /// O fundo de uma página.
    static let page = background
    /// O que clareia o fundo, sempre translúcido: os cartões, os traços, os trilhos.
    static let ink = Color.white
    /// O botão principal e a opção escolhida, e o que está escrito neles.
    static let solid = Color.white
    static let onSolid = Color.black
    /// Um cartão que aparece por cima de tudo (um lembrete), e a folha da versão nova.
    static let notice = Color(white: 0.16)
    static let updateSheet = hex(0x151821)
    /// O cartão da lista em uso, nas Definições.
    static let listCard = LinearGradient(colors: [hex(0x1D2236), hex(0x12151D)], startPoint: .topLeading, endPoint: .bottomTrailing)
}
