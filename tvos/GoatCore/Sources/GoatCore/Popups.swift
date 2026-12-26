import CoreGraphics
import Foundation
import GoatShared

/*
 * Os movimentos dos popups do leitor (shared/…/ui/morph): os sítios e as molas são os mesmos em todas as apps, nas medidas de quem desenha (aqui,
 * pontos) e com as horas em segundos. Isto só os passa para o Swift; o que se desenha em cada frame vem todo de uma vez, num Frame.
 */

/// Um menu que é o próprio botão a crescer: a forma preta sai dele, a pílula branca trepa até à linha escolhida, e ao fechar volta tudo para lá.
public final class GrowShape {
    /// As medidas: de uma linha à seguinte, a pílula, o que fica dos lados dela, antes e depois das linhas, por baixo do pé, e os cantos.
    public struct Look: Equatable, Sendable {
        public var pitch, pill, side, pad, foot, round: CGFloat

        public init(pitch: CGFloat, pill: CGFloat, side: CGFloat, pad: CGFloat, foot: CGFloat, round: CGFloat) {
            (self.pitch, self.pill, self.side, self.pad, self.foot, self.round) = (pitch, pill, side, pad, foot, round)
        }
    }

    /// Onde está cada coisa num momento.
    public struct Frame: Equatable, Sendable {
        /// A forma: os cantos, quanto se veem a sombra e a orla, e quanto se vê dela.
        public var box = CGRect.zero
        public var round: CGFloat = 0
        public var edge = 0.0, seen = 0.0, openness = 0.0
        /// Quanto a pílula branca já não está noutro sítio.
        public var taken = 0.0
        public var pill = CGRect.zero
        public var pillSeen = 0.0
        /// O nome do botão no pé; o título de umas escolhas, e quanto está fora do sítio; o que está parado no pé, com páginas dentro de páginas; as linhas que
        /// estão a sair.
        public var word = 1.0, title = 0.0, foot = 0.0, old = 0.0
        public var titleShift: CGFloat = 0

        public init() {}
    }

    private let shape: GoatShared.GrowShape

    public init(_ look: Look) {
        shape = GoatShared.GrowShape(look: GoatShared.GrowShape.Look(pitch: Float(look.pitch), pill: Float(look.pill), side: Float(look.side), pad: Float(look.pad),
                                                                     foot: Float(look.foot), round: Float(look.round)))
    }

    /// Com as animações do sistema reduzidas não há molas: aparece e desaparece.
    public var still: Bool {
        get { shape.still }
        set { shape.still = newValue }
    }

    /// O botão já tinha a pílula branca (com o comando): vê-se logo por cima dele, sem nascer.
    public var lit: Bool {
        get { shape.lit }
        set { shape.lit = newValue }
    }

    public var up: Bool { shape.up }
    public var rows: Int { Int(shape.rows) }
    public var chosen: Int { Int(shape.chosen) }
    public var closing: Bool { shape.closing }
    /// Quanto as linhas podem deslizar.
    public var most: CGFloat { CGFloat(shape.most) }

    /// A maior altura que pode ter.
    private var room: Float = 0

    /// Sai de [button] (com os cantos [round]) e fica em [left], com [width]; [room]: a maior altura; [plain]: sai de uma linha, e não de um botão. [bare]: não há
    /// o que escolher, só uma frase no lugar das linhas.
    public func open(_ button: CGRect, round: CGFloat, left: CGFloat, width: CGFloat, up: Bool, room: CGFloat, rows: Int, chosen: Int, plain: Bool = false, bare: Bool = false, now: Double) {
        self.room = Float(room)
        let from = GoatShared.Spot(left: Float(button.minX), top: Float(button.minY), width: Float(button.width), height: Float(button.height))
        shape.open(button: from, round: Float(round), left: Float(left), width: Float(width), up: up, room: Float(room), rows: Int32(clamping: rows),
                   chosen: Int32(clamping: chosen), now: now, plain: plain, bare: bare)
    }

    public func again(_ now: Double) { shape.again(now: now) }
    public func shut() { shape.shut() }

    /// Há mais, ou menos, altura para ela (o teclado do ecrã): conta a partir do próximo [fit].
    public func limit(_ room: CGFloat) { self.room = Float(max(0, room)) }

    public func fit(left: CGFloat, width: CGFloat, rows: Int, bare: Bool = false, now: Double) {
        shape.fit(left: Float(left), width: Float(width), rows: Int32(clamping: rows), now: now, room: room, bare: bare)
    }

    /// Volta para dentro do botão, que entretanto pode ter andado para o lado.
    public func close(left: CGFloat, width: CGFloat, now: Double) { shape.close(now: now, left: Float(left), width: Float(width)) }

    /// Outras [rows] no lugar destas, com a pílula na [row]. [into]: a linha escolhida passa a título, e estas são as escolhas dela. [depth]: em quantas páginas já
    /// se entrou, com esta.
    public func turn(rows: Int, row: Int, into: Bool, depth: Int, bare: Bool = false, now: Double) {
        shape.turn(rows: Int32(clamping: rows), row: Int32(clamping: row), into: into, now: now, depth: Int32(clamping: depth), bare: bare)
    }

    public func tick(_ now: Double) { shape.tick(now: now) }
    public func choose(_ row: Int, now: Double) { shape.choose(row: Int32(clamping: row), now: now) }
    public func press(_ now: Double) { shape.press(now: now) }
    public func check(_ now: Double) { shape.check(now: now) }
    /// O dedo, ou a roda do rato, desliza as linhas; devolve o que se usou.
    public func slide(_ by: CGFloat) -> CGFloat { CGFloat(shape.slide(by: Float(by))) }

