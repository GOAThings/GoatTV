import GoatCore
import SwiftUI

/// Os cantos redondos de uma zona da app, no Mac, no iPad e no iPhone. Há dois conjuntos com os mesmos nomes; qual deles cada zona usa diz-se
/// num só sítio para todas as apps (CornerChoice, no código partilhado). Quem desenha pede os da zona onde está (o ambiente [corners]). Os
/// números são os do Windows e do Android (CornerSet.kt).
struct TouchCorners {
    /// Um menu junto do botão que o abre, as linhas dele, e a que distância da borda elas ficam.
    let menu: CGFloat
    let menuRow: CGFloat
    let menuInset: CGFloat
    /// Um cartão com texto e botões: o erro de um canal, o cartão maior de um canal, o balão do guia.
    let card: CGFloat
    /// A imagem de um canal nas páginas, e na fila por cima do vídeo.
    let picture: CGFloat
    let strip: CGFloat
    /// Cada uma de várias imagens ao mesmo tempo, o mini-leitor, e o do iPhone, que é uma barra em baixo, com a imagem dele.
    let tile: CGFloat
    let mini: CGFloat
    let miniBar: CGFloat
    let miniPicture: CGFloat
    /// Uma caixa (a lista em uso, um interruptor), as linhas de uma lista, as altas com a placa de um logótipo, e um programa no guia.
    let box: CGFloat
    let row: CGFloat
    let tallRow: CGFloat
    let cell: CGFloat
    /// As etiquetas e as teclas.
    let tag: CGFloat
    /// Uma folha do leitor no iPhone; nil: os do sistema.
    let sheet: CGFloat?
    /// Em partes da altura: a barra do leitor, os outros botões e campos, e a placa por trás de um logótipo.
    private let barPart: CGFloat
    private let buttonPart: CGFloat
    private let platePart: CGFloat
    /// Quanto crescem os cantos das páginas que são de antes desta tabela (ver own).
    private let grown: CGFloat

    func bar(_ height: CGFloat) -> CGFloat { height * barPart }
    func button(_ height: CGFloat) -> CGFloat { height * buttonPart }
    func plate(_ height: CGFloat) -> CGFloat { height * platePart }
    /// As páginas do iPhone, e as definições: [today] é o número de sempre.
    func own(_ today: CGFloat) -> CGFloat { today * grown }
    /// Uma cápsula, em qualquer altura (o SwiftUI não passa de metade dela).
    static let capsule: CGFloat = 1000
    /// O que está dentro de outro, a [gap] da borda dele.
    static func inside(_ outer: CGFloat, _ gap: CGFloat) -> CGFloat { max(6, outer - gap) }

    /// Como a ilha dos avisos.
    static let round = TouchCorners(menu: 22, menuRow: 16, menuInset: 6, card: 28, picture: 14, strip: 18, tile: 20, mini: 20, miniBar: 22, miniPicture: 14, box: 18, row: 16, tallRow: 18,
                               cell: 10, tag: 8, sheet: 28, barPart: 0.5, buttonPart: 0.5, platePart: 1 / 3, grown: 1.6)
    /// Os de sempre.
    static let ours = TouchCorners(menu: 14, menuRow: 9, menuInset: 7, card: 17, picture: 12, strip: 12, tile: 12, mini: 14, miniBar: 16, miniPicture: 10, box: 12, row: 11, tallRow: 14,
                              cell: 9, tag: 7, sheet: nil, barPart: 0.3, buttonPart: 0.28, platePart: 0.21, grown: 1)

    /// O leitor: o que está por cima da imagem e o que se abre a partir daí, os botões por baixo dela, os canais lado a lado e o mini-leitor.
    static let player = of("player", CornerChoice.playerRound)
    /// O resto: o menu, as páginas, as definições.
    static let rest = of("rest", CornerChoice.restRound)

    private static func of(_ area: String, _ round: Bool) -> TouchCorners {
        #if DEBUG
        // ("-TouchCorners round,ours": o leitor e o resto, para comparar imagens.)
        if let parts = UserDefaults.standard.string(forKey: "Corners")?.split(separator: ","), let choice = area == "player" ? parts.first : parts.last {
            return choice == "round" ? .round : .ours
        }
        #endif
        return round ? .round : .ours
    }
}

private struct TouchCornersKey: EnvironmentKey {
    static var defaultValue: TouchCorners { .rest }
}

extension EnvironmentValues {
    /// Os cantos da zona onde se está; fora do leitor, os do resto.
    var touchCorners: TouchCorners {
        get { self[TouchCornersKey.self] }
        set { self[TouchCornersKey.self] = newValue }
    }
}
