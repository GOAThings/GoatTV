import Foundation
@testable import GoatCore
import os

/// Os canais que não vêm em HTTP (LiveSocketReader): o que se tira do endereço e dos pacotes, e uma porta UDP a sério.
extension CoreTests {
    static func udpAddresses() throws {
        func address(_ url: String) -> String {
            LiveSocketReader.udpAddress(url).map { "\($0.host ?? "*"):\($0.port)" } ?? "-"
        }
        try expect(address("udp://@239.1.1.1:1234"), "239.1.1.1:1234")
        try expect(address("udp://239.1.1.1:5000?pkt_size=1316"), "239.1.1.1:5000")
        try expect(address("rtp://@:5004"), "*:5004")
        try expect(address("udp://10.0.0.2@239.1.1.1:1234/"), "239.1.1.1:1234")
        try expect(address("udp://@239.1.1.1"), "239.1.1.1:1234")
        try expect(address("udp://@239.1.1.1:99999"), "-")
        try expect(UdpSocket.isMulticast("239.1.1.1"), true)
        try expect(UdpSocket.isMulticast("192.168.1.10"), false)
        for (url, live) in [("udp://@239.1.1.1:1234", true), ("rtsp://a/b", true), ("RTMP://a/b/c", true), ("https://a/b.ts", false)] {
            try expect(URL(string: url).map(LiveSocketReader.handles), live, url)
        }
    }

    static func rtpPayloads() throws {
        let ts = Data([0x47, 0x40, 0x11, 0x10] + [UInt8](repeating: 0xAA, count: 184))
        let head: [UInt8] = [0x80, 33, 0, 1, 0, 0, 0, 1, 0, 0, 0, 7]
        try expect(LiveSocketReader.payload(ts), ts, "TS sem RTP")
        try expect(LiveSocketReader.payload(Data(head) + ts), ts, "RTP")
        // Um CSRC, uma extensão de uma palavra e 4 bytes de enchimento.
        let full = Data([0xB1] + head.dropFirst()) + Data([9, 9, 9, 9, 0xBE, 0xDE, 0, 1, 1, 2, 3, 4]) + ts + Data([0, 0, 0, 4])
        try expect(LiveSocketReader.payload(full), ts, "RTP com tudo")
    }

    /// Sair de um canal HLS a meio da espera entre duas leituras da playlist: a leitura seguinte dá um erro (fechava a app,
    /// com um pedido numa sessão já invalidada).
    static func playlistAfterStop() throws {
        let uri = "http://127.0.0.1:9/live.m3u8"
        guard let url = URL(string: uri) else { throw Failure(description: "endereço") }
        let reader = HlsReader(url: url, headers: [:])
        reader.stop()
        var failed = false
        do { _ = try reader.text(uri) } catch { failed = true }
        try expect(failed, true)
    }

    static func udpChannel() throws {
        let packet = Data([0x47, 0x40, 0x11, 0x10] + [UInt8](repeating: 0x5A, count: 184))
        let port = 45_000 + Int.random(in: 0..<5_000)
        guard let url = URL(string: "udp://@127.0.0.1:\(port)") else { throw Failure(description: "endereço") }
        let got = OSAllocatedUnfairLock(initialState: Data())
        let enough = DispatchSemaphore(value: 0)
        let reader = LiveSocketReader(url: url, userAgent: "")
        reader.onData = { data in
            if got.withLock({ $0.append(data); return $0.count >= 20 * 188 }) { enough.signal() }
        }
        reader.start()
        defer { reader.stop() }
        let sender = try UdpSocket(port: 0, buffer: 256 * 1024)
        defer { sender.close() }
        for _ in 0..<60 {
            sender.send(packet, host: "127.0.0.1", port: port)
            if enough.wait(timeout: .now() + 0.05) == .success { break }
        }
        let data = got.withLock { $0 }
        try expect(data.count >= 20 * 188, true, "chegaram \(data.count) bytes")
        try expect(Data(data.prefix(188)), packet)
    }
}
