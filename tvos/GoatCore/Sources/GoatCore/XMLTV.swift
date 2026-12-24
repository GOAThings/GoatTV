import Foundation
import GoatShared

/// Parser XMLTV byte a byte (como o do Android): só percebe o que o guia precisa, `<channel id>` com `<display-name>` e
/// `<programme start stop channel>` com `<title>` e, nos programas que [wantsInfo] pedir, os detalhes.
///
/// Um guia grande tem centenas de MB e milhões de etiquetas, e quase todas são de programas que não interessam: lê-se no
/// sítio, os programas que não interessam saltam-se inteiros, e só se faz um texto do que se vai guardar.
public struct XMLTVParser {
    public var onChannel: (_ id: String, _ names: [String]) -> Void
    /// Este canal interessa? Pergunta-se uma vez por cada série de programas seguidos do mesmo canal.
    public var wantsChannel: (_ channel: String) -> Bool
    /// Devolve false para não ler o título (programa que não interessa).
    public var wantsTime: (_ startMs: Int64, _ endMs: Int64) -> Bool
    public var onProgramme: (_ channel: String, _ startMs: Int64, _ endMs: Int64, _ title: String, _ info: EpgInfo?) -> Void
    /// Devolve true para ler também os detalhes do programa (`desc`, `category`, `episode-num`, `icon`).
    public var wantsInfo: (_ startMs: Int64, _ endMs: Int64) -> Bool
    /// Pergunta-se de vez em quando: true para a meio (já não é preciso).
    public var stop: () -> Bool

    public init(onChannel: @escaping (String, [String]) -> Void,
                wantsChannel: @escaping (String) -> Bool = { _ in true },
                wantsTime: @escaping (Int64, Int64) -> Bool,
                onProgramme: @escaping (String, Int64, Int64, String, EpgInfo?) -> Void,
                wantsInfo: @escaping (Int64, Int64) -> Bool = { _, _ in false },
                stop: @escaping () -> Bool = { false }) {
        self.onChannel = onChannel
        self.wantsChannel = wantsChannel
        self.wantsTime = wantsTime
        self.onProgramme = onProgramme
        self.wantsInfo = wantsInfo
        self.stop = stop
    }

    public func parse(_ data: Data) {
        data.withUnsafeBytes { raw in
            let b = raw.bindMemory(to: UInt8.self)
            if let base = b.baseAddress { parse(Page(b: base, n: b.count)) }
        }
    }

    private enum Name { case other, channel, displayName, programme, title, desc, category, episode, icon }

