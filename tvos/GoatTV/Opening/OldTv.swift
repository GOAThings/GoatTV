import AVFoundation
import GoatShared
import Metal
import QuartzCore
import SwiftUI
import UIKit

/// A abertura "TV antiga" por cima do que se monta por baixo: a mesma linha do tempo do Android (OldTv), desenhada por
/// OldTv.metal numa camada com thread própria ([OldTvView]), que não pára com a app ocupada a montar o player. A chuva
/// desfaz-se por cima do canal ao vivo.
struct OldTvOpening: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase
    let onDone: () -> Void

    @State private var stage: OldTvStage

    init(sound: Bool, onDone: @escaping () -> Void) {
        self.onDone = onDone
        _stage = State(initialValue: OldTvStage(sound: sound))
    }

    var body: some View {
        OldTvPicture(stage: stage)
            .ignoresSafeArea()
            .allowsHitTesting(false)
            .onAppear { if stage.sound != nil { model.player.openingGain = 0 } }
            .onChange(of: phase) { _, now in
                // A app saiu da frente: acaba já, e cala-se.
                if now == .background { stage.skip() }
            }
            .task { await run() }
    }

    /// Diz à linha do tempo o que se passa por baixo e deixa entrar o som do canal com a imagem.
    @MainActor
    private func run() async {
        let timeline = stage.timeline
        while !Task.isCancelled {
            let t = stage.clock.seconds(CACurrentMediaTime())
            timeline.player = model.screen == .player
            timeline.nothing = model.openingHasNothing
            timeline.ready = model.screen == .player && (model.player.state == .playing || model.player.state == .failed)
            timeline.step(t: t)
            if stage.sound != nil { model.player.openingGain = Float(timeline.channelGain(t: t)) }
            if timeline.finished(t: t) || stage.failed { break }
            try? await Task.sleep(for: .milliseconds(16))
        }
        model.player.openingGain = 1
        onDone()
    }
}

/// O tempo, os números e o som da abertura, para a thread principal, a que desenha e a que toca.
final class OldTvStage: @unchecked Sendable {
    let timeline: OpeningTimeline
    let clock = OldTvClock()
    let sound: OldTvSound?
    /// A GPU não a faz.
    @MainActor var failed = false

    init(sound: Bool) {
        let t = OpeningTimeline(style: sound ? "old_tv" : "old_tv_silent")
        timeline = t
        self.sound = sound ? OldTvSound(timeline: t) : nil
    }

    /// Com som, a imagem começa quando ele começar a sair (mas não espera mais do que um pouco).
    func begin() {
        guard let sound else { return clock.start(at: CACurrentMediaTime() + 0.1) }
        sound.start { [clock] in clock.start(at: CACurrentMediaTime()) }
        DispatchQueue.global(qos: .userInteractive).asyncAfter(deadline: .now() + 0.6) { [clock] in clock.start(at: CACurrentMediaTime()) }
    }

    func skip() {
        timeline.skip(t: clock.seconds(CACurrentMediaTime()))
        sound?.stop()
    }
}

/// Os segundos da abertura, em qualquer thread; 0 antes de começar.
final class OldTvClock: @unchecked Sendable {
    private let lock = NSLock()
    private var from: CFTimeInterval?
    private let slow = OpeningChoice.slow

    func start(at: CFTimeInterval) { lock.withLock { if from == nil { from = at } } }

    func seconds(_ now: CFTimeInterval) -> Double { lock.withLock { from.map { max(0, (now - $0) / slow) } ?? 0 } }
}

private struct OldTvPicture: UIViewRepresentable {
    let stage: OldTvStage

    func makeUIView(context: Context) -> OldTvView { OldTvView(stage: stage) }
    func updateUIView(_ view: OldTvView, context: Context) {}
    static func dismantleUIView(_ view: OldTvView, coordinator: ()) { view.stop() }
}

/// Uma camada de Metal desenhada a cada frame do ecrã, numa thread só dela.
final class OldTvView: UIView {
    override class var layerClass: AnyClass { CAMetalLayer.self }

