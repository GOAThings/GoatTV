import Foundation
import GoatShared

/// O que fazer depois de uma resposta de `/api/goattv/wait` (as regras do LiveWait partilhado, iguais no Android).
public enum ConfigWaitStep: Equatable {
    /// 200: a config mudou (lê-se).
    case changed
    /// 204: nada em 55 s; pede-se logo outra vez.
    case again
    /// 401/403 (sem sessão) ou 404 (servidor antigo).
    case stop
    /// Outro erro ou sem rede: tenta daqui a [retryDelayMs].
    case retry

    public init(status: Int) {
        let rules = GoatShared.LiveWait.shared
        switch rules.next(status: Int32(clamping: status)) {
        case rules.CHANGED: self = .changed
        case rules.AGAIN: self = .again
        case rules.STOP: self = .stop
        default: self = .retry
        }
    }

    /// Depois de [failures] erros seguidos: 5 s, 30 s, depois 2 min, com ±20 %.
    public static func retryDelayMs(failures: Int) -> Int64 {
        GoatShared.LiveWait.shared.retryDelayMs(failures: Int32(clamping: failures), random: Double.random(in: 0...1))
    }

    /// O tempo de leitura do pedido (o servidor responde aos 55 s).
    public static var readTimeout: TimeInterval { Double(GoatShared.LiveWait.shared.READ_TIMEOUT_MS) / 1000 }
}
