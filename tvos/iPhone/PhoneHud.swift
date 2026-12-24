import GoatCore
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/*
 * O HUD do iPhone (HUD 41, o de todas as apps: ver Wide/Player/Hud.swift), com os botões só com o ícone. Ao alto, por cima da imagem
 * pequena, a barra do programa e a de vidro com o essencial: o canal e o programa estão escritos por baixo dela (PhoneNow). Deitado, tudo, e
 * a fila dos canais por baixo dos botões. Em cima, sair, o AirPlay e a janela pequena. O que não cabe na barra está numa folha (PhoneMore).
 */

/// O que os botões do vídeo mudam fora dele.
struct PhoneActions {
    let player: PlayerActions
    /// Ao alto, o canal passa ao mini-leitor; deitado, sai do ecrã inteiro.
    let back: () -> Void
    /// Ao alto: a lista por baixo do vídeo vai ao canal a dar.
    let channels: () -> Void
    let more: () -> Void
}

struct PhoneHud: View {
    @Environment(AppModel.self) private var model
    @Environment(\.windowButtons) private var windowButtons
    let full: Bool
    let hud: HudModel
    let tiles: Tiles
    let actions: PhoneActions
    @AppStorage("pad_multi_big") private var big = false

    private static let size = HudSize(bar: 50, button: 42, text: 15, icon: 17, roomy: 13, tight: 13)
    /// Os botões ao alto; os outros estão na folha do "Mais".
    private static let upright: [HudButton] = [.pause, .startOver, .goLive, .channels, .audio, .subtitles]

    /// O canal não abriu: o cartão que o diz fica no lugar do programa e, ao alto, no da barra também (a lista está por baixo).
    private var failed: Bool { model.playbackError != nil && model.player.state == .failed && !tiles.several }

    var body: some View {
        VStack(spacing: 0) {
            top
            Spacer(minLength: 0)
            if full || !failed { bottom }
        }
        .background {
            // Escurece em cima e em baixo, e um pouco no resto: os botões veem-se mesmo num vídeo claro.
            LinearGradient(stops: [.init(color: .black.opacity(0.6), location: 0), .init(color: .black.opacity(0.18), location: 0.3), .init(color: .black.opacity(0.2), location: 0.45),
                                   .init(color: .black.opacity(0.85), location: 1)], startPoint: .top, endPoint: .bottom)
                .ignoresSafeArea(edges: full ? .all : [])
                .allowsHitTesting(false)
        }
    }

    // MARK: Em cima

    private var top: some View {
        let s = model.strings
        // Ao alto, enquanto a ilha diz alguma coisa em grande, ficam só os das pontas: ela está no lugar dos outros.
        let busy = !full && model.island.big != nil
        return HStack(spacing: 0) {
            button("chevron.backward", s.r(full ? "leave_full_screen" : "back_key_name")) {
                // A fila dos canais fecha-se primeiro.
                if hud.channels { hud.channels = false } else { actions.back() }
            }
            Spacer(minLength: 0)
            if full {
                Text(Date(), style: .time).font(.goat(size: 14, weight: .semibold)).monospacedDigit().padding(.horizontal, 10)
                    // (As pequenas da ilha chegam aqui.)
                    .opacity(model.island.big != nil && !model.island.pills.isEmpty ? 0 : 1)
            }
            Group {
                // Com um segundo canal: mudá-lo e fechá-lo. (No iPad, com mais, é o que se ouve.)
                if tiles.several {
                    let slot = min(tiles.slot ?? 0, model.extras.count - 1)
                    button("rectangle.2.swap", s.r("change_this_channel")) { actions.player.pick(slot) }
                    button("xmark", s.r("close_this_channel")) { model.closeExtra(slot) }
                }
                // O som vai para outro aparelho (colunas, uma Apple TV); ver AirPlayButton.
                AirPlayButton().frame(width: 44, height: 44)
                // O canal continua num canto, fora da app.
                if model.player.pictureInPicture != nil { button("pip.enter", s.r("picture_in_picture"), actions.player.smallWindow) }
            }
            .opacity(busy ? 0 : 1).disabled(busy)
            if !full { button("ellipsis", s.r("more"), actions.more) }
        }
        .padding(.leading, max(full ? 12 : 2, windowButtons.width)).padding(.trailing, full ? 12 : 4)
        .padding(.top, full ? 8 : 0)
        .animation(.easeOut(duration: 0.18), value: busy)
    }

