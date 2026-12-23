import Foundation

/// Os programas de um guia (canal → programas por ordem), guardados como bytes e abertos canal a canal, quando alguém os
/// pede, como no Android (PackedProgrammes.kt). Um guia grande tem centenas de milhares de programas: como valores eram
/// dezenas de MB, e lê-los do disco levava segundos. Assim são um bloco de bytes, que é também o que se grava, e um guia
/// aberto da cache nem ocupa memória: fica no ficheiro, e o sistema traz só o que se vê.
public final class PackedProgrammes: @unchecked Sendable {
    /// Canal → a posição dele em [starts].
    private let index: [String: Int]
    /// Onde começa cada canal em [data] (e no fim, onde acaba o último).
    private let starts: [Int]
    /// Os textos (títulos, descrições, géneros…), cada um uma vez só: onde começa cada um em [data], e onde acaba o último.
    private let wordStarts: [Int]
    private let data: Data
    /// Os últimos canais abertos: o ecrã pede os mesmos muitas vezes seguidas.
    private let open = RecentValues<String, [EpgEntry]>(limit: 96)

    private init(index: [String: Int], starts: [Int], wordStarts: [Int], data: Data) {
        self.index = index
        self.starts = starts
        self.wordStarts = wordStarts
        self.data = data
    }

    public var count: Int { index.count }
    public var isEmpty: Bool { index.isEmpty }
    public func contains(_ channel: String) -> Bool { index[channel] != nil }

    /// Os programas de [channel], ou nil se o guia não o tem.
    public subscript(_ channel: String) -> [EpgEntry]? {
        guard let i = index[channel] else { return nil }
        return open.value(channel) { unpack(i) }
    }

    private func unpack(_ i: Int) -> [EpgEntry] {
        data.withUnsafeBytes { raw -> [EpgEntry] in
            let b = raw.bindMemory(to: UInt8.self)
            func word(_ i: Int) throws -> String {
                guard i >= 0, i + 1 < wordStarts.count else { throw PackedFormat.Broken() }
                return String(decoding: UnsafeBufferPointer(rebasing: b[wordStarts[i]..<wordStarts[i + 1]]), as: UTF8.self)
            }
            var out: [EpgEntry] = []
            var r = PackedReader(UnsafeBufferPointer(rebasing: b[..<starts[i + 1]]), at: starts[i])
            do {
                let total = try r.count()
                out.reserveCapacity(min(total, 10_000))
                var last: Int64 = 0
                for _ in 0..<total {
                    let title = try word(r.count())
                    let start = last &+ (try r.signed())
                    let end = start &+ (try r.signed())
                    last = end
                    let has = try r.byte()
                    var info: EpgInfo?
                    if has != 0 {
                        var d = EpgInfo()
                        if has & 1 != 0 { d.summary = try word(r.count()) }
                        if has & 2 != 0 { d.category = try word(r.count()) }
                        if has & 4 != 0 { d.episode = try word(r.count()) }
                        if has & 8 != 0 { d.image = try word(r.count()) }
                        info = d
                    }
                    out.append(EpgEntry(title: title, startMs: start, endMs: end, info: info))
                }
            } catch {
                // Um ficheiro estragado: fica o que se leu.
            }
            return out
        }
    }

    // MARK: Ficheiro

    func pack(_ out: inout PackedWriter) {
        out.count(index.count)
        for (key, i) in index.sorted(by: { $0.value < $1.value }) {
            out.text(key)
            out.count(starts[i + 1] - starts[i])
        }
        out.count(wordStarts.count - 1)
        for i in 0..<wordStarts.count - 1 { out.count(wordStarts[i + 1] - wordStarts[i]) }
        data.withUnsafeBytes { raw in
            let b = raw.bindMemory(to: UInt8.self)
            out.raw(b[wordStarts[0]..<wordStarts[wordStarts.count - 1]])
            out.raw(b[starts[0]..<starts[starts.count - 1]])
        }
    }

    /// [file]: o ficheiro inteiro, com que se fica (os textos e os programas não se copiam).
    static func unpack(_ input: inout PackedReader, file: Data) throws -> PackedProgrammes {
        let n = try input.count()
        var index: [String: Int] = [:]
        var sizes: [Int] = []
        for i in 0..<n {
            index[try input.someText()] = i
            sizes.append(try input.count())
        }
        let words = try input.count()
        var wordSizes: [Int] = []
        for _ in 0..<words { wordSizes.append(try input.count()) }
        func positions(_ sizes: [Int]) throws -> [Int] {
            var starts = [input.at]
            starts.reserveCapacity(sizes.count + 1)
            for size in sizes { starts.append(try input.skip(size).upperBound) }
            return starts
        }
        let wordStarts = try positions(wordSizes)
        return PackedProgrammes(index: index, starts: try positions(sizes), wordStarts: wordStarts, data: file)
    }

    // MARK: Juntar

    /// Junta os programas à medida que o guia se lê, já sem um valor por programa: um guia de milhares de canais tem
    /// centenas de milhares.
    struct Builder {
        private struct Item: Airing {
            var startMs: Int64
            var endMs: Int64
            var title: Int32
            /// A posição em [infos], ou -1.
            var info: Int32

