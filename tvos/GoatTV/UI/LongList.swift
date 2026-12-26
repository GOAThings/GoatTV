import SwiftUI

/// A coluna de linhas de uma lista que pode ser muito comprida (o "Todos" de uma lista com dezenas de milhares de canais),
/// para pôr dentro de um ScrollView: só existem as que estão à volta de [centre] (a linha com foco), cada uma no lugar que
/// tem na lista inteira. Todas as linhas têm a altura [height].
///
/// Um LazyVStack só poupa as linhas de baixo, que ainda não se viram: abrir a lista num canal lá para o meio obrigava-o a
/// montar e medir todas as de cima, e com 58 mil canais a app parava mais de 30 s e enchia a memória. E com só algumas
/// linhas dentro dele não servia: quando entram linhas por cima, o ScrollView anda sozinho e a lista saía do sítio.
///
/// Ao deslizar depressa no comando, o sistema anda com a lista sem levar o foco: aí montam-se também as que se estão a ver ([far]). Sem elas ficava vazia, e
/// sem nenhuma onde o foco pudesse pousar já não saía dali.
struct LongList<Item: Identifiable, Row: View>: View {
    let items: [Item]
    let centre: Int
    let height: CGFloat
    let spacing: CGFloat
    /// A lista parou longe da linha com foco: esta está à vista.
    let onStop: (Item) -> Void
    @ViewBuilder let row: (Item) -> Row
    /// O meio do que se vê, quando as linhas à volta do foco não chegam lá.
    @State private var far: Int?

    var body: some View {
        let count = items.count, pitch = height + spacing, centre = centre
        let near = Self.around(centre, of: count, pitch: pitch), there = far.map { Self.around($0, of: count, pitch: pitch) } ?? near
        let lines = (Array(near) + there.filter { !near.contains($0) }).map { Line(place: $0, item: items[$0]) }
        LongListSlots(total: count, height: height, spacing: spacing) {
            ForEach(lines) { line in row(line.item).layoutValue(key: LongListPlace.self, value: line.place) }
        }
        // As linhas novas nascem fora do ecrã: sem animação, para as que saem não ficarem à espera dela.
        .transaction(value: [near, there]) { $0.animation = nil }
        .onGeometryChange(for: Int?.self) { list in
            Self.far(list.bounds(of: .scrollView(axis: .vertical)), from: centre, of: count, pitch: pitch)
        } action: { far = $0 }
        .task(id: far) {
            guard let far, (try? await Task.sleep(for: .milliseconds(350))) != nil, items.indices.contains(far) else { return }
            onStop(items[far])
        }
        #if DEBUG
        .background(alignment: .top) { ListRun().frame(width: 1, height: 1) }
        #endif
    }

    private struct Line: Identifiable {
        let place: Int
        let item: Item
        var id: Item.ID { item.id }
    }

    /// A linha do meio de [seen], se nem todas as que lá estão são das que há à volta de [centre]; nil: não falta nenhuma. (De quatro em quatro, para não se
    /// montarem outras a cada linha que passa.)
    nonisolated private static func far(_ seen: CGRect?, from centre: Int, of count: Int, pitch: CGFloat) -> Int? {
        guard let seen, seen.height > 0, count > 0 else { return nil }
        let place = { (y: CGFloat) in min(max(Int(y / pitch), 0), count - 1) }
        let first = place(seen.minY), last = place(seen.maxY), near = around(centre, of: count, pitch: pitch)
        if near.contains(first), near.contains(last) { return nil }
        return (first + last) / 8 * 4
    }

    /// As linhas a montar, cada uma a ocupar [pitch]: um painel inteiro para cada lado do centro, porque a linha com foco
    /// pode ser a primeira ou a última que se vê, e mais uma para onde ele vai a seguir. (900: o ecrã sem as margens e o
    /// cabeçalho do painel.)
    nonisolated private static func around(_ centre: Int, of count: Int, pitch: CGFloat) -> Range<Int> {
        let centre = min(max(centre, 0), count)
        let reach = Int((900 / pitch).rounded(.up)) + 1
        return max(0, centre - reach)..<min(count, centre + reach + 1)
    }
}

/// O número de uma linha na lista inteira.
private struct LongListPlace: LayoutValueKey {
    static let defaultValue = 0
}

/// Põe cada linha no lugar dela numa lista de [total] linhas iguais.
private struct LongListSlots: Layout {
    let total: Int
    let height: CGFloat
    let spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: proposal.width ?? 0, height: total == 0 ? 0 : CGFloat(total) * (height + spacing) - spacing)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for row in subviews {
            row.place(at: CGPoint(x: bounds.minX, y: bounds.minY + CGFloat(row[LongListPlace.self]) * (height + spacing)),
                      proposal: ProposedViewSize(width: bounds.width, height: height))
        }
    }
}

#if DEBUG
/// ("-ListRun 6000": uns segundos depois de abrir, a lista anda sozinha este tanto sem levar o foco, como quando se desliza depressa no comando.)
private struct ListRun: UIViewRepresentable {
    func makeUIView(context: Context) -> Runner { Runner() }
    func updateUIView(_ view: Runner, context: Context) {}

    final class Runner: UIView {
        override func didMoveToWindow() {
            super.didMoveToWindow()
            let far = UserDefaults.standard.double(forKey: "ListRun")
            guard window != nil, far > 0 else { return }
            Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(5))
                var up: UIView? = self
                while let view = up, !(view is UIScrollView) { up = view.superview }
                guard let list = up as? UIScrollView else { return DebugLog.add("ListRun: no scroll view") }
                DebugLog.add("ListRun: from \(list.contentOffset.y) by \(far)")
                let end = min(list.contentOffset.y + far, list.contentSize.height - list.bounds.height)
                for _ in 0..<40 where list.contentOffset.y < end {
                    list.contentOffset.y = min(end, list.contentOffset.y + far / 40)
                    try? await Task.sleep(for: .milliseconds(16))
                }
                DebugLog.add("ListRun: at \(list.contentOffset.y) of \(list.contentSize.height)")
            }
        }
    }
}
#endif
