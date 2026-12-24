import GoatCore
import SwiftUI

/// O vídeo com o que está por cima dele, no iPad e no Mac: um canal ou vários, o HUD, os avisos e o erro. (No iPhone é o VideoPane.)
/// Mexer o rato mostra os botões, um toque mostra-os ou esconde-os.
struct Stage: View {
    /// Na página do canal, a encher o ecrã, ou no mini-leitor (sem botões aqui: ver MiniControls).
    enum Place { case page, full, mini }

    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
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
            GeometryReader { geo in
                pictures.makesRoom(for: hud.room, RoomFit(stage: geo.size, picture: tiles.several || model.channelAspect != Prefs.Aspect.fit ? .zero : model.player.pictureSize, rtl: direction == .rightToLeft))
            }
            // Uma rádio (só som): o logótipo, o nome e o programa no lugar da imagem preta.
            if model.isRadio, !tiles.several, model.player.state != .failed, let channel = model.current {
                RadioView(channel: channel, logo: model.logo(for: channel), programme: model.currentProgramme, label: model.strings.r("radio_label"),
                          playing: model.player.state == .playing && !model.player.paused, accent: model.prefs.accent, compact: !full)
            }
            if place != .mini {
                if hud.shown { StageHud(full: full, hud: hud, tiles: tiles, actions: actions).modifier(RoomAside(room: hud.room)).transition(.opacity) }
                if place == .page, !hud.shown, !tiles.several { StageLine().transition(.opacity) }
                if !tiles.several { failure }
                StageExtras(hud: hud, full: full)
                RoomMenuLayer(menu: hud.room, rtl: direction == .rightToLeft)
            }
        }
        .animation(.easeOut(duration: 0.18), value: hud.shown)
        .foregroundStyle(OnPicture.text)
        .environment(\.onPicture, true)
        .environment(\.touchCorners, .player)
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
        .onChange(of: hud.shown) { _, shown in if shown { model.island.stir() } }
        // Uma legenda a fingir, enquanto se escolhe o aspeto delas.
        .onChange(of: hud.room.sampling) { _, on in tiles.player.subtitleSample = on ? model.strings.r("subtitles") : nil }
        // Ao mudar de sítio, ou de canal, os botões mostram-se um bocadinho.
        .onChange(of: place) {
            hud.closePops()
            hud.channels = false
            hud.touch()
        }
        .onChange(of: model.current?.key) {
            hud.closePops()
            hud.touch()
            tiles.applyAudio()
        }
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
        // (Fora do que está aberto por cima do vídeo: fecha-o.)
        if hud.busy { return hud.closePops() }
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
        let shape = RoundedRectangle(cornerRadius: framed ? TouchCorners.player.tile : 0, style: .continuous)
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

    // MARK: O erro

    /// Não abriu: o erro explicado logo à primeira falha, com a tentativa seguinte por baixo. (O resto diz-se na ilha dos avisos.)
    @ViewBuilder private var failure: some View {
        if let error = model.playbackError, model.player.state == .failed {
            StageError(info: error, status: model.playbackStatus) { explaining = true }
                // (Por cima dos botões.)
                .padding(.bottom, hud.shown ? (full ? (hud.channels ? 340 : 190) : 62) : 0)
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
        .background(Color.black.opacity(0.74), in: RoundedRectangle(cornerRadius: TouchCorners.player.card, style: .continuous))
    }
}
