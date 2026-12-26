import AVFoundation
import AVKit
import GoatCore
import GoatFFmpeg
#if canImport(UIKit)
import UIKit
#endif
import os

/// A vista do motor GoatCore, com o AVSampleBufferDisplayLayer do canal a dar (que descodifica pelo hardware e é o que o
/// Picture in Picture usa). Cada canal tem uma camada nova: o que ainda chegue do anterior não a estraga.
final class GoatCoreView: UIView {
    private(set) var displayLayer = AVSampleBufferDisplayLayer()
    var gravity: AVLayerVideoGravity = .resizeAspect {
        didSet {
            displayLayer.videoGravity = gravity
            // O corte das barras pretas só vale no modo Ajustar.
            setNeedsLayout()
        }
    }

    /// As legendas (teletexto) por cima do vídeo, em baixo e ao centro, como numa TV.
    let subtitle: UILabel = {
        let l = UILabel()
        l.numberOfLines = 0
        l.textAlignment = .center
        l.textColor = .white
        l.backgroundColor = UIColor.black.withAlphaComponent(0.75)
        l.isHidden = true
        return l
    }()

    /// O aspeto das legendas (Definições → Legendas; ver Prefs.SubtitleSize, SubtitleStyle e SubtitlePosition). O
    /// tamanho e o sítio valem para todas; a cor e o fundo só para as de texto (as imagens DVB trazem as cores delas).
    private var subtitleSize = Prefs.SubtitleSize.normal
    private var subtitleStyle = Prefs.SubtitleStyle.whiteBox
    private var subtitlePosition = Prefs.SubtitlePosition.normal

    /// Muda o aspeto das legendas. No padrão fica o de sempre: branco numa caixa preta, 1/22 da altura, 8 % acima do fundo.
    func setSubtitleLook(size: String, style: String, position: String) {
        guard size != subtitleSize || style != subtitleStyle || position != subtitlePosition else { return }
        subtitleSize = size
        subtitleStyle = style
        subtitlePosition = position
        let argb = Prefs.SubtitleStyle.textColor(style)
        subtitle.textColor = UIColor(red: CGFloat((argb >> 16) & 0xFF) / 255, green: CGFloat((argb >> 8) & 0xFF) / 255,
                                     blue: CGFloat(argb & 0xFF) / 255, alpha: 1)
        if Prefs.SubtitleStyle.boxed(style) {
            subtitle.backgroundColor = UIColor.black.withAlphaComponent(0.75)
            subtitle.layer.shadowOpacity = 0
        } else {
            // Sem fundo: uma sombra preta à volta das letras, para se lerem em qualquer imagem.
            subtitle.backgroundColor = .clear
            subtitle.layer.shadowColor = UIColor.black.cgColor
            subtitle.layer.shadowOffset = CGSize(width: 0, height: 1)
            subtitle.layer.shadowRadius = 3
            subtitle.layer.shadowOpacity = 1
        }
        setNeedsLayout()
    }

    /// As imagens das legendas DVB, no ecrã do emissor (ver [showSubtitleImages]).
    private let imageLayer = UIView()
    private var images: SubtitleImages?
    /// O tamanho do vídeo (para pôr as imagens em cima dele, e não das barras pretas).
    var videoSize: CGSize = .zero {
        didSet { if videoSize != oldValue { setNeedsLayout() } }
    }

    /// Cortar as barras pretas (Definições → Cortar barras pretas): ligado neste canal. Só vale no modo Ajustar.
    var autoCrop = false {
        didSet { if autoCrop != oldValue { setNeedsLayout() } }
    }

    /// A parte do quadro com imagem (ver BlackBarDetector): muda com um movimento curto da camada.
    var activeArea: VideoCrop = .full {
        didSet {
            guard activeArea != oldValue else { return }
            cropMoves = true
            setNeedsLayout()
        }
    }
    private var cropMoves = false

    /// O que se mostra do quadro: só no modo Ajustar, o mínimo para a parte com imagem encher a vista (ver
    /// VideoCrop.window); a imagem toda sem corte.
    private var cropWindow: VideoCrop {
        guard autoCrop, gravity == .resizeAspect, videoSize.width > 0, videoSize.height > 0, bounds.width > 0, bounds.height > 0 else {
            return .full
        }
        return activeArea.window(frameAspect: Double(videoSize.width / videoSize.height), screenAspect: Double(bounds.width / bounds.height))
    }

    /// Onde fica, na vista, o que se mostra do quadro com o corte [w].
    private func shownRect(_ w: VideoCrop) -> CGRect {
        AVMakeRect(aspectRatio: CGSize(width: videoSize.width * CGFloat(w.width), height: videoSize.height * CGFloat(w.height)), insideRect: bounds)
    }

    /// A camada do vídeo com o corte [w]: o quadro todo, maior do que a vista e deslocado para o rectângulo [w] cair
    /// no [shownRect]; a vista corta o resto (clipsToBounds).
    private func layerFrame(_ w: VideoCrop) -> CGRect {
        guard !w.isFull else { return bounds }
        let shown = shownRect(w)
        let fullWidth = shown.width / CGFloat(w.width)
        let fullHeight = shown.height / CGFloat(w.height)
        return CGRect(x: shown.minX - CGFloat(w.left) * fullWidth, y: shown.minY - CGFloat(w.top) * fullHeight,
                      width: fullWidth, height: fullHeight)
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        // A camada fica maior do que a vista ao cortar as barras pretas.
        clipsToBounds = true
        layer.addSublayer(displayLayer)
        imageLayer.isUserInteractionEnabled = false
        addSubview(imageLayer)
        addSubview(subtitle)
    }

    /// Mostra as imagens das legendas DVB (nil ou vazio limpa).
    func showSubtitleImages(_ page: SubtitleImages?) {
        images = page
        imageLayer.subviews.forEach { $0.removeFromSuperview() }
        for i in page?.images ?? [] {
            guard let image = Self.cgImage(i) else { continue }
            let v = UIImageView(image: UIImage(cgImage: image))
            v.tag = imageLayer.subviews.count
            imageLayer.addSubview(v)
        }
        setNeedsLayout()
    }

    private static func cgImage(_ i: SubtitleImage) -> CGImage? {
        guard i.width > 0, i.height > 0, i.rgba.count >= i.width * i.height * 4,
              let provider = CGDataProvider(data: i.rgba as CFData) else { return nil }
        return CGImage(width: i.width, height: i.height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: i.width * 4,
                       space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent)
    }

    /// Onde fica a imagem do vídeo dentro da vista (com o ajuste escolhido).
    private var videoRect: CGRect {
        guard videoSize.width > 0, videoSize.height > 0 else { return bounds }
        switch gravity {
        case .resize: return bounds
        case .resizeAspectFill:
            let scale = max(bounds.width / videoSize.width, bounds.height / videoSize.height)
            let w = videoSize.width * scale, h = videoSize.height * scale
            return CGRect(x: (bounds.width - w) / 2, y: (bounds.height - h) / 2, width: w, height: h)
        default:
            // Com as barras cortadas, as legendas vão para cima do que se vê (como no Android).
            let w = cropWindow
            return w.isFull ? AVMakeRect(aspectRatio: videoSize, insideRect: bounds) : shownRect(w)
        }
    }

    /// As legendas ficam na imagem, e não nas barras pretas por baixo dela.
    var subtitlesInside = false {
        didSet { if subtitlesInside != oldValue { setNeedsLayout() } }
    }

    /// Uma legenda a fingir, para se ver o aspeto que se escolhe quando ninguém está a falar (nil: nenhuma).
    var sample: String? {
        didSet { if sample != oldValue { showSubtitle(said) } }
    }
    private var said = ""

    /// Mostra [text] nas legendas ("" esconde).
    func showSubtitle(_ text: String) {
        said = text
        let text = text.isEmpty ? sample ?? "" : text
        subtitle.text = text.isEmpty ? nil : text
        subtitle.isHidden = text.isEmpty
        setNeedsLayout()
    }

    required init?(coder: NSCoder) { fatalError() }

    /// Troca a camada por uma nova (a anterior sai do ecrã com o que tinha).
    func freshLayer() -> AVSampleBufferDisplayLayer {
        let next = AVSampleBufferDisplayLayer()
        next.videoGravity = gravity
        // O ecrã não adormece com um canal a dar (no iOS e no tvOS já é assim; no macOS é preciso dizer).
        next.preventsDisplaySleepDuringVideoPlayback = true
        next.frame = bounds
        layer.replaceSublayer(displayLayer, with: next)
        displayLayer = next
        return next
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        if cropMoves {
            // O corte das barras pretas muda devagar (um terço de segundo); o resto (rodar, PiP) muda já.
            cropMoves = false
            CATransaction.setAnimationDuration(0.35)
        } else {
            CATransaction.setDisableActions(true)
        }
        displayLayer.frame = layerFrame(cropWindow)
        CATransaction.commit()
        // O tamanho da letra acompanha o do vídeo (no ecrã inteiro e no Picture in Picture da app).
        subtitle.font = .systemFont(ofSize: max(12, bounds.height / 22 * CGFloat(Prefs.SubtitleSize.scale(subtitleSize))), weight: .medium)
        let maxWidth = bounds.width * 0.9
        let size = subtitle.sizeThatFits(CGSize(width: maxWidth, height: .greatestFiniteMagnitude))
        let width = min(maxWidth, size.width + 16)
        let floor = subtitlesInside ? min(bounds.height, videoRect.maxY) : bounds.height
        let bottom = floor - bounds.height * CGFloat(Prefs.SubtitlePosition.gap(subtitlePosition)) * (subtitlesInside ? 0.6 : 1)
        subtitle.frame = CGRect(x: (bounds.width - width) / 2, y: max(0, bottom - size.height), width: width, height: size.height)
        // As imagens DVB: o ecrã do emissor (720×576, ou o que ele disser) é a imagem do vídeo.
        imageLayer.frame = bounds
        if let page = images, page.displayWidth > 0, page.displayHeight > 0 {
            let rect = videoRect
            let sx = rect.width / CGFloat(page.displayWidth)
            let sy = rect.height / CGFloat(page.displayHeight)
            let w = Double(page.displayWidth), h = Double(page.displayHeight)
            let asSent = subtitleSize == Prefs.SubtitleSize.normal && subtitlePosition == Prefs.SubtitlePosition.normal
            for (v, i) in zip(imageLayer.subviews, page.images.filter { Self.cgImage($0) != nil }) {
                if asSent {
                    v.frame = CGRect(x: rect.minX + CGFloat(i.x) * sx, y: rect.minY + CGFloat(i.y) * sy,
                                     width: CGFloat(i.width) * sx, height: CGFloat(i.height) * sy)
                    continue
                }
                // Com o tamanho e o sítio escolhidos (ver SubtitleLook.place no núcleo partilhado).
                let r = Prefs.SubtitlePosition.place(x: Double(i.x) / w, y: Double(i.y) / h, width: Double(i.width) / w,
                                                     height: Double(i.height) / h, size: subtitleSize, position: subtitlePosition)
                v.frame = CGRect(x: rect.minX + CGFloat(r.x) * rect.width, y: rect.minY + CGFloat(r.y) * rect.height,
                                 width: CGFloat(r.width) * rect.width, height: CGFloat(r.height) * rect.height)
            }
        }
    }
}

/// O motor próprio (experimental, Definições → Player → GoatCore): o stream lê-se aqui, separa-se no núcleo partilhado
/// (MediaPipeline) e as amostras vão para as camadas da Apple, que descodificam pelo hardware. Por ser uma camada de
/// amostras, o Picture in Picture funciona em todos os canais, .ts incluídos.
///
/// Quem decide o que abrir, as tentativas, a reconexão e a pausa do direto é o PlayerEngine;
/// aqui só se abre, se fecha e se conta o que acontece. Um formato que ainda não toca (vídeo MPEG-2) é uma falha, e o
/// PlayerEngine passa ao formato seguinte do canal.
@MainActor
final class GoatCorePlayback: NSObject {
    enum Event: Equatable {
        /// Primeira imagem (ou, num canal só de som, o primeiro som).
        case playing
        /// Não abriu, ou caiu.
        case failed
        /// O stream acabou.
        case ended
    }

    let view = GoatCoreView()
    var onEvent: ((Event) -> Void)?
    /// Definições → Desentrelaçar ("yadif2x", "yadif" ou "off"): vale para o canal que se abrir a seguir.
    var deinterlace = "yadif2x"
    /// Chegaram (ou mudaram) as faixas do canal: o leitor vê se é só de som (uma rádio).
    var onTracks: (() -> Void)?
    /// O código HTTP com que o fornecedor recusou o stream, quando se sabe.
    private(set) var httpStatus: Int?
    /// Porque falhou (para o registo).
    private(set) var failure: String?
    /// A altura do vídeo e a cadência, quando já se sabem.
    private(set) var videoHeight = 0
    private(set) var tracks: [MediaTrack] = []
    /// As legendas do teletexto do canal.
    private(set) var textTracks: [TextTrack] = []
    /// O vídeo pelo SPS (a cadência e o HDR para a TV mudar de modo); nil até se saber.
    private(set) var videoDetails: VideoDetails?
    /// As legendas escolhidas ([TextTrack.key]); nil = nenhumas.
    private(set) var selectedText: Int?
    /// O que mostrar nas legendas: texto (teletexto; "" limpa) ou imagens (DVB).
    private enum Subtitle {
        case text(String)
        case images(SubtitleImages)
    }