    private func parse(_ start: Page) {
        var p = start
        var capturing = Name.other
        /// O texto do elemento [capturing] (display-name, title ou um detalhe).
        var text: [UInt8] = []
        var channelId: String?
        var names: [String] = []
        /// O canal dos últimos programas (vêm centenas seguidos do mesmo): como está escrito, o texto, e se interessa.
        var lastWritten: UnsafeBufferPointer<UInt8>?
        var lastChannel = ""
        var lastWanted = false
        var inProgramme = false
        var progStart: Int64 = 0
        var progEnd: Int64 = 0
        var title: String?
        // Os detalhes do programa atual (só quando wantsInfo o pediu).
        var info = false
        var desc: String?
        var category: String?
        var episode: String?
        var episodeSystem: String?
        var image: String?
        let rules = GoatShared.EpgInfoRules.shared
        let longest = Int(rules.MAX_DESCRIPTION)
        let short = Int(rules.MAX_SHORT)
        let longestAddress = Int(rules.MAX_URL)
        var nextCheck = 1 << 20

        while p.i < p.n {
            let textStart = p.i
            guard p.toNextTag() else { break }
            if capturing != .other, p.i - 1 > textStart { text.append(contentsOf: p[textStart..<p.i - 1]) }
            if p.i > nextCheck {
                if stop() { return }
                nextCheck = p.i + 1 << 20
            }
            guard p.i < p.n else { break }
            // Comentários, CDATA, <?xml ?> e <!DOCTYPE>.
            if p.b[p.i] == UInt8(ascii: "!") {
                if p.starts("!--") {
                    p.i += 3
                    p.skip("-->")
                } else if p.starts("![CDATA[") {
                    p.i += 8
                    let from = p.i
                    let end = p.skip("]]>")
                    if capturing != .other {
                        // O texto do CDATA conta como texto do elemento, sem entidades.
                        for c in p[from..<end] {
                            text.append(c)
                            if c == UInt8(ascii: "&") { text.append(contentsOf: "amp;".utf8) }
                        }
                    }
                } else {
                    p.skip(">")
                }
                continue
            }
            if p.b[p.i] == UInt8(ascii: "?") {
                p.skip(">")
                continue
            }
            guard p.readTag() else { break }
            let name = p.name()

            if p.closing {
                let got = name != .other && name == capturing ? Self.text(text) : nil
                switch name {
                case .displayName:
                    if let got { names.append(got) }
                case .title:
                    if title == nil, let got { title = got.contains("u00") ? rules.mend(text: got) : got }
                case .desc:
                    if desc == nil, let got { desc = Self.clean(got, limit: longest) ? got : rules.summary(raw: got) }
                case .category:
                    if category == nil, let got { category = Self.clean(got, limit: short) ? got : rules.shortText(raw: got) }
                case .episode:
                    // Um programa pode trazer vários sistemas: o xmltv_ns (que se sabe ler) ganha aos outros.
                    if let got, let read = rules.episode(system: episodeSystem, raw: got),
                       episode == nil || episodeSystem?.lowercased() == "xmltv_ns" {
                        episode = read
                    }
                case .channel:
                    if let id = channelId { onChannel(id, names.filter { !$0.isEmpty }) }
                    channelId = nil
                    names.removeAll()
                    // O canal que acabou de se ler pode mudar a resposta de [wantsChannel].
                    lastWritten = nil
                case .programme:
                    if inProgramme, let t = title, !t.isEmpty {
                        onProgramme(lastChannel, progStart, progEnd, t, info ? EpgInfo.of(summary: desc, category: category, episode: episode, image: image) : nil)
                    }
                    inProgramme = false
                    title = nil
                    info = false
                case .icon, .other:
                    break
                }
                if name == capturing { capturing = .other }
                continue
            }
            // O texto do elemento que agora se abre é para guardar.
            var opened = false
            switch name {
            case .channel:
                channelId = p.selfClosing ? nil : p.attribute("id").map(Self.text)
                names.removeAll()
            case .displayName:
                if channelId != nil, !p.selfClosing { opened = true }
            case .programme:
                title = nil
                info = false
                inProgramme = false
                desc = nil
                category = nil
                episode = nil
                episodeSystem = nil
                image = nil
                if p.selfClosing { break }
                if let from = p.attribute("start").flatMap(Self.parseTime), let to = p.attribute("stop").flatMap(Self.parseTime),
                   to > from, wantsTime(from, to), let written = p.attribute("channel") {
                    if lastWritten.map({ Page.same($0, written) }) != true {
                        lastWritten = written
                        lastChannel = Self.text(written)
                        lastWanted = wantsChannel(lastChannel)
                    }
                    inProgramme = lastWanted
                    progStart = from
                    progEnd = to
                }
                if inProgramme { info = wantsInfo(progStart, progEnd) } else { p.skipProgramme() }
            case .title:
                if inProgramme, title == nil, !p.selfClosing { opened = true }
            case .desc:
                if info, !p.selfClosing, desc == nil { opened = true }
            case .category:
                if info, !p.selfClosing, category == nil { opened = true }
            case .episode:
                // O texto lê-se no fecho; o sistema guarda-se aqui (o xmltv_ns ganha, ver em cima).
                if info, !p.selfClosing, episode == nil || episodeSystem?.lowercased() != "xmltv_ns" {
                    episodeSystem = p.attribute("system").map(Self.written)
                    opened = true
                }
            case .icon:
                if info, image == nil { image = p.attribute("src").flatMap { Self.address($0, limit: longestAddress) ?? rules.image(raw: Self.written($0)) } }
            case .other:
                break
            }
            if opened {
                capturing = name
                text.removeAll(keepingCapacity: true)
            }
        }
    }

