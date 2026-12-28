import Foundation
import GoatShared

/// Um programa que já deu, por gravar do arquivo do servidor (o catch-up): fica na lista ([Schedule.aired]) até estar todo no disco. Pára e continua de
/// onde ia quando a ligação faz falta (o fornecedor só deixa uma) ou a app acaba a meio. Os endereços pedem-se ao abrir, e não se guardam. O mesmo que o
/// AiredProgramme do Android.
public struct AiredProgramme: Equatable, Sendable {
    /// O mesmo da gravação que vai ser (e do ficheiro dela).
    public var id: String
    public var playlistId: String
    public var channelKey: String
    public var channelName: String
    public var logo: String?
    public var title: String
    /// O programa no guia.
    public var startMs: Int64
    public var endMs: Int64
    /// O que se pede ao servidor: o programa com as margens (ver [AiredRecording.window]).
    public var fromMs: Int64
    public var toMs: Int64
    public var groupId: String?
    /// O que já está no ficheiro: tempo de vídeo e bytes.
    public var savedMs: Int64 = 0
    public var bytes: Int64 = 0

    public init(id: String, playlistId: String, channelKey: String, channelName: String, logo: String?, title: String, startMs: Int64, endMs: Int64,
                fromMs: Int64, toMs: Int64, groupId: String? = nil, savedMs: Int64 = 0, bytes: Int64 = 0) {
        self.id = id
        self.playlistId = playlistId
        self.channelKey = channelKey
        self.channelName = channelName
        self.logo = logo
        self.title = title
        self.startMs = startMs
        self.endMs = endMs
        self.fromMs = fromMs
        self.toMs = toMs
        self.groupId = groupId
        self.savedMs = savedMs
        self.bytes = bytes
    }

    public var wantedMs: Int64 { shared.wantedMs }
    public var percent: Int { Int(shared.percent) }
    public func same(_ playlistId: String, _ channelKey: String, _ startMs: Int64) -> Bool {
        self.playlistId == playlistId && self.channelKey == channelKey && self.startMs == startMs
    }

    var shared: GoatShared.AiredProgramme {
        GoatShared.AiredProgramme(id: id, playlistId: playlistId, channelKey: channelKey, channelName: channelName, logo: logo, title: title, startMs: startMs, endMs: endMs,
                                  fromMs: fromMs, toMs: toMs, groupId: groupId, savedMs: savedMs, bytes: bytes)
    }

    public var json: JSON {
        func n(_ v: Int64) -> JSON { .number(Double(v)) }
        return .object([
            "id": .string(id), "playlistId": .string(playlistId), "channelKey": .string(channelKey), "channelName": .string(channelName),
            "logo": logo.map(JSON.string) ?? .null, "title": .string(title), "startMs": n(startMs), "endMs": n(endMs), "fromMs": n(fromMs), "toMs": n(toMs),
            "groupId": groupId.map(JSON.string) ?? .null, "savedMs": n(savedMs), "bytes": n(bytes),
        ])
    }

    /// Sem id, ou sem nada para pedir, não se lê.
    public init?(json o: JSON) {
        func l(_ k: String) -> Int64 { o[k]?.double.flatMap { $0.isFinite ? Int64($0) : nil } ?? 0 }
        guard let id = o["id"]?.string, l("toMs") > l("fromMs") else { return nil }
        self.init(id: id, playlistId: o["playlistId"]?.string ?? "", channelKey: o["channelKey"]?.string ?? "", channelName: o["channelName"]?.string ?? "",
                  logo: o["logo"]?.string, title: o["title"]?.string ?? "", startMs: l("startMs"), endMs: l("endMs"), fromMs: l("fromMs"), toMs: l("toMs"),
                  groupId: o["groupId"]?.string, savedMs: l("savedMs"), bytes: l("bytes"))
    }
}

/// As regras, do núcleo partilhado (AiredRecording.kt).
public enum AiredRecording {
    /// Como se pode ligar agora ao servidor para gravar: não se pode; com a ligação do leitor, que não está a ser usada; ou ao lado do que se vê (a
    /// conta deixa mais ligações).
    public enum Room: Sendable { case full, alone, beside }

