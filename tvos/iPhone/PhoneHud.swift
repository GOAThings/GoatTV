import GoatCore
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/*
 * O HUD do iPhone (HUD 41, o de todas as apps: ver Wide/Player/Hud.swift), com os botões só com o ícone. Ao alto, por cima da imagem
 * pequena, a barra do programa e a de vidro com o essencial: o canal e o programa estão escritos por baixo dela (PhoneNow). Deitado, tudo, e
 * a fila dos canais por baixo dos botões. Em cima, sair, o AirPlay e a janela pequena. O que não cabe na barra cresce do "Mais" (ver RowMenu); o áudio é a
 * própria barra ou, ao alto, onde ela é estreita, também cresce do botão dele; e as legendas afastam a imagem (ver RoomMenu).
 */

/// O que os botões do vídeo mudam fora dele.
struct PhoneActions {
    let player: PlayerActions
    /// Ao alto, o canal passa ao mini-leitor; deitado, sai do ecrã inteiro.
    let back: () -> Void
    /// Ao alto: a lista por baixo do vídeo vai ao canal a dar.
    let channels: () -> Void
}

struct PhoneHud: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    @Environment(\.windowButtons) private var windowButtons
    let full: Bool
    let hud: HudModel
    let tiles: Tiles
    let actions: PhoneActions
    @AppStorage("pad_multi_big") private var big = false
    /// Onde estão os botões de onde saem os menus.
    @State private var moreSpot = RowSpot()
    @State private var audioSpot = RowSpot()

    private static let size = HudSize(bar: 50, button: 42, text: 15, icon: 17, roomy: 13, tight: 13)
    /// Os botões ao alto; os outros estão no "Mais".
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
                    ChannelPicker(slot: slot, title: s.r("change_this_channel"), symbol: "rectangle.2.swap") {
                        Image(systemName: "rectangle.2.swap").font(.system(size: 17, weight: .semibold)).frame(width: 44, height: 44).contentShape(Rectangle())
                    }
                    button("xmark", s.r("close_this_channel")) { model.closeExtra(slot) }
                }
                // O som vai para outro aparelho (colunas, uma Apple TV); ver AirPlayButton.
                AirPlayButton().frame(width: 44, height: 44)
                // O canal continua num canto, fora da app.
                if model.player.pictureInPicture != nil { button("pip.enter", s.r("picture_in_picture"), actions.player.smallWindow) }
            }
            .opacity(busy ? 0 : 1).disabled(busy)
            if !full { button("ellipsis", s.r("more"), openMore).rowSpot(moreSpot, round: 22) }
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
        let controls = HudControls(model: model, hud: hud, tiles: tiles, actions: actions.player, big: $big), keys = controls.one.filter { full || Self.upright.contains($0) }
        return HStack(spacing: 0) {
            ForEach(Array(keys.enumerated()), id: \.element) { place, key in
                barButton(key, place, controls).away(place, for: hud.bar)
                if !full || key != .more { Spacer(minLength: 0) }
            }
            if !full {
                HudBarButton(symbol: "arrow.up.left.and.arrow.down.right", title: model.strings.r("full_screen"), size: Self.size, named: false, action: actions.player.fullScreen)
            }
        }
        .padding(.horizontal, 4)
        .frame(height: Self.size.bar)
        .hudSpot(.bar)
        .hudBarMenu(hud, tiles, actions.player)
        .pictureGlass(TouchCorners.player.bar(Self.size.bar))
        .opacity(hud.channels ? 0.72 : 1)
    }

    @ViewBuilder private func barButton(_ key: HudButton, _ place: Int, _ controls: HudControls) -> some View {
        let named = full && key == .pause
        // (Quem abre um popup quer saber como o botão está.)
        let _ = hud.placed(key, HudFace(place: place, named: named, edge: Self.size.roomy, size: Self.size))
        let button = HudBarButton(symbol: controls.symbol(key), title: controls.title(key), size: Self.size, named: named, main: key == .pause, tint: controls.tint(key)) { act(key, controls) }
            .disabled(!controls.ready(key)).hudSpot(key == .more ? .more : key == .audio ? .audio : nil)
        switch key {
        case .more: button.rowSpot(moreSpot, round: Self.size.button / 2)
        case .audio: button.rowSpot(audioSpot, round: Self.size.button / 2)
        default: button
        }
    }

    private func act(_ key: HudButton, _ controls: HudControls) {
        switch key {
        case .audio: if full { hud.toggle(.audio) } else { openAudio() }
        case .subtitles: hud.toggle(.subtitles)
        case .more: openMore()
        case .channels where !full: actions.channels()
        default: controls.act(key)
        }
        hud.touch()
    }

    // MARK: O que cresce dos botões

    private func openMore() {
        let hud = hud
        let items = PlayerItems(model: model, tiles: tiles, actions: actions.player, big: $big, phone: true, onQuality: full ? { hud.asked = .quality } : nil, onPicture: { hud.asked = .picture })
        let pages = items.pages
        rows.open(.icon, from: moreSpot.box(), round: moreSpot.round, page: { more($0, items, pages) }, gone: { pages.reset() }) { Image(systemName: "ellipsis").modifier(HudIcon(color: $0)) }
    }

    private func openAudio() {
        let model = model, player = tiles.player
        rows.open(.icon, from: audioSpot.box(), round: audioSpot.round, page: { PopPages.audio(model, player, $0) }) { Image(systemName: "music.note").modifier(HudIcon(color: $0)) }
    }

    /// O que não cabe na barra: o guia do canal e gravar, que ao alto não estão nela, e o resto como nas outras apps.
    private func more(_ at: String?, _ items: PlayerItems, _ pages: ChannelPages) -> PopPage {
        let s = model.strings
        var page = items.page(at, pages)
        guard at == nil, let channel = model.channelShown, channel.listed else { return page }
        var first = [PopItem(id: "guide", title: s.r("tv_guide"), icon: "calendar", after: .then) { actions.player.guideChannel(channel) }]
        if !full, model.catchup == nil {
            let recording = model.recordingOf(channel) != nil
            first.append(PopItem(id: "record", title: s.r(recording ? "stop_recording" : "record"), icon: recording ? "stop.circle" : "record.circle") {
                if recording { model.stopRecording(channel) } else { model.recordNow(channel) }
            })
        }
        page.items.insert(contentsOf: first, at: 0)
        return page
    }
}

