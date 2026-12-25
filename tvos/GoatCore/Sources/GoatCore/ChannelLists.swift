import Foundation
import GoatShared

/// Um retângulo redondo de uma ListScene, nas medidas do desenho (1280 na largura do ecrã).
public struct SceneBox: Equatable, Sendable {
    public let x, y, width, height, radius: Double

    init(_ box: GoatShared.SceneBox) {
        x = Double(box.x)
        y = Double(box.y)
        width = Double(box.w)
        height = Double(box.h)
        radius = Double(box.r)
    }
}

/// Uma imagem já pintada, e onde fica.
public struct SceneSprite: Sendable {
    /// O que é (os nomes são os do Kotlin, ver SpriteKind).
    public enum Kind: String, CaseIterable, Sendable {
        case tile = "TILE", words = "WORDS", leftWords = "LEFT_WORDS", name = "NAME", more = "MORE", row = "ROW", rowName = "ROW_NAME", rowMore = "ROW_MORE"
        case rowTile = "ROW_TILE", dot = "DOT", button = "BUTTON", caption = "CAPTION", captionMiddle = "CAPTION_MIDDLE", title = "TITLE", hint = "HINT"
    }

    public let kind: Kind
    public let index: Int
    public let x, y, scale, alpha: Double
    /// 0: inteira; senão só o que está dentro de clips[clip - 1].
    public let clip: Int

    /// Pela ordem do Kotlin: em cada frame só se passa o número.
    private static let kinds: [Kind?] = GoatShared.SpriteKind.entries.map { Kind(rawValue: $0.name) }

    init?(_ sprite: GoatShared.Sprite) {
        let ordinal = Int(sprite.kind.ordinal)
        guard Self.kinds.indices.contains(ordinal), let kind = Self.kinds[ordinal] else { return nil }
        self.kind = kind
        index = Int(sprite.index)
        x = Double(sprite.x)
        y = Double(sprite.y)
        scale = Double(sprite.scale)
        alpha = Double(sprite.alpha)
        clip = Int(sprite.clip)
    }

    /// Todos os do Kotlin têm nome aqui (ver os testes).
    static var allKnown: Bool { !kinds.contains(nil) && kinds.count == Kind.allCases.count }
}

/// O que se pinta de uma das listas novas a uma hora (ver ListScene.kt): só números, já por ordem.
public struct ListScene {
    public var alpha = 1.0, shade = 0.0
    public var boxes: [SceneBox] = []
    /// A sombra da segunda forma só se vê daqui para o lado dela.
    public var joinedAt = 0.0
    /// As duas têm a mesma altura e fazem uma sombra só.
    public var folded = false
    /// Os cantos macios entre as duas: o meio do círculo de cima, o raio, o arco (graus) e o meio das formas.
    public var corner: [Double] = []
    public var plate: SceneBox?
    public var plateAlpha = 0.0, capAlpha = 0.0
    public var clips: [SceneBox] = []
    public var sprites: [SceneSprite] = []
    public var picture: SceneBox?
    public var guide: SceneBox?
    public var guideAlpha = 0.0

    public init() {}

    init(_ s: GoatShared.ListScene) {
        alpha = Double(s.alpha)
        shade = Double(s.shade)
        boxes = s.boxes.map(SceneBox.init)
        joinedAt = Double(s.joinedAt)
        folded = s.folded
        corner = s.corner.map(\.doubleValue)
        plate = s.plate.map(SceneBox.init)
        plateAlpha = Double(s.plateAlpha)
        capAlpha = Double(s.capAlpha)
        clips = s.clips.map(SceneBox.init)
        sprites = s.sprites.compactMap(SceneSprite.init)
        picture = s.picture.map(SceneBox.init)
        guide = s.guide.map(SceneBox.init)
        guideAlpha = Double(s.guideAlpha)
    }
}

/// Uma forma preta que uma lista entrega à ilha dos avisos: onde está (medidas do desenho), e o mosaico do canal dentro dela.
public struct FlyingShape: Equatable, Sendable {
    public let left, top, width, height, radius, tileX, tileWidth: Double
}

/// Uma das listas de canais novas ("island", "beside" ou "top"): onde se está, o que cada tecla faz e o que se pinta em cada momento. Tudo o que decide
/// é partilhado com o Android (shared/…/ui/lists/ListDriver.kt); a app só pinta. As horas são em segundos.
public final class ListDriver {
    public enum Action: String, Sendable {
        case none = "NONE", step = "STEP", moved = "MOVED", groups = "GROUPS", guide = "GUIDE", close = "CLOSE", play = "PLAY", pick = "PICK", button = "BUTTON"
        case back = "BACK", favorite = "FAVORITE", options = "OPTIONS"
    }

