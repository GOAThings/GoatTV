import GoatCore
import SwiftUI

/// O vídeo com o que está por cima dele, no iPad e no Mac: um canal ou vários, o HUD, os avisos e o erro. (No iPhone é o VideoPane.)
/// Mexer o rato mostra os botões, um toque mostra-os ou esconde-os.
struct Stage: View {
    /// Na página do canal, a encher o ecrã, ou no mini-leitor (sem botões aqui: ver MiniControls).
    enum Place { case page, full, mini }

    @Environment(AppModel.self) private var model
    let place: Place
    let hud: HudModel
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
                if !tiles.several { StageWaiting() }
                if hud.shown { StageHud(full: full, hud: hud, tiles: tiles, actions: actions).transition(.opacity) }
                if place == .page, !hud.shown, !tiles.several { StageLine().transition(.opacity) }
                if !tiles.several {
                    StageRecording()
                    warnings
                }
                StageExtras(hud: hud, full: full)
            }
        }
        .animation(.easeOut(duration: 0.18), value: hud.shown)
        .foregroundStyle(OnPicture.text)
        .environment(\.onPicture, true)
        .environment(\.corners, .player)
        .contentShape(Rectangle())
        .onTapGesture { clicked(tiles.focus) }
        .onContinuousHover { phase in
            if case .active = phase, place != .mini { hud.touch() }
        }
        // Com o dedo, deslizar para cima ou para baixo muda de canal.
        .gesture(DragGesture(minimumDistance: 40).onEnded { drag in
            guard abs(drag.translation.height) > abs(drag.translation.width) else { return }
            tiles.zap(drag.translation.height < 0 ? 1 : -1)
        }, including: Desktop.on || place == .mini ? .subviews : .all)
        // Ao mudar de sítio, ou de canal, os botões mostram-se um bocadinho.
        .onChange(of: place) {
            (hud.open, hud.channels) = (nil, false)
            hud.touch()
        }
        .onChange(of: model.current?.key) { hud.touch(); tiles.applyAudio() }
        .onChange(of: tiles.focus) { tiles.applyAudio() }
        .onChange(of: model.extras.map(\.channel.key)) { tiles.applyAudio() }
        .onAppear { hud.touch() }
        .sheet(isPresented: $explaining) {
            if let error = model.playbackError { PlaybackErrorSheet(info: error) { explaining = false } }
        }
    }

    /// Um toque num canal em silêncio passa-lhe o som; no que se ouve, mostra ou esconde os botões. Com o rato, o segundo de dois cliques
    /// seguidos enche o ecrã.
    private func clicked(_ engine: Int?) {
        if Pointer.secondClick { return actions.fullScreen() }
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
        let shape = RoundedRectangle(cornerRadius: framed ? Corners.player.tile : 0, style: .continuous)
        return ZStack {
            VideoSurface(view: player.view).allowsHitTesting(false)
            if tiles.several, let status = tiles.status(player) {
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

    // MARK: Os avisos

    @ViewBuilder private var warnings: some View {
        let player = model.player, s = model.strings
        // Não abriu: o erro explicado logo à primeira falha, com a tentativa seguinte por baixo.
        if let error = model.playbackError, player.state == .failed {
            StageError(info: error, status: model.playbackStatus) { explaining = true }
                // (Por cima dos botões.)
                .padding(.bottom, hud.shown ? (full ? (hud.channels ? 340 : 190) : 62) : 0)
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

/// A abrir: que está a carregar, e o quê; ou à espera da imagem.
struct StageWaiting: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let player = model.player
        if player.state == .playing, !player.hasPicture, !model.isRadio {
            ProgressView().tint(OnPicture.text)
        } else if player.state != .playing, player.state != .failed, player.reconnects == 0, model.failoverConnecting == nil, let current = model.current {
            VStack(spacing: 14) {
                ProgressView().tint(OnPicture.text)
                Text(model.strings.loading(current.name)).font(.goat(size: 15)).foregroundStyle(OnPicture.dim).lineLimit(1).padding(.horizontal, 16)
            }
            .allowsHitTesting(false)
        }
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
        .pictureGlass(Corners.capsule)
    }
}

/// O canal não abriu: o que se passou e a causa, com "Tentar de novo" e "Como resolver". Numa imagem pequena, só o que se passou.
private struct StageError: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    let status: String?
    let onExplain: () -> Void

    var body: some View {
        ViewThatFits(in: .vertical) {
            card(whole: true)
            card(whole: false)
        }
        .padding(12)
    }

    private func card(whole: Bool) -> some View {
        let s = model.strings
        return VStack(spacing: 7) {
            Text(info.title).font(.goat(size: 18, weight: .bold)).lineLimit(whole ? 2 : 1)
            if whole {
                if let cause = info.cause { Text(cause).font(.goat(size: 14)).foregroundStyle(OnPicture.dim).lineLimit(4) }
                if let status { Text(status).font(.goat(size: 13)).monospacedDigit().foregroundStyle(OnPicture.faint) }
            }
            HStack(spacing: 8) {
                HudBarButton(symbol: "arrow.clockwise", title: s.r("retry"), size: .page, main: true) { model.retryPlayback() }
                if !info.fixes.isEmpty { HudBarButton(symbol: "questionmark.circle", title: s.r("how_to_fix"), size: .page, action: onExplain) }
            }
            .padding(.top, whole ? 8 : 2)
        }
        .multilineTextAlignment(.center)
        .padding(whole ? 20 : 14)
        .frame(maxWidth: 460)
        .background(Color.black.opacity(0.74), in: RoundedRectangle(cornerRadius: Corners.player.card, style: .continuous))
    }
}