    public func frame(_ now: Double) -> Frame {
        var f = Frame()
        f.box = CGRect(x: CGFloat(shape.left(now: now)), y: CGFloat(shape.top(now: now)), width: CGFloat(shape.width(now: now)), height: CGFloat(shape.height(now: now)))
        f.round = CGFloat(shape.round(now: now))
        (f.edge, f.seen) = (Double(shape.edge(now: now)), Double(shape.seen(now: now)))
        f.openness = Double(min(1, max(0, shape.openness(now: now))))
        f.taken = Double(shape.taken(now: now))
        f.pill = CGRect(x: CGFloat(shape.pillLeft(now: now)), y: CGFloat(shape.pillTop(now: now)), width: CGFloat(shape.pillWidth(now: now)), height: CGFloat(shape.pillHeight(now: now)))
        f.pillSeen = Double(shape.pillSeen(now: now))
        (f.word, f.title, f.old) = (Double(shape.wordSeen(now: now)), Double(shape.titleSeen(now: now)), Double(shape.oldSeen(now: now)))
        f.titleShift = CGFloat(shape.titleShift(now: now))
        f.foot = Double(shape.footSeen(now: now))
        return f
    }

    /// O cimo da linha [row], quanto se vê dela, e o tamanho do visto.
    public func rowTop(_ row: Int, _ now: Double) -> CGFloat { CGFloat(shape.rowTop(row: Int32(clamping: row), now: now)) }
    public func rowSeen(_ row: Int, _ now: Double) -> Double { Double(shape.rowSeen(row: Int32(clamping: row), now: now) * shape.inside(row: Int32(clamping: row), now: now)) }
    /// Quanto as linhas já apareceram, estejam onde estiverem: o nome do menu não se apaga quando a primeira desliza para fora.
    public func headSeen(_ now: Double) -> Double { Double(shape.rowSeen(row: 0, now: now)) }
    public func checkScale(_ row: Int, _ now: Double) -> CGFloat { max(0.01, CGFloat(shape.checkScale(row: Int32(clamping: row), now: now))) }
    /// A linha que está em [y]; nil se nenhuma.
    public func row(at y: CGFloat, _ now: Double) -> Int? {
        let row = Int(shape.rowAt(y: Float(y), now: now))
        return row < 0 ? nil : row
    }

    /// Das linhas que há, as que se podem ver agora.
    public func visible(_ now: Double) -> ClosedRange<Int> { Int(shape.first(now: now))...max(Int(shape.first(now: now)), Int(shape.last(now: now))) }
    public func closed(_ now: Double) -> Bool { shape.closed(now: now) }
    public func rests(_ now: Double) -> Bool { shape.rests(now: now) }
}

/// A barra do leitor a passar ela a ser as escolhas: os outros botões fogem para os lados e as escolhas entram umas atrás das outras. Conta-se do
/// princípio da barra (em árabe, da direita).
public final class BarChoices {
    /// As medidas: onde fica o título e o que a seta de voltar ocupa antes dele; entre duas escolhas, entre o título e a primeira, e no fim da barra; quanto
    /// os outros botões se afastam (e mais por cada um que está no meio); e de onde as escolhas vêm e para onde vão.
    public struct Look: Equatable, Sendable {
        public var inset, chevron, gap, after, end, shove, spread, come, leave: CGFloat

        public init(inset: CGFloat, chevron: CGFloat, gap: CGFloat, after: CGFloat, end: CGFloat, shove: CGFloat, spread: CGFloat, come: CGFloat, leave: CGFloat) {
            (self.inset, self.chevron, self.gap, self.after, self.end) = (inset, chevron, gap, after, end)
            (self.shove, self.spread, self.come, self.leave) = (shove, spread, come, leave)
        }
    }

    public struct Frame: Equatable, Sendable {
        /// Quanto a barra já é a das escolhas, e quanto se vê dos outros botões.
        public var openness = 0.0, others = 1.0
        public var titleX: CGFloat = 0
        public var chevron = 0.0, title = 1.0, oldTitle = 0.0, old = 0.0
        public var pillX: CGFloat = 0, pillWidth: CGFloat = 0, pillSunk: CGFloat = 0
        public var pillSeen = 0.0
        /// Quanto ainda há escondido no fim.
        public var more: CGFloat = 0

        public init() {}
    }

    private let bar: GoatShared.BarChoices

    public init(_ look: Look) {
        bar = GoatShared.BarChoices(look: GoatShared.BarChoices.Look(inset: Float(look.inset), chevron: Float(look.chevron), gap: Float(look.gap), after: Float(look.after),
                                                                     end: Float(look.end), shove: Float(look.shove), spread: Float(look.spread), come: Float(look.come),
                                                                     leave: Float(look.leave)))
    }

    public var still: Bool {
        get { bar.still }
        set { bar.still = newValue }
    }

    public var chosen: Int { Int(bar.chosen) }
    public var closing: Bool { bar.closing }
    /// Quando a barra volta sozinha ao que era; nil: não volta.
    public var backAt: Double? { bar.backAt >= GoatShared.BarChoices.companion.NEVER ? nil : bar.backAt }

