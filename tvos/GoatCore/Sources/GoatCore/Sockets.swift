import Darwin
import Foundation
import Network

/// Uma ligação TCP (com TLS ou sem) que se lê à espera, com pouco guardado de cada vez: quem manda espera também.
final class TcpLink: @unchecked Sendable {
    private let connection: NWConnection
    private let queue = DispatchQueue(label: "cc.slokker.goattv.tcp", qos: .userInitiated)
    private let lock = NSCondition()
    // Protegido por lock.
    private var ready = false
    private var waitingSince: Date?
    private var failure: String?
    private var ended = false
    private var chunks: [Data] = []
    private var size = 0
    private var receiving = false

    private static let connectSeconds = 10.0
    private static let maxBytes = 4 << 20

    init(host: String, port: Int, tls: Bool) {
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        tcp.connectionTimeout = Int(Self.connectSeconds)
        connection = NWConnection(host: NWEndpoint.Host(host), port: NWEndpoint.Port(rawValue: UInt16(clamping: port)) ?? 80,
                                  using: NWParameters(tls: tls ? NWProtocolTLS.Options() : nil, tcp: tcp))
    }

    /// Liga, à espera: até 10 s, ou 3 s se o sistema diz que não há caminho ou que recusaram. [cancelled]: já não é preciso.
    func connect(_ cancelled: () -> Bool) throws {
        connection.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            self.lock.lock()
            defer { self.lock.unlock() }
            switch state {
            case .ready:
                self.ready = true
                self.waitingSince = nil
            case .waiting(let error):
                if self.waitingSince == nil { self.waitingSince = Date() }
                self.failure = error.localizedDescription
            case .failed(let error):
                self.failure = error.localizedDescription
                self.ended = true
            case .cancelled: self.ended = true
            default: break
            }
            self.lock.broadcast()
        }
        connection.start(queue: queue)
        let deadline = Date().addingTimeInterval(Self.connectSeconds)
        lock.lock()
        defer { lock.unlock() }
        while !ready {
            if cancelled() { throw HlsReader.Failure.network("closed") }
            let refused = waitingSince.map { Date().timeIntervalSince($0) > 3 } ?? false
            if ended || refused || Date() > deadline { throw HlsReader.Failure.network(failure ?? "the server did not answer") }
            _ = lock.wait(until: Date().addingTimeInterval(0.2))
        }
        failure = nil
        pump()
    }

    func send(_ data: Data) {
        connection.send(content: data, completion: .contentProcessed { _ in })
    }

    /// O que chegou (junto), ou nil ao fim de [timeout] segundos sem nada, ou no fim (ver [isEnded]).
    func receive(timeout: Double) -> Data? {
        let deadline = Date().addingTimeInterval(timeout)
        lock.lock()
        defer { lock.unlock() }
        while chunks.isEmpty, !ended, timeout > 0 {
            if !lock.wait(until: deadline) { break }
        }
        guard !chunks.isEmpty else { return nil }
        var out = Data(capacity: size)
        for c in chunks { out.append(c) }
        chunks = []
        size = 0
        pump()
        return out
    }

    /// A ligação fechou e já se leu tudo.
    var isEnded: Bool {
        lock.lock()
        defer { lock.unlock() }
        return ended && chunks.isEmpty
    }

    func close() {
        // O que ainda está para ir (o pedido de sair) vai antes.
        connection.send(content: nil, contentContext: .finalMessage, isComplete: true,
                        completion: .contentProcessed { [connection] _ in connection.cancel() })
        queue.asyncAfter(deadline: .now() + 1) { [connection] in connection.forceCancel() }
    }

    /// Com o lock: pede mais, se ainda cabe.
    private func pump() {
        guard !receiving, !ended, size < Self.maxBytes else { return }
        receiving = true
        connection.receive(minimumIncompleteLength: 1, maximumLength: 256 * 1024) { [weak self] data, _, complete, error in
            guard let self else { return }
            self.lock.lock()
            self.receiving = false
            if let data, !data.isEmpty {
                self.chunks.append(data)
                self.size += data.count
            }
            if complete || error != nil { self.ended = true }
            self.pump()
            self.lock.broadcast()
            self.lock.unlock()
        }
    }
}

