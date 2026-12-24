import AppKit
import GoatCore
import SwiftUI

/// O vídeo com o que está por cima dele: um canal ou vários, o HUD, os avisos e o erro. É o lugar do VideoPane do iPhone e do iPad
/// num computador. Mexer o rato mostra os botões, um clique mostra-os ou esconde-os, dois enchem o ecrã, e a roda muda o volume.
struct MacStage: View {
    /// Na página do canal, a encher o ecrã, ou no mini-leitor (sem botões aqui: ver MacMini).
    enum Place { case page, full, mini }

    @Environment(AppModel.self) private var model
    let place: Place
    let hud: HudState
    let tiles: Tiles
    let actions: PlayerActions
    /// Com vários canais: o que se ouve na imagem grande e os outros por baixo (senão, todos iguais).
    @AppStorage("pad_multi_big") private var big = false
    @State private var explaining = false

    private var full: Bool { place == .full }

    var body: some View {
        ZStack {
            Color.black
            pictures
            // Uma rádio (só som): o logótipo, o nome e o programa no lugar da imagem preta.
            if model.isRadio, !tiles.several, model.player.state != .failed, let channel = model.current {
                RadioView(channel: channel, logo: model.logo(for: channel), programme: model.currentProgramme, label: model.strings.r("radio_label"),
                          playing: model.player.state == .playing && !model.player.paused, accent: model.prefs.accent, compact: !full)
            }
            if place != .mini {
                if !tiles.several { waiting }
                if hud.shown { MacHud(full: full, hud: hud, tiles: tiles, actions: actions).transition(.opacity) }
                if place == .page, !hud.shown, !tiles.several { StageLine().transition(.opacity) }
                if !tiles.several {
                    StageRecording()
                    warnings
                }
                VolumeNotice(hidden: hud.shown).padding(.top, full ? 40 : 18).frame(maxHeight: .infinity, alignment: .top)
            }
        }
        .animation(.easeOut(duration: 0.18), value: hud.shown)
        .foregroundStyle(OnPicture.text)
        .environment(\.onPicture, true)
        .contentShape(Rectangle())
        .onTapGesture { clicked(tiles.focus) }
        .onContinuousHover { phase in
            if case .active = phase, place != .mini { hud.touch() }
        }
        .background { if place != .mini { WheelVolume() } }
        // Ao mudar de sítio, ou de canal, os botões mostram-se um bocadinho.
        .onChange(of: place) { hud.touch() }
        .onChange(of: model.current?.key) { hud.touch(); tiles.applyAudio() }
        .onChange(of: tiles.focus) { tiles.applyAudio() }
        .onChange(of: model.extras.map(\.channel.key)) { tiles.applyAudio() }
        .onAppear { hud.touch() }
        .sheet(isPresented: $explaining) {
            if let error = model.playbackError { PlaybackErrorSheet(info: error) { explaining = false } }
        }
    }

    /// Um clique num canal em silêncio passa-lhe o som; no que se ouve, mostra ou esconde os botões. O segundo de dois seguidos enche o
    /// ecrã. (Conta-os o sistema: esperar por um segundo clique atrasava o primeiro.)
    private func clicked(_ engine: Int?) {
        if (NSApp.currentEvent?.clickCount ?? 1) == 2 { return actions.fullScreen() }
        if tiles.several, tiles.focus != engine {
            tiles.focus = engine
            hud.touch()
        } else {
            hud.toggle()
        }
    }

    // MARK: As imagens

    private var pictures: some View {
        TileGrid(big: big ? (tiles.slot.map { $0 + 1 } ?? 0) : nil, gap: place == .mini ? 2 : 6) {
            tile(model.player, engine: nil, name: model.current?.name ?? "")
            ForEach(model.extras, id: \.engine) { tile(model.player(of: $0), engine: $0.engine, name: $0.channel.name) }
        }
        .padding(tiles.several && place != .mini ? (full ? 12 : 8) : 0)
        .animation(.smooth(duration: 0.35), value: big)
        .animation(.smooth(duration: 0.35), value: tiles.focus)
        .animation(.smooth(duration: 0.35), value: model.extras.map(\.engine))
    }

