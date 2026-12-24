import GoatCore
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// O vídeo do iPhone (e de uma janela estreita do iPad): ao alto por cima da lista, ou no ecrã todo ([full]), com os botões por cima (ver
/// PhoneHud). Um toque mostra-os ou esconde-os, dois seguidos num dos lados saltam 30 segundos, e deslizar para cima ou para baixo muda
/// de canal. (Nos ecrãs largos é outro: ver Stage.)
struct VideoPane: View {
    @Environment(AppModel.self) private var model
    @Environment(\.windowButtons) private var windowButtons
    let full: Bool
    let tiles: Tiles
    let actions: PhoneActions
    @State private var hud = HudModel()
    @State private var explaining = false
    @State private var lastTap = Date.distantPast
    @State private var width: CGFloat = 1
    /// iPad, com vários canais: o que se ouve fica na imagem grande e os outros por baixo (senão, todos iguais).
    @AppStorage("pad_multi_big") private var big = false

    private static let space = "pane"

    /// Num iPad cabem até quatro canais, cada um com o nome e o X dele; no iPhone são dois.
    private var pad: Bool { !Looks.phone }
    private var framed: Bool { pad && tiles.several }

    private var layers: some View {
        // (Em ecrã inteiro a imagem vai até às pontas do ecrã, e os botões ficam dentro da zona segura.)
        let edges: Edge.Set = full ? .all : []
        return ZStack {
            Color.black.ignoresSafeArea(edges: edges)
            pictures.ignoresSafeArea(edges: edges)
            // Uma rádio (só som): o logótipo, o nome e o programa no lugar da imagem preta.
            if model.isRadio, !tiles.several, model.player.state != .failed, let channel = model.current {
                RadioView(channel: channel, logo: model.logo(for: channel), programme: model.currentProgramme, label: model.strings.r("radio_label"),
                          playing: model.player.state == .playing && !model.player.paused, accent: model.prefs.accent, compact: !full)
                    .ignoresSafeArea(edges: edges)
                    .allowsHitTesting(false)
            }
            // Com vários canais, cada imagem diz o que se passa com ela.
            if !tiles.several { StageWaiting() }
            if hud.shown { PhoneHud(full: full, hud: hud, tiles: tiles, actions: actions).transition(.opacity) }
            PhoneRecBadge()
                .padding(.leading, max(hud.shown ? 44 : 0, windowButtons.width))
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            if !tiles.several { warnings }
        }
        .animation(.easeOut(duration: 0.18), value: hud.shown)
        .foregroundStyle(OnPicture.text)
        // (Por cima do vídeo é sempre escuro, também com as cores claras do iPad.)
        .environment(\.onPicture, true)
        .environment(\.corners, .player)
        .environment(\.colorScheme, .dark)
    }

