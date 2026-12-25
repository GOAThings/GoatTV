import GoatCore
import SwiftUI

/// "Testar esta lista": a lista e o guia respondem? Começa sozinho ao abrir.
struct PhoneListTestSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let playlist: Playlist
    @State private var probe = ListProbe()

    var body: some View {
        let s = model.strings
        NavigationStack {
            List {
                if probe.running && probe.rows.isEmpty { Text(s.r("probe_list_testing")).foregroundStyle(Theme.textFaint) }
                if probe.portal { Text(s.r("probe_list_portal")).foregroundStyle(Theme.textFaint) }
                ForEach(probe.rows) { row in
                    Section(row.title(s)) {
                        HStack {
                            Label(row.verdictText(s), systemImage: row.good ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                                .foregroundStyle(row.good ? Theme.text : Color.orange)
                            Spacer()
                            Text(row.host).foregroundStyle(Theme.textFaint)
                        }
                        if let (detail, count) = row.detail(s) {
                            HStack {
                                Text(detail).foregroundStyle(Theme.text)
                                Spacer()
                                Text(count).foregroundStyle(Theme.textFaint)
                            }
                        }
                    }
                }
                if probe.noGuide { Text(s.r("probe_list_no_guide")).foregroundStyle(Theme.textFaint) }
            }
            .navigationTitle(s.r("probe_test_list"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(s.r("cancel")) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .task {
            probe.clear()
            probe.start(playlist, knownGuideURL: playlist.id == model.content?.playlist.id ? model.content?.guideUrl : nil)
        }
        .onDisappear { probe.clear() }
    }
}
