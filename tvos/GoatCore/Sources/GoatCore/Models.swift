import Foundation

public enum PlaylistType: String, Codable, Sendable {
    case xtream
    case m3u
    case stalker

    /// O nome curto do tipo.
    public var label: String {
        switch self {
        case .xtream: return "Xtream"
        case .m3u: return "M3U"
        case .stalker: return "Stalker"
        }
    }
}

/// Uma lista de canais da conta (ou desta TV). Os mesmos campos que no GoatTV Android e no site.
public struct Playlist: Codable, Equatable, Sendable, Identifiable {
    public var id: String
    public var type: PlaylistType
    public var name: String
    // Xtream
    public var server: String?
    public var username: String?
    public var password: String?
    // M3U
    public var url: String?
    public var epgUrl: String?
    // Stalker (só sem conta): o portal fica em `server` e o MAC em `username`; sem estes, calculam-se a partir do MAC.
    public var serial: String?
    public var deviceId: String?
    public var deviceId2: String?
    public var signature: String?

    public init(id: String, type: PlaylistType, name: String, server: String? = nil, username: String? = nil,
                password: String? = nil, url: String? = nil, epgUrl: String? = nil, serial: String? = nil,
                deviceId: String? = nil, deviceId2: String? = nil, signature: String? = nil) {
        self.id = id
        self.type = type
        self.name = name
        self.server = server
        self.username = username
        self.password = password
        self.url = url
        self.epgUrl = epgUrl
        self.serial = serial
        self.deviceId = deviceId
        self.deviceId2 = deviceId2
        self.signature = signature
    }

    /// A lista tal como vem da conta (`GET /api/goattv/config`); null se o tipo não for conhecido.
    public init?(account json: JSON) {
        guard let id = json["id"]?.text, !id.isEmpty else { return nil }
        let type: PlaylistType
        switch json["type"]?.string?.lowercased() {
        case "xtream": type = .xtream
        case "m3u": type = .m3u
        default: return nil
        }
        // A conta manda sempre os campos todos ("" nos que não são do tipo): vazio = em falta.
        func field(_ key: String) -> String? {
            guard let s = json[key]?.string?.trimmingCharacters(in: .whitespaces), !s.isEmpty else { return nil }
            return s
        }
        self.init(
            id: id,
            type: type,
            name: field("name") ?? (type == .xtream ? "Xtream" : "M3U"),
            server: field("server"),
            username: field("username"),
            password: json["password"]?.string.flatMap { $0.isEmpty ? nil : $0 },
            url: field("url"),
            epgUrl: field("epg_url")
        )
    }
}

public struct Category: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var id: String
    public var name: String

    public init(id: String, name: String) {
        self.id = id
        self.name = name
    }
}

/// Um canal dentro de uma lista.
///
/// `uid` é a posição na lista (única nesta lista). `key` é o `channelKey` sincronizado com a conta (favoritos,
/// último canal): tem de ser calculado exatamente como no GoatTV Android.
public struct Channel: Codable, Equatable, Hashable, Sendable, Identifiable {
    public var uid: Int
    public var key: String
    public var num: Int
    public var name: String
    public var logo: String?
    public var categoryId: String
    public var streamId: String?
    public var url: String?
    public var userAgent: String?
    public var referrer: String?
    /// Id do canal no guia XMLTV (`tvg-id` / `epg_channel_id`).
    public var epgId: String?
    /// Dias de catch-up que o servidor guarda (0 = sem catch-up).
    public var archiveDays: Int
    /// M3U: o tipo de catch-up (ver M3uCatchup) e o modelo do URL; nil sem catch-up (e nas listas guardadas antes
    /// desta versão, que o ganham na próxima atualização da lista).
    public var catchupType: String?
    public var catchupSource: String?
    /// A lista diz que é rádio (M3U `radio="true"`, Xtream `radio_streams`; ver RadioRules); nil nas listas
    /// guardadas antes desta versão.
    public var radio: Bool?
    /// M3U: cabeçalhos HTTP a mais que a lista pede (`#EXTHTTP`, `|Cookie=…`); nil = nenhum.
    public var headers: [String: String]?
    /// M3U: o DRM do canal (`#KODIPROP`), como no Android (StreamDrm); nil se a lista não disser nada.
    public var drm: StreamDrm?

    public var id: Int { uid }
    /// Está na lista. (O de uma gravação de outra lista, ou que já saiu desta, só tem nome: sem número, guia nem estrela.)
    public var listed: Bool { uid >= 0 }

    public init(uid: Int, key: String, num: Int, name: String, logo: String?, categoryId: String,
                streamId: String? = nil, url: String? = nil, userAgent: String? = nil, referrer: String? = nil,
                epgId: String? = nil, archiveDays: Int = 0, catchupType: String? = nil, catchupSource: String? = nil,
                radio: Bool? = nil, headers: [String: String]? = nil, drm: StreamDrm? = nil) {
        self.uid = uid
        self.key = key
        self.num = num
        self.name = name
        self.logo = logo
        self.categoryId = categoryId
        self.streamId = streamId
        self.url = url
        self.userAgent = userAgent
        self.referrer = referrer
        self.epgId = epgId
        self.archiveDays = archiveDays
        self.catchupType = catchupType
        self.catchupSource = catchupSource
        self.radio = radio
        self.headers = headers
        self.drm = drm
    }
}

