import GoatCore
import SwiftUI
import UIKit

/// A lista ao lado da imagem do canal: junta os canais, os grupos, os atalhos e os mosaicos já pintados, e diz à ListStage o que mostrar em cada frame. Onde
/// se está, as teclas e os movimentos são partilhados com o Android (ListDriver).
///
/// Tudo se prepara antes de a lista ser precisa (ver [prepare]): a tecla só põe as coisas a mexer.
@MainActor
@Observable
final class ListController {
    /// O que uma tecla pede ao leitor.
    enum Order {
        case groups, close, back
        case play(Channel)
        case guide(Channel)
        case pick(ListRow)
        case shortcut(ListShortcut)
    }

    /// Em que se está: é o que se mostra por baixo da imagem.
    enum Spot: Equatable {
        case channel(Channel), group(String), shortcut(ListShortcut)

        static func == (a: Spot, b: Spot) -> Bool {
            switch (a, b) {
            case (.channel(let a), .channel(let b)): return a.uid == b.uid
            case (.group(let a), .group(let b)): return a == b
            case (.shortcut(let a), .shortcut(let b)): return a == b
            default: return false
            }
        }

        var shortcut: ListShortcut? {
            if case .shortcut(let it) = self { return it }
            return nil
        }
    }

    private(set) var spot: Spot?
    /// Quanto se vê do que está por baixo da imagem; e do guia de um canal, e quanto ele ainda está para o lado (medidas do desenho).
    private(set) var under = 0.0
    private(set) var guideAlpha = 0.0
    private(set) var guideX = 0.0
    /// Vê-se alguma coisa (também enquanto se fecha, e com as definições abertas).
    private(set) var shown = false
    /// Muda quando tudo pára: quem diz em que canal se está (o menu do OK a manter, o VoiceOver) volta a perguntar.
    private(set) var rested = 0

    @ObservationIgnored let driver = ListDriver()
    @ObservationIgnored let stage = ListStage()

    // O que o ecrã dá.
    @ObservationIgnored var textOf: (Channel) -> ListChannelText = { ListChannelText(name: $0.name) }
    @ObservationIgnored var logoOf: (Channel) -> URL? = { _ in nil }
    /// Onde fica a imagem do canal; nil: em todo o ecrã.
    @ObservationIgnored var onPicture: (CGRect?) -> Void = { _ in }

    @ObservationIgnored private(set) var channels: [Channel] = []
    @ObservationIgnored private(set) var rows: [ListRow] = []
    @ObservationIgnored private var shortcuts: [ListShortcut] = []
    @ObservationIgnored private var heading: String?
    @ObservationIgnored private var hint: String?
    /// O título dos atalhos escolhidos nas definições.
    @ObservationIgnored private var own = ""
    @ObservationIgnored private var playing: Channel?

    @ObservationIgnored private var look = BesideLook()
    @ObservationIgnored private var painter: ListPainter?
    @ObservationIgnored private var painted: [Int: Words] = [:]
    @ObservationIgnored private var tiles: [String: ListPainter.Tile] = [:]
    @ObservationIgnored private var badges: [String: ListPicture] = [:]
    @ObservationIgnored private var loading: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var things: [String: ListPicture?] = [:]
    @ObservationIgnored private var names: [String: ListPainter.Name?] = [:]
    @ObservationIgnored private var painting: Task<Void, Never>?

    @ObservationIgnored private let clock = PopClock()
    /// Escolheu-se um canal, e a lista só começa a sair daqui a uns frames: os que a mudança de canal ainda leva a compor.
    @ObservationIgnored private var late: Int?
    @ObservationIgnored private var lastMove: (key: MoveCommandDirection, at: Double)?

    /// À volta da lista vê-se a cor do canal; a que lá está, e a que vem aí.
    @ObservationIgnored private var glowing = false
    @ObservationIgnored private var tinted: Int?
    @ObservationIgnored private var tinting: Task<Void, Never>?

    /// As palavras de um canal já pintadas.
    private struct Words {
        let info: ListChannelText
        var name: ListPainter.Name?
        var more: ListPicture?
    }

    init() {
        stage.picture = { [weak self] in self?.picture($0) ?? [] }
        clock.tick = { [weak self] in self?.frame($0) ?? false }
    }

    // MARK: O que se mostra