    /// As legendas à espera da sua hora (no relógio das camadas), pela ordem em que chegaram.
    private var pendingText: [(time: CMTime, subtitle: Subtitle)] = []
    /// As imagens no ecrã saem a esta hora (o tempo da página DVB), se antes não vierem outras.
    private var imagesExpire: CMTime?
    private var subtitleTimer: Timer?

    /// O relógio e o som do canal a dar (novos em cada canal, como a camada do vídeo).
    private var synchronizer = AVSampleBufferRenderSynchronizer()
    private var audioRenderer = AVSampleBufferAudioRenderer()
    private var muted = false
    private var session: StreamSession?
    private var generation = 0
    private var reportedPlaying = false
    private var reportedEnd = false
    private var userRate: Float = 1
    /// O leitor do canal principal: o HLS dele tem o menu da qualidade (ver HlsQualityControl); o segundo canal não.
    var primary = false
    private var pip: AVPictureInPictureController?
    /// O canal está (ou vai ficar) no Picture in Picture: ao sair da app, o vídeo continua.
    private(set) var pipActive = false
    /// O PiP está a fechar porque se voltou à app (ver [onPipEnded]).
    private var restoring = false
    /// O Picture in Picture fechou (com a app em segundo plano, quem usa o leitor pára-o e liberta a ligação).
    var onPipEnded: (() -> Void)?
    /// O Picture in Picture pergunta de outra thread se está em pausa.
    nonisolated(unsafe) private var pausedForPip = false
    /// Nivelar o volume (Prefs.audioLevel: "off", "level", "night"; ver AudioLeveling). Vale no canal seguinte.
    var audioLevel = "off"
    /// Vozes mais claras (Prefs.audioVoices; ver AudioLeveling). Vale no canal seguinte.
    var audioVoices = false
    /// O atraso do som pedido nas definições (Prefs.audioDelayMs): + o som mais tarde, − mais cedo. Vale no canal
    /// seguinte. A latência da saída (o HDMI, o Bluetooth, o AirPlay) não é para aqui: o relógio é o do
    /// AVSampleBufferRenderSynchronizer, que já a desconta.
    var audioDelayMs = 0
    /// O passthrough (Prefs.audioPassthrough): o AC-3/E-AC-3 não se nivela, segue para o recetor como vem.
    var passthrough = true
    /// Os ajustes da imagem (Definições → Imagem; ver PictureAdjust e InterlacedVideo): mudam com o canal a dar (o
    /// caminho do vídeo troca na imagem-chave seguinte).
    var picture = PictureAdjust() {
        didSet { if picture != oldValue { session?.setPicture(picture) } }
    }
    /// Aumentar a imagem (Prefs.upscale: "off", "sharp", "ai"; na Apple os dois são o MetalFX, ver InterlacedVideo).
    /// Só na imagem principal; vale no canal seguinte.
    var upscale = "off"
    /// O buffer automático (Prefs.Buffer.auto, só no direto; ver AdaptiveBuffer), se o canal abre no direto ou atrás
    /// dele no anel, e se o que está à frente diz bem como vai a ligação (não num HLS, mesmo pelo anel, que chega aos
    /// segmentos). Valem no canal seguinte.
    var adaptiveBuffer = false
    var adaptiveAtLive = true
    var adaptiveDips = true
    /// Cortar as barras pretas (Prefs.autoCrop; ver BlackBarDetector e GoatCoreView.activeArea). Só na imagem principal;
    /// vale no canal seguinte.
    var autoCrop = false
    /// Só o som ("Ouvir em segundo plano" no iPhone em segundo plano; Prefs.backgroundAudio): a ligação e o som
    /// continuam, o vídeo não se descodifica nem vai para a camada; ao voltar, a imagem volta na imagem-chave do momento.
    /// Fica para os canais seguintes (o seguinte no ecrã bloqueado também abre só com o som).
    var videoOff = false {
        didSet { if videoOff != oldValue { session?.setVideoOff(videoOff) } }
    }

    /// A imagem que está no ecrã, sem nada da app por cima ("Guardar imagem"); nil se não houver vídeo. A resposta vem
    /// noutra thread.
    func snapshot(_ completion: @escaping @Sendable (CGImage?) -> Void) {
        guard let session else { return completion(nil) }
        session.snapshot(completion)
    }

    override init() {
        super.init()
        view.backgroundColor = .black
    }

    /// Abre [url] com estes cabeçalhos (o User-Agent e o Referer da lista). [startMs]: num TS gravado (as gravações,
    /// o catch-up do Stalker), o ponto onde começar (ver TsSeek). [channel]: o endereço do canal, para o ganho do
    /// nivelamento do volume (o anel da pausa tem outro); nil = o próprio [url].
    func open(_ url: URL, headers: [String: String], startMs: Int64 = 0, hls: Bool = false, channel: String? = nil) {
        closedBytes += session?.probe.bytes ?? 0
        stop()
        generation += 1
        let g = generation
        reportedPlaying = false
        reportedEnd = false
        httpStatus = nil
        failure = nil
        videoHeight = 0
        tracks = []
        textTracks = []
        videoDetails = nil
        startTime = nil
        firstPts = nil
        offsetMs = 0
        clearSubtitles()
        // As barras medem-se de novo em cada canal.
        view.autoCrop = autoCrop
        view.activeArea = .full
        // Tudo novo: a ligação anterior pode ainda entregar uma imagem antes de fechar, e ia parar ao leitor deste canal
        // (com outro relógio, a camada deixava de mostrar e só o som continuava).
        let display = view.freshLayer()
        synchronizer = AVSampleBufferRenderSynchronizer()
        audioRenderer = AVSampleBufferAudioRenderer()
        audioRenderer.volume = gain
        audioRenderer.isMuted = muted
        synchronizer.addRenderer(display)
        synchronizer.addRenderer(audioRenderer)
        pip = nil
        // O ecrã em píxeis, com o lado maior na largura (o do iPhone vem ao alto).
        let bounds = (view.window?.screen ?? UIScreen.main).nativeBounds.size
        let screen = (width: Int(max(bounds.width, bounds.height)), height: Int(min(bounds.width, bounds.height)))
        let s = StreamSession(display: display, audio: audioRenderer, synchronizer: synchronizer, deinterlace: deinterlace, picture: picture,
                              upscale: upscale, screen: screen, autoCrop: autoCrop)
        s.rate = userRate
        // As vozes mais claras só misturam o som com canal central quando a saída é estéreo (a TV sem recetor, uns
        // auscultadores); a que leva mais canais fica com eles.
        let stereoOutput = AVAudioSession.sharedInstance().maximumOutputNumberOfChannels <= 2
        s.leveling = AudioLeveling(mode: audioLevel, channel: channel ?? url.absoluteString, passthrough: passthrough,
                                   voices: audioVoices, stereoOutput: stereoOutput)
        s.audioDelay = CMTime(value: CMTimeValue(audioDelayMs), timescale: 1000)
        // O nível aprendido é do fornecedor: o endereço do canal, não o do anel.
        s.adaptive = adaptiveBuffer ? AdaptiveBuffer(url: channel ?? url.absoluteString) : nil
        s.adaptiveAtLive = adaptiveAtLive
        s.adaptiveDips = adaptiveDips
        s.primary = primary
        selectedAudio = nil
        selectedText = nil
        s.onEvent = { [weak self] event in
            Task { @MainActor in self?.sessionEvent(event, generation: g) }
        }
        session = s
        if videoOff { s.setVideoOff(true) }
        s.start(url, headers: headers, startMs: startMs, hls: hls)
    }

    /// Os números da ligação a dar, e os bytes de todas as ligações desde o primeiro canal (a soma das que já fecharam
    /// e da atual: uma ligação que cai e volta a abrir não os perde). Ver ChannelProbe.
    var probe: ProbeCounters { session?.probe ?? ProbeCounters() }
    /// O teletexto do canal a dar (novo em cada canal); nil sem ligação.
    var teletextPages: TeletextFeed? { session?.teletextPages }
    var probeTotalBytes: Int64 { closedBytes + (session?.probe.bytes ?? 0) }
    /// As imagens que não se mostraram depois de faltarem dados (ver ErrorConcealment), na ligação a dar.
    var concealedFrames: Int { session?.probe.concealed ?? 0 }
    private var closedBytes: Int64 = 0

    func stop() {
        generation += 1
        clearSubtitles()
        session?.cancel()
        session = nil
        synchronizer.rate = 0
        audioRenderer.flush()
    }

    private func sessionEvent(_ event: StreamSession.Event, generation g: Int) {
        guard g == generation else { return }
        switch event {
        case .tracks(let list):
            tracks = list
            onTracks?()
        case .videoSize(let width, let height):
            videoHeight = height
            let size = CGSize(width: width, height: height)
            // No diário do player (como o Android), só quando muda: uma mudança a meio diz que o emissor mudou o formato.
            if view.videoSize != size { Journal.add("Video \(width)x\(height)") }
            view.videoSize = size
        case .started(let time):
            if startTime == nil { startTime = time }
            guard !reportedPlaying else { return }
            reportedPlaying = true
            onEvent?(.playing)
        case .audioRenderer(let fresh):
            audioRenderer = fresh
            fresh.isMuted = muted
            fresh.volume = gain
        case .httpStatus(let code):
            httpStatus = code
        case .origin(let pts):
            firstPts = pts
        case .offset(let ms):
            offsetMs = ms
        case .textTracks(let list):
            textTracks = list
        case .videoDetails(let details):
            videoDetails = details
        case .text(let time, let text):
            addSubtitle(time, .text(text))
        case .images(let time, let page):
            addSubtitle(time, .images(page))
        case .crop(let time, let area):
            // Muda quando a imagem dessa hora chegar ao ecrã (a camada tem as imagens à frente do relógio).
            let now = synchronizer.currentTime()
            let wait = now.isValid && startTime != nil && time.isValid ? (time - now).seconds : 0
            guard wait.isFinite, wait > 0.02 else {
                view.activeArea = area
                return
            }
            Timer.scheduledTimer(withTimeInterval: min(wait, 10), repeats: false) { [weak self] _ in
                Task { @MainActor in
                    guard let self, self.generation == g else { return }
                    self.view.activeArea = area
                }
            }
        case .failed(let why):
            guard !reportedEnd else { return }
            reportedEnd = true
            failure = why
            DebugLog.add("Player: GoatCore failed: \(why)")
            onEvent?(.failed)
        case .ended:
            guard !reportedEnd else { return }
            reportedEnd = true
            onEvent?(.ended)
        }
    }

    // MARK: Controlo

    var paused: Bool { synchronizer.rate == 0 && reportedPlaying }

    func play() {
        pausedForPip = false
        session?.resume()
    }

    func pause() {
        pausedForPip = true
        session?.pause()
    }

    var rate: Float {
        get { userRate }
        set {
            userRate = newValue
            session?.rate = newValue
        }
    }

    /// O volume (só a abertura "TV antiga" o mexe).
    var gain: Float = 1 {
        didSet { audioRenderer.volume = gain }
    }

    var isMuted: Bool {
        get { muted }
        set {
            muted = newValue
            audioRenderer.isMuted = newValue
        }
    }

    func setAspect(_ aspect: String) {
        switch aspect {
        case "zoom": view.gravity = .resizeAspectFill
        case "fill": view.gravity = .resize
        default: view.gravity = .resizeAspect
        }
    }

    /// O tempo do vídeo (s): num ficheiro aberto a meio (ver [open]), desde o início dele (como os outros motores);
    /// no resto, desde a primeira imagem deste stream (no catch-up, desde o ponto pedido).
    var positionSeconds: Double {
        if let firstPts, startTime != nil {
            let now = synchronizer.currentTime().convertScale(90_000, method: .roundTowardZero).value
            return Double(TsSeek.positionMs(pts: now, firstPts: firstPts)) / 1000
        }
        return Double(offsetMs + (playedMs ?? 0)) / 1000
    }

    /// Um HLS aberto a meio: onde começa o segmento por onde se começou (ms).
    private var offsetMs: Int64 = 0

    /// O PTS do início do ficheiro, quando se abriu a meio.
    private var firstPts: Int64?

    /// Quanto vídeo já se mostrou desde a primeira imagem (ms), pelo relógio das camadas: não anda em pausa nem
    /// parado à espera de dados, e os saltos do relógio do canal já vêm seguidos (TsClock). nil antes de começar.
    var playedMs: Int64? {
        guard let startTime else { return nil }
        let t = (synchronizer.currentTime() - startTime).seconds
        return t.isFinite ? max(0, Int64(t * 1000)) : nil
    }

    /// O tempo da primeira imagem (ou do primeiro som, sem vídeo) no relógio do canal.
    private var startTime: CMTime?

    // MARK: Faixas

    /// As faixas de áudio do canal, pela ordem do PMT.
    var audioTracks: [MediaTrack] { tracks.filter { $0.kind == .audio } }

    /// A faixa de áudio a tocar (o PID); nil = a primeira.
    private(set) var selectedAudio: Int?

