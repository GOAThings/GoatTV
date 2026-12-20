import Foundation
import GoatShared
import os

/// Um canal que não vem em HTTP: RTMP, RTSP, UDP ou RTP, como o LiveSocketDataSource e o UdpTsDataSource do Android. As
/// ligações são daqui; o RTMP e o RTSP são os do núcleo partilhado (AppleRtmp dá um FLV, AppleRtsp um TS).
public final class LiveSocketReader: StreamReader, @unchecked Sendable {
    public var onData: ((Data) -> Void)?
    public var onEnd: ((Error?) -> Void)?
    public var shouldWait: (() -> Bool)?

    private let url: String
    private let userAgent: String
    private let stopped = OSAllocatedUnfairLock(initialState: false)
    private var isStopped: Bool { stopped.withLock { $0 } }

    /// Sem nada há este tempo, a ligação conta como caída (o leitor volta a tentar).
    private static let silence = 10.0
    private static let udpSilence = 8.0
    private static let tick = 1.0
    private static let hops = 6
    /// A imagem e até quatro sons.
    private static let udpTracks = 5
    private static let punch = Data([0x80] + [UInt8](repeating: 0, count: 11))

    /// O servidor respondeu que não (com a rede a funcionar): a forma seguinte do endereço RTMP talvez sirva.
    private struct Refused: Error { let why: String }

    public static func handles(_ url: URL) -> Bool {
        switch url.scheme?.lowercased() {
        case "udp", "rtp", "rtmp", "rtmps", "rtsp", "rtsps": true
        default: false
        }
    }

    public init(url: URL, userAgent: String) {
        // As opções de um RTMP vêm depois de espaços ("rtmp://… playpath=…"), que no URL ficaram %20.
        let text = url.absoluteString
        self.url = AppleNet.shared.isRtmp(url: text) ? text.replacingOccurrences(of: "%20", with: " ") : text
        self.userAgent = userAgent
    }

    public func start() {
        let t = Thread { self.run() }
        t.name = "cc.slokker.goattv.live"
        t.stackSize = 1 << 20
        t.qualityOfService = .userInitiated
        t.start()
    }

    public func stop() { stopped.withLock { $0 = true } }

    private func run() {
        do {
            if AppleNet.shared.isRtmp(url: url) {
                try rtmp()
            } else if AppleNet.shared.isRtsp(url: url) {
                try rtsp()
            } else {
                try udp()
            }
            if !isStopped { onEnd?(nil) }
        } catch {
            if !isStopped { onEnd?(error) }
        }
    }

    private func deliver(_ data: Data?) {
        if let data, !data.isEmpty, !isStopped { onData?(data) }
    }

    private static func now() -> Double { ProcessInfo.processInfo.systemUptime }

    // MARK: RTMP

    /// O servidor não diz onde acaba a aplicação e começa o canal: tentam-se as formas possíveis, uma de cada vez.
    private func rtmp() throws {
        let forms = AppleNet.shared.rtmpForms(url: url)
        guard forms > 0 else { throw HlsReader.Failure.network("RTMP: bad address") }
        var last = ""
        for form in 0..<forms where !isStopped {
            do {
                try rtmp(form)
                return
            } catch let refused as Refused {
                os_log("GoatCore: RTMP: %{public}@", refused.why)
                last = refused.why
            }
        }
        if !isStopped { throw HlsReader.Failure.network("RTMP: \(last)") }
    }

    private func rtmp(_ form: Int32) throws {
        let client = GoatShared.AppleRtmp(url: url, form: form)
        let link = TcpLink(host: client.host, port: Int(client.port), tls: client.tls)
        defer { link.close() }
        try link.connect { self.isStopped }
        client.start()
        var playing = false
        var heard = Self.now()
        while !isStopped {
            if let out = client.outgoing() { link.send(out) }
            if let media = client.received() {
                playing = true
                deliver(media)
            }
            if let why = client.failure {
                if playing { throw HlsReader.Failure.network("RTMP: \(why)") }
                throw Refused(why: why)
            }
            if client.ended { return }
            if playing, shouldWait?() == true {
                Thread.sleep(forTimeInterval: 0.1)
                heard = Self.now()
                continue
            }
            if let data = link.receive(timeout: 0.25) {
                heard = Self.now()
                client.feed(data: data)
            } else if link.isEnded {
                if playing { return }
                throw Refused(why: "the server closed the connection")
            } else if Self.now() - heard > Self.silence {
                throw HlsReader.Failure.network("no RTMP data for \(Int(Self.silence)) s")
            }
        }
    }

    // MARK: RTSP

    private enum Next { case done, udp, redirect(String) }

    /// Uns saltos para outro endereço e, se o servidor não manda pela mesma ligação, outra vez por UDP.
    private func rtsp() throws {
        var target = url
        var udp = false
        for _ in 0..<Self.hops {
            switch try rtsp(target, udp: udp) {
            case .done: return
            case .udp: udp = true
            case .redirect(let next): target = next
            }
        }
        throw HlsReader.Failure.network("RTSP: too many redirects")
    }

