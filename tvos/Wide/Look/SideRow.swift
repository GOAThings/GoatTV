import SwiftUI

/// Uma fila que desliza para os lados. Um rato só tem roda para baixo: ao pousar nela aparecem setas nas pontas. [start]: o que fica
/// ao meio ao abrir (e sempre que muda); [step]: quantos anda cada seta.
struct SideRow<Item: Identifiable, Card: View>: View {
    let items: [Item]
    var start: Item.ID?
    var spacing: CGFloat = 16
    var step = 4
    @ViewBuilder let card: (Item) -> Card
    /// O que está ao meio.
    @State private var middle: Item.ID?
    @State private var over = false

    var body: some View {
        SwiftUI.ScrollView(.horizontal, showsIndicators: false) {
            LazyHStack(spacing: spacing) { ForEach(items) { card($0) } }.scrollTargetLayout()
        }
        .scrollPosition(id: $middle, anchor: .center)
        .overlay(alignment: .leading) { arrow("chevron.backward", -step) }
        .overlay(alignment: .trailing) { arrow("chevron.forward", step) }
        .onHover { over = $0 }
        .onAppear { middle = start }
        .onChange(of: start) { _, id in withAnimation(.smooth(duration: 0.3)) { middle = id } }
    }

    @ViewBuilder private func arrow(_ symbol: String, _ by: Int) -> some View {
        let at = middle.flatMap { id in items.firstIndex { $0.id == id } } ?? 0
        let next = min(items.count - 1, max(0, at + by))
        if over, items.count > 3, next != at {
            Button { withAnimation(.smooth(duration: 0.35)) { middle = items[next].id } } label: {
                Image(systemName: symbol).font(.system(size: 14, weight: .bold)).foregroundStyle(OnPicture.text)
                    .frame(width: 36, height: 36)
                    .background(Color.black.opacity(0.66), in: Circle())
                    .padding(6)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
    }
}
