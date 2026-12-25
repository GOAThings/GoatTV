import GoatCore
import SwiftUI

/// O vídeo com o que está por cima dele, no iPad e no Mac: um canal ou vários, o HUD, os avisos e o erro. (No iPhone é o VideoPane.)
/// Mexer o rato mostra os botões, um toque mostra-os ou esconde-os.
struct Stage: View {
    /// Na página do canal, a encher o ecrã, ou no mini-leitor (sem botões aqui: ver MiniControls).
    enum Place { case page, full, mini }

    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    @Environment(\.layoutDirection) private var direction
    let place: Place
    let hud: HudModel
    let tiles: Tiles
    let actions: PlayerActions
    let pull: PadPull
    /// O dedo largou a imagem: o que quis com ela.
    let onDrop: (_ translation: CGSize, _ speed: CGSize) -> Void
    /// Com o rato ou o trackpad de um iPad não se puxa: tudo como num Mac, e para cima e para baixo muda de canal.
    @State private var pointer = false
    @GestureState private var touching = false
    /// Com vários canais: o que se ouve na imagem grande e os outros por baixo (senão, todos iguais).
    @AppStorage("pad_multi_big") private var big = false

    private var full: Bool { place == .full }

    var body: some View {
        ZStack {
            Color.black
            GeometryReader { geo in
                pictures.makesRoom(for: hud.room, RoomFit(stage: geo.size, picture: tiles.several || model.channelAspect != Prefs.Aspect.fit ? .zero : model.player.pictureSize, rtl: direction == .rightToLeft))
            }
            // Uma rádio (só som): o logótipo, o nome e o programa no lugar da imagem preta.
            if model.isRadio, !tiles.several, model.player.state != .failed, let channel = model.channelShown {
                RadioView(channel: channel, logo: model.logo(for: channel), programme: model.currentProgramme, label: model.strings.r("radio_label"),
                          playing: model.player.state == .playing && !model.player.paused, accent: model.prefs.accent, compact: !full)
            }
            // Um canal que não abre: a imagem do programa, desfocada e escura, no lugar da dele. (O que se pode fazer di-lo a ilha.)
            if !tiles.several { BehindFailure { await ChannelPicture.find($0, $1, model) } }
            if place != .mini {
                ZStack {
                    if hud.shown { StageHud(full: full, hud: hud, tiles: tiles, actions: actions).modifier(RoomAside(room: hud.room)).transition(.opacity) }
                    if place == .page, !hud.shown, !tiles.several { StageLine().transition(.opacity) }
                    StageExtras(hud: hud, full: full)
                }
                .modifier(PadPulledButtons(pull: pull))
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
            let on = if case .active = phase { true } else { false }
            if on, place != .mini { hud.touch() }
            if pointer != on { pointer = on }
        }
        // Com o dedo, para baixo puxa a imagem (ver PadPull), e para um lado muda de canal. (Nas medidas do ecrã: as da imagem vão com ela.)
        .gesture(DragGesture(minimumDistance: PlayerPull.slop, coordinateSpace: .global)
            .updating($touching) { _, touching, _ in touching = true }
            .onChanged { drag in
                guard !pointer else { return }
                _ = pull.moved(drag, full: full) { free(drag.startLocation) }
            }
            .onEnded { drag in
                if pointer {
                    guard abs(drag.translation.height) > max(40, abs(drag.translation.width)) else { return }
                    tiles.zap(drag.translation.height < 0 ? 1 : -1)
                } else {
                    onDrop(drag.translation, drag.velocity)
                }
            }, including: Desktop.on || place == .mini ? .subviews : .all)
        // O sistema ficou com o dedo (um aviso, um gesto dele): é como tê-la largado ali.
        .onChange(of: touching) { _, on in if !on, pull.gripped { onDrop(.zero, .zero) } }
        .onChange(of: hud.shown) { _, shown in if shown { model.island.stir() } }
        // Com um menu que cresce de um botão da barra por cima do ecrã todo, ela não se esconde.
        .onChange(of: rows.menu.open) { _, open in
            hud.over = open
            if !open, hud.shown { hud.touch() }
        }
        // Uma legenda a fingir, enquanto se escolhe o aspeto delas.
        .modifier(RoomSubtitles(room: hud.room, player: tiles.player, sample: model.strings.r("subtitles")))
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
    }

    /// Um toque num canal em silêncio passa-lhe o som; no que se ouve, mostra ou esconde os botões. Com o rato, o segundo de dois cliques
    /// seguidos enche o ecrã.
    private func clicked(_ engine: Int?) {
        guard !pull.justLeft else { return }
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

    /// O dedo que pousou aqui pode levar a imagem: não há nada aberto por cima dela, nem é da barra do programa ou da fila dos canais.
    private func free(_ at: CGPoint) -> Bool {
        !hud.busy && !rows.menu.open && !model.island.modal && hud.scrub == nil && !(hud.shown && hud.channels && hud.row.contains(at))
    }

    // MARK: As imagens

    private var pictures: some View {
        TileGrid(big: big ? (tiles.slot.map { $0 + 1 } ?? 0) : nil, gap: place == .mini ? 2 : 6) {
            tile(model.player, engine: nil, name: model.channelShown?.name ?? "")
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
