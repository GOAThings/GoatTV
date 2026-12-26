import Accessibility
import GoatCore
import SwiftUI

/// As cores da ilha: as mesmas em todos os temas, sem a cor de destaque.
enum IslandColors {
    static let amber = Theme.hex(0xFFB340)
    static let blue = Theme.hex(0x7FB6FF)
    static let gold = Theme.hex(0xFFC83D)
    static let red = Theme.hex(0xFF5A50)
    static let green = Theme.hex(0x34D17A)
    static let violet = Theme.hex(0xB9A6FF)
    static let grey = Theme.hex(0xA9ABB4)
    /// O que falhou.
    static let failed = Theme.hex(0xFF6B5E)
}

/// O que está à direita: um anel ou um sinal.
enum IslandEnd: Equatable {
    /// A ligar: um pedaço de anel às voltas; [closed], já abriu e o anel fecha-se.
    case turning(Color, closed: Bool = false)
    /// À espera até [until], de [seconds]: o anel enche-se, com os segundos no meio.
    case countdown(until: Date, seconds: Double, Color)
    case mark(String, Color)
}

/// Um botão de um cartão.
struct IslandButton: Equatable {
    let label: String
    let run: () -> Void

    static func == (a: IslandButton, b: IslandButton) -> Bool { a.label == b.label }
}

/// Com isto a ilha cresce e fica um cartão.
struct IslandCard: Equatable {
    /// O que explica, por baixo do título.
    var text: String?
    /// Uma lista curta (as novidades de uma versão).
    var points: [String] = []
    var buttons: [IslandButton] = []
    /// Só se responde a isto: o foco vem para cá mesmo com outra coisa aberta.
    var modal = false
    /// Voltar.
    var onBack: () -> Void = {}

    static func == (a: IslandCard, b: IslandCard) -> Bool {
        a.text == b.text && a.points == b.points && a.buttons == b.buttons && a.modal == b.modal
    }
}

/// As teclas do comando ou do teclado, num painel da ilha.
@MainActor
protocol IslandKeys: AnyObject {
    /// Uma seta. false: para esse lado não há nada, e a tecla é de quem está por trás.
    func move(_ dx: Int, _ dy: Int) -> Bool
    func ok()
    /// Um algarismo, e apagar o último. false: não se escreve aqui.
    func digit(_ n: Int) -> Bool
    func erase() -> Bool
    /// OK mantido. false: não faz nada, e largá-lo é carregar nele.
    func hold() -> Bool
    /// Onde se está, para os testes e para quem ouve o ecrã (na TV).
    var spot: (id: String, spoken: String) { get }
}

extension IslandKeys {
    func digit(_ n: Int) -> Bool { false }
    func erase() -> Bool { false }
    func hold() -> Bool { false }
    var spot: (id: String, spoken: String) { ("island", "") }
}

/// O que não é uma linha nem um cartão com botões (o canal que não abre, o PIN, o caminho das fontes): a ilha toma a forma do que lá está desenhado
/// ([content], que muda sozinho com o que mostra), e as teclas são dele.
struct IslandPanel: Equatable {
    /// O que é: de um para outro a ilha muda de forma.
    let form: String
    /// No meio da imagem, e não em cima.
    var middle = false
    /// Os cantos, nos números da TV.
    var round: CGFloat = 63
    /// É preciso responder-lhe: o resto do ecrã espera, com esta sombra por cima, e tocar fora é Voltar.
    var shade: Double?
    var keys: (any IslandKeys)?
    /// Voltar; nil: não é dele.
    var onBack: (() -> Void)?
    let content: AnyView

    static func == (a: IslandPanel, b: IslandPanel) -> Bool { a.form == b.form && a.middle == b.middle && a.shade == b.shade && a.keys === b.keys }
}

/// O que faz carregar numa linha.
struct IslandTap: Equatable {
    let run: () -> Void

