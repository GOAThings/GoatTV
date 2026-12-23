import GoatCore
import SwiftUI

/*
 * As páginas das Definições que só o iPad tem (as outras são as do iPhone, ver MenuTab): arrumar os grupos e os canais,
 * como na TV. Arrasta-se pela pega para mudar a ordem; o olho esconde e mostra.
 */

/// Uma linha para arrumar.
private struct ArrangeRow: View {
    let title: String
    let visible: Bool
    let onShow: (Bool) -> Void

    var body: some View {
        HStack(spacing: 14) {
            Button { onShow(!visible) } label: {
                Image(systemName: visible ? "eye" : "eye.slash").font(.system(size: 16, weight: .medium))
                    .foregroundStyle(visible ? Theme.sky : Theme.textFaint)
                    .frame(width: 34, height: 30).contentShape(Rectangle())
            }
            .buttonStyle(.borderless)
            Text(title).foregroundStyle(visible ? Theme.text : Theme.textFaint).lineLimit(1)
        }
    }
}

/// Quantas posições andou a linha largada.
private func distance(_ from: IndexSet, _ to: Int) -> (index: Int, delta: Int)? {
    guard let index = from.first else { return nil }
    let delta = (to > index ? to - 1 : to) - index
    return delta == 0 ? nil : (index, delta)
}

/// Os grupos da lista aberta: os especiais, os países (numa lista com muitos) e a ordem dos outros.
struct PadGroupsPage<Countries: View>: View {
    @Environment(AppModel.self) private var model
    @ViewBuilder let countries: () -> Countries

    var body: some View {
        let s = model.strings
        let groups = model.allGroups
        List {
            Section {
                special(s.r("favorites_star"), "show_favorites_group", model.prefs.showFavoritesGroup)
                special(s.r("all"), "show_all_group", model.prefs.showAllGroup)
                special(s.r("recents"), "show_recent_group", model.prefs.showRecentGroup)
                if model.groupCountryCounts.filter({ $0.code != GroupCountry.none }).count > 1 {
                    NavigationLink { countries() } label: {
                        LabeledContent(s.r("countries"), value: model.groupCountries.isEmpty
                            ? s.r("countries_all") : s.r("countries_some", "\(model.groupCountries.count)", "\(model.groupCountryCounts.count)"))
                    }
                }
            }
            Section(s.t("Visible groups", "Grupos visíveis")) {
                ForEach(groups, id: \.id) { g in
                    ArrangeRow(title: g.name, visible: !model.isGroupHidden(g.id)) { model.setGroupHidden(g.id, !$0) }
                }
                .onMove { from, to in
                    if let move = distance(from, to) { model.moveGroup(groups[move.index].id, move.delta) }
                }
            }
            Section {
                Button(s.t("Restore the playlist's order", "Repor a ordem da lista")) { model.resetGroupOrder() }
            }
        }
        .environment(\.editMode, .constant(.active))
    }

    private func special(_ title: String, _ key: String, _ on: Bool) -> some View {
        Toggle(title, isOn: Binding(get: { on }, set: { model.setPref(key, .bool($0)) })).tint(Theme.sky)
    }
}

/// Os canais de um grupo: a ordem e os escondidos.
struct PadChannelsPage: View {
    @Environment(AppModel.self) private var model
    let group: String

    var body: some View {
        let s = model.strings
        let channels = model.groupChannels(group, includeHidden: true)
        List {
            Section(s.t("Visible channels", "Canais visíveis")) {
                ForEach(channels, id: \.uid) { ch in
                    ArrangeRow(title: ch.name, visible: !model.isChannelHidden(ch)) { model.setChannelHidden(ch, !$0) }
                }
                .onMove { from, to in
                    if let move = distance(from, to) { model.moveChannel(group, channels[move.index].key, move.delta) }
                }
            }
            Section {
                Button(s.t("Restore the playlist's order", "Repor a ordem da lista")) { model.resetChannelOrder(group) }
            }
        }
        .environment(\.editMode, .constant(.active))
    }
}