    private let stage: OldTvStage
    private var painter: OldTvPainter?

    init(stage: OldTvStage) {
        self.stage = stage
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        isOpaque = false
        // Até à primeira imagem: a app arranca no preto.
        backgroundColor = .black
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        guard window != nil, painter == nil, let metal = layer as? CAMetalLayer else { return }
        metal.isOpaque = false
        metal.pixelFormat = .bgra8Unorm
        metal.framebufferOnly = true
        // A 1080p, também numa TV 4K: o grão está acertado para isso.
        metal.drawableSize = CGSize(width: 1920, height: 1080)
        painter = OldTvPainter(layer: metal, stage: stage, letters: UIImage(named: "opening_letters")?.cgImage) { [weak self] drawn in
            DispatchQueue.main.async {
                guard let self else { return }
                // Com a primeira imagem no ecrã, o fundo deixa de tapar o que está por baixo.
                if drawn { self.backgroundColor = .clear } else { self.stage.failed = true }
            }
        }
        painter?.start()
    }

    func stop() { painter?.stop() }
}

private final class OldTvPainter: NSObject, @unchecked Sendable {
    private let layer: CAMetalLayer
    private let stage: OldTvStage
    private let lettersImage: CGImage?
    /// true com a primeira imagem entregue; false se não dá para desenhar.
    private let onFirst: (Bool) -> Void
    private let lock = NSLock()
    private var running = true
    private var first = true

    private var queue: MTLCommandQueue?
    private var pipeline: MTLRenderPipelineState?
    private var letters: MTLTexture?
    private var noise: MTLTexture?

    init(layer: CAMetalLayer, stage: OldTvStage, letters: CGImage?, onFirst: @escaping (Bool) -> Void) {
        self.layer = layer
        self.stage = stage
        lettersImage = letters
        self.onFirst = onFirst
    }