    /// Sai do botão em [x], com [width]; o que está escrito nele começa em [inside].
    public func open(x: CGFloat, width: CGFloat, inside: CGFloat, chosen: Int, now: Double) {
        bar.open(x: Float(x), width: Float(width), inside: Float(inside), chosen: Int32(clamping: chosen), now: now)
    }

    public func again(_ now: Double) { bar.again(now: now) }
    public func shut() { bar.shut() }
    /// Outras escolhas no lugar destas, com o título delas.
    public func turn(chosen: Int, now: Double) { bar.turn(chosen: Int32(clamping: chosen), now: now) }

    /// O tamanho da barra, do título e de cada escolha, sempre que mudem. true: alguma coisa vai mexer-se.
    @discardableResult public func lay(bar width: CGFloat, title: CGFloat, widths: [CGFloat], now: Double) -> Bool {
        let all = KotlinFloatArray(size: Int32(widths.count))
        for (i, one) in widths.enumerated() { all.set(index: Int32(i), value: Float(one)) }
        return bar.lay(bar: Float(width), title: Float(title), widths: all, now: now)
    }

    public func choose(_ at: Int, now: Double) { bar.choose(at: Int32(clamping: at), now: now) }
    public func pick(_ now: Double) { bar.pick(now: now) }
    public func close(_ now: Double) { bar.close(now: now) }
    public func slide(_ by: CGFloat) -> CGFloat { CGFloat(bar.slide(by: Float(by))) }

    public func frame(_ now: Double) -> Frame {
        var f = Frame()
        (f.openness, f.others) = (Double(bar.openness(now: now)), Double(bar.otherSeen(now: now)))
        f.titleX = CGFloat(bar.titleX(now: now))
        (f.chevron, f.title, f.oldTitle, f.old) = (Double(bar.chevronSeen(now: now)), Double(bar.titleSeen(now: now)), Double(bar.oldTitleSeen(now: now)), Double(bar.oldSeen(now: now)))
        (f.pillX, f.pillWidth, f.pillSunk) = (CGFloat(bar.pillX(now: now)), CGFloat(bar.pillWidth(now: now)), CGFloat(bar.pillSunk(now: now)))
        f.pillSeen = Double(bar.pillSeen(now: now))
        f.more = CGFloat(bar.hidden(end: true, now: now))
        return f
    }

    /// Um botão a [d] botões do que se carregou (menos do que 0: antes dele): quanto se afastou.
    public func otherShift(_ d: Int, _ now: Double) -> CGFloat { CGFloat(bar.otherShift(d: Int32(clamping: d), now: now)) }
    public func optionX(_ at: Int, _ now: Double) -> CGFloat { CGFloat(bar.optionX(at: Int32(clamping: at), now: now)) }
    public func optionSeen(_ at: Int, _ now: Double) -> Double { Double(bar.optionSeen(at: Int32(clamping: at), now: now) * bar.inside(at: Int32(clamping: at), now: now)) }
    public func checkScale(_ now: Double) -> CGFloat { max(0.01, CGFloat(bar.checkScale(now: now))) }
    public func option(at x: CGFloat, _ now: Double) -> Int? {
        let at = Int(bar.optionAt(x: Float(x), now: now))
        return at < 0 ? nil : at
    }

    public func closed(_ now: Double) -> Bool { bar.closed(now: now) }
    public func rests(_ now: Double) -> Bool { bar.rests(now: now) }
}

/// A imagem afasta-se para o lado, e as escolhas ficam no preto que ela deixou: o que se escolhe vê-se logo nela.
public final class MakeRoom {
    /// Quanto do ecrã a imagem tem ao lado, o que fica livre depois dela e onde as escolhas começam (partes da largura), e os cantos dela num ecrã de 1280.
    public static let picture = CGFloat(GoatShared.MakeRoom.companion.PICTURE)
    public static let edge = CGFloat(GoatShared.MakeRoom.companion.EDGE)
    public static let words = CGFloat(GoatShared.MakeRoom.companion.WORDS)
    public static let round = CGFloat(GoatShared.MakeRoom.companion.ROUND)

    private let room = GoatShared.MakeRoom()

    public init() {}

    public var still: Bool {
        get { room.still }
        set { room.still = newValue }
    }

    public var chosen: Int { Int(room.chosen) }
    public var closing: Bool { room.closing }

    public func open(_ chosen: Int, now: Double) { room.open(chosen: Int32(clamping: chosen), now: now) }
    public func close(_ now: Double) { room.close(now: now) }
    public func shut() { room.shut() }
    public func choose(_ row: Int, now: Double) { room.choose(row: Int32(clamping: row), now: now) }
    public func check(_ now: Double) { room.check(now: now) }
    public func press(_ now: Double) { room.press(now: now) }

    /// Quanto a imagem já se afastou, e quanto se veem os botões do leitor.
    public func part(_ now: Double) -> CGFloat { CGFloat(room.part(now: now)) }
    public func hud(_ now: Double) -> Double { Double(room.hud(now: now)) }
    public func round(_ round: CGFloat, _ now: Double) -> CGFloat { CGFloat(room.round(round: Float(round), now: now)) }

    public func rowSeen(_ row: Int, _ now: Double) -> Double { Double(room.rowSeen(row: Int32(clamping: row), now: now)) }
    public func rowAlpha(_ row: Int, _ now: Double) -> Double { Double(room.rowAlpha(row: Int32(clamping: row), now: now)) }
    public func rowScale(_ row: Int, _ now: Double) -> CGFloat { CGFloat(room.rowScale(row: Int32(clamping: row), now: now)) }
    public func checkScale(_ now: Double) -> CGFloat { max(0.01, CGFloat(room.checkScale(now: now))) }
    public func sunk(_ now: Double) -> CGFloat { CGFloat(room.sunk(now: now)) }
    public func closed(_ now: Double) -> Bool { room.closed(now: now) }
    public func rests(_ now: Double) -> Bool { room.rests(now: now) }
}

