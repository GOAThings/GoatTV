import Foundation
import GoatCore

/// Onde vai o que está a dar e para onde se pode ir: o programa (ou o catch-up), a pausa do direto e os saltos.
/// Faz-se um de cada vez que se olha: anda com as horas.
@MainActor
struct PlayerClock {
    static let step: Int64 = 30_000

    let model: AppModel
    let now = nowMs()

    init(_ model: AppModel) { self.model = model }

    private var ts: Timeshift { model.player.timeshift }

    /// O programa do guia que está a dar em direto.
    var programme: EpgEntry? { model.current.flatMap { model.onNow($0).now } }

    /// Em direto, sem atraso nenhum.
    var live: Bool { model.catchup == nil && !ts.shifted }

    /// Em direto, as posições contam-se desde o início do programa a dar (ou desde agora, sem guia).
    private var base: Int64 { programme?.startMs ?? now }

    /// Onde vai (ms desde o princípio do programa).
    var position: Int64 {
        model.catchup == nil ? now - (ts.available ? ts.behindMs : 0) - base : model.catchupPosition
    }

    /// Quanto dura; nil sem guia.
    var duration: Int64? {
        if let catchup = model.catchup { return catchup.durationMs }
        guard let programme, programme.endMs > programme.startMs else { return nil }
        return programme.endMs - programme.startMs
    }

    /// O programa a dar pode ver-se desde o princípio, porque o fornecedor o guarda.
    var canStartOver: Bool {
        guard model.catchup == nil, let channel = model.current, let programme else { return false }
        return model.canCatchup(channel, programme)
    }

    /// Pode andar-se para trás: num catch-up, na pausa do direto (no disco) ou para o catch-up do programa a dar.
    var canSeek: Bool { model.catchup != nil || ts.available || canStartOver }

    func startOver() {
        if let channel = model.current, let programme { model.playCatchup(channel, programme) }
    }

    func goLive() {
        if model.catchup != nil { model.exitCatchup() } else { model.player.timeshiftGoLive() }
    }

    /// Vai para [target], a partir de [position].
    func go(to target: Int64, from position: Int64) {
        if let behind = behind(target) {
            model.player.timeshiftSeek(behindMs: behind)
        } else if model.catchup != nil {
            model.seekCatchup(target)
        } else if target < position - 5_000, let channel = model.current, let programme {
            model.playCatchup(channel, programme, positionMs: landing(target, from: position, programme))
        }
    }

    /// O que se diz de um salto antes de o fazer: a hora a que vai parar, ou o direto.
    func label(_ target: Int64, from position: Int64) -> String {
        let s = model.strings
        if model.catchup != nil {
            return model.catchupGoesLive(target) ? s.r("player_go_live") : "→ " + Self.text(model.catchupLanding(target))
        }
        if let behind = behind(target) { return behind <= Timeshift.liveSnapMs ? s.r("player_go_live") : behindLabel(behind) }
        guard let programme else { return "" }
        return "→ " + Self.text(landing(target, from: position, programme))
    }

    /// Em direto: quanto [target] fica atrás dele, se for a pausa do direto (no disco) a lá chegar; senão nil.
    private func behind(_ target: Int64) -> Int64? {
        guard model.catchup == nil, ts.available, let channel = model.current else { return nil }
        let behind = now - base - target
        if behind <= ts.windowMs { return max(0, behind) }
        // Mais atrás do que o disco guarda: o catch-up do programa, se houver.
        guard let programme, model.canCatchup(channel, programme) else { return ts.windowMs }
        return nil
    }

    /// Os últimos minutos ainda não estão no arquivo do servidor, e ele só abre em minutos certos.
    private func landing(_ target: Int64, from position: Int64, _ programme: EpgEntry) -> Int64 {
        let wanted = max(0, min(target, position - Catchup.minAgeMs - Self.step))
        return max(0, wanted - (programme.startMs + wanted) % 60_000)
    }

    static func text(_ ms: Int64) -> String {
        let total = max(ms, 0) / 1000, hours = total / 3600, minutes = total / 60 % 60, seconds = total % 60
        return hours > 0 ? String(format: "%d:%02d:%02d", hours, minutes, seconds) : String(format: "%d:%02d", minutes, seconds)
    }
}

extension AppModel {
    /// Parado: em pausa, ou porque o canal não abriu. (Um ainda a abrir não está.)
    var halted: Bool { remoteStopped || player.state == .failed || (player.paused && player.state == .playing) }

    /// O canal pode gravar-se. [soon]: também enquanto abre ou volta a ligar, para o botão não ir e vir no meio dos outros.
    func canRecord(soon: Bool = false) -> Bool {
        catchup == nil && (player.timeshift.feed != nil || soon && (player.state == .opening || player.reconnects > 0))
    }

    /// O botão da pausa: pára e continua. Parado pelo ecrã bloqueado, volta ao direto; um canal que não abriu, tenta outra vez.
    func pauseOrResume() {
        if remoteStopped { remotePlay() } else if player.state == .failed { retryPlayback() } else { player.togglePause() }
    }
}

/// Os saltos de 30 segundos: vários seguidos somam-se, e só depois se pede a posição nova (cada pedido reabre o stream).
@MainActor @Observable
final class PlayerJumps {
    private(set) var delta: Int64 = 0
    @ObservationIgnored private var base: Int64 = 0
    @ObservationIgnored private var task: Task<Void, Never>?

    func jump(_ model: AppModel, forward: Bool) {
        let clock = PlayerClock(model)
        guard clock.canSeek, !forward || !clock.live else { return }
        if delta == 0 { base = clock.position }
        delta += forward ? PlayerClock.step : -PlayerClock.step
        task?.cancel()
        task = Task {
            try? await Task.sleep(for: .milliseconds(700))
            guard !Task.isCancelled else { return }
            let target = base + delta
            delta = 0
            PlayerClock(model).go(to: target, from: base)
        }
    }

    /// Para onde vai o salto que se está a fazer; nil sem nenhum.
    func label(_ model: AppModel) -> String? { delta == 0 ? nil : PlayerClock(model).label(base + delta, from: base) }

    func cancel() {
        task?.cancel()
        delta = 0
    }
}