    /// O documento e a etiqueta atual, por posições (nada se copia).
    private struct Page {
        let b: UnsafePointer<UInt8>
        let n: Int
        var i = 0
        var closing = false
        var selfClosing = false
        private var nameFrom = 0
        private var nameTo = 0
        private var bodyEnd = 0

        init(b: UnsafePointer<UInt8>, n: Int) {
            self.b = b
            self.n = n
        }

        subscript(_ r: Range<Int>) -> UnsafeBufferPointer<UInt8> { UnsafeBufferPointer(start: b + r.lowerBound, count: r.count) }

        static func same(_ a: UnsafeBufferPointer<UInt8>, _ c: UnsafeBufferPointer<UInt8>) -> Bool {
            a.count == c.count && (a.count == 0 || memcmp(a.baseAddress!, c.baseAddress!, a.count) == 0)
        }

        private func find(_ c: UInt8, _ from: Int, _ to: Int) -> Int? {
            guard from < to, let at = memchr(b + from, Int32(c), to - from) else { return nil }
            return UnsafeRawPointer(at) - UnsafeRawPointer(b)
        }

        func starts(_ s: StaticString, at: Int? = nil) -> Bool {
            let from = at ?? i
            return from + s.utf8CodeUnitCount <= n && memcmp(b + from, s.utf8Start, s.utf8CodeUnitCount) == 0
        }

        /// Avança até depois do próximo '<'; false no fim.
        mutating func toNextTag() -> Bool {
            guard let at = find(UInt8(ascii: "<"), i, n) else { return false }
            i = at + 1
            return true
        }

        /// Avança até depois de [end] (ou até ao fim) e diz onde ele estava.
        @discardableResult
        mutating func skip(_ end: StaticString) -> Int {
            while let at = find(end.utf8Start[0], i, n) {
                if starts(end, at: at) {
                    i = at + end.utf8CodeUnitCount
                    return at
                }
                i = at + 1
            }
            i = n
            return n
        }

        /// Lê a etiqueta depois do '<', até ao primeiro '>' fora de aspas; false se o ficheiro acaba antes.
        mutating func readTag() -> Bool {
            let from = i
            while i < n {
                let c = b[i]
                if c == UInt8(ascii: ">") { break }
                if c == UInt8(ascii: "\"") || c == UInt8(ascii: "'") {
                    guard let end = find(c, i + 1, n) else { return false }
                    i = end
                }
                i += 1
            }
            guard i < n else { return false }
            var end = i
            i += 1
            closing = end > from && b[from] == UInt8(ascii: "/")
            nameFrom = closing ? from + 1 : from
            selfClosing = end > nameFrom && b[end - 1] == UInt8(ascii: "/")
            if selfClosing { end -= 1 }
            while nameFrom < end, isSpace(b[nameFrom]) { nameFrom += 1 }
            nameTo = nameFrom
            while nameTo < end, !isSpace(b[nameTo]) { nameTo += 1 }
            bodyEnd = end
            return true
        }

        func name() -> Name {
            func named(_ s: StaticString) -> Bool { memcmp(b + nameFrom, s.utf8Start, s.utf8CodeUnitCount) == 0 }
            switch nameTo - nameFrom {
            case 4: return named("desc") ? .desc : named("icon") ? .icon : .other
            case 5: return named("title") ? .title : .other
            case 7: return named("channel") ? .channel : .other
            case 8: return named("category") ? .category : .other
            case 9: return named("programme") ? .programme : .other
            case 11: return named("episode-num") ? .episode : .other
            case 12: return named("display-name") ? .displayName : .other
            default: return .other
            }
        }