/// A pílula branca a passar de um botão para outro, onde quer que eles estejam.
public final class SlidingPill {
    private let pill = GoatShared.SlidingPill()

    public init() {}

    public var still: Bool {
        get { pill.still }
        set { pill.still = newValue }
    }

    /// Vai para [box]; a primeira vez aparece já lá. [jump]: os botões é que mudaram de sítio.
    public func go(_ box: CGRect, jump: Bool = false, now: Double) {
        pill.go(spot: GoatShared.Spot(left: Float(box.minX), top: Float(box.minY), width: Float(box.width), height: Float(box.height)), now: now, jump: jump)
    }

    /// Com o dedo só se vê enquanto se carrega.
    public func show(_ on: Bool, after: Double = 0, now: Double) { pill.show(on: on, now: now, after: after) }
    public func press(_ now: Double) { pill.press(now: now) }
    public func seen(_ now: Double) -> Double { Double(pill.seen(now: now)) }
    public func box(_ now: Double) -> CGRect {
        let spot = pill.spot(now: now, deep: 0.05)
        return CGRect(x: CGFloat(spot.left), y: CGFloat(spot.top), width: CGFloat(spot.width), height: CGFloat(spot.height))
    }

    public func rests(_ now: Double) -> Bool { pill.rests(now: now) }
}

/// O PIN como num telemóvel: o que já se escreveu, a tecla em que se está e os movimentos. Os lugares são doze, em três colunas.
public final class PinKeys {
    public static let length = Int(GoatShared.PinKeys.companion.LENGTH)
    public static let keys = Int(GoatShared.PinKeys.companion.KEYS)
    /// O lugar vazio, e o do apagar.
    public static let gap = Int(GoatShared.PinKeys.companion.GAP)
    public static let erase = Int(GoatShared.PinKeys.companion.ERASE)
    /// Quanto se vê o verde antes de a ilha se fechar.
    public static let green = GoatShared.PinKeys.companion.GREEN

    /// O algarismo do lugar [key]; nil se não tem.
    public static func digit(_ key: Int) -> Int? { GoatShared.PinKeys.companion.digit(key: Int32(clamping: key)).map { Int($0.int32Value) } }
    /// A abanar a cabeça, [t] segundos depois de um PIN errado: quanto está para o lado (de −1 a 1).
    public static func shake(_ t: Double) -> CGFloat { CGFloat(GoatShared.PinKeys.companion.shake(t: t)) }
    public static let shakes = GoatShared.PinKeys.companion.SHAKE

    private let pin = GoatShared.PinKeys()

    public init() {}

    public var still: Bool {
        get { pin.still }
        set { pin.still = newValue }
    }

    public var digits: String { pin.digits }
    public var chosen: Int { Int(pin.chosen) }
    public var done: Bool { pin.right }

    /// [pointed]: há com que apontar (um comando, um teclado, um rato): a bola branca está logo no 5.
    public func open(pointed: Bool, now: Double) { pin.open(pointed: pointed, now: now) }
    /// Uma seta. false: para esse lado não há tecla nenhuma.
    public func move(_ dx: Int, _ dy: Int, now: Double) -> Bool { pin.move(dx: Int32(clamping: dx), dy: Int32(clamping: dy), now: now) }
    public func point(_ key: Int, now: Double) { pin.point(key: Int32(clamping: key), now: now) }
    /// Carregou-se na tecla em que se está: o algarismo dela; nil no apagar.
    public func press(_ now: Double) -> Int? { pin.press(now: now).map { Int($0.int32Value) } }
    public func hide(_ now: Double, after: Double = 0) { pin.hide(now: now, after: after) }
    /// Mais um algarismo. true: são quatro, e pode-se ver se está certo.
    public func type(_ digit: Int, now: Double) -> Bool { pin.type(digit: Int32(clamping: digit), now: now) }
    public func erase(_ now: Double) { pin.erase(now: now) }
    public func wrong(_ now: Double) { pin.wrong(now: now) }
    public func right(_ now: Double) { pin.right(now: now) }
    /// Vermelho, por um instante, depois de um PIN errado: entretanto não se escreve.
    public func red(_ now: Double) -> Bool { pin.red(now: now) }

    public func seen(_ now: Double) -> Double { Double(pin.seen(now: now)) }
    public func keyScale(_ key: Int, _ now: Double) -> CGFloat { CGFloat(pin.keyScale(key: Int32(clamping: key), now: now)) }
    public func keySeen(_ key: Int, _ now: Double) -> Double { Double(pin.keySeen(key: Int32(clamping: key), now: now)) }
    /// A bola branca: a coluna e a fila, quanto se vê e quanto está afundada.
    public func circle(_ now: Double) -> (column: CGFloat, row: CGFloat, seen: Double, sunk: CGFloat) {
        (CGFloat(pin.circleColumn(now: now)), CGFloat(pin.circleRow(now: now)), Double(pin.circleSeen(now: now)), CGFloat(pin.sunk(now: now)))
    }

