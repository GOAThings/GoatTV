import Foundation
import GoatShared

/// Manter ← ou → no guia em grelha salta um dia (as contas são as do Android: shared/…/data/DayJump.kt).
public final class DayJump {
    private let core = GoatShared.DayJump()

    public init() {}

    /// Quanto tempo carregada até ao primeiro salto, e entre os seguintes.
    public static let firstSeconds = Double(GoatShared.DayJump.companion.FIRST_MS) / 1000
    public static let everySeconds = Double(GoatShared.DayJump.companion.EVERY_MS) / 1000

    /// Carregou-se na tecla às [at] ms, com o guia em [time].
    public func press(_ time: Int64, at: Int64) { core.press(time: time, at: at) }

    /// Ainda carregada às [at] ms: a hora para onde saltar, ou nil se não é para saltar agora.
    public func held(forward: Bool, at: Int64, min: Int64, max: Int64) -> Int64? { core.held(forward: forward, at: at, min: min, max: max)?.int64Value }
}