    init(_ run: @escaping () -> Void) { self.run = run }
    static func == (a: IslandTap, b: IslandTap) -> Bool { true }
}

/// Uma mola: quanto demora a responder (segundos) e quanto ressalta (1 = nada).
struct IslandSpring: Equatable {
    let response: Double
    let damping: Double
}

/// O que uma coisa diz na ilha: à esquerda o canal ou um símbolo, ao meio uma ou duas linhas, à direita o anel ou o sinal.
struct IslandPart: Equatable {
    /// O mesmo aviso tem sempre a mesma chave: outra vez, muda no sítio.
    let key: String
    var title: String
    var sub: String?
    var channel: Channel?
    var icon: String?
    var iconColor = IslandColors.blue
    /// O número que se está a escrever, em grande.
    var digits: String?
    var end: IslandEnd?
    /// O que se diz no lugar de [sub] enquanto se espera ([waiting]), com uma luz a passar. O lugar é sempre o do mais comprido dos dois: a ilha não muda de tamanho.
    var wait: String?
    var waiting = false
    var card: IslandCard?
    /// A pequena de que isto fala: não se vê ao lado enquanto se diz.
    var hides: String?
    /// Do que é, quando o resto pode ser igual (outra gravação do mesmo programa).
    var of = ""
    /// O número do canal, mais apagado, antes do título.
    var lead: String?
    /// Carregar na linha (OK, na TV) leva a algum lado.
    var tap: IslandTap?
    /// Em vez de uma linha ou de um cartão, um desenho próprio.
    var panel: IslandPanel?
    /// Como se mexe até aqui; nil: como sempre.
    var spring: IslandSpring?
}

/// Uma pequena: um ponto ou um símbolo, e um texto curto que se volta a ler de segundo a segundo. [of]: do que é (outra gravação).
struct IslandSmall: Equatable, Identifiable {
    static let recording = "recording", sleep = "sleep", behind = "behind"

    let key: String
    var icon: String?
    let color: Color
    var of = ""
    let text: @MainActor () -> String

    var id: String { key }

    static func == (a: IslandSmall, b: IslandSmall) -> Bool { a.key == b.key && a.icon == b.icon && a.color == b.color && a.of == b.of }
}

extension AppNotice {
    /// Como a ilha o diz: em duas linhas quando tem título, com o canal à esquerda e o símbolo à direita.
    var part: IslandPart {
        let look: (icon: String, color: Color) = switch mark {
        case .info: ("info", IslandColors.blue)
        case .done: ("checkmark", IslandColors.green)
        case .warning: ("exclamationmark.triangle.fill", IslandColors.amber)
        case .star: ("star.fill", IslandColors.gold)
        case .unstar: ("star", IslandColors.gold)
        case .record: ("record.circle", IslandColors.red)
        case .bell: ("bell.fill", IslandColors.blue)
        case .off: ("xmark", IslandColors.grey)
        case .sleep: ("moon.fill", IslandColors.violet)
        case .aspect: ("aspectratio", IslandColors.blue)
        case .sound: ("waveform", IslandColors.blue)
        case .picture: ("slider.horizontal.3", IslandColors.blue)
        case .theme: ("paintpalette.fill", IslandColors.blue)
        case .quality: ("sparkles.tv", IslandColors.blue)
        case .source: ("arrow.left.arrow.right", IslandColors.blue)
        }
        var part = IslandPart(key: key, title: title ?? text, sub: title == nil ? nil : sub, channel: channel)
        if channel == nil {
            part.icon = look.icon
            part.iconColor = look.color
        } else {
            part.end = .mark(look.icon, look.color)
        }
        part.hides = mark == .record ? IslandSmall.recording : mark == .sleep ? IslandSmall.sleep : nil
        return part
    }
}

