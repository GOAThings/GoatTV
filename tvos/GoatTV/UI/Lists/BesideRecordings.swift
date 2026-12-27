import GoatCore
import SwiftUI

/// As gravações no tema "ao lado da imagem", com as linhas da lista de canais: as marcadas e, a seguir, as que já há. OK vê uma; → vai às escolhas dela, por
/// baixo da imagem; manter OK abre o menu com o que se lhe pode fazer, como nos outros temas (RecordingsPanel).
struct BesideRecordings: View {
    @Environment(AppModel.self) private var model
    let onPlay: (RecordingInfo) -> Void
    let onClose: () -> Void
    @State private var free: Int64 = 0
    /// Carregou-se uma vez em apagar esta: a segunda é que conta.
    @State private var confirm: String?

    /// O que se faz a uma linha além de a ver.
    private struct Extra {
        let label: String
        let icon: String
        let act: () -> Void
    }

    var body: some View {
        let s = model.strings, recordings = model.recordings
        BesideItems(items: items, root: true, hold: { id in
            let title = items.first { $0.id == id }?.row.name ?? ""
            return extra(id).map { extra in PopPage(title: title, items: [PopItem(id: "end", title: extra.label, icon: extra.icon, after: .then, act: extra.act)]) }
        }, onBack: onClose)
            .task(id: recordings.list.count) { free = recordings.freeBytes() }
            // A confirmação sai sozinha se não se carregar outra vez.
            .task(id: confirm) {
                guard confirm != nil else { return }
                try? await Task.sleep(for: .seconds(4))
                if !Task.isCancelled { confirm = nil }
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel(s.r("recordings"))
    }

    private func extra(_ id: String) -> Extra? {
        let s = model.strings, key = String(id.dropFirst(2))
        if id.hasPrefix("a:"), model.recordings.schedule.aired.contains(where: { $0.id == key }) {
            return Extra(label: s.r("cancel_recording"), icon: "xmark") { [model] in model.cancelAired(key) }
        }
        if id.hasPrefix("s:"), let r = model.recordings.schedule.recordings.first(where: { $0.id == key }) {
            return Extra(label: s.r(r.seriesId != nil ? "cancel_series" : "cancel_recording"), icon: "xmark") { [model] in
                if let series = r.seriesId { model.cancelSeries(series) } else { model.cancelScheduled(r.id) }
            }
        }
        guard id.hasPrefix("r:"), model.recordings.list.contains(where: { $0.id == key }) else { return nil }
        let running = model.recordings.isRunning(key)
        return Extra(label: s.r(running ? "stop_recording" : "recording_delete"), icon: running ? "stop.circle" : "trash") { [model] in
            if running { model.stopRecording(id: key) } else { model.deleteRecording(key) }
        }
    }

    private var items: [BesideItem] {
        let s = model.strings, recordings = model.recordings, room = s.r("recordings_free", recordingSizeLabel(free))
        // (Na Apple só se grava com a app aberta, e as gravações ficam na cache.)
        let warning = AppModel.openAppWarning(s) + " " + AppModel.cacheWarning(s)
        func item(_ id: String, _ title: String, _ line: String, _ channel: String?, locked: Bool = false, play: (() -> Void)?) -> BesideItem {
            let known = channel.flatMap { model.content?.byKey[$0] }, extra = self.extra(id)
            var row = WheelRow(id: id, name: title, more: line)
            if locked { row.signs = ["lock.fill"] }
            row.tile = known.map { WheelTile.logo(model.logo(for: $0), name: $0.name) } ?? WheelTile.sign("record.circle")
            var item = BesideItem(row: row, about: line + "  ·  " + room, direct: true, act: { play?() })
            item.chips = (play == nil ? [] : [Chip(label: s.r("watch"))]) + [Chip(label: confirm == id ? s.r("press_again_to_confirm") : extra?.label ?? "")]
            item.pick = { i in
                if i == 0, let play { return play() }
                if confirm == id {
                    confirm = nil
                    extra?.act()
                } else {
                    confirm = id
                }
            }
            return item
        }
        let aired = recordings.schedule.aired.map { p in item("a:" + p.id, p.title, model.airedLine(p), p.channelKey, play: nil) }
        let scheduled = recordings.schedule.recordings.map { r in item("s:" + r.id, r.title, scheduledLine(s, r), r.channelKey, play: nil) }
        let recorded = recordings.list.map { info in
            item("r:" + info.id, info.title, [recordingLine(s, info), model.deletesLine(info), recordingSizeLabel(info.bytes)].compactMap { $0 }.joined(separator: " · "), info.channelKey, locked: model.recordingLocked(info), play: info.state == RecordingState.failed ? nil : { onPlay(info) })
        }
        let all = aired + scheduled + recorded
        if !all.isEmpty { return all }
        return [BesideItem(row: WheelRow(id: "none", name: s.r("recordings"), tile: .sign("record.circle")), about: s.r("recordings_empty") + " " + warning)]
    }
}