    private func tile(_ player: PlayerEngine, engine: Int?, name: String) -> some View {
        let heard = tiles.focus == engine, framed = tiles.several && place != .mini
        let shape = RoundedRectangle(cornerRadius: framed ? 12 : 0, style: .continuous)
        return ZStack {
            VideoSurface(view: player.view).allowsHitTesting(false)
            if tiles.several, let status = status(player) {
                Text(status).font(.goat(size: 13)).foregroundStyle(OnPicture.dim)
                    .padding(.horizontal, 12).padding(.vertical, 6).background(Color.black.opacity(0.6), in: Capsule())
            }
            if framed, heard { shape.strokeBorder(Theme.accent(model.prefs.accent), lineWidth: 3).allowsHitTesting(false) }
        }
        .clipShape(shape)
        // Em cima: em baixo estão os botões.
        .overlay(alignment: .topLeading) {
            if framed, hud.shown {
                HStack(spacing: 6) {
                    if heard { Image(systemName: "speaker.wave.2.fill").font(.system(size: 11, weight: .semibold)) }
                    Text(name).font(.goat(size: 13, weight: .semibold)).lineLimit(1)
                }
                .padding(.horizontal, 10).padding(.vertical, 6)
                .background(Color.black.opacity(0.6), in: Capsule())
                .padding(10)
                .allowsHitTesting(false)
            }
        }
        .overlay(alignment: .topTrailing) {
            if framed, hud.shown, tiles.canClose(engine) {
                Button { tiles.close(engine) } label: {
                    Image(systemName: "xmark").font(.system(size: 12, weight: .bold)).frame(width: 30, height: 30)
                        .background(Color.black.opacity(0.6), in: Circle()).padding(8).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(model.strings.r("close_this_channel"))
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { clicked(engine) }
    }

    /// Enquanto um canal não dá: a sintonizar, ou sem sinal (a voltar a tentar).
    private func status(_ p: PlayerEngine) -> String? {
        switch p.state {
        case .playing: p.reconnects > 0 ? model.strings.r("no_signal") : nil
        case .failed: model.strings.r("no_signal")
        default: model.strings.r(p.reconnects > 0 ? "no_signal" : "tuning")
        }
    }

    // MARK: Os avisos

    /// A abrir: que está a carregar, e o quê.
    @ViewBuilder private var waiting: some View {
        let player = model.player
        if player.state == .playing, !player.hasPicture, !model.isRadio {
            ProgressView()
        } else if player.state != .playing, player.state != .failed, player.reconnects == 0, model.failoverConnecting == nil, let current = model.current {
            VStack(spacing: 14) {
                ProgressView()
                Text(model.strings.loading(current.name)).font(.goat(size: 15)).foregroundStyle(OnPicture.dim)
            }
        }
    }

    @ViewBuilder private var warnings: some View {
        let player = model.player, s = model.strings
        // Não abriu: o erro explicado logo à primeira falha, com a tentativa seguinte por baixo.
        if let error = model.playbackError, player.state == .failed {
            StageError(info: error, status: model.playbackStatus) { explaining = true }
        }
        Group {
            if let failover = model.failoverConnecting {
                StagePill(title: s.r("backup_connecting"), detail: failover, nextTryAt: nil, wait: 0)
            } else if player.reconnects > 0, let current = model.current {
                StagePill(title: s.r("reconnecting"), detail: s.r("reconnect_attempt", current.name, "\(player.reconnects)"), nextTryAt: player.nextTryAt, wait: player.retryDelay)
            }
        }
        .padding(.top, full ? 40 : 18)
        .frame(maxHeight: .infinity, alignment: .top)
        .allowsHitTesting(false)
    }
}

/// Na borda de baixo da imagem, com os botões escondidos: quanto passou do programa.
private struct StageLine: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        TimelineView(.periodic(from: .now, by: 5)) { _ in
            let clock = PlayerClock(model)
            if let duration = clock.duration {
                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        OnPicture.text.opacity(0.24)
                        Rectangle().fill(Theme.accent(model.prefs.accent)).frame(width: geo.size.width * min(1, max(0, Double(clock.position) / Double(duration))))
                    }
                }
                .frame(height: 4)
            }
        }
        .frame(maxHeight: .infinity, alignment: .bottom)
        .environment(\.layoutDirection, .leftToRight)
        .allowsHitTesting(false)
    }
}

/// A gravar: o ponto vermelho e o que se grava, no canto da imagem.
private struct StageRecording: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if let recording = model.recordings.active.first {
            HStack(spacing: 7) {
                Circle().fill(Color.red).frame(width: 8, height: 8)
                Text(model.strings.r("rec_badge")).font(.goat(size: 12.5, weight: .bold))
                Text(recording.title).font(.goat(size: 12.5)).foregroundStyle(OnPicture.dim).lineLimit(1)
            }
            .padding(.horizontal, 11).padding(.vertical, 6)
            .background(Color.black.opacity(0.55), in: Capsule())
            .frame(maxWidth: 280, alignment: .leading)
            .padding(16)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .allowsHitTesting(false)
        }
    }
}

/// Em cima, ao meio: caiu e está a voltar a ligar (o anel conta o tempo até à próxima tentativa), ou a abrir um canal de reserva.
private struct StagePill: View {
    let title: String
    let detail: String
    let nextTryAt: Date?
    let wait: TimeInterval

