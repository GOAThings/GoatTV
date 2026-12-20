import Foundation
import Network
import Observation

/*
 * Diagnóstico da ligação do canal a tocar, como o NetMonitor do Android (Definições → Canal atual → Ligação, o gráfico
 * no vídeo e o aviso "este canal está sempre a parar"). Conta os bytes que chegam do servidor e quanto vídeo trazem, e
 * compara a velocidade a que chegam com a que o canal precisa. Corre na thread principal, em [sample], de segundo a
 * segundo (o PlayerScreen chama-o enquanto o canal está aberto).
 */

/// O que a ligação do canal a tocar explica: o veredicto da página Ligação, do gráfico e do aviso.
enum NetVerdict {
    /// Ainda não há segundos suficientes para dizer.
    case measuring
    case good
    /// Chega menos do que o canal precisa: o vídeo de reserva vai-se gastando até parar.
    case slow
    /// Chega o suficiente, mas o servidor pára de mandar de vez em quando.
    case gaps
    /// O servidor demora a responder (os canais demoram a abrir).
    case slowReply
}

/// Por onde a TV está ligada. O tvOS não diz a banda nem a força do Wi-Fi.
struct NetLink: Equatable {
    var wifi = false
    var cable = false
}

struct NetState {
    var verdict = NetVerdict.measuring
    /// O que chega do servidor enquanto o player lê (média dos últimos 20 s).
    var gettingKbps: Int?
    /// O débito do canal, medido (bytes por segundo de vídeo).
    var needsKbps: Int?
    /// Vídeo já descarregado, à frente do que se está a ver.
    var bufferMs: Int64 = 0
    /// Mediana do tempo até o servidor começar a responder.
    var replyMs: Int64?
    /// Paragens neste canal nos últimos 10 minutos.
    var stops = 0
    /// Velocidade de segundo a segundo, no último minuto (Mbit/s), para o gráfico.
    var history: [Double] = []
    var link = NetLink()

    /// As paragens que pedem um aviso: tantas em 10 minutos, com a causa à vista.
    var needsHint: Bool { stops >= 3 && (verdict == .slow || verdict == .gaps) }
}

/// O que o leitor diz a cada segundo (ver PlayerEngine.netSample).
struct NetSample {
    /// Bytes que chegaram do servidor desde o primeiro canal.
    var bytes: Int64
    var bufferMs: Int64
    /// O tempo até responder da ligação a dar (-1 = ainda não respondeu).
    var replyMs: Int64
    var playing: Bool
    var paused: Bool
    var reconnects: Int
}

@MainActor
@Observable
final class NetMonitor {
    private struct Sample {
        let bytes: Int64, wallMs: Int64, mediaMs: Int64, bufferMs: Int64, loading: Bool
    }

    private(set) var state = NetState()

    @ObservationIgnored private var samples: [Sample] = []
    @ObservationIgnored private var stopTimes: [Int64] = []
    @ObservationIgnored private var replies: [Int64] = []
    @ObservationIgnored private var lastReply: Int64 = -1
    @ObservationIgnored private var lastBytes: Int64 = 0
    @ObservationIgnored private var lastAt: Int64 = 0
    @ObservationIgnored private var lastBuffer: Int64 = 0
    @ObservationIgnored private var lastPlaying = false
    @ObservationIgnored private var lastReconnects = 0
    @ObservationIgnored private var link = NetLink()
    @ObservationIgnored private let path = NWPathMonitor()

    init() {
        path.pathUpdateHandler = { [weak self] p in
            let l = NetLink(wifi: p.usesInterfaceType(.wifi), cable: p.usesInterfaceType(.wiredEthernet))
            Task { @MainActor in self?.link = l }
        }
        path.start(queue: .global(qos: .utility))
    }

    /// Outro canal: começa do zero.
    func reset() {
        samples.removeAll()
        stopTimes.removeAll()
        replies.removeAll()
        lastReply = -1
        lastAt = 0
        lastPlaying = false
        lastReconnects = 0
        state = NetState(link: link)
    }

