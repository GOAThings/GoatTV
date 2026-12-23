import Foundation

/// O formato dos ficheiros grandes da cache (os canais de uma lista e os guias): números e textos seguidos, com os textos
/// que se repetem escritos uma vez só, como no Android (CacheFormat.kt). Em JSON, uma lista de dezenas de milhares de
/// canais e o guia dela levavam segundos a ler em cada arranque, e o do guia era na thread principal: a app parava.
///
/// No início ficam a marca, a versão e a hora ([fetchedAt]): assim muda-se a hora sem reescrever o resto.
enum PackedFormat {
    static let mark: [UInt8] = [0x47, 0x54, 0x56, 1] // "GTV", versão 1
    static let header = 12

    struct Broken: Error {}

    static func head(_ fetchedAt: Date) -> [UInt8] { mark + clock(fetchedAt) }

    static func clock(_ date: Date) -> [UInt8] {
        let ms = Int64(date.timeIntervalSince1970 * 1000)
        return (0..<8).map { UInt8(truncatingIfNeeded: ms >> Int64(8 * (7 - $0))) }
    }

    /// A hora de um ficheiro deste formato, ou nil se é outra coisa (ou de outra versão).
    static func fetchedAt(_ data: Data) -> Date? {
        guard data.count >= header, data.prefix(4).elementsEqual(mark) else { return nil }
        let ms = data.dropFirst(4).prefix(8).reduce(Int64(0)) { $0 << 8 | Int64($1) }
        return Date(timeIntervalSince1970: Double(ms) / 1000)
    }
}

/// Escreve números (os pequenos em menos bytes) e textos.
struct PackedWriter {
    private(set) var bytes: [UInt8] = []
    private var words: [String: Int] = [:]

    init(reserving capacity: Int = 0) { bytes.reserveCapacity(capacity) }

    mutating func byte(_ v: UInt8) { bytes.append(v) }

    mutating func number(_ v: UInt64) {
        var x = v
        while x > 0x7F {
            bytes.append(UInt8(truncatingIfNeeded: x) | 0x80)
            x >>= 7
        }
        bytes.append(UInt8(truncatingIfNeeded: x))
    }

    /// Um tamanho ou uma posição (nunca negativo).
    mutating func count(_ v: Int) { number(UInt64(max(0, v))) }

    /// Um número que pode ser negativo.
    mutating func signed(_ v: Int64) { number(UInt64(bitPattern: (v << 1) ^ (v >> 63))) }

    mutating func raw<S: Sequence>(_ b: S) where S.Element == UInt8 { bytes.append(contentsOf: b) }

    /// nil escreve-se 0; o resto, o tamanho mais um e o UTF-8.
    mutating func text(_ s: String?) {
        guard var s else { return byte(0) }
        s.withUTF8 {
            count($0.count + 1)
            bytes.append(contentsOf: $0)
        }
    }

    /// Um texto que se repete: da segunda vez vai só o número dele.
    mutating func word(_ s: String?) {
        guard let s else { return byte(0) }
        if let seen = words[s] { return count(seen + 2) }
        words[s] = words.count
        byte(1)
        text(s)
    }

    mutating func pairs(_ map: [String: String]?) {
        guard let map else { return byte(0) }
        count(map.count + 1)
        for (k, v) in map.sorted(by: { $0.key < $1.key }) {
            text(k)
            text(v)
        }
    }
}

/// O contrário do PackedWriter. Um ficheiro estragado dá [PackedFormat.Broken], nunca um acesso fora dele.
struct PackedReader {
    private let b: UnsafeBufferPointer<UInt8>
    private(set) var at: Int
    private var words: [String] = []

    init(_ b: UnsafeBufferPointer<UInt8>, at: Int = 0) {
        self.b = b
        self.at = at
    }

    mutating func byte() throws -> UInt8 {
        guard at < b.count else { throw PackedFormat.Broken() }
        defer { at += 1 }
        return b[at]
    }

    mutating func number() throws -> UInt64 {
        var v: UInt64 = 0
        var shift: UInt64 = 0
        while true {
            let x = try byte()
            v |= UInt64(x & 0x7F) << shift
            if x < 0x80 { return v }
            shift += 7
            if shift > 63 { throw PackedFormat.Broken() }
        }
    }