    func selectAudio(pid: Int) {
        selectedAudio = pid
        session?.selectAudio(pid)
    }

    /// As legendas ([TextTrack.key]), ou nil para nenhumas: as que estavam no ecrã saem.
    func selectText(_ key: Int?) {
        selectedText = key
        clearSubtitles()
        session?.selectText(key)
    }

    private func clearSubtitles() {
        pendingText = []
        imagesExpire = nil
        view.showSubtitle("")
        view.showSubtitleImages(nil)
    }

    /// Põe as legendas cuja hora já chegou (a última ganha) e volta quando for a hora da seguinte.
    /// Uma legenda (ou o fim de uma) na fila, pela ordem do tempo: as WebVTT trazem o fim logo a seguir ao início, e a
    /// fala seguinte pode começar antes desse fim.
    private func addSubtitle(_ time: CMTime, _ subtitle: Subtitle) {
        let at = pendingText.firstIndex { $0.time > time } ?? pendingText.count
        pendingText.insert((time, subtitle), at: at)
        showDueSubtitles()
    }

    private func showDueSubtitles() {
        subtitleTimer?.invalidate()
        subtitleTimer = nil
        guard !pendingText.isEmpty || imagesExpire != nil else { return }
        let now = synchronizer.currentTime()
        guard now.isValid, startTime != nil else { return scheduleSubtitles(after: 0.1) }
        while let first = pendingText.first, first.time <= now {
            pendingText.removeFirst()
            switch first.subtitle {
            case .text(let text):
                view.showSubtitle(text)
            case .images(let page):
                view.showSubtitleImages(page)
                imagesExpire = page.timeoutSeconds > 0 && !page.images.isEmpty
                    ? first.time + CMTime(value: CMTimeValue(page.timeoutSeconds), timescale: 1) : nil
            }
        }
        if let expire = imagesExpire, expire <= now {
            imagesExpire = nil
            view.showSubtitleImages(nil)
        }
        let next = [pendingText.first?.time, imagesExpire].compactMap { $0 }.min()
        if let next {
            let wait = (next - now).seconds
            scheduleSubtitles(after: min(max(wait, 0.01), 0.25))
        }
    }

    private func scheduleSubtitles(after seconds: Double) {
        subtitleTimer = Timer.scheduledTimer(withTimeInterval: seconds, repeats: false) { [weak self] _ in
            Task { @MainActor in self?.showDueSubtitles() }
        }
    }

    // MARK: Picture in Picture

    /// O Picture in Picture deste motor (o sistema pode não o ter, por exemplo num simulador sem ele).
    var pictureInPicture: AVPictureInPictureController? {
        if let pip { return pip }
        guard AVPictureInPictureController.isPictureInPictureSupported() else { return nil }
        let source = AVPictureInPictureController.ContentSource(sampleBufferDisplayLayer: view.displayLayer, playbackDelegate: self)
        let controller = AVPictureInPictureController(contentSource: source)
        #if os(iOS)
        controller.canStartPictureInPictureAutomaticallyFromInline = true
        #endif
        controller.delegate = self
        pip = controller
        return controller
    }

    /// De volta à app com a janela pequena aberta: fecha-se, e a imagem volta à página (o canal continua).
    func leavePip() {
        guard pipActive else { return }
        restoring = true
        pip?.stopPictureInPicture()
    }
}

extension GoatCorePlayback: AVPictureInPictureControllerDelegate {
    // O sistema chama-as na thread principal: o estado muda já (ir para segundo plano logo a seguir tem de o ver).
    nonisolated func pictureInPictureControllerWillStartPictureInPicture(_ controller: AVPictureInPictureController) {
        MainActor.assumeIsolated {
            self.pipActive = true
            self.restoring = false
        }
    }

    nonisolated func pictureInPictureController(_ controller: AVPictureInPictureController, failedToStartPictureInPictureWithError error: Error) {
        Task { @MainActor in self.pipActive = false }
    }

    /// Tocar em "voltar à app": o canal continua, não é o PiP a fechar.
    nonisolated func pictureInPictureController(_ controller: AVPictureInPictureController,
                                                restoreUserInterfaceForPictureInPictureStopWithCompletionHandler completionHandler: @escaping (Bool) -> Void) {
        Task { @MainActor in
            self.restoring = true
            completionHandler(true)
        }
    }

    nonisolated func pictureInPictureControllerDidStopPictureInPicture(_ controller: AVPictureInPictureController) {
        Task { @MainActor in
            self.pipActive = false
            let restored = self.restoring
            self.restoring = false
            if !restored { self.onPipEnded?() }
        }
    }
}

extension GoatCorePlayback: AVPictureInPictureSampleBufferPlaybackDelegate {
    nonisolated func pictureInPictureController(_ controller: AVPictureInPictureController, setPlaying playing: Bool) {
        Task { @MainActor in playing ? self.play() : self.pause() }
    }

    /// Um direto: sem princípio nem fim (o sistema não mostra a barra do tempo).
    nonisolated func pictureInPictureControllerTimeRangeForPlayback(_ controller: AVPictureInPictureController) -> CMTimeRange {
        CMTimeRange(start: .negativeInfinity, duration: .positiveInfinity)
    }

    nonisolated func pictureInPictureControllerIsPlaybackPaused(_ controller: AVPictureInPictureController) -> Bool {
        pausedForPip
    }

    nonisolated func pictureInPictureController(_ controller: AVPictureInPictureController, didTransitionToRenderSize newRenderSize: CMVideoDimensions) {}

    nonisolated func pictureInPictureController(_ controller: AVPictureInPictureController, skipByInterval skipInterval: CMTime,
                                                completion completionHandler: @escaping () -> Void) {
        completionHandler()
    }
}

/// O que se viu da ligação do canal a dar, para "Testar este canal" (ver ChannelProbe): só se conta, não se abre nada.
struct ProbeCounters: Sendable {
    var host = ""
    var hls = false
    /// A hora em que se abriu (uptime, ms).
    var openedAt: Int64 = 0
    /// O código da resposta (-1 = ainda não respondeu), os redirecionamentos e os bytes que chegaram.
    var status = -1
    var redirects = 0
    var bytes: Int64 = 0
    var firstByteMs: Int64 = -1
    var firstPictureMs: Int64 = -1
    /// Para "Informação do stream": o vídeo já no leitor à frente do relógio (ms, -1 = ainda não se sabe), e o que se
    /// está a fazer à imagem (desentrelaçar, aumentar).
    var bufferMs: Int64 = -1
    var deinterlacing = false
    var upscaling = false
    /// As imagens que não se mostraram depois de faltarem dados (ver ErrorConcealment).
    var concealed = 0
    /// Para o FreezeWatch (ver PlayerEngine): até onde já se mostrou o vídeo e se tocou o som (ms no relógio do leitor;
    /// o relógio, ou o último que chegou, se ficou para trás; -1 = ainda nada), as amostras que o demuxer tirou, se está
    /// a esconder uma falha de dados, se o relógio parou à espera de dados, e as faixas que o canal tem.
    var videoShownMs: Int64 = -1
    var audioPlayedMs: Int64 = -1
    var samples: Int64 = 0
    var concealing = false
    var waiting = false
    var hasVideo = false
    var hasAudio = false

    static func nowMs() -> Int64 { Int64(DispatchTime.now().uptimeNanoseconds / 1_000_000) }
}

/// Uma ligação ao stream e o que se faz com ela, numa fila própria: o pedido HTTP, o pipeline do núcleo partilhado e o
/// arranque do relógio (o vídeo começa na primeira imagem-chave; o som acerta por ela).
private final class StreamSession: NSObject, URLSessionDataDelegate {
    enum Event {
        case tracks([MediaTrack])
        case videoSize(width: Int, height: Int)
        /// A primeira imagem, com o tempo dela (onde o relógio começou).
        case started(CMTime)
        /// Abriu-se um ficheiro a meio: o PTS do início dele (90 kHz), para a posição contar desde lá.
        case origin(Int64)
        /// Um HLS (VOD) aberto a meio: o tempo (ms) do segmento por onde começou.
        case offset(Int64)
        /// As legendas do teletexto do canal.
        case textTracks([TextTrack])
        /// O vídeo pelo SPS (cadência, HDR, a descrição do formato).
        case videoDetails(VideoDetails)
        /// As legendas escolhidas mudam a este tempo ("" limpa).
        case text(CMTime, String)
        /// As imagens das legendas DVB escolhidas mudam a este tempo.
        case images(CMTime, SubtitleImages)
        /// Cortar as barras pretas: a parte do quadro com imagem a partir deste tempo.
        case crop(CMTime, VideoCrop)
        case httpStatus(Int)
        /// O leitor de som falhou e há outro no lugar dele.
        case audioRenderer(AVSampleBufferAudioRenderer)
        case failed(String)
        case ended
    }

    var onEvent: ((Event) -> Void)?
    /// Ver GoatCorePlayback.primary.
    var primary = false
    /// A velocidade pedida (o catch-up pode andar mais depressa); só se aplica depois de arrancar.
    var rate: Float = 1 {
        didSet {
            queue.async {
                self.drain = 1
                if self.running { self.synchronizer.setRate(self.rate, time: self.synchronizer.currentTime()) }
            }
        }
    }
    /// O buffer automático (Prefs.Buffer.auto; nil = um dos fixos, que voltam a dar com meio segundo à frente):
    /// definido antes de [start], depois só na fila.
    var adaptive: AdaptiveBuffer?
    /// Aberto no direto (não atrás dele no anel): só aí o buffer automático aprende e gasta o que está a mais.
    var adaptiveAtLive = true
    /// O que está à frente diz se a ligação acompanha (ver AdaptiveBuffer.onPlaying): não num HLS.
    var adaptiveDips = true

    /// Nivelar o volume e as vozes mais claras (nil = desligados): definido antes de [start], depois só na fila.
    var leveling: AudioLeveling?
    /// O atraso do som pedido nas definições (ver GoatCorePlayback.audioDelayMs): definido antes de [start].
    var audioDelay: CMTime = .zero

    private let display: AVSampleBufferDisplayLayer
    /// Só na fila (ver [replaceAudioRenderer]).
    private var audio: AVSampleBufferAudioRenderer
    private let synchronizer: AVSampleBufferRenderSynchronizer
    private let queue = DispatchQueue(label: "cc.slokker.goattv.goatcore", qos: .userInteractive)
    private let pipeline = MediaPipeline()
    /// Ver MediaPipeline.teletextPages (com o seu lock: lê-se da fila principal).
    var teletextPages: TeletextFeed { pipeline.teletextPages }
    /// Ver [ProbeCounters]; escreve-se das filas da rede e do vídeo, lê-se da principal.
    private let probeLock = OSAllocatedUnfairLock(initialState: ProbeCounters())
    var probe: ProbeCounters { probeLock.withLock { $0 } }

    private func noteBytes(_ count: Int) {
        probeLock.withLock {
            $0.bytes += Int64(count)
            if $0.firstByteMs < 0, $0.openedAt > 0 { $0.firstByteMs = ProbeCounters.nowMs() - $0.openedAt }
            // Um HLS não diz o código de cada segmento aqui, e um RTSP ou UDP não tem: se chegam bytes, respondeu bem.
            if $0.status < 0 { $0.status = 200 }
        }
    }
    private let urlSessionLock = OSAllocatedUnfairLock<URLSession?>(initialState: nil)
    /// Já se fechou (de outra thread): nada mais vai para o leitor.
    private let stopped = OSAllocatedUnfairLock(initialState: false)
    private var cancelled = false
    private var hasAudio = false
    private var hasVideo = false
    /// O primeiro tempo do vídeo (ou do som, sem vídeo) e o último que já está no leitor.
    private var startTime: CMTime?
    private var lastVideo: CMTime = .invalid
    private var lastAudio: CMTime = .invalid
    private var running = false
    private var userPaused = false
    private var stalled = false
    /// Já esteve em pausa: o que se vê ficou atrás do direto (o buffer automático deixa de contar até outro canal).
    private var wasPaused = false
    /// A velocidade a mais do buffer automático para gastar o que está à frente (1 = nenhuma; ver [adapt]).
    private var drain: Float = 1
    /// O som que vai para o leitor é AC-3/E-AC-3 em bruto: esse não se acelera sem se notar.
    private var bitstreamAudio = false
    private var watch: DispatchSourceTimer?
    private var reportedSize = false
    /// A ligação (HTTP) ou o ficheiro (uma gravação no disco) de onde vem o stream.
    private var task: URLSessionDataTask?
    private var file: FileHandle?
    /// À frente do relógio há tanto que se parou de ler (a camada guarda tudo o que recebe; sem isto, uma gravação
    /// ou o anel atrás do direto, que chegam à velocidade do disco, enchiam a memória).
    private var suspended = false {
        didSet { hold.withLock { $0 = suspended } }
    }
    /// O mesmo, para o leitor do HLS (que corre noutra thread).
    private let hold = OSAllocatedUnfairLock(initialState: false)
    /// Quem lê o canal quando não é uma ligação HTTP seguida: um HLS, ou um RTMP, RTSP ou UDP.
    private var reader: StreamReader?
    /// O que se abriu, para o abrir outra vez de outra maneira (ver [reopen]).
    private var opened: (url: URL, headers: [String: String], startMs: Int64)?
    /// Já se viu que o endereço não é uma playlist, ou que é: não se troca mais de uma vez.
    private var sniffed = false
    /// O tamanho do ficheiro, se o servidor deixa ler de onde se quiser (0 = não deixa, ou é um direto).
    private var seekableLength: Int64 = 0
    /// O ponto onde começar num ficheiro que não é um TS (esse já abre no sítio, ver TsSeek).
    private var containerStartMs: Int64 = 0
    /// O stream acabou de chegar: o fim conta quando o relógio chegar ao último que está no leitor.
    private var inputEnded = false
    /// Quando chegaram os últimos dados da ligação (ou se abriu, ou se voltou a ler); ver [checkNetwork].
    private var lastArrival = DispatchTime.now()
    private static let silenceSeconds = 15.0
    private static let maxAheadSeconds = 20.0
    private static let resumeAheadSeconds = 10.0