    private func rtsp(_ target: String, udp: Bool) throws -> Next {
        // As portas UDP, aos pares: a do RTP (par) e a seguinte, do RTCP.
        let sockets = udp ? UdpSocket.pairs(Self.udpTracks) : []
        defer { sockets.forEach { $0.close() } }
        let ports = stride(from: 0, to: sockets.count, by: 2).map { KotlinInt(int: Int32(sockets[$0].port)) }
        let client = GoatShared.AppleRtsp(url: target, userAgent: userAgent, ports: ports)
        let link = TcpLink(host: client.host, port: Int(client.port), tls: client.tls)
        var asked = false
        defer {
            // O pedido de sair: um servidor com poucas ligações larga esta já, sem esperar que expire.
            if asked {
                client.stop()
                if let out = client.outgoing() { link.send(out) }
            }
            link.close()
        }
        try link.connect { self.isStopped }
        asked = true
        client.start()
        var playing = false
        var punched: Int32 = 0
        var heard = Self.now()
        var ticked = heard
        while !isStopped {
            if let out = client.outgoing() { link.send(out) }
            if let media = client.received() {
                playing = true
                deliver(media)
            }
            if !playing {
                if let next = client.redirect { return .redirect(next) }
                if client.needsUdp {
                    guard !udp else { throw HlsReader.Failure.network("RTSP: no transport in common") }
                    return .udp
                }
            }
            if let why = client.failure {
                // Só havia formatos que o núcleo não lê.
                throw client.skippedTracks ? HlsReader.Failure.unsupported("RTSP: \(why)") : HlsReader.Failure.network("RTSP: \(why)")
            }
            if client.ended { return .done }
            let now = Self.now()
            if now - ticked >= Self.tick {
                ticked = now
                client.tick()
            }
            if playing, shouldWait?() == true {
                Thread.sleep(forTimeInterval: 0.1)
                heard = Self.now()
                continue
            }
            while punched < client.punches {
                // Um pacote para o servidor abre o caminho de volta no router.
                let at = Int(client.punchTrack(i: punched)) * 2
                if at < sockets.count { sockets[at].send(Self.punch, host: client.punchHost(i: punched), port: Int(client.punchPort(i: punched))) }
                punched += 1
            }
            if udp {
                while let data = link.receive(timeout: 0) { client.feed(data: data) }
                for i in UdpSocket.ready(sockets, timeoutMs: client.playing ? 100 : 20) {
                    while let packet = sockets[i].receive() {
                        heard = Self.now()
                        client.feedUdp(track: Int32(i / 2), control: i % 2 == 1, data: packet)
                    }
                }
                // Há servidores que largam a ligação TCP e continuam a mandar.
                if link.isEnded, !client.playing { throw HlsReader.Failure.network("RTSP: the server closed the connection") }
            } else if let data = link.receive(timeout: 0.25) {
                heard = Self.now()
                client.feed(data: data)
            } else if link.isEnded {
                if playing { return .done }
                throw HlsReader.Failure.network("RTSP: the server closed the connection")
            }
            if Self.now() - heard > Self.silence { throw HlsReader.Failure.network("no RTSP data for \(Int(Self.silence)) s") }
        }
        return .done
    }

    // MARK: UDP e RTP

    /// Junta-se ao grupo multicast (ou escuta a porta, em unicast) e entrega o TS dos pacotes.
    private func udp() throws {
        guard let address = Self.udpAddress(url) else { throw HlsReader.Failure.network("UDP: bad address") }
        let socket = try UdpSocket(port: address.port, buffer: 4 << 20)
        defer { socket.close() }
        if let host = address.host, UdpSocket.isMulticast(host) { try socket.join(host) }
        var heard = Self.now()
        while !isStopped {
            if !UdpSocket.ready([socket], timeoutMs: 250).isEmpty {
                // Uns pacotes de cada vez: cada um traz só 1316 bytes.
                var out = Data()
                while out.count < 64 * 1024, let packet = socket.receive() { out.append(Self.payload(packet)) }
                heard = Self.now()
                // Com muito à frente (em pausa) o que chega perde-se: um direto em UDP não espera.
                if shouldWait?() != true { deliver(out) }
            } else if Self.now() - heard > Self.udpSilence {
                throw HlsReader.Failure.network("no UDP data for \(Int(Self.udpSilence)) s")
            }
        }
    }

    /// "udp://@239.1.1.1:1234": o grupo (ou nil) e a porta. O URL da Apple não lê bem o "@" sem nada antes.
    static func udpAddress(_ url: String) -> (host: String?, port: Int)? {
        guard let at = url.range(of: "://") else { return nil }
        let rest = String(url[at.upperBound...].prefix { !"/?#|".contains($0) })
        let address = rest.split(separator: "@", omittingEmptySubsequences: false).last.map(String.init) ?? rest
        let parts = address.split(separator: ":", omittingEmptySubsequences: false).map(String.init)
        guard parts.count <= 2 else { return nil }
        let host = parts[0].isEmpty ? nil : parts[0]
        guard parts.count == 2, !parts[1].isEmpty else { return (host, 1234) }
        guard let port = Int(parts[1]), (1...65_535).contains(port) else { return nil }
        return (host, port)
    }

    /// O TS de um pacote: todo, ou sem o cabeçalho RTP (com os CSRC e a extensão) e sem o enchimento do fim.
    static func payload(_ packet: Data) -> Data {
        let b = [UInt8](packet.prefix(80))
        guard packet.count >= 12, b[0] != 0x47, b[0] >> 6 == 2 else { return packet }
        var start = 12 + Int(b[0] & 0x0F) * 4
        if b[0] & 0x10 != 0, start + 4 <= b.count {
            let words = Int(b[start + 2]) << 8 | Int(b[start + 3])
            start += 4 + words * 4
        }
        var end = packet.count
        if b[0] & 0x20 != 0, let padding = packet.last { end -= Int(padding) }
        guard start < end else { return Data() }
        return Data(packet[(packet.startIndex + start)..<(packet.startIndex + end)])
    }
}
