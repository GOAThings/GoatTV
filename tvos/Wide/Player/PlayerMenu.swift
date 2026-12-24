import GoatCore
import SwiftUI

/// O menu do "Mais", o mesmo na barra por cima do vídeo e na página do canal: o resto do que se pode fazer ao canal a dar, pela
/// ordem do HUD da TV.
struct PlayerMenu: View {
    @Environment(AppModel.self) private var model
    let tiles: Tiles
    let actions: PlayerActions
    @AppStorage("pad_multi_big") private var big = false

    // (Os ícones de um menu são da cor do que está escrito, e não da de destaque.)
    var body: some View { items.tint(.primary) }

    @ViewBuilder private var items: some View {
        let s = model.strings
        if let channel = model.current {
            let shown = PlayerOption.shown(model)
            let favorite = model.isFavorite(channel)
            item(s.r(favorite ? "remove_favorite" : "add_favorite"), favorite ? "star.slash" : "star") { model.toggleFavorite(channel) }
            item(s.r("search"), "magnifyingglass", actions.search)
            item(s.r("recordings"), "record.circle", actions.recordings)
            several(s)
            picture(s)
            if shown.contains(.backup) { option(.backup) }
            if model.hasAccount { item(s.r("epg_guide_channel"), "list.bullet.rectangle.portrait") { actions.guideChannel(channel) } }
            sleep(s)
            if !model.isRadio { item(s.r("save_picture"), "camera") { PhonePicture.save(model, channel: channel) } }
            Divider()
            if model.catchup != nil || model.player.timeshift.shifted { speed(s) }
            ForEach(shown.filter { ![.audio, .subtitles, .aspect, .backup, .sleep].contains($0) }) { option($0) }
            // Com um PIN definido: este canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
            if model.prefs.pinHash != nil {
                let locked = model.isChannelLockedSetting(channel)
                item(s.r("lock_channel"), locked ? "lock.fill" : "lock") {
                    if locked { model.askToRemoveLock(channel) } else { model.toggleChannelLock(channel) }
                }
            }
        }
    }

    private func item(_ title: String, _ symbol: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Label(title, systemImage: symbol) }
    }

    private func option(_ option: PlayerOption) -> some View {
        item(option.title(model), option.symbol) { actions.option(option) }
    }

    /// Mais canais ao mesmo tempo (até quatro).
    @ViewBuilder private func several(_ s: Strings) -> some View {
        let free = model.extras.count < AppModel.maxExtras
        if tiles.several {
            Menu {
                item(s.r("swap_channels"), "arrow.left.arrow.right") { tiles.swap() }
                item(s.r("split_screen"), big ? "rectangle.split.2x2" : "rectangle.bottomthird.inset.filled") { big.toggle() }
                if free { item(s.r("add_channel"), "plus") { actions.pick(nil) } }
                if let slot = tiles.slot { item(s.r("change_this_channel"), "rectangle.2.swap") { actions.pick(slot) } }
                if tiles.canClose(tiles.focus) { item(s.r("close_this_channel"), "xmark") { tiles.close(tiles.focus) } }
            } label: { Label(s.r("second_channel"), systemImage: "rectangle.split.2x2") }
        } else {
            item(s.r("second_channel"), "rectangle.split.2x2") { actions.pick(nil) }
        }
    }

    /// A proporção da imagem só neste canal (a de todos é nas Definições).
    private func picture(_ s: Strings) -> some View {
        Picker(selection: Binding(get: { model.channelAspect }, set: { model.setChannelAspect($0) })) {
            ForEach([Prefs.Aspect.fit, Prefs.Aspect.zoom, Prefs.Aspect.fill], id: \.self) { Text(s.r("aspect_\($0)")).tag($0) }
        } label: { Label(s.r("aspect"), systemImage: "aspectratio") }
            .pickerStyle(.menu)
    }

    private func sleep(_ s: Strings) -> some View {
        Menu {
            Button(s.r("subtitles_off")) { model.setSleepTimer(nil) }.disabled(model.sleepAt == nil)
            ForEach([15, 30, 45, 60, 90, 120], id: \.self) { minutes in Button("\(minutes) min") { model.setSleepTimer(minutes) } }
        } label: {
            Label(model.sleepAt.map { s.r("sleep_remaining", "\(Int($0.timeIntervalSinceNow / 60) + 1)") } ?? s.r("sleep_timer"), systemImage: "moon.fill")
        }
    }

    /// Atrás do direto ou num catch-up.
    private func speed(_ s: Strings) -> some View {
        item("\(s.r("playback_speed")) \(speedLabel(model.player.speed))", "gauge.with.dots.needle.67percent") {
            model.player.speed = PlaybackSpeed.next(model.player.speed)
        }
    }
}