/// Uma porta UDP (IPv4) que se lê sem bloquear.
final class UdpSocket: @unchecked Sendable {
    private var fd: Int32 = -1
    let port: Int
    private var buffer = [UInt8](repeating: 0, count: 65_536)

    init(port: Int, buffer size: Int) throws {
        self.port = port
        fd = Darwin.socket(AF_INET, SOCK_DGRAM, 0)
        guard fd >= 0 else { throw HlsReader.Failure.network("UDP: \(Self.reason())") }
        let word = socklen_t(MemoryLayout<Int32>.size)
        var on: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &on, word)
        setsockopt(fd, SOL_SOCKET, SO_REUSEPORT, &on, word)
        // O sistema pode não deixar tanto: pede-se menos até aceitar.
        var wanted = Int32(size)
        while wanted > 128 * 1024, setsockopt(fd, SOL_SOCKET, SO_RCVBUF, &wanted, word) != 0 { wanted /= 2 }
        _ = fcntl(fd, F_SETFL, O_NONBLOCK)
        var address = sockaddr_in()
        address.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = in_port_t(UInt16(clamping: port)).bigEndian
        let descriptor = fd
        let bound = withUnsafePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { Darwin.bind(descriptor, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        guard bound == 0 else {
            let why = Self.reason()
            close()
            throw HlsReader.Failure.network("UDP port \(port): \(why)")
        }
    }

    deinit { close() }

    private static func reason() -> String { String(cString: strerror(errno)) }

    func close() {
        if fd >= 0 { _ = Darwin.close(fd) }
        fd = -1
    }

    static func isMulticast(_ host: String) -> Bool {
        let parts = host.split(separator: ".")
        guard parts.count == 4, let first = Int(parts[0]) else { return false }
        return (224...239).contains(first)
    }

    func join(_ group: String) throws {
        var request = ip_mreq()
        guard inet_pton(AF_INET, group, &request.imr_multiaddr) == 1 else { throw HlsReader.Failure.network("UDP: bad group") }
        guard setsockopt(fd, Int32(IPPROTO_IP), IP_ADD_MEMBERSHIP, &request, socklen_t(MemoryLayout<ip_mreq>.size)) == 0 else {
            throw HlsReader.Failure.network("UDP multicast: \(Self.reason())")
        }
    }

    /// O pacote seguinte, ou nil se não há nenhum agora.
    func receive() -> Data? {
        guard fd >= 0 else { return nil }
        let n = Darwin.recv(fd, &buffer, buffer.count, 0)
        return n > 0 ? Data(buffer[0..<n]) : nil
    }

    func send(_ data: Data, host: String, port: Int) {
        var hints = addrinfo()
        hints.ai_family = AF_INET
        hints.ai_socktype = SOCK_DGRAM
        var found: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, String(port), &hints, &found) == 0, let info = found else { return }
        defer { freeaddrinfo(found) }
        data.withUnsafeBytes { _ = Darwin.sendto(fd, $0.baseAddress, data.count, 0, info.pointee.ai_addr, info.pointee.ai_addrlen) }
    }

    /// Os índices das portas com pacotes à espera, ao fim de no máximo [timeoutMs].
    static func ready(_ sockets: [UdpSocket], timeoutMs: Int32) -> [Int] {
        var list = sockets.map { pollfd(fd: $0.fd, events: Int16(POLLIN), revents: 0) }
        guard Darwin.poll(&list, nfds_t(list.count), timeoutMs) > 0 else { return [] }
        return list.indices.filter { list[$0].revents & Int16(POLLIN) != 0 }
    }

    /// [count] pares de portas livres (a primeira de cada par é par, como o RTP pede).
    static func pairs(_ count: Int) -> [UdpSocket] {
        var out: [UdpSocket] = []
        var port = 20_000 + Int.random(in: 0..<10_000) * 2
        var tries = 0
        while out.count < count * 2, tries < 400 {
            tries += 1
            if let first = try? UdpSocket(port: port, buffer: 2 << 20), let second = try? UdpSocket(port: port + 1, buffer: 256 * 1024) {
                out += [first, second]
            }
            port += 2
        }
        return out
    }
}
