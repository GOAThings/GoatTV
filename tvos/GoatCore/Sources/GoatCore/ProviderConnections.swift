import Foundation

// As ligações ao fornecedor (o ProviderConnections.kt e o RecordingConnectionWait.kt do Android).

/// Uma ligação em uso. [ringURL]: só quando se lê de um anel que pode ser partilhado (o canal e a gravação dele).
public struct ProviderConnection: Sendable {
    public let playlist: Playlist
    /// O limite que a conta diz (nil ou 0 = não se sabe).
    public let limit: Int?
    public let ringURL: String?

    public init(_ playlist: Playlist, limit: Int?, ringURL: String? = nil) {
        self.playlist = playlist
        self.limit = limit
        self.ringURL = ringURL
    }
}

extension Playlist {
    /// As duas listas usam a mesma conta do fornecedor (a mesma lista, ou o mesmo servidor e utilizador). Uma barra no
    /// fim do servidor ou espaços no utilizador não fazem de uma conta duas.
    public func sharesConnections(with other: Playlist) -> Bool {
        func server(_ p: Playlist) -> String? {
            p.server.map { s in
                var t = s.trimmingCharacters(in: .whitespaces)
                while t.hasSuffix("/") { t.removeLast() }
                return t.lowercased()
            }
        }
        return id == other.id || (type == .xtream && other.type == .xtream && server(self) == server(other) &&
            username?.trimmingCharacters(in: .whitespaces) == other.username?.trimmingCharacters(in: .whitespaces))
    }

    /// A conta tem uma ligação livre, com [open] já abertas? Cada anel partilhado conta uma vez. Sem saber o limite
    /// ([limit] é o desta lista, se já se leu) deixa-se tentar; um portal Stalker só dá uma.
    public func hasProviderRoom(limit: Int?, open: [ProviderConnection]) -> Bool {
        let same = open.filter { $0.playlist.sharesConnections(with: self) }
        let known = type == .stalker ? 1 : ([limit] + same.map(\.limit)).compactMap { $0 }.filter { $0 > 0 }.min()
        guard let known else { return true }
        return same.filter { $0.ringURL == nil }.count + Set(same.compactMap(\.ringURL)).count < known
    }
}

/// As gravações marcadas à espera de uma ligação livre: se a hora acabar assim, diz-se porquê.
public struct RecordingConnectionWait: Sendable {
    private var waiting = Set<String>()

    public init() {}

    public mutating func admit(_ id: String, hasRoom: Bool) -> Bool {
        if hasRoom { waiting.remove(id) } else { waiting.insert(id) }
        return hasRoom
    }

    public mutating func expiryReason(_ id: String) -> String? {
        waiting.remove(id) == nil ? nil : RecordingPlan.skipConnectionLimit
    }

    public mutating func retain(_ ids: Set<String>) { waiting.formIntersection(ids) }
}