    public enum Level: String, Sendable {
        case channels = "CHANNELS", groups = "GROUPS", playlists = "PLAYLISTS", options = "OPTIONS"

        fileprivate var shared: GoatShared.ListLevel {
            switch self {
            case .channels: return .channels
            case .groups: return .groups
            case .playlists: return .playlists
            case .options: return .options
            }
        }
    }

    public let style: String
    private let driver: GoatShared.ListDriver

    public init(style: String) {
        self.style = style
        driver = GoatShared.ListDriver(style: style)
    }

    /// A posição da roda, e o canal que lá está (-1: nenhum).
    public var at: Int { Int(driver.at) }
    public var chosen: Int { Int(driver.chosen) }
    public func item(_ at: Int) -> Int { Int(GoatShared.ListWheel.shared.item(at: Int32(clamping: at), count: driver.count)) }
    public var opened: Bool { driver.opened }
    public var guided: Bool { driver.guided }
    public var level: Level { Level(rawValue: driver.level.name) ?? .channels }
    public var row: Int { Int(driver.row) }
    public var footRow: Int { Int(driver.footRow) }
    public var footAt: Int { Int(driver.footAt) }
    public var flies: Bool { driver.flies }

    public func fit(wide: Double, high: Double, guide: Double, text: Double, still: Bool) {
        driver.fit(wide: Float(wide), high: Float(high), guide: Float(guide), text: Float(text), still: still)
    }

    public func said(width: Double, height: Double, now: Double) { driver.said(width: Float(width), height: Float(height), now: now) }

    public func channels(count: Int, playing: Int, keep: Int, now: Double) {
        driver.channels(count: Int32(clamping: count), playing: Int32(clamping: playing), keep: Int32(clamping: keep), now: now)
    }

    public func nowPlaying(_ index: Int) { driver.nowPlaying(index: Int32(clamping: index)) }

    public func words(rows: Int, chosen: Int, foot: [Int], firstButton: Int, now: Double) {
        driver.words(rows: Int32(clamping: rows), chosen: Int32(clamping: chosen), foot: foot.map { KotlinInt(int: Int32(clamping: $0)) },
                     firstButton: Int32(clamping: firstButton), now: now)
    }

    public func open(words: Double, now: Double) { driver.open(words: Float(words), now: now) }
    public func close(now: Double) { driver.close(now: now) }
    public func turn(to level: Level, words: Double, now: Double) { driver.turn(to: level.shared, words: Float(words), now: now) }
    public func guide(_ on: Bool, now: Double) { driver.guide(on: on, now: now) }
    public func choose(now: Double) { driver.choose(now: now) }
    public func gone() { driver.gone() }
    public func tick(now: Double) { driver.tick(now: now) }
    public func rests(now: Double) -> Bool { driver.rests(now: now) }

    public func press(_ dx: Int, _ dy: Int, run: Bool, now: Double) -> Action {
        Action(rawValue: driver.press(dx: Int32(dx), dy: Int32(dy), run: run, now: now).name) ?? .none
    }

    public func step(words: Double, run: Bool, now: Double) { driver.step(words: Float(words), run: run, now: now) }
    public func select() -> Action { Action(rawValue: driver.select().name) ?? .none }

    public func flight(now: Double) -> FlyingShape? {
        let n = driver.flight(now: now).map(\.doubleValue)
        guard n.count == 7 else { return nil }
        return FlyingShape(left: n[0], top: n[1], width: n[2], height: n[3], radius: n[4], tileX: n[5], tileWidth: n[6])
    }

    /// O sítio do guia de um canal, todo aberto.
    public var guidePlace: SceneBox { SceneBox(driver.guidePlace) }

    public func seen(now: Double) -> Bool { driver.seen(now: now) }
    public func scene(now: Double) -> ListScene { ListScene(driver.scene(now: now)) }

    /// As medidas dos mosaicos de cada lista (largura, altura, cantos, e o maior tamanho a que chegam).
    public static func tile(_ style: String) -> (width: Double, height: Double, radius: Double, largest: Double) {
        let n = GoatShared.ListSizes.shared.tile(style: style).map(\.doubleValue)
        return (n[0], n[1], n[2], n[3])
    }

    /// O nome que cresce ("beside"): o tamanho dos que não são o escolhido, e a largura que há para ele com e sem mosaico ao lado.
    public static var smallName: Double { Double(GoatShared.ListSizes.shared.SMALL_NAME) }
    public static var nameWidth: Double { Double(GoatShared.ListSizes.shared.NAME_WIDTH) }
    public static var rowNameWidth: Double { Double(GoatShared.ListSizes.shared.ROW_NAME_WIDTH) }

