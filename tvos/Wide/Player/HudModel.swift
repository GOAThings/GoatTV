import GoatCore
import SwiftUI

/// O que está à vista por cima do vídeo. Os botões aparecem ao mexer o rato (ou com o teclado) e saem ao fim de uns segundos, menos
/// com o rato em cima deles, um menu ou um balão aberto, ou a arrastar a barra.
@MainActor @Observable
final class HudModel {
    /// Quanto tempo ficam à vista. (Com o dedo um pouco mais do que com o rato, que os mostra só de mexer.)
    private static let stay: Double = {
        #if DEBUG
        // ("-HudSeconds 60": as máquinas onde as imagens dos testes se tiram são lentas.)
        if let seconds = UserDefaults.standard.string(forKey: "HudSeconds").flatMap(Double.init) { return seconds }
        #endif
        return Desktop.on ? 3 : 4
    }()

    private(set) var shown = true
    /// A fila dos canais, por baixo dos botões.
    var channels = false
    /// O grupo escolhido nela; nil: o do canal a dar.
    var group: String?
    /// As setas e o Enter, com ela aberta: quem a desenha diz se usou a tecla.
    @ObservationIgnored var strip: ((PlayerKey) -> Bool)?
    /// O cartão que um dos botões abriu (ver HudCards).
    var open: HudPage?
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
                try? await Task.sleep(for: .seconds(max(Self.stay, self?.channels == true ? 8 : 0)))
                guard let self, !Task.isCancelled else { return }
                if self.over || OpenMenus.shared.open || self.open != nil || self.scrub != nil { continue }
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
        (shown, channels, open) = (false, false, nil)
        Pointer.hide()
    }

    /// O botão de um dos cartões abre-o, ou fecha-o.
    func toggle(_ page: HudPage) { open = open == page ? nil : page }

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

    /// Enquanto um canal não dá: a sintonizar, ou sem sinal (a voltar a tentar).
    func status(_ p: PlayerEngine) -> String? {
        switch p.state {
        case .playing: p.reconnects > 0 ? model.strings.r("no_signal") : nil
        case .failed: model.strings.r("no_signal")
        default: model.strings.r(p.reconnects > 0 ? "no_signal" : "tuning")
        }
    }

    /// Ouve-se um só.
    func applyAudio() {
        if focus != nil, slot == nil { focus = nil }
        model.player.setMuted(several && focus != nil)
        for (i, p) in model.extraPlayers.enumerated() { p.setMuted(i != focus) }
    }
}
