import Foundation
import GoatCore

/// Uma ligação ao fornecedor pela qual a seguinte espera (ele só deixa uma).
protocol ProviderLine: AnyObject, Sendable {
    /// Já fechou (e não volta a ligar).
    var isDone: Bool { get }
    /// Espera até [seconds] que feche; true se fechou.
    func waitDone(seconds: Double) -> Bool
}

/// De onde vem o vídeo de um programa que já deu: as tentativas, e a hora a que elas começam (o servidor trabalha ao minuto; um portal Stalker dá sempre
/// o programa inteiro).
struct AiredSource: Sendable {
    let candidates: [StreamCandidate]
    let startMs: Int64
    let userAgent: String
    let referrer: String?
}

/// Copia um programa que já deu do arquivo do servidor para [out], a continuar do que lá está ([AiredProgramme.savedMs]). Lê tão depressa quanto o
/// servidor der. Cai a ligação: pede o resto a partir de onde ia. Corre numa thread sua ([start]); [stop] pára onde vai, e mais tarde outra continua. O
/// AiredCopy do Android.
///
/// [beside]: ao lado do que se está a ver (outra ligação da conta); senão é a única, e quem abrir um canal fecha-a (ver ChannelFeed.aired).
final class AiredCopy: ProviderLine, @unchecked Sendable {
    enum End: Sendable {
        /// Tudo no disco.
        case done
        /// Parou-se ([stop]): é para continuar.
        case paused
        /// O servidor não deixa ligar, ou deixou de dar a meio: vale a pena tentar mais tarde.
        case later
        /// O servidor já não tem (o resto de)ste programa, ou não o dá num formato que se possa gravar.
        case gone
        case noSpace
    }

    typealias Origin = @Sendable (_ positionMs: Int64) async -> AiredSource?

    let programme: AiredProgramme
    let beside: Bool
    private let out: URL
    private let source: Origin
    private let freeBytes: @Sendable () -> Int64
    /// A ligação anterior, que tem de fechar primeiro.
    private let previous: [any ProviderLine]
    private let onProgress: @Sendable (_ savedMs: Int64, _ bytes: Int64) -> Void
    private let onEnd: @Sendable (_ end: End, _ savedMs: Int64, _ bytes: Int64) -> Void

    private let lock = NSCondition()
    // Protegidos por lock.
    private var stopping = false
    private var done = false
    private var line: AiredLine?

    init(programme: AiredProgramme, beside: Bool, out: URL, source: @escaping Origin, previous: [any ProviderLine], freeBytes: @escaping @Sendable () -> Int64,
         onProgress: @escaping @Sendable (Int64, Int64) -> Void, onEnd: @escaping @Sendable (End, Int64, Int64) -> Void) {
        self.programme = programme
        self.beside = beside
        self.out = out
        self.source = source
        self.previous = previous
        self.freeBytes = freeBytes
        self.onProgress = onProgress
        self.onEnd = onEnd
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }

    var isStopping: Bool { locked { stopping } }
    var isDone: Bool { locked { done } }

    func waitDone(seconds: Double) -> Bool {
        let deadline = Date().addingTimeInterval(seconds)
        lock.lock()
        defer { lock.unlock() }
        while !done { if !lock.wait(until: deadline) { break } }
        return done
    }

    func start() {
        let thread = Thread { [self] in run() }
        thread.name = "aired-\(programme.id)"
        thread.qualityOfService = .userInitiated
        thread.start()
    }

    func stop() {
        let open: AiredLine? = locked {
            stopping = true
            lock.broadcast()
            return line
        }
        open?.close()
    }

    private func run() {
        var (end, saved, bytes) = (End.later, programme.savedMs, programme.bytes)
        for p in previous { _ = p.waitDone(seconds: TimeshiftRecorder.previousWaitSeconds) }
        do {
            let writer = try AiredWriter(out, programme: programme)
            end = copy(writer)
            (saved, bytes) = (writer.savedMs, writer.bytes)
            writer.close()
        } catch {
            DebugLog.add("Aired: \(programme.title): \(error)")
            if RecordingSpace.mustStop(free: freeBytes()) { end = .noSpace }
        }
        let stopped = locked {
            done = true
            lock.broadcast()
            return stopping
        }
        onEnd(stopped ? .paused : end, saved, bytes)
    }