    #if DEBUG
    /// As etapas do arranque do canal (o GoatZap do Android): só nas versões de testes, só na fila.
    private var zap: ZapTimeline?
    #endif

    /// Regista a etapa [stage] do arranque, com os ms desde a anterior (só nas versões de testes; na fila).
    private func zapMark(_ stage: String, _ detail: @autoclosure () -> String = "") {
        #if DEBUG
        let now = ProbeCounters.nowMs()
        if zap == nil { zap = ZapTimeline(startMs: now) }
        if let line = zap?.mark(stage, nowMs: now, detail: detail()) { DebugLog.add("GoatZap: \(line)") }
        #endif
    }

    init(display: AVSampleBufferDisplayLayer, audio: AVSampleBufferAudioRenderer, synchronizer: AVSampleBufferRenderSynchronizer,
         deinterlace: String, picture: PictureAdjust, upscale: String, screen: (width: Int, height: Int), autoCrop: Bool = false) {
        self.display = display
        cropper = autoCrop ? BlackBarDetector() : nil
        self.audio = audio
        self.synchronizer = synchronizer
        self.deinterlace = deinterlace
        self.picture = picture
        self.screen = screen
        if upscale != "off" {
            if InterlacedVideo.metalFXSupported {
                upscaler = VideoUpscale(setting: upscale)
            } else {
                DebugLog.add("GoatCore: upscale: this device has no MetalFX spatial scaler, no upscaling")
            }
        }
        super.init()
        // Com o aumento: o vídeo mais pequeno do que o ecrã vai pelo mesmo caminho (ver MediaPipeline.upscaleVideo).
        if let up = upscaler {
            pipeline.upscaleVideo = { w, h in up.wanted(width: w, height: h, screenWidth: screen.width, screenHeight: screen.height) }
        }
        // O H.264 entrelaçado passa pelo desentrelaçador (ver [interlacedVideo]); desligado, vai como o resto. Com
        // ajustes da imagem, o vídeo de 8 bits SDR vai pelo mesmo caminho (ver MediaPipeline.adjustVideo).
        pipeline.deinterlaceVideo = deinterlace != "off"
        // Cortar as barras pretas: o vídeo de 8 bits SDR até 1080 linhas vai também pela GPU (para se ver a imagem), e o
        // AFD lê-se de todo o vídeo (o resto, o 4K e o HDR, só pelo AFD).
        pipeline.adjustVideo = !picture.neutral || autoCrop
        if autoCrop {
            pipeline.onAfd = { [weak self] pts, code in self?.afd(code, pts: pts) }
        }
        pipeline.onInterlacedVideo = { [weak self] b, bottomFirst, progressive in
            if self?.generalVideo == false { self?.interlacedVideo(b, bottomFirst: bottomFirst, progressive: progressive) }
        }
        pipeline.onTracks = { [weak self] tracks in
            guard let self else { return }
            self.zapMark("tracks", tracks.map(\.codec).joined(separator: " ") + " (\(self.pipeline.replayedPackets) early packets replayed)")
            self.pipelineTracks = tracks
            self.publishTracks()
        }
        pipeline.onVideo = { [weak self] b in if self?.generalVideo == false { self?.compressedVideo(b) } }
        pipeline.onCodedVideo = { [weak self] v in if self?.generalVideo == false { self?.codedVideo(v) } }
        pipeline.onAudio = { [weak self] b in if self?.generalAudio == false { self?.audioSample(b) } }
        pipeline.onUnsupported = { [weak self] what in self?.openFFmpeg(what) }
        pipeline.onTextTracks = { [weak self] list in self?.onEvent?(.textTracks(list)) }
        pipeline.onVideoDetails = { [weak self] details in self?.onEvent?(.videoDetails(details)) }
        pipeline.onText = { [weak self] pts, text in
            guard let self, !self.closed else { return }
            self.onEvent?(.text(CMTime(value: pts, timescale: 90_000), text))
        }
        pipeline.onImages = { [weak self] pts, page in
            guard let self, !self.closed else { return }
            self.onEvent?(.images(CMTime(value: pts, timescale: 90_000), page))
        }
        // Um salto no relógio do canal já chega aqui com o tempo seguido (TsClock): o leitor continua sem parar.
        pipeline.onJump = {}
    }

    func start(_ url: URL, headers: [String: String], startMs: Int64, hls: Bool) {
        queue.async {
            self.zapMark("open")
            self.startWatch()
        }
        queue.async { self.opened = (url, headers, startMs) }
        if LiveSocketReader.handles(url) {
            queue.async { self.openLive(url, headers: headers) }
            return
        }
        if hls {
            queue.async { self.openHls(url, headers: headers, startMs: startMs) }
            return
        }
        if url.isFileURL {
            queue.async { self.openFile(url, startMs: startMs) }
            return
        }
        guard startMs > 0 else {
            queue.async { self.connect(url, headers: headers, from: 0) }
            return
        }
        // O ponto pedido num ficheiro do fornecedor: umas leituras pequenas para saber onde fica, depois o stream daí.
        DispatchQueue.global(qos: .userInitiated).async {
            let plan = Self.plan(url, headers: headers, startMs: startMs)
            self.queue.async {
                guard !self.closed else { return }
                if let plan { self.onEvent?(.origin(plan.firstPts)) } else { self.containerStartMs = startMs }
                self.connect(url, headers: headers, from: plan?.position ?? 0)
            }
        }
    }

    /// As leituras do TsSeek num ficheiro HTTP (com Range), uma de cada vez e à espera de cada uma.
    private static func plan(_ url: URL, headers: [String: String], startMs: Int64) -> TsSeek.Plan? {
        let session = URLSession(configuration: .ephemeral)
        defer { session.invalidateAndCancel() }
        func fetch(_ range: String) -> (Data, HTTPURLResponse)? {
            var request = URLRequest(url: url)
            for (k, v) in headers { request.setValue(v, forHTTPHeaderField: k) }
            request.setValue("bytes=\(range)", forHTTPHeaderField: "Range")
            request.timeoutInterval = 10
            let done = DispatchSemaphore(value: 0)
            var result: (Data, HTTPURLResponse)?
            session.dataTask(with: request) { data, response, _ in
                if let data, let http = response as? HTTPURLResponse, http.statusCode == 206 { result = (data, http) }
                done.signal()
            }.resume()
            done.wait()
            return result
        }
        // O tamanho vem no Content-Range da primeira leitura ("bytes 0-1048575/123456789"); sem ele não se salta.
        guard let first = fetch("0-\(TsSeek.probe - 1)"),
              let total = (first.1.value(forHTTPHeaderField: "Content-Range")?.split(separator: "/").last).flatMap({ Int64($0) }) else { return nil }
        return TsSeek.plan(length: total, startMs: startMs) { at, n in
            if at == 0 { return first.0 }
            return fetch("\(at)-\(at + Int64(n) - 1)")?.0 ?? Data()
        }
    }

    /// Um RTMP, RTSP, UDP ou RTP: a ligação é do LiveSocketReader.
    private func openLive(_ url: URL, headers: [String: String]) {
        guard !closed else { return }
        sniffed = true
        probeLock.withLock { $0 = ProbeCounters(host: url.host ?? "", openedAt: ProbeCounters.nowMs()) }
        let agent = headers.first { $0.key.caseInsensitiveCompare("User-Agent") == .orderedSame }?.value
        run(LiveSocketReader(url: url, userAgent: agent ?? ""))
    }

    /// Um HLS: a playlist e os segmentos pelo HlsReader, que espera enquanto há muito à frente. [separate]: o vídeo e os
    /// sons à parte vão cada um para o seu FFmpeg (um formato que não passa para um TS).
    private func openHls(_ url: URL, headers: [String: String], startMs: Int64, separate: Bool = false) {
        guard !closed else { return }
        probeLock.withLock { $0 = ProbeCounters(host: url.host ?? "", hls: true, openedAt: ProbeCounters.nowMs()) }
        let reader = HlsReader(url: url, headers: headers)
        reader.startMs = startMs
        reader.primary = primary
        reader.onStart = { [weak self] ms in self?.onEvent?(.offset(ms)) }
        if separate {
            reader.separate = true
            reader.holdQuality = true
            reader.onLanes = { [weak self] languages in
                guard let self else { return }
                self.queue.async { self.openLanes(languages) }
            }
            reader.onLane = { [weak self] lane, data in
                guard let self else { return }
                self.noteBytes(data.count)
                self.queue.async { if !self.closed, lane < self.inputs.count { self.inputs[lane].feed(data) } }
            }
        }
        run(reader)
    }

    private func run(_ reader: StreamReader) {
        let hold = self.hold
        reader.shouldWait = { hold.withLock { $0 } }
        reader.onData = { [weak self] data in
            guard let self else { return }
            self.noteBytes(data.count)
            self.queue.async {
                guard !self.closed else { return }
                self.zapMark("first byte")
                self.ingest(data)
            }
        }
        reader.onEnd = { [weak self] error in
            guard let self else { return }
            self.queue.async {
                guard !self.closed else { return }
                if let error {
                    if let f = error as? HlsReader.Failure, self.reopen(f) { return }
                    if let f = error as? HlsReader.Failure, case .http(let code) = f { self.onEvent?(.httpStatus(code)) }
                    self.fail("\(error)")
                    return
                }
                self.endInput()
            }
        }
        self.reader = reader
        reader.start()
    }

    /// O HlsReader não serve assim: o endereço não é uma playlist (abre-se como um stream seguido), ou os formatos não se
    /// juntam num TS (abre-se com cada lado à parte). false = é mesmo um erro.
    private func reopen(_ failure: HlsReader.Failure) -> Bool {
        guard let opened, inputs.isEmpty else { return false }
        switch failure {
        case .notPlaylist where !sniffed:
            sniffed = true
            DebugLog.add("GoatCore: not a playlist, opening it as a stream")
            reader?.stop()
            reader = nil
            containerStartMs = opened.startMs
            connect(opened.url, headers: opened.headers, from: 0)
            return true
        case .separate(let why):
            DebugLog.add("GoatCore: \(why) in separate tracks, opening each with FFmpeg")
            reader?.stop()
            openHls(opened.url, headers: opened.headers, startMs: opened.startMs, separate: true)
            return true
        default: return false
        }
    }

