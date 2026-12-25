import CoreGraphics

/// Uma imagem já pintada (as palavras de uma linha, ou o mosaico de um canal), e o tamanho dela em pontos, sem a margem à volta.
struct ListPicture: @unchecked Sendable {
    /// A margem, para as letras que saem um pouco da linha (pontos).
    static let pad: CGFloat = 4

    let image: CGImage
    let size: CGSize
}

/// A forma preta que uma lista da TV entrega à ilha dos avisos, em pontos: onde está, e o mosaico do canal dentro dela.
struct IslandArrival {
    let frame: CGRect
    let radius: CGFloat
    let tile: ListPicture?
    /// O meio e a largura do mosaico, contados do lado de onde se lê.
    let tileX: CGFloat
    let tileWidth: CGFloat
}
