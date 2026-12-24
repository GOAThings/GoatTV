import GoatCore
import SwiftUI

/*
 * O que está por cima do vídeo num computador (HUD 41, o da TV): em ecrã inteiro o canal em grande com o programa por baixo; a
 * barra do programa; e uma barra de vidro com os botões, que acaba com o volume, a janela pequena e o ecrã inteiro. Na página do
 * canal o nome e o programa já estão escritos por baixo do vídeo: ficam só as duas barras.
 */

struct MacHud: View {
    @Environment(AppModel.self) private var model
    let full: Bool
    let hud: HudState
    let tiles: Tiles
    let actions: PlayerActions

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // (Com vários canais, cada imagem tem o nome dela, e não há uma barra que seja de todos.)
            if !tiles.several {
                TimelineView(.periodic(from: .now, by: 1)) { _ in
                    VStack(alignment: .leading, spacing: full ? 14 : 4) {
                        if full { HudChannel() }
                        HudProgress(hud: hud)
                    }
                }
                .padding(.bottom, full ? 14 : 6)
            }
            HudButtons(full: full, hud: hud, tiles: tiles, actions: actions)
            if hud.channels { HudChannels(full: full, hud: hud).padding(.top, full ? 20 : 14).transition(.move(edge: .bottom).combined(with: .opacity)) }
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

/// Em ecrã inteiro: o logótipo, o canal em grande e o programa; à direita, o que se está a receber e o que vem a seguir.
private struct HudChannel: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if let channel = model.current {
            let s = model.strings
            let pair = model.nowNext(for: channel)
            let shown = model.catchup.map { EpgEntry(title: $0.title, startMs: $0.startMs, endMs: $0.endMs) } ?? pair.now
            HStack(alignment: .bottom, spacing: 24) {
                if model.prefs.showLogos {
                    ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 150, height: 76), shadow: true)
                }
                VStack(alignment: .leading, spacing: 4) {
                    HStack(alignment: .firstTextBaseline, spacing: 13) {
                        if model.prefs.showNumbers { Text(verbatim: "\(channel.num)").foregroundStyle(OnPicture.faint) }
                        Text(channel.name)
                        if model.isFavorite(channel) { Image(systemName: "star.fill").font(.system(size: 20)) }
                    }
                    .font(.goat(size: 38, weight: .bold)).lineLimit(1)
                    HStack(alignment: .firstTextBaseline, spacing: 14) {
                        if let shown {
                            Text(shown.title).font(.goat(size: 18, weight: .semibold)).lineLimit(1)
                            Text(ProgrammeText.times(shown, s, left: model.catchup == nil)).font(.goat(size: 15.5)).foregroundStyle(OnPicture.dim).lineLimit(1).fixedSize()
                        } else {
                            Text(s.r("no_guide")).font(.goat(size: 16)).foregroundStyle(OnPicture.dim)
                        }
                    }
                }
                Spacer(minLength: 20)
                VStack(alignment: .trailing, spacing: 4) {
                    Text(StreamText.line(model.player.hudStream, s)).font(.goat(size: 13.5)).foregroundStyle(OnPicture.dim)
                    if model.catchup == nil, let next = pair.next {
                        Text("\(s.r("column_next")) \(hhmm(next.start))").font(.goat(size: 14)).foregroundStyle(OnPicture.dim).padding(.top, 3)
                        Text(next.title).font(.goat(size: 16.5, weight: .semibold))
                    }
                }
                .lineLimit(1)
                .frame(maxWidth: 360, alignment: .trailing)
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

/// O que se está a receber, numa linha sossegada: a imagem, a cadência, o HDR e o som.
enum StreamText {
    @MainActor static func line(_ h: PlayerEngine.HudStream, _ s: Strings) -> String {
        var parts: [String] = []
        switch h.height {
        case ...0: break
        case 2000...: parts.append("4K")
        case 1400...: parts.append("1440p")
        case 1000...: parts.append("1080p")
        case 700...: parts.append("720p")
        default: parts.append("\(h.height)p")
        }
        if h.fps > 0 {
            let whole = h.fps.rounded() == h.fps || h.fps > 100
            parts.append((whole ? String(format: "%.0f", h.fps) : String(format: "%.2f", h.fps).replacingOccurrences(of: ".00", with: "")) + " fps")
        }
        if let hdr = h.hdr { parts.append(hdr) }
        switch h.audioChannels {
        case ...0: break
        case 1: parts.append(s.r("audio_label_mono"))
        case 2: parts.append(s.r("stereo"))
        case 6: parts.append("5.1")
        case 8: parts.append("7.1")
        default: parts.append(s.r("channels_audio", "\(h.audioChannels)"))
        }
        return parts.joined(separator: " · ")
    }
}

/// A barra do programa, com o botão redondo: arrasta-se quando se pode andar para trás, e diz para onde se vai.
private struct HudProgress: View {
    @Environment(AppModel.self) private var model
    let hud: HudState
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
            .frame(height: 20)
        }
    }

    private func bar(_ fraction: Double, _ clock: PlayerClock, _ duration: Int64, _ position: Int64) -> some View {
        GeometryReader { geo in
            let width = geo.size.width, x = width * fraction, busy = over || hud.scrub != nil
            ZStack(alignment: .leading) {
                Capsule().fill(OnPicture.text.opacity(0.26)).frame(height: busy ? 6 : 4)
                Capsule().fill(Theme.accent(model.prefs.accent)).frame(width: max(0, x), height: busy ? 6 : 4)
                Circle().fill(OnPicture.text).frame(width: 14, height: 14).shadow(color: .black.opacity(0.4), radius: 3).offset(x: min(width - 14, max(0, x - 7)))
            }
            .frame(maxHeight: .infinity)
            .overlay(alignment: .topLeading) {
                if let label = hud.scrub.map({ clock.label(Int64($0 * Double(duration)), from: position) }) ?? hud.jumps.label(model), !label.isEmpty {
                    Text(label).font(.goat(size: 13, weight: .semibold)).foregroundStyle(OnPicture.text).fixedSize()
                        .padding(.horizontal, 10).padding(.vertical, 4)
                        .background(Color.black.opacity(0.6), in: Capsule())
                        .frame(width: 120)
                        .offset(x: min(width - 120, max(0, x - 60)), y: -28)
                        .allowsHitTesting(false)
                }
            }
            .contentShape(Rectangle())
            .onHover { over = $0 && clock.canSeek }
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged {
                    hud.scrub = Double(min(1, max(0, $0.location.x / width)))
                    hud.touch()
                }
                .onEnded {
                    hud.scrub = nil
                    PlayerClock(model).go(to: Int64(Double(min(1, max(0, $0.location.x / width))) * Double(duration)), from: position)
                }, including: clock.canSeek ? .all : .none)
        }
        .animation(.easeOut(duration: 0.12), value: over)
        .environment(\.layoutDirection, .leftToRight)
    }
}