/// O que a TV tem para dizer, e o que a ilha mostra agora. Quem decide é a regra partilhada com o Android (IslandRule); aqui guarda-se o
/// que cada coisa diz e volta-se a perguntar à hora que ela disser.
@MainActor
@Observable
final class IslandHost {
    struct Big: Equatable, Identifiable {
        let id: Int
        var part: IslandPart
    }

    /// A grande que está à vista.
    private(set) var big: Big?
    /// O que está a decorrer sem pedir atenção: a gravar, o temporizador, atrás do direto.
    private(set) var small: [IslandSmall] = []
    private var smallShown = false
    /// Não há mais nada aberto (listas, a barra, o PIN): um cartão com botões fica com as teclas.
    private(set) var free = false
    /// O meio da imagem por cima da qual ela fica, quando não enche a janela; nil: o meio do ecrã.
    private(set) var middle: CGFloat?
    /// A altura a que fica o meio dessa imagem, para o que desce até lá; nil: o meio do ecrã.
    private(set) var deep: CGFloat?
    /// Onde a grande está, ou vai ficar quando parar.
    @ObservationIgnored private var frame = CGRect.zero
    /// O botão escolhido no cartão.
    private(set) var choice = 0
    /// Onde estão os botões do cartão: o meio e o cimo de cada um (para ↑ ↓, quando não cabem numa linha).
    @ObservationIgnored private var spots: [CGPoint] = []

    @ObservationIgnored private let rule = IslandRule()
    @ObservationIgnored private var parts: [String: IslandPart] = [:]
    @ObservationIgnored private var order: [String] = []
    @ObservationIgnored private var lasting: Set<String> = []
    @ObservationIgnored private var timer: Task<Void, Never>?
    @ObservationIgnored private var ids = 0

    /// As pequenas que se veem agora.
    var pills: [IslandSmall] { smallShown && big?.part.panel?.middle != true ? small.filter { $0.key != big?.part.hides } : [] }

    private var panel: IslandPanel? { big?.part.panel }

    /// As teclas são do cartão que está à vista. (O foco fica no leitor, que as passa para aqui: esta camada está por cima dele, e o foco
    /// não chegava aos botões.)
    var hasKeys: Bool {
        if let panel { return panel.keys != nil && (panel.shade != nil || free) }
        guard let card = big?.part.card, !card.buttons.isEmpty else { return false }
        return card.modal || free
    }

    func place(_ button: Int, _ spot: CGPoint) {
        while spots.count <= button { spots.append(.zero) }
        spots[button] = spot
    }

    /// Uma seta: ← → escolhem, e ↑ ↓ também, quando os botões não cabem numa linha. true: a tecla é do cartão.
    func move(_ dx: Int, _ dy: Int) -> Bool {
        guard hasKeys else { return false }
        if let panel { return panel.keys?.move(dx, dy) == true || panel.shade != nil }
        guard let card = big?.part.card else { return false }
        if let to = IslandRule.button(spots, from: choice, dx: dx, dy: dy) {
            choice = to
            if card.buttons.indices.contains(to) { AccessibilityNotification.Announcement(card.buttons[to].label).post() }
            return true
        }
        return dx != 0 || card.modal || spots.contains { $0.y != spots[0].y }
    }

    /// OK no botão escolhido.
    func press() {
        guard hasKeys else { return }
        if let panel { return panel.keys?.ok() ?? () }
        guard let buttons = big?.part.card?.buttons, buttons.indices.contains(choice) else { return }
        buttons[choice].run()
    }

    /// Voltar.
    func back() {
        guard hasKeys else { return }
        if let panel { panel.onBack?() } else { big?.part.card?.onBack() }
    }

    /// Onde se está, no painel que tem as teclas.
    var spot: (id: String, spoken: String) { panel?.keys?.spot ?? ("island", "") }

    /// É preciso responder ao que está à vista.
    var modal: Bool { big?.part.card?.modal == true || panel?.shade != nil }