    /// A bola [k] do PIN: cheia ou por encher, e o tamanho.
    public func full(_ k: Int, _ now: Double) -> Bool { pin.full(k: Int32(clamping: k), now: now) }
    public func dotScale(_ k: Int, _ now: Double) -> CGFloat { CGFloat(pin.dotScale(k: Int32(clamping: k), now: now)) }
    public func rests(_ now: Double) -> Bool { pin.rests(now: now) }
}

/// O caminho de fonte em fonte, enquanto se procura uma que dê: quando uma falha, corre uma luz dela para a seguinte.
public final class SourceRoute {
    public enum Mark: String, Sendable {
        case waiting = "WAITING", trying = "TRYING", failed = "FAILED", on = "ON"

        fileprivate var shared: GoatShared.SourceMark {
            switch self {
            case .waiting: return .waiting
            case .trying: return .trying
            case .failed: return .failed
            case .on: return .on
            }
        }
    }

    private let route = GoatShared.SourceRoute()

    public init() {}

    public func mark(_ marks: [Mark], now: Double) { route.mark(marks: marks.map(\.shared), now: now) }
    /// Uma fonte só se vê a tentar quando a luz chega a ela.
    public func shown(_ k: Int, _ now: Double) -> Mark { Mark(rawValue: route.shown(k: Int32(clamping: k), now: now).name) ?? .waiting }
    public func pop(_ k: Int, _ now: Double) -> CGFloat { max(0.01, CGFloat(route.pop(k: Int32(clamping: k), now: now))) }
    /// Quanto a luz já andou da fonte [k] para a seguinte.
    public func light(_ k: Int, _ now: Double) -> CGFloat { CGFloat(route.light(k: Int32(clamping: k), now: now)) }
    public func rests(_ now: Double) -> Bool { route.rests(now: now) }
}

/// O leitor do telemóvel a ir com o dedo: puxado para baixo fica pequeno, por cima dos separadores; puxado de lá para cima volta a ser grande. O caminho
/// ([way]) é o que o meio da imagem anda de grande a pequena.
public final class PlayerPull {
    private let pull: GoatShared.PlayerPull

    public init(small: Bool) { pull = GoatShared.PlayerPull(small: small) }

    public static func way(_ big: CGRect, _ small: CGRect) -> CGFloat { small.midY - big.midY }
    /// Quanto o dedo anda até se perceber o que quer; e se vai para cima ou para baixo (puxar), e não para um lado (mudar de canal).
    public static let slop = CGFloat(GoatShared.PlayerPull.companion.SLOP)
    public static func upright(_ by: CGSize) -> Bool { GoatShared.PlayerPull.companion.upright(dx: Float(by.width), dy: Float(by.height)) }
    /// Deslizou-se para um lado: o canal a seguir (1), o de antes (−1), ou nenhum (0).
    public static func channel(_ dx: CGFloat, speed: CGFloat, width: CGFloat, rtl: Bool) -> Int {
        Int(GoatShared.PlayerPull.companion.channel(dx: Float(dx), speed: Float(speed), width: Float(width), rtl: rtl))
    }

    public var still: Bool {
        get { pull.still }
        set { pull.still = newValue }
    }

    /// Está pequena, ou vai para lá; e se o dedo a tem.
    public var small: Bool { pull.small }
    public var held: Bool { pull.held }

    public func grab(_ now: Double) { pull.grab(now: now) }
    public func drag(_ by: CGFloat, way: CGFloat) { pull.drag(by: Float(by), way: Float(way)) }
    /// Largou-a, a andar a [speed] por segundo. true: fica pequena.
    public func drop(_ speed: CGFloat, way: CGFloat, now: Double) -> Bool { pull.drop(speed: Float(speed), way: Float(way), now: now) }
    public func go(small: Bool, now: Double) { pull.go(small: small, now: now, fast: 0) }
    public func snap(small: Bool) { pull.snap(small: small) }

    /// Onde está cada coisa num momento.
    public struct Frame: Equatable, Sendable {
        /// Quanto já está pequena, e a imagem.
        public var value: CGFloat = 0
        public var picture = CGRect.zero
        /// Quanto se vê da página do canal e do que acompanha a imagem em pequena, e o tamanho da página de trás.
        public var page = 1.0, bar = 0.0
        public var behind: CGFloat = 1

        public init() {}
    }

    public func frame(_ big: CGRect, _ small: CGRect, _ now: Double) -> Frame {
        func spot(_ r: CGRect) -> GoatShared.Spot { GoatShared.Spot(left: Float(r.minX), top: Float(r.minY), width: Float(r.width), height: Float(r.height)) }
        let at = pull.picture(big: spot(big), small: spot(small), now: now)
        var f = Frame()
        f.value = CGFloat(pull.value(now: now))
        f.picture = CGRect(x: CGFloat(at.left), y: CGFloat(at.top), width: CGFloat(at.width), height: CGFloat(at.height))
        (f.page, f.bar, f.behind) = (Double(pull.page(now: now)), Double(pull.bar(now: now)), CGFloat(pull.behind(now: now)))
        return f
    }

    public func rests(_ now: Double) -> Bool { pull.rests(now: now) }
}

/// O vídeo do iPad a ir com o dedo para um dos cantos de baixo, ou a sair do ecrã inteiro. As contas são as dos tablets Android.
public enum CornerPull {
    private static var pull: GoatShared.CornerPull { GoatShared.CornerPull.shared }
    private static func spot(_ r: CGRect) -> GoatShared.Spot { GoatShared.Spot(left: Float(r.minX), top: Float(r.minY), width: Float(r.width), height: Float(r.height)) }

