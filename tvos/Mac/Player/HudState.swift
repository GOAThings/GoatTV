import AppKit
import GoatCore
import SwiftUI

/// Há um menu do sistema aberto (um dos nossos botões, o botão direito do rato): o que ele mostra não se pode fechar por baixo dele.
@MainActor
final class MacMenus {
    static let shared = MacMenus()
    private(set) var open = false

    private init() {
        for (name, on) in [(NSMenu.didBeginTrackingNotification, true), (NSMenu.didEndTrackingNotification, false)] {
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { _ in
                MainActor.assumeIsolated { MacMenus.shared.open = on }
            }
        }
    }
}

/// O que está à vista por cima do vídeo. Os botões aparecem ao mexer o rato (ou com o teclado) e saem ao fim de uns segundos, menos
/// com o rato em cima deles, um menu ou um balão aberto, ou a arrastar a barra.
@MainActor @Observable
final class HudState {
    private(set) var shown = true
    /// A fila dos canais, por baixo dos botões.
    var channels = false
    /// A escolher o grupo dela.
    var picking = false
    /// As setas e o Enter, com ela aberta: quem a desenha diz se usou a tecla.
    @ObservationIgnored var strip: ((PlayerKey) -> Bool)?
    /// O balão aberto: o áudio ou as legendas.
    var open: PlayerOption?
    /// Onde se está a arrastar a barra do programa (0 a 1).
    var scrub: Double?
    let jumps = PlayerJumps()

    /// O rato está em cima dos botões.
    @ObservationIgnored var over = false
    @ObservationIgnored private var hide: Task<Void, Never>?
    @ObservationIgnored private var touchedAt = Date.distantPast

    /// Mexeu-se em alguma coisa: os botões mostram-se, e o tempo deles recomeça.
    func touch() {
        if !shown { shown = true }
        // (O rato a andar avisa a cada ponto: chega recomeçar de vez em quando.)
        guard Date().timeIntervalSince(touchedAt) > 0.25 || hide == nil else { return }
        touchedAt = Date()
        hide?.cancel()
        hide = Task { [weak self] in
            while !Task.isCancelled {
                // (Com a fila dos canais aberta ficam mais tempo: anda-se nela com os olhos.)
                try? await Task.sleep(for: .seconds(self?.channels == true ? 8 : 3))
                guard let self, !Task.isCancelled else { return }
                if self.over || MacMenus.shared.open || self.open != nil || self.picking || self.scrub != nil { continue }
                self.close()
                return
            }
        }
    }

    func close() {
        hide?.cancel()
        hide = nil
        // (O rato pode estar em cima dos botões que saem: ninguém avisa que saiu.)
        over = false
        (shown, channels) = (false, false)
        if MacWindow.shared.full { NSCursor.setHiddenUntilMouseMoves(true) }
    }

    /// Um clique na imagem.
    func toggle() { if shown { close() } else { touch() } }
}

/// O que os botões do leitor abrem fora dele.
struct PlayerActions {
    let guide: () -> Void
    let search: () -> Void
    let recordings: () -> Void
    let option: (PlayerOption) -> Void
    /// Juntar um canal, ou mudar o do lugar que se diz.
    let pick: (Int?) -> Void
    let guideChannel: (Channel) -> Void
    let smallWindow: () -> Void
    let fullScreen: () -> Void
}

/// Os vários canais no ecrã: qual se ouve, e o que se faz ao conjunto.
@MainActor
struct Tiles {
    let model: AppModel
    /// O canal extra que se ouve (o leitor dele); nil = o principal.
    @Binding var focus: Int?

    var several: Bool { !model.extras.isEmpty }
    /// O lugar do extra que se ouve.
    var slot: Int? { focus.flatMap { e in model.extras.firstIndex { $0.engine == e } } }
    var player: PlayerEngine { focus.map { model.extraPlayers[$0] } ?? model.player }
    /// O extra que pode passar a principal: o primeiro da lista aberta.
    private var heir: Int? { model.extras.firstIndex { $0.content.playlist.id == model.content?.playlist.id } }

    /// O principal só se fecha se outro da mesma lista puder ficar no lugar dele.
    func canClose(_ engine: Int?) -> Bool { engine != nil || heir != nil }

    func close(_ engine: Int?) {
        if let engine {
            if let slot = model.extras.firstIndex(where: { $0.engine == engine }) { model.closeExtra(slot) }
        } else if let heir {
            let channel = model.extras[heir].channel
            model.closeExtra(heir)
            model.play(channel, from: model.groupFor(channel))
        }
    }

    /// O som passa para o canal a seguir.
    func swap() {
        let order: [Int?] = [nil] + model.extras.map(\.engine)
        focus = order[((order.firstIndex(of: focus) ?? 0) + 1) % order.count]
    }

    func zap(_ delta: Int) {
        if let slot { model.zapExtra(slot, delta) } else { model.zap(delta) }
    }

    /// Ouve-se um só.
    func applyAudio() {
        if focus != nil, slot == nil { focus = nil }
        model.player.setMuted(several && focus != nil)
        for (i, p) in model.extraPlayers.enumerated() { p.setMuted(i != focus) }
    }
}