    private func copy(_ writer: AiredWriter) -> End {
        var stuck = 0
        while !isStopping {
            let before = writer.savedMs
            let result = turn(writer)
            onProgress(writer.savedMs, writer.bytes)
            if isStopping { break }
            if AiredRecording.complete(savedMs: writer.savedMs, wantedMs: programme.wantedMs) { return .done }
            if result.end == .noSpace { return .noSpace }
            stuck = writer.savedMs - before >= Self.progressMs ? 0 : stuck + 1
            guard result.end != .notTs, let wait = AiredRecording.retryMs(stuck) else {
                return result.end == .notTs || result.status == 404 || result.status == 410 ? .gone : .later
            }
            pause(wait)
        }
        return .paused
    }

    /// Espera [ms], ou até se mandar parar.
    private func pause(_ ms: Int64) {
        let until = Date().addingTimeInterval(Double(ms) / 1000)
        lock.lock()
        defer { lock.unlock() }
        while !stopping { if !lock.wait(until: until) { break } }
    }

    /// Uma ligação: pede a partir de onde vai e escreve até ao fim do que o servidor der (ou do programa).
    private func turn(_ writer: AiredWriter) -> AiredLine.Result {
        let from = writer.savedMs
        var last = AiredLine.Result()
        guard let src = ask(from) else { return last }
        for candidate in src.candidates {
            guard !isStopping, let url = URL(string: candidate.url) else { continue }
            // O que o servidor dá antes do ponto pedido (ele trabalha ao minuto) já está no ficheiro.
            do { try writer.begin(skipMs: programme.fromMs + from - src.startMs) } catch {
                if RecordingSpace.mustStop(free: freeBytes()) { last.end = .noSpace }
                return last
            }
            var request = URLRequest(url: url)
            for (k, v) in StreamHeaders.extra(for: candidate.url) { request.setValue(v, forHTTPHeaderField: k) }
            request.setValue(src.userAgent, forHTTPHeaderField: "User-Agent")
            if let referrer = src.referrer, !referrer.isEmpty { request.setValue(referrer, forHTTPHeaderField: "Referer") }
            let open = AiredLine(writer, freeBytes: freeBytes, onProgress: onProgress)
            // (Mandou-se parar entretanto: já não liga.)
            guard locked({ if !stopping { line = open }; return !stopping }) else { break }
            last = open.run(request, hls: candidate.isHLS)
            locked { line = nil }
            // Recusada, ou noutro formato: a tentativa seguinte. Depois de dar alguma coisa, volta-se a pedir daí.
            if writer.savedMs > from || !(last.failed || last.end == .notTs) { break }
        }
        return last
    }

    /// Os endereços para o ponto [positionMs] (um portal Stalker dá-os na hora).
    private func ask(_ positionMs: Int64) -> AiredSource? {
        final class Box: @unchecked Sendable { var value: AiredSource? }
        let box = Box(), ready = DispatchSemaphore(value: 0), source = source
        Task.detached {
            box.value = await source(positionMs)
            ready.signal()
        }
        ready.wait()
        return box.value
    }

    /// Uma ligação que deu menos do que isto não avançou nada.
    private static let progressMs: Int64 = 2_000
}