/// A barra dos botões.
private struct HudButtons: View {
    @Environment(AppModel.self) private var model
    let full: Bool
    let hud: HudState
    let tiles: Tiles
    let actions: PlayerActions

    /// O que cabe em cada largura: o tamanho dos botões, os nomes que ficam e se há espaço para a barra do volume.
    private struct Plan {
        var size: HudSize
        var slider = true
        var named: Set<HudButton> = []
        var gap: CGFloat = 2
    }

    private func plan(_ list: [HudButton], _ width: CGFloat) -> Plan {
        let size: HudSize = full ? .full : .page
        let names = Dictionary(uniqueKeysWithValues: list.map { ($0, size.width(title($0))) })
        // O traço, o volume, a janela pequena e o ecrã inteiro; e as margens da barra.
        func ends(_ size: HudSize, slider: Bool) -> CGFloat { 17 + 34 + (slider ? 88 : 0) + 2 * size.iconWidth + 14 }
        for slider in [true, false] {
            let room = width - ends(size, slider: slider)
            guard CGFloat(list.count) * size.iconWidth <= room else { continue }
            let fit = HudButton.fit(list, names: names, icon: size.iconWidth, room: room, gaps: full ? (wide: 8, small: 2) : (wide: 4, small: 0))
            return Plan(size: size, slider: slider, named: fit.named, gap: fit.gap)
        }
        return Plan(size: .small, slider: false, gap: 0)
    }

    private var list: [HudButton] {
        let ts = model.player.timeshift, clock = PlayerClock(model)
        // Com o canal ainda a abrir, a pausa já lá está: não aparece de repente no meio dos outros.
        let canPause = model.catchup != nil || ts.available || halted || (model.player.timeshiftEnabled && model.player.state != .playing)
        let record = model.catchup == nil && (recording || ts.feed != nil)
        let all = HudButton.shown(canPause: canPause, live: clock.live, canStartOver: clock.canStartOver, canRecord: record)
        // Com vários canais ficam os que são do conjunto, e os do que se ouve.
        return tiles.several ? all.filter { [.channels, .audio, .subtitles, .more].contains($0) } : all
    }

    private var halted: Bool { model.player.paused || model.remoteStopped }
    private var recording: Bool { model.current.flatMap { model.recordingOf($0) } != nil }

