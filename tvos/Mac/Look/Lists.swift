import SwiftUI

/*
 * As listas e as páginas que deslizam, com o que muda entre o UIKit e o AppKit: o espaço livre no fim, os botões que valem
 * pela linha toda e o que no iPhone se faz a puxar uma linha para o lado.
 */

private struct PageRoomKey: EnvironmentKey {
    static let defaultValue: CGFloat = 0
}

private struct ListRowKey: EnvironmentKey {
    static let defaultValue = false
}

extension EnvironmentValues {
    /// O espaço que uma página deixa no fim, para o mini-leitor não tapar as últimas linhas.
    var pageRoom: CGFloat {
        get { self[PageRoomKey.self] }
        set { self[PageRoomKey.self] = newValue }
    }

    /// Dentro de uma lista (ver List): um botão com o estilo de sempre é a linha toda (ver MacButtonStyle).
    var listRow: Bool {
        get { self[ListRowKey.self] }
        set { self[ListRowKey.self] = newValue }
    }
}

extension View {
    /// No iPad é uma margem da página. O AppKit não dá os cliques que caem numa margem ao que se vê por baixo dela: aqui o
    /// espaço é mesmo o fim do que a página tem (ver ScrollView e List).
    func pageRoom(_ height: CGFloat) -> some View { environment(\.pageRoom, height) }

    /// As ações que no iPhone aparecem ao puxar uma linha: aqui também, com dois dedos, e no botão direito do rato.
    func swipeActions<Actions: View>(@ViewBuilder content: () -> Actions) -> some View {
        let actions = content()
        return swipeActions(edge: .trailing, allowsFullSwipe: true) { actions }.contextMenu { actions }
    }
}

/// O do SwiftUI, com o espaço do fim da página (só no que desliza para baixo).
struct ScrollView<Content: View>: View {
    @Environment(\.pageRoom) private var room
    private let axes: Axis.Set
    private let indicators: Bool
    private let content: Content

    init(_ axes: Axis.Set = .vertical, showsIndicators: Bool = true, @ViewBuilder content: () -> Content) {
        self.axes = axes
        indicators = showsIndicators
        self.content = content()
    }

    var body: some View {
        SwiftUI.ScrollView(axes, showsIndicators: indicators) {
            content.environment(\.pageRoom, 0).padding(.bottom, axes == .vertical ? room : 0)
        }
    }
}

/// A do SwiftUI, com o espaço do fim da página, a letra do iPad (a do macOS é mais pequena) e a dizer aos botões das linhas dela
/// que valem pela linha toda, como no iPhone.
struct List<Content: View>: View {
    @Environment(\.pageRoom) private var room
    private let content: Content

    init(@ViewBuilder content: () -> Content) { self.content = content() }

    init<Data: RandomAccessCollection, ID: Hashable, Row: View>(_ data: Data, id: KeyPath<Data.Element, ID>,
                                                               @ViewBuilder rowContent: @escaping (Data.Element) -> Row) where Content == ForEach<Data, ID, Row> {
        content = ForEach(data, id: id, content: rowContent)
    }

    var body: some View {
        SwiftUI.List {
            content.font(.goat(.body))
            if room > 0 { Color.clear.frame(height: room).listRowSeparator(.hidden) }
        }
        // (A uma letra igual à que a lista recebeu de fora, o macOS não liga e põe a dele: assim ela não recebe nenhuma.)
        .environment(\.font, nil)
        .environment(\.listRow, true)
        .environment(\.pageRoom, 0)
    }
}