    private func button(_ symbol: String, _ title: String, _ action: @escaping () -> Void) -> some View {
        Button {
            action()
            hud.touch()
        } label: {
            Image(systemName: symbol).font(.system(size: 17, weight: .semibold)).frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
    }

    // MARK: Em baixo

    private var bottom: some View {
        VStack(alignment: .leading, spacing: 0) {
            TimelineView(.periodic(from: .now, by: 1)) { _ in
                VStack(alignment: .leading, spacing: 4) {
                    if full { HudChannel(small: true) }
                    if !failed { HudProgress(hud: hud) }
                }
            }
            .padding(.bottom, full ? 6 : 4)
            bar
            if full, hud.channels { HudChannels(hud: hud, width: 138).padding(.top, 10).transition(.move(edge: .bottom).combined(with: .opacity)) }
        }
        .padding(.horizontal, full ? 20 : 10).padding(.bottom, full ? 10 : 8)
        .animation(.smooth(duration: 0.25), value: hud.channels)
    }

    /// A barra de vidro, com os botões a toda a largura. Deitado, a pausa tem o nome.
    private var bar: some View {
        let controls = HudControls(model: model, hud: hud, tiles: tiles, actions: actions.player, big: $big)
        return HStack(spacing: 0) {
            ForEach(controls.one.filter { full || Self.upright.contains($0) }, id: \.self) { key in
                HudBarButton(symbol: controls.symbol(key), title: controls.title(key), size: Self.size, named: full && key == .pause, main: key == .pause, tint: controls.tint(key)) {
                    act(key, controls)
                }
                .disabled(!controls.ready(key))
                if !full || key != .more { Spacer(minLength: 0) }
            }
            if !full {
                HudBarButton(symbol: "arrow.up.left.and.arrow.down.right", title: model.strings.r("full_screen"), size: Self.size, named: false, action: actions.player.fullScreen)
            }
        }
        .padding(.horizontal, 4)
        .frame(height: Self.size.bar)
        .pictureGlass(TouchCorners.player.bar(Self.size.bar))
        .opacity(hud.channels ? 0.72 : 1)
    }

    private func act(_ key: HudButton, _ controls: HudControls) {
        switch key {
        case .audio: actions.player.option(.audio)
        case .subtitles: actions.player.option(.subtitles)
        case .more: actions.more()
        case .channels where !full: actions.channels()
        default: controls.act(key)
        }
        hud.touch()
    }
}

/// Por baixo da imagem, ao alto: o canal primeiro, o que está a dar nele, de que trata, e o que vem a seguir com o sino do lembrete. Um
/// toque no canal abre o guia dele.
struct PhoneNow: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let onGuide: () -> Void

    var body: some View {
        // (O programa muda com as horas.)
        TimelineView(.periodic(from: .now, by: 30)) { _ in content }
            .task(id: channel.key) { model.requestShortEpg(channel) }
    }

    private var content: some View {
        let s = model.strings, pair = model.onNow(channel), favorite = model.isFavorite(channel)
        let again = model.catchup.map { c in model.schedule(channel).first { $0.startMs == c.startMs } ?? EpgEntry(title: c.title, startMs: c.startMs, endMs: c.endMs) }
        let shown = again ?? pair.now
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 4) {
                Button(action: onGuide) {
                    HStack(spacing: 14) {
                        if model.prefs.showLogos {
                            ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 52, height: 30), plate: true)
                                .frame(width: 68, height: 48)
                                .background(Theme.plate, in: RoundedRectangle(cornerRadius: TouchCorners.player.plate(48), style: .continuous))
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").font(.goat(size: 19, weight: .medium)).monospacedDigit().foregroundStyle(Theme.textFaint) }
                                Text(channel.name).font(.goat(size: 21, weight: .bold)).foregroundStyle(Theme.text)
                            }
                            Text(shown?.title ?? s.r("no_guide")).font(.goat(size: 15)).foregroundStyle(shown == nil ? Theme.textFaint : Theme.textDim)
                        }
                        .lineLimit(1)
                        Spacer(minLength: 0)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Button {
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    model.toggleFavorite(channel)
                } label: {
                    Image(systemName: favorite ? "star.fill" : "star").font(.system(size: 20, weight: .medium)).foregroundStyle(favorite ? Theme.star : Theme.textDim)
                        .frame(width: 48, height: 48).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(s.r(favorite ? "remove_favorite" : "add_favorite"))
            }
            if let about = shown?.info?.text {
                Text(about).font(.goat(size: 13.5)).foregroundStyle(Theme.textFaint).lineSpacing(3).lineLimit(2).padding(.top, 9).padding(.trailing, 10)
            }
            if let next = pair.next, again == nil {
                let reminded = model.hasReminder(channel, next)
                Button { model.toggleReminder(channel, next) } label: {
                    HStack(spacing: 9) {
                        Text("\(s.r("column_next")) \(hhmm(next.start))").font(.goat(size: 13.5)).monospacedDigit().foregroundStyle(Theme.textFaint).fixedSize()
                        Text(next.title).font(.goat(size: 14.5, weight: .semibold)).foregroundStyle(Theme.textDim).lineLimit(1)
                        Spacer(minLength: 0)
                        Image(systemName: reminded ? "bell.fill" : "bell").font(.system(size: 16)).foregroundStyle(reminded ? Theme.sky : Theme.textFaint).frame(width: 48, height: 40)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("\(hhmm(next.start)) \(next.title), \(s.r(reminded ? "remove_reminder" : "set_reminder"))")
            }
        }
        .padding(.leading, 16).padding(.trailing, 6).padding(.top, 12).padding(.bottom, 2)
    }
}

