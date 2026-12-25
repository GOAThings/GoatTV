import GoatCore
import SwiftUI
import UIKit

/// Uma das listas de canais novas da TV (75 "ilha ao lado", 76 "a imagem dá lugar", 78 "na ilha"): junta os canais, as palavras e os mosaicos já pintados, e
/// diz à ListStage o que mostrar em cada frame. Onde se está, as teclas e os movimentos são partilhados com o Android (ListDriver).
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
        case button(ListRow)
    }

    /// O sítio do guia que já está aberto, e quanto se vê dele.
    private(set) var guideBox: SceneBox?
    private(set) var guideAlpha = 0.0
    /// Vê-se alguma coisa (também enquanto se fecha).
    private(set) var shown = false
    /// Muda quando tudo pára: quem diz em que canal se está (o menu do OK a manter, o VoiceOver) volta a perguntar.
    private(set) var rested = 0

    @ObservationIgnored let style: String
    @ObservationIgnored let driver: ListDriver
    @ObservationIgnored let stage = ListStage()

    // O que o ecrã dá.
    @ObservationIgnored var textOf: (Channel) -> ListChannelText = { ListChannelText(name: $0.name) }
    @ObservationIgnored var logoOf: (Channel) -> URL? = { _ in nil }
    /// Onde fica a imagem do canal (76); nil: em todo o ecrã.
    @ObservationIgnored var onPicture: (CGRect?) -> Void = { _ in }
    /// Entrega a forma à ilha; false: ela não a pode receber.
    @ObservationIgnored var onFly: (IslandArrival) -> Bool = { _ in false }
    /// Parou de se mexer, depois de fechar.
    @ObservationIgnored var onGone: () -> Void = {}

    @ObservationIgnored private(set) var channels: [Channel] = []
    @ObservationIgnored private(set) var rows: [ListRow] = []
    @ObservationIgnored private var buttons: [[ListRow]] = []
    @ObservationIgnored private var heading: String?
    @ObservationIgnored private var hint: String?
    @ObservationIgnored private var logos = true

    @ObservationIgnored private var painter: ListPainter?
    @ObservationIgnored private var painted: [Int: Words] = [:]
    @ObservationIgnored private var tiles: [String: ListPicture] = [:]
    @ObservationIgnored private var loading: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var things: [String: ListPicture?] = [:]
    @ObservationIgnored private var names: [String: ListPainter.Name?] = [:]
    @ObservationIgnored private var painting: Task<Void, Never>?
    /// O canal que se deixou no último passo.
    @ObservationIgnored private var before: Channel?

    @ObservationIgnored private var link: CADisplayLink?
    @ObservationIgnored private let time = SteadyTime(now: ListController.nanos)
    /// A hora dos movimentos (segundos).
    @ObservationIgnored private(set) var now = 0.0
    /// Escolheu-se este canal, e a forma vai voar com ele.
    @ObservationIgnored private var leaving: Channel?
    /// Um movimento que só começa daqui a uns frames: os que a mudança que o causou ainda leva a compor.
    @ObservationIgnored private var late: (frames: Int, begin: (Double) -> Void)?
    @ObservationIgnored private var lastMove: (key: MoveCommandDirection, at: Double)?

    /// As palavras de um canal já pintadas, na forma que esta lista usa.
    private struct Words {
        let info: ListChannelText
        var line: ListPicture?
        var name: ListPainter.Name?
        var more: ListPicture?
    }

    init(style: String) {
        self.style = style
        driver = ListDriver(style: style)
        stage.picture = { [weak self] in self?.picture($0) }
    }

    private static var nanos: Int64 { Int64(CACurrentMediaTime() * 1e9) }
    private var largest: Double { ListDriver.tile(style).largest }

    // MARK: O que se mostra

    /// As medidas: [unit], os pontos de uma medida do desenho; [text], quanto cresce a letra; [guide], a largura do guia (pontos).
    func fit(size: CGSize, unit: CGFloat, pixels: CGFloat, text: CGFloat, rtl: Bool, accent: String, guide: CGFloat, still: Bool, logos: Bool) {
        guard size.width > 0 else { return }
        driver.fit(wide: Double(size.width / unit), high: Double(size.height / unit), guide: Double(guide / unit), text: Double(text), still: still)
        stage.unit = unit
        stage.rtl = rtl
        let old = painter
        let new = ListPainter(unit: unit, pixels: pixels, text: text, rtl: rtl, accent: UIColor(Theme.accentStart(accent)), accentEnd: UIColor(Theme.accentEnd(accent)))
        let same = old?.unit == new.unit && old?.pixels == new.pixels && old?.text == new.text && old?.rtl == new.rtl && old?.accent == new.accent && self.logos == logos
        guard !same else { return }
        self.logos = logos
        painter = new
        painted = [:]
        things = [:]
        names = [:]
        tiles = [:]
        let style = self.style
        Task {
            let pieces = await Task.detached(priority: .userInitiated) { ListStage.pieces(style, new) }.value
            stage.use(pieces)
            repaint()
        }
        prepare()
    }

    /// Os canais do grupo, e o que está a dar. Aberta, fica no canal onde estava; por abrir, no que está a dar.
    func set(channels: [Channel], playing: Channel?) {
        let same = self.channels.count == channels.count && self.channels.first?.uid == channels.first?.uid && self.channels.last?.uid == channels.last?.uid
        let here = shown ? chosen : nil
        self.channels = channels
        let index = playing.flatMap { place(of: $0) } ?? -1
        if same, shown {
            driver.nowPlaying(index)
        } else {
            let keep = here.flatMap { place(of: $0) } ?? max(0, index)
            driver.channels(count: channels.count, playing: index, keep: keep, now: shown ? start() : now)
        }
        prepare()
    }

    /// Os grupos (ou as listas de canais, ou as opções de uma), e os botões ao pé deles.
    func set(rows: [ListRow], chosen: Int, buttons: [[ListRow]], heading: String?, hint: String?) {
        // Na lista da ilha os botões são mais linhas, a seguir aos grupos.
        let flat = style == "top" ? buttons.flatMap { $0 } : []
        let all = rows + flat
        let same = all == self.rows && self.buttons == buttons && self.heading == heading
        self.rows = all
        self.buttons = buttons
        self.heading = heading
        self.hint = hint
        guard !same else { return }
        names = [:]
        things = things.filter { !$0.key.hasPrefix("row") }
        driver.words(rows: all.count, chosen: chosen, foot: style == "top" ? [] : buttons.map(\.count), firstButton: flat.isEmpty ? -1 : rows.count, now: shown ? start() : now)
        prepareRows()
    }

    /// Mudou o que se diz dos canais (o guia, o minuto, um favorito).
    func textChanged() {
        prepare()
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

    /// A linha de palavras em que se está.
    var row: ListRow? { row(driver.row) }

    // MARK: Abrir e fechar

    func open() {
        leaving = nil
        late = nil
        before = nil
        shown = true
        let t = start()
        driver.open(words: 0, now: t)
        said(t)
        driver.open(words: width(of: chosen), now: t)
        prepare()
    }

    func close() {
        guard late == nil, leaving == nil else { return }
        driver.close(now: start())
    }

    /// Dos canais para as palavras, entre elas, ou de volta.
    func turn(to level: ListDriver.Level) {
        guard shown, driver.level != level else { return }
        driver.turn(to: level, words: width(of: chosen), now: start())
    }

    func guide(_ on: Bool) {
        guard driver.guided != on else { return }
        driver.guide(on, now: start())
    }

    /// Diz à lista a largura das palavras do escolhido.
    private func said(_ t: Double) {
        guard style == "island", let channel = chosen, let line = words(channel).line, let unit = painter?.unit else { return }
        driver.said(width: Double(line.size.width / unit), height: Double(line.size.height / unit), now: t)
    }

    private func width(of channel: Channel?) -> Double {
        guard style == "island", let channel, let line = words(channel).line, let unit = painter?.unit else { return 0 }
        return Double(line.size.width / unit)
    }

    // MARK: As teclas

    /// Uma seta. Diz o que o leitor tem de fazer, se for com ele.
    func move(_ direction: MoveCommandDirection, rtl: Bool) -> Order? {
        guard shown, driver.opened, !driver.guided else { return nil }
        let t = CACurrentMediaTime()
        // Com a tecla carregada (ou a deslizar depressa) as setas vêm seguidas.
        let run = lastMove.map { $0.key == direction && t - $0.at < 0.16 } ?? false
        lastMove = (key: direction, at: t)
        var dx = 0, dy = 0
        switch direction {
        case .left: dx = rtl ? 1 : -1
        case .right: dx = rtl ? -1 : 1
        case .up: dy = -1
        case .down: dy = 1
        @unknown default: return nil
        }
        let was = chosen, now = start()
        switch driver.press(dx, dy, run: run, now: now) {
        case .step:
            before = was
            driver.step(words: width(of: chosen), run: run, now: now)
            said(now)
            prepare()
            return nil
        case .moved:
            prepareRows()
            return nil
        case .groups: return .groups
        case .guide: return chosen.map(Order.guide)
        case .close: return .close
        case .pick: return rows.indices.contains(driver.row) ? .pick(rows[driver.row]) : nil
        case .back: return .back
        default: return nil
        }
    }

    /// OK.
    func select() -> Order? {
        guard shown, driver.opened, !driver.guided else { return nil }
        switch driver.select() {
        case .play: return chosen.map(Order.play)
        case .pick:
            guard rows.indices.contains(driver.row) else { return nil }
            let row = rows[driver.row]
            return buttons.contains { $0.contains(row) } ? .button(row) : .pick(row)
        case .button:
            guard buttons.indices.contains(driver.footRow), buttons[driver.footRow].indices.contains(driver.footAt) else { return nil }
            return .button(buttons[driver.footRow][driver.footAt])
        default: return nil
        }
    }

    /// Escolheu-se [channel]: a lista sai com ele. [fly]: a forma dela voa para a ilha dos avisos (que já sabe que ele vem aí).
    func leave(with channel: Channel, fly: Bool) {
        guard fly || !driver.flies else { return close() }
        leaving = fly ? channel : nil
        // Mudar de canal refaz o ecrã do leitor nos dois frames seguintes: a lista só começa a sair a seguir (já com o que devia ter andado).
        late = (frames: 2, begin: { [weak self] now in self?.driver.choose(now: now - 2.0 / 60) })
        _ = start()
    }

    // MARK: A hora

    /// Vai mexer-se alguma coisa: a hora de agora.
    private func start() -> Double {
        if link == nil {
            let new = CADisplayLink(target: LinkTarget { [weak self] in self?.tick($0) }, selector: #selector(LinkTarget.tick(_:)))
            new.add(to: .main, forMode: .common)
            new.isPaused = true
            link = new
        }
        if link?.isPaused == true {
            time.rest(Self.nanos)
            now = time.time
            link?.isPaused = false
        }
        return now
    }

    /// O leitor saiu do ecrã.
    func stop() {
        link?.invalidate()
        link = nil
        painting?.cancel()
        loading.values.forEach { $0.cancel() }
    }

    private func tick(_ link: CADisplayLink) {
        now = time.frame(Int64(link.targetTimestamp * 1e9))
        if let waiting = late {
            if waiting.frames > 0 {
                late = (frames: waiting.frames - 1, begin: waiting.begin)
                return
            }
            late = nil
            waiting.begin(now)
        }
        driver.tick(now: now)
        takeOff()
        let rests = driver.rests(now: now)
        paint(still: rests)
        guard rests else { return }
        link.isPaused = true
        rested += 1
        if !driver.opened, leaving == nil, shown {
            shown = false
            onGone()
        }
    }

    /// À hora certa, a forma deixa de ser desta lista: passa a ser a ilha dos avisos, a voar para o sítio dela.
    private func takeOff() {
        guard let channel = leaving, let shape = driver.flight(now: now), let unit = painter?.unit else { return }
        leaving = nil
        let width = CGFloat(shape.width) * unit, x = CGFloat(shape.left) * unit
        let frame = CGRect(x: stage.rtl ? stage.bounds.width - x - width : x, y: CGFloat(shape.top) * unit, width: width, height: CGFloat(shape.height) * unit)
        let arrival = IslandArrival(frame: frame, radius: CGFloat(shape.radius) * unit, tile: tile(channel), tileX: CGFloat(shape.tileX) * unit,
                                    tileWidth: CGFloat(shape.tileWidth) * unit)
        if onFly(arrival) { driver.gone() } else { driver.close(now: now) }
    }

    /// Mostra a lista como ela está agora.
    private func paint(still: Bool) {
        let scene = driver.scene(now: now)
        // Tudo junto para o ecrã: a imagem do canal ia sozinha no fim desta volta da app e, com ela ocupada, chegava uns frames depois dos cantos dela.
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        stage.show(scene, thinLine: style == "top", still: still)
        if style == "beside" {
            onPicture(scene.picture.map { box in
                let unit = stage.unit, width = CGFloat(box.width) * unit, x = CGFloat(box.x) * unit
                return CGRect(x: stage.rtl ? stage.bounds.width - x - width : x, y: CGFloat(box.y) * unit, width: width, height: CGFloat(box.height) * unit)
            })
        }
        CATransaction.commit()
        if guideBox != scene.guide { guideBox = scene.guide }
        if guideAlpha != scene.guideAlpha { guideAlpha = scene.guideAlpha }
    }

    /// Chegou uma imagem com a lista parada.
    private func repaint() {
        if shown, link?.isPaused != false { paint(still: true) }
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
        let style = self.style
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
                let words = await Task.detached(priority: .userInitiated) { Self.paint(info, style, painter) }.value
                if Task.isCancelled { return }
                painted[uid] = words
                if uid == chosen?.uid, shown { said(start()) }
            }
            repaint()
        }
    }

    private nonisolated static func paint(_ info: ListChannelText, _ style: String, _ painter: ListPainter) -> Words {
        switch style {
        case "beside": return Words(info: info, name: painter.name(info), more: painter.more(info))
        case "top": return Words(info: info, line: painter.strip(info))
        default: return Words(info: info, line: painter.drop(info))
        }
    }

    /// As palavras de [channel]; as que ainda não estão pintadas (a correr muito) pintam-se já.
    private func words(_ channel: Channel) -> Words {
        if let known = painted[channel.uid] { return known }
        let info = textOf(channel)
        guard let painter else { return Words(info: info) }
        let made = Self.paint(info, style, painter)
        painted[channel.uid] = made
        return made
    }

    private func key(_ channel: Channel) -> String {
        (logos ? logoOf(channel)?.absoluteString : nil) ?? "\u{0}\(channel.name)"
    }

    /// O mosaico de um canal, se já está pintado.
    func tile(_ channel: Channel) -> ListPicture? { tiles[key(channel)] }

    /// A linha em que se está, tal como está pintada: onde (em pontos, a contar do canto do ecrã), os cantos dela, o logótipo, e uma imagem dela.
    struct Piece {
        var box = CGRect.zero, round: CGFloat = 0
        var logo: CGRect?, logoRound: CGFloat = 0
        var image: UIImage?
    }

    /// É dali que sai o menu do canal (ou da lista de canais). [picture]: com a imagem.
    func piece(picture: Bool) -> Piece? {
        guard driver.opened, !driver.guided, driver.footRow < 0 else { return nil }
        let scene = driver.scene(now: now), words = driver.level != .channels, index = words ? driver.row : driver.at, tile = ListDriver.tile(style)
        let here = scene.sprites.filter { $0.index == index }
        var piece = Piece(), box: CGRect?
        if words {
            // (Só o nome, com uma folga à volta.)
            guard let name = here.first(where: { $0.kind == .rowName || $0.kind == .row }) else { return nil }
            let width = style == "beside" ? ListDriver.rowNameWidth : ListDriver.rowWidth
            box = CGRect(x: name.x - 20, y: name.y - 32, width: width + 40, height: 64)
            piece.round = 24
        } else {
            guard let logo = here.first(where: { $0.kind == .tile }) else { return nil }
            let wide = tile.width * logo.scale, high = tile.height * logo.scale, left = logo.x - wide / 2, up = logo.y - high / 2
            piece.logo = CGRect(x: left, y: up, width: wide, height: high)
            piece.logoRound = CGFloat(tile.radius * logo.scale)
            if let plate = scene.plate {
                box = CGRect(x: plate.x, y: plate.y, width: plate.width, height: plate.height)
                piece.round = CGFloat(plate.radius)
            } else if let side = scene.boxes.first, scene.boxes.count > 1 {
                let drop = scene.boxes[1]
                box = CGRect(x: side.x, y: drop.y, width: drop.x + drop.width - side.x, height: drop.height)
                piece.round = CGFloat(drop.radius)
            } else if let name = here.first(where: { $0.kind == .name }) {
                box = CGRect(x: left - 14, y: up - 14, width: name.x + ListDriver.nameWidth - left + 28, height: high + 28)
                piece.round = piece.logoRound + 14
            }
        }
        guard let box else { return nil }
        let unit = stage.unit, wide = stage.bounds.width
        func place(_ box: CGRect) -> CGRect {
            let x = stage.rtl ? wide - box.maxX * unit : box.minX * unit
            return CGRect(x: x, y: box.minY * unit, width: box.width * unit, height: box.height * unit)
        }
        piece.box = place(box)
        piece.round *= unit
        piece.logo = piece.logo.map(place)
        piece.logoRound *= unit
        if picture {
            let corner = piece.box.origin, stage = self.stage
            piece.image = UIGraphicsImageRenderer(size: piece.box.size).image { _ in
                _ = stage.drawHierarchy(in: CGRect(x: -corner.x, y: -corner.y, width: stage.bounds.width, height: stage.bounds.height), afterScreenUpdates: false)
            }
        }
        return piece
    }

    private func load(_ channel: Channel, _ painter: ListPainter) {
        let key = self.key(channel), url = logos ? logoOf(channel) : nil, style = self.style, name = channel.name, logos = self.logos
        guard tiles[key] == nil, loading[key] == nil else { return }
        if tiles.count > 64 { tiles.removeAll() }
        loading[key] = Task {
            var data: Data?
            if let url { data = try? await URLSession.shared.data(from: url).0 }
            let picture = await Task.detached(priority: .userInitiated) { [data] in
                painter.tile(style, logo: data.flatMap { UIImage(data: $0)?.cgImage }, name: name, logos: logos)
            }.value
            loading[key] = nil
            if Task.isCancelled { return }
            tiles[key] = picture
            repaint()
        }
    }

    /// As linhas de palavras à volta da escolhida, e os botões.
    private func prepareRows() {
        guard let painter else { return }
        let style = self.style, near = max(0, driver.row - 10)..<max(0, min(rows.count, driver.row + 11))
        let missing = rows.isEmpty ? [] : near.filter { style == "beside" ? names[rows[$0].id] == nil : things["row\(rows[$0].id)"] == nil }.map { rows[$0] }
        guard !missing.isEmpty else { return }
        Task {
            let made = await Task.detached(priority: .userInitiated) {
                missing.map { row -> (ListRow, ListPicture?, ListPainter.Name?, ListPicture?, ListPicture?) in
                    switch style {
                    case "beside": return (row, nil, painter.rowName(row), painter.rowMore(row), nil)
                    case "top": return (row, painter.rowStrip(row), nil, nil, painter.rowTile(style, row.icon))
                    default: return (row, painter.row(row), nil, nil, nil)
                    }
                }
            }.value
            for (row, line, name, more, tile) in made {
                things["row\(row.id)"] = .some(line)
                names[row.id] = .some(name)
                things["rowmore\(row.id)"] = .some(more)
                things["rowtile\(row.id)"] = .some(tile)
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

    // MARK: A imagem de cada coisa

    private func picture(_ sprite: SceneSprite) -> ListStage.Shown? {
        func shown(_ picture: ListPicture?, _ anchor: ListStage.Shown.Anchor, _ scale: Double = 1) -> ListStage.Shown? {
            picture.map { ListStage.Shown(picture: $0, scale: CGFloat(scale), anchor: anchor) }
        }
        switch sprite.kind {
        case .tile:
            guard let channel = self.channel(at: sprite.index) else { return nil }
            let empty = { [style] in self.thing("empty") { $0.rowTile(style, "") } }
            return shown(tile(channel) ?? empty(), .middle, sprite.scale / largest)
        case .words:
            return channel(at: sprite.index).flatMap { shown(words($0).line, .start, sprite.scale) }
        case .leftWords:
            return before.flatMap { shown(words($0).line, .start) }
        case .name:
            return channel(at: sprite.index).flatMap { grown(words($0).name, sprite.scale) }
        case .more:
            return channel(at: sprite.index).flatMap { shown(words($0).more, .top) }
        case .row:
            guard let row = self.row(sprite.index) else { return nil }
            return shown(thing("row\(row.id)") { style == "top" ? $0.rowStrip(row) : $0.row(row) }, .start, sprite.scale)
        case .rowName:
            guard let row = self.row(sprite.index) else { return nil }
            if names[row.id] == nil, let painter { names[row.id] = .some(painter.rowName(row)) }
            return grown(names[row.id] ?? nil, sprite.scale)
        case .rowMore:
            return row(sprite.index).flatMap { row in shown(thing("rowmore\(row.id)") { $0.rowMore(row) }, .top) }
        case .rowTile:
            return row(sprite.index).flatMap { row in shown(thing("rowtile\(row.id)") { $0.rowTile(style, row.icon) }, .middle, sprite.scale) }
        case .dot:
            return shown(thing("dot") { $0.dot() }, .middle)
        case .button:
            let on = sprite.scale > 1
            return button(sprite.index).flatMap { row in shown(thing("button\(row.icon)\(on)") { $0.button(row.icon, on: on) }, .middle, sprite.scale) }
        case .caption, .captionMiddle:
            return button(sprite.index).flatMap { row in shown(thing("caption\(row.name)") { $0.caption(row.name) }, sprite.kind == .caption ? .start : .middle) }
        case .title:
            return heading.flatMap { text in shown(thing("title\(text)") { $0.heading(text) }, .start) }
        case .hint:
            return hint.flatMap { text in shown(thing("hint\(text)") { $0.hint(text) }, .start) }
        }
    }

    private func row(_ index: Int) -> ListRow? { rows.indices.contains(index) ? rows[index] : nil }

    private func button(_ index: Int) -> ListRow? {
        let line = index / 100, i = index % 100
        return buttons.indices.contains(line) && buttons[line].indices.contains(i) ? buttons[line][i] : nil
    }

    /// Um nome que cresce: parado, a imagem feita para esse tamanho; pelo caminho, a grande esticada. [near]: quanto é o escolhido.
    private func grown(_ name: ListPainter.Name?, _ near: Double) -> ListStage.Shown? {
        guard let name else { return nil }
        if near < 0.004 { return ListStage.Shown(picture: name.small) }
        if near > 0.996 { return ListStage.Shown(picture: name.big) }
        let small = CGFloat(ListDriver.smallName), scale = small + (name.fits - small) * CGFloat(near)
        return ListStage.Shown(picture: name.big, scale: scale / name.fits)
    }
}

/// O CADisplayLink guarda com força quem chama: assim não segura a lista.
private final class LinkTarget: NSObject {
    private let run: (CADisplayLink) -> Void

    init(_ run: @escaping (CADisplayLink) -> Void) { self.run = run }

    @objc func tick(_ link: CADisplayLink) { run(link) }
}