    /// Quanto o dedo tem de descer até ela ter o tamanho pequeno: na página do canal, e em ecrã inteiro (numa altura de [height]).
    public static func way(_ big: CGRect, _ small: CGRect) -> CGFloat { CGFloat(pull.way(big: spot(big), small: spot(small))) }
    public static func wayOut(_ height: CGFloat) -> CGFloat { CGFloat(pull.wayOut(height: Float(height))) }
    /// Quanto já está pequena, de 0 a 1.
    public static func done(_ down: CGFloat, way: CGFloat) -> CGFloat { CGFloat(pull.done(dy: Float(down), way: Float(way))) }

    /// Onde se vê, com o dedo a [by] de onde lhe pegou.
    public static func picture(_ big: CGRect, _ small: CGRect, by: CGSize, way: CGFloat) -> CGRect {
        let at = pull.picture(big: spot(big), small: spot(small), dx: Float(by.width), dy: Float(by.height), way: Float(way))
        return CGRect(x: CGFloat(at.left), y: CGFloat(at.top), width: CGFloat(at.width), height: CGFloat(at.height))
    }

    /// Largou-a, a descer a [speed] por segundo: fica pequena?
    public static func stays(_ down: CGFloat, speed: CGFloat, way: CGFloat) -> Bool { pull.stays(dy: Float(down), speed: Float(speed), way: Float(way)) }
    /// Com o meio dela em [middle], fica na metade esquerda do espaço de [from] a [to]?
    public static func left(_ middle: CGFloat, speed: CGFloat, from: CGFloat, to: CGFloat) -> Bool {
        pull.left(middle: Float(middle), speed: Float(speed), from: Float(from), to: Float(to))
    }

    /// Da página do canal (0) para a de onde se veio (1), e quanto se vê de cada uma: a primeira apaga-se antes de a outra aparecer.
    public static func turned(_ done: CGFloat) -> CGFloat { CGFloat(pull.turned(done: Float(done))) }
    public static func page(_ turned: CGFloat) -> Double { Double(pull.page(turned: Float(turned))) }
    public static func behind(_ turned: CGFloat) -> Double { Double(pull.behind(turned: Float(turned))) }
}

/// A imagem largada, a ir sozinha de onde o dedo a deixou para o sítio dela, com o embalo que trazia. O que se mexe é o que lhe falta: se o sítio mudar pelo
/// caminho, acaba no novo.
public final class CornerFlight {
    private let x = GoatShared.Moving(start: 0), y = GoatShared.Moving(start: 0), width = GoatShared.Moving(start: 0), height = GoatShared.Moving(start: 0)
    private let part = GoatShared.Moving(start: 0), pages = GoatShared.Moving(start: 0)

    public init() {}

    /// De [from] para [to], a andar a [speed] por segundo. [done]: quanto já está pequena, e [end] quanto vai ficar. (As páginas acabam de trocar antes: ver
    /// CornerPull.turned.)
    public func go(_ from: CGRect, to: CGRect, speed: CGSize, done: CGFloat, end: CGFloat, now: Double) {
        func start(_ what: GoatShared.Moving, _ from: CGFloat, _ to: CGFloat, _ speed: CGFloat) {
            what.snap(value: Float(from))
            what.fling(target: Float(to), response: 0.40, damping: 0.90, now: now, speed: Float(max(-6_000, min(6_000, speed))))
        }
        start(x, from.midX - to.midX, 0, speed.width)
        start(y, from.midY - to.midY, 0, speed.height)
        start(width, from.width - to.width, 0, 0)
        start(height, from.height - to.height, 0, 0)
        start(part, done, end, 0)
        pages.snap(value: Float(CornerPull.turned(done)))
        pages.ease(target: Float(end), seconds: 0.2, now: now, after: 0)
    }

    public func rect(to: CGRect, now: Double) -> CGRect {
        let w = max(1, to.width + CGFloat(width.value(now: now))), h = max(1, to.height + CGFloat(height.value(now: now)))
        return CGRect(x: to.midX + CGFloat(x.value(now: now)) - w / 2, y: to.midY + CGFloat(y.value(now: now)) - h / 2, width: w, height: h)
    }

    public func done(_ now: Double) -> CGFloat { min(1, max(0, CGFloat(part.value(now: now)))) }
    public func turned(_ now: Double) -> CGFloat { min(1, max(0, CGFloat(pages.value(now: now)))) }
    public func rests(_ now: Double) -> Bool {
        [x, y, width, height].allSatisfy { $0.rests(now: now, near: 0.4) } && part.rests(now: now, near: 0.004) && pages.rests(now: now, near: 0.004)
    }
}

/// O canal em pequeno no telemóvel: uma janela num dos quatro cantos da página, que o dedo leva de um para outro. (O canto é de [PhoneMenu.corner].)
public final class MiniWindow {
    private let window = GoatShared.MiniWindow()

    public init() {}

    /// A largura dela numa página com [page] de largura. [tall]: dois canais, um por cima do outro.
    public static func width(_ page: CGFloat, tall: Bool) -> CGFloat { CGFloat(GoatShared.MiniWindow.companion.width(page: Float(page), tall: tall)) }

    public var still: Bool {
        get { window.still }
        set { window.still = newValue }
    }

    /// O canto: do lado esquerdo do ecrã, e em cima; e se o dedo a tem.
    public var left: Bool { window.left }
    public var top: Bool { window.top }
    public var held: Bool { window.held }

