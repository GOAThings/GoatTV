import SwiftUI

/// Os cantos redondos dos ecrãs do iPad e do Mac, todos aqui: mudar a forma da app é mudar estes números.
enum Corner {
    /// O que se abre por cima da página: os balões, o cartão maior de um canal, o erro do que não abriu.
    static let panel: CGFloat = 17
    /// Os cartões e as caixas: a imagem de um canal, cada uma de várias ao mesmo tempo, a lista em uso.
    static let card: CGFloat = 12
    /// O mini-leitor.
    static let mini: CGFloat = 14
    /// As linhas das listas e do menu, e as altas com a placa de um logótipo.
    static let row: CGFloat = 11
    static let tallRow: CGFloat = 14
    /// Um programa na grelha do guia.
    static let cell: CGFloat = 9
    /// As etiquetas e as teclas.
    static let tag: CGFloat = 7
    /// Um aviso por cima da imagem.
    static let pill: CGFloat = 25
    /// A barra dos botões do leitor, e a mais baixa.
    static let hudBar: CGFloat = 17
    static let hudBarSmall: CGFloat = 15

    /// Um botão ou um campo, pela altura.
    static func control(_ height: CGFloat) -> CGFloat { height * 0.28 }
    /// A placa por trás de um logótipo, ou a etiqueta dele numa imagem, pela altura.
    static func plate(_ height: CGFloat) -> CGFloat { height * 0.21 }
    /// O que está dentro de outro, a [gap] da borda dele.
    static func inside(_ outer: CGFloat, _ gap: CGFloat) -> CGFloat { max(6, outer - gap) }
}