    /// O programa com as margens, sem passar do que o servidor já tem guardado.
    public static func window(_ startMs: Int64, _ endMs: Int64, _ beforeMin: Int, _ afterMin: Int, now: Int64) -> RecordingPlan.Window {
        let w = GoatShared.AiredRecording.shared.window(startMs: startMs, endMs: endMs, beforeMin: Int32(clamping: beforeMin), afterMin: Int32(clamping: afterMin), nowMs: now)
        return RecordingPlan.Window(fromMs: w.fromMs, toMs: w.toMs)
    }

    public static func complete(savedMs: Int64, wantedMs: Int64) -> Bool { GoatShared.AiredRecording.shared.complete(savedMs: savedMs, wantedMs: wantedMs) }

    /// Quanto esperar antes de ligar outra vez, depois de [stuck] vezes seguidas sem avançar nada; nil = desiste.
    public static func retryMs(_ stuck: Int) -> Int64? { GoatShared.AiredRecording.shared.retryMs(stuck: Int32(clamping: stuck))?.int64Value }

    /// Pode gravar agora? [watching]: o leitor está a usar a conta deste programa; [others]: as outras ligações abertas nela; [limit]: quantas deixa
    /// (nil = não se sabe, e conta-se com uma).
    public static func room(watching: Bool, others: Int, limit: Int?) -> Room {
        let rules = GoatShared.AiredRecording.shared
        let r = rules.room(watching: watching, others: Int32(clamping: others), limit: limit.map { KotlinInt(value: Int32(clamping: $0)) })
        return r == rules.ROOM_ALONE ? .alone : r == rules.ROOM_BESIDE ? .beside : .full
    }
}

/// Apagar sozinhas as gravações antigas (as regras são as do Android, RecordingKeep.kt).
public enum RecordingKeep {
    /// Quando se apaga [info]; nil = nunca (ainda a gravar, ou sem a definição).
    public static func deletesAt(_ info: RecordingInfo, _ schedule: Schedule) -> Int64? {
        guard schedule.keepDays > 0, !info.recording else { return nil }
        return GoatShared.RecordingKeep.shared.deletesAt(savedAtMs: info.savedAtMs ?? info.fileEndMs, keepDays: Int32(clamping: schedule.keepDays), keepSinceMs: schedule.keepSinceMs)
    }

    /// Quando se apaga mesmo: nunca sem a lista o ter dito durante uns dias ([Schedule.told]).
    public static func due(_ info: RecordingInfo, _ schedule: Schedule, now: Int64) -> Int64? {
        deletesAt(info, schedule).map { GoatShared.RecordingKeep.shared.due(deletesAtMs: $0, toldMs: schedule.told[info.id] ?? -1, nowMs: now) }
    }

    /// Toma nota das que a lista passa agora a dizer que se vão apagar.
    public static func tell(_ schedule: inout Schedule, _ list: [RecordingInfo], now: Int64) {
        for info in list {
            guard let at = deletesAt(info, schedule), soon(at, now: now), schedule.told[info.id].map({ $0 > now }) ?? true else { continue }
            schedule.told[info.id] = now
        }
    }

    /// Falta pouco: a lista das gravações diz o dia.
    public static func soon(_ deletesAtMs: Int64, now: Int64) -> Bool { GoatShared.RecordingKeep.shared.soon(deletesAtMs: deletesAtMs, nowMs: now) }

    /// A definição passou a [days]: os dias contam a partir de agora. Igual, fica como estava.
    public static func set(_ schedule: inout Schedule, days: Int, now: Int64) {
        guard schedule.keepDays != days else { return }
        (schedule.keepDays, schedule.keepSinceMs, schedule.told) = (days, now, [:])
    }
}

/// Escreve no ficheiro o que as ligações ao arquivo do servidor vão dando, a continuar do que já lá está ([AiredProgramme.savedMs]): salta o que o
/// servidor dá antes do ponto pedido (ele trabalha ao minuto) e corta no fim do programa. De um só lado de cada vez (não se protege).
public final class AiredWriter {
    public enum Step: Sendable {
        case more
        /// Chegou ao fim do programa.
        case ended
        /// O servidor deu outra coisa: não se pode gravar.
        case notTs
    }