    func fit(_ look: BesideLook) {
        guard look.size.width > 0, look != self.look || painter == nil else { return }
        driver.fit(wide: look.wide, high: look.high, still: look.still)
        stage.unit = look.unit
        stage.rtl = look.rtl
        var old = self.look
        self.look = look
        // (Pintar só depende do resto.)
        (old.size, old.still) = (look.size, look.still)
        guard painter == nil || old != look else { return repaint() }
        painter = look.painter
        painted = [:]
        things = [:]
        names = [:]
        tiles = [:]
        badges = [:]
        let round = ListStage.round * look.unit
        Task {
            stage.use(corner: await Task.detached(priority: .userInitiated) { ListPainter.corner(round) }.value)
            repaint()
        }
        prepare()
        prepareRows()
    }

    /// Os canais do grupo, e o que está a dar. Aberta, fica no canal onde estava; por abrir, no que está a dar.
    func set(channels: [Channel], playing: Channel?) {
        let same = self.channels.count == channels.count && self.channels.first?.uid == channels.first?.uid && self.channels.last?.uid == channels.last?.uid
        let here = driver.opened ? chosen : nil
        self.channels = channels
        self.playing = playing
        let index = playing.flatMap { place(of: $0) } ?? -1
        if same, driver.opened {
            driver.nowPlaying(index)
        } else {
            driver.channels(count: channels.count, playing: index, keep: here.flatMap { place(of: $0) } ?? max(0, index))
            if shown { _ = clock.start() }
        }
        mark()
        prepare()
    }

    /// Os grupos (ou as listas de canais).
    func set(rows: [ListRow], chosen: Int, heading: String?, hint: String?) {
        let same = rows == self.rows && self.heading == heading
        self.rows = rows
        self.heading = heading
        self.hint = hint
        guard !same else { return }
        names = names.filter { $0.key.hasPrefix("shortcut:") }
        things = things.filter { !$0.key.hasPrefix("row") }
        driver.words(rows: rows.count, chosen: chosen, now: shown ? clock.start() : clock.now)
        mark()
        prepareRows()
    }

    /// Os atalhos: os da app e, a partir de [own], os escolhidos nas definições. Chega-se a eles já em cima de [home].
    func set(shortcuts: [ListShortcut], own: Int, home: Int, title: String) {
        guard shortcuts != self.shortcuts || title != self.own else { return }
        self.shortcuts = shortcuts
        self.own = title
        things["own"] = nil
        driver.shortcuts(count: shortcuts.count, own: own, home: home)
        mark()
        prepareRows()
        repaint()
    }

    private func place(of channel: Channel) -> Int? {
        if channels.indices.contains(channel.num - 1), channels[channel.num - 1].uid == channel.uid { return channel.num - 1 }
        return channels.firstIndex { $0.uid == channel.uid }
    }

    /// O canal na posição [at] da roda.
    private func channel(at: Int) -> Channel? {
        let i = driver.item(at)
        return channels.indices.contains(i) ? channels[i] : nil
    }

    var chosen: Channel? { channel(at: driver.at) }

    /// A linha de palavras, e o atalho, em que se está.
    var row: ListRow? { rows.indices.contains(driver.row) ? rows[driver.row] : nil }
    private var shortcut: ListShortcut? { shortcuts.indices.contains(driver.pick) ? shortcuts[driver.pick] : nil }

    /// Diz a quem mostra o que está por baixo da imagem em que se está agora. (A fechar-se, fica o que lá estava.)
    private func mark() {
        tint()
        guard driver.opened else { return }
        let now: Spot?
        switch driver.level {
        case .channels: now = chosen.map(Spot.channel)
        case .groups: now = driver.inShortcuts ? shortcut.map(Spot.shortcut) : row.map { Spot.group($0.id) }
        default: now = nil
        }
        if spot != now { spot = now }
    }

    // MARK: Abrir e fechar

    func open() {
        late = nil
        shown = true
        driver.open(now: clock.start())
        mark()
        prepare()
    }

    func close() {
        guard late == nil else { return }
        driver.close(now: clock.start())
        tint()
    }

    /// A imagem fica ao lado também sem a lista: as definições (ou as gravações) estão abertas.
    func keep(_ on: Bool) {
        if on { shown = true }
        driver.keep(on, now: clock.start())
        tint()
    }

    /// Dos canais para as palavras, entre elas, ou de volta.
    func turn(to level: ListDriver.Level) {
        guard driver.opened, driver.level != level else { return }
        driver.turn(to: level, now: clock.start())
        mark()
    }

