import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Alguns servidores IPTV bloqueiam User-Agents desconhecidos: usa-se o do VLC, como no Android.
public let iptvUserAgent = "VLC/3.0.20 LibVLC/3.0.20"

public enum HTTP {
    public static func makeSession(timeout: TimeInterval = 30) -> URLSession {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = timeout
        config.timeoutIntervalForResource = 300
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        config.urlCache = nil
        return URLSession(configuration: config)
    }

    /// Faz o pedido e devolve o corpo e a resposta. Erros de rede saem como [SourceError.offline]; um corpo maior do
    /// que [maxBytes] sai como [SourceError.badResponse], sem o guardar todo em memória. [large]: um corpo que pode ter
    /// centenas de MB (um guia) vai para um ficheiro à medida que chega, e lê-se de lá (ver Spool).
    public static func fetch(_ session: URLSession, _ request: URLRequest, maxBytes: Int? = nil, large: Bool = false) async throws -> (Data, HTTPURLResponse) {
        let (data, response): (Data, URLResponse)
        do {
            #if canImport(FoundationNetworking)
            (data, response) = try await withCheckedThrowingContinuation { cont in
                session.dataTask(with: request) { data, response, error in
                    if let error {
                        cont.resume(throwing: error)
                    } else if let response {
                        cont.resume(returning: (data ?? Data(), response))
                    } else {
                        cont.resume(throwing: URLError(.badServerResponse))
                    }
                }.resume()
            }
            #else
            if let maxBytes {
                (data, response) = try await LimitedDownload(maxBytes: maxBytes, body: large ? Spool() : MemoryBody()).run(session, request)
            } else {
                (data, response) = try await session.data(for: request)
            }
            #endif
        } catch is CancellationError {
            throw CancellationError()
        } catch let error as URLError where error.code == .cancelled {
            throw CancellationError()
        } catch let error as SourceError {
            throw error
        } catch {
            throw SourceError.offline
        }
        if let maxBytes, data.count > maxBytes { throw SourceError.badResponse }
        guard let http = response as? HTTPURLResponse else { throw SourceError.badResponse }
        return (data, http)
    }
}

/// Bytes que chegam aos bocados e se lêem no fim todos juntos.
protocol ByteBody: AnyObject {
    var count: Int { get }
    func append(_ data: Data)
    func finish() -> Data
}

final class MemoryBody: ByteBody {
    private var data = Data()
    var count: Int { data.count }
    func append(_ data: Data) { self.data.append(data) }
    func finish() -> Data { data }
}

/// Os bytes num ficheiro temporário: um guia de centenas de MB em memória fazia o sistema fechar a app. No fim o ficheiro
/// fica ligado aos dados que se devolvem (as páginas dele vêm e vão conforme são precisas) e já sem nome, por isso sai do
/// disco com eles. Sem espaço no disco, passa a ser em memória.
public final class Spool: ByteBody {
    private let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".part")
    private var file: FileHandle?
    private var memory = Data()
    public private(set) var count = 0

    public init() {
        FileManager.default.createFile(atPath: url.path, contents: nil)
        file = try? FileHandle(forWritingTo: url)
    }

    deinit { drop() }

    public func append(_ data: Data) {
        if let f = file {
            if (try? f.write(contentsOf: data)) != nil {
                count += data.count
                return
            }
            memory = ((try? Data(contentsOf: url)) ?? Data()).prefix(count)
            drop()
        }
        memory.append(data)
        count += data.count
    }

    public func finish() -> Data {
        guard file != nil else { return memory }
        defer { drop() }
        return (try? Data(contentsOf: url, options: .alwaysMapped)) ?? (try? Data(contentsOf: url)) ?? Data()
    }

    private func drop() {
        guard let f = file else { return }
        file = nil
        try? f.close()
        try? FileManager.default.removeItem(at: url)
    }
}

#if !canImport(FoundationNetworking)
/// Descarrega um corpo e para assim que passa do limite (o `data(for:)` só o devolve depois de ler tudo).
/// O delegate é só desta tarefa, na mesma sessão: as ligações continuam a ser reaproveitadas.
private final class LimitedDownload: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private let maxBytes: Int
    // Só se mexe nisto na fila do delegate, que é em série; a continuação é posta antes de a tarefa começar.
    private var body: ByteBody
    private var tooLarge = false
    private var continuation: CheckedContinuation<(Data, URLResponse), Error>?

    init(maxBytes: Int, body: ByteBody) {
        self.maxBytes = maxBytes
        self.body = body
    }

    func run(_ session: URLSession, _ request: URLRequest) async throws -> (Data, URLResponse) {
        let task = session.dataTask(with: request)
        task.delegate = self
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<(Data, URLResponse), Error>) in
                self.continuation = continuation
                task.resume()
            }
        } onCancel: {
            task.cancel()
        }
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        guard !tooLarge else { return }
        if body.count + data.count > maxBytes {
            tooLarge = true
            body = MemoryBody()
            dataTask.cancel()
        } else {
            body.append(data)
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        let result: Result<(Data, URLResponse), Error>
        if tooLarge {
            result = .failure(SourceError.badResponse)
        } else if let error {
            result = .failure(error)
        } else if let response = task.response {
            result = .success((body.finish(), response))
        } else {
            result = .failure(URLError(.badServerResponse))
        }
        continuation?.resume(with: result)
        continuation = nil
    }
}
#endif