        /// O que está entre aspas em `wanted="valor"` ou `wanted='valor'`, como está escrito.
        func attribute(_ wanted: StaticString) -> UnsafeBufferPointer<UInt8>? {
            var i = nameTo
            while i < bodyEnd {
                while i < bodyEnd, isSpace(b[i]) { i += 1 }
                let from = i
                while i < bodyEnd, b[i] != UInt8(ascii: "="), !isSpace(b[i]) { i += 1 }
                let to = i
                while i < bodyEnd, isSpace(b[i]) { i += 1 }
                guard i < bodyEnd, b[i] == UInt8(ascii: "=") else {
                    i += 1
                    continue
                }
                i += 1
                while i < bodyEnd, isSpace(b[i]) { i += 1 }
                guard i < bodyEnd, b[i] == UInt8(ascii: "\"") || b[i] == UInt8(ascii: "'") else { continue }
                let end = find(b[i], i + 1, bodyEnd) ?? bodyEnd
                if to - from == wanted.utf8CodeUnitCount, memcmp(b + from, wanted.utf8Start, to - from) == 0 { return self[min(i + 1, end)..<end] }
                i = end + 1
            }
            return nil
        }

        /// Salta o resto de um programa que não interessa: até ao fim dele, ou até ao programa ou canal seguinte.
        mutating func skipProgramme() {
            while toNextTag() {
                guard i < n else { return }
                switch b[i] {
                case UInt8(ascii: "/"):
                    if starts("/programme") { break } else { continue }
                case UInt8(ascii: "p"):
                    if starts("programme") { break } else { continue }
                case UInt8(ascii: "c"):
                    if starts("channel") { break } else { continue }
                case UInt8(ascii: "!"):
                    if starts("!--") {
                        i += 3
                        skip("-->")
                    } else if starts("![CDATA[") {
                        i += 8
                        skip("]]>")
                    }
                    continue
                default:
                    continue
                }
                i -= 1
                return
            }
            i = n
        }
    }

    private static func isSpace(_ c: UInt8) -> Bool { c == 0x20 || c == 0x09 || c == 0x0A || c == 0x0D }

    // MARK: Textos

    /// O texto como está escrito, com as entidades trocadas.
    private static func written(_ b: UnsafeBufferPointer<UInt8>) -> String {
        let s = String(decoding: b, as: UTF8.self)
        return b.contains(UInt8(ascii: "&")) ? decode(s) : s
    }

    /// O mesmo, sem espaços nas pontas.
    private static func text(_ b: UnsafeBufferPointer<UInt8>) -> String {
        if b.contains(UInt8(ascii: "&")) { return decode(String(decoding: b, as: UTF8.self)).trimmed }
        func space(_ c: UInt8) -> Bool { c == 0x20 || (0x09...0x0D).contains(c) }
        var from = 0
        var to = b.count
        while from < to, space(b[from]) { from += 1 }
        while to > from, space(b[to - 1]) { to -= 1 }
        guard from < to else { return "" }
        let s = String(decoding: UnsafeBufferPointer(rebasing: b[from..<to]), as: UTF8.self)
        // Os outros espaços do Unicode são raros: só se procuram quando a ponta não é ASCII.
        return b[from] < 0x80 && b[to - 1] < 0x80 ? s : s.trimmed
    }

    private static func text(_ b: [UInt8]) -> String { b.withUnsafeBufferPointer { text($0) } }

    /// [s] já está como as regras dos detalhes (EpgInfoRules, no núcleo partilhado) o deixavam: até [limit] letras e só com
    /// espaços simples no meio. É quase sempre, e assim não se vai e volta ao Kotlin por cada texto do guia.
    static func clean(_ s: String, limit: Int) -> Bool {
        var s = s
        return s.withUTF8 { b in
            guard let first = b.first, b.count <= limit, first != 0x20, b[b.count - 1] != 0x20 else { return false }
            var before: UInt8 = 0
            for c in b {
                // Os controlos, dois espaços seguidos, e as letras por onde começam os outros espaços do Unicode.
                if c < 0x20 || (c == 0x20 && before == 0x20) || c == 0xC2 || (0xE1...0xE3).contains(c) { return false }
                before = c
            }
            return true
        }
    }

