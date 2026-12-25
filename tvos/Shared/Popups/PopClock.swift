import GoatCore
import QuartzCore
import SwiftUI
#if os(macOS)
import AppKit
#endif

/// A hora dos movimentos de um popup, em segundos: só anda enquanto alguma coisa se mexe, e um frame demorado não a faz saltar. Quem a lê ao desenhar volta
/// a fazê-lo em cada frame.
@MainActor @Observable
final class PopClock {
    private(set) var now = 0.0
    /// Em cada frame: faz o que tem hora marcada, e diz se ainda alguma coisa se mexe.
    @ObservationIgnored var tick: (Double) -> Bool = { _ in false }
    @ObservationIgnored private var link: CADisplayLink?
    @ObservationIgnored private let time = SteadyTime(now: PopClock.nanos)

    private static var nanos: Int64 { Int64(CACurrentMediaTime() * 1e9) }

    init() {
        #if DEBUG
        // ("-PopSlow 10": dez vezes mais devagar, para uma imagem do movimento a meio.)
        if let slow = UserDefaults.standard.string(forKey: "PopSlow").flatMap(Double.init) { time.scale = slow }
        #endif
    }

    /// Vai começar um movimento: a hora de agora.
    func start() -> Double {
        if link == nil { link = made() }
        guard let link, link.isPaused else { return now }
        time.rest(Self.nanos)
        now = time.time
        link.isPaused = false
        return now
    }

    /// A hora de agora sem começar nada, para uma conta que pode não dar em movimento nenhum. ([now] é a do último frame: depois de um tempo parado, o que
    /// começasse nela já ia no fim.)
    func peek() -> Double {
        if let link, !link.isPaused { return now }
        time.rest(Self.nanos)
        return time.time
    }

    private func made() -> CADisplayLink? {
        let target = PopLink { [weak self] in self?.frame($0) }
        #if os(macOS)
        let link = (NSApp.mainWindow?.screen ?? NSScreen.main)?.displayLink(target: target, selector: #selector(PopLink.frame(_:)))
        #else
        let link: CADisplayLink? = CADisplayLink(target: target, selector: #selector(PopLink.frame(_:)))
        #if os(iOS)
        link?.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        #endif
        #endif
        link?.add(to: .main, forMode: .common)
        link?.isPaused = true
        return link
    }

    private func frame(_ link: CADisplayLink) {
        now = time.frame(Int64(link.targetTimestamp * 1e9))
        if !tick(now) { link.isPaused = true }
    }

    /// O popup já não volta: o relógio do ecrã deixa de o chamar.
    func stop() {
        link?.invalidate()
        link = nil
    }
}

/// O CADisplayLink guarda com força quem chama: assim não segura o relógio.
private final class PopLink: NSObject {
    private let run: @MainActor (CADisplayLink) -> Void

    init(_ run: @escaping @MainActor (CADisplayLink) -> Void) { self.run = run }

    @objc func frame(_ link: CADisplayLink) { MainActor.assumeIsolated { run(link) } }
}
