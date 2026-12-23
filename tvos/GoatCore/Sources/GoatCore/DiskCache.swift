import Foundation

/// Cópias em disco para arrancar logo com o que se viu da última vez (listas, configuração da conta, guias).
/// No tvOS a pasta Caches pode ser limpa pelo sistema: o que estiver aqui é só para ir mais depressa.
///
/// As listas e os guias têm um formato próprio (ver PackedFormat), em ficheiros .gtv; o resto é JSON. Com uma lista grande
/// são muitos MB: lêem-se e gravam-se sempre fora da thread principal.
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

    @discardableResult
    public func save(_ value: PlaylistContent, as key: String) -> Bool { savePacked(value, key) }
    @discardableResult
    public func save(_ value: XMLTVGuide, as key: String) -> Bool { savePacked(value, key) }
    @discardableResult
    public func save(_ value: AccountGuide, as key: String) -> Bool { savePacked(value, key) }

    public func load(_ type: PlaylistContent.Type, key: String) -> PlaylistContent? { loadPacked(key) }
    public func load(_ type: XMLTVGuide.Type, key: String) -> XMLTVGuide? { loadPacked(key) }
    public func load(_ type: AccountGuide.Type, key: String) -> AccountGuide? { loadPacked(key) }

    private func savePacked<T: PackedFile>(_ value: T, _ key: String) -> Bool {
        var out = PackedWriter(reserving: 1 << 20)
        out.raw(PackedFormat.head(value.fetchedAt))
        value.pack(&out)
        guard (try? Data(out.bytes).write(to: packed(key), options: .atomic)) != nil else { return false }
        try? FileManager.default.removeItem(at: file(key))
        return true
    }

    private func loadPacked<T: PackedFile>(_ key: String) -> T? {
        // O ficheiro não vem para a memória: o que fica dele (os programas de um guia) lê-se quando é preciso.
        if let data = try? Data(contentsOf: packed(key), options: .mappedIfSafe) {
            guard let fetchedAt = PackedFormat.fetchedAt(data) else { return nil }
            return data.withUnsafeBytes { raw in
                var input = PackedReader(raw.bindMemory(to: UInt8.self), at: PackedFormat.header)
                return try? T.unpack(&input, fetchedAt: fetchedAt, file: data)
            }
        }
        // Uma cópia de antes deste formato: passa já para ele.
        guard let json = try? Data(contentsOf: file(key)), let value = T.old(json) else { return nil }
        _ = savePacked(value, key)
        return value
    }

    /// O que está em [key] foi confirmado agora (nada mudou): só a hora se escreve.
    public func touch(_ key: String, at date: Date = Date()) {
        guard let f = try? FileHandle(forUpdating: packed(key)) else { return }
        defer { try? f.close() }
        guard let mark = try? f.read(upToCount: PackedFormat.mark.count), mark.elementsEqual(PackedFormat.mark) else { return }
        try? f.write(contentsOf: Data(PackedFormat.clock(date)))
    }

    /// O tamanho em bytes do ficheiro de [key], ou nil sem ficheiro.
    public func size(_ key: String) -> Int64? {
        [packed(key), file(key)].lazy.compactMap {
            (try? FileManager.default.attributesOfItem(atPath: $0.path)[.size] as? NSNumber)?.int64Value
        }.first
    }

    /// O tamanho de tudo o que está guardado aqui (listas, guias, configuração), em bytes.
    public func totalSize() -> Int64 {
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: [.fileSizeKey])) ?? []
        return files.reduce(0) { $0 + Int64((try? $1.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0) }
    }

    /// Há ficheiro para [key] (mesmo que não se consiga ler).
    public func exists(_ key: String) -> Bool {
        [packed(key), file(key)].contains { FileManager.default.fileExists(atPath: $0.path) }
    }

    public func remove(_ key: String) {
        for f in [packed(key), file(key)] { try? FileManager.default.removeItem(at: f) }
    }

    public func clear() {
        try? FileManager.default.removeItem(at: directory)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    private func file(_ key: String) -> URL { path(key, "json") }
    private func packed(_ key: String) -> URL { path(key, "gtv") }

    private func path(_ key: String, _ type: String) -> URL {
        let safe = key.map { $0.isLetter || $0.isNumber || $0 == "-" || $0 == "_" ? $0 : "_" }
        return directory.appendingPathComponent(String(safe) + "." + type)
    }
}