    /// Quantos vêm a seguir (ou um tamanho): nunca mais do que cabe num ficheiro destes.
    mutating func count() throws -> Int {
        let v = try number()
        guard v <= 1 << 40 else { throw PackedFormat.Broken() }
        return Int(v)
    }

    mutating func signed() throws -> Int64 {
        let v = try number()
        return Int64(bitPattern: v >> 1) ^ -Int64(bitPattern: v & 1)
    }

    /// Onde estão os próximos [count] bytes; passa por cima deles.
    mutating func skip(_ count: Int) throws -> Range<Int> {
        guard count >= 0, count <= b.count - at else { throw PackedFormat.Broken() }
        defer { at += count }
        return at..<at + count
    }

    mutating func text() throws -> String? {
        let size = try count()
        if size == 0 { return nil }
        return String(decoding: UnsafeBufferPointer(rebasing: b[try skip(size - 1)]), as: UTF8.self)
    }

    mutating func someText() throws -> String {
        guard let s = try text() else { throw PackedFormat.Broken() }
        return s
    }

    mutating func word() throws -> String? {
        switch try count() {
        case 0: return nil
        case 1:
            let s = try someText()
            words.append(s)
            return s
        case let i:
            guard i - 2 < words.count else { throw PackedFormat.Broken() }
            return words[i - 2]
        }
    }

    mutating func pairs() throws -> [String: String]? {
        let size = try count()
        if size == 0 { return nil }
        var map: [String: String] = [:]
        for _ in 1..<size {
            let k = try someText()
            map[k] = try someText()
        }
        return map
    }
}

/// O que a cache guarda neste formato (ver DiskCache): a hora vai à parte, no início do ficheiro.
protocol PackedFile {
    var fetchedAt: Date { get }
    func pack(_ out: inout PackedWriter)
    /// [file]: o ficheiro inteiro, para quem quer ficar com um bocado dele em vez de o copiar.
    static func unpack(_ input: inout PackedReader, fetchedAt: Date, file: Data) throws -> Self
    /// Uma cópia em JSON, como se guardava até à 0.31.0.
    static func old(_ json: Data) -> Self?
}

extension PlaylistContent: PackedFile {
    func pack(_ out: inout PackedWriter) {
        out.text(playlist.id)
        out.text(playlist.type.rawValue)
        out.text(playlist.name)
        for field in [playlist.server, playlist.username, playlist.password, playlist.url, playlist.epgUrl, playlist.serial,
                      playlist.deviceId, playlist.deviceId2, playlist.signature] { out.text(field) }
        out.text(guideUrl)
        out.byte(account == nil ? 0 : 1)
        if let a = account {
            out.signed(Int64(a.maxConnections ?? -1))
            out.text(a.status)
            out.count(a.allowedFormats.count)
            for f in a.allowedFormats.sorted() { out.text(f) }
            out.text(a.timezone)
            out.signed(a.expiresAtMs ?? -1)
            out.byte(a.trial == nil ? 0 : a.trial == true ? 2 : 1)
        }
        out.count(categories.count)
        for c in categories {
            out.text(c.id)
            out.text(c.name)
        }
        out.count(channels.count)
        for c in channels {
            // Quase todos os canais só têm metade dos campos: um número diz quais.
            var has = 0
            if c.logo != nil { has |= 1 }
            if c.streamId != nil { has |= 2 }
            if c.url != nil { has |= 4 }
            if c.userAgent != nil { has |= 8 }
            if c.referrer != nil { has |= 16 }
            if c.epgId != nil { has |= 32 }
            if c.archiveDays != 0 { has |= 64 }
            if c.catchupType != nil { has |= 128 }
            if c.catchupSource != nil { has |= 256 }
            if c.radio != nil { has |= 512 }
            if c.radio == true { has |= 1024 }
            if c.headers != nil { has |= 2048 }
            if c.drm != nil { has |= 4096 }
            out.count(has)
            out.signed(Int64(c.uid))
            out.text(c.key)
            out.signed(Int64(c.num))
            out.text(c.name)
            out.word(c.categoryId)
            if let v = c.logo { out.text(v) }
            if let v = c.streamId { out.text(v) }
            if let v = c.url { out.text(v) }
            if let v = c.userAgent { out.word(v) }
            if let v = c.referrer { out.word(v) }
            if let v = c.epgId { out.text(v) }
            if c.archiveDays != 0 { out.signed(Int64(c.archiveDays)) }
            if let v = c.catchupType { out.word(v) }
            if let v = c.catchupSource { out.text(v) }
            if let v = c.headers { out.pairs(v) }
            if let v = c.drm {
                out.word(v.system)
                out.pairs(v.keys)
                out.text(v.licenseUrl)
                out.pairs(v.licenseHeaders)
            }
        }
    }