    /// Uma gravação no disco: lê-se aos bocados na fila (ver [pumpFile]), a começar no ponto pedido.
    private func openFile(_ url: URL, startMs: Int64) {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return fail("file: cannot open") }
        file = handle
        if startMs > 0 {
            let length = (try? handle.seekToEnd()).map { Int64($0) } ?? 0
            let plan = try? TsSeek.plan(length: length, startMs: startMs) { at, n in
                try handle.seek(toOffset: UInt64(at))
                return try handle.read(upToCount: n) ?? Data()
            }
            if let plan { onEvent?(.origin(plan.firstPts)) } else { containerStartMs = startMs }
            try? handle.seek(toOffset: UInt64(plan?.position ?? 0))
        }
        pumpFile()
    }

    private func pumpFile() {
        guard !closed, let file else { return }
        if suspended {
            queue.asyncAfter(deadline: .now() + 0.1) { self.pumpFile() }
            return
        }
        guard let data = try? file.read(upToCount: 256 * 1024), !data.isEmpty else {
            endInput()
            return
        }
        ingest(data)
        queue.async { self.pumpFile() }
    }

    /// Na fila: abre a ligação (a partir de [position], com Range), se entretanto não se fechou.
    private func connect(_ url: URL, headers: [String: String], from position: Int64) {
        guard !closed else { return }
        probeLock.withLock { $0 = ProbeCounters(host: url.host ?? "", openedAt: ProbeCounters.nowMs()) }
        let config = URLSessionConfiguration.default
        config.requestCachePolicy = .reloadIgnoringLocalCacheData
        // Quem conta o tempo sem dados é o [checkNetwork]: o da URLSession também contava com a ligação em pausa (muito à
        // frente, depois de recuar no direto) e dava por caída uma que estava bem.
        config.timeoutIntervalForRequest = 24 * 60 * 60
        config.timeoutIntervalForResource = 7 * 24 * 60 * 60
        config.httpMaximumConnectionsPerHost = 1
        let delegateQueue = OperationQueue()
        delegateQueue.underlyingQueue = queue
        delegateQueue.maxConcurrentOperationCount = 1
        let s = URLSession(configuration: config, delegate: self, delegateQueue: delegateQueue)
        var request = URLRequest(url: url)
        for (k, v) in headers { request.setValue(v, forHTTPHeaderField: k) }
        if position > 0 { request.setValue("bytes=\(position)-", forHTTPHeaderField: "Range") }
        // O pedido cria-se antes de o [cancel] (de outra thread) poder invalidar a sessão: depois disso fechava a app.
        let t = s.dataTask(with: request)
        urlSessionLock.withLock { $0 = s }
        // O [cancel] veio entretanto e não viu esta sessão.
        if stopped.withLock({ $0 }) { s.invalidateAndCancel() }
        task = t
        lastArrival = .now()
        t.resume()
    }

    /// Sem dados da ligação há [silenceSeconds] (nem a resposta), sem ser por se ter parado de ler: caiu.
    private func checkNetwork() {
        guard task != nil, !suspended, !streamOver, !cancelled,
              DispatchTime.now() > lastArrival + Self.silenceSeconds else { return }
        pipeline.flush()
        fail("network: no data for \(Int(Self.silenceSeconds)) s")
    }

    /// Fecha já a ligação (o fornecedor pode só deixar uma de cada vez); o que ainda estiver na fila não chega ao leitor.
    func cancel() {
        stopped.withLock { $0 = true }
        queue.async { self.inputs.forEach { $0.stop() } }
        urlSessionLock.withLock { $0?.invalidateAndCancel() }
        queue.async {
            self.cancelled = true
            self.watch?.cancel()
            self.heldTimer?.cancel()
            self.heldTimer = nil
            self.held = []
            self.heldCoded = []
            self.parked = []
            self.early = []
            self.waitingPackets = []
            self.inputs.forEach { $0.stop() }
            try? self.file?.close()
            self.file = nil
            self.reader?.stop()
            self.reader = nil
            self.leveling?.finish()
        }
    }

    /// Outras legendas ([TextTrack.key], nil = nenhumas): as que já passaram pelo leitor descodificam-se logo.
    func selectText(_ key: Int?) {
        queue.async {
            self.pipeline.selectText(key)
            self.selectFileText(key)
        }
    }

    /// Outra faixa de áudio: o som que já estava no leitor sai, e o novo entra a partir de agora.
    func selectAudio(_ pid: Int) {
        queue.async {
            self.pipeline.audioPid = pid
            if let track = self.ffmpegTracks.first(where: { $0.stream.kind == .audio && $0.id == pid }) {
                self.ffmpegAudio = (pid, SoftwareAudio(stream: track.stream))
            }
            self.audio.flush()
            self.leveling?.reset()
            self.softwareAudio?.reset()
            self.recentAudio = []
            self.lastAudio = .invalid
        }
    }

    func pause() {
        queue.async {
            self.userPaused = true
            self.wasPaused = true
            if self.running { self.synchronizer.rate = 0 }
        }
    }

    func resume() {
        queue.async {
            self.userPaused = false
            self.drain = 1
            if self.running, !self.stalled { self.synchronizer.rate = self.rate }
        }
    }

    // MARK: Rede

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        if let http = response as? HTTPURLResponse { probeLock.withLock { $0.status = http.statusCode } }
        zapMark("connected", "HTTP \((response as? HTTPURLResponse)?.statusCode ?? 0)")
        if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
            onEvent?(.httpStatus(http.statusCode))
            fail("HTTP \(http.statusCode)")
            completionHandler(.cancel)
            return
        }
        if let http = response as? HTTPURLResponse, http.statusCode == 200, http.expectedContentLength > 0,
           http.value(forHTTPHeaderField: "Accept-Ranges")?.lowercased().contains("bytes") == true,
           http.value(forHTTPHeaderField: "Content-Encoding") == nil {
            seekableLength = http.expectedContentLength
        }
        completionHandler(.allow)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        guard !closed, dataTask === task else { return }
        lastArrival = .now()
        noteBytes(data.count)
        zapMark("first byte")
        ingest(data)
    }

    /// O servidor passou a ligação para outro endereço: segue-se (como antes), e conta-se.
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        probeLock.withLock { $0.redirects += 1 }
        completionHandler(request)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        // Uma ligação que já se trocou por outra (ver [openFFmpeg] e [ingest]) não conta.
        guard !cancelled, task === self.task else { return }
        if let error {
            pipeline.flush()
            fail("network: \(error.localizedDescription)")
        } else {
            endInput()
        }
    }

    /// O stream acabou e já se viu tudo.
    private func finish() {
        guard !cancelled else { return }
        cancelled = true
        watch?.cancel()
        onEvent?(.ended)
    }

    private func fail(_ why: String) {
        guard !cancelled else { return }
        cancelled = true
        watch?.cancel()
        dropConnection()
        reader?.stop()
        inputs.forEach { $0.stop() }
        onEvent?(.failed(why))
    }

    /// Fecha a ligação HTTP desta sessão (o que ainda vier dela não conta).
    private func dropConnection() {
        task = nil
        urlSessionLock.withLock {
            $0?.invalidateAndCancel()
            $0 = nil
        }
    }

    // MARK: O caminho geral (FFmpeg)

    /// O FFmpeg a separar o stream, quando é um contentor ou um formato que o núcleo partilhado não lê (ver FFmpegInput):
    /// um, ou um por cada lado de um HLS com o som à parte ([openLanes]).
    private var inputs: [FFmpegInput] = []
    /// A imagem e o som que vêm de lá. Num TS só vem o que o núcleo não toca: o resto (a imagem pelo hardware, o AC-3, o
    /// teletexto) continua a sair do pipeline.
    private var generalVideo = false
    private var generalAudio = false
    /// Uma faixa de lá: o número dela aqui (o do lado × 1000 + o do FFmpeg) e a língua, que num HLS é a playlist que diz.
    private struct GeneralTrack {
        let id: Int
        let stream: FFmpegStream
        let language: String?
    }
    private var pipelineTracks: [MediaTrack] = []
    private var ffmpegTracks: [GeneralTrack] = []
    private var ffmpegVideo: GeneralTrack?
    private var ffmpegAudio: (index: Int, decoder: SoftwareAudio)?
    private var ffmpegSamples: Int64 = 0
    /// Os que ainda não disseram que faixas têm (até lá, os pacotes esperam), e os que ainda não acabaram.
    private var lanesOpening = 0
    private var lanesOpen = 0
    /// Não vem mais nada da rede ou do ficheiro.
    private var streamOver = false
    private var waitingPackets: [(lane: Int, packet: FFmpegPacket)] = []
    /// Num TS com o som do FFmpeg: a primeira imagem já cá está, mas o relógio espera por ele.
    private var waitingStart: CMTime?
    /// Num TS, os tempos do FFmpeg seguem o mesmo relógio que os do pipeline (os saltos, a volta dos 33 bits).
    private var generalTs = false
    private var videoClock = TsClock()
    private var audioClock = TsClock()
    /// O ficheiro em HTTP que o FFmpeg lê, e os bytes que já se contavam antes dele.
    private var httpSource: HttpByteSource?
    private var bytesBefore: Int64 = 0
    /// As falas das legendas de texto dos últimos minutos, a faixa escolhida e quando sai a fala que está no ecrã.
    private var fileText: [(track: Int, start: Int64, end: Int64, text: String)] = []
    private var fileTextTrack: Int?
    private var fileTextEnd: Int64?
    private static let maxFileText = 600
    /// O início do stream, até o canal estar a dar: se o FFmpeg tiver de o abrir, precisa dos cabeçalhos.
    private var early: [Data] = []
    private var earlyBytes = 0
    private static let maxEarly = 8 << 20

    /// O que chegou da rede ou do ficheiro.
    private func ingest(_ data: Data) {
        if let input = inputs.first {
            // As legendas e o que o pipeline toca continuam a sair dele.
            if generalTs { pipeline.feed(data) }
            input.feed(data)
            return
        }
        if !sniffed, reader == nil, file == nil, data.count >= 8 {
            sniffed = true
            // Um endereço que não diz que é uma playlist (nem um MPD), mas é.
            if let opened, HlsReader.looksLikePlaylist(data) || HlsReader.looksLikeDash(data) {
                DebugLog.add("GoatCore: it is a playlist, opening it as HLS")
                dropConnection()
                openHls(opened.url, headers: opened.headers, startMs: opened.startMs)
                return
            }
        }
        if earlyBytes >= 0 {
            early.append(data)
            earlyBytes += data.count
            if earlyBytes > Self.maxEarly || startTime != nil && (!hasAudio || lastAudio.isValid) {
                early = []
                earlyBytes = -1
            }
        }
        pipeline.feed(data)
    }

    /// O stream acabou de chegar. O fim conta quando o que está no leitor acabar de passar (ver [checkBuffer]).
    private func endInput() {
        streamOver = true
        if inputs.isEmpty || generalTs { pipeline.flush() }
        if lanesOpen > 0 { return inputs.forEach { $0.finish() } }
        inputEnded = true
        if startTime == nil { finish() }
    }

    /// O núcleo partilhado não toca este stream ([what]): abre-o o FFmpeg, com os mesmos bytes e a mesma ligação. Um
    /// cifrado sem a chave não: saía só lixo.
    private func openFFmpeg(_ what: String) {
        guard !closed, inputs.isEmpty else { return }
        guard !what.contains("encrypted"), !what.contains("DRM") else { return fail("unsupported \(what)") }
        DebugLog.add("GoatCore: \(what), opening with FFmpeg")
        generalTs = pipeline.isTs
        generalVideo = !generalTs || what.hasPrefix("video") || !pipeline.hasVideo
        generalAudio = !generalTs || what.hasPrefix("audio") || !pipeline.hasAudio
        (reader as? HlsReader)?.holdQuality = true
        // Um ficheiro: o FFmpeg lê-o de onde precisar (o índice de um MP4 pode estar no fim), e começa no ponto pedido.
        var source: ByteSource?
        if !generalTs, reader == nil, let opened {
            if file != nil {
                source = try? FileByteSource(opened.url)
                if source != nil {
                    try? file?.close()
                    file = nil
                }
            } else if seekableLength > 0 {
                var head = Data()
                for d in early { head.append(d) }
                // Uma ligação de cada vez: a seguinte abre quando o que já chegou não bastar.
                dropConnection()
                let http = HttpByteSource(opened.url, headers: opened.headers, length: seekableLength, head: head)
                bytesBefore = probe.bytes
                httpSource = http
                source = http
            }
        }
        let input = FFmpegInput(queue: queue, source: source, startMs: containerStartMs)
        if source == nil { for d in early { input.feed(d) } }
        early = []
        open([input], languages: [nil], what)
    }

    /// Um HLS com o vídeo e os sons à parte, em formatos que não se juntam num TS: um FFmpeg para cada.
    private func openLanes(_ languages: [String?]) {
        guard !closed, inputs.isEmpty else { return }
        generalVideo = true
        generalAudio = true
        let all: [String?] = [nil] + languages
        open(all.map { _ in FFmpegInput(queue: queue) }, languages: all, "HLS with separate tracks")
    }

    private func open(_ list: [FFmpegInput], languages: [String?], _ what: String) {
        inputs = list
        lanesOpening = list.count
        lanesOpen = list.count
        let hold = self.hold
        let video = generalVideo, audio = generalAudio, text = !generalTs
        for (lane, input) in list.enumerated() {
            var found = false
            input.shouldWait = { hold.withLock { $0 } }
            input.wants = { kind in
                switch kind {
                case .video: video
                case .audio: audio
                case .text: text
                }
            }
            input.onOrigin = { [weak self] in self?.onEvent?(.origin($0)) }
            input.onStreams = { [weak self] streams in
                guard let self, !self.closed else { return }
                found = true
                self.ffmpegTracks += streams.map {
                    GeneralTrack(id: lane * 1000 + $0.index, stream: $0, language: $0.language ?? languages[lane])
                }
                self.laneOpened()
            }
            input.onPacket = { [weak self] in self?.ffmpegPacket($0, lane) }
            input.onEnd = { [weak self] why in
                guard let self, !self.closed else { return }
                self.lanesOpen -= 1
                if !found {
                    DebugLog.add("GoatCore: FFmpeg did not open it: \(why ?? "nothing to play")")
                    self.laneOpened()
                }
                guard self.lanesOpen == 0 else { return }
                // Num TS, o que o núcleo toca continua mesmo que o resto não abra.
                if self.generalTs, !(self.generalVideo && self.generalAudio) {
                    guard self.streamOver else { return }
                    self.inputEnded = true
                    if self.startTime == nil { self.finish() }
                    return
                }
                if let why, why.hasPrefix("network") || why.hasPrefix("HTTP") { return self.fail(why) }
                if why != nil || self.startTime == nil { return self.fail("unsupported \(what) (\(why ?? "nothing to play"))") }
                self.inputEnded = true
            }
            input.start()
        }
    }

    /// Mais um FFmpeg disse que faixas tem (ou que não abre): com todos, escolhem-se e sai o que esperava.
    private func laneOpened() {
        lanesOpening -= 1
        guard lanesOpening == 0 else { return }
        ffmpegVideo = ffmpegTracks.first { $0.stream.kind == .video }
        let sound = ffmpegTracks.filter { $0.stream.kind == .audio }
        let chosen = sound.first { $0.id == pipeline.audioPid } ?? sound.first
        ffmpegAudio = chosen.map { ($0.id, SoftwareAudio(stream: $0.stream)) }
        if !ffmpegTracks.isEmpty { DebugLog.add("GoatCore: FFmpeg found " + ffmpegTracks.map(\.stream.codec).joined(separator: ", ")) }
        if let video = ffmpegVideo {
            let deinterlace = self.deinterlace
            software = nil
            softwareFailed = false
            makeSoftware = { SoftwareVideo(deinterlace: deinterlace, stream: video.stream) }
        }
        publishTracks()
        let texts = ffmpegTracks.filter { $0.stream.kind == .text }
        if !texts.isEmpty {
            onEvent?(.textTracks(texts.map { TextTrack(index: $0.id, language: $0.language, hearingImpaired: $0.stream.hearingImpaired) }))
        }
        let waiting = waitingPackets
        waitingPackets = []
        for w in waiting { ffmpegPacket(w.packet, w.lane) }
        if let start = waitingStart {
            waitingStart = nil
            if startTime == nil { begin(at: start) }
        }
    }

    /// As faixas do canal: as do pipeline que ele toca e as que vêm do FFmpeg.
    private func publishTracks() {
        var list = pipelineTracks.filter { t in
            switch t.kind {
            case .video: !generalVideo
            case .audio: !generalAudio
            default: true
            }
        }
        list += ffmpegTracks.filter { $0.stream.kind == .audio || $0.id == ffmpegVideo?.id }.map {
            MediaTrack(index: $0.id, codec: $0.stream.codec, kind: $0.stream.kind == .video ? .video : .audio, language: $0.language,
                       channels: $0.stream.channels, sampleRate: $0.stream.sampleRate)
        }
        hasVideo = list.contains { $0.kind == .video }
        hasAudio = list.contains { $0.kind == .audio }
        onEvent?(.tracks(list))
    }

    /// Os tempos de um pacote de um TS no relógio seguido do pipeline (ver TsClock).
    private func timed(_ p: FFmpegPacket, _ clock: TsClock) -> FFmpegPacket {
        guard generalTs else { return p }
        let pts = clock.unwrap(ts: p.pts & (1 << 33 - 1))
        return FFmpegPacket(stream: p.stream, data: p.data, pts: pts, dts: pts - (p.pts - p.dts), keyframe: p.keyframe, duration: p.duration)
    }

    /// Uma fala das legendas de texto: guarda-se, e mostra-se se for a faixa escolhida.
    private func fileTextPacket(_ p: FFmpegPacket, _ track: GeneralTrack) {
        let text = track.stream.text(p)
        let end = p.pts + (p.duration > 0 ? p.duration : 5 * 90_000)
        fileText.append((track.id, p.pts, end, text))
        if fileText.count > Self.maxFileText { fileText.removeFirst(fileText.count - Self.maxFileText) }
        if track.id == fileTextTrack { showFileText(p.pts, end, text) }
    }

    private func showFileText(_ start: Int64, _ end: Int64, _ text: String) {
        // A fala seguinte toma o lugar da que ainda lá estava.
        clearFileText(before: start)
        onEvent?(.text(CMTime(value: start, timescale: 90_000), text))
        fileTextEnd = end
    }

    /// A fala no ecrã sai, se acaba antes de [time].
    private func clearFileText(before time: Int64) {
        guard let end = fileTextEnd, end <= time else { return }
        fileTextEnd = nil
        onEvent?(.text(CMTime(value: end, timescale: 90_000), ""))
    }

    private func selectFileText(_ key: Int?) {
        fileTextTrack = ffmpegTracks.contains { $0.stream.kind == .text && $0.id == key } ? key : nil
        fileTextEnd = nil
        guard let track = fileTextTrack else { return }
        let now = synchronizer.currentTime()
        let from = now.isValid ? CMTimeConvertScale(now, timescale: 90_000, method: .roundTowardZero).value : 0
        for t in fileText where t.track == track && t.end > from { showFileText(t.start, t.end, t.text) }
    }

    private func ffmpegPacket(_ packet: FFmpegPacket, _ lane: Int) {
        guard !closed else { return }
        guard lanesOpening == 0 else {
            waitingPackets.append((lane, packet))
            return
        }
        let id = lane * 1000 + packet.stream
        if let video = ffmpegVideo, id == video.id {
            let p = timed(packet, videoClock)
            ffmpegSamples += 1
            clearFileText(before: p.dts)
            if let format = video.stream.hardwareFormat {
                if let b = p.sample(format) { compressedVideo(b) }
            } else {
                codedVideo(CodedVideo(data: p.data, pts: p.pts, dts: p.dts, keyframe: p.keyframe))
            }
        } else if let text = ffmpegTracks.first(where: { $0.id == id && $0.stream.kind == .text }) {
            fileTextPacket(packet, text)
        } else if let sound = ffmpegAudio, id == sound.index {
            let p = timed(packet, audioClock)
            ffmpegSamples += 1
            if audio.status == .failed {
                recoveries += 1
                guard recoveries <= 20 else { return fail("audio renderer: \(Self.describe(audio.error))") }
                replaceAudioRenderer()
            }
            guard let decoded = sound.decoder.decode(p.data, time: CMTime(value: p.pts, timescale: 90_000)) else {
                return fail("unsupported audio in FFmpeg")
            }
            for pcm in decoded { enqueueAudio(pcm) }
        }
    }

    // MARK: Só o som

    /// O vídeo que chega sem imagem, pelo caminho por onde ia (ver [park]).
    private enum ParkedVideo {
        case compressed(CMSampleBuffer)
        case interlaced(CMSampleBuffer, bottomFirst: Bool, progressive: Bool)
        case coded(CodedVideo)

        var pts: CMTime {
            switch self {
            case .compressed(let b), .interlaced(let b, _, _): CMSampleBufferGetPresentationTimeStamp(b)
            case .coded(let v): CMTime(value: v.pts, timescale: 90_000)
            }
        }

        var isKey: Bool {
            switch self {
            case .compressed(let b), .interlaced(let b, _, _): StreamSession.isSync(b)
            case .coded(let v): v.keyframe
            }
        }
    }

    /// Ver GoatCorePlayback.videoOff (só na fila).
    private var videoOff = false
    /// Sem imagem: o vídeo desde a última imagem-chave que já passou no relógio (para a imagem voltar logo, sem esperar
    /// pela seguinte nem pelo que está à frente); o anterior sai.
    private var parked: [ParkedVideo] = []
    private static let maxParked = 1_500

    func setVideoOff(_ off: Bool) {
        queue.async { self.applyVideoOff(off) }
    }

    private func applyVideoOff(_ off: Bool) {
        guard off != videoOff, !closed else { return }
        videoOff = off
        DebugLog.add(off ? "GoatCore: video off (sound only)" : "GoatCore: video on")
        // Em qualquer dos sentidos, o que a camada e os descodificadores tinham já não serve.
        held = []
        heldCoded = []
        heldLast = .invalid
        heldTimer?.cancel()
        heldTimer = nil
        interlaced?.reset()
        software?.reset()
        display.flush()
        recentVideo.removeAll()
        if off { return }
        // A imagem volta: o que ficou desde a imagem-chave do momento entra pelo caminho de sempre.
        let list = parked
        parked = []
        waitSync = false
        for v in list {
            switch v {
            case .compressed(let b): compressedVideo(b)
            case .interlaced(let b, let bottomFirst, let progressive): interlacedVideo(b, bottomFirst: bottomFirst, progressive: progressive)
            case .coded(let c): codedVideo(c)
            }
        }
    }

    /// Guarda [v] enquanto não há imagem (ver [parked]).
    private func park(_ v: ParkedVideo) {
        guard !closed else { return }
        let pts = v.pts
        if pts.isValid, !lastVideo.isValid || pts > lastVideo { lastVideo = pts }
        if v.isKey, !parked.isEmpty {
            let now = synchronizer.currentTime()
            if now.isValid, let cut = parked.lastIndex(where: { $0.isKey && $0.pts.isValid && $0.pts <= now }), cut > 0 {
                parked.removeFirst(cut)
            }
        }
        parked.append(v)
        // Demais (um relógio que saltou, um canal sem imagens-chave): sai o mais antigo, até à imagem-chave seguinte.
        if parked.count > Self.maxParked {
            if let next = parked.dropFirst().firstIndex(where: { $0.isKey }) {
                parked.removeFirst(next)
            } else {
                parked.removeFirst(parked.count - Self.maxParked)
            }
        }
    }

    // MARK: Amostras e relógio

    private var closed: Bool { cancelled || stopped.withLock { $0 } }

    /// O vídeo descodificado aqui pelo FFmpeg (ver SoftwareVideo): o MPEG-2, o que só o FFmpeg separa (ver [openFFmpeg]) e
    /// o que o descodificador da Apple recusou (ver [rescueVideo]).
    private var software: SoftwareVideo?
    private lazy var makeSoftware: () -> SoftwareVideo? = { [deinterlace = self.deinterlace] in SoftwareVideo(deinterlace: deinterlace) }
    /// As imagens comprimidas para ele, à espera da hora (as descodificadas ocupam muita memória, ver [held]).
    private var heldCoded: [CodedVideo] = []
    private static let softwareAhead = 0.6
    private var releasing = false
    private var softwareFailed = false

    /// Definições → Desentrelaçar, para o MPEG-2 (o bwdif do SoftwareVideo) e o H.264 entrelaçado (InterlacedVideo).
    private let deinterlace: String

    /// O H.264 entrelaçado (os 576i e 1080i), descodificado aqui e desentrelaçado na GPU: a camada não o faz. E o
    /// vídeo com ajustes da imagem, que se fazem no mesmo sítio.
    private var interlaced: InterlacedVideo?
    private var interlacedFailed = false
    /// Os ajustes da imagem (só na fila, ver [setPicture]).
    private var picture: PictureAdjust
    /// O aumento da imagem (nil = desligado, ou sem MetalFX) e o ecrã em píxeis.
    private var upscaler: VideoUpscale?
    private let screen: (width: Int, height: Int)
    /// The compressed frames for the [interlaced] stage wait here until [upscaleAhead] before their time (in arrival
    /// order): decoded frames are big (~3 MB at 1080, ~12 MB upscaled to 4K) and the layer kept every one it got (up to
    /// 20 s ahead), which ran tvOS out of memory on 1080i channels. This way only a few are decoded ahead.
    /// [heldLast]: the last time waiting.
    private var held: [(sample: CMSampleBuffer, bottomFirst: Bool, progressive: Bool)] = []
    private var heldLast: CMTime = .invalid
    private var heldTimer: DispatchSourceTimer?
    private static let upscaleAhead = 0.3
    /// A última imagem passou pelo [interlaced] (ver [compressedVideo]).
    private var processing = false

    /// Outros ajustes da imagem: valem já nas imagens que passam pela GPU; o vídeo que ia direto para a camada (ou o
    /// contrário, ao voltar tudo ao 0) troca de caminho na imagem-chave seguinte.
    func setPicture(_ picture: PictureAdjust) {
        queue.async {
            self.picture = picture
            self.interlaced?.picture = picture
            self.pipeline.adjustVideo = !picture.neutral || self.cropper != nil
        }
    }

    /// Cortar as barras pretas (nil = desligado; só na fila, ver BlackBarDetector).
    private let cropper: BlackBarDetector?

    /// O AFD de uma imagem ([pts]: 90 kHz).
    private func afd(_ code: Int, pts: Int64) {
        guard let cropper, !closed, cropper.afd(code, ms: pts / 90) else { return }
        onEvent?(.crop(CMTime(value: pts, timescale: 90_000), cropper.active))
    }

    /// Uma imagem já descodificada que vai para a camada: as barras medem-se nela (uma por segundo de vídeo).
    private func measureBars(_ b: CMSampleBuffer, pts: CMTime) {
        guard let cropper, pts.isValid, let image = CMSampleBufferGetImageBuffer(b) else { return }
        let ms = Int64(pts.seconds * 1000)
        if cropper.measure(image, ms: ms) { onEvent?(.crop(pts, cropper.active)) }
    }

    /// O vídeo comprimido, direto para a camada. Se até aqui passava pela GPU (os ajustes voltaram ao 0), primeiro
    /// saem as imagens que lá estavam à espera.
    private func compressedVideo(_ b: CMSampleBuffer) {
        if rescued { return rescuedVideo(b) }
        if videoOff { return park(.compressed(b)) }
        if processing {
            probeLock.withLock {
                $0.deinterlacing = false
                $0.upscaling = false
            }
            // As que esperavam pelo aumento saem primeiro (pela ordem).
            releaseHeld(all: true)
            processing = false
            for f in interlaced?.finish() ?? [] { video(f) }
        }
        video(b)
    }

    private func interlacedVideo(_ b: CMSampleBuffer, bottomFirst: Bool, progressive: Bool) {
        guard !closed else { return }
        if rescued { return rescuedVideo(b) }
        if videoOff { return park(.interlaced(b, bottomFirst: bottomFirst, progressive: progressive)) }
        // Wait for their time (see [held]), with or without upscaling: a decoded 1080 frame is ~3 MB, and at 50 frames/s
        // 20 s ahead is ~3 GB, enough for tvOS to kill the app. The first frame (clock still stopped) doesn't wait.
        if !interlacedFailed {
            processing = true
            held.append((sample: b, bottomFirst: bottomFirst, progressive: progressive))
            let pts = CMSampleBufferGetPresentationTimeStamp(b)
            if pts.isValid, !heldLast.isValid || pts > heldLast { heldLast = pts }
            startHeldTimer()
            releaseHeld(all: false)
            return
        }
        decodeOnGPU(b, bottomFirst: bottomFirst, progressive: progressive)
    }

    private func startHeldTimer() {
        guard heldTimer == nil else { return }
        let t = DispatchSource.makeTimerSource(queue: queue)
        t.schedule(deadline: .now() + 0.02, repeating: 0.02)
        t.setEventHandler { [weak self] in self?.releaseHeld(all: false) }
        t.resume()
        heldTimer = t
    }

    /// As imagens à espera cuja hora está a menos de [upscaleAhead] (ou todas, com [all]) vão para o [interlaced].
    private func releaseHeld(all: Bool) {
        guard !closed else {
            held = []
            heldCoded = []
            heldTimer?.cancel()
            heldTimer = nil
            return
        }
        guard !releasing else { return }
        releasing = true
        defer { releasing = false }
        // À espera do som (ver [waitingStart]) conta como parado na primeira imagem.
        let now = waitingStart ?? synchronizer.currentTime()
        let counting = running || waitingStart != nil
        while let first = held.first {
            let pts = CMSampleBufferGetPresentationTimeStamp(first.sample)
            if !all, counting, now.isValid, pts.isValid, (pts - now).seconds > Self.upscaleAhead { break }
            held.removeFirst()
            decodeOnGPU(first.sample, bottomFirst: first.bottomFirst, progressive: first.progressive)
        }
        while let first = heldCoded.first {
            let pts = CMTime(value: first.pts, timescale: 90_000)
            if !all, counting, now.isValid, (pts - now).seconds > Self.softwareAhead { break }
            heldCoded.removeFirst()
            decodeInSoftware(first)
        }
        if held.isEmpty, heldCoded.isEmpty { heldLast = .invalid }
    }

    private func decodeOnGPU(_ b: CMSampleBuffer, bottomFirst: Bool, progressive: Bool) {
        guard !closed else { return }
        if interlaced == nil, !interlacedFailed {
            interlaced = InterlacedVideo(fieldRate: deinterlace != "yadif")
            interlaced?.picture = picture
            interlaced?.upscale = upscaler
            interlaced?.screen = screen
            interlacedFailed = interlaced == nil
            DebugLog.add(interlaced == nil ? "GoatCore: no GPU video stage (interlaced video or picture adjustments)"
                : "GoatCore: video through the GPU (deinterlace \(deinterlace), picture \(picture.neutral ? "as is" : "adjusted"))")
        }
        guard let deinterlacer = interlaced else { return video(b) }
        processing = true
        guard let frames = deinterlacer.decode(b, bottomFirst: bottomFirst, progressive: progressive) else {
            // O VideoToolbox não o descodifica à parte: vai como vinha (a camada recomeça na imagem-chave seguinte).
            interlaced = nil
            interlacedFailed = true
            probeLock.withLock {
                $0.deinterlacing = false
                $0.upscaling = false
            }
            return video(b)
        }
        let deinterlacing = !progressive && deinterlace != "off"
        let upscaling = deinterlacer.isUpscaling
        probeLock.withLock {
            $0.deinterlacing = deinterlacing
            $0.upscaling = upscaling
        }
        for f in frames { video(f) }
    }

    private func codedVideo(_ v: CodedVideo) {
        guard !closed, !softwareFailed else { return }
        if videoOff { return park(.coded(v)) }
        heldCoded.append(v)
        let pts = CMTime(value: v.pts, timescale: 90_000)
        if !heldLast.isValid || pts > heldLast { heldLast = pts }
        startHeldTimer()
        releaseHeld(all: false)
    }

    private func decodeInSoftware(_ v: CodedVideo) {
        guard !closed, !softwareFailed else { return }
        if software == nil {
            software = makeSoftware()
            if software == nil {
                softwareFailed = true
                fail("unsupported video \(ffmpegVideo?.stream.codec ?? "")")
                return
            }
        }
        for b in software?.decode(v) ?? [] { video(b) }
        if software?.broken == true {
            softwareFailed = true
            fail("unsupported video \(ffmpegVideo?.stream.codec ?? "") (filter)")
        }
    }

    /// O descodificador da Apple recusou este vídeo: passou a ser descodificado pelo FFmpeg (ver [rescueVideo]).
    private var rescued = false
    private var rescueFormat: CMFormatDescription?
    private var videoFailedMs: Int64 = -10_000
    /// As imagens comprimidas que foram para a camada e ainda não se viram, desde a imagem-chave da que está no ecrã.
    private var recentCompressed: [CMSampleBuffer] = []
    private static let maxRescueLines = 1_088

    /// A camada falhou com [b]. Da segunda vez em poucos segundos, o vídeo passa para o FFmpeg, sem voltar a ligar. Só até
    /// 1080 linhas: o 4K em software não acompanhava. false = trata-se como uma interrupção.
    private func rescueVideo(_ b: CMSampleBuffer) -> Bool {
        guard !rescued, CMSampleBufferGetImageBuffer(b) == nil, let format = CMSampleBufferGetFormatDescription(b),
              CMVideoFormatDescriptionGetDimensions(format).height <= Self.maxRescueLines else { return false }
        // Uma interrupção do sistema (Picture in Picture, segundo plano) também dá a camada como falhada: não é do formato.
        guard (display.error as NSError?)?.code != AVError.Code.operationInterrupted.rawValue else { return false }
        let now = ProbeCounters.nowMs()
        let again = now - videoFailedMs < 6_000
        videoFailedMs = now
        guard again else { return false }
        DebugLog.add("GoatCore: the system decoder rejects this video (\(Self.describe(display.error))), decoding it in the app")
        rescued = true
        display.flush()
        waitSync = false
        recentVideo.removeAll()
        let waiting = recentCompressed + [b]
        recentCompressed = []
        for w in waiting { rescuedVideo(w) }
        return true
    }

    private func rescuedVideo(_ b: CMSampleBuffer) {
        guard let format = CMSampleBufferGetFormatDescription(b), let block = CMSampleBufferGetDataBuffer(b) else { return }
        if rescueFormat.map({ !CFEqual($0, format) }) ?? true {
            rescueFormat = format
            software = nil
            makeSoftware = { [deinterlace = self.deinterlace] in SoftwareVideo(deinterlace: deinterlace, format: format) }
        }
        var data = Data(count: CMBlockBufferGetDataLength(block))
        let copied = data.withUnsafeMutableBytes { raw in
            raw.baseAddress.map { CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: raw.count, destination: $0) } ?? -1
        }
        func ticks(_ t: CMTime) -> Int64 { CMTimeConvertScale(t, timescale: 90_000, method: .roundTowardZero).value }
        let pts = CMSampleBufferGetPresentationTimeStamp(b), dts = CMSampleBufferGetDecodeTimeStamp(b)
        guard copied == noErr, pts.isValid else { return }
        codedVideo(CodedVideo(data: data, pts: ticks(pts), dts: ticks(dts.isValid ? dts : pts), keyframe: Self.isSync(b)))
    }

    private func rememberCompressed(_ b: CMSampleBuffer) {
        let now = synchronizer.currentTime()
        if Self.isSync(b), now.isValid, let key = recentCompressed.lastIndex(where: {
            Self.isSync($0) && CMSampleBufferGetPresentationTimeStamp($0) <= now
        }), key > 0 { recentCompressed.removeFirst(key) }
        recentCompressed.append(b)
        if recentCompressed.count > Self.maxRecent { recentCompressed.removeFirst() }
    }

    /// O ecrã foi interrompido (a passagem do Picture in Picture para a app, ou ao contrário): esvazia-se e retoma na
    /// imagem-chave seguinte, sem voltar a ligar. Muitas vezes seguidas, é avaria a sério.
    private var waitSync = false
    private var recoveries = 0

    private func video(_ b: CMSampleBuffer) {
        guard !closed else { return }
        let compressed = CMSampleBufferGetImageBuffer(b) == nil
        if compressed, rescued { return rescuedVideo(b) }
        if display.status == .failed || display.requiresFlushToResumeDecoding {
            if display.status == .failed, rescueVideo(b) { return }
            recoveries += 1
            guard recoveries <= 20 else {
                fail("video renderer: \(display.error?.localizedDescription ?? "?")")
                return
            }
            DebugLog.add("GoatCore: video renderer interrupted, resuming at the next keyframe")
            display.flush()
            waitSync = true
            recentVideo.removeAll()
        }
        if waitSync {
            guard Self.isSync(b) else { return }
            waitSync = false
        }
        if !reportedSize, let f = CMSampleBufferGetFormatDescription(b) {
            reportedSize = true
            // Com a proporção do píxel (1440×1080 com píxeis 4:3 é 16:9): sem ela a imagem saía apertada, com barras.
            let d = CMVideoFormatDescriptionGetPresentationDimensions(f, usePixelAspectRatio: true, useCleanAperture: false)
            onEvent?(.videoSize(width: Int(d.width.rounded()), height: Int(d.height.rounded())))
            if let cropper, cropper.frame(width: Int(d.width.rounded()), height: Int(d.height.rounded())) {
                onEvent?(.crop(CMSampleBufferGetPresentationTimeStamp(b), cropper.active))
            }
        }
        display.enqueue(b)
        handed += 1
        if compressed { rememberCompressed(b) }
        remember(b)
        let pts = CMSampleBufferGetPresentationTimeStamp(b)
        if cropper != nil { measureBars(b, pts: pts) }
        if pts.isValid, !lastVideo.isValid || pts > lastVideo { lastVideo = pts }
        if startTime == nil, pts.isValid { begin(at: pts) }
    }

    // MARK: Guardar imagem

    /// As últimas imagens que foram para a camada, pela ordem em que foram (ver [snapshot]). A camada não dá a imagem
    /// que mostra, por isso guarda-se aqui com que a refazer: das comprimidas, tudo desde a imagem-chave da que está no
    /// ecrã (uns MB); das já descodificadas (desentrelaçadas, ajustadas ou MPEG-2), a que está no ecrã e as que ainda
    /// vão dar, que a camada guarda de qualquer maneira. Menos na Apple TV, que não tem onde guardar imagens.
    private var recentVideo: [CMSampleBuffer] = []
    private var recentDecoded = false
    private static let maxRecent = 1_500
    /// Num HLS a camada recebe logo meio minuto adiantado (a 60 imagens por segundo, mais do que as de cima): com menos, a
    /// imagem-chave da que está no ecrã já tinha saído, e não havia imagem para guardar.
    private static let maxSeen = 5_000

    private func remember(_ b: CMSampleBuffer) {
        #if !os(tvOS)
        let decoded = CMSampleBufferGetImageBuffer(b) != nil
        if decoded != recentDecoded {
            recentDecoded = decoded
            recentVideo.removeAll()
        }
        let now = synchronizer.currentTime()
        func shown(_ f: CMSampleBuffer) -> Bool {
            let t = CMSampleBufferGetPresentationTimeStamp(f)
            return t.isValid && now.isValid && t <= now
        }
        if decoded {
            if let at = recentVideo.lastIndex(where: shown), at > 0 { recentVideo.removeFirst(at) }
        } else if Self.isSync(b) {
            if let key = recentVideo.lastIndex(where: { Self.isSync($0) && shown($0) }), key > 0 { recentVideo.removeFirst(key) }
        }
        recentVideo.append(b)
        if recentVideo.count > Self.maxSeen { recentVideo.removeFirst(recentVideo.count - Self.maxSeen) }
        #endif
    }

    /// A imagem que está no ecrã (ver VideoSnapshot), refeita fora desta fila; nil sem vídeo.
    func snapshot(_ completion: @escaping @Sendable (CGImage?) -> Void) {
        queue.async {
            let frames = self.recentVideo
            let now = self.synchronizer.currentTime()
            DispatchQueue.global(qos: .userInitiated).async { completion(VideoSnapshot.image(frames, at: now)) }
        }
    }

    fileprivate static func isSync(_ b: CMSampleBuffer) -> Bool {
        guard let a = CMSampleBufferGetSampleAttachmentsArray(b, createIfNecessary: false) as? [[CFString: Any]], let first = a.first else { return true }
        return (first[kCMSampleAttachmentKey_NotSync] as? Bool) != true
    }

    /// Quando chegou o primeiro som desta abertura, e quando o leitor de som falhou pela última vez.
    private var firstAudioMs: Int64 = -1
    private var audioFailedMs: Int64 = -10_000
    /// O som descodificado pela app, depois de o leitor da Apple não o tocar (ver [recoverAudio]).
    private var softwareAudio: SoftwareAudio?
    /// Os blocos comprimidos que ainda não se ouviram: se o leitor falhar, voltam a dar-se ao novo.
    private var recentAudio: [CMSampleBuffer] = []

    /// O erro com o domínio e o código (o texto da Apple não diz nada), e o que está por baixo dele.
    private static func describe(_ error: Error?) -> String {
        guard let e = error as NSError? else { return "no error" }
        let under = (e.userInfo[NSUnderlyingErrorKey] as? NSError).map { " (\($0.domain) \($0.code))" } ?? ""
        return "\(e.domain) \(e.code)\(under)"
    }

    /// O formato de um bloco de som: "aac  48000 Hz 2 ch".
    private static func describe(_ b: CMSampleBuffer) -> String {
        guard let f = CMSampleBufferGetFormatDescription(b),
              let asbd = CMAudioFormatDescriptionGetStreamBasicDescription(f)?.pointee else { return "unknown audio" }
        let id = asbd.mFormatID
        let code = String([24, 16, 8, 0].map { Character(UnicodeScalar(UInt8((id >> UInt32($0)) & 0xff))) })
        return "\(code) \(Int(asbd.mSampleRate)) Hz \(asbd.mChannelsPerFrame) ch"
    }

    private func audioSample(_ b: CMSampleBuffer) {
        guard !closed, !cancelled else { return }
        if firstAudioMs < 0 { firstAudioMs = ProbeCounters.nowMs() }
        if audio.status == .failed, !recoverAudio(b) { return }
        if softwareAudio == nil {
            let now = synchronizer.currentTime()
            if startTime != nil, let next = recentAudio.firstIndex(where: { CMSampleBufferGetPresentationTimeStamp($0) >= now }) {
                recentAudio.removeFirst(next)
            }
            recentAudio.append(b)
            if recentAudio.count > Self.maxRecent { recentAudio.removeFirst() }
        }
        playAudio(b)
    }

    /// O leitor de som falhou. Uma vez, é uma interrupção (a passagem do PiP, uma chamada): esvazia-se e continua. Outra
    /// logo a seguir, é este som que ele não toca: um leitor novo, e o som passa a ser descodificado pela app, sem voltar
    /// a ligar nem mexer na imagem. false = desistiu.
    private func recoverAudio(_ b: CMSampleBuffer) -> Bool {
        let now = ProbeCounters.nowMs()
        let again = now - audioFailedMs < 1_000
        audioFailedMs = now
        recoveries += 1
        if !again { DebugLog.add("GoatCore: audio renderer failed: \(Self.describe(audio.error)); \(Self.describe(b))") }
        guard recoveries <= 20 else {
            // Logo a abrir, voltar a ligar dava o mesmo: passa ao motor seguinte (ver PlayerEngine.goatCoreEvent).
            let start = now - firstAudioMs < 10_000
            fail("\(start ? "unsupported " : "")audio renderer: \(audio.error?.localizedDescription ?? "?")")
            return false
        }
        if softwareAudio != nil {
            replaceAudioRenderer()
            leveling?.reset()
        } else if again {
            DebugLog.add("GoatCore: decoding the audio in the app")
            softwareAudio = SoftwareAudio()
            replaceAudioRenderer()
            leveling?.reset()
            let waiting = recentAudio
            recentAudio = []
            for old in waiting { playAudio(old) }
        } else {
            audio.flush()
            leveling?.reset()
        }
        return !cancelled
    }

    /// Um leitor de som novo no mesmo relógio: um que falhou pode não voltar a tocar, mesmo esvaziado.
    private func replaceAudioRenderer() {
        let fresh = AVSampleBufferAudioRenderer()
        fresh.isMuted = audio.isMuted
        synchronizer.removeRenderer(audio, at: synchronizer.currentTime(), completionHandler: nil)
        synchronizer.addRenderer(fresh)
        audio = fresh
        onEvent?(.audioRenderer(fresh))
    }

    private func playAudio(_ b: CMSampleBuffer) {
        guard let softwareAudio else {
            enqueueAudio(b)
            return
        }
        guard let decoded = softwareAudio.decode(b) else {
            fail("unsupported audio \(Self.describe(b))")
            return
        }
        for pcm in decoded { enqueueAudio(pcm) }
    }

    private func enqueueAudio(_ b: CMSampleBuffer) {
        var b = b
        if let leveling {
            // Nivelado (já em PCM); nil enquanto o descodificador ainda não deu som.
            guard let levelled = leveling.process(b) else { return }
            b = levelled
        }
        b = delayed(b)
        if adaptive != nil, let fd = CMSampleBufferGetFormatDescription(b),
           let asbd = CMAudioFormatDescriptionGetStreamBasicDescription(fd)?.pointee {
            bitstreamAudio = asbd.mFormatID == kAudioFormatAC3 || asbd.mFormatID == kAudioFormatEnhancedAC3
        }
        audio.enqueue(b)
        zapMark("audio")
        let pts = CMSampleBufferGetPresentationTimeStamp(b)
        if pts.isValid, !lastAudio.isValid || pts > lastAudio { lastAudio = pts }
        // Um canal só de som (rádio), ou aberto sem imagem: o relógio começa no primeiro som.
        if startTime == nil, !hasVideo || videoOff, pts.isValid { begin(at: pts) }
    }

    /// O som com o atraso pedido nas definições: o mesmo bloco com o tempo dele mais [audioDelay] (o relógio é o
    /// mesmo para a imagem e o som, por isso o som ouve-se esse tanto depois, ou antes, da imagem dele).
    private func delayed(_ b: CMSampleBuffer) -> CMSampleBuffer {
        guard audioDelay != .zero else { return b }
        var timing = CMSampleTimingInfo()
        guard CMSampleBufferGetSampleTimingInfo(b, at: 0, timingInfoOut: &timing) == noErr else { return b }
        timing.presentationTimeStamp = timing.presentationTimeStamp + audioDelay
        if timing.decodeTimeStamp.isValid { timing.decodeTimeStamp = timing.decodeTimeStamp + audioDelay }
        var out: CMSampleBuffer?
        guard CMSampleBufferCreateCopyWithNewTiming(allocator: kCFAllocatorDefault, sampleBuffer: b, sampleTimingEntryCount: 1,
                                                    sampleTimingArray: &timing, sampleBufferOut: &out) == noErr, let out else { return b }
        return out
    }

    /// O relógio começa no primeiro tempo que se pode mostrar: o vídeo na primeira imagem-chave (o pipeline só as
    /// manda depois de ter os parâmetros), o som anterior a ele o leitor salta.
    private func begin(at time: CMTime) {
        if lanesOpening > 0 {
            if waitingStart == nil { waitingStart = time }
            return
        }
        startTime = time
        running = true
        synchronizer.setRate(userPaused ? 0 : rate, time: time)
        zapMark(hasVideo ? "picture" : "sound", "first sample to the renderer, clock started")
        probeLock.withLock { if $0.firstPictureMs < 0, $0.openedAt > 0 { $0.firstPictureMs = ProbeCounters.nowMs() - $0.openedAt } }
        onEvent?(.started(time))
    }

    /// Se a rede não acompanha, o relógio para à espera (em vez de mostrar imagens paradas com o som aos saltos) e
    /// volta quando há meio segundo à frente.
    private func startWatch() {
        let t = DispatchSource.makeTimerSource(queue: queue)
        t.schedule(deadline: .now() + 0.25, repeating: 0.25)
        t.setEventHandler { [weak self] in self?.checkBuffer() }
        t.resume()
        watch = t
    }

    /// As imagens que já se deram à camada.
    private var handed = 0
    /// ("-LogShown YES": o que o sistema diz que mostrou delas, de dois em dois segundos, para o registo. No Rosetta não mostra nenhuma, e não se queixa.)
    private let logsShown = UserDefaults.standard.bool(forKey: "LogShown")
    private var loggedShown: Int64 = 0

    private func logShown() {
        guard logsShown, ProbeCounters.nowMs() - loggedShown > 2_000, #available(iOS 17.4, tvOS 17.4, macOS 14.4, *) else { return }
        loggedShown = ProbeCounters.nowMs()
        let handed = self.handed, rate = synchronizer.rate
        display.sampleBufferRenderer.loadVideoPerformanceMetrics { m in
            let says = m.map { "\($0.totalNumberOfFrames) pictures, \($0.numberOfDroppedFrames) dropped, \($0.numberOfCorruptedFrames) corrupted, late by \($0.totalAccumulatedFrameDelay) s" }
            DebugLog.add("GoatCore: handed \(handed) pictures at rate \(rate); the system counts \(says ?? "nothing")")
        }
    }

    #if DEBUG
    /// (Com o LogShown, nas versões de testes: quatro vezes por segundo, quantas imagens mostrou desde a última vez e o que tinha à espera. Parada com a fila
    /// cheia, é a camada ou o sistema; com ela vazia, é a ligação ou o que tira as imagens do stream.)
    private var countedShown = 0
    private var countedHanded = 0

    private func logQueue(_ lead: Double) {
        guard logsShown, #available(iOS 17.4, tvOS 17.4, macOS 14.4, *) else { return }
        let given = handed - countedHanded, rate = synchronizer.rate, ready = display.isReadyForMoreMediaData, status = display.status.rawValue
        countedHanded = handed
        display.sampleBufferRenderer.loadVideoPerformanceMetrics { [weak self] m in
            self?.queue.async {
                guard let self else { return }
                let shown = m.map { $0.totalNumberOfFrames - $0.numberOfDroppedFrames } ?? -1
                DebugLog.add("Shown: \(shown < 0 ? "?" : "\(shown - self.countedShown)") pictures, \(m?.numberOfDroppedFrames ?? 0) dropped so far; got \(given), "
                             + "\(String(format: "%.2f", lead)) s waiting, rate \(rate), \(ready ? "wants more" : "full"), status \(status)")
                self.countedShown = max(0, shown)
            }
        }
    }
    #endif

    private func checkBuffer() {
        checkNetwork()
        guard running, !cancelled else { return }
        logShown()
        let now = synchronizer.currentTime()
        // O vídeo à espera do aumento (ver [held]) conta como já estando no leitor.
        // Sem imagem, conta o som (o vídeo à espera em [parked] não está no leitor).
        let ahead = hasVideo && !videoOff ? (heldLast.isValid && (!lastVideo.isValid || heldLast > lastVideo) ? heldLast : lastVideo) : lastAudio
        guard ahead.isValid, now.isValid else { return }
        let lead = (ahead - now).seconds
        #if DEBUG
        logQueue(lead)
        #endif
        let concealed = pipeline.concealedFrames
        // Até onde chegou o que se vê e o que se ouve: o relógio, ou o último que chegou se esse ficou para trás.
        func reached(_ last: CMTime) -> Int64 {
            guard last.isValid else { return -1 }
            let t = (now > last ? last : now).seconds
            return t.isFinite ? Int64(t * 1000) : -1
        }
        let shown = hasVideo ? reached(ahead) : -1
        let played = reached(lastAudio)
        let samples = pipeline.samples + ffmpegSamples
        let concealing = pipeline.concealing
        let waiting = stalled
        // Sem vídeo de propósito (só o som, em segundo plano): para o FreezeWatch é como uma rádio.
        let video = hasVideo && !videoOff
        let sound = hasAudio
        let arrived = httpSource.map { bytesBefore + $0.bytes }
        probeLock.withLock {
            if let arrived { $0.bytes = arrived }
            if lead.isFinite { $0.bufferMs = Int64(max(0, lead) * 1000) }
            $0.concealed = concealed
            $0.videoShownMs = shown
            $0.audioPlayedMs = played
            $0.samples = samples
            $0.concealing = concealing
            $0.waiting = waiting
            $0.hasVideo = video
            $0.hasAudio = sound
        }
        // Muito à frente: para de ler (a ligação fica à espera, como as filas do Android); retoma a meio.
        if !suspended, lead > Self.maxAheadSeconds {
            suspended = true
            task?.suspend()
        } else if suspended, lead < Self.resumeAheadSeconds {
            suspended = false
            lastArrival = .now()
            task?.resume()
        }
        if inputEnded {
            if lead <= 0.1 { finish() }
            return
        }
        guard !userPaused else { return }
        if !stalled, lead < 0.05 {
            stalled = true
            synchronizer.rate = 0
            drain = 1
            if adaptiveAtLive, !wasPaused { adaptive?.onStall(ProbeCounters.nowMs()) }
        } else if stalled, lead > (adaptive?.targetSeconds ?? 0.5) {
            // Volta a dar com o que o buffer pede à frente (o automático junta mais num fornecedor que falha).
            stalled = false
            synchronizer.setRate(rate, time: now)
        } else if !stalled, let adaptive {
            adapt(adaptive, lead: lead)
        }
    }

    /// O buffer automático a dar: aprende com o que está à frente e, depois de descer de nível, gasta o que está a mais
    /// a tocar um pouco mais depressa (o leitor da Apple mantém o tom do som). Só no direto, à velocidade normal.
    private func adapt(_ adaptive: AdaptiveBuffer, lead: Double) {
        var want: Float = 1
        if adaptiveAtLive, !wasPaused, rate == 1 {
            adaptive.onPlaying(ProbeCounters.nowMs(), leadSeconds: lead, dips: adaptiveDips)
            want = adaptive.rate(leadSeconds: lead, canDrain: !bitstreamAudio)
        }
        guard want != drain else { return }
        drain = want
        synchronizer.setRate(rate * want, time: synchronizer.currentTime())
    }
}
