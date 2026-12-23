import Foundation

/// O último índice de canais que este aparelho mandou à conta, por lista (ver ChannelIndex.worthSending).
enum SentIndexes {
    private static let key = "sent_indexes"

    static func of(_ playlistId: String) -> (shape: String, at: Date)? {
        guard let saved = UserDefaults.standard.dictionary(forKey: key)?[playlistId] as? [String: Any],
              let shape = saved["shape"] as? String, let at = saved["at"] as? Date else { return nil }
        return (shape, at)
    }

    static func remember(_ playlistId: String, _ shape: String) {
        var all = UserDefaults.standard.dictionary(forKey: key) ?? [:]
        all[playlistId] = ["shape": shape, "at": Date()] as [String: Any]
        UserDefaults.standard.set(all, forKey: key)
    }
}