    static func unpack(_ input: inout PackedReader, fetchedAt: Date, file: Data) throws -> PlaylistContent {
        let id = try input.someText()
        guard let type = PlaylistType(rawValue: try input.someText()) else { throw PackedFormat.Broken() }
        var playlist = Playlist(id: id, type: type, name: try input.someText())
        playlist.server = try input.text()
        playlist.username = try input.text()
        playlist.password = try input.text()
        playlist.url = try input.text()
        playlist.epgUrl = try input.text()
        playlist.serial = try input.text()
        playlist.deviceId = try input.text()
        playlist.deviceId2 = try input.text()
        playlist.signature = try input.text()
        let guideUrl = try input.text()
        var account: XtreamAccount?
        if try input.byte() != 0 {
            let connections = try input.signed()
            let status = try input.text()
            var formats = Set<String>()
            for _ in 0..<(try input.count()) { formats.insert(try input.someText()) }
            let timezone = try input.text()
            let expires = try input.signed()
            let trial = try input.byte()
            account = XtreamAccount(maxConnections: connections < 0 ? nil : Int(connections), status: status, allowedFormats: formats,
                                    timezone: timezone, expiresAtMs: expires < 0 ? nil : expires, trial: trial == 0 ? nil : trial == 2)
        }
        var categories: [Category] = []
        for _ in 0..<(try input.count()) { categories.append(Category(id: try input.someText(), name: try input.someText())) }
        let total = try input.count()
        var channels: [Channel] = []
        channels.reserveCapacity(min(total, 200_000))
        for _ in 0..<total {
            let has = try input.count()
            let uid = Int(try input.signed())
            let key = try input.someText()
            let num = Int(try input.signed())
            let name = try input.someText()
            guard let category = try input.word() else { throw PackedFormat.Broken() }
            var c = Channel(uid: uid, key: key, num: num, name: name, logo: nil, categoryId: category)
            if has & 1 != 0 { c.logo = try input.text() }
            if has & 2 != 0 { c.streamId = try input.text() }
            if has & 4 != 0 { c.url = try input.text() }
            if has & 8 != 0 { c.userAgent = try input.word() }
            if has & 16 != 0 { c.referrer = try input.word() }
            if has & 32 != 0 { c.epgId = try input.text() }
            if has & 64 != 0 { c.archiveDays = Int(try input.signed()) }
            if has & 128 != 0 { c.catchupType = try input.word() }
            if has & 256 != 0 { c.catchupSource = try input.text() }
            if has & 512 != 0 { c.radio = has & 1024 != 0 }
            if has & 2048 != 0 { c.headers = try input.pairs() }
            if has & 4096 != 0 {
                guard let system = try input.word() else { throw PackedFormat.Broken() }
                var drm = StreamDrm(system: system)
                drm.keys = try input.pairs()
                drm.licenseUrl = try input.text()
                drm.licenseHeaders = try input.pairs()
                c.drm = drm
            }
            channels.append(c)
        }
        return PlaylistContent(playlist: playlist, categories: categories, channels: channels, account: account, guideUrl: guideUrl, fetchedAt: fetchedAt)
    }

    static func old(_ json: Data) -> PlaylistContent? { try? JSONDecoder().decode(PlaylistContent.self, from: json) }
}
