import SwiftUI

/// A coluna de linhas de uma lista que pode ser muito comprida (o "Todos" de uma lista com dezenas de milhares de canais),
/// para pôr dentro de um ScrollView: só existem as que estão à volta de [centre], cada uma no lugar que tem na lista
/// inteira. Todas as linhas têm a altura [height].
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
        let shown = LongListWindow.around(centre, of: items.count, pitch: height + spacing)
        LongListSlots(first: shown.lowerBound, total: items.count, height: height, spacing: spacing) {
            ForEach(items[shown]) { row($0) }
        }
        // As linhas novas nascem fora do ecrã: sem animação, para as que saem não ficarem à espera dela.
        .transaction(value: shown) { $0.animation = nil }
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

/// Que linhas de uma [LongList] se montam.
enum LongListWindow {
    /// A altura de um painel com a lista (o ecrã sem as margens e o cabeçalho).
    private static let panel: CGFloat = 900
    /// O que o foco se pode afastar do centro sem a lista se refazer.
    private static let slack = 2

    /// As linhas à volta de [centre], cada uma a ocupar [pitch]: um painel inteiro para cada lado, porque a linha com foco
    /// pode ser a primeira ou a última que se vê, e mais uma ou duas para onde ele vai a seguir.
    static func around(_ centre: Int, of count: Int, pitch: CGFloat) -> Range<Int> {
        let centre = min(max(centre, 0), count)
        let reach = Int((panel / pitch).rounded(.up)) + slack + 1
        return max(0, centre - reach)..<min(count, centre + reach + 1)
    }

    /// O centro com o foco na linha [focused].
    static func centre(_ now: Int, focused: Int) -> Int { abs(focused - now) > slack ? focused : now }
}
