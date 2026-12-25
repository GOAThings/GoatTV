import GoatCore
import SwiftUI

/*
 * O que está por cima do vídeo no iPad e no Mac (HUD 41, o de todas as apps): em ecrã inteiro o canal em grande com o programa por
 * baixo; a barra do programa; e uma barra de vidro com os botões, que acaba com o que só esse aparelho tem (ver HudEnds). Na página do
 * canal o nome e o programa já estão escritos por baixo do vídeo: ficam só as duas barras. O do iPhone faz-se com as mesmas peças (ver
 * iPhone/PhoneHud.swift).
 */

struct StageHud: View {
    @Environment(AppModel.self) private var model
    let full: Bool
    let hud: HudModel
    let tiles: Tiles
    let actions: PlayerActions

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // (Com vários canais, cada imagem tem o nome dela, e não há uma barra que seja de todos. Um que não abriu não tem por onde andar.)
            if !tiles.several {
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    VStack(alignment: .leading, spacing: full ? 14 : 4) {
                        if full { HudChannel() }
                        if model.player.state != .failed { HudProgress(hud: hud) }
                    }
                }
                .padding(.bottom, full ? 14 : 6)
            }
            HudButtons(full: full, hud: hud, tiles: tiles, actions: actions)
            if hud.channels {
                HudChannels(hud: hud).padding(.top, 16).onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { hud.row = $0 }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .onHover { hud.over = $0 }
        .padding(.horizontal, full ? 40 : 14)
        .padding(.top, full ? 200 : 70).padding(.bottom, full ? 30 : 12)
        .background {
            // Começa devagar, para não se ver onde acaba.
            LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black.opacity(0.08), location: 0.15),
                                   .init(color: .black.opacity(0.36), location: 0.38), .init(color: .black.opacity(0.62), location: 0.6),
                                   .init(color: .black.opacity(0.8), location: 1)], startPoint: .top, endPoint: .bottom)
        }
        .animation(.smooth(duration: 0.25), value: hud.channels)
        .contentShape(Rectangle())
        .frame(maxHeight: .infinity, alignment: .bottom)
    }
}

/// Em ecrã inteiro: o logótipo, o canal em grande e o programa; à direita, o que se está a receber e o que vem a seguir. [small]: as
/// medidas de um iPhone deitado.
struct HudChannel: View {
    @Environment(AppModel.self) private var model
    var small = false

    var body: some View {
        if let channel = model.channelShown {
            let s = model.strings
            let pair = model.onNow(channel)
            let shown = model.catchup.map { EpgEntry(title: $0.title, startMs: $0.startMs, endMs: $0.endMs) } ?? pair.now
            HStack(alignment: .bottom, spacing: small ? 16 : 24) {
                if model.prefs.showLogos {
                    ChannelLogo(url: model.logo(for: channel), name: channel.name, size: small ? CGSize(width: 92, height: 50) : CGSize(width: 150, height: 76), shadow: true)
                }
                VStack(alignment: .leading, spacing: small ? 2 : 4) {
                    HStack(alignment: .firstTextBaseline, spacing: small ? 9 : 13) {
                        if model.prefs.showNumbers, channel.listed { Text(verbatim: "\(channel.num)").foregroundStyle(OnPicture.faint) }
                        Text(channel.name)
                        if model.isFavorite(channel) { Image(systemName: "star.fill").font(.system(size: small ? 14 : 20)) }
                    }
                    .font(.goat(size: small ? 24 : 38, weight: .bold)).lineLimit(1)
                    HStack(alignment: .firstTextBaseline, spacing: small ? 10 : 14) {
                        if let shown {
                            Text(shown.title).font(.goat(size: small ? 15 : 18, weight: .semibold)).lineLimit(1)
                            Text(ProgrammeText.times(shown, s, left: model.catchup == nil)).font(.goat(size: small ? 13.5 : 15.5)).foregroundStyle(OnPicture.dim)
                                .lineLimit(1).fixedSize()
                        } else {
                            Text(s.r("no_guide")).font(.goat(size: small ? 14 : 16)).foregroundStyle(OnPicture.dim)
                        }
                    }
                }
                Spacer(minLength: small ? 12 : 20)
                VStack(alignment: .trailing, spacing: small ? 1 : 4) {
                    Text(model.player.hudStream.line(s)).font(.goat(size: small ? 12 : 13.5)).foregroundStyle(OnPicture.dim)
                    if model.catchup == nil, let next = pair.next {
                        Text("\(s.r("column_next")) \(hhmm(next.start))").font(.goat(size: small ? 12 : 14)).foregroundStyle(OnPicture.dim).padding(.top, 3)
                        Text(next.title).font(.goat(size: small ? 14 : 16.5, weight: .semibold))
                    }
                }
                .lineLimit(1)
                .frame(maxWidth: small ? 200 : 360, alignment: .trailing)
                .fixedSize(horizontal: true, vertical: false)
            }
            .monospacedDigit()
            .shadow(color: .black.opacity(0.45), radius: 6, y: 1)
        }
    }
}