    var body: some View {
        layers
        // (Só os grupos da fila dos canais: o resto abre-se em folhas.)
        .hudCards(hud, tiles, actions.player)
        .coordinateSpace(.named(Self.space))
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = max(1, $0) }
        .contentShape(Rectangle())
        .onTapGesture(coordinateSpace: .named(Self.space)) { tapped($0) }
        .gesture(DragGesture(minimumDistance: 40).onEnded { drag in
            guard hud.open == nil, abs(drag.translation.height) > abs(drag.translation.width) else { return }
            tiles.zap(drag.translation.height < 0 ? 1 : -1)
        })
        .background { if pad { PlayerKeys(on: true) { pressed($0) } } }
        // Ao rodar, a fila dos canais fecha-se (ao alto a lista está por baixo do vídeo) e os botões mostram-se um bocadinho.
        .onChange(of: full) {
            hud.channels = false
            hud.touch()
        }
        .onChange(of: model.current?.key) {
            tiles.applyAudio()
            if full { hud.touch() }
        }
        .onChange(of: tiles.focus) { tiles.applyAudio() }
        .onChange(of: model.extras.map(\.channel.key)) { tiles.applyAudio() }
        .onAppear { hud.touch() }
        .sheet(isPresented: $explaining) {
            if let error = model.playbackError { PlaybackErrorSheet(info: error) { explaining = false } }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIDevice.orientationDidChangeNotification)) { _ in PhoneOrientation.deviceMoved() }
    }

    /// O segundo de dois toques seguidos num dos lados salta 30 segundos (à esquerda para trás), se houver para onde; os outros mostram ou
    /// escondem os botões.
    private func tapped(_ at: CGPoint) {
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
            tile(model.player, engine: nil, name: model.current?.name ?? "")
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
        let shape = RoundedRectangle(cornerRadius: framed ? Corners.player.tile : 0, style: .continuous)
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

    // MARK: Os avisos

    @ViewBuilder private var warnings: some View {
        let s = model.strings
        // Não abriu: o erro explicado logo à primeira falha (como na TV), com a tentativa seguinte por baixo.
        if let error = model.playbackError, model.player.state == .failed, !hud.channels {
            PlaybackErrorCard(info: error, status: model.playbackStatus) { explaining = true }
                // (Entre os botões de cima e a barra, que ao alto não está cá: ver PhoneHud. Com a fila dos canais aberta não cabe.)
                .padding(.top, hud.shown ? 40 : 0).padding(.bottom, hud.shown && full ? 124 : 0)
        }
        // A abrir um failover (o canal não abriu), a dizer qual; ou caiu e está a voltar a ligar. Ao alto a pílula, deitado a cápsula da TV.
        if let current = model.current {
            Group {
                if let failover = model.failoverConnecting {
                    if full {
                        TuningPill(channel: current.name, reconnecting: false, attempt: 0, nextTryAt: nil, waitSeconds: 0, scale: 0.55, failover: failover)
                    } else {
                        ReconnectIsland(channel: model.failoverConnectingParts?.name ?? failover, nextTryAt: nil, waitSeconds: 0, label: s.r("backup_connecting"),
                                        badge: model.failoverConnectingParts?.position)
                    }
                }
                if model.player.reconnects > 0 {
                    if full {
                        TuningPill(channel: current.name, reconnecting: true, attempt: model.player.reconnects, nextTryAt: model.player.nextTryAt,
                                   waitSeconds: model.player.retryDelay, scale: 0.55)
                    } else {
                        ReconnectIsland(channel: current.name, nextTryAt: model.player.nextTryAt, waitSeconds: model.player.retryDelay)
                    }
                }
            }
            // (Ao alto, por baixo dos botões de cima.)
            .padding(.top, full ? 12 : (hud.shown ? 48 : 8))
            .frame(maxHeight: .infinity, alignment: .top)
            .allowsHitTesting(false)
        }
    }
}

/// O canal não abriu: o que se passou e a causa por cima do vídeo, com "Tentar de novo" e "Como resolver".
private struct PlaybackErrorCard: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    let status: String?
    let onExplain: () -> Void

    var body: some View {
        let s = model.strings
        VStack(spacing: 6) {
            Text(info.title).font(.subheadline.weight(.semibold)).multilineTextAlignment(.center).lineLimit(2)
            if let cause = info.cause {
                Text(cause).font(.goat(.caption1)).foregroundStyle(OnPicture.phoneDim).multilineTextAlignment(.center).lineLimit(3)
            }
            if let status { Text(status).font(.goat(.caption1)).foregroundStyle(OnPicture.phoneFaint) }
            HStack(spacing: 10) {
                Button(s.r("retry")) { model.retryPlayback() }
                    .font(.footnote.weight(.semibold)).foregroundStyle(.white)
                    .padding(.horizontal, 14).padding(.vertical, 7)
                    .background(Theme.accent(model.prefs.accent), in: Capsule())
                if !info.fixes.isEmpty {
                    Button(s.r("how_to_fix"), action: onExplain)
                        .font(.footnote.weight(.semibold)).foregroundStyle(.white)
                        .padding(.horizontal, 14).padding(.vertical, 7)
                        .background(Color.white.opacity(0.14), in: Capsule())
                }
            }
            .buttonStyle(.plain)
            .padding(.top, 4)
        }
        .padding(14)
        .frame(maxWidth: 420)
        .background(Color.black.opacity(0.72), in: RoundedRectangle(cornerRadius: Corners.player.card, style: .continuous))
        .padding(.horizontal, 16)
    }
}
