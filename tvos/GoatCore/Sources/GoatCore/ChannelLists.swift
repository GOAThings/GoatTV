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
        case tile = "TILE", name = "NAME", more = "MORE", rowName = "ROW_NAME", rowMore = "ROW_MORE"
        case shortcut = "SHORTCUT", shortcutName = "SHORTCUT_NAME", own = "OWN", title = "TITLE", hint = "HINT"
    }

    public let kind: Kind
    public let index: Int
    /// [scale]: o tamanho ou, num nome e num atalho, quanto ele é o escolhido (0 a 1).
    public let x, y, scale, alpha: Double

    /// Pela ordem do Kotlin: em cada frame só se passa o número.
    private static let kinds: [Kind?] = GoatShared.SpriteKind.entries.map { Kind(rawValue: $0.name) }

    init?(_ sprite: GoatShared.Sprite) {
        let ordinal = Int(sprite.kind.ordinal)
        guard Self.kinds.indices.contains(ordinal), let kind = Self.kinds[ordinal] else { return nil }
        self.init(kind, Int(sprite.index), Double(sprite.x), Double(sprite.y), Double(sprite.alpha), scale: Double(sprite.scale))
    }

    init(_ kind: Kind, _ index: Int, _ x: Double, _ y: Double, _ alpha: Double, scale: Double = 1) {
        (self.kind, self.index, self.x, self.y, self.scale, self.alpha) = (kind, index, x, y, scale, alpha)
    }

    /// Todos os do Kotlin têm nome aqui (ver os testes).
    static var allKnown: Bool { !kinds.contains(nil) && kinds.count == Kind.allCases.count }
}

/// O que se pinta da lista ao lado da imagem a uma hora (ver ListScene.kt): só números, já por ordem.
public struct ListScene {
    public var alpha = 1.0
    public var sprites: [SceneSprite] = []
    /// Onde está a imagem do canal; nil: em todo o ecrã.
    public var picture: SceneBox?
    /// Quanto se vê da cor à volta da lista, e do que se diz por baixo da imagem.
    public var around = 0.0, under = 0.0
    /// Quanto o guia de um canal ainda está para o lado do sítio dele, e quanto se vê.
    public var guideX = 0.0, guideAlpha = 0.0

    public init() {}

    /// Só as linhas de uma página ([BesideWheel]).
    public init(sprites: [SceneSprite]) { self.sprites = sprites }

    init(_ s: GoatShared.ListScene) {
        alpha = Double(s.alpha)
        sprites = s.sprites.compactMap(SceneSprite.init)
        picture = s.picture.map(SceneBox.init)
        around = Double(s.around)
        under = Double(s.under)
        guideX = Double(s.guideX)
        guideAlpha = Double(s.guideAlpha)
    }
}

/// As medidas do tema "ao lado da imagem" (shared/…/ui/lists/Beside.kt), nas do desenho.
public enum BesideSize {
    private static let lines = GoatShared.BesideLines.companion

    /// A imagem do canal: onde começa.
    public static let left = Double(lines.LEFT)
    /// O mosaico de uma linha, e o maior tamanho a que chega.
    public static let tileLeft = Double(lines.TILE_LEFT), tileWidth = Double(lines.TILE_WIDTH), tileHeight = Double(lines.TILE_HEIGHT), tileRadius = Double(lines.TILE_RADIUS)
    public static let largest = Double(lines.LARGE)
    /// O nome: o tamanho dos que não são o escolhido, e a largura que há para ele com e sem mosaico ao lado.
    public static let smallName = Double(lines.SMALL), nameLeft = Double(lines.NAME_LEFT), nameWidth = Double(lines.NAME_WIDTH)
    public static let rowNameWidth = nameWidth + nameLeft - tileLeft
    /// As imagens dos programas por baixo da do canal: quantas, e o espaço entre elas.
    public static let cards = Int(lines.CARDS), cardGap = Double(lines.CARD_GAP)
    /// Um atalho: o lado do círculo, e a largura que há para o nome.
    public static let shortcutSide = Double(GoatShared.Beside.companion.SHORTCUT_SIDE), shortcutWidth = Double(GoatShared.Beside.companion.SHORTCUT_WIDTH)
}

/// O sítio da imagem do canal num ecrã destas medidas: a largura dela, e onde começam por baixo as imagens dos programas e as palavras.
public struct BesidePicture: Equatable, Sendable {
    public let width, cardsTop, wordsTop: Double

    public init(wide: Double, high: Double) {
        let lines = GoatShared.BesideWheel()
        lines.wide = Float(wide)
        lines.screen = Float(high)
        width = Double(lines.pictureWide)
        cardsTop = Double(lines.cardsTop)
        wordsTop = Double(lines.wordsTop)
    }
}

/// A cor de um canal à volta da lista (uma opção do tema): de quanto se vê dela a meio da margem até onde chega.
public enum BesideGlow {
    public static let strength = Double(GoatShared.BesideGlow.shared.STRENGTH), wide = Double(GoatShared.BesideGlow.shared.WIDE)

    /// Da cor de um mosaico para a que se pinta (0xRRGGBB).
    public static func of(_ tile: Int) -> Int { Int(GoatShared.BesideGlow.shared.of(tile: Int32(tile))) }
}

/// Os canais, os grupos e os atalhos ao lado da imagem do canal: onde se está, o que cada tecla faz e o que se pinta em cada momento. Tudo o que decide é
/// partilhado com o Android (shared/…/ui/lists/ListDriver.kt); a app só pinta. As horas são em segundos.
public final class ListDriver {
    public enum Action: String, CaseIterable, Sendable {
        case none = "NONE", step = "STEP", moved = "MOVED", groups = "GROUPS", guide = "GUIDE", close = "CLOSE", play = "PLAY", pick = "PICK", shortcut = "SHORTCUT"
        case back = "BACK", favorite = "FAVORITE", options = "OPTIONS"

