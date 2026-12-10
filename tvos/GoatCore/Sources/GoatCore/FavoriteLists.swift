import Foundation

/// Uma lista de favoritos extra (além dos "Favoritos" de sempre), com os canais por ordem.
public struct FavoriteList: Equatable, Sendable, Identifiable {
    public let id: String
    public var name: String
    public var keys: [String]

    public init(id: String, name: String, keys: [String]) {
        self.id = id
        self.name = name
        self.keys = keys
    }
}

/// As várias listas de favoritos (Definições → Canais, desligado por defeito): as mesmas regras do núcleo partilhado
/// (shared/…/data/FavoriteLists.kt). Ficam no `settings`, em `favorite_lists`: playlistId → `[{"id", "name", "keys"}]`;
/// cada lista é um grupo ([groupId]) a seguir aos Favoritos.
public enum FavoriteLists {
    public static let key = "favorite_lists"
    public static let onKey = "favorite_lists_on"
    public static let groupPrefix = "favlist:"
    public static let maxLists = 20
    public static let maxName = 40

    public static func groupId(_ listId: String) -> String { groupPrefix + listId }

    /// O id da lista do grupo [groupId], ou nil se não é um grupo de uma lista de favoritos.
    public static func listId(of groupId: String) -> String? {
        groupId.hasPrefix(groupPrefix) ? String(groupId.dropFirst(groupPrefix.count)) : nil
    }

    /// O valor a gravar (sem as listas de canais vazias); nil quando não fica nenhuma.
    public static func json(_ all: [String: [FavoriteList]]) -> JSON? {
        let kept = all.filter { !$0.value.isEmpty }
        if kept.isEmpty { return nil }
        return .object(kept.mapValues { lists in
            .array(lists.map { .object(["id": .string($0.id), "name": .string($0.name), "keys": JSON.strings($0.keys)]) })
        })
    }

    /// Um id para uma lista nova (como o Android: um número ao acaso em base 36).
    public static func makeId() -> String { String(UInt64.random(in: 1...UInt64.max), radix: 36) }

    private static func clean(_ name: String) -> String {
        String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(maxName))
    }

    public static func add(_ lists: [FavoriteList], id: String, name: String) -> [FavoriteList] {
        let name = clean(name)
        if name.isEmpty || lists.count >= maxLists || lists.contains(where: { $0.id == id }) { return lists }
        return lists + [FavoriteList(id: id, name: name, keys: [])]
    }

    public static func rename(_ lists: [FavoriteList], id: String, name: String) -> [FavoriteList] {
        let name = clean(name)
        if name.isEmpty { return lists }
        return lists.map { $0.id == id ? FavoriteList(id: $0.id, name: name, keys: $0.keys) : $0 }
    }

    public static func remove(_ lists: [FavoriteList], id: String) -> [FavoriteList] { lists.filter { $0.id != id } }

    /// Põe ou tira [key] da lista [id]. Devolve as listas e se ficou lá.
    public static func toggle(_ lists: [FavoriteList], id: String, key: String) -> (lists: [FavoriteList], added: Bool) {
        guard let list = lists.first(where: { $0.id == id }) else { return (lists, false) }
        let added = !list.keys.contains(key)
        let keys = added ? list.keys + [key] : list.keys.filter { $0 != key }
        return (lists.map { $0.id == id ? FavoriteList(id: $0.id, name: $0.name, keys: keys) : $0 }, added)
    }

    /// "Lista 2", "Lista 3"…: o primeiro nome com [base] que ainda não existe.
    public static func nextName(_ lists: [FavoriteList], base: String) -> String {
        var n = lists.count + 1
        while lists.contains(where: { $0.name == "\(base) \(n)" }) { n += 1 }
        return "\(base) \(n)"
    }
}