    /// O endereço de uma imagem que já está em ordem (http ou https, sem entidades nem espaços); nil para as regras verem.
    private static func address(_ b: UnsafeBufferPointer<UInt8>, limit: Int) -> String? {
        guard b.count <= limit, b.starts(with: "http://".utf8) || b.starts(with: "https://".utf8),
              !b.contains(where: { $0 <= 0x20 || $0 >= 0x7F || $0 == UInt8(ascii: "&") }) else { return nil }
        return String(decoding: b, as: UTF8.self)
    }

    // MARK: Entidades e datas

    public static func decode(_ s: String) -> String {
        guard s.contains("&") else { return s }
        var out = ""
        out.reserveCapacity(s.count)
        var i = s.startIndex
        while i < s.endIndex {
            let c = s[i]
            if c == "&", let semi = s[i...].firstIndex(of: ";"), s.distance(from: i, to: semi) <= 10 {
                let entity = s[s.index(after: i)..<semi]
                var replacement: String?
                switch entity {
                case "amp": replacement = "&"
                case "lt": replacement = "<"
                case "gt": replacement = ">"
                case "quot": replacement = "\""
                case "apos": replacement = "'"
                default:
                    if entity.hasPrefix("#x") || entity.hasPrefix("#X"), let v = UInt32(entity.dropFirst(2), radix: 16) {
                        replacement = Unicode.Scalar(v).map { String(Character($0)) } ?? ""
                    } else if entity.hasPrefix("#"), let v = UInt32(entity.dropFirst()) {
                        replacement = Unicode.Scalar(v).map { String(Character($0)) } ?? ""
                    }
                }
                if let replacement {
                    out += replacement
                    i = s.index(after: semi)
                    continue
                }
            }
            out.append(c)
            i = s.index(after: i)
        }
        return out
    }


    /// "20261019120000 +0100" → ms desde 1970 (sem fuso, assume-se UTC).
    public static func parseTime(_ raw: String) -> Int64? {
        var raw = raw
        return raw.withUTF8 { parseTime($0) }
    }

    static func parseTime(_ raw: UnsafeBufferPointer<UInt8>) -> Int64? {
        func space(_ c: UInt8) -> Bool { c == 0x20 || c == 0x09 }
        var from = 0
        var to = raw.count
        while from < to, space(raw[from]) { from += 1 }
        while to > from, space(raw[to - 1]) { to -= 1 }
        guard to - from >= 12 else { return nil }
        /// [len] algarismos a partir de [at], ou nil se algum não o for.
        func num(_ at: Int, _ len: Int) -> Int? {
            guard at + len <= to else { return nil }
            var v = 0
            for k in at..<(at + len) {
                guard raw[k] >= 0x30, raw[k] <= 0x39 else { return nil }
                v = v * 10 + Int(raw[k] - 0x30)
            }
            return v
        }
        guard let year = num(from, 4),
              let month = num(from + 4, 2), (1...12).contains(month),
              let day = num(from + 6, 2), (1...31).contains(day),
              let hour = num(from + 8, 2), (0...23).contains(hour),
              let minute = num(from + 10, 2), (0...59).contains(minute) else { return nil }
        let second = num(from + 12, 2) ?? 0
        var offsetMin = 0
        var zone = min(from + 14, to)
        while zone < to, space(raw[zone]) { zone += 1 }
        if to - zone >= 5, raw[zone] == UInt8(ascii: "+") || raw[zone] == UInt8(ascii: "-") {
            guard let hh = num(zone + 1, 2), let mm = num(zone + 3, 2) else { return nil }
            offsetMin = (hh * 60 + mm) * (raw[zone] == UInt8(ascii: "-") ? -1 : 1)
        }
        let days = daysFromCivil(year, month, day)
        return ((days * 86400 + Int64(hour) * 3600 + Int64(minute) * 60 + Int64(second)) - Int64(offsetMin) * 60) * 1000
    }

