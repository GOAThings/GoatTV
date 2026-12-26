import GoatCore
import SwiftUI

/// A escolha de um segundo canal no tema "ao lado da imagem": a lista, o grupo e o canal, com as linhas da lista de canais. ← e Voltar recuam um passo, para a
/// linha de onde se veio. (Já com vários canais no ecrã a escolha é a dos outros temas: ver ChannelPages.)
struct BesideSecond: View {
    @Environment(AppModel.self) private var model
    let onPick: (PlaylistContent, Channel, String) -> Void
    let onClose: () -> Void

    @State private var content: PlaylistContent?
    @State private var group: ChannelGroup?
    /// A lista que se está a abrir.
    @State private var loading: Task<Void, Never>?
    /// De onde se vem ao recuar um passo.
    @State private var fromPlaylist: String?
    @State private var fromGroup: String?

    var body: some View {
        let s = model.strings, allowed = model.playlists.filter { model.secondAllowed($0) }
        ZStack {
            if loading != nil {
                BesideItems(items: [BesideItem(row: WheelRow(id: "loading", name: s.r("loading_short"), tile: .sign("list.bullet")))], root: true, onBack: { stop() })
            } else if let content, let group {
                BesideItems(items: channels(content, group), onBack: { self.group = nil }).id("channels:" + group.id)
            } else if let content {
                BesideItems(items: groups(content), start: fromGroup, onBack: { self.content = nil }).id("groups:" + content.playlist.id)
            } else {
                BesideItems(items: playlists(allowed), start: fromPlaylist, root: true, onBack: onClose).id("playlists")
            }
        }
        .transition(.opacity)
        .onDisappear { loading?.cancel() }
    }

    private func stop() {
        loading?.cancel()
        loading = nil
    }

    private func open(_ playlist: Playlist) {
        fromPlaylist = "p:" + playlist.id
        fromGroup = nil
        loading = Task {
            do {
                let found = try await model.loadForSecond(playlist)
                if Task.isCancelled { return }
                content = found
            } catch {
                if Task.isCancelled { return }
                model.showToast(model.strings.sourceError(error))
            }
            loading = nil
        }
    }

    /// As que se podem abrir primeiro; as outras ficam no fim, com a razão.
    private func playlists(_ allowed: [Playlist]) -> [BesideItem] {
        let s = model.strings, step = s.r(allowed.isEmpty ? "second_needs_other" : "second_pick_playlist"), open = model.content?.playlist.id
        return allowed.map { p in
            BesideItem(row: WheelRow(id: "p:" + p.id, name: p.name, more: p.id == open ? s.r("current_playlist") : nil, tile: .sign("list.bullet")), about: step, opens: true, act: { self.open(p) })
        } + model.playlists.filter { p in !allowed.contains { $0.id == p.id } }.map { p in
            BesideItem(row: WheelRow(id: "p:" + p.id, name: p.name, more: s.r("second_one_connection"), tile: .sign("lock.fill")), about: step)
        }
    }

    /// (Sem símbolo, como os grupos na lista.)
    private func groups(_ content: PlaylistContent) -> [BesideItem] {
        let step = model.strings.r("second_pick_group")
        return model.groupsForSecond(content).map { g in
            BesideItem(row: WheelRow(id: "g:" + g.id, name: g.name), about: step, opens: true, act: {
                fromGroup = "g:" + g.id
                group = g
            })
        }
    }

    private func channels(_ content: PlaylistContent, _ group: ChannelGroup) -> [BesideItem] {
        let s = model.strings, prefs = model.prefs, step = s.r("second_pick_channel")
        let all = model.channelsForSecond(content, group.id).map { ch -> BesideItem in
            // (Um canal com PIN pede-o ao abrir.)
            let locked = prefs.isChannelLocked(content.playlist.id, ch.key)
            var row = WheelRow(id: "c:\(ch.uid)", name: ch.name, number: prefs.showNumbers ? "\(ch.num)" : nil, more: group.name)
            if prefs.showLogos { row.tile = locked ? .sign("lock.fill") : .logo(model.logo(for: ch), name: ch.name) } else if locked { row.signs = ["lock.fill"] }
            return BesideItem(row: row, about: step, opens: true, act: { onPick(content, ch, group.id) })
        }
        return all.isEmpty ? [BesideItem(row: WheelRow(id: "none", name: s.r("no_channels_in_group")), about: step)] : all
    }
}
