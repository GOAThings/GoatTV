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
    /// Os popups que saem dos botões (ver HudPops): o "Mais", os grupos da fila, a barra a passar ela a ser as escolhas, e as que afastam a imagem.
    let more = GrowMenu(), groups = GrowMenu(), bar = BarMenu(), room = RoomMenu()
    /// O que se pediu para abrir: quem sabe onde está o botão abre-o.
    var asked: HudPage?
    /// Como está cada botão na barra.
    @ObservationIgnored private(set) var faces: [HudButton: HudFace] = [:]
    func placed(_ button: HudButton, _ face: HudFace) { faces[button] = face }
    /// Onde se está a arrastar a barra do programa (0 a 1).
    var scrub: Double?
    let jumps = PlayerJumps()

    /// Onde está a fila dos canais: aí o dedo é dela.
    @ObservationIgnored var row = CGRect.zero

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
                if self.over || OpenMenus.shared.open || self.busy || self.scrub != nil { continue }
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
        closePops()
        Pointer.hide()
    }

    /// Há um popup aberto: as teclas são dele, e os botões não se escondem.
    var busy: Bool { more.open || groups.open || bar.open || room.open }

    /// Quanto a pílula branca já não está na pausa: só há uma, e com um popup aberto está lá. (Lê a hora deles: quem pergunta volta a perguntar em cada frame.)
    var taken: Double {
        max([more, groups].map { $0.alive ? $0.shape.frame($0.clock.now).taken : 0 }.max() ?? 0, bar.alive ? bar.motion.frame(bar.clock.now).openness : 0)
    }

    func closePops() {
        more.close()
        groups.close()
        bar.close()
        room.close()
    }

    /// Uma tecla, com um deles aberto. (As que não são de um popup não fazem nada.)
    func press(_ key: PopKey, rtl: Bool) {
        if more.open { more.key(key) } else if groups.open { groups.key(key) } else if bar.open { bar.key(key) } else if room.open { room.key(key, rtl: rtl) }
        touch()
    }

    /// O botão de um dos popups abre-o, ou fecha-o.
    func toggle(_ page: HudPage) { if busy { closePops() } else { asked = page } }

    /// Um clique na imagem.
    func toggle() { if shown { close() } else { touch() } }
}

/// O que os botões do leitor abrem fora dele.
struct PlayerActions {
    let guide: () -> Void
    let search: () -> Void
    let recordings: () -> Void
    let option: (PlayerOption) -> Void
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
