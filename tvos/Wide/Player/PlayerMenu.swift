import GoatCore
import SwiftUI

/// Uma linha do "Mais": faz uma coisa, ou abre outras.
struct PlayerItem {
    let title: String
    var symbol = ""
    var value: String?
    var checked = false
    /// Carregar nela não fecha o menu (a velocidade e o aspeto das legendas mudam-se a passos).
    var stays = false
    /// O que acontece ao popup depois de se carregar nela; nil: o de sempre (ver PlayerItem.pop).
    var after: PopAfter?
    var items: [PlayerItem] = []
    var action: () -> Void = {}
}

/// O que se pode fazer ao canal a dar e não cabe na barra, pela ordem do HUD da TV: o mesmo no "Mais" dela (ver HudPops) e no menu da
/// página do canal (PlayerMenu).
@MainActor
struct PlayerItems {
    let model: AppModel
    let tiles: Tiles
    let actions: PlayerActions
    @Binding var big: Bool
    /// No telemóvel são dois canais ao mesmo tempo, e a procura e as gravações estão nos separadores.
    var phone = false
    /// Na barra: a qualidade é ela a passar a ser as escolhas, e o brilho e as cores afastam a imagem. (Longe dela, a qualidade é uma linha com escolhas.)
    var onQuality: (() -> Void)?
    var onPicture: (() -> Void)?

    private var s: Strings { model.strings }

    /// Em dois grupos, com um traço entre eles.
    var more: [[PlayerItem]] {
        guard let channel = model.current else { return [] }
        let shown = PlayerOption.shown(model)
        var first = [favorite(channel)]
        if !phone {
            first += [PlayerItem(title: s.r("search"), symbol: "magnifyingglass", action: actions.search), PlayerItem(title: s.r("recordings"), symbol: "record.circle", action: actions.recordings)]
        }
        first += [several, aspect]
        if shown.contains(.backup) { first.append(option(.backup)) }
        if model.hasAccount { first.append(PlayerItem(title: s.r("epg_guide_channel"), symbol: "list.bullet.rectangle.portrait") { actions.guideChannel(channel) }) }
        first.append(sleep)
        if !model.isRadio { first.append(PlayerItem(title: s.r("save_picture"), symbol: "camera") { PhonePicture.save(model, channel: channel) }) }
        if phone, model.player.pictureInPicture != nil { first.append(PlayerItem(title: s.r("picture_in_picture"), symbol: "pip.enter", action: actions.smallWindow)) }
        var second: [PlayerItem] = []
        // Atrás do direto ou num catch-up.
        if model.catchup != nil || model.player.timeshift.shifted {
            second.append(PlayerItem(title: s.r("playback_speed"), symbol: "gauge.with.dots.needle.67percent", value: speedLabel(model.player.speed), stays: true) {
                model.player.speed = PlaybackSpeed.next(model.player.speed)
            })
        }
        if shown.contains(.quality) {
            let quality = self.quality
            second.append(onQuality.map { PlayerItem(title: quality.title, symbol: quality.symbol, value: quality.value, after: .then, action: $0) } ?? quality)
        }
        if let onPicture, !model.isRadio { second.append(PlayerItem(title: s.r("picture_section"), symbol: "slider.horizontal.3", after: .then, action: onPicture)) }
        // (Só nesta sessão, até a app fechar; para ficar sempre, nas Definições.)
        if shown.contains(.background) {
            let on = model.backgroundAudioOn
            second.append(PlayerItem(title: PlayerOption.background.title(model), symbol: PlayerOption.background.symbol, checked: on) { model.setBackgroundAudioSession(!on) })
        }
        second += ([.sendTv, .info, .teletext, .test] as [PlayerOption]).filter { shown.contains($0) }.map { option($0) }
        // Com um PIN definido: este canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
        if model.prefs.pinHash != nil {
            let locked = model.isChannelLockedSetting(channel)
            second.append(PlayerItem(title: s.r("lock_channel"), symbol: locked ? "lock.fill" : "lock", checked: locked) {
                if locked { model.askToRemoveLock(channel) } else { model.toggleChannelLock(channel) }
            })
        }
        return [first, second].filter { !$0.isEmpty }
    }

    private func option(_ option: PlayerOption) -> PlayerItem {
        PlayerItem(title: option.title(model), symbol: option.symbol) { actions.option(option) }
    }

    /// Sem listas de favoritos muda-os já; com elas, em quais está.
    private func favorite(_ channel: Channel) -> PlayerItem {
        let on = model.isFavorite(channel), model = model
        guard model.prefs.favoriteListsOn else { return PlayerItem(title: s.r(on ? "remove_favorite" : "add_favorite"), symbol: on ? "star.slash" : "star") { model.toggleFavorite(channel) } }
        var lists = [PlayerItem(title: s.r("favorites"), checked: on, stays: true) { model.toggleMainFavorite(channel, quiet: true) }]
        lists += model.favoriteLists.map { list in
            PlayerItem(title: list.name, checked: list.keys.contains(channel.key), stays: true) { model.toggleInFavoriteList(channel, list.id, quiet: true) }
        }
        if model.favoriteLists.count < FavoriteLists.maxLists { lists.append(PlayerItem(title: s.r("favorite_list_new"), symbol: "plus", stays: true) { model.addFavoriteList(with: channel, quiet: true) }) }
        return PlayerItem(title: s.r("add_favorite"), symbol: on ? "star.fill" : "star", items: lists)
    }