    /// Uma medição; chamar de segundo a segundo enquanto o canal está aberto ([s] nil: nada aberto).
    func sample(_ s: NetSample?) {
        guard let s else {
            lastAt = 0
            return
        }
        let now = Int64(ProcessInfo.processInfo.systemUptime * 1000)
        // O vídeo parou para carregar (ou caiu e voltou a ligar) depois de já estar a dar.
        if lastAt != 0, (lastPlaying && !s.playing && !s.paused) || s.reconnects > lastReconnects {
            stopTimes.append(now)
        }
        if s.replyMs >= 0, s.replyMs != lastReply {
            replies.append(s.replyMs)
            if replies.count > 9 { replies.removeFirst() }
        }
        lastReply = s.replyMs
        if lastAt != 0, s.bytes >= lastBytes {
            let wall = now - lastAt
            // Vídeo que chegou: o que o buffer cresceu mais o que se viu entretanto.
            let media = max(0, s.bufferMs - lastBuffer + (lastPlaying ? wall : 0))
            let arrived = s.bytes - lastBytes
            // O GoatCore deixa de ler com o buffer cheio: só conta como "a ler" o segundo em que chegou alguma coisa.
            samples.append(Sample(bytes: arrived, wallMs: wall, mediaMs: media, bufferMs: s.bufferMs, loading: arrived > 0))
            if samples.count > 60 { samples.removeFirst() }
        }
        lastBytes = s.bytes
        lastAt = now
        lastBuffer = s.bufferMs
        lastPlaying = s.playing
        lastReconnects = s.reconnects
        stopTimes.removeAll { now - $0 > 10 * 60_000 }
        state = evaluate(buffer: s.bufferMs)
    }

    private func evaluate(buffer: Int64) -> NetState {
        // Com o buffer cheio o leitor deixa de ler: vale a última velocidade medida (no último minuto).
        let getting = speedKbps(Array(samples.suffix(20))) ?? speedKbps(samples)
        let needs = measuredKbps()
        let sorted = replies.sorted()
        let reply = sorted.isEmpty ? nil : sorted[sorted.count / 2]
        // Para onde vai o buffer nos últimos 20 s (ms de vídeo por segundo).
        let window = samples.suffix(20)
        let wall = max(1, window.reduce(0) { $0 + $1.wallMs })
        let trend = window.count >= 10 ? (window.last!.bufferMs - window.first!.bufferMs) * 1000 / wall : 0
        let stops = stopTimes.count
        let verdict: NetVerdict
        if samples.count < 8 {
            verdict = .measuring
        } else if let needs, let getting, Double(getting) < Double(needs) * 0.9, stops > 0 || trend < -200 {
            verdict = .slow
        } else if stops >= 2 {
            verdict = .gaps
        } else if let reply, reply > 2_500 {
            verdict = .slowReply
        } else if getting == nil && buffer < 2_000 {
            // Nada medido e nada em reserva: ainda não se sabe.
            verdict = .measuring
        } else {
            verdict = .good
        }
        // Gráfico: média de 3 s, só com o leitor a ler.
        var last = 0.0
        let history = samples.indices.map { i -> Double in
            let around = samples[max(0, i - 2)...i].filter(\.loading)
            let ms = around.reduce(0) { $0 + $1.wallMs }
            if ms > 0 { last = Double(around.reduce(0) { $0 + $1.bytes }) * 8 / Double(ms) / 1000 }
            return last
        }
        return NetState(verdict: verdict, gettingKbps: getting, needsKbps: needs, bufferMs: buffer, replyMs: reply,
                        stops: stops, history: history, link: link)
    }

    /// O que chegou enquanto o leitor lia, nestas medições (precisa de 3 s a ler para dizer).
    private func speedKbps(_ from: [Sample]) -> Int? {
        let reading = from.filter(\.loading)
        let ms = reading.reduce(0) { $0 + $1.wallMs }
        return ms >= 3_000 ? Int(reading.reduce(0) { $0 + $1.bytes } * 8 / ms) : nil
    }

    /// Bytes por segundo de vídeo, no último minuto (precisa de pelo menos 5 s de vídeo para dizer).
    private func measuredKbps() -> Int? {
        let media = samples.reduce(0) { $0 + $1.mediaMs }
        guard media >= 5_000 else { return nil }
        return Int(samples.reduce(0) { $0 + $1.bytes } * 8 / media)
    }
}

/// Kbit/s em Mbit/s, com uma casa decimal ("4.1").
func mbps(_ kbps: Int) -> String { String(format: "%.1f", Double(kbps) / 1000) }
