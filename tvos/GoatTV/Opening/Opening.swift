import AVFoundation
import GoatCore
import GoatShared
import SwiftUI

/// A abertura escolhida (Definições → Aspeto → Abertura), guardada à parte: decide-se ao abrir a app, antes de as
/// definições virem do disco ou da conta (como no Android, OpeningChoice).
enum OpeningChoice {
    private static let key = "openingStyle"

    static var style: String {
        let s = UserDefaults.standard.string(forKey: key) ?? ""
        return Prefs.Opening.all.contains(s) ? s : Prefs.Opening.oldTv
    }

    static func remember(_ style: String) {
        if self.style != style { UserDefaults.standard.set(style, forKey: key) }
    }
}

/// A abertura "TV antiga" por cima do que se monta por baixo: a mesma linha do tempo do Android (OpeningTimeline), aqui
/// desenhada por Opening.metal. Desfaz-se em transparência, por cima do vídeo do canal.
struct OldTvOpening: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase
    let sound: Bool
    let onDone: () -> Void

    @State private var timeline = OpeningTimeline()
    @State private var start: Date?
    @State private var player: OpeningSound?

    var body: some View {
        TimelineView(.animation) { context in
            let t = start.map { context.date.timeIntervalSince($0) } ?? -1
            Color.black
                .colorEffect(ShaderLibrary.oldTvOpening(.float2(1920, 1080), .floatArray(numbers(t)), .image(Image("opening_letters"))))
        }
        .frame(width: 1920, height: 1080)
        .ignoresSafeArea()
        .allowsHitTesting(false)
        .onAppear { model.player.openingGain = 0 }
        .onChange(of: phase) { _, now in
            // A app saiu da frente: acaba já, e cala-se.
            if now == .background { skip() }
        }
        .task {
            // Um instante para a primeira imagem do ecrã de baixo se montar.
            try? await Task.sleep(for: .milliseconds(150))
            if sound {
                let p = OpeningSound(timeline: timeline)
                player = p
                p.start()
            }
            start = Date()
            await run()
        }
    }

    private func numbers(_ t: Double) -> [Float] {
        let data = AppleOpening.shared.frame(timeline: timeline, t: max(t, 0)) as Data
        return data.withUnsafeBytes { Array($0.bindMemory(to: Float.self)) }
    }

    private func skip() {
        if let start { timeline.skip(t: Date().timeIntervalSince(start)) }
        player?.stop()
    }

    /// Diz à linha do tempo o que se passa por baixo e deixa entrar o som do canal com a imagem.
    @MainActor
    private func run() async {
        while let start, !Task.isCancelled {
            let t = Date().timeIntervalSince(start)
            timeline.player = model.screen == .player
            timeline.nothing = nothing
            timeline.ready = model.screen == .player && (model.player.state == .playing || model.player.state == .failed)
            timeline.step(t: t)
            model.player.openingGain = Float(timeline.channelGain(t: t))
            if timeline.finished(t: t) { break }
            try? await Task.sleep(for: .milliseconds(16))
        }
        model.player.openingGain = 1
        onDone()
    }

    private var nothing: Bool {
        if model.channelPin != nil { return true }
        switch model.screen {
        case .starting, .loading, .player: return false
        default: return true
        }
    }
}

/// O som da abertura: os blocos do OpeningMixer (o mesmo do Android) para um AVAudioPlayerNode.
@MainActor
final class OpeningSound {
    private let timeline: OpeningTimeline
    private let engine = AVAudioEngine()
    private let node = AVAudioPlayerNode()
    private var mixer: OpeningMixer?

    init(timeline: OpeningTimeline) { self.timeline = timeline }

    func start() {
        func wav(_ name: String) -> Data? { Bundle.main.url(forResource: name, withExtension: "wav").flatMap { try? Data(contentsOf: $0) } }
        guard let a = wav("opening_start"), let b = wav("opening_loop"), let c = wav("opening_tune"), let d = wav("opening_off"),
              let format = AVAudioFormat(standardFormatWithSampleRate: 48_000, channels: 2) else { return }
        let mixer = AppleOpening.shared.mixer(timeline: timeline, start: a, loop: b, tune: c, off: d)
        self.mixer = mixer
        engine.attach(node)
        engine.connect(node, to: engine.mainMixerNode, format: format)
        guard (try? engine.start()) != nil else { return }
        // Três blocos de 20 ms à frente: o que se decide (o canal chegou) ouve-se logo.
        for _ in 0..<3 { next(mixer, format) }
        node.play()
    }

    private func next(_ mixer: OpeningMixer, _ format: AVAudioFormat) {
        let frames = 960
        guard let data = AppleOpening.shared.block(mixer: mixer, frames: Int32(frames)) as Data?,
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(frames)),
              let out = buffer.floatChannelData else {
            // Acabou: o último bloco ainda está a sair.
            Task { @MainActor [engine, node] in
                try? await Task.sleep(for: .milliseconds(150))
                node.stop()
                engine.stop()
            }
            return
        }
        buffer.frameLength = AVAudioFrameCount(frames)
        data.withUnsafeBytes { raw in
            let s = raw.bindMemory(to: Int16.self)
            for i in 0..<frames {
                out[0][i] = Float(s[i * 2]) / 32768
                out[1][i] = Float(s[i * 2 + 1]) / 32768
            }
        }
        node.scheduleBuffer(buffer, completionCallbackType: .dataConsumed) { [weak self] _ in
            Task { @MainActor in self?.next(mixer, format) }
        }
    }

    func stop() { mixer?.stopping = true }
}

/// Com "Reduzir movimento" ligado: o logo parado um momento, sem chuva nem clarões.
struct StillOpening: View {
    let onDone: () -> Void

    var body: some View {
        Canvas { context, size in GoatLogoView.draw(&context, size: size, t: 10, intro: true) }
            .background(Color.black)
            .ignoresSafeArea()
            .task {
                try? await Task.sleep(for: .milliseconds(1_500))
                onDone()
            }
    }
}