/// O que não cabe na barra, numa folha: tudo o que se pode fazer ao canal a dar. [close] fecha-a, e só depois faz o que lhe derem (o que
/// abre outra folha tem de esperar que esta saia).
struct PhoneMore: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let tiles: Tiles
    let actions: PlayerActions
    let close: (@escaping () -> Void) -> Void

    var body: some View {
        let s = model.strings, favorite = model.isFavorite(channel)
        NavigationStack {
            List {
                row("calendar", s.r("tv_guide")) { close { actions.guideChannel(channel) } }
                if model.recordingOf(channel) != nil {
                    row("stop.circle.fill", s.r("stop_recording"), tint: .red) { close { model.stopRecording(channel) } }
                } else if model.catchup == nil {
                    row("record.circle", s.r("record")) { close { model.recordNow(channel) } }
                }
                row(favorite ? "star.fill" : "star", s.r(favorite ? "remove_favorite" : "add_favorite"), tint: favorite ? Theme.star : nil) { close { model.toggleFavorite(channel) } }
                several(s)
                // Atrás do direto ou num catch-up: a velocidade (1× → 1,25× → 1,5× → 2×), sem fechar a folha.
                if model.catchup != nil || model.player.timeshift.shifted {
                    row("gauge.with.dots.needle.67percent", s.r("playback_speed"), value: speedLabel(model.player.speed)) { model.player.speed = PlaybackSpeed.next(model.player.speed) }
                }
                ForEach(PlayerOption.shown(model).filter { $0 != .audio && $0 != .subtitles }) { option in
                    // Com o temporizador ligado, quanto falta.
                    let left = option == .sleep ? model.sleepAt.map { "\(Int($0.timeIntervalSinceNow / 60) + 1) min" } : nil
                    row(option.symbol, option.title(model), value: left, on: option == .background && model.backgroundAudioOn) { close { actions.option(option) } }
                }
                // A imagem do canal, sem os botões, para a fototeca.
                if !model.isRadio { row("camera", s.r("save_picture")) { close { PhonePicture.save(model, channel: channel) } } }
                if model.player.pictureInPicture != nil { row("pip.enter", s.r("picture_in_picture")) { close(actions.smallWindow) } }
                // Com um PIN definido: este canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
                if model.prefs.pinHash != nil {
                    let locked = model.isChannelLockedSetting(channel)
                    row(locked ? "lock.fill" : "lock", s.r("lock_channel"), on: locked) {
                        close { if locked { model.askToRemoveLock(channel) } else { model.toggleChannelLock(channel) } }
                    }
                }
            }
            .navigationTitle(channel.name)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(s.r("close")) { close {} } } }
        }
        .presentationDetents([.medium, .large])
        .playerSheet()
    }

    /// Mais canais ao mesmo tempo: dois no iPhone, até quatro no iPad.
    @ViewBuilder private func several(_ s: Strings) -> some View {
        if model.extras.count < (Looks.phone ? 1 : AppModel.maxExtras) {
            row("rectangle.split.2x1", s.r(tiles.several ? "add_channel" : "second_channel")) { close { actions.pick(nil) } }
        }
        if tiles.several { row("rectangle.2.swap", s.r("change_second")) { close { actions.pick(tiles.slot ?? 0) } } }
    }

    private func row(_ symbol: String, _ title: String, value: String? = nil, on: Bool = false, tint: Color? = nil, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                Image(systemName: symbol).font(.system(size: 17, weight: .medium)).foregroundStyle(tint ?? (on ? Theme.sky : Theme.textDim)).frame(width: 26)
                Text(title).foregroundStyle(Theme.text)
                Spacer(minLength: 8)
                if let value { Text(value).monospacedDigit().foregroundStyle(Theme.textFaint) }
                if on { Image(systemName: "checkmark").foregroundStyle(Theme.sky) }
            }
        }
    }
}