    public private(set) var savedMs: Int64
    public private(set) var bytes: Int64
    private let wantedMs: Int64
    private let file: FileHandle
    private var scanner = TsScanner()
    private var span = GoatShared.MediaSpan()
    private var base: Int64 = 0
    private var skip: Int64 = 0
    private var pos: Int64 = 0
    /// De onde se escreve nesta ligação (-1: ainda se está a saltar) e onde o programa acaba nela (-1: ainda não chegou).
    private var writeFrom: Int64 = 0
    private var endAt: Int64 = -1

    public init(_ out: URL, programme: AiredProgramme) throws {
        let files = FileManager.default
        try files.createDirectory(at: out.deletingLastPathComponent(), withIntermediateDirectories: true)
        if !files.fileExists(atPath: out.path) { files.createFile(atPath: out.path, contents: nil) }
        file = try FileHandle(forWritingTo: out)
        // O que se escreveu depois da última vez que se tomou nota (a app acabou a meio) volta a pedir-se.
        bytes = min(programme.bytes, Int64(try file.seekToEnd()))
        savedMs = bytes == 0 ? 0 : programme.savedMs
        wantedMs = programme.wantedMs
        try file.truncate(atOffset: UInt64(bytes))
        try file.seek(toOffset: UInt64(bytes))
    }

    public func close() { try? file.close() }

    /// Uma ligação nova, que começa [skipMs] antes do ponto onde se vai; negativo se só tem de mais à frente (um portal começa no programa, e não na
    /// margem).
    public func begin(skipMs: Int64) throws {
        // (Um arquivo sem horas que caiu a meio: não se sabe onde ia, começa-se do princípio.)
        if savedMs == 0, bytes > 0 {
            bytes = 0
            try file.truncate(atOffset: 0)
            try file.seek(toOffset: 0)
        }
        (base, skip, pos, endAt) = (savedMs + max(0, -skipMs), max(0, skipMs), 0, -1)
        // Sem nada para saltar escreve-se logo; senão, da primeira imagem que já passou do ponto.
        writeFrom = skip < Self.skipMinMs ? 0 : -1
        span = GoatShared.MediaSpan()
        scanner = TsScanner()
        scanner.onTime = { [unowned self] offset, time in
            self.span.onTime(timeMs: time)
            let ms = self.span.ms
            if self.writeFrom < 0, ms >= self.skip { self.writeFrom = offset }
            if self.endAt < 0, self.base + max(0, ms - self.skip) >= self.wantedMs { self.endAt = offset }
        }
        scanner.reset(at: 0)
    }

    public func feed(_ data: Data) throws -> Step {
        let n = Int64(data.count)
        guard n > 0 else { return .more }
        data.withUnsafeBytes { scanner.feed($0) }
        if scanner.isTs == false { return .notTs }
        // Um arquivo sem horas: não se sabe onde vai, escreve-se tudo.
        if writeFrom < 0, span.ms == 0, pos > Self.noClockBytes { writeFrom = pos }
        if writeFrom >= 0 {
            // O primeiro pacote pode ter começado no bocado anterior: começa-se no seguinte.
            while writeFrom < pos { writeFrom += Int64(TsScanner.packet) }
            let a = min(max(writeFrom - pos, 0), n), b = endAt >= 0 ? min(max(endAt - pos, a), n) : n
            if b > a {
                try file.write(contentsOf: data[(data.startIndex + Int(a))..<(data.startIndex + Int(b))])
                bytes += b - a
                writeFrom = pos + b
            }
            // (No mesmo bocado podem vir imagens para lá do fim.)
            if endAt >= 0 { savedMs = wantedMs } else if span.ms > 0 { savedMs = base + max(0, span.ms - skip) }
        }
        pos += n
        return endAt >= 0 ? .ended : .more
    }

    /// O servidor acabou de dar. Num arquivo sem horas, o fim que ele deu é o do programa. (Só conta o que esta ligação deu: uma resposta vazia não acaba
    /// nada.)
    public func finish() {
        if span.ms == 0, pos > Self.noClockBytes { savedMs = wantedMs }
    }

    private static let skipMinMs: Int64 = 1_500
    private static let noClockBytes: Int64 = 4 * 1024 * 1024
}