    func guide(_ on: Bool) {
        guard driver.guided != on else { return }
        driver.guide(on, now: clock.start())
    }

    // MARK: As teclas

    /// Uma seta. Diz o que o leitor tem de fazer, se for com ele.
    func move(_ direction: MoveCommandDirection) -> Order? {
        guard driver.opened, !driver.guided, late == nil, let step = Self.step(direction, rtl: look.rtl) else { return nil }
        let run = isRun(direction), now = clock.start()
        switch driver.press(step.dx, step.dy, run: run, now: now) {
        case .step:
            driver.step(run: run, now: now)
            mark()
            prepare()
            return nil
        case .moved:
            mark()
            prepareRows()
            return nil
        case .groups: return .groups
        case .guide: return chosen.map(Order.guide)
        case .close: return .close
        case .pick: return row.map(Order.pick)
        case .back: return .back
        default: return nil
        }
    }

    /// Uma seta em posições: para a frente é para onde se lê.
    static func step(_ direction: MoveCommandDirection, rtl: Bool) -> (dx: Int, dy: Int)? {
        switch direction {
        case .left: return (rtl ? 1 : -1, 0)
        case .right: return (rtl ? -1 : 1, 0)
        case .up: return (0, -1)
        case .down: return (0, 1)
        @unknown default: return nil
        }
    }

    /// Com a tecla carregada (ou a deslizar depressa) as setas vêm seguidas.
    private func isRun(_ direction: MoveCommandDirection) -> Bool {
        let t = CACurrentMediaTime(), run = lastMove.map { $0.key == direction && t - $0.at < 0.16 } ?? false
        lastMove = (key: direction, at: t)
        return run
    }

    /// OK.
    func select() -> Order? {
        guard driver.opened, !driver.guided, late == nil else { return nil }
        switch driver.select() {
        case .play: return chosen.map(Order.play)
        case .pick: return row.map(Order.pick)
        case .shortcut: return shortcut.map(Order.shortcut)
        default: return nil
        }
    }

    /// Escolheu-se um canal: a lista sai com ele. (Mudar de canal refaz o ecrã do leitor nos dois frames seguintes: só começa a sair a seguir, já com o que
    /// devia ter andado.)
    func choose() {
        late = 2
        _ = clock.start()
    }

    // MARK: A hora

    /// O leitor saiu do ecrã, ou o tema é outro.
    func stop() {
        clock.stop()
        painting?.cancel()
        tinting?.cancel()
        loading.values.forEach { $0.cancel() }
    }

    /// Um frame; false: já nada se mexe.
    private func frame(_ now: Double) -> Bool {
        if let frames = late {
            late = frames > 0 ? frames - 1 : nil
            if frames > 0 { return true }
            driver.choose(now: now - 2.0 / 60)
        }
        let rests = driver.rests(now: now)
        paint(still: rests)
        guard rests else { return true }
        rested += 1
        if shown, !driver.seen(now: now) { shown = false }
        return false
    }

    /// Mostra a lista como ela está agora.
    private func paint(still: Bool) {
        let scene = driver.scene(now: clock.now)
        // Tudo junto para o ecrã: a imagem do canal ia sozinha no fim desta volta da app e, com ela ocupada, chegava uns frames depois dos cantos dela.
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        stage.show(scene, still: still)
        onPicture(scene.picture.map(stage.place))
        CATransaction.commit()
        if under != scene.under { under = scene.under }
        if guideAlpha != scene.guideAlpha { guideAlpha = scene.guideAlpha }
        if guideX != scene.guideX { guideX = scene.guideX }
    }

    /// Chegou uma imagem com a lista parada.
    private func repaint() {
        guard shown else { return }
        _ = clock.start()
    }

    // MARK: A cor à volta da lista

    /// A cor do canal em que se está (nos grupos e nas definições, a do que está a dar) em vez de só preto.
    func glow(_ on: Bool) {
        guard glowing != on else { return }
        glowing = on
        if !on {
            tinting?.cancel()
            tinted = nil
            stage.tint(nil)
        } else {
            prepare()
            tint()
        }
    }

