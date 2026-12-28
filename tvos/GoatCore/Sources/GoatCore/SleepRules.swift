import Foundation
import GoatShared

/// O fim do que se está a ver, até onde o temporizador pode esperar: [id] diz que programa é, e [atMs] a que horas acaba.
public struct SleepEnd: Equatable, Sendable {
    public let id: String
    public let title: String
    public let atMs: Int64

    fileprivate init(_ end: GoatShared.SleepEnd) {
        id = end.id
        title = end.title
        atMs = end.atMs
    }

    fileprivate var shared: GoatShared.SleepEnd { GoatShared.SleepEnd(id: id, title: title, atMs: atMs) }
}

/// O temporizador "no fim do programa": as contas são as do Android (shared/…/playback/SleepRules.kt).
public enum SleepRules {
    /// De quanto em quanto se vê se o fim mudou.
    public static let checkSeconds = Double(GoatShared.SleepRules.shared.CHECK_MS) / 1000

    /// Em direto, ou [behindMs] atrás dele.
    public static func live(_ channel: String, title: String, startMs: Int64, endMs: Int64, behindMs: Int64) -> SleepEnd {
        SleepEnd(GoatShared.SleepRules.shared.live(channel: channel, title: title, startMs: startMs, endMs: endMs, behindMs: behindMs))
    }

    /// Um programa que já deu, ou uma gravação, a partir de [positionMs] e à velocidade a que está a dar.
    public static func archive(_ channel: String, title: String, startMs: Int64, endMs: Int64, positionMs: Int64, speed: Double, nowMs: Int64) -> SleepEnd {
        SleepEnd(GoatShared.SleepRules.shared.archive(channel: channel, title: title, startMs: startMs, endMs: endMs, positionMs: positionMs, speed: speed, nowMs: nowMs))
    }

    public static func offers(_ end: SleepEnd?, nowMs: Int64) -> Bool { GoatShared.SleepRules.shared.offers(end: end?.shared, nowMs: nowMs) }

    /// A hora do temporizador, que estava em [atMs] à espera do programa [id].
    public static func follow(_ atMs: Int64, id: String, end: SleepEnd?, nowMs: Int64) -> Int64 {
        GoatShared.SleepRules.shared.follow(atMs: atMs, id: id, end: end?.shared, nowMs: nowMs)
    }
}