/// Uma ligação ao arquivo (um pedido só, ou os segmentos de um HLS), do princípio ao fim: [run] só volta quando ela acaba.
private final class AiredLine: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    struct Result {
        enum End { case ended, notTs, noSpace }
        var end = End.ended
        /// Não chegou ao fim: recusada, ou caiu.
        var failed = false
        /// A resposta HTTP, se recusou.
        var status: Int?
    }

    private let writer: AiredWriter
    private let freeBytes: @Sendable () -> Int64
    private let onProgress: @Sendable (Int64, Int64) -> Void
    private let lock = NSLock()
    private let ended = DispatchSemaphore(value: 0)
    // Protegidos por lock (o que chega e o fim vêm de outras threads).
    private var closed = false
    private var result = Result()
    private var task: URLSessionDataTask?
    private var reader: HlsReader?
    private var noted = Date()

    init(_ writer: AiredWriter, freeBytes: @escaping @Sendable () -> Int64, onProgress: @escaping @Sendable (Int64, Int64) -> Void) {
        self.writer = writer
        self.freeBytes = freeBytes
        self.onProgress = onProgress
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }

    func run(_ request: URLRequest, hls: Bool) -> Result {
        if hls { return runHls(request) }
        let queue = OperationQueue()
        queue.maxConcurrentOperationCount = 1
        queue.name = "aired-line"
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 20
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        config.urlCache = nil
        config.httpMaximumConnectionsPerHost = 1
        let session = URLSession(configuration: config, delegate: self, delegateQueue: queue)
        let open: URLSessionDataTask? = locked {
            guard !closed else { return nil }
            task = session.dataTask(with: request)
            return task
        }
        if let open {
            open.resume()
            ended.wait()
        }
        // (A ligação não fica aberta à espera de outro pedido: o fornecedor contava-a.)
        session.invalidateAndCancel()
        return locked { result }
    }

    private func runHls(_ request: URLRequest) -> Result {
        guard let url = request.url else { return result }
        let hls = HlsReader(url: url, headers: request.allHTTPHeaderFields ?? [:]), remux = HlsToTs()
        hls.onData = { [weak self] data in
            let ts = remux.feed(data)
            if let self, !ts.isEmpty, !self.take(ts) { self.close() }
        }
        hls.onEnd = { [weak self] error in
            var status: Int?, foreign = false
            switch error as? HlsReader.Failure {
            case .http(let code): status = code
            case .separate, .notPlaylist, .unsupported: foreign = true
            default: break
            }
            self?.finish(error, status: status, foreign: foreign)
        }
        guard locked({ if !closed { reader = hls }; return !closed }) else { return result }
        hls.start()
        ended.wait()
        return locked { result }
    }

    /// Fecha já a ligação (mandou-se parar, ou já não faz falta).
    func close() {
        let (open, hls): (URLSessionDataTask?, HlsReader?) = locked {
            closed = true
            defer { reader = nil }
            return (task, reader)
        }
        open?.cancel()
        // (Um leitor de HLS mandado parar já não avisa do fim.)
        if let hls {
            hls.stop()
            ended.signal()
        }
    }

    /// O que chegou vai para o ficheiro; false se já não é preciso mais.
    private func take(_ data: Data) -> Bool {
        locked {
            guard !closed else { return false }
            do {
                switch try writer.feed(data) {
                case .more: break
                case .ended: closed = true
                case .notTs: (closed, result.end) = (true, .notTs)
                }
            } catch {
                (closed, result.failed) = (true, true)
                if RecordingSpace.mustStop(free: freeBytes()) { result.end = .noSpace }
            }
            if !closed, Date().timeIntervalSince(noted) >= 3 {
                noted = Date()
                onProgress(writer.savedMs, writer.bytes)
                if RecordingSpace.mustStop(free: freeBytes()) { (closed, result.end) = (true, .noSpace) }
            }
            return !closed
        }
    }

    private func finish(_ error: Error?, status: Int? = nil, foreign: Bool = false) {
        locked {
            if !closed {
                closed = true
                result.failed = error != nil
                if foreign { result.end = .notTs }
                if error == nil { writer.finish() }
            }
            if let status { result.status = status }
        }
        ended.signal()
    }

    // MARK: URLSessionDataDelegate

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse, completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        guard let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) else { return completionHandler(.allow) }
        // Uma recusa (403, 404, conta ocupada…) vê-se logo no cabeçalho, sem esperar pela página de erro.
        locked { (closed, result.failed, result.status) = (true, true, http.statusCode) }
        completionHandler(.cancel)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        if !take(data) { dataTask.cancel() }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) { finish(error) }
}