    /// Muda quando se pára num canal.
    private func tint() {
        tinting?.cancel()
        guard glowing, let channel = driver.opened && driver.level == .channels ? chosen ?? playing : playing, let colour = tiles[key(channel)]?.color, colour != tinted else { return }
        tinting = Task {
            try? await Task.sleep(for: .milliseconds(180))
            guard !Task.isCancelled else { return }
            tinted = colour
            stage.tint(BesideGlow.of(colour))
        }
    }

    // MARK: Preparar

    /// Pinta, fora da thread principal, as palavras e os mosaicos dos canais à volta do escolhido.
    private func prepare() {
        guard let painter else { return }
        var near: [Channel] = []
        var seen = Set<Int>()
        for d in 0...12 {
            for at in d == 0 ? [driver.at] : [driver.at + d, driver.at - d] {
                if let channel = self.channel(at: at), seen.insert(channel.uid).inserted { near.append(channel) }
            }
        }
        for channel in near { load(channel, painter) }
        if glowing, let playing { load(playing, painter) }
        // (As contas do guia são desta thread; medir e pintar não.)
        let missing = near.prefix(17).compactMap { channel -> (Int, ListChannelText)? in
            let info = textOf(channel)
            return painted[channel.uid]?.info == info ? nil : (channel.uid, info)
        }
        painted = painted.filter { seen.contains($0.key) }
        painting?.cancel()
        guard !missing.isEmpty else { return }
        painting = Task {
            for (uid, info) in missing {
                let words = await Task.detached(priority: .userInitiated) { Self.paint(info, painter) }.value
                if Task.isCancelled { return }
                painted[uid] = words
            }
            repaint()
        }
    }

    private nonisolated static func paint(_ info: ListChannelText, _ painter: ListPainter) -> Words { Words(info: info, name: painter.name(info), more: painter.more(info)) }

    /// As palavras de [channel]; as que ainda não estão pintadas (a correr muito) pintam-se já.
    private func words(_ channel: Channel) -> Words {
        if let known = painted[channel.uid] { return known }
        let info = textOf(channel)
        guard let painter else { return Words(info: info) }
        let made = Self.paint(info, painter)
        painted[channel.uid] = made
        return made
    }

    private func key(_ channel: Channel) -> String {
        (look.logos ? logoOf(channel)?.absoluteString : nil) ?? "\u{0}\(channel.name)"
    }

    /// O mosaico de um canal, se já está pintado.
    func tile(_ channel: Channel) -> ListPicture? { tiles[key(channel)]?.picture }

    private func load(_ channel: Channel, _ painter: ListPainter) {
        let key = self.key(channel), url = look.logos ? logoOf(channel) : nil, name = channel.name, logos = look.logos
        guard tiles[key] == nil, loading[key] == nil else { return }
        if tiles.count > 64 { tiles.removeAll() }
        loading[key] = Task {
            let tile = await Self.tile(url, name, logos, painter)
            loading[key] = nil
            if Task.isCancelled { return }
            tiles[key] = tile
            tint()
            repaint()
        }
    }

    /// Vai buscar o logótipo de um canal e pinta o mosaico dele.
    static func tile(_ url: URL?, _ name: String, _ logos: Bool, _ painter: ListPainter, _ shape: ListPainter.Shape = ListPainter.Shape()) async -> ListPainter.Tile {
        var data: Data?
        if let url { data = try? await URLSession.shared.data(from: url).0 }
        return await Task.detached(priority: .userInitiated) { [data] in
            painter.tile(shape, logo: data.flatMap { UIImage(data: $0)?.cgImage }, name: name, logos: logos)
        }.value
    }

    /// O mosaico pequeno de um canal, para um canto da imagem do programa dele.
    func badge(_ channel: Channel) async -> ListPicture? {
        let key = self.key(channel)
        if let known = badges[key] { return known }
        guard let painter else { return nil }
        let made = await Self.tile(look.logos ? logoOf(channel) : nil, channel.name, look.logos, painter, .badge).picture
        if badges.count > 40 { badges.removeAll() }
        badges[key] = made
        return made
    }

