import GoatCore
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// O vídeo do iPhone (e de uma janela estreita do iPad): ao alto por cima da lista, ou no ecrã todo ([full]), com os botões por cima (ver
/// PhoneHud). Um toque mostra-os ou esconde-os, dois seguidos num dos lados saltam 30 segundos, e deslizar para um lado muda de canal. Puxada para baixo, a
/// imagem fica pequena (ver PhonePull) ou, em ecrã inteiro, sai dele. (Nos ecrãs largos é outro: ver Stage.)
struct VideoPane: View {
    @Environment(AppModel.self) private var model
    @Environment(ChannelTrouble.self) private var trouble
    @Environment(RowMenu.self) private var rows
    @Environment(\.layoutDirection) private var direction
    let full: Bool
    let tiles: Tiles
    let actions: PhoneActions
    let pull: PhonePull
    /// (De fora: ao alto, as escolhas das legendas ficam por baixo da imagem. Ver RoomMenuBelow.)
    let hud: HudModel
    @State private var lastTap = Date.distantPast
    @State private var width: CGFloat = 1
    /// iPad, com vários canais: o que se ouve fica na imagem grande e os outros por baixo (senão, todos iguais).
    @AppStorage("pad_multi_big") private var big = false

    private static let space = "pane"
    @GestureState private var touching = false

    /// Num iPad cabem até quatro canais, cada um com o nome e o X dele; no iPhone são dois.
    private var pad: Bool { !Looks.phone }
    private var framed: Bool { pad && tiles.several }

    /// O que vai com a imagem quando ela fica pequena: tudo menos os botões.
    private var screen: some View {
        ZStack {
            Color.black
            // (As legendas e a imagem afastam-na, para se ver logo o que se escolhe.)
            GeometryReader { geo in
                pictures.makesRoom(for: hud.room, RoomFit(stage: geo.size, picture: tiles.several || model.channelAspect != Prefs.Aspect.fit ? .zero : model.player.pictureSize,
                                                          rtl: direction == .rightToLeft, upright: !full))
            }
            // Uma rádio (só som): o logótipo, o nome e o programa no lugar da imagem preta.
            if model.isRadio, !tiles.several, model.player.state != .failed, let channel = model.channelShown {
                RadioView(channel: channel, logo: model.logo(for: channel), programme: model.currentProgramme, label: model.strings.r("radio_label"),
                          playing: model.player.state == .playing && !model.player.paused, accent: model.prefs.accent, compact: !full)
                    .allowsHitTesting(false)
            }
            // Um canal que não abre: a imagem do programa, desfocada e escura, no lugar da dele. (Com vários, cada imagem diz o que se passa com ela.)
            if !tiles.several { BehindFailure { await ChannelPicture.find($0, $1, model) } }
            spoken
        }
    }

    /// Para quem ouve o ecrã: o que está a dar, e pô-lo pequeno.
    private var spoken: some View {
        Color.clear.accessibilityElement()
            .accessibilityLabel([model.channelShown?.name, model.currentProgramme].compactMap { $0 }.joined(separator: ", "))
            .accessibilityIdentifier("player:picture")
            .accessibilityAction(named: model.strings.r(full ? "leave_full_screen" : "minimize_player"), actions.back)
            .accessibilityAction(.escape, actions.back)
            .accessibilityHidden(pull.small)
    }

    private var layers: some View {
        // (Em ecrã inteiro a imagem vai até às pontas do ecrã, e os botões ficam dentro da zona segura.)
        let edges: Edge.Set = full ? .all : []
        return ZStack {
            screen.modifier(PulledCorners(pull: pull)).ignoresSafeArea(edges: edges)
            if hud.shown, !pull.small { PhoneHud(full: full, hud: hud, tiles: tiles, actions: actions).modifier(RoomAside(room: hud.room)).transition(.opacity) }
            if full { RoomMenuLayer(menu: hud.room, rtl: direction == .rightToLeft).ignoresSafeArea() }
        }
        .animation(.easeOut(duration: 0.18), value: hud.shown)
        .foregroundStyle(OnPicture.text)
        // (Por cima do vídeo é sempre escuro, também com as cores claras do iPad.)
        .environment(\.onPicture, true)
        .environment(\.touchCorners, .player)
        .environment(\.colorScheme, .dark)
    }