    var body: some View {
        HStack(spacing: 12) {
            CountdownRing(nextTryAt: nextTryAt, waitSeconds: wait, lineWidth: 2.5, fontSize: 13).frame(width: 34, height: 34)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.goat(size: 14.5, weight: .semibold))
                Text(detail).font(.goat(size: 12.5)).monospacedDigit().foregroundStyle(OnPicture.dim)
            }
            .lineLimit(1)
        }
        .padding(.leading, 9).padding(.trailing, 20).padding(.vertical, 8)
        .frame(maxWidth: 420)
        .fixedSize(horizontal: true, vertical: false)
        .pictureGlass(25)
    }
}

/// O canal não abriu: o que se passou e a causa, com "Tentar de novo" e "Como resolver".
private struct StageError: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    let status: String?
    let onExplain: () -> Void

    var body: some View {
        let s = model.strings
        VStack(spacing: 7) {
            Text(info.title).font(.goat(size: 18, weight: .bold)).lineLimit(2)
            if let cause = info.cause { Text(cause).font(.goat(size: 14)).foregroundStyle(OnPicture.dim).lineLimit(4) }
            if let status { Text(status).font(.goat(size: 13)).monospacedDigit().foregroundStyle(OnPicture.faint) }
            HStack(spacing: 8) {
                HudBarButton(symbol: "arrow.clockwise", title: s.r("retry"), size: .page, main: true) { model.retryPlayback() }
                if !info.fixes.isEmpty { HudBarButton(symbol: "questionmark.circle", title: s.r("how_to_fix"), size: .page, action: onExplain) }
            }
            .padding(.top, 8)
        }
        .multilineTextAlignment(.center)
        .padding(20)
        .frame(maxWidth: 460)
        .background(Color.black.opacity(0.74), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .padding(16)
    }
}

/// O volume a mudar com a roda do rato ou o teclado, quando os botões estão escondidos.
private struct VolumeNotice: View {
    let hidden: Bool
    @State private var visible = false

    var body: some View {
        let volume = MacVolume.shared
        HStack(spacing: 9) {
            Image(systemName: volume.symbol).font(.system(size: 15, weight: .semibold))
            Text(verbatim: "\(Int((volume.shown * 100).rounded())) %").font(.goat(size: 16, weight: .bold)).monospacedDigit()
        }
        .padding(.horizontal, 16).padding(.vertical, 8)
        .pictureGlass(12)
        .opacity(visible && !hidden ? 1 : 0)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .task(id: volume.changes) {
            guard volume.changes > 0 else { return }
            visible = true
            try? await Task.sleep(for: .seconds(1.1))
            if !Task.isCancelled { withAnimation(.easeOut(duration: 0.2)) { visible = false } }
        }
    }
}

/// A roda do rato (ou dois dedos) em cima do vídeo muda o volume.
private struct WheelVolume: NSViewRepresentable {
    func makeNSView(context: Context) -> Catcher { Catcher() }
    func updateNSView(_ nsView: Catcher, context: Context) {}

    final class Catcher: NSView {
        private var monitor: Any?
        private var travelled: CGFloat = 0

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if let monitor { NSEvent.removeMonitor(monitor) }
            monitor = nil
            guard window != nil else { return }
            monitor = NSEvent.addLocalMonitorForEvents(matching: .scrollWheel) { [weak self] event in
                MainActor.assumeIsolated { self?.turned(event) ?? false } ? nil : event
            }
        }

        /// (Só com o rato no vídeo, e não por cima de uma fila que desliza: essa fica com ela.)
        private func turned(_ event: NSEvent) -> Bool {
            guard let window, event.window === window, bounds.contains(convert(event.locationInWindow, from: nil)),
                  abs(event.scrollingDeltaY) > abs(event.scrollingDeltaX), !overScroller(window, event.locationInWindow) else { return false }
            // Uma roda anda aos saltos; dois dedos, ponto a ponto.
            let step: CGFloat = event.hasPreciseScrollingDeltas ? 14 : 1
            travelled += event.scrollingDeltaY * (event.isDirectionInvertedFromDevice ? -1 : 1)
            while abs(travelled) >= step {
                MacVolume.shared.step(up: travelled > 0)
                travelled -= travelled > 0 ? step : -step
            }
            return true
        }

        private func overScroller(_ window: NSWindow, _ point: NSPoint) -> Bool {
            var view = window.contentView?.hitTest(window.contentView?.superview?.convert(point, from: nil) ?? point)
            while let v = view {
                if v is NSScrollView { return true }
                view = v.superview
            }
            return false
        }
    }
}