/// O DRM de um canal, como a lista o diz (o StreamDrm do núcleo partilhado): o sistema ("clearkey", "widevine",
/// "playready"), as chaves ClearKey (KID → chave, em hexadecimal) e o servidor das licenças.
public struct StreamDrm: Codable, Equatable, Hashable, Sendable {
    public var system: String
    public var keys: [String: String]?
    public var licenseUrl: String?
    public var licenseHeaders: [String: String]?

    public init(system: String, keys: [String: String]? = nil, licenseUrl: String? = nil, licenseHeaders: [String: String]? = nil) {
        self.system = system
        self.keys = keys
        self.licenseUrl = licenseUrl
        self.licenseHeaders = licenseHeaders
    }

    public var isClearKey: Bool { system == "clearkey" }
}

public struct XtreamAccount: Codable, Equatable, Sendable {
    public var maxConnections: Int?
    public var status: String?
    /// `allowed_output_formats` (ex.: só "ts"); vazio = não indicado.
    public var allowedFormats: Set<String>
    /// Fuso do servidor: os pedidos de catch-up usam a hora dele.
    public var timezone: String?
    /// Quando a assinatura acaba (ms), ou nil se o fornecedor não diz. Opcionais: as caches antigas não os têm.
    public var expiresAtMs: Int64? = nil
    public var trial: Bool? = nil
}

/// Os canais de uma lista já descarregados e arrumados por grupo.
public final class PlaylistContent: Codable, Sendable {
    public static let others = "Outros"

    public let playlist: Playlist
    public let categories: [Category]
    /// Os grupos com os nomes do fornecedor: é por eles que se sabe o país, e se é de desporto ou de rádio, mesmo que a pessoa os mostre com outros
    /// (as regras dela, ver ContentView).
    public let listed: [Category]
    public let channels: [Channel]
    public let account: XtreamAccount?
    /// Guia XMLTV: o da conta, o indicado na lista M3U (`x-tvg-url`) ou o `xmltv.php` do Xtream.
    public let guideUrl: String?
    public let fetchedAt: Date

    /// Com "Juntar versões" (ver ContentView): as versões que não se mostram, só abertas como failover. Não vão para a cache.
    public let hidden: [Channel]
    /// A melhor versão de cada canal → as outras (chaves em [hidden]), da melhor para a pior.
    public let variants: [String: [String]]

    public let byCategory: [String: [Channel]]
    /// Com chaves repetidas fica o primeiro canal (como no Android). Também as versões escondidas ([hidden]): um favorito,
    /// o último canal ou um failover que seja uma delas abre-a.
    public let byKey: [String: Channel]
    private let categoryNames: [String: String]
    private let listedNames: [String: String]

    private enum CodingKeys: String, CodingKey {
        case playlist, categories, channels, account, guideUrl, fetchedAt
    }

    public init(playlist: Playlist, categories: [Category], channels: [Channel], account: XtreamAccount? = nil,
                guideUrl: String? = nil, fetchedAt: Date = Date(), hidden: [Channel] = [], variants: [String: [String]] = [:],
                listed: [Category]? = nil) {
        self.playlist = playlist
        // Sem ids repetidos nem os dos grupos especiais (as listas do ecrã usam o id). Vale também para as cópias em cache.
        func usable(_ list: [Category]) -> [Category] {
            var seen = Set<String>()
            return list.filter { !SpecialCategory.isSpecial($0.id) && seen.insert($0.id).inserted }
        }
        self.categories = usable(categories)
        self.listed = listed.map(usable) ?? self.categories
        self.channels = channels
        self.account = account
        self.guideUrl = guideUrl
        self.fetchedAt = fetchedAt
        self.hidden = hidden
        self.variants = variants
        byCategory = Dictionary(grouping: channels, by: \.categoryId)
        var map: [String: Channel] = [:]
        map.reserveCapacity(channels.count + hidden.count)
        for list in [channels, hidden] {
            for ch in list where map[ch.key] == nil { map[ch.key] = ch }
        }
        byKey = map
        categoryNames = Dictionary(categories.map { ($0.id, $0.name) }, uniquingKeysWith: { a, _ in a })
        listedNames = listed.map { Dictionary($0.map { ($0.id, $0.name) }, uniquingKeysWith: { a, _ in a }) } ?? categoryNames
    }