    func start() {
        let thread = Thread { [self] in
            guard setUp() else { return onFirst(false) }
            stage.begin()
            let link = CADisplayLink(target: self, selector: #selector(frame(_:)))
            link.add(to: .current, forMode: .default)
            while alive { autoreleasepool { _ = RunLoop.current.run(mode: .default, before: Date(timeIntervalSinceNow: 0.25)) } }
            link.invalidate()
        }
        thread.name = "opening"
        thread.qualityOfService = .userInteractive
        thread.start()
    }

    func stop() { lock.withLock { running = false } }

    private var alive: Bool { lock.withLock { running } }

    private func setUp() -> Bool {
        guard let device = MTLCreateSystemDefaultDevice(), let queue = device.makeCommandQueue(), let library = device.makeDefaultLibrary(),
              let image = lettersImage else { return false }
        let d = MTLRenderPipelineDescriptor()
        d.vertexFunction = library.makeFunction(name: "oldTvVertex")
        d.fragmentFunction = library.makeFunction(name: "oldTvFragment")
        d.colorAttachments[0].pixelFormat = .bgra8Unorm
        guard let pipeline = try? device.makeRenderPipelineState(descriptor: d) else { return false }
        layer.device = device
        self.queue = queue
        self.pipeline = pipeline

        func texture(_ width: Int, _ height: Int, _ bytes: UnsafeRawPointer) -> MTLTexture? {
            let t = device.makeTexture(descriptor: .texture2DDescriptor(pixelFormat: .rgba8Unorm, width: width, height: height, mipmapped: false))
            t?.replace(region: MTLRegionMake2D(0, 0, width, height), mipmapLevel: 0, withBytes: bytes, bytesPerRow: width * 4)
            return t
        }
        // As distâncias às letras vão tal e qual: no espaço de cor da imagem, sem conversões.
        let w = image.width, h = image.height
        var pixels = [UInt8](repeating: 0, count: w * h * 4)
        let space = image.colorSpace.flatMap { $0.model == .rgb ? $0 : nil } ?? CGColorSpaceCreateDeviceRGB()
        guard let context = CGContext(data: &pixels, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: space,
                                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
        context.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        letters = texture(w, h, pixels)
        var dice = [UInt8](repeating: 0, count: 512 * 512 * 4)
        arc4random_buf(&dice, dice.count)
        noise = texture(512, 512, dice)
        return letters != nil && noise != nil
    }

    @objc private func frame(_ link: CADisplayLink) {
        guard alive, let queue, let pipeline, let drawable = layer.nextDrawable() else { return }
        let t = stage.clock.seconds(link.targetTimestamp)
        stage.timeline.step(t: t)
        let pass = MTLRenderPassDescriptor()
        pass.colorAttachments[0].texture = drawable.texture
        pass.colorAttachments[0].loadAction = .dontCare
        pass.colorAttachments[0].storeAction = .store
        guard let buffer = queue.makeCommandBuffer(), let encoder = buffer.makeRenderCommandEncoder(descriptor: pass) else { return }
        let numbers = AppleOpening.shared.frame(timeline: stage.timeline, t: t) as Data
        var size = SIMD2<Float>(Float(drawable.texture.width), Float(drawable.texture.height))
        encoder.setRenderPipelineState(pipeline)
        numbers.withUnsafeBytes { encoder.setFragmentBytes($0.baseAddress!, length: numbers.count, index: 0) }
        encoder.setFragmentBytes(&size, length: MemoryLayout<SIMD2<Float>>.size, index: 1)
        encoder.setFragmentTexture(letters, index: 0)
        encoder.setFragmentTexture(noise, index: 1)
        encoder.drawPrimitives(type: .triangle, vertexStart: 0, vertexCount: 3)
        encoder.endEncoding()
        buffer.present(drawable)
        buffer.commit()
        if first {
            first = false
            onFirst(true)
        }
    }
}

/// O som da abertura: os blocos do OpeningMixer (o mesmo do Android) para um AVAudioPlayerNode, tudo numa fila própria.
final class OldTvSound: @unchecked Sendable {
    private let timeline: OpeningTimeline
    private let queue = DispatchQueue(label: "opening-sound", qos: .userInteractive)
    private var engine: AVAudioEngine?
    private var node: AVAudioPlayerNode?
    private var mixer: OpeningMixer?
    private var stopped = false
    private static let frames = 960

    init(timeline: OpeningTimeline) { self.timeline = timeline }

    /// [started]: o som começou a sair (ou não há som, e a abertura segue na mesma).
    func start(_ started: @escaping @Sendable () -> Void) {
        queue.async { [self] in
            defer { started() }
            func wav(_ name: String) -> Data? { Bundle.main.url(forResource: name, withExtension: "wav").flatMap { try? Data(contentsOf: $0) } }
            guard !stopped, let a = wav("opening_start"), let b = wav("opening_loop"), let c = wav("opening_tune"), let d = wav("opening_off"),
                  let format = AVAudioFormat(standardFormatWithSampleRate: 48_000, channels: 2) else { return }
            let mixer = AppleOpening.shared.mixer(timeline: timeline, start: a, loop: b, tune: c, off: d)
            let engine = AVAudioEngine(), node = AVAudioPlayerNode()
            engine.attach(node)
            engine.connect(node, to: engine.mainMixerNode, format: format)
            guard (try? engine.start()) != nil else { return }
            self.mixer = mixer
            self.engine = engine
            self.node = node
            // Quatro blocos de 20 ms à frente: o que se decide (o canal chegou) ouve-se logo.
            for _ in 0..<4 { next(format) }
            node.play()
        }
    }

    func stop() {
        queue.async { [self] in
            stopped = true
            mixer?.stopping = true
        }
    }

    private func next(_ format: AVAudioFormat) {
        guard let mixer, let node else { return }
        let frames = Self.frames
        guard let data = AppleOpening.shared.block(mixer: mixer, frames: Int32(frames)) as Data?,
              let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(frames)),
              let out = buffer.floatChannelData else {
            // Acabou: os últimos blocos ainda estão a sair.
            self.mixer = nil
            queue.asyncAfter(deadline: .now() + 0.2) { [self] in
                node.stop()
                engine?.stop()
                engine = nil
                self.node = nil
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
            guard let self else { return }
            queue.async { self.next(format) }
        }
    }
}
