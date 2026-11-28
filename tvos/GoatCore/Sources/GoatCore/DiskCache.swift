import Foundation

/// Cópias em disco para arrancar logo com o que se viu da última vez (listas, configuração da conta, guias).
/// No tvOS a pasta Caches pode ser limpa pelo sistema: o que estiver aqui é só para ir mais depressa.
public struct DiskCache: Sendable {
    public let directory: URL

    public init(directory: URL) {
        self.directory = directory
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    public static func caches(_ name: String = "GoatTV") -> DiskCache {
        let base = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSTemporaryDirectory())
        return DiskCache(directory: base.appendingPathComponent(name, isDirectory: true))
    }

    /// false = não ficou gravado (não se converteu, ou o disco recusou).
    @discardableResult
    public func save<T: Encodable>(_ value: T, as key: String) -> Bool {
        guard let data = try? JSONEncoder().encode(value) else { return false }
        return (try? data.write(to: file(key), options: .atomic)) != nil
    }

    public func load<T: Decodable>(_ type: T.Type, key: String) -> T? {
        guard let data = try? Data(contentsOf: file(key)) else { return nil }
        return try? JSONDecoder().decode(type, from: data)
    }

    /// O tamanho em bytes do ficheiro de [key], ou nil sem ficheiro.
    public func size(_ key: String) -> Int64? {
        (try? FileManager.default.attributesOfItem(atPath: file(key).path)[.size] as? NSNumber)?.int64Value
    }

    /// O tamanho de tudo o que está guardado aqui (listas, guias, configuração), em bytes.
    public func totalSize() -> Int64 {
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: [.fileSizeKey])) ?? []
        return files.reduce(0) { $0 + Int64((try? $1.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0) }
    }

    /// Há ficheiro para [key] (mesmo que não se consiga ler).
    public func exists(_ key: String) -> Bool {
        FileManager.default.fileExists(atPath: file(key).path)
    }

    public func remove(_ key: String) {
        try? FileManager.default.removeItem(at: file(key))
    }

    public func clear() {
        try? FileManager.default.removeItem(at: directory)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    private func file(_ key: String) -> URL {
        let safe = key.map { $0.isLetter || $0.isNumber || $0 == "-" || $0 == "_" ? $0 : "_" }
        return directory.appendingPathComponent(String(safe) + ".json")
    }
}