/// O que se escreve de um programa.
enum ProgrammeText {
    /// "01:30 – 03:30 · 69 min left"
    @MainActor static func times(_ e: EpgEntry, _ s: Strings, left: Bool = true) -> String {
        "\(hhmm(e.start)) – \(hhmm(e.end))" + (left ? " · " + minutes(e, s) : "")
    }

    @MainActor static func minutes(_ e: EpgEntry, _ s: Strings) -> String { s.r("minutes_left", "\(max(0, (e.endMs - nowMs() + 59_999) / 60_000))") }
}

extension PlayerEngine.HudStream {
    /// A linha do HUD ("1080p · 50 fps · 5.1"), com o som na língua da app.
    @MainActor func line(_ s: Strings) -> String {
        let sound: String? = switch audioChannels {
        case ...0: nil
        case 1: s.r("audio_label_mono")
        case 2: s.r("stereo")
        case 6: "5.1"
        case 8: "7.1"
        default: s.r("channels_audio", "\(audioChannels)")
        }
        return HudRules.streamLine(height: height, fps: fps, sound: sound, hdr: hdr)
    }
}

/// A barra do programa, com o botão redondo: arrasta-se quando se pode andar para trás, e diz para onde se vai. Em árabe anda da direita
/// para a esquerda.
struct HudProgress: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    let hud: HudModel
    @State private var over = false

    var body: some View {
        let clock = PlayerClock(model)
        if let duration = clock.duration {
            let position = clock.position
            let fraction = hud.scrub ?? min(1, max(0, Double(position) / Double(duration)))
            HStack(spacing: 10) {
                // Atrás do direto, quanto; num catch-up, onde vai.
                if model.catchup != nil {
                    Text(PlayerClock.text(Int64(fraction * Double(duration))))
                } else if model.player.timeshift.shifted {
                    Text(behindLabel(model.player.timeshift.behindMs))
                }
                bar(fraction, clock, duration, position)
                if model.catchup != nil { Text(PlayerClock.text(duration)) }
            }
            .font(.goat(size: 13, weight: .medium)).monospacedDigit().foregroundStyle(OnPicture.dim)
            // (Para um dedo, apanha-se também um pouco por cima e por baixo.)
            .frame(height: Desktop.on ? 20 : 44).padding(.vertical, Desktop.on ? 0 : -12)
        }
    }

    private func bar(_ fraction: Double, _ clock: PlayerClock, _ duration: Int64, _ position: Int64) -> some View {
        GeometryReader { geo in
            let width = max(1, geo.size.width), x = width * fraction, busy = over || hud.scrub != nil, mirrored = direction == .rightToLeft
            // (O dedo conta-se da esquerda em todas as línguas; o resto, de onde começa a leitura.)
            let at = { (drag: DragGesture.Value) in Double(min(1, max(0, (mirrored ? width - drag.location.x : drag.location.x) / width))) }
            ZStack(alignment: .leading) {
                Capsule().fill(OnPicture.text.opacity(0.26)).frame(height: busy ? 6 : 4)
                Capsule().fill(Theme.accent(model.prefs.accent)).frame(width: max(0, x), height: busy ? 6 : 4)
                Circle().fill(OnPicture.text).frame(width: 14, height: 14).shadow(color: .black.opacity(0.4), radius: 3).padding(.leading, min(width - 14, max(0, x - 7)))
            }
            .frame(maxHeight: .infinity)
            .overlay(alignment: .topLeading) {
                if let label = hud.scrub.map({ clock.label(Int64($0 * Double(duration)), from: position) }) ?? hud.jumps.label(model), !label.isEmpty {
                    Text(label).font(.goat(size: 13, weight: .semibold)).foregroundStyle(OnPicture.text).fixedSize()
                        .padding(.horizontal, 10).padding(.vertical, 4)
                        .background(Color.black.opacity(0.6), in: Capsule())
                        .frame(width: 120)
                        .padding(.leading, min(width - 120, max(0, x - 60)))
                        .offset(y: -28)
                        .allowsHitTesting(false)
                }
            }
            .contentShape(Rectangle())
            .onHover { over = $0 && clock.canSeek }
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged {
                    hud.scrub = at($0)
                    hud.touch()
                }
                .onEnded {
                    hud.scrub = nil
                    PlayerClock(model).go(to: Int64(at($0) * Double(duration)), from: position)
                }, including: clock.canSeek ? .all : .none)
        }
        .animation(.easeOut(duration: 0.12), value: over)
    }
}