    /// Mais canais ao mesmo tempo (até quatro; num telemóvel, dois).
    private var several: PlayerItem {
        let title = s.r("second_channel"), symbol = "rectangle.split.2x2"
        guard tiles.several else { return PlayerItem(title: title, symbol: symbol) { actions.pick(nil) } }
        if phone { return PlayerItem(title: s.r("change_second"), symbol: "rectangle.2.swap") { actions.pick(tiles.slot ?? 0) } }
        var items = [PlayerItem(title: s.r("swap_channels"), symbol: "arrow.left.arrow.right") { tiles.swap() },
                     PlayerItem(title: s.r("split_screen"), symbol: big ? "rectangle.split.2x2" : "rectangle.bottomthird.inset.filled") { big.toggle() }]
        if model.extras.count < AppModel.maxExtras { items.append(PlayerItem(title: s.r("add_channel"), symbol: "plus") { actions.pick(nil) }) }
        if let slot = tiles.slot { items.append(PlayerItem(title: s.r("change_this_channel"), symbol: "rectangle.2.swap") { actions.pick(slot) }) }
        if tiles.canClose(tiles.focus) { items.append(PlayerItem(title: s.r("close_this_channel"), symbol: "xmark") { tiles.close(tiles.focus) }) }
        return PlayerItem(title: title, symbol: symbol, items: items)
    }

    /// A proporção da imagem só neste canal (a de todos é nas Definições).
    private var aspect: PlayerItem {
        let now = model.channelAspect
        return PlayerItem(title: s.r("aspect"), symbol: "aspectratio", value: s.r("aspect_\(now)"), items: [Prefs.Aspect.fit, Prefs.Aspect.zoom, Prefs.Aspect.fill].map { aspect in
            PlayerItem(title: s.r("aspect_\(aspect)"), checked: aspect == now) { model.setChannelAspect(aspect) }
        })
    }

    /// Com o temporizador ligado, quanto falta.
    private var sleep: PlayerItem {
        let left = model.sleepAt.map { "\(Int($0.timeIntervalSinceNow / 60) + 1) min" }
        let off = PlayerItem(title: s.r("subtitles_off"), checked: left == nil) { model.setSleepTimer(nil) }
        return PlayerItem(title: s.r("sleep_timer"), symbol: "moon.fill", value: left, items: [off] + [15, 30, 45, 60, 90, 120].map { minutes in
            PlayerItem(title: "\(minutes) min", after: .close) { model.setSleepTimer(minutes) }
        })
    }

    /// Automática (a que está a dar) ou uma fixa, até mudar de canal.
    var quality: PlayerItem {
        let player = model.player, now = player.hlsQuality
        let auto = PlayerItem(title: s.r("auto"), checked: (now?.selected ?? -1) < 0) { player.selectHlsQuality(-1) }
        return PlayerItem(title: PlayerOption.quality.title(model), symbol: PlayerOption.quality.symbol, value: now?.label, items: [auto] + (now?.options ?? []).map { option in
            PlayerItem(title: option.label, checked: option.index == now?.selected) { player.selectHlsQuality(option.index) }
        })
    }
}

/// O menu dos três pontos na página do canal, que é o do sistema.
struct PlayerMenu: View {
    @Environment(AppModel.self) private var model
    let tiles: Tiles
    let actions: PlayerActions
    @AppStorage("pad_multi_big") private var big = false

    var body: some View {
        let groups = PlayerItems(model: model, tiles: tiles, actions: actions, big: $big).more
        ForEach(Array(groups.enumerated()), id: \.offset) { at, items in
            if at > 0 { Divider() }
            ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                if item.items.isEmpty { line(item) } else { Menu { ForEach(Array(item.items.enumerated()), id: \.offset) { line($1) } } label: { label(item) } }
            }
        }
        // (Os ícones de um menu são da cor do que está escrito, e não da de destaque.)
        .tint(.primary)
    }

    @ViewBuilder private func line(_ item: PlayerItem) -> some View {
        if item.symbol.isEmpty || item.checked {
            // (O sistema põe-lhe o visto.)
            Toggle(isOn: Binding(get: { item.checked }, set: { _ in item.action() })) { label(item) }
        } else {
            Button(action: item.action) { label(item) }
        }
    }

    @ViewBuilder private func label(_ item: PlayerItem) -> some View {
        let title = item.title + (item.value.map { " · \($0)" } ?? "")
        if item.symbol.isEmpty { Text(title) } else { Label(title, systemImage: item.symbol) }
    }
}