    /// A largura das palavras: na gota (a maior), na cápsula dos grupos, e na linha da ilha (com a margem do fim).
    public static var dropWords: Double { Double(GoatShared.ListSizes.shared.DROP_WORDS) }
    public static var rowWidth: Double { Double(GoatShared.ListSizes.shared.ROW_WIDTH) }
    public static var lineWidth: Double { Double(GoatShared.ListSizes.shared.LINE_WIDTH) }
    public static var lineEnd: Double { Double(GoatShared.ListSizes.shared.LINE_END) }
}

/// O voo de uma forma de uma lista para o sítio da ilha (shared/…/ui/lists/IslandFlight.kt), nas medidas de quem desenha.
public final class IslandFlight {
    private let flight: GoatShared.IslandFlight

    public init(left: Double, top: Double, width: Double, height: Double, now: Double) {
        flight = GoatShared.IslandFlight(left: Float(left), top: Float(top), width: Float(width), height: Float(height), now: now)
    }

    public func go(centreX: Double, top: Double, width: Double, height: Double, now: Double) {
        flight.go(centreX: Float(centreX), top: Float(top), width: Float(width), height: Float(height), now: now)
    }

    public func centreX(_ now: Double) -> Double { Double(flight.centreX(now: now)) }
    public func centreY(_ now: Double) -> Double { Double(flight.centreY(now: now)) }
    public func width(_ now: Double) -> Double { Double(flight.width(now: now)) }
    public func height(_ now: Double) -> Double { Double(flight.height(now: now)) }
    public func travel(_ from: Double, _ to: Double, _ now: Double) -> Double { Double(flight.travel(from: Float(from), to: Float(to), now: now)) }
    /// Quanto se vê do que a ilha diz.
    public func words(_ now: Double) -> Double { Double(flight.words(now: now)) }
    public func landed(_ now: Double) -> Bool { flight.landed(now: now) }
}

/// A hora dos movimentos: um frame demorado não os faz saltar (shared/…/ui/lists/SteadyTime.kt).
public final class SteadyTime {
    private let steady: GoatShared.SteadyTime

    public init(now: Int64) { steady = GoatShared.SteadyTime(last: now) }

    /// 2: tudo demora o dobro.
    public var scale: Double {
        get { Double(steady.scale) }
        set { steady.scale = Float(newValue) }
    }

    public var time: Double { steady.time }
    public func rest(_ nanos: Int64) { steady.rest(nanos: nanos) }
    public func frame(_ nanos: Int64) -> Double { steady.frame(nanos: nanos) }
}

/// Como se pinta o logótipo de um canal num mosaico (shared/…/ui/theme/LogoTile.kt).
public struct LogoTile: Equatable, Sendable {
    /// Como fica o logótipo: com as cores dele, todo branco ou preto, uma caixa fechada quase a encher o mosaico, ou uma imagem que o cobre.
    public enum Ink: String, Sendable { case own = "OWN", white = "WHITE", black = "BLACK", box = "BOX", cover = "COVER" }

    /// A cor do mosaico (0xRRGGBB), e a parte da imagem com o logótipo (0–1).
    public let color: Int
    public let ink: Ink
    public let left, top, right, bottom: Double

    public static let graphite = Int(GoatShared.LogoTile.companion.GRAPHITE)
    public static let sample = Int(GoatShared.LogoTile.companion.SAMPLE)

    /// Quanto do mosaico o logótipo ocupa no máximo (largura e altura).
    public var room: (width: Double, height: Double) {
        let c = GoatShared.LogoTile.companion
        return ink == .box ? (Double(c.BOX_WIDTH), Double(c.BOX_HEIGHT)) : (Double(c.WIDTH), Double(c.HEIGHT))
    }

    /// Para uma cópia pequena do logótipo ([pixels]: 0xAARRGGBB, sem a cor multiplicada pela transparência); nil: não se vê nada nele.
    public static func of(_ pixels: [UInt32], width: Int, height: Int) -> LogoTile? {
        let array = KotlinIntArray(size: Int32(pixels.count))
        for (i, pixel) in pixels.enumerated() { array.set(index: Int32(i), value: Int32(bitPattern: pixel)) }
        guard let tile = GoatShared.LogoTile.companion.of(pixels: array, width: Int32(width), height: Int32(height)) else { return nil }
        return LogoTile(color: Int(tile.color), ink: Ink(rawValue: tile.ink.name) ?? .own, left: Double(tile.left), top: Double(tile.top),
                        right: Double(tile.right), bottom: Double(tile.bottom))
    }

    /// O que se escreve no mosaico de um canal sem logótipo.
    public static func initials(_ name: String) -> String { GoatShared.LogoTile.companion.initials(name: name) }
}
