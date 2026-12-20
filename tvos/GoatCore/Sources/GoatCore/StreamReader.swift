import Foundation

/// Quem traz um canal que não é uma ligação HTTP seguida (um HLS, um RTMP, um RTSP, um UDP): lê numa thread sua e
/// entrega o stream por ordem.
public protocol StreamReader: AnyObject, Sendable {
    /// O que chegou, pela ordem do stream.
    var onData: ((Data) -> Void)? { get set }
    /// O fim: nil quando acabou, o erro quando caiu.
    var onEnd: ((Error?) -> Void)? { get set }
    /// Enquanto disser que sim, espera antes de ler mais (o motor tem muito à frente).
    var shouldWait: (() -> Bool)? { get set }

    func start()
    func stop()
}

/// Um ficheiro que se lê de onde se quiser (um MP4 com o índice no fim, um Matroska a começar a meio), para o FFmpeg.
public protocol ByteSource: AnyObject, Sendable {
    var length: Int64 { get }

    /// Até [count] bytes a partir de [position], à espera deles; vazio no fim do ficheiro. Só de uma thread.
    func read(at position: Int64, count: Int) throws -> Data

    /// Larga o ficheiro já (de qualquer thread): uma leitura à espera acaba com um erro.
    func close()
}

/// Um ficheiro no disco (uma gravação).
public final class FileByteSource: ByteSource, @unchecked Sendable {
    public let length: Int64
    private let file: FileHandle
    private let lock = NSLock()
    private var closed = false

    public init(_ url: URL) throws {
        file = try FileHandle(forReadingFrom: url)
        length = Int64(try file.seekToEnd())
    }

    public func read(at position: Int64, count: Int) throws -> Data {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else { throw HlsReader.Failure.network("closed") }
        try file.seek(toOffset: UInt64(max(0, position)))
        return try file.read(upToCount: count) ?? Data()
    }

    public func close() {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else { return }
        closed = true
        try? file.close()
    }
}

/// Um ficheiro em HTTP num servidor que aceita Range: uma ligação de cada vez (o fornecedor pode só deixar uma), que
/// continua a ler para a frente; um salto para longe fecha-a e abre outra nesse ponto.
public final class HttpByteSource: NSObject, ByteSource, URLSessionDataDelegate, @unchecked Sendable {
    public let length: Int64
    private let url: URL
    private let headers: [String: String]
    /// O início do ficheiro, que já chegou pela primeira ligação.
    private let head: Data

    private let lock = NSCondition()
    // Protegido por lock.
    private var session: URLSession?
    private var task: URLSessionDataTask?
    private var buffer = Data()
    /// Onde começa o [buffer] no ficheiro.
    private var start: Int64 = 0
    private var finished = false
    private var failure: String?
    private var paused = false
    private var closed = false
    private var fetched: Int64 = 0

    private static let high = 8 << 20
    private static let low = 2 << 20
    /// Um salto para a frente mais curto do que isto lê-se e deita-se fora: abrir outra ligação demorava mais.
    private static let nearBytes: Int64 = 1 << 20
    private static let attempts = 5

    public init(_ url: URL, headers: [String: String], length: Int64, head: Data = Data()) {
        self.url = url
        self.headers = headers
        self.length = length
        self.head = head
    }

    /// Os bytes que chegaram da rede até agora.
    public var bytes: Int64 {
        lock.lock()
        defer { lock.unlock() }
        return fetched
    }

    public func read(at position: Int64, count: Int) throws -> Data {
        if position >= length || count <= 0 { return Data() }
        if position < Int64(head.count) {
            let from = head.startIndex + Int(position)
            return Data(head[from..<min(head.endIndex, from + count)])
        }
        var tries = 0
        lock.lock()
        defer { lock.unlock() }
        while true {
            if closed { throw HlsReader.Failure.network("closed") }
            let ahead = position - start
            if task == nil || ahead < 0 || ahead > Int64(buffer.count) + Self.nearBytes {
                open(at: position)
                continue
            }
            if ahead > 0 {
                let skip = min(Int(ahead), buffer.count)
                buffer = Data(buffer.dropFirst(skip))
                start += Int64(skip)
            }
            if start == position, !buffer.isEmpty {
                let out = Data(buffer.prefix(count))
                buffer.removeFirst(out.count)
                start += Int64(out.count)
                resumeIfLow()
                return out
            }
            if finished {
                // Caiu a meio (ou o fornecedor ainda não largou a ligação anterior): outra, daqui.
                tries += 1
                guard tries < Self.attempts else { throw HlsReader.Failure.network(failure ?? "the connection closed early") }
                closeTask()
                _ = lock.wait(until: Date().addingTimeInterval(0.4 * Double(tries)))
                continue
            }
            resumeIfLow()
            lock.wait()
        }
    }

    public func close() {
        lock.lock()
        closed = true
        closeTask()
        lock.broadcast()
        lock.unlock()
    }

    /// Com o lock.
    private func resumeIfLow() {
        guard paused, buffer.count < Self.low else { return }
        paused = false
        task?.resume()
    }

    /// Com o lock.
    private func closeTask() {
        session?.invalidateAndCancel()
        session = nil
        task = nil
    }

    /// Com o lock: a ligação a partir de [position].
    private func open(at position: Int64) {
        closeTask()
        buffer = Data()
        start = position
        finished = false
        failure = nil
        paused = false
        let config = URLSessionConfiguration.ephemeral
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        // Com a ligação em pausa (muito à frente) também conta: o que cair volta a abrir-se.
        config.timeoutIntervalForRequest = 30
        config.httpMaximumConnectionsPerHost = 1
        let s = URLSession(configuration: config, delegate: self, delegateQueue: nil)
        var request = URLRequest(url: url)
        for (k, v) in headers { request.setValue(v, forHTTPHeaderField: k) }
        request.setValue("bytes=\(position)-", forHTTPHeaderField: "Range")
        let t = s.dataTask(with: request)
        session = s
        task = t
        t.resume()
    }

    public func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                           completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        lock.lock()
        defer { lock.unlock() }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard task === dataTask, status == 206 || status == 200 && start == 0 else {
            if task === dataTask {
                failure = "HTTP \(status)"
                finished = true
                lock.broadcast()
            }
            completionHandler(.cancel)
            return
        }
        completionHandler(.allow)
    }

    public func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        lock.lock()
        defer { lock.unlock() }
        guard task === dataTask else { return }
        buffer.append(data)
        fetched += Int64(data.count)
        if !paused, buffer.count > Self.high {
            paused = true
            dataTask.suspend()
        }
        lock.broadcast()
    }

    public func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        lock.lock()
        defer { lock.unlock() }
        guard self.task === task else { return }
        if failure == nil { failure = error?.localizedDescription }
        finished = true
        lock.broadcast()
    }
}
