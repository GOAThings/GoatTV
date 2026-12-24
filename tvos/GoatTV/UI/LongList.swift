import SwiftUI

/// A coluna de linhas de uma lista que pode ser muito comprida (o "Todos" de uma lista com dezenas de milhares de canais),
/// para pôr dentro de um ScrollView: só existem as que estão à volta de [centre] (a linha com foco), cada uma no lugar que
/// tem na lista inteira. Todas as linhas têm a altura [height].
///
/// Um LazyVStack só poupa as linhas de baixo, que ainda não se viram: abrir a lista num canal lá para o meio obrigava-o a
/// montar e medir todas as de cima, e com 58 mil canais a app parava mais de 30 s e enchia a memória. E com só algumas
/// linhas dentro dele não servia: quando entram linhas por cima, o ScrollView anda sozinho e a lista saía do sítio.
struct LongList<Item: Identifiable, Row: View>: View {
    let items: [Item]
    let centre: Int
    let height: CGFloat
    let spacing: CGFloat
    @ViewBuilder let row: (Item) -> Row

    var body: some View {
        let shown = Self.around(centre, of: items.count, pitch: height + spacing)
        LongListSlots(first: shown.lowerBound, total: items.count, height: height, spacing: spacing) {
            ForEach(items[shown]) { row($0) }
        }
        // As linhas novas nascem fora do ecrã: sem animação, para as que saem não ficarem à espera dela.
        .transaction(value: shown) { $0.animation = nil }
    }

    /// As linhas a montar, cada uma a ocupar [pitch]: um painel inteiro para cada lado do centro, porque a linha com foco
    /// pode ser a primeira ou a última que se vê, e mais uma para onde ele vai a seguir. (900: o ecrã sem as margens e o
    /// cabeçalho do painel.)
    private static func around(_ centre: Int, of count: Int, pitch: CGFloat) -> Range<Int> {
        let centre = min(max(centre, 0), count)
        let reach = Int((900 / pitch).rounded(.up)) + 1
        return max(0, centre - reach)..<min(count, centre + reach + 1)
    }
}

/// Põe cada linha no lugar dela numa lista de [total] linhas iguais; a primeira que recebe é a número [first].
private struct LongListSlots: Layout {
    let first: Int
    let total: Int
    let height: CGFloat
    let spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: proposal.width ?? 0, height: total == 0 ? 0 : CGFloat(total) * (height + spacing) - spacing)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (i, row) in subviews.enumerated() {
            row.place(at: CGPoint(x: bounds.minX, y: bounds.minY + CGFloat(first + i) * (height + spacing)),
                      proposal: ProposedViewSize(width: bounds.width, height: height))
        }
    }
}

/// O mesmo numa fila deitada (a dos canais do HUD): só existem os cartões à volta de [centre], cada um no lugar que tem na fila
/// inteira. Todos têm o tamanho [size]; [card] recebe também a posição.
struct LongRow<Item: Identifiable, Card: View>: View {
    let items: [Item]
    let centre: Int
    let size: CGSize
    let spacing: CGFloat
    @ViewBuilder let card: (Int, Item) -> Card

    var body: some View {
        let shown = Self.around(centre, of: items.count, pitch: size.width + spacing)
        LongRowSlots(first: shown.lowerBound, total: items.count, size: size, spacing: spacing) {
            ForEach(Array(zip(shown, items[shown])), id: \.1.id) { i, item in card(i, item) }
        }
        // Os cartões novos nascem fora do ecrã: sem animação, como as linhas.
        .transaction(value: shown) { $0.animation = nil }
    }

    /// Os cartões a montar: o do meio e, para cada lado, os que cabem em pouco mais de meio ecrã (o do meio é o que tem o foco).
    private static func around(_ centre: Int, of count: Int, pitch: CGFloat) -> Range<Int> {
        let centre = min(max(centre, 0), count)
        let reach = Int((1200 / pitch).rounded(.up)) + 1
        return max(0, centre - reach)..<min(count, centre + reach + 1)
    }
}

/// Põe cada cartão no lugar dele numa fila de [total] cartões iguais; o primeiro que recebe é o número [first].
private struct LongRowSlots: Layout {
    let first: Int
    let total: Int
    let size: CGSize
    let spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: total == 0 ? 0 : CGFloat(total) * (size.width + spacing) - spacing, height: size.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (i, card) in subviews.enumerated() {
            card.place(at: CGPoint(x: bounds.minX + CGFloat(first + i) * (size.width + spacing), y: bounds.minY), proposal: ProposedViewSize(size))
        }
    }
}