/// O ícone de um botão, na forma que cresce dele.
private struct HudIcon: ViewModifier {
    let color: Color
    func body(content: Content) -> some View { content.font(.system(size: 17, weight: .semibold)).foregroundStyle(color).frame(maxWidth: .infinity) }
}

/// Por baixo da imagem, ao alto: o canal primeiro, o que está a dar nele, de que trata, e o que vem a seguir com o sino do lembrete. Um
/// toque no canal abre o guia dele.
struct PhoneNow: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    let channel: Channel
    let onGuide: () -> Void
    @State private var star = RowSpot()

    var body: some View {
        // (O programa muda com as horas.)
        TimelineView(.periodic(from: .now, by: 30)) { _ in content }
            .task(id: channel.key) { if channel.listed { model.requestShortEpg(channel) } }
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
                            ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 52, height: 30), plate: LogoPlate(68, 48, TouchCorners.player.plate(48)))
                                .frame(width: 68, height: 48)
                                .background(Theme.plate, in: RoundedRectangle(cornerRadius: TouchCorners.player.plate(48), style: .continuous))
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                if model.prefs.showNumbers, channel.listed { Text(verbatim: "\(channel.num)").font(.goat(size: 19, weight: .medium)).monospacedDigit().foregroundStyle(Theme.textFaint) }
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
                    rows.star(channel, model, from: star)
                } label: {
                    Image(systemName: favorite ? "star.fill" : "star").font(.system(size: 20, weight: .medium)).foregroundStyle(favorite ? Theme.star : Theme.textDim)
                        .frame(width: 48, height: 48).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .rowSpot(star, round: 24)
                .accessibilityLabel(s.r(favorite ? "remove_favorite" : "add_favorite"))
                .opacity(channel.listed ? 1 : 0).disabled(!channel.listed).accessibilityHidden(!channel.listed)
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