    /// OK na TV, com uma linha que leva a algum lado à vista. false: não há nenhuma.
    func tapped() -> Bool {
        guard free, let tap = big?.part.tap else { return false }
        tap.run()
        return true
    }

    /// Voltar é do que está à vista. (Uma falha deixa sair do canal com ela à vista.)
    var hasBack: Bool { hasKeys && (panel == nil || panel?.onBack != nil) }

    /// Um algarismo de um teclado, ou apagar o último. false: aqui não se escreve.
    func digit(_ n: Int) -> Bool { hasKeys && panel?.keys?.digit(n) == true }
    func erase() -> Bool { hasKeys && panel?.keys?.erase() == true }
    func hold() -> Bool { hasKeys && panel?.keys?.hold() == true }

    private var now: Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1000) }

    /// Um aviso curto.
    func say(_ part: IslandPart) {
        keep(part)
        rule.say(part.key, chars: part.title.count + (part.sub?.count ?? 0), now: now)
        look()
    }

    /// Uma coisa que dura enquanto [part] não for nil: começa, muda no sítio ou acaba.
    func set(_ key: String, _ kind: IslandKind, _ part: IslandPart?) {
        guard let part else { return finish(key) }
        keep(part)
        if lasting.insert(key).inserted { rule.put(key, kind, now: now) }
        look()
    }

    /// Começa outra vez (outro canal a abrir), ou passa a ser de outro tipo.
    func restart(_ kind: IslandKind, _ part: IslandPart) {
        keep(part)
        lasting.insert(part.key)
        rule.put(part.key, kind, now: now)
        note(part.key, kind)
        look()
    }

    /// Muda o que uma coisa diz, sem a começar outra vez (também depois de acabar, enquanto ainda se vê).
    func change(_ part: IslandPart) {
        guard parts[part.key] != nil, lasting.contains(part.key) || big?.part.key == part.key else { return }
        keep(part)
        look()
    }

    /// Acabou; à vista, fica mais [stay] a dizer [last].
    func finish(_ key: String, stay: Int64 = 0, last: IslandPart? = nil) {
        guard lasting.remove(key) != nil else { return }
        note(key, nil)
        if let last { keep(last) }
        rule.finish(key, now: now, stay: stay)
        look()
    }

    /// As pequenas que há.
    func set(small now: [IslandSmall]) {
        if small != now { small = now }
    }

    func set(middle now: CGFloat?, deep below: CGFloat? = nil) {
        if middle != now { middle = now }
        if deep != below { deep = below }
    }

    func set(frame now: CGRect) { frame = now }

    /// Num iPhone ao alto sai da ilha verdadeira.
    private(set) var roof = false
    func set(roof now: Bool) { if roof != now { roof = now } }
    /// Está a dizer alguma coisa lá em cima, onde estão as horas e a bateria: elas saem da frente.
    var covers: Bool { roof && big != nil && panel?.middle != true }

    /// O caminho de fonte em fonte diz-se aqui (ver ConnectionNotice).
    @ObservationIgnored var tellsSource = false

    /// Abana a cabeça: o que se escreveu não serve.
    private(set) var shakes = 0
    func shake() { shakes += 1 }

    /// Sem comando: um toque em [point] é para a ilha (no cartão, ou em qualquer sítio quando ela espera uma resposta).
    func catches(_ point: CGPoint) -> Bool {
        if let panel { return panel.shade != nil || panel.keys != nil && frame.contains(point) }
        if big?.part.tap != nil { return frame.contains(point) }
        guard let card = big?.part.card else { return false }
        return card.modal || frame.contains(point)
    }

    /// Não há mais nada aberto por cima do vídeo.
    func set(free now: Bool) {
        if free != now { free = now }
    }

    /// Mexeu-se em alguma coisa: as pequenas voltam a ver-se.
    func stir() {
        rule.stir(now: now)
        look()
    }

    /// Durante a abertura da app não se mostra nada.
    func hush(_ on: Bool) {
        quiet = on
        rest()
    }

    // MARK: Uma forma que vem de uma lista de canais

    @ObservationIgnored private var quiet = false
    @ObservationIgnored private var lent = false
    @ObservationIgnored private var waiting: Task<Void, Never>?
    /// Com uma das listas de canais novas, os canais têm aqui o mosaico dela.
    @ObservationIgnored var tileOf: ((Channel) -> ListPicture?)?
    /// Um canal escolhido numa lista vem aí: a ilha não se abre, espera pela forma dele.
    private(set) var expecting = false
    /// A forma que chegou, ainda por pousar.
    private(set) var arrival: IslandArrival?
    private(set) var arrivals = 0
    /// O canal caiu e está a voltar.
    private(set) var reconnecting = false

    private static let arriveMs: Int64 = 2_000, atOnceMs: Int64 = 400

    /// Vem aí uma forma; false: a ilha está ocupada, e não a pode receber.
    func expect() -> Bool {
        guard big == nil, arrival == nil else { return false }
        expecting = true
        rule.arrive(until: now + Self.arriveMs)
        // Se não chegar a vir, a ilha não fica à espera para sempre.
        waiting?.cancel()
        waiting = Task { [weak self] in
            try? await Task.sleep(for: .seconds(1))
            if !Task.isCancelled { self?.expecting = false }
        }
        return true
    }

    /// Chegou: passa a ser a ilha. false: já não há nada para dizer nela.
    func receive(_ shape: IslandArrival) -> Bool {
        waiting?.cancel()
        expecting = false
        guard big != nil else { return false }
        arrival = shape
        arrivals += 1
        return true
    }

    /// Afinal já não vem nada.
    func release() {
        waiting?.cancel()
        expecting = false
    }

    /// Pousou.
    func landed() { arrival = nil }

    /// O próximo "a abrir" mostra-se logo.
    func atOnce() { rule.arrive(until: now + Self.atOnceMs) }

    /// Um menu, ou a lista de canais, está aberto no sítio da ilha: os avisos esperam que ele feche.
    func lend(_ on: Bool) {
        guard lent != on else { return }
        lent = on
        rest()
    }

    /// Está à vista uma pergunta que não esperou: o menu que estiver aberto recolhe-se. (Na TV as teclas são do menu, e é ela que espera.)
    private(set) var asks = false

    private func rest() {
        #if os(tvOS)
        rule.hush(quiet || lent, now: now)
        #else
        rule.hush(quiet, now: now)
        rule.hold(lent, now: now)
        #endif
        look()
    }

    private func note(_ key: String, _ kind: IslandKind?) {
        let drops = kind == .reconnecting
        if key == "connection", reconnecting != drops { reconnecting = drops }
    }

    private func keep(_ part: IslandPart) {
        if parts.updateValue(part, forKey: part.key) == nil { order.append(part.key) }
        // As frases são chaves delas próprias: não se guardam para sempre.
        if order.count > 40, let i = order.firstIndex(where: { $0 != big?.part.key && !lasting.contains($0) }) { parts[order.remove(at: i)] = nil }
    }

    private func look() {
        let at = now
        let look = rule.look(now: at)
        if let key = look.big, let part = parts[key] {
            if big?.part.key == key, big?.part.panel?.form == part.panel?.form {
                if big?.part != part { big?.part = part }
            } else {
                ids += 1
                choice = 0
                spots = []
                big = Big(id: ids, part: part)
            }
        } else if big != nil {
            big = nil
        }
        if smallShown != look.small { smallShown = look.small }
        #if !os(tvOS)
        if asks != rule.asks { asks = rule.asks }
        #endif
        timer?.cancel()
        timer = look.next.map { next in
            Task { [weak self] in
                try? await Task.sleep(for: .milliseconds(max(1, next - at)))
                if !Task.isCancelled { self?.look() }
            }
        }
    }
}