/// O que os botões da barra dizem, mostram e fazem: os mesmos na barra larga e na do iPhone.
@MainActor
struct HudControls {
    let model: AppModel
    let hud: HudModel
    let tiles: Tiles
    let actions: PlayerActions
    /// Com vários canais: o que se ouve na imagem grande.
    @Binding var big: Bool

    /// Os botões do canal a dar, pelas regras de todas as apps.
    var one: [HudButton] {
        let ts = model.player.timeshift, clock = PlayerClock(model)
        var state = HudState()
        // Com o canal ainda a abrir, a pausa já lá está: não aparece de repente no meio dos outros.
        state.canPause = model.catchup != nil || ts.available || model.halted || (model.player.timeshiftEnabled && model.player.state != .playing)
        state.offLive = !clock.live
        state.canStartOver = clock.canStartOver
        state.canRecord = recording || model.canRecord(soon: true)
        return HudRules.bar(state)
    }

    /// Já se pode carregar nele.
    func ready(_ key: HudButton) -> Bool { key != .record || recording || model.canRecord() }

    /// Com vários canais: os do conjunto (cada imagem tem o nome e o X dela).
    var several: [HudButton] {
        let more: [HudButton] = model.extras.count < AppModel.maxExtras ? [.addChannel] : [], change: [HudButton] = tiles.slot == nil ? [] : [.changeChannel]
        return [.layout] + more + change + [.audio, .subtitles]
    }

    private var recording: Bool { model.current.flatMap { model.recordingOf($0) } != nil }

    func title(_ key: HudButton) -> String {
        let s = model.strings
        switch key {
        case .pause: return model.halted ? s.r("resume").capitalizedFirst : s.r("pause_live")
        case .startOver: return s.r("start_over")
        // (Com quanto se está atrás.)
        case .goLive: return s.r("player_go_live") + (model.catchup == nil ? "  " + behindLabel(model.player.timeshift.behindMs) : "")
        case .channels: return s.r("search_channels")
        case .guide: return s.r("tv_guide")
        case .record: return s.r(recording ? "stop_recording" : "record")
        case .audio: return s.r("audio")
        case .subtitles: return s.r("subtitles")
        case .layout: return s.r("split_screen")
        case .addChannel: return s.r("add_channel")
        case .changeChannel: return s.r("change_this_channel")
        default: return s.r("more")
        }
    }

    func symbol(_ key: HudButton) -> String {
        switch key {
        case .pause: model.halted ? "play.fill" : "pause.fill"
        case .startOver: "arrow.counterclockwise"
        case .goLive: "forward.end.fill"
        case .channels: "list.bullet"
        case .guide: "calendar"
        case .record: recording ? "stop.circle.fill" : "record.circle"
        case .audio: "music.note"
        case .subtitles: "captions.bubble"
        case .layout: big ? "rectangle.split.2x2" : "rectangle.bottomthird.inset.filled"
        case .addChannel: "plus"
        case .changeChannel: "rectangle.2.swap"
        default: "ellipsis"
        }
    }

    /// (A gravar, o botão que pára é vermelho.)
    func tint(_ key: HudButton) -> Color? { key == .record && recording ? .red : nil }