    /// Dias desde 1970-01-01 (algoritmo de Howard Hinnant).
    private static func daysFromCivil(_ y0: Int, _ m: Int, _ d: Int) -> Int64 {
        let y = m <= 2 ? y0 - 1 : y0
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let doy = (153 * (m > 2 ? m - 3 : m + 9) + 2) / 5 + d - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return Int64(era) * 146_097 + Int64(doe) - 719_468
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
}

/// Guia XMLTV de uma lista, reduzido aos canais dela e a uma janela à volta de agora.
public struct XMLTVGuide: Sendable {
    public let url: String
    public let fetchedAt: Date
    /// id do canal no XMLTV (minúsculas) → programas por ordem.
    public let programmes: PackedProgrammes
    /// Nome normalizado → id, para canais sem `tvg-id` (ou com um que o guia não tem).
    public let names: [String: String]
    /// O nome limpo dos últimos canais pedidos: as listas do ecrã pedem os mesmos a cada momento.
    private let cleaned = RecentValues<String, String>(limit: 256)

    init(url: String, fetchedAt: Date, programmes: PackedProgrammes, names: [String: String]) {
        self.url = url
        self.fetchedAt = fetchedAt
        self.programmes = programmes
        self.names = names
    }

    public func entries(for channel: Channel) -> [EpgEntry] {
        if let id = channel.epgId?.lowercased(), let list = programmes[id] { return list }
        if names.isEmpty { return [] }
        guard let id = names[cleaned.value(channel.name) { Self.normalizeName(channel.name) }] else { return [] }
        return programmes[id] ?? []
    }

    /// Lê o XMLTV guardando só os programas dos [channels] da [window] à volta de agora. [stop]: já não é preciso (o
    /// que se leu até aí não é um guia).
    public static func build(url: String, data: Data, channels: [Channel], window: GuideWindow = .default, now: Int64 = nowMs(),
                             stop: @escaping () -> Bool = { false }) -> XMLTVGuide {
        let from = now - window.beforeMs
        let to = now + window.afterMs
        let wantedIds = Set(channels.lazy.compactMap { $0.epgId?.lowercased() })
        var channelNames = Set(channels.lazy.map { normalizeName($0.name) })
        channelNames.remove("")
        var names: [String: String] = [:]
        var nameIds = Set<String>()
        var programmes = PackedProgrammes.Builder()
        let details = EpgInfoWindow(now: now)
        var current = 0

        XMLTVParser(
            onChannel: { id, displayNames in
                let lower = id.lowercased()
                for n in displayNames {
                    let key = normalizeName(n)
                    if channelNames.contains(key), names[key] == nil {
                        names[key] = lower
                        nameIds.insert(lower)
                    }
                }
            },
            wantsChannel: { id in
                let lower = id.lowercased()
                guard wantedIds.contains(lower) || nameIds.contains(lower) else { return false }
                current = programmes.channel(lower)
                return true
            },
            wantsTime: { start, end in end > from && start < to },
            onProgramme: { _, start, end, title, info in programmes.add(current, title: title, start: start, end: end, info: info) },
            wantsInfo: { details.wants($0, $1, kept: programmes.summaryBytes) },
            stop: stop
        ).parse(data)

        let packed = programmes.finish()
        return XMLTVGuide(url: url, fetchedAt: Date(), programmes: packed, names: names.filter { packed.contains($0.value) })
    }