        static var allKnown: Bool { Set(GoatShared.ListAction.entries.map(\.name)) == Set(allCases.map(\.rawValue)) }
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

    private let driver = GoatShared.ListDriver()

    public init() {}

    /// A posição da roda, e o canal que lá está (-1: nenhum).
    public var at: Int { Int(driver.at) }
    public var chosen: Int { Int(driver.chosen) }
    public func item(_ at: Int) -> Int { Int(GoatShared.ListWheel.shared.item(at: Int32(clamping: at), count: driver.count)) }
    public var opened: Bool { driver.opened }
    public var guided: Bool { driver.guided }
    public var level: Level { Level(rawValue: driver.level.name) ?? .channels }
    public var row: Int { Int(driver.row) }
    /// Está-se nos atalhos, e em qual.
    public var inShortcuts: Bool { driver.inShortcuts }
    public var pick: Int { Int(driver.pick) }

    public func fit(wide: Double, high: Double, still: Bool) { driver.fit(wide: Float(wide), high: Float(high), still: still) }

    public func channels(count: Int, playing: Int, keep: Int) {
        driver.channels(count: Int32(clamping: count), playing: Int32(clamping: playing), keep: Int32(clamping: keep))
    }

    public func nowPlaying(_ index: Int) { driver.nowPlaying(index: Int32(clamping: index)) }
    public func words(rows: Int, chosen: Int, now: Double) { driver.words(rows: Int32(clamping: rows), chosen: Int32(clamping: chosen), now: now) }

    /// Os atalhos: quantos, onde começam os escolhidos nas definições, e o que é escolhido ao chegar.
    public func shortcuts(count: Int, own: Int, home: Int) { driver.shortcuts(count: Int32(clamping: count), own: Int32(clamping: own), home: Int32(clamping: home)) }

    public func open(now: Double) { driver.open(now: now) }
    public func close(now: Double) { driver.close(now: now) }
    /// A imagem fica ao lado também sem a lista (com as definições abertas).
    public func keep(_ on: Bool, now: Double) { driver.keep(on: on, now: now) }
    public func turn(to level: Level, now: Double) { driver.turn(to: level.shared, now: now) }
    public func guide(_ on: Bool, now: Double) { driver.guide(on: on, now: now) }
    public func choose(now: Double) { driver.choose(now: now) }
    public func rests(now: Double) -> Bool { driver.rests(now: now) }

    public func press(_ dx: Int, _ dy: Int, run: Bool, now: Double) -> Action {
        Action(rawValue: driver.press(dx: Int32(dx), dy: Int32(dy), run: run, now: now).name) ?? .none
    }

    public func step(run: Bool, now: Double) { driver.step(run: run, now: now) }
    public func select() -> Action { Action(rawValue: driver.select().name) ?? .none }

    public func seen(now: Double) -> Bool { driver.seen(now: now) }
    public func scene(now: Double) -> ListScene { ListScene(driver.scene(now: now)) }
}

/// As linhas do guia de um canal ou de uma página das definições, no mesmo desenho e com os mesmos movimentos (shared/…/ui/lists/Beside.kt).
public final class BesideWheel {
    private let wheel = GoatShared.BesideWheel()

    public init() {}

    public func fit(wide: Double, high: Double, still: Bool) {
        wheel.wide = Float(wide)
        wheel.screen = Float(high)
        wheel.still = still
    }

    public func jump(_ index: Int) { wheel.jump(index: Int32(clamping: index)) }
    public func to(_ index: Int, run: Bool, now: Double) { wheel.to(index: Int32(clamping: index), now: now, run: run) }
    public func rests(now: Double) -> Bool { wheel.rests(now: now) }

    /// O que se vê de [rows] linhas a esta hora. [tile]: a linha tem mosaico; [faint]: vê-se menos (já passou, ou não se pode escolher).
    public func scene(rows: Int, now: Double, tile: (Int) -> Bool, faint: (Int) -> Bool) -> ListScene {
        let at = wheel.position(now: now), reach = GoatShared.BesideLines.companion.REACH
        var sprites: [SceneSprite] = []
        for i in Int((at - reach).rounded(.up))...Int((at + reach).rounded(.down)) where i >= 0 && i < rows {
            let d = Float(i) - at, alpha = Double(wheel.edge(d: d)) * (faint(i) ? 0.6 : 1)
            guard alpha >= 0.01 else { continue }
            let plate = tile(i), left = plate ? BesideSize.nameLeft : BesideSize.tileLeft, more = alpha * Double(wheel.moreAlpha(d: d))
            if plate {
                sprites.append(SceneSprite(.tile, i, BesideSize.tileLeft + BesideSize.tileWidth / 2, Double(wheel.rowY(d: d)), alpha * Double(wheel.tileAlpha(d: d)),
                                           scale: Double(wheel.tileScale(d: d))))
            }
            sprites.append(SceneSprite(plate ? .name : .rowName, i, left, Double(wheel.nameY(d: d)), alpha * Double(wheel.nameAlpha(d: d)), scale: Double(wheel.near(d: d))))
            if more >= 0.01 { sprites.append(SceneSprite(plate ? .more : .rowMore, i, left + 1, Double(wheel.moreY(d: d)), more)) }
        }
        return ListScene(sprites: sprites)
    }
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