    func act(_ key: HudButton) {
        switch key {
        case .pause: model.pauseOrResume()
        case .startOver: PlayerClock(model).startOver()
        case .goLive: PlayerClock(model).goLive()
        case .channels: hud.channels.toggle()
        case .guide: actions.guide()
        case .record:
            guard let channel = model.current else { return }
            if recording { model.stopRecording(channel) } else { model.recordNow(channel) }
        case .layout: big.toggle()
        default: break
        }
    }
}

/// A barra dos botões. Para o áudio e a qualidade é ela que passa a ser as escolhas; o resto do que abrem sai deles (ver HudPops).
private struct HudButtons: View {
    @Environment(AppModel.self) private var model
    let full: Bool
    let hud: HudModel
    let tiles: Tiles
    let actions: PlayerActions
    @AppStorage("pad_multi_big") private var big = false

    private var controls: HudControls { HudControls(model: model, hud: hud, tiles: tiles, actions: actions, big: $big) }

    var body: some View {
        let controls = self.controls, size: HudSize = full ? .full : .page
        // Na página, os canais já estão ao lado da imagem.
        let items = tiles.several ? controls.several : controls.one.filter { full || $0 != .channels }
        GeometryReader { geo in
            let fit = HudFit(items, titles: items.map { controls.title($0) }, size: size, width: geo.size.width)
            HStack(spacing: HudSize.gap) {
                ForEach(Array(items.enumerated()), id: \.element) { place, key in
                    button(key, controls, HudFace(place: place, named: fit.named.contains(key), edge: fit.edge, size: size))
                        .away(place, for: hud.bar)
                }
                Spacer(minLength: 0)
                HStack(spacing: HudSize.gap) { HudEnds(full: full, size: size, fit: fit, hud: hud, actions: actions) }
                    .away(items.count + 1, for: hud.bar)
            }
            .padding(.horizontal, 7)
            .frame(height: size.bar)
        }
        .frame(height: size.bar)
        .hudSpot(.bar)
        .hudBarMenu(hud, tiles, actions)
        .pictureGlass(TouchCorners.player.bar(size.bar))
        .opacity(hud.channels ? 0.72 : 1)
    }

    /// O áudio, as legendas e o "Mais" abrem um popup.
    @ViewBuilder private func button(_ key: HudButton, _ controls: HudControls, _ face: HudFace) -> some View {
        // (Quem o abre quer saber como o botão está.)
        let _ = hud.placed(key, face)
        let page: HudPage? = switch key {
        case .audio: .audio
        case .subtitles: .subtitles
        case .more: .more
        default: nil
        }
        if key == .addChannel || key == .changeChannel {
            // (As listas, os grupos e os canais crescem dele.)
            ChannelPicker(slot: key == .addChannel ? nil : tiles.slot, title: controls.title(key), symbol: controls.symbol(key)) { label(key, controls, face) }
        } else {
            Button {
                if let page { hud.toggle(page) } else { controls.act(key) }
                hud.touch()
            } label: {
                if key == .pause { HudMainLabel(hud: hud, symbol: controls.symbol(key), title: controls.title(key), face: face) } else { label(key, controls, face) }
            }
            .buttonStyle(.plain)
            .accessibilityLabel(controls.title(key))
            .hudSpot(key == .more ? .more : key == .audio ? .audio : nil)
            .disabled(!controls.ready(key))
        }
    }

    private func label(_ key: HudButton, _ controls: HudControls, _ face: HudFace) -> some View {
        HudBarLabel(symbol: controls.symbol(key), title: controls.title(key), size: face.size, edge: face.edge, named: face.named, tint: controls.tint(key))
    }
}

/// O botão principal, o branco. Só há uma pílula branca: com um popup aberto está lá, e este fica como os outros.
private struct HudMainLabel: View {
    let hud: HudModel
    let symbol: String
    let title: String
    let face: HudFace

    var body: some View {
        let taken = hud.taken
        ZStack {
            HudBarLabel(symbol: symbol, title: title, size: face.size, edge: face.edge, named: face.named, main: true).opacity(1 - taken)
            if taken > 0 { HudBarLabel(symbol: symbol, title: title, size: face.size, edge: face.edge, named: face.named).opacity(taken).allowsHitTesting(false) }
        }
    }
}

extension String {
    /// Com a primeira letra grande (há textos da TV que a têm pequena, por serem o fim de uma frase).
    var capitalizedFirst: String { prefix(1).uppercased() + dropFirst() }
}