    /// "PT: RTP 1 HD" → "rtp1": o mesmo canal escrito de formas diferentes na lista e no guia. Sem expressões regulares:
    /// faz-se a todos os canais da lista e do guia (dezenas de milhares).
    public static func normalizeName(_ name: String) -> String {
        var name = name
        // Quase todos os nomes são ASCII; nos outros, primeiro saem os acentos.
        if let done = name.withUTF8({ b in b.contains { $0 >= 0x80 } ? nil : clean(b.map { UInt32((0x41...0x5A).contains($0) ? $0 | 0x20 : $0) }) }) {
            return done
        }
        return clean(name.lowercased().folding(options: .diacriticInsensitive, locale: nil).unicodeScalars.map(\.value))
    }

    private static let quality = Set(["uhd", "fhd", "hd", "sd", "4k", "hevc", "h265", "1080", "1080p", "720", "720p"].map { Array($0.utf8) })

    private static func clean(_ s: [UInt32]) -> String {
        func letter(_ c: UInt32) -> Bool { c >= 0x61 && c <= 0x7A }
        func digit(_ c: UInt32) -> Bool { c >= 0x30 && c <= 0x39 }
        func space(_ c: UInt32) -> Bool { c == 0x20 || (0x09...0x0D).contains(c) || (c >= 0x80 && Unicode.Scalar(c)?.properties.isWhitespace == true) }
        /// Faz parte de uma palavra (as letras de qualquer língua, os algarismos e o "_").
        func word(_ c: UInt32) -> Bool {
            if c < 0x80 { return letter(c) || digit(c) || c == 0x5F }
            guard let p = Unicode.Scalar(c)?.properties else { return false }
            if p.isAlphabetic { return true }
            switch p.generalCategory {
            case .decimalNumber, .nonspacingMark, .spacingMark, .enclosingMark, .connectorPunctuation: return true
            default: return false
            }
        }
        var i = 0
        while i < s.count, space(s[i]) { i += 1 }
        // O prefixo do país ("pt:", "uk |"): duas ou três letras, espaços e dois pontos ou uma barra.
        var j = i
        while j < s.count, j - i < 4, letter(s[j]) { j += 1 }
        if j - i == 2 || j - i == 3 {
            while j < s.count, space(s[j]) { j += 1 }
            if j < s.count, s[j] == 0x3A || s[j] == 0x7C { i = j + 1 }
        }
        // Palavra a palavra: as que dizem a qualidade saem, e das outras ficam as letras e os números.
        var out: [UInt8] = []
        out.reserveCapacity(s.count - i)
        while i < s.count {
            if !word(s[i]) {
                i += 1
                continue
            }
            let from = out.count
            let start = i
            var plain = true
            while i < s.count, word(s[i]) {
                if letter(s[i]) || digit(s[i]) { out.append(UInt8(s[i])) } else { plain = false }
                i += 1
            }
            if plain, (2...5).contains(i - start), quality.contains(Array(out[from...])) { out.removeLast(out.count - from) }
        }
        return String(decoding: out, as: UTF8.self)
    }
}

extension XMLTVGuide: PackedFile {
    func pack(_ out: inout PackedWriter) {
        out.text(url)
        out.count(names.count)
        for (name, id) in names {
            out.text(name)
            out.text(id)
        }
        programmes.pack(&out)
    }

    static func unpack(_ input: inout PackedReader, fetchedAt: Date, file: Data) throws -> XMLTVGuide {
        let url = try input.someText()
        var names: [String: String] = [:]
        for _ in 0..<(try input.count()) {
            let name = try input.someText()
            names[name] = try input.someText()
        }
        return XMLTVGuide(url: url, fetchedAt: fetchedAt, programmes: try PackedProgrammes.unpack(&input, file: file), names: names)
    }

    private struct Old: Decodable {
        let url: String
        let fetchedAt: Date
        let programmes: [String: [EpgEntry]]
        let names: [String: String]
    }

    static func old(_ json: Data) -> XMLTVGuide? {
        guard let o = try? JSONDecoder().decode(Old.self, from: json) else { return nil }
        return XMLTVGuide(url: o.url, fetchedAt: o.fetchedAt, programmes: .of(o.programmes), names: o.names)
    }
}

/// Guia da conta de uma lista (os canais que a pessoa associou a um canal de guia). No XMLTV que o servidor devolve,
/// o id de cada canal já é o channelKey da lista.
public struct AccountGuide: Sendable {
    public let playlistId: String
    public let etag: String?
    public let fetchedAt: Date
    /// channelKey → programas por ordem.
    public let programmes: PackedProgrammes