    var body: some View {
        layers
        .hudPops(hud, tiles, actions.player)
        .coordinateSpace(.named(Self.space))
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = max(1, $0) }
        .contentShape(Rectangle())
        .onTapGesture(coordinateSpace: .named(Self.space)) { tapped($0) }
        .gesture(finger)
        .onChange(of: touching) { _, on in if !on { pull.cancelled() } }
        .background { if pad { PlayerKeys(on: !pull.small || model.island.modal, pop: hud.busy || model.island.hasKeys, digits: model.island.modal) { pressed($0) } } }
        .onChange(of: hud.shown) { _, shown in if shown { model.island.stir() } }
        .modifier(RoomSubtitles(room: hud.room, player: tiles.player, sample: model.strings.r("subtitles")))
        // Com um menu aberto (o "Mais" cresce por cima do ecrã todo) os botões não se escondem.
        .onChange(of: rows.menu.open) { _, open in
            hud.over = open
            if !open, hud.shown { hud.touch() }
        }
        // Ao rodar, a fila dos canais fecha-se (ao alto a lista está por baixo do vídeo) e os botões mostram-se um bocadinho.
        .onChange(of: full) {
            rows.menu.shut()
            hud.room.shut()
            hud.bar.shut()
            hud.channels = false
            hud.touch()
        }
        .onChange(of: model.current?.key) {
            tiles.applyAudio()
            if full { hud.touch() }
        }
        .onChange(of: tiles.focus) { tiles.applyAudio() }
        .onChange(of: model.extras.map(\.channel.key)) { tiles.applyAudio() }
        .onAppear { if !pull.small { hud.touch() } }
        // Grande outra vez, os botões mostram-se um bocadinho. (Só quando ela já chegou: escrevê-los a meio do caminho parava-a.)
        .onChange(of: [pull.small, pull.moving]) { _, now in if now[0] { hud.close() } else if !now[1] { hud.touch() } }
        .onChange(of: hud.busy || rows.menu.open || hud.channels || pull.small, initial: true) { _, busy in
            trouble.set(busy: busy)
            model.island.set(free: !busy)
        }
        .onDisappear {
            trouble.set(busy: false)
            model.island.set(free: false)
        }
        .onReceive(NotificationCenter.default.publisher(for: UIDevice.orientationDidChangeNotification)) { _ in PhoneOrientation.deviceMoved() }
    }

    /// Para baixo puxa a imagem; para um lado muda de canal. (Nos coordenados do ecrã: os da imagem vão com ela.)
    private var finger: some Gesture {
        DragGesture(minimumDistance: PlayerPull.slop, coordinateSpace: .global)
            .updating($touching) { _, on, _ in on = true }
            .onChanged { drag in
                guard !hud.busy, !model.island.modal else { return }
                if pull.moved(drag, may: { down in down }), hud.shown { hud.close() }
            }
            .onEnded { drag in
                let small = pull.dropped(drag, width: width, rtl: direction == .rightToLeft) { to in if !hud.busy { tiles.zap(to) } }
                if small == true { actions.back() }
            }
    }

    /// O segundo de dois toques seguidos num dos lados salta 30 segundos (à esquerda para trás), se houver para onde; os outros mostram ou
    /// escondem os botões.
    private func tapped(_ at: CGPoint) {
        guard !pull.justLeft else { return }
        // (Na imagem afastada pelas legendas: trá-la de volta.)
        if hud.busy { return hud.closePops() }
        let again = Date().timeIntervalSince(lastTap) < 0.3, x = at.x / width, clock = PlayerClock(model)
        lastTap = Date()
        if again, x < 0.35 || x > 0.65, clock.canSeek, x < 0.5 || !clock.live {
            hud.jumps.jump(model, forward: x > 0.5)
            hud.touch()
        } else {
            hud.toggle()
        }
    }

    /// Com um teclado ligado ao iPad.
    private func pressed(_ key: PlayerKey) -> Bool {
        if model.island.press(key) { return true }
        if hud.busy {
            if let pop = PopKey(key) { hud.press(pop, rtl: model.strings.lang == "ar") }
            return true
        }
        switch key {
        case .pause: model.pauseOrResume()
        case .previousChannel: tiles.zap(-1)
        case .nextChannel: tiles.zap(1)
        case .fullScreen: actions.player.fullScreen()
        case .channels: if full { hud.channels.toggle() } else { actions.channels() }
        case .guide: actions.player.guide()
        case .record:
            guard model.catchup == nil, let channel = model.current else { return false }
            if model.recordingOf(channel) != nil { model.stopRecording(channel) } else { model.recordNow(channel) }
        case .leave:
            guard full else { return false }
            if hud.channels { hud.channels = false } else { actions.back() }
        default: return false
        }
        hud.touch()
        return true
    }

    // MARK: As imagens

    /// Com dois canais no iPhone: lado a lado deitado, um por cima do outro ao alto. No iPad, até quatro (TileGrid).
    private var layout: AnyLayout {
        if pad { return AnyLayout(TileGrid(big: big ? (tiles.slot.map { $0 + 1 } ?? 0) : nil)) }
        return full ? AnyLayout(HStackLayout(spacing: 2)) : AnyLayout(VStackLayout(spacing: 2))
    }

    private var pictures: some View {
        layout {
            tile(model.player, engine: nil, name: model.channelShown?.name ?? "")
            ForEach(model.extras, id: \.engine) { tile(model.player(of: $0), engine: $0.engine, name: $0.channel.name) }
        }
        // No iPad os vídeos não encostam às pontas (nem aos cantos redondos do ecrã), e mudam de sítio devagar.
        .padding(framed ? (full ? 12 : 8) : 0)
        .animation(pad ? .smooth(duration: 0.35) : nil, value: big)
        .animation(pad ? .smooth(duration: 0.35) : nil, value: tiles.focus)
        .animation(pad ? .smooth(duration: 0.35) : nil, value: model.extras.map(\.engine))
    }

    /// Um vídeo. Com vários canais, tocar num que está em silêncio passa-lhe o som. (O vídeo é uma vista UIKit: sem desligar os toques, fica
    /// com eles e os gestos nem sempre os recebem.)
    private func tile(_ player: PlayerEngine, engine: Int?, name: String) -> some View {
        let heard = tiles.focus == engine
        let shape = RoundedRectangle(cornerRadius: framed ? TouchCorners.player.tile : 0, style: .continuous)
        let status = tiles.several ? tiles.status(player) : nil
        return ZStack {
            VideoSurface(view: player.view).allowsHitTesting(false)
            if let status {
                Text(framed ? status : "\(name) · \(status)").font(.goat(size: 13)).foregroundStyle(OnPicture.dim).lineLimit(1)
                    .padding(.horizontal, 12).padding(.vertical, 6).background(Color.black.opacity(0.6), in: Capsule())
            }
            if tiles.several, heard { shape.strokeBorder(Theme.accent(model.prefs.accent), lineWidth: pad ? 3 : 2).allowsHitTesting(false) }
        }
        .clipShape(shape)
        .overlay(alignment: .topLeading) {
            if framed, hud.shown {
                HStack(spacing: 6) {
                    if heard { Image(systemName: "speaker.wave.2.fill").font(.system(size: 11, weight: .semibold)) }
                    Text(name).font(.goat(size: 13, weight: .semibold)).lineLimit(1)
                }
                .padding(.horizontal, 10).padding(.vertical, 6)
                .background(Color.black.opacity(0.6), in: Capsule())
                // (Por baixo dos botões de cima.)
                .padding(10).padding(.top, 40)
                .allowsHitTesting(false)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture(coordinateSpace: .named(Self.space)) { at in
            if tiles.several, !heard {
                tiles.focus = engine
                hud.touch()
            } else {
                tapped(at)
            }
        }
    }
}