    public convenience init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(
            playlist: try c.decode(Playlist.self, forKey: .playlist),
            categories: try c.decode([Category].self, forKey: .categories),
            channels: try c.decode([Channel].self, forKey: .channels),
            account: try c.decodeIfPresent(XtreamAccount.self, forKey: .account),
            guideUrl: try c.decodeIfPresent(String.self, forKey: .guideUrl),
            fetchedAt: try c.decode(Date.self, forKey: .fetchedAt)
        )
    }

    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(playlist, forKey: .playlist)
        try c.encode(categories, forKey: .categories)
        try c.encode(channels, forKey: .channels)
        try c.encodeIfPresent(account, forKey: .account)
        try c.encodeIfPresent(guideUrl, forKey: .guideUrl)
        try c.encode(fetchedAt, forKey: .fetchedAt)
    }

    public func categoryName(_ id: String) -> String? { categoryNames[id] }

    /// O nome que o fornecedor dá ao grupo (ver [listed]).
    public func listedName(_ id: String) -> String? { listedNames[id] }

    /// A lista acabada de descarregar é a mesma que [o]? (A hora não conta, e uma conta que agora não respondeu também não.)
    public func isSame(as o: PlaylistContent) -> Bool {
        playlist == o.playlist && guideUrl == o.guideUrl && (account == nil || account == o.account)
            && categories == o.categories && channels == o.channels
    }

    /// Agrupa os canais pelas categorias conhecidas; o que sobra vai para "Outros".
    public static func build(playlist: Playlist, categories: [Category], channels: [Channel],
                             account: XtreamAccount? = nil, guideUrl: String?) -> PlaylistContent {
        let known = Set(categories.map(\.id))
        let fixed = channels.map { ch -> Channel in
            if known.contains(ch.categoryId) { return ch }
            var c = ch
            c.categoryId = others
            return c
        }
        let used = Set(fixed.map(\.categoryId))
        var cats = categories.filter { used.contains($0.id) }
        if used.contains(others), !cats.contains(where: { $0.id == others }) {
            cats.append(Category(id: others, name: others))
        }
        let guide = guideUrl?.trimmingCharacters(in: .whitespacesAndNewlines)
        return PlaylistContent(playlist: playlist, categories: cats, channels: fixed, account: account,
                               guideUrl: (guide?.isEmpty ?? true) ? nil : guide)
    }
}

public enum SpecialCategory {
    public static let favorites = "__fav__"
    public static let all = "__all__"
    public static let recent = "__recent__"

    public static func isSpecial(_ id: String) -> Bool { id == favorites || id == all || id == recent }
}

/// O que o guia diz de um programa além do título (XMLTV `desc`, `category`, `episode-num`, `icon`), tudo opcional.
/// Só os programas perto de agora o têm (as regras são as do Android: EpgInfoRules no código partilhado).
public struct EpgInfo: Codable, Equatable, Hashable, Sendable {
    /// A descrição (`desc`).
    public var summary: String?
    public var category: String?
    /// Já escrito para mostrar: "S2 E5" (ou como o fornecedor o escreve).
    public var episode: String?
    public var image: String?

    public init(summary: String? = nil, category: String? = nil, episode: String? = nil, image: String? = nil) {
        self.summary = summary
        self.category = category
        self.episode = episode
        self.image = image
    }

    /// "S2 E5 · Drama": a linha por baixo do título (nil se não há nada).
    public var line: String? {
        let parts = [episode, category].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    /// Os detalhes, ou nil se não houver nenhum (assim um programa sem nada não gasta memória).
    public static func of(summary: String?, category: String?, episode: String?, image: String?) -> EpgInfo? {
        if summary == nil, category == nil, episode == nil, image == nil { return nil }
        return EpgInfo(summary: summary, category: category, episode: episode, image: image)
    }
}

/// Um programa do guia, com as horas em milissegundos desde 1970.
public struct EpgEntry: Codable, Equatable, Hashable, Sendable {
    public var title: String
    public var startMs: Int64
    public var endMs: Int64
    /// Os detalhes do programa, se o guia os tiver (opcional: as caches antigas não os têm).
    public var info: EpgInfo?

    public init(title: String, startMs: Int64, endMs: Int64, info: EpgInfo? = nil) {
        self.title = title
        self.startMs = startMs
        self.endMs = endMs
        self.info = info
    }

    public func progress(now: Int64) -> Double {
        guard endMs > startMs else { return 0 }
        return min(1, max(0, Double(now - startMs) / Double(endMs - startMs)))
    }

    public func isOn(at now: Int64) -> Bool { startMs <= now && endMs > now }

    public var start: Date { Date(timeIntervalSince1970: Double(startMs) / 1000) }
    public var end: Date { Date(timeIntervalSince1970: Double(endMs) / 1000) }
}

public enum StreamFormat {
    public static let ts = "ts"
    public static let hls = "m3u8"
    /// MPEG-DASH (.mpd): lido pelo mesmo leitor do HLS.
    public static let dash = "mpd"
}

public func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

/// Outro nome para [Category]: nas apps Apple, `Category` também é um tipo do Objective-C.
public typealias ChannelGroup = Category
