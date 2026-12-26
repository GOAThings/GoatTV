import Foundation
import GoatShared

/// O que uma coisa na ilha dos avisos é, da mais importante para a menos (os nomes são os do Kotlin).
public enum IslandKind: String, CaseIterable, Sendable {
    /// Precisa de resposta, ou tem hora marcada: mudar de canal a gravar, "ainda estás a ver?", a app quase a fechar.
    case question = "QUESTION"
    /// O canal caiu e está a voltar.
    case reconnecting = "RECONNECTING"
    /// Um programa com lembrete começa agora.
    case reminder = "REMINDER"
    /// O número que se está a escrever.
    case number = "NUMBER"
    /// O canal não abre: fica à vista até abrir, mas deixa passar o resto, como enquanto ele volta.
    case failed = "FAILED"
    /// Um cartão com botões que pode esperar (este canal está sempre a parar).
    case card = "CARD"
    /// Um aviso curto.
    case notice = "NOTICE"
    /// Um cartão que só informa (há uma versão nova).
    case update = "UPDATE"
    /// A abrir um canal, ou outra fonte dele.
    case tuning = "TUNING"
}

/// O que a ilha mostra agora: a chave do que está em grande, se as pequenas se veem, e quando é que isto muda sozinho.
public struct IslandLook: Equatable, Sendable {
    public let big: String?
    public let small: Bool
    public let next: Int64?
}

/// A ilha: o sítio único dos avisos da app. O que se vê em cada momento é a regra do Android (shared/…/playback/Island.kt): no máximo uma
/// coisa em grande, a mais importante, e as pequenas ao lado. As horas são em ms, num relógio que nunca anda para trás.
public final class IslandRule {
    private let island = GoatShared.Island()

    public init() {}

    /// Quanto fica o visto de que o canal voltou, e o anel cheio de que abriu.
    public static var backMs: Int64 { GoatShared.Island.companion.BACK_MS }
    /// Quanto o nome do canal ainda espera pelo que se vai dizer da ligação dele.
    public static var handMs: Int64 { GoatShared.Island.companion.HAND_MS }
    public static var openedMs: Int64 { GoatShared.Island.companion.OPENED_MS }

    /// Começa (ou muda, no sítio) uma coisa que dura até [finish].
    public func put(_ key: String, _ kind: IslandKind, now: Int64) {
        AppleBridge.shared.islandPut(island: island, key: key, kind: kind.rawValue, now: now)
    }

    /// Acabou o que durava; à vista, fica mais [stay].
    public func finish(_ key: String, now: Int64, stay: Int64 = 0) { island.finish(key: key, now: now, stay: stay) }

    /// Um aviso curto, com um texto de [chars] letras. O mesmo aviso outra vez tem a mesma chave.
    public func say(_ key: String, chars: Int, now: Int64) { island.say(key: key, chars: Int32(clamping: chars), now: now) }

    /// Mexeu-se em alguma coisa: as pequenas voltam a ver-se.
    public func stir(now: Int64) { island.stir(now: now) }

    /// Um canal escolhido numa lista vem a voar para aqui: "a abrir" mostra-se logo, e fica pelo menos até [until].
    public func arrive(until: Int64) { island.arrive(until: until) }

    /// Durante a abertura não se mostra nada; os avisos esperam.
    public func hush(_ on: Bool, now: Int64) { island.hush(on: on, now: now) }

    /// Está um menu aberto por cima, onde se carrega com o dedo ou o rato: os avisos esperam que ele feche, mas uma pergunta vê-se logo.
    public func hold(_ on: Bool, now: Int64) { island.hold(on: on, now: now) }

    /// O que está à frente é uma pergunta.
    public var asks: Bool { island.asks }

    public func look(now: Int64) -> IslandLook {
        let look = island.look(now: now)
        return IslandLook(big: look.big, small: look.small, next: look.next?.int64Value)
    }

    /// "Gravação guardada" de "Gravação guardada: Telejornal"; nil se a frase não é assim.
    public static func title(_ sentence: String, name: String) -> String? {
        GoatShared.Island.companion.title(sentence: sentence, name: name)
    }

    /// O botão de um cartão a que uma seta leva: ← → ([dx]) pela ordem deles, ↑ ↓ ([dy]) à linha de cima ou de baixo; nil se não há nenhum
    /// para esse lado. [spots]: o meio e o cimo de cada um.
    public static func button(_ spots: [CGPoint], from: Int, dx: Int, dy: Int) -> Int? {
        // Em árabe vão da direita para a esquerda: ← é que leva ao seguinte.
        let turned = zip(spots, spots.dropFirst()).contains { abs($0.y - $1.y) < 1 && $0.x > $1.x }
        let to = AppleBridge.shared.islandButton(xs: spots.map { KotlinInt(int: Int32($0.x.rounded())) },
                                                 ys: spots.map { KotlinInt(int: Int32($0.y.rounded())) },
                                                 from: Int32(from), dx: Int32(turned ? -dx : dx), dy: Int32(dy))
        return to < 0 ? nil : Int(to)
    }

    /// O pescoço entre a grande e a pequena que sai dela: a partida, a curva até à outra gota (dois pontos de controlo e a chegada), a linha
    /// para o outro lado dela e a curva de volta; vazio se já não se tocam.
    public static func neck(from a: CGPoint, radius r1: CGFloat, to b: CGPoint, radius r2: CGFloat, stick: CGFloat) -> [CGPoint] {
        let numbers = AppleBridge.shared.islandNeck(x1: a.x, y1: a.y, r1: r1, x2: b.x, y2: b.y, r2: r2, stick: stick).map(\.doubleValue)
        guard numbers.count == 16 else { return [] }
        return stride(from: 0, to: 16, by: 2).map { CGPoint(x: numbers[$0], y: numbers[$0 + 1]) }
    }
}