            func hasTitle(of other: Item) -> Bool { title == other.title }
        }

        /// Os textos dos detalhes (a posição de cada um mais um; 0 = não tem).
        private struct Info {
            var summary: Int32 = 0
            var category: Int32 = 0
            var episode: Int32 = 0
            var image: Int32 = 0
        }

        private var index: [String: Int] = [:]
        private var items: [[Item]] = []
        private var infos: [Info] = []
        private var words: [String: Int32] = [:]
        private var wordStarts = [0]
        private var bytes: [UInt8] = []
        /// As letras das descrições (cada uma conta uma vez).
        private(set) var summaryBytes = 0

        /// A posição do canal [key] (para [add]).
        mutating func channel(_ key: String) -> Int {
            if let i = index[key] { return i }
            index[key] = items.count
            items.append([])
            return items.count - 1
        }

        private mutating func word(_ s: String) -> Int32 {
            if let i = words[s] { return i }
            let i = Int32(words.count)
            words[s] = i
            var s = s
            s.withUTF8 { bytes.append(contentsOf: $0) }
            wordStarts.append(bytes.count)
            return i
        }

        mutating func add(_ channel: Int, title: String, start: Int64, end: Int64, info: EpgInfo?) {
            var at: Int32 = -1
            if let info {
                var d = Info()
                if let s = info.summary {
                    let known = words.count
                    d.summary = word(s) + 1
                    if words.count > known { summaryBytes += s.utf8.count }
                }
                if let s = info.category { d.category = word(s) + 1 }
                if let s = info.episode { d.episode = word(s) + 1 }
                if let s = info.image { d.image = word(s) + 1 }
                at = Int32(infos.count)
                infos.append(d)
            }
            items[channel].append(Item(startMs: start, endMs: end, title: word(title), info: at))
        }

        func finish() -> PackedProgrammes {
            let schedules = items.map { OneSchedule.of($0) }
            var out = PackedWriter(reserving: bytes.count + schedules.reduce(0) { $0 + $1.count } * 12)
            // Primeiro os textos, e só os dos programas que ficaram: a posição de cada um no guia, por ordem.
            var place = [Int](repeating: -1, count: words.count)
            var places = [0]
            func keep(_ word: Int32) {
                let i = Int(word)
                guard i >= 0, place[i] < 0 else { return }
                place[i] = places.count - 1
                out.raw(bytes[wordStarts[i]..<wordStarts[i + 1]])
                places.append(out.bytes.count)
            }
            for p in schedules.joined() {
                keep(p.title)
                guard p.info >= 0 else { continue }
                let d = infos[Int(p.info)]
                keep(d.summary - 1)
                keep(d.category - 1)
                keep(d.episode - 1)
                keep(d.image - 1)
            }
            // Só os canais com programas (um canal pedido e sem nenhum não está no guia).
            var kept: [String: Int] = [:]
            var starts = [out.bytes.count]
            for (key, i) in index.sorted(by: { $0.value < $1.value }) where !schedules[i].isEmpty {
                kept[key] = starts.count - 1
                out.count(schedules[i].count)
                var last: Int64 = 0
                for p in schedules[i] {
                    out.count(place[Int(p.title)])
                    out.signed(p.startMs - last)
                    out.signed(p.endMs - p.startMs)
                    last = p.endMs
                    guard p.info >= 0 else {
                        out.byte(0)
                        continue
                    }
                    let d = infos[Int(p.info)]
                    let texts = [d.summary, d.category, d.episode, d.image]
                    var has: UInt8 = 0
                    for (bit, t) in texts.enumerated() where t > 0 { has |= 1 << UInt8(bit) }
                    out.byte(has)
                    for t in texts where t > 0 { out.count(place[Int(t) - 1]) }
                }
                starts.append(out.bytes.count)
            }
            return PackedProgrammes(index: kept, starts: starts, wordStarts: places, data: Data(out.bytes))
        }
    }

    static func of(_ programmes: [String: [EpgEntry]]) -> PackedProgrammes {
        var builder = Builder()
        for (key, list) in programmes {
            let channel = builder.channel(key)
            for p in list { builder.add(channel, title: p.title, start: p.startMs, end: p.endMs, info: p.info) }
        }
        return builder.finish()
    }
}

/// Os últimos valores pedidos, para não os refazer: guardam-se em duas voltas, e quando a nova enche sai a anterior.
final class RecentValues<Key: Hashable, Value>: @unchecked Sendable {
    private let limit: Int
    private let lock = NSLock()
    private var new: [Key: Value] = [:]
    private var old: [Key: Value] = [:]

    init(limit: Int) { self.limit = limit }

    func value(_ key: Key, make: () -> Value) -> Value {
        lock.lock()
        defer { lock.unlock() }
        if let known = new[key] { return known }
        let value = old[key] ?? make()
        if new.count >= limit {
            old = new
            new = [:]
        }
        new[key] = value
        return value
    }
}