    /// Já está nesse canto, sem se mexer.
    public func snap(left: Bool, top: Bool) { window.snap(left: left, top: top) }
    public func grab(_ now: Double) { window.grab(now: now) }
    public func drag(_ by: CGSize) { window.drag(dx: Float(by.width), dy: Float(by.height)) }
    /// Largou-a em [at], a andar a [speed] por segundo, numa página deste tamanho: passa a ser do canto para onde ia. Falta mandá-la para lá ([go]).
    public func drop(_ at: CGRect, speed: CGSize, page: CGSize) {
        window.drop(at: spot(at), speedX: Float(speed.width), speedY: Float(speed.height), width: Float(page.width), height: Float(page.height))
    }
    /// A puxar a grande para baixo, o dedo foi [dx] para um lado. true: passou a ir para esse.
    public func lean(_ dx: CGFloat, width: CGFloat) -> Bool { window.lean(dx: Float(dx), width: Float(width)) }
    /// De onde se vê para o canto dela.
    public func go(_ from: CGRect, to: CGRect, now: Double, speed: CGSize = .zero) {
        window.go(from: spot(from), to: spot(to), now: now, speedX: Float(speed.width), speedY: Float(speed.height))
    }

    /// Onde se vê, com o canto dela em [corner].
    public func at(_ corner: CGRect, _ now: Double) -> CGRect {
        let at = window.at(corner: spot(corner), now: now)
        return CGRect(x: CGFloat(at.left), y: CGFloat(at.top), width: CGFloat(at.width), height: CGFloat(at.height))
    }

    public func rests(_ now: Double) -> Bool { window.rests(now: now) }

    private func spot(_ r: CGRect) -> GoatShared.Spot { GoatShared.Spot(left: Float(r.minX), top: Float(r.minY), width: Float(r.width), height: Float(r.height)) }
}

/// O menu do telemóvel: uma barra a flutuar por cima da página, que a ler para baixo encolhe para um botão redondo; a cápsula do separador em que se está
/// escorrega para outro, e com o dedo parado nela é uma lente que vai com ele.
public final class PhoneMenu {
    private let menu: GoatShared.PhoneMenu
    private let count: Int

    public init(count: Int) { (menu, self.count) = (GoatShared.PhoneMenu(count: Int32(count)), count) }

    /// O fim da barra, acima do fim do ecrã; e o que a página deixa livre no fim, a contar daí.
    public static let bottom = CGFloat(GoatShared.PhoneMenu.companion.BOTTOM)
    /// Dos lados da página à barra, e da beira da barra à cápsula de um separador.
    public static let side = CGFloat(GoatShared.PhoneMenu.companion.SIDE), inset = CGFloat(GoatShared.PhoneMenu.companion.INSET)
    /// Quanto a barra cresce em cada ponta com a lente (em [Frame.bar] já lá está).
    public static let swell = CGFloat(GoatShared.PhoneMenu.companion.SWELL)
    /// [window]: a altura do canal em pequeno, se está num canto de baixo.
    public static func room(window: CGFloat) -> CGFloat { CGFloat(GoatShared.PhoneMenu.companion.room(window: Float(window))) }
    /// Os cantos de cima, a contar do cimo da página; e o que fica entre a barra e o canal em pequeno.
    public static let head = CGFloat(GoatShared.PhoneMenu.companion.HEAD), gap = CGFloat(GoatShared.PhoneMenu.companion.GAP)

    public var still: Bool {
        get { menu.still }
        set { menu.still = newValue }
    }

    /// Só o botão, ou vai para lá; o dedo tem a lente; o separador em que se está.
    public var small: Bool { menu.small }
    public var holding: Bool { menu.holding }
    public var page: Int { Int(menu.page) }

    public func place(width: CGFloat, bottom: CGFloat, rtl: Bool) { menu.place(width: Float(width), bottom: Float(bottom), rtl: rtl) }

    /// A página está [top] abaixo do princípio, de [room] que se pode andar. true: a barra mexe-se.
    public func scrolled(_ top: CGFloat, room: CGFloat, now: Double) -> Bool { menu.scrolled(top: Float(top), room: Float(room), now: now) }
    /// Passa para o separador [page] (também para outra página dele); a barra volta toda.
    public func go(_ page: Int, now: Double, jump: Bool = false) { menu.go(page: Int32(page), now: now, jump: jump) }

    /// O dedo pousou, andou (true: chegou a outro separador), está parado (true: pegou agora na lente), largou (o escolhido; nil: nenhum).
    public func press(_ at: CGPoint, now: Double) { menu.press(x: Float(at.x), y: Float(at.y), now: now) }
    public func drag(_ at: CGPoint, now: Double) -> Bool { menu.drag(x: Float(at.x), y: Float(at.y), now: now) }
    public func linger(_ now: Double) -> Bool { menu.linger(now: now) }
    public func release(_ now: Double) -> Int? {
        let to = Int(menu.release(now: now))
        return to < 0 ? nil : to
    }
    public func cancel(_ now: Double) { menu.cancel(now: now) }

    /// Onde fica uma janela deste tamanho num canto da página: em baixo, por cima da barra, ou ao lado do botão quando ela encolhe.
    public func corner(left: Bool, top: Bool, size: CGSize, now: Double) -> CGRect {
        let at = menu.corner(left: left, top: top, width: Float(size.width), height: Float(size.height), head: Float(Self.head), now: now)
        return CGRect(x: CGFloat(at.left), y: CGFloat(at.top), width: size.width, height: size.height)
    }