    /// As linhas de palavras à volta da escolhida, e os atalhos.
    private func prepareRows() {
        guard let painter else { return }
        let near = rows.isEmpty ? [] : (max(0, driver.row - 10)..<min(rows.count, driver.row + 11)).map { rows[$0] }
        let missing = near.filter { names[$0.id] == nil }, others = shortcuts.filter { names["shortcut:" + $0.name] == nil || things["shortcut:" + $0.icon] == nil }
        guard !missing.isEmpty || !others.isEmpty else { return }
        Task {
            let made = await Task.detached(priority: .userInitiated) { missing.map { (id: $0.id, name: painter.rowName($0), more: painter.more($0)) } }.value
            for one in made {
                names[one.id] = .some(one.name)
                things["rowmore:" + one.id] = .some(one.more)
            }
            let drawn = await Task.detached(priority: .userInitiated) { others.map { (it: $0, name: painter.shortcutName($0.name), off: painter.shortcut($0.icon, on: false), on: painter.shortcut($0.icon, on: true)) } }.value
            for one in drawn {
                names["shortcut:" + one.it.name] = .some(one.name)
                things["shortcut:" + one.it.icon] = .some(one.off)
                things["shortcut on:" + one.it.icon] = .some(one.on)
            }
            repaint()
        }
    }

    /// Uma imagem que só depende do que diz: pinta-se da primeira vez.
    private func thing(_ key: String, _ paint: (ListPainter) -> ListPicture?) -> ListPicture? {
        if let known = things[key] { return known }
        guard let painter else { return nil }
        let made = paint(painter)
        things[key] = .some(made)
        return made
    }

    private func name(_ key: String, _ paint: (ListPainter) -> ListPainter.Name?) -> ListPainter.Name? {
        if let known = names[key] { return known }
        guard let painter else { return nil }
        let made = paint(painter)
        names[key] = .some(made)
        return made
    }

    // MARK: A imagem de cada coisa

    private func picture(_ sprite: SceneSprite) -> [ListStage.Shown] {
        func shown(_ picture: ListPicture?, _ anchor: ListStage.Shown.Anchor, _ scale: CGFloat = 1, _ alpha: CGFloat = 1) -> [ListStage.Shown] {
            picture.map { [ListStage.Shown(picture: $0, scale: scale, anchor: anchor, alpha: alpha)] } ?? []
        }
        func grown(_ name: ListPainter.Name?) -> [ListStage.Shown] { name.map { [ListStage.Shown.name($0, sprite.scale)] } ?? [] }
        switch sprite.kind {
        case .tile:
            guard let channel = self.channel(at: sprite.index) else { return [] }
            return shown(tile(channel) ?? thing("empty") { $0.plate(.sign("", brand: false)) }, .middle, CGFloat(sprite.scale / BesideSize.largest))
        case .name: return grown(channel(at: sprite.index).flatMap { words($0).name })
        case .more: return shown(channel(at: sprite.index).flatMap { words($0).more }, .top)
        case .rowName:
            guard rows.indices.contains(sprite.index) else { return [] }
            let row = rows[sprite.index]
            return grown(name(row.id) { $0.rowName(row) })
        case .rowMore:
            guard rows.indices.contains(sprite.index) else { return [] }
            let row = rows[sprite.index]
            return shown(thing("rowmore:" + row.id) { $0.more(row) }, .top)
        case .shortcut:
            guard shortcuts.indices.contains(sprite.index) else { return [] }
            // O círculo apagado passa ao branco, a crescer um pouco.
            let icon = shortcuts[sprite.index].icon, on = CGFloat(sprite.scale), scale = (1 + (ListPainter.shortcutMost - 1) * on) / ListPainter.shortcutMost
            return shown(thing("shortcut:" + icon) { $0.shortcut(icon, on: false) }, .middle, scale, 1 - on) +
                shown(thing("shortcut on:" + icon) { $0.shortcut(icon, on: true) }, .middle, scale, on)
        case .shortcutName:
            guard shortcuts.indices.contains(sprite.index) else { return [] }
            let text = shortcuts[sprite.index].name
            return grown(name("shortcut:" + text) { $0.shortcutName(text) })
        case .own: return shown(thing("own") { [own] in $0.own(own) }, .start)
        case .title: return heading.map { text in shown(thing("title:" + text) { $0.heading(text) }, .start) } ?? []
        case .hint: return hint.map { text in shown(thing("hint:" + text) { $0.hint(text) }, .start) } ?? []
        }
    }

    /// É da linha em que se está que sai o menu do canal (ou da lista de canais). [picture]: com a imagem dela.
    func piece(picture: Bool) -> ListStage.Piece? {
        guard driver.opened, !driver.guided, !driver.inShortcuts else { return nil }
        return stage.piece(driver.scene(now: clock.now), driver.level == .channels ? driver.at : driver.row, picture: picture)
    }
}
