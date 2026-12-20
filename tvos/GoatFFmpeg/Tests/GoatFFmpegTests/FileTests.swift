import Foundation
import GoatCore
import Network
import os
import XCTest
@testable import GoatFFmpeg

/// Os ficheiros, que o FFmpeg lê de onde precisa (ByteSource): o índice no fim, começar a meio e as legendas em texto.
final class FileTests: XCTestCase {
    private struct Result {
        var origin: Int64?
        var streams: [FFmpegStream] = []
        var packets: [FFmpegPacket] = []
        var end: String?

        func first(_ kind: FFmpegStream.Kind) -> FFmpegPacket? {
            guard let s = streams.first(where: { $0.kind == kind }) else { return nil }
            return packets.first { $0.stream == s.index }
        }

        func texts(_ language: String) -> [String] {
            guard let s = streams.first(where: { $0.kind == .text && $0.language == language }) else { return [] }
            return packets.filter { $0.stream == s.index }.map { s.text($0) }
        }
    }

    private func fixture(_ name: String) throws -> URL {
        try XCTUnwrap(Bundle.module.url(forResource: name, withExtension: nil, subdirectory: "Fixtures"), name)
    }

    private func play(_ source: ByteSource, startMs: Int64 = 0) -> Result {
        let queue = DispatchQueue(label: "test")
        let input = FFmpegInput(queue: queue, source: source, startMs: startMs)
        var r = Result()
        let done = expectation(description: "end")
        input.onOrigin = { r.origin = $0 }
        input.onStreams = { r.streams = $0 }
        input.onPacket = { r.packets.append($0) }
        input.onEnd = {
            r.end = $0
            done.fulfill()
        }
        input.start()
        wait(for: [done], timeout: 30)
        queue.sync {}
        return r
    }

    private func checkAll(_ r: Result, line: UInt = #line) {
        XCTAssertNil(r.end, line: line)
        let video = r.streams.first { $0.kind == .video }
        XCTAssertEqual(r.packets.filter { $0.stream == video?.index }.count, 100, line: line)
        XCTAssertNotNil(video?.hardwareFormat, line: line)
    }

    func testMp4WithTheIndexAtTheEnd() throws {
        let r = play(try FileByteSource(fixture("h264_aac_text.mp4")))
        checkAll(r)
        XCTAssertEqual(r.texts("eng").filter { !$0.isEmpty }, ["First line", "Second & last"])
    }

    func testMatroskaTexts() throws {
        let r = play(try FileByteSource(fixture("h264_opus_text.mkv")))
        checkAll(r)
        XCTAssertEqual(r.texts("por"), ["First line", "Second & last"])
        XCTAssertEqual(r.texts("eng"), ["First line", "Second & last"])
        XCTAssertEqual(r.streams.first { $0.language == "eng" && $0.kind == .text }?.hearingImpaired, true)
        XCTAssertEqual(r.first(.text).map { $0.duration }, 90_000)
    }

    /// A começar nos 2 s: a imagem-chave desse ponto, e o início do ficheiro para a posição.
    func testStartsInTheMiddle() throws {
        for name in ["h264_aac_text.mp4", "h264_opus_text.mkv"] {
            let r = play(try FileByteSource(fixture(name)), startMs: 2_000)
            XCTAssertNil(r.end, name)
            XCTAssertNotNil(r.origin, name)
            let video = try XCTUnwrap(r.first(.video), name)
            XCTAssertTrue(video.keyframe, name)
            XCTAssertEqual(Double(video.pts - (r.origin ?? 0)) / 90_000, 2, accuracy: 0.15, name)
        }
    }

    /// Por HTTP com Range: o índice do fim, uma ligação de cada vez.
    func testMp4OverHttp() throws {
        let data = try Data(contentsOf: fixture("h264_aac_text.mp4"))
        let server = try RangeServer(data)
        defer { server.stop() }
        let source = HttpByteSource(server.url, headers: ["X-Test": "1"], length: Int64(data.count), head: Data(data.prefix(10_000)))
        checkAll(play(source))
        XCTAssertGreaterThan(source.bytes, 0)
        XCTAssertTrue(server.requests.allSatisfy { $0.lowercased().contains("x-test: 1") && $0.lowercased().contains("range: bytes=") })
    }

    /// Um servidor que recusa a ligação: diz-se porquê, sem ficar preso.
    func testHttpRefusalEnds() throws {
        let server = try RangeServer(Data())
        defer { server.stop() }
        let r = play(HttpByteSource(server.url, headers: [:], length: 50_000))
        XCTAssertEqual(r.end?.contains("416"), true, r.end ?? "nil")
    }
}

/// Um servidor HTTP pequeno que dá [data] a partir do ponto pedido.
private final class RangeServer: @unchecked Sendable {
    private let listener: NWListener
    private let queue = DispatchQueue(label: "server")
    private let data: Data
    private let seen = OSAllocatedUnfairLock(initialState: [String]())
    var requests: [String] { seen.withLock { $0 } }
    var url: URL { URL(string: "http://127.0.0.1:\(listener.port?.rawValue ?? 0)/file.mp4")! }

    init(_ data: Data) throws {
        self.data = data
        let ready = DispatchSemaphore(value: 0)
        listener = try NWListener(using: .tcp)
        listener.stateUpdateHandler = { if case .ready = $0 { ready.signal() } }
        listener.newConnectionHandler = { [weak self] c in
            guard let self else { return }
            c.start(queue: self.queue)
            self.receive(c, Data())
        }
        listener.start(queue: queue)
        _ = ready.wait(timeout: .now() + 5)
    }

    func stop() { listener.cancel() }

    private func receive(_ c: NWConnection, _ before: Data) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 8_192) { [weak self] chunk, _, complete, error in
            guard let self else { return }
            let all = before + (chunk ?? Data())
            let text = String(decoding: all, as: UTF8.self)
            guard text.contains("\r\n\r\n") else {
                if !complete, error == nil { self.receive(c, all) }
                return
            }
            self.seen.withLock { $0.append(text) }
            let from = text.lowercased().range(of: "range: bytes=").map { text[$0.upperBound...].prefix { $0.isNumber } }.flatMap { Int($0) } ?? 0
            var answer = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            var body = Data()
            if from < self.data.count {
                body = Data(self.data.dropFirst(from))
                answer = "HTTP/1.1 206 Partial Content\r\nContent-Length: \(body.count)\r\n"
                    + "Content-Range: bytes \(from)-\(self.data.count - 1)/\(self.data.count)\r\nConnection: close\r\n\r\n"
            }
            c.send(content: Data(answer.utf8) + body, completion: .contentProcessed { _ in c.cancel() })
        }
    }
}