    /// Onde está cada coisa num momento, a contar do canto da página.
    public struct Frame: Equatable, Sendable {
        public var bar = CGRect.zero, lens = CGRect.zero
        /// Quanto já encolheu, e quanto a cápsula já é uma lente.
        public var shrunk: CGFloat = 0, held: CGFloat = 0
        /// Os separadores, e quanto se vê de cada um, dos nomes e da cápsula. [lit]: o que tem a cor de destaque.
        public var tabs: [CGRect] = [], seen: [Double] = []
        public var words = 1.0, lensSeen = 1.0
        public var lit = 0

        public init() {}
    }

    public func frame(_ now: Double) -> Frame {
        func rect(_ s: GoatShared.Spot) -> CGRect { CGRect(x: CGFloat(s.left), y: CGFloat(s.top), width: max(0, CGFloat(s.width)), height: max(0, CGFloat(s.height))) }
        var f = Frame()
        (f.bar, f.lens) = (rect(menu.bar(now: now)), rect(menu.lens(now: now)))
        (f.shrunk, f.held) = (CGFloat(menu.shrunk(now: now)), CGFloat(menu.held(now: now)))
        f.tabs = (0..<count).map { rect(menu.tab(i: Int32($0), now: now)) }
        f.seen = (0..<count).map { Double(menu.tabSeen(i: Int32($0), now: now)) }
        (f.words, f.lensSeen, f.lit) = (Double(menu.wordSeen(now: now)), Double(menu.lensSeen(now: now)), Int(menu.lit(now: now)))
        return f
    }

    public func rests(_ now: Double) -> Bool { menu.rests(now: now) }
}

/// Os números do canal, num canto da imagem: de um ponto sai uma linha pequena, que cresce para um cartão e volta a ser pequena.
public final class CornerCard {
    /// Os tamanhos, a contar do canto, e quanto se vê da forma, da linha e do cartão.
    public struct Frame: Equatable, Sendable {
        public var width: CGFloat = 0, height: CGFloat = 0, round: CGFloat = 0
        public var seen = 0.0, line = 0.0, card = 0.0

        public init() {}
    }

    private let card: GoatShared.CornerCard

    public init(small: CGSize, round: CGFloat) {
        card = GoatShared.CornerCard(small: GoatShared.Spot(left: 0, top: 0, width: Float(small.width), height: Float(small.height)), round: Float(small.height / 2), bigRound: Float(round))
    }

    public var still: Bool {
        get { card.still }
        set { card.still = newValue }
    }

    public func show(_ now: Double) { card.show(now: now) }
    public func hide(_ now: Double) { card.hide(now: now) }
    public func open(_ size: CGSize, now: Double) { card.open(width: Float(size.width), height: Float(size.height), now: now) }
    /// O que ele diz ocupa agora mais, ou menos.
    public func fit(_ size: CGSize, now: Double) { card.fit(width: Float(size.width), height: Float(size.height), now: now) }
    public func shrink(_ now: Double) { card.shrink(now: now) }

    public func frame(_ now: Double) -> Frame {
        var f = Frame()
        (f.width, f.height, f.round) = (CGFloat(card.width(now: now)), CGFloat(card.height(now: now)), CGFloat(card.round(now: now)))
        (f.seen, f.line, f.card) = (Double(card.seen(now: now)), Double(card.lineSeen(now: now)), Double(card.cardSeen(now: now)))
        return f
    }

    public func closed(_ now: Double) -> Bool { card.closed(now: now) }
    public func rests(_ now: Double) -> Bool { card.rests(now: now) }
}

/// Uma lista em que se pega numa linha para a mudar de sítio: a pílula branca levanta-se com ela, e as outras abrem-lhe caminho. Conta-se em linhas.
public final class LiftList {
    private let list = GoatShared.LiftList()

    public init() {}

    public var still: Bool {
        get { list.still }
        set { list.still = newValue }
    }

    /// A linha em que se está, e se ela está na mão.
    public var chosen: Int { Int(list.chosen) }
    public var lifted: Bool { list.lifted }

    /// As linhas, pela ordem de agora: as que mudaram de lugar vão para lá.
    public func lay(_ keys: [String], now: Double) { list.lay(keys: keys, now: now) }
    public func choose(_ row: Int, now: Double) { list.choose(row: Int32(clamping: row), now: now) }
    public func lift(_ on: Bool, now: Double) { list.lift(on: on, now: now) }
    /// A arrastar: [by] linhas mais para baixo. Devolve quantos lugares muda (−1, 0 ou 1).
    public func drag(_ by: CGFloat) -> Int { Int(list.drag(by: Float(by))) }
    public func press(_ now: Double) { list.press(now: now) }

    /// Onde está a linha [key], onde está a pílula, quanto a da mão já se levantou, e quanto a pílula se afunda ao carregar.
    public func place(_ key: String, _ now: Double) -> CGFloat { CGFloat(list.place(key: key, now: now)) }
    public func pill(_ now: Double) -> CGFloat { CGFloat(list.pill(now: now)) }
    public func held(_ now: Double) -> CGFloat { CGFloat(list.held(now: now)) }
    public func sunk(_ now: Double) -> CGFloat { CGFloat(list.sunk(now: now)) }
    /// A linha [key], a trocar de lugar com a que passa por cima dela, apaga-se um pouco a meio.
    public func dim(_ key: String, _ now: Double) -> Double { Double(list.dim(key: key, now: now)) }
    public func rests(_ now: Double) -> Bool { list.rests(now: now) }
}
