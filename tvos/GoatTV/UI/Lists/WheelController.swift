import GoatCore
import SwiftUI
import UIKit

/// As linhas do guia de um canal ou de uma página das definições, ao lado da imagem do canal: a escolhida fica sempre a meio do ecrã. As teclas são de quem as
/// põe; os movimentos são partilhados com o Android (BesideWheel), e só se pinta o que está à volta da escolhida.
@MainActor
@Observable
final class WheelController {
    /// A linha em que se está.
    private(set) var at = 0
    /// A escolha em que se está, dentro das da linha; -1: na linha.
    var chip = -1

    @ObservationIgnored let stage = ListStage()
    @ObservationIgnored private(set) var rows: [WheelRow] = []
    @ObservationIgnored private let wheel = BesideWheel()
    @ObservationIgnored private let clock = PopClock()
    @ObservationIgnored private var look = BesideLook()
    @ObservationIgnored private var painter: ListPainter?
    @ObservationIgnored private var words: [String: Words] = [:]
    @ObservationIgnored private var tiles: [WheelTile: ListPicture] = [:]
    @ObservationIgnored private var loading: [WheelTile: Task<Void, Never>] = [:]
    @ObservationIgnored private var painting: Task<Void, Never>?
    @ObservationIgnored private var lastMove: (key: MoveCommandDirection, at: Double)?

    /// As palavras de uma linha já pintadas.
    private struct Words {
        let row: WheelRow
        var name: ListPainter.Name?
        var more: ListPicture?
    }

    init() {
        stage.picture = { [weak self] in self?.picture($0) ?? [] }
        clock.tick = { [weak self] in self?.frame($0) ?? false }
    }

    var id: String? { rows.indices.contains(at) ? rows[at].id : nil }

    func fit(_ look: BesideLook) {
        guard look.size.width > 0, look != self.look || painter == nil else { return }
        wheel.fit(wide: look.wide, high: look.high, still: look.still)
        stage.unit = look.unit
        stage.rtl = look.rtl
        self.look = look
        painter = look.painter
        words = [:]
        tiles = [:]
        prepare()
        _ = clock.start()
    }

    /// As linhas; fica-se na mesma se ela ainda lá está. [start]: em qual se começa.
    func set(_ rows: [WheelRow], start: Int, again: Bool = false) {
        guard rows != self.rows || again else { return }
        let here = again ? nil : id, first = self.rows.isEmpty || again
        self.rows = rows
        let to = max(0, here.flatMap { id in rows.firstIndex { $0.id == id } } ?? min(first ? start : at, rows.count - 1))
        if to != at { at = to }
        wheel.jump(to)
        prepare()
        _ = clock.start()
    }

    /// Uma linha para cima ou para baixo; false: já é a última.
    @discardableResult
    func step(_ dy: Int, _ direction: MoveCommandDirection) -> Bool {
        let t = CACurrentMediaTime(), run = lastMove.map { $0.key == direction && t - $0.at < 0.16 } ?? false
        lastMove = (key: direction, at: t)
        guard rows.indices.contains(at + dy) else { return false }
        at += dy
        wheel.to(at, run: run, now: clock.start())
        prepare()
        return true
    }

    func stop() {
        clock.stop()
        painting?.cancel()
        loading.values.forEach { $0.cancel() }
    }

    private func frame(_ now: Double) -> Bool {
        let rests = wheel.rests(now: now)
        stage.show(scene(now), still: rests)
        return !rests
    }

    private func scene(_ now: Double) -> ListScene {
        wheel.scene(rows: rows.count, now: now, tile: { rows[$0].tile != nil }, faint: { rows[$0].faint })
    }

    /// Daqui sai o menu da linha em que se está. [picture]: com a imagem dela.
    func piece(picture: Bool) -> ListStage.Piece? { stage.piece(scene(clock.now), at, picture: picture) }

    // MARK: Pintar

    private func prepare() {
        guard let painter, !rows.isEmpty else { return }
        // Da mais perto para a mais longe.
        var near: [WheelRow] = []
        for d in 0...10 {
            for i in d == 0 ? [at] : [at + d, at - d] where rows.indices.contains(i) { near.append(rows[i]) }
        }
        for row in near { if let tile = row.tile { load(tile, painter) } }
        let missing = near.filter { words[$0.id]?.row != $0 }
        if words.count > 60 {
            let ids = Set(near.map(\.id))
            words = words.filter { ids.contains($0.key) }
        }
        painting?.cancel()
        guard !missing.isEmpty else { return }
        painting = Task {
            let made = await Task.detached(priority: .userInitiated) { missing.map { Self.paint($0, painter) } }.value
            if Task.isCancelled { return }
            for one in made { words[one.row.id] = one }
            _ = clock.start()
        }
    }

    private nonisolated static func paint(_ row: WheelRow, _ painter: ListPainter) -> Words { Words(row: row, name: painter.name(row), more: painter.more(row)) }

    private func words(_ row: WheelRow) -> Words {
        if let known = words[row.id], known.row == row { return known }
        guard let painter else { return Words(row: row) }
        let made = Self.paint(row, painter)
        words[row.id] = made
        return made
    }

    private func load(_ tile: WheelTile, _ painter: ListPainter) {
        guard tiles[tile] == nil, loading[tile] == nil else { return }
        if tiles.count > 80 { tiles.removeAll() }
        let logos = look.logos, size = CGSize(width: BesideSize.tileWidth * BesideSize.largest * look.unit, height: BesideSize.tileHeight * BesideSize.largest * look.unit)
        switch tile {
        // Estes não vêm de lado nenhum: pintam-se já.
        case .sign, .toggle, .colour: tiles[tile] = painter.plate(tile)
        case .logo(let url, let name): keep(tile) { await ListController.tile(logos ? url : nil, name, logos, painter).picture }
        case .picture(let url, let logo, let name):
            keep(tile) {
                guard let image = await PictureStore.load(url, for: size)?.cgImage else { return await ListController.tile(logos ? logo : nil, name, logos, painter).picture }
                return await Task.detached(priority: .userInitiated) { painter.photo(image) }.value
            }
        }
    }

    private func keep(_ tile: WheelTile, _ get: @escaping () async -> ListPicture?) {
        loading[tile] = Task {
            let made = await get()
            loading[tile] = nil
            guard !Task.isCancelled, let made else { return }
            tiles[tile] = made
            _ = clock.start()
        }
    }

    private func picture(_ sprite: SceneSprite) -> [ListStage.Shown] {
        guard rows.indices.contains(sprite.index) else { return [] }
        let row = rows[sprite.index]
        switch sprite.kind {
        case .tile:
            guard let tile = row.tile, let painter else { return [] }
            if tiles[tile] == nil { load(tile, painter) }
            // (O que ainda não chegou é uma placa.)
            guard let picture = tiles[tile] ?? empty(painter) else { return [] }
            return [ListStage.Shown(picture: picture, scale: CGFloat(sprite.scale / BesideSize.largest), anchor: .middle)]
        case .name, .rowName: return words(row).name.map { [ListStage.Shown.name($0, sprite.scale)] } ?? []
        case .more, .rowMore: return words(row).more.map { [ListStage.Shown(picture: $0, anchor: .top)] } ?? []
        default: return []
        }
    }

    private func empty(_ painter: ListPainter) -> ListPicture? {
        let plate = WheelTile.sign("", brand: false)
        if tiles[plate] == nil { tiles[plate] = painter.plate(plate) }
        return tiles[plate]
    }
}
