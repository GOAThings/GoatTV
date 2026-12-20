import Foundation

/// Depois de voltar a ligar um direto que tinha imagem e som: só recuperou quando os dois andam juntos (como no
/// ChannelPlayback do Android). Quem a usa chama [tick] de segundo a segundo, quando o FreezeWatch não acusa nada.
public struct RecoveryCheck: Sendable {
    public enum Outcome: Sendable { case none, recovered, incomplete }

    /// Voltou a ligar e ainda não se confirmou.
    public private(set) var pending = false
    private var since: Int64 = -1

    public init() {}

    /// Vai voltar a ligar um canal que tinha imagem e som.
    public mutating func begin() {
        pending = true
        since = -1
    }

    /// Outro canal, um failover, ou um motor sem os contadores.
    public mutating func cancel() { pending = false }

    /// Uma ligação nova começou a dar: o prazo conta desde aqui.
    public mutating func opened() { since = -1 }

    /// [hold]: em pausa, atrás do direto ou a esconder uma falha (o prazo recomeça). [limitMs]: quanto se espera pelos dois.
    public mutating func tick(nowMs: Int64, hold: Bool, hasVideo: Bool, stablePair: Bool, limitMs: Int64) -> Outcome {
        guard pending else { return .none }
        if hold || !hasVideo {
            since = -1
            return .none
        }
        if stablePair {
            pending = false
            return .recovered
        }
        if since < 0 {
            since = nowMs
            return .none
        }
        guard nowMs - since >= limitMs else { return .none }
        pending = false
        return .incomplete
    }
}