    public static func parse(playlistId: String, etag: String?, data: Data, window: GuideWindow = .default, now: Int64 = nowMs()) -> AccountGuide {
        let from = now - window.beforeMs
        let to = now + window.afterMs
        var programmes = PackedProgrammes.Builder()
        let details = EpgInfoWindow(now: now)
        var current = 0
        XMLTVParser(
            onChannel: { _, _ in },
            wantsChannel: { id in
                current = programmes.channel(id)
                return true
            },
            wantsTime: { start, end in end > from && start < to },
            onProgramme: { _, start, end, title, info in programmes.add(current, title: title, start: start, end: end, info: info) },
            wantsInfo: { details.wants($0, $1, kept: programmes.summaryBytes) }
        ).parse(data)
        return AccountGuide(playlistId: playlistId, etag: etag, fetchedAt: Date(), programmes: programmes.finish())
    }
}

extension AccountGuide: PackedFile {
    func pack(_ out: inout PackedWriter) {
        out.text(playlistId)
        out.text(etag)
        programmes.pack(&out)
    }

    static func unpack(_ input: inout PackedReader, fetchedAt: Date, file: Data) throws -> AccountGuide {
        let playlistId = try input.someText()
        let etag = try input.text()
        return AccountGuide(playlistId: playlistId, etag: etag, fetchedAt: fetchedAt, programmes: try PackedProgrammes.unpack(&input, file: file))
    }

    private struct Old: Decodable {
        let playlistId: String
        let etag: String?
        let fetchedAt: Date
        let programmes: [String: [EpgEntry]]
    }

    static func old(_ json: Data) -> AccountGuide? {
        guard let o = try? JSONDecoder().decode(Old.self, from: json) else { return nil }
        return AccountGuide(playlistId: o.playlistId, etag: o.etag, fetchedAt: o.fetchedAt, programmes: .of(o.programmes))
    }
}

/// Que programas do guia se guardam à volta de agora: [beforeMs] para trás (o que já passou, para o catch-up) e
/// [afterMs] para a frente. Com centenas de canais, muitos dias pesam na memória, por isso por defeito é pouco
/// (24 h e 36 h); as Definições → Guia deixam alargar. As mesmas opções do Android.
public struct GuideWindow: Equatable, Sendable {
    public let beforeMs: Int64
    public let afterMs: Int64

    public static let pastDefault = 24
    public static let futureDefault = 36
    public static let pastHours = [24, 48, 72, 168]
    public static let futureHours = [36, 72, 168]
    public static let `default` = GuideWindow(pastHours: pastDefault, futureHours: futureDefault)

    public init(pastHours: Int, futureHours: Int) {
        beforeMs = Int64(pastHours) * 3_600_000
        afterMs = Int64(futureHours) * 3_600_000
    }

    public init(_ prefs: Prefs) {
        self.init(pastHours: prefs.epgPastHours, futureHours: prefs.epgFutureHours)
    }
}

/// De que programas de um guia se guardam os detalhes, dentro dos limites de EpgInfoRules (janela à volta de [now] e
/// total de letras das descrições), como o EpgInfoKeeper do Android.
struct EpgInfoWindow {
    private let from: Int64
    private let to: Int64
    private let maxTotal: Int

    init(now: Int64) {
        let rules = GoatShared.EpgInfoRules.shared
        from = now - rules.BEFORE_MS
        to = now + rules.AFTER_MS
        maxTotal = Int(rules.MAX_TOTAL)
    }

    /// [kept]: as letras que já se guardaram.
    func wants(_ startMs: Int64, _ endMs: Int64, kept: Int) -> Bool { kept < maxTotal && endMs > from && startMs < to }
}