    private func title(_ button: HudButton) -> String {
        let s = model.strings
        switch button {
        case .pause: return halted ? s.r("resume").capitalizedFirst : s.r("pause_live")
        case .startOver: return s.r("start_over")
        case .goLive: return s.r("player_go_live")
        case .channels: return s.r("search_channels")
        case .guide: return s.r("tv_guide")
        case .record: return s.r(recording ? "stop_recording" : "record")
        case .audio: return s.r("audio")
        case .subtitles: return s.r("subtitles")
        case .more: return s.r("more")
        }
    }

    var body: some View {
        let list = self.list
        let height = (full ? HudSize.full : .page).bar
        GeometryReader { geo in
            let plan = self.plan(list, geo.size.width)
            HStack(spacing: plan.gap) {
                ForEach(list, id: \.self) { button($0, plan) }
                Spacer(minLength: 0)
                Rectangle().fill(OnPicture.text.opacity(0.18)).frame(width: 1, height: height * 0.46).padding(.horizontal, 8)
                volume(plan)
                HudBarButton(symbol: "pip.enter", title: model.strings.r("picture_in_picture"), size: plan.size, named: false, action: actions.smallWindow)
                HudBarButton(symbol: full ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right",
                             title: model.strings.r(full ? "leave_full_screen" : "full_screen"), size: plan.size, named: false, action: actions.fullScreen)
            }
            .padding(.horizontal, 7)
            .frame(height: height)
        }
        .frame(height: height)
        .pictureGlass((full ? HudSize.full : .page).radius)
        .opacity(hud.channels ? 0.72 : 1)
    }

    @ViewBuilder private func volume(_ plan: Plan) -> some View {
        if plan.slider {
            VolumeControl { hud.touch() }.padding(.trailing, 4)
        } else {
            HudBarButton(symbol: MacVolume.shared.symbol, title: model.strings.r("mute"), size: plan.size, named: false) { MacVolume.shared.mute() }
        }
    }

    @ViewBuilder private func button(_ button: HudButton, _ plan: Plan) -> some View {
        let named = plan.named.contains(button)
        switch button {
        case .pause:
            bar(button, halted ? "play.fill" : "pause.fill", plan, main: true) {
                if model.remoteStopped { model.remotePlay() } else { model.player.togglePause() }
            }
        case .startOver: bar(button, "arrow.counterclockwise", plan) { PlayerClock(model).startOver() }
        case .goLive: bar(button, "forward.end.fill", plan) { PlayerClock(model).goLive() }
        case .channels: bar(button, "list.bullet", plan) { hud.channels.toggle() }
        case .guide: bar(button, "calendar", plan, action: actions.guide)
        case .record:
            bar(button, recording ? "stop.circle.fill" : "record.circle", plan, tint: recording ? .red : nil) {
                guard let channel = model.current else { return }
                if recording { model.stopRecording(channel) } else { model.recordNow(channel) }
            }
        case .audio: balloon(button, .audio, "music.note", plan)
        case .subtitles: balloon(button, .subtitles, "captions.bubble", plan)
        case .more:
            Menu { PlayerMenu(tiles: tiles, actions: actions) } label: {
                HudBarLabel(symbol: "ellipsis", title: title(button), size: plan.size, named: named)
            }
            .buttonStyle(.plain)
            .fixedSize()
            .help(named ? "" : title(button))
            .accessibilityLabel(title(button))
        }
    }

    private func bar(_ button: HudButton, _ symbol: String, _ plan: Plan, main: Bool = false, tint: Color? = nil, action: @escaping () -> Void) -> some View {
        HudBarButton(symbol: symbol, title: title(button), size: plan.size, named: plan.named.contains(button), main: main, tint: tint) {
            action()
            hud.touch()
        }
    }

    /// O áudio e as legendas abrem num balão por cima do botão.
    private func balloon(_ button: HudButton, _ option: PlayerOption, _ symbol: String, _ plan: Plan) -> some View {
        bar(button, symbol, plan) { hud.open = hud.open == option ? nil : option }
            .popover(isPresented: Binding(get: { hud.open == option }, set: { if !$0, hud.open == option { hud.open = nil } }), arrowEdge: .top) {
                PlayerOptionsSheet(player: tiles.player, option: option).inBalloon(width: 340, height: 400)
            }
    }
}

extension String {
    /// Com a primeira letra grande (há textos da TV que a têm pequena, por serem o fim de uma frase).
    var capitalizedFirst: String { prefix(1).uppercased() + dropFirst() }
}
