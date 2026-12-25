import GoatCore
import SwiftUI

/// Um botão que diz o que está escolhido (o grupo, a lista, o dia): as outras escolhas crescem dele. [search]: sendo muitas, escreve-se para as encontrar.
/// [label]: o que está escrito nele; na forma preta, numa cor.
struct NamePicker<Label: View>: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    var kind = GrowMenu.Kind.name
    let title: String
    var search = false
    let items: () -> [PopItem]
    @ViewBuilder let label: (Color?) -> Label
    @State private var spot = RowSpot()
    @State private var typed = Typed()

    var body: some View {
        Button(action: open) { label(nil) }
            .buttonStyle(.plain)
            .rowSpot(spot, round: .greatestFiniteMagnitude)
    }

    private func open() {
        let (typed, items, title, search, none, prompt) = (self.typed, self.items, self.title, self.search, model.strings.r("search_no_results"), model.strings.r("search"))
        typed.text = ""
        rows.open(kind, from: spot.box(), round: spot.round, page: { _ in
            let text = typed.text.trimmingCharacters(in: .whitespaces), all = items(), shown = text.isEmpty ? all : all.filter { $0.title.localizedCaseInsensitiveContains(text) }
            // (Com o dedo, o teclado só vem quando se toca no campo: quase sempre escolhe-se da lista.)
            let field = search ? PopField(text: typed.text, prompt: prompt, now: Desktop.on) { typed.text = $0 } : nil
            return PopPage(title: title, items: shown, note: shown.isEmpty ? none : nil, start: shown.firstIndex { $0.on } ?? 0, field: field)
        }) { label($0) }
    }

    @MainActor @Observable
    final class Typed { var text = "" }
}

extension AppModel {
    /// Os grupos da lista aberta, para escolher um: quantos canais têm, ou o cadeado dos que pedem o PIN.
    func groupItems(_ selected: String, _ onPick: @escaping (ChannelGroup) -> Void) -> [PopItem] {
        groups.map { group in
            let locked = isGroupLocked(group.id)
            return PopItem(id: group.id, title: group.name, value: locked ? "🔒" : "\(channels(in: group.id).count)", on: group.id == selected, after: locked ? .then : .show) { onPick(group) }
        }
    }

    /// Com quantos grupos se passa a poder procurar neles.
    var manyGroups: Bool { groups.count > 12 }
}
