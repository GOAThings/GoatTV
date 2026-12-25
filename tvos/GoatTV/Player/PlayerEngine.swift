import AVFoundation
import AVKit
import CoreMedia
import Foundation
import GoatCore
import Observation
#if canImport(UIKit)
import UIKit
#endif

/// O leitor de vídeo. O motor é um só, o GoatCore (ver GoatCorePlayback): toca tudo o que a app abre, sem nenhum outro
/// de reserva (como no Android). Tenta as formas de abrir o canal por ordem (ts ⇄ m3u8) e, se a stream cair, volta a
/// ligar ao fim de uns segundos. Com "Igualar a frame rate", a TV muda para a cadência e o HDR do canal (Definições do
/// Apple TV → Vídeo e áudio → Igualar conteúdo).
/// Em direto, com "Pausar o direto", o canal é gravado num anel em disco e o GoatCore lê-o de lá (ver Timeshift).
@MainActor
@Observable
final class PlayerEngine: NSObject {
    /// Uma legenda a fingir, enquanto se escolhe o aspeto delas (ver RoomMenu).
    @ObservationIgnored var subtitleSample: String? {
        didSet { goatCorePlayback?.view.sample = subtitleSample }
    }
    /// As legendas dentro da imagem, e não nas barras pretas: com ela afastada para o lado, as barras não se veem.
    @ObservationIgnored var subtitlesInside = false {
        didSet { goatCorePlayback?.view.subtitlesInside = subtitlesInside }
    }

    enum State: Equatable {
        case idle
        case opening
        case playing
        /// Nenhuma forma de abrir funcionou; volta a tentar sozinho.
        case failed
    }


    private(set) var state: State = .idle
    private(set) var paused = false
    /// O vídeo já tem imagem.
    private(set) var hasPicture = false
    /// O formato da forma que está a dar ("ts" ou "m3u8").
    private(set) var format: String?
    /// O stream é só de som (uma rádio, ver RadioRules), pelas faixas do GoatCore; nil enquanto não se sabe.
    private(set) var streamAudioOnly: Bool?
    /// Já esteve a dar neste canal (então uma falha é a stream que caiu: volta a ligar sempre).
    private(set) var wasPlaying = false
    /// Tentativas falhadas de abrir o canal (no máximo [maxStartRetries], como no Android).
    private(set) var retries = 0
    static let maxStartRetries = 3
    /// Caiu depois de estar a dar: a tentativa de voltar a ligar (1, 2…; 0 = não caiu). Volta a 0 quando dá ou se muda
    /// de canal (a cápsula no canto mostra-a, como no Android).
    private(set) var reconnects = 0
    /// As ligações que caíram e voltaram a abrir desde que se abriu o canal (não volta a 0 quando dá, como
    /// [reconnects]): "Informação do stream". Os failovers do mesmo canal continuam a conta.
    @ObservationIgnored private(set) var sessionReconnects = 0
    /// Quando é a próxima tentativa de voltar a ligar (nil = a tentar agora) e quanto se espera por ela.
    private(set) var nextTryAt: Date?
    /// Ao falhar a abrir: se ainda vai tentar outra vez sozinho (o cartão de erro conta os segundos só então).
    private(set) var willRetry = false
    private(set) var retryDelay: TimeInterval = 0
    /// O código HTTP da última falha, quando se sabe.
    private(set) var lastHTTPStatus: Int?
    /// O GoatCore não decifrou o canal (DRM sem a chave, Widevine…): a mensagem dele, para o cartão do erro.
    private(set) var drmFailure: String?
    /// A última tentativa respondeu, mas o GoatCore não tocou o que veio: a mensagem dele, para o cartão do erro.
    private(set) var formatFailure: String?
    /// Sabe-se que formato é, e nem o FFmpeg tem descodificador para ele: tentar outra vez dava o mesmo.
    var formatUnsupported: Bool {
        guard let formatFailure else { return false }
        return formatFailure.hasPrefix("unsupported video ") && !formatFailure.hasSuffix("(filter)")
    }

    /// Não abriu (ou caiu): quem usa o leitor explica o erro.
    @ObservationIgnored var onFailed: (() -> Void)?
    /// Caiu a meio: devolve true se quem usa o leitor trata disso (ex.: o catch-up pede de novo daquele ponto).
    @ObservationIgnored var onDropped: (() -> Bool)?
    /// O direto abriu noutro formato que não o primeiro ("ts" ou "m3u8"): passa a ser o preferido (como no Android,
    /// só quando foi preciso o outro formato; o catch-up não conta).
    @ObservationIgnored var onFormatWorked: ((String) -> Void)?
    /// Começou a dar (ou voltou a dar depois de cair).
    @ObservationIgnored var onPlaying: (() -> Void)?
    /// Confirmou-se que o direto da lista principal recuperou depois de voltar a ligar (ver [recovery]).
    @ObservationIgnored var onRecovered: (() -> Void)?
    /// Voltou a ligar e ainda não se confirmou que a imagem e o som andam juntos.
    var recoveryPending: Bool { recovery.pending }
    /// O direto da lista principal não abriu depois das tentativas de sempre (os formatos, e os pedidos de cada um):
    /// devolve true se quem usa o leitor vai procurar o canal na lista de reserva (e chama depois [playBackup] ou
    /// [backupUnavailable]); false mostra o erro como sempre. Recebe o código HTTP da recusa, quando se sabe.
    @ObservationIgnored var onStartFailed: ((Int?) -> Bool)?
    /// O canal tem failovers onde os procurar: só então se tenta a principal outra vez antes deles ([NextStep.retryMain]).
    @ObservationIgnored var hasFailovers: (() -> Bool)?
    /// Um direto novo da lista principal: devolve true se ela esteve em baixo há pouco e quem usa o leitor vai logo à
    /// reserva, sem a tentar (e chama depois [playBackup] ou, sem o canal na reserva, [openMain]).
    @ObservationIgnored var skipMain: (() -> Bool)?
    /// A fiabilidade da fonte que está a dar (ver SourceHistory): abriu ([ok]) ou não abriu, caiu depois de dar, ou
    /// deu durante [seconds] s. A chave é a que o [play] e o [playBackup] receberam.
    @ObservationIgnored var onSourceOpened: ((_ key: String, _ ok: Bool) -> Void)?
    @ObservationIgnored var onSourceDrop: ((_ key: String) -> Void)?
    @ObservationIgnored var onSourceWatched: ((_ key: String, _ seconds: Int64) -> Void)?
    /// A fonte aberta (a que o [play] ou o [playBackup] receberam), e a que está a dar com desde quando (ver [flushWatched]).
    @ObservationIgnored private var openedSource: String?
    @ObservationIgnored private var watchSource: String?
    /// A fonte da lista principal enquanto se dá um failover (a que volta quando ele também falha).
    @ObservationIgnored private var mainSource: String?
    @ObservationIgnored private var watchStartedAt: Date?
    /// As fontes que já contaram como abertura falhada nesta volta (uma só vez cada, não a cada formato).
    @ObservationIgnored private var failedCounted = Set<String>()
    /// A fonte principal deste canal já teve a segunda tentativa ([NextStep.retryMain]).
    @ObservationIgnored private var mainRetried = false

    /// O canal da reserva começou a dar (o aviso "<lista> não responde. A dar da <reserva>.").
    @ObservationIgnored var onBackupPlaying: (() -> Void)?
    /// Um failover também não abriu: devolve true se quem usa o leitor passa ao seguinte (e chama [playBackup] outra
    /// vez); false volta à lista principal e mostra o erro.
    @ObservationIgnored var onBackupFailed: (() -> Bool)?

    // MARK: Lista de reserva

    /// A dar o canal da lista de reserva no lugar do da principal (o pedido da principal fica guardado para voltar).
    private(set) var onBackup = false
    /// A reserva também não abriu este canal: o cartão de erro diz as duas listas.
    private(set) var backupFailed = false
    @ObservationIgnored private var mainRequest: (candidates: [StreamCandidate], userAgent: String, referrer: String?, linkResolver: (() async -> [StreamCandidate]?)?)?
    /// Já se perguntou pela reserva nesta volta de tentativas (cada volta, desde a principal, pode passar a ela uma vez).
    @ObservationIgnored private var backupAsked = false

    struct Track: Identifiable, Equatable {
        let id: Int32
        let name: String
    }

    // MARK: Definições (vêm da conta)

    /// Segundos até voltar a ligar quando a stream falha (0 = não tentar).
    @ObservationIgnored var reconnectSeconds = 5
    /// Buffer de rede em ms.
    @ObservationIgnored var cachingMs = 1500
    /// O buffer automático (Prefs.Buffer.auto), no direto (ver AdaptiveBuffer).
    @ObservationIgnored var adaptiveBuffer = false
    /// Dolby/DTS seguem tal como vêm para o recetor ou a TV.
    @ObservationIgnored var passthrough = true
    /// Desentrelaçar: "yadif2x" (50/60 imagens por segundo, mais suave), "yadif" ou "off".
    @ObservationIgnored var deinterlace = "yadif2x"
    /// O atraso do som (Prefs.audioDelayMs).
    @ObservationIgnored var audioDelayMs = 0
    /// Vozes mais claras (Prefs.audioVoices), no GoatCore (ver AudioLeveling).
    @ObservationIgnored var audioVoices = false
    /// O aspeto das legendas do GoatCore (Prefs.subtitleSize, subtitleStyle e subtitlePosition).
    @ObservationIgnored var subtitleLook = (size: Prefs.SubtitleSize.normal, style: Prefs.SubtitleStyle.whiteBox, position: Prefs.SubtitlePosition.normal) {
        didSet { goatCorePlayback?.view.setSubtitleLook(size: subtitleLook.size, style: subtitleLook.style, position: subtitleLook.position) }
    }
    /// Nivelar o volume (Prefs.audioLevel), no GoatCore (ver AudioLeveling).
    @ObservationIgnored var audioLevel = "off"
    /// Os ajustes da imagem (Definições → Imagem), no GoatCore e só na imagem principal (os canais extra vão como vêm).
    @ObservationIgnored var picture = PictureAdjust() {
        didSet { if picture != oldValue, controlsDisplay { goatCorePlayback?.picture = picture } }
    }
    /// Aumentar a imagem (Prefs.upscale), no GoatCore e só na imagem principal; vale no canal seguinte.
    @ObservationIgnored var upscale = "off"
    /// Cortar as barras pretas (Prefs.autoCrop; só o GoatCore, só na imagem principal). Vale no canal seguinte.
    @ObservationIgnored var autoCrop = false
    /// Só o som ("Ouvir em segundo plano", o iPhone em segundo plano): no GoatCore a imagem pára e a ligação e o som
    /// continuam (ver GoatCorePlayback.videoOff); vale já e nos canais seguintes, até se desligar.
    @ObservationIgnored var soundOnly = false {
        didSet { if soundOnly != oldValue { goatCorePlayback?.videoOff = soundOnly } }
    }
    /// A imagem que está no ecrã, sem nada da app por cima ("Guardar imagem", só no iPhone). nil se não houver. A
    /// resposta vem noutra thread.
    func snapshot(_ completion: @escaping @Sendable (CGImage?) -> Void) {
        guard let goatCorePlayback else { return completion(nil) }
        goatCorePlayback.snapshot(completion)
    }
    /// A velocidade no catch-up e atrás do direto (1; 1,25; 1,5; 2): volta a 1 noutro canal e ao chegar ao direto.
    var speed: Float = 1 {
        didSet {
            guard speed != oldValue else { return }
            goatCorePlayback?.rate = speed
        }
    }
    /// Quando a TV muda de frame rate (e de HDR) para a do canal (`afr_mode`): desligado, só no primeiro canal ou em
    /// cada canal (ver AfrSession).
    @ObservationIgnored var afrMode = Prefs.AfrMode.off {
        didSet { if afrMode != oldValue { afrModeChanged() } }
    }
    /// A cadência a pedir quando a do canal não se mede ao fim de [afrMeasureMs] (`afr_fallback`; "none" = esperar).
    @ObservationIgnored var afrFallback = Prefs.AfrFallback.none
    @ObservationIgnored private var afr = AfrSession()
    @ObservationIgnored private var afrTask: Task<Void, Never>?
    /// Ao fim disto sem cadência medida, usa-se a de recurso (como no Android).
    static let afrMeasureMs: Int64 = 3_000

    // MARK: Mudar de canal

    /// O atraso ao mudar de canal (`zap_delay_ms`, ver ZapPacer).
    @ObservationIgnored var zapDelayMs = Prefs.ZapDelay.auto
    @ObservationIgnored private var pacer = ZapPacer()
    /// O canal do último pedido (o direto ou o catch-up dele) e se era o direto, com as formas de o abrir.
    @ObservationIgnored private var openedKey: String?
    @ObservationIgnored private var openedLive = false
    @ObservationIgnored private var openedCandidates: [StreamCandidate] = []
    /// Parado a meio de uma passagem de canais (a imagem fica, a ligação foi largada), à espera de onde se parar.
    @ObservationIgnored private var held = false
    /// Largou a ligação para uma gravação abrir a sua (ver [releaseForRecording]).
    @ObservationIgnored private var waitingForRecording = false

    // MARK: Faixas (língua preferida)

    /// A língua do áudio das Definições (ISO 639-1; vazio = automático, a da app em [appLanguage]).
    @ObservationIgnored var audioLanguage = ""
    /// A língua da app (ISO 639-1), para o áudio em "Automático".
    @ObservationIgnored var appLanguage: String?
    /// A língua das legendas (vazio = sem legendas além das que o stream marca).
    @ObservationIgnored var subtitleLanguage = ""
    /// Este leitor liga as legendas na língua preferida (o segundo canal não).
    @ObservationIgnored var subtitlesByLanguage = true
    @ObservationIgnored private var trackChoice = TrackChoice()
    /// A faixa escolhida à mão neste canal (a língua e o nome), para a voltar a pôr ao reabrir o mesmo canal (catch-up,
    /// saltos, reconexões). Nas legendas, nil com a escolha feita = desligadas.
    @ObservationIgnored private var manualAudio: (code: String?, name: String)?
    @ObservationIgnored private var manualSubtitle: (code: String?, name: String)?
    /// A memória do canal (ver ChannelMemory): o áudio e as legendas escolhidos à mão nele noutra vez, como o
    /// [TrackMemory] os guarda ("" = nada). O leitor pergunta-a ao abrir um canal ([play]) e ela ganha às línguas das
    /// Definições; se a faixa hoje não existe, valem elas. Só o leitor principal a tem.
    @ObservationIgnored var channelMemory: ((_ channelKey: String) -> (audio: String, subtitle: String))?
    /// A pessoa escolheu uma faixa à mão no canal: o que guardar na memória dele ("" limpa-a).
    @ObservationIgnored var onRememberTrack: ((_ channelKey: String, _ kind: TrackChoice.Kind, _ memo: String) -> Void)?
    @ObservationIgnored private var rememberedAudio = ""
    @ObservationIgnored private var rememberedSubtitle = ""
    /// "auto" (HDR quando o canal é HDR) ou "sdr" (a TV fica sempre em SDR).
    @ObservationIgnored var hdr = "auto"
    /// O leitor principal: a sua ligação é a única ao fornecedor (com a das gravações, ver ChannelFeed). O segundo canal
    /// tem a sua, à parte.
    @ObservationIgnored var ownsProviderConnection = true
    /// Só o leitor principal muda o modo da TV (o segundo canal não).
    @ObservationIgnored var controlsDisplay = true
    /// A qualidade do HLS a dar no leitor principal (ver HlsQualityControl): o menu "Qualidade" (só com mais de uma) e a
    /// informação do stream. nil num TS ou no segundo canal.
    private(set) var hlsQuality: HlsQualityControl.Now?
    @ObservationIgnored private var hlsQualityObserver: NSObjectProtocol?
    /// Mantém a última imagem do canal anterior até o novo começar.
    @ObservationIgnored var freezeFrame = true
    /// O tempo do leitor já é o do stream novo. Antes disso, é o do anterior.
    @ObservationIgnored private(set) var positionValid = false
    /// O direto a dar mas com a posição parada (ver [watchProgress]).
    @ObservationIgnored private var stallTask: Task<Void, Never>?
    /// As vezes que o direto deste canal ficou preso (à segunda em pouco tempo, vai-se aos failovers).
    @ObservationIgnored private let stalls = StallCounter()
    /// O canal "congelado" com a ligação a dar (ver [watchFreeze]) e as vezes que congelou (à segunda em pouco tempo,
    /// como as paragens, vai-se aos failovers).
    @ObservationIgnored private let freezeWatch = FreezeWatch()
    @ObservationIgnored private var recovery = RecoveryCheck()
    /// A procurar um failover com o canal ainda a dar (só voltou a imagem, ou só o som): sem nenhum, fica como está.
    @ObservationIgnored private var searchingWhilePlaying = false
    @ObservationIgnored private let freezes = StallCounter()
    @ObservationIgnored private var freezeTask: Task<Void, Never>?
    /// Quando a ligação do canal caiu (uptime, ms), no último minuto (ver [dropped]).
    @ObservationIgnored private var drops: [Int64] = []
    static let dropWindowMs: Int64 = 60_000
    static let dropsToFailOver = 3
    /// Como foi a última falha: "sem resposta", e se a tentativa tinha chegado a dar (para decidir outra vez quando a
    /// procura dos failovers não der nada; ver [backupUnavailable]).
    @ObservationIgnored private var lastNoAnswer = false
    @ObservationIgnored private var lastStarted = false
    /// Escolhe a faixa de áudio com mais canais (5.1) quando o canal começa.
    @ObservationIgnored var preferSurround = false
    /// "fit", "zoom" (corta) ou "fill" (estica).
    @ObservationIgnored var aspect = "fit" {
        didSet { if aspect != oldValue { applyAspect() } }
    }

    // MARK: Pausar o direto

    /// O anel do canal a dar: pausar, recuar e voltar ao direto (ver Timeshift).
    let timeshift = Timeshift()
    /// A pausa do direto vale para este leitor: o principal, com a definição ligada (o segundo canal não).
    @ObservationIgnored var timeshiftEnabled = false
    /// Quando começou o programa do guia que dá a uma hora (ms desde 1970), ou nil sem guia: só se guarda o programa
    /// que se está a ver.
    @ObservationIgnored var programmeStart: ((Int64) -> Int64?)?
    /// O que se está a abrir é o direto (não o catch-up): pode ir pelo anel.
    @ObservationIgnored private var pausable = false
    /// Onde começar dentro do vídeo pedido (ms; 0 = no início).
    @ObservationIgnored private var openStartMs: Int64 = 0
    @ObservationIgnored private var timeshiftTicker: Task<Void, Never>?
    /// À espera de que a ligação do gravador anterior feche, antes de o leitor abrir a sua.
    @ObservationIgnored private var openTask: Task<Void, Never>?

    // MARK: Vistas e motores

    /// A vista onde o vídeo aparece (a mesma durante toda a app; lá dentro, a do motor em uso).
    let view: UIView = {
        let v = UIView()
        v.backgroundColor = .black
        return v
    }()

    @ObservationIgnored private var pendingStart: Task<Void, Never>?
    /// O motor GoatCore, só criado na primeira vez que é preciso.
    @ObservationIgnored private var goatCorePlayback: GoatCorePlayback?
    private var goatCore: GoatCorePlayback {
        if let goatCorePlayback { return goatCorePlayback }
        let g = GoatCorePlayback()
        g.view.frame = view.bounds
        g.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        g.view.isHidden = true
        view.insertSubview(g.view, at: 0)
        g.onEvent = { [weak self] event in self?.goatCoreEvent(event) }
        g.onTracks = { [weak self] in self?.goatCoreTracks() }
        g.onPipEnded = { [weak self] in self?.onPipEnded?() }
        g.view.setSubtitleLook(size: subtitleLook.size, style: subtitleLook.style, position: subtitleLook.position)
        goatCorePlayback = g
        return g
    }

    /// O canal está no Picture in Picture (o iPhone deixa-o a dar fora da app).
    var inPictureInPicture: Bool { goatCorePlayback?.pipActive ?? false }
    /// O Picture in Picture fechou.
    @ObservationIgnored var onPipEnded: (() -> Void)?
    /// Fecha a janela pequena, com o canal a continuar na página.
    func leavePictureInPicture() { goatCorePlayback?.leavePip() }

    @ObservationIgnored private var muted = false
    /// O volume do canal durante a abertura "TV antiga" (entra com a imagem); 1 fora dela.
    @ObservationIgnored var openingGain: Float = 1 {
        didSet { if oldValue != openingGain { goatCorePlayback?.gain = openingGain } }
    }
    /// A abertura da app ainda está à vista: o modo da TV só muda quando ela acabar.
    @ObservationIgnored var openingMoving = false
    /// As escolhas à mão já repostas nesta abertura.
    @ObservationIgnored private var manualApplied: Set<TrackChoice.Kind> = []

    /// As formas de abrir o canal, por ordem (a primeira é o formato preferido).
    @ObservationIgnored private var attempts: [StreamCandidate] = []

    /// Qual das [attempts] se está a abrir e se se chegou lá por uma recusa (então o formato não se aprende).
    @ObservationIgnored private var fallback = FormatFallback()
    private var index: Int { fallback.index }
    @ObservationIgnored private var userAgent = iptvUserAgent
    @ObservationIgnored private var referrer: String?
    @ObservationIgnored private var watchdog: Task<Void, Never>?
    @ObservationIgnored private var retry: Task<Void, Never>?
    @ObservationIgnored private var criteriaTask: Task<Void, Never>?

    override init() {
        super.init()
        hlsQualityObserver = NotificationCenter.default.addObserver(forName: HlsQualityControl.changed, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                self.hlsQuality = self.controlsDisplay ? HlsQualityControl.shared.now : nil
            }
        }
        // O gravador da pausa do direto volta a ligar sozinho quando a ligação cai: a cápsula conta as tentativas.
        timeshift.onReconnect = { [weak self] attempt, at, wait, dropped, status in
            guard let self else { return }
            if attempt == 1 { self.sessionReconnects += 1 }
            self.reconnects = attempt
            self.retryDelay = wait
            self.nextTryAt = at
            // Só conta uma ligação que deu vídeo e caiu: uma recusa ao voltar a ligar (403, a conta ocupada noutro
            // aparelho) não diz nada desta fonte, e apaga a queda que estava à espera dessa resposta.
            if dropped { self.dropped() } else { self.settleDrop(status) }
        }
        timeshift.onConnected = { [weak self] in
            self?.reconnects = 0
            self?.nextTryAt = nil
            // Voltou a dar: a queda foi mesmo da fonte.
            self?.countPendingDrop()
        }
        timeshift.onNotTs = { [weak self] in self?.openDirect() }
    }

    /// Stalker: cada tentativa pede um link novo ao portal (os antigos caducam).
    @ObservationIgnored private var linkResolver: (() async -> [StreamCandidate]?)?

    /// O que está a dar, como vai para o diário do player ("\"CMTV HD\" (other version)"): quem abre põe-no. Vazio nos
    /// leitores sem diário (os quadros da vista múltipla).
    var journalName = ""

    /// Uma linha no diário do player ([Journal], vai no relatório): [what], o que está a dar e [detail]. Sem URLs.
    private func journal(_ what: String, _ detail: String? = nil) {
        guard !journalName.isEmpty else { return }
        Journal.add("\(what) \(journalName)" + (detail.map { ": \($0)" } ?? ""))
    }

    /// Abre [channelKey]: o direto ([live]) ou outro pedido do mesmo canal (catch-up). [pausable]: o direto pode ir
    /// pelo anel da pausa do direto (só o leitor principal).
    ///
    /// Outro canal em direto passa pelo atraso ao mudar de canal ([ZapPacer]): a passar canais depressa, o canal que
    /// estava a dar pára (fica a última imagem) e larga a ligação, para o fornecedor a libertar enquanto se escolhe; só
    /// abre onde se parar, e uma mudança nova pelo meio cancela a espera. Voltar ao canal que ainda está a dar (a mesma
    /// lista outra vez, a lista que deu a volta) não abre nada.
    /// [startMs]: abrir já tanto depois do início do vídeo (o catch-up do Stalker, que é a gravação do programa todo).
    func play(_ candidates: [StreamCandidate], channelKey: String, live: Bool, userAgent: String?, referrer: String?,
              pausable: Bool = false, startMs: Int64 = 0, sourceKey: String? = nil, linkResolver: (() async -> [StreamCandidate]?)? = nil) {
        let same = openedKey == channelKey
        if !same || live != openedLive { speed = 1 }
        // Parado a meio de uma passagem de canais, voltar ao mesmo canal também é mais uma tecla.
        let zap = live && openedKey != nil && (!same || held)
        let back = !zap && live && openedLive && same && openedCandidates == candidates && (state == .opening || state == .playing)
        let pause: Int64 = zap || back ? pacer.delayFor(nowMs: Self.uptimeMs(), setting: zapDelayMs) : 0
        if back { return }
        // O que se viu até aqui conta para a fonte que dava, não para a nova.
        flushWatched()
        countPendingDrop()
        failedCounted.removeAll()
        mainRetried = false
        openedSource = live ? sourceKey : nil
        recovery.cancel()
        searchingWhilePlaying = false
        freezeWatch.reset()
        openedKey = channelKey
        openedLive = live
        openedCandidates = candidates
        let remembered = channelMemory?(channelKey)
        rememberedAudio = remembered?.audio ?? ""
        rememberedSubtitle = remembered?.subtitle ?? ""
        if !same {
            manualAudio = nil
            manualSubtitle = nil
            sessionReconnects = 0
            stalls.clear()
            freezes.clear()
            streamAudioOnly = nil
        }
        drops.removeAll()
        afr.newChannel()
        afrTask?.cancel()
        self.linkResolver = linkResolver
        self.pausable = pausable
        openStartMs = max(0, startMs)
        retry?.cancel()
        pendingStart?.cancel()
        positionValid = false
        let wasShowing = state == .playing
        // Cada um vai num cabeçalho: só texto, sem nada que o possa partir em dois.
        let agent = userAgent.map(SafeInput.stripControl) ?? ""
        self.userAgent = agent.isEmpty ? iptvUserAgent : agent
        self.referrer = referrer.map(SafeInput.stripControl)
        attempts = candidates
        fallback.restart()
        paused = false
        wasPlaying = false
        retries = 0
        reconnects = 0
        nextTryAt = nil
        lastHTTPStatus = nil
        drmFailure = nil
        // Outro canal (ou o mesmo outra vez) começa sempre pela lista principal.
        onBackup = false
        backupFailed = false
        backupAsked = false
        mainRequest = nil
        // A lista principal esteve em baixo há pouco (ver ProviderOutage): espera-se pelo canal da reserva.
        if live, skipMain?() == true {
            watchdog?.cancel()
            stopBackends()
            hideFreeze()
            backupAsked = true
            state = .opening
            return
        }
        guard freezeFrame, wasShowing else {
            // Ainda a abrir (ex.: dois canais seguidos): a última imagem fica até o novo começar.
            if !freezeFrame { hideFreeze() }
            begin(after: pause)
            return
        }
        // A última imagem fica por cima até o canal novo começar.
        showFreeze(goatCorePlayback?.view.snapshotView(afterScreenUpdates: false))
        begin(after: pause)
    }

    /// Abre o pedido já, ou (a passar canais) depois de [pause] ms, com o canal anterior parado e a ligação largada.
    private func begin(after pause: Int64) {
        guard pause > 0 else {
            held = false
            return start()
        }
        DebugLog.add("Player: zap delay \(pause) ms")
        watchdog?.cancel()
        stopBackends()
        state = .opening
        held = true
        pendingStart = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(pause))
            guard !Task.isCancelled, let self else { return }
            self.held = false
            self.start()
        }
    }

    /// Uma gravação marcada deste canal vai abrir a sua ligação (com a pausa do direto desligada, o leitor tinha a sua):
    /// o leitor larga a dele primeiro (uma ligação de cada vez), e [reopenAfterRecording] volta a abrir o canal pelo anel
    /// da gravação.
    func releaseForRecording() {
        guard ownsProviderConnection, state != .idle, openedLive, !timeshift.usesRing else { return }
        retry?.cancel()
        watchdog?.cancel()
        stopBackends()
        state = .opening
        waitingForRecording = true
    }

    func reopenAfterRecording() {
        guard waitingForRecording else { return }
        waitingForRecording = false
        retryNow()
    }

    /// Volta a tentar já (OK no erro).
    func retryNow() {
        retry?.cancel()
        pendingStart?.cancel()
        backupAsked = false
        held = false
        nextTryAt = nil
        lastHTTPStatus = nil
        fallback.restart()
        start()
    }

    /// A última imagem: uma cópia do ecrã (não há ficheiro nem imagem a pedir ao motor).
    @ObservationIgnored private var freezeCopy: UIView?

    private func showFreeze(_ copy: UIView?) {
        freezeCopy?.removeFromSuperview()
        freezeCopy = copy
        guard let copy else { return }
        copy.frame = view.bounds
        copy.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(copy)
    }

    private func hideFreeze() {
        freezeCopy?.removeFromSuperview()
        freezeCopy = nil
    }

    func stop() {
        flushWatched()
        countPendingDrop()
        watchdog?.cancel()
        retry?.cancel()
        pendingStart?.cancel()
        afrTask?.cancel()
        held = false
        reconnects = 0
        nextTryAt = nil
        hideFreeze()
        stopBackends()
        hasPicture = false
        streamAudioOnly = nil
        state = .idle
        // A TV volta ao modo normal: o AFR "ao começar" volta a mudar no próximo canal.
        clearDisplayCriteria()
        afr.reset()
    }

    private func stopBackends() {
        stallTask?.cancel()
        freezeTask?.cancel()
        criteriaTask?.cancel()
        openTask?.cancel()
        timeshiftTicker?.cancel()
        // O anel apaga-se e a ligação do gravador fecha (outro canal, catch-up, erro, segundo plano).
        timeshift.clear()
        goatCorePlayback?.stop()
    }

    private func start() {
        // Uma gravação deste canal: abre-se o endereço que ela grava (é a mesma ligação), pelo anel dela.
        if index == 0, pausable, let feed = ChannelFeed.current, !feed.isClosed,
           let i = attempts.firstIndex(where: { $0.url == feed.url }), i > 0 {
            fallback.restart(at: i)
        }
        guard let linkResolver, index == 0 else {
            open()
            return
        }
        watchdog?.cancel()
        pendingStart?.cancel()
        stopBackends()
        state = .opening
        pendingStart = Task { [weak self] in
            let list = await linkResolver()
            guard !Task.isCancelled, let self else { return }
            self.attempts = list ?? []
            self.open()
        }
    }

    private func open() {
        watchdog?.cancel()
        guard index < attempts.count, let url = URL(string: attempts[index].url) else {
            fail()
            return
        }
        formatFailure = nil
        stopBackends()
        resetTrackChoice()
        let attempt = attempts[index]
        DebugLog.add("Player: opening \(attempt.format) (\(index + 1)/\(attempts.count))")
        goatCore.view.isHidden = false
        hasPicture = false
        state = .opening
        // Pausar o direto lê do anel (a ligação é do gravador), e o canal que uma gravação está a gravar abre sempre pelo
        // anel dela (é a mesma ligação), mesmo sem a pausa do direto.
        // Um HLS também: o gravador lê os segmentos seguidos (HlsReader), os fMP4 passados a TS; o que não cabe num TS
        // (ver HlsMerger.foreign) abre o GoatCore. Um RTMP, RTSP ou UDP não passa pelo anel, que só lê HTTP.
        if pausable, !LiveSocketReader.handles(url), timeshiftEnabled || ChannelFeed.find(attempt.url) != nil,
           let local = timeshift.open(url, userAgent: userAgent, referrer: referrer, reconnectSeconds: reconnectSeconds, hls: attempt.isHLS) {
            startGoatCore(local, ring: true)
            startTimeshiftTicker()
        } else {
            whenConnectionFree { [weak self] in self?.startGoatCore(url) }
        }
        // Se não começar a dar em 8 s (10 com o buffer grande), o servidor não respondeu: os failovers, ou a forma
        // seguinte (como no Android).
        let patience = PlaybackRules.openTimeout(largeBuffer: cachingMs >= 3000)
        watchdog = Task { [weak self] in
            try? await Task.sleep(for: .seconds(patience))
            guard !Task.isCancelled, let self, self.state == .opening else { return }
            DebugLog.add("Player: no picture after \(Int(patience)) s")
            self.noAnswer()
        }
    }

    /// O direto não respondeu a tempo (ver [afterFailure]).
    private func noAnswer() { afterFailure(noAnswer: true) }

    /// A tentativa atual não começou a dar (ver [afterFailure]).
    private func next() { afterFailure() }

    /// Os failovers ainda se podem procurar: um direto da lista principal, sem os ter procurado nesta volta.
    private var canFailOver: Bool { openedLive && !onBackup && !backupAsked && onStartFailed != nil }

    /// A tentativa atual falhou: o passo seguinte é o das regras partilhadas com o Android (o outro formato, os
    /// failovers, voltar a ligar ou o erro; ver GoatCore PlaybackRules). Sem failovers quando se procuram, decide-se
    /// outra vez sem eles ([backupUnavailable]).
    private func afterFailure(noAnswer: Bool = false, started: Bool? = nil, failoverAllowed: Bool? = nil) {
        watchdog?.cancel()
        let started = started ?? (state == .playing)
        let status = currentHTTPStatus
        // Logo depois de uma queda: a resposta diz se a queda foi da fonte (ver [recordDrop]).
        settleDrop(status)
        let hasNext = index + 1 < attempts.count
        let step = PlaybackRules.nextStep(AttemptFailure(
            live: openedLive, started: started, wasPlaying: wasPlaying, onBackup: onBackup, hasNextFormat: hasNext,
            failoverAllowed: failoverAllowed ?? canFailOver, reconnect: reconnectSeconds > 0, noAnswer: noAnswer,
            // Sem failovers onde os procurar, não há porque tentar a principal outra vez: segue como sempre.
            retriedMain: mainRetried || hasFailovers?() == false))
        if started {
            recordDrop(keepWatching: false)
        } else if step != .retryMain, openedLive, !wasPlaying, let key = openedSource, !failedCounted.contains(key),
                  !ProviderOutage.providerWide(status) {
            // Um direto que nunca chegou a dar: uma abertura falhada desta fonte (as recusas da conta toda não contam, e a
            // primeira vez que a principal não responde também não: volta a tentar-se, ver [NextStep.retryMain]).
            failedCounted.insert(key)
            onSourceOpened?(key, false)
        }
        // O catch-up caiu a meio (sem outro formato por tentar): quem usa o leitor pede de novo daquele ponto.
        if wasPlaying, !openedLive, started || !hasNext {
            stopBackends()
            if onDropped?() == true { return }
        }
        lastNoAnswer = noAnswer
        lastStarted = started
        if step != .nextFormat {
            DebugLog.add("Player: failed (was playing: \(wasPlaying), HTTP \(status.map(String.init) ?? "-")) → \(step)")
            // O porquê do motor, quando é um formato que ele não toca: diz no relatório que formato falta.
            let why = goatCorePlayback?.failure.flatMap { $0.hasPrefix("unsupported") ? " (\($0))" : nil } ?? ""
            journal("Failed", (status.map { "HTTP \($0) " } ?? "") + "→ \(step)" + why)
            if lastHTTPStatus == nil { lastHTTPStatus = status }
            stopBackends()
        }
        switch step {
        case .retryMain:
            // A principal não respondeu: outra vez daqui a uns segundos, desde o primeiro formato (como no Android).
            mainRetried = true
            state = .opening
            retry?.cancel()
            retry = Task { [weak self] in
                try? await Task.sleep(for: .seconds(PlaybackRules.retryMainSeconds))
                guard !Task.isCancelled, let self else { return }
                self.lastHTTPStatus = nil
                self.fallback.restart()
                self.start()
            }
        case .nextFormat:
            // Uma recusa de "ocupado" (403, 503…) já foi tentada uns 3 s pelo gravador (ver OpenRetry): é este formato
            // que o fornecedor recusa neste canal. Passa-se ao outro, mas sem o aprender para a conta (FormatFallback).
            if OpenRetry.isRefusal(status) { DebugLog.add("Player: refused (HTTP \(status.map(String.init) ?? "-")), trying the next form") }
            // Fica no diário o porquê, para o relatório dizer que formato falta.
            if let why = goatCorePlayback?.failure, why.hasPrefix("unsupported") { journal("Next format", why) }
            _ = fallback.next(after: status, count: attempts.count)
            open()
        case .failover:
            backupAsked = true
            if onStartFailed?(noAnswer ? nil : lastHTTPStatus) == true {
                state = .opening
            } else {
                afterFailure(noAnswer: noAnswer, started: started, failoverAllowed: false)
            }
        case .nextFailover:
            if onBackupFailed?() == true {
                state = .opening
                return
            }
            restoreMain()
            showFailure()
        case .reconnect:
            // Tinha imagem e som: só recupera quando voltarem os dois.
            if openedLive, !onBackup, freezeWatch.hadBothTracks { recovery.begin() }
            state = .opening
            reconnects += 1
            sessionReconnects += 1
            scheduleRetry(reconnecting: true)
        case .giveUp:
            showFailure()
        }
    }

    /// O direto a dar: se a posição não andar durante [PlaybackRules.stallSeconds] (sem estar em pausa), o fornecedor deixou de mandar
    /// sem fechar a ligação (nenhum leitor dá erro: a imagem ficava parada para sempre). Como no Android.
    private func watchProgress() {
        stallTask?.cancel()
        guard openedLive else { return }
        stallTask = Task { [weak self] in
            var last = Int64.min
            var since = Date()
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(2))
                guard !Task.isCancelled, let self, self.state == .playing, self.openedLive else { return }
                let position = self.positionMs
                if self.paused || position != last {
                    last = position
                    since = Date()
                    continue
                }
                let still = Date().timeIntervalSince(since)
                if still >= PlaybackRules.stallSeconds {
                    // Os dados voltaram: deixa o FreezeWatch dizer o que falta, sem prolongar indefinidamente.
                    if still < PlaybackRules.stallSeconds + FreezeWatch.maxStallExtension,
                       self.freezeWatch.recovering(ProbeCounters.nowMs()) { continue }
                    self.stalled()
                    return
                }
            }
        }
    }

    /// Preso: volta a ligar; se voltar a prender pouco depois, passa-se aos failovers do canal (se houver; ver StallCounter).
    private func stalled() {
        recordDrop(keepWatching: false)
        let failover = stalls.stalled(nowMs: Self.uptimeMs(), failoverAllowed: openedLive && !onBackup && onStartFailed != nil)
        DebugLog.add("Player: live stuck for \(Int(PlaybackRules.stallSeconds)) s (\(failover ? "failovers" : "reconnecting"))")
        journal("Stalled", failover ? "trying other sources" : "reconnecting")
        recover(failover: failover)
    }

    /// O direto no GoatCore, de segundo a segundo: os contadores dele para o FreezeWatch (a imagem ou o som parados com
    /// a ligação a dar, bytes sem nada que se descodifique, a playlist do HLS parada). Como no Android: nunca em pausa,
    /// atrás do direto no anel, a esconder uma falha de dados, nem fora do "a dar" (a abrir, à espera de voltar a ligar).
    private func watchFreeze() {
        freezeTask?.cancel()
        freezeWatch.reset()
        recovery.opened()
        guard openedLive else { return }
        freezeTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled, let self, self.state == .playing, self.openedLive,
                      let g = self.goatCorePlayback else { return }
                let c = g.probe
                let now = ProbeCounters.nowMs()
                // A playlist só conta num HLS do leitor principal (o HlsReader dele, a ler diretamente ou pelo anel).
                let hls = self.controlsDisplay && self.attempts.indices.contains(self.index) && self.attempts[self.index].isHLS
                let hold = self.paused || !self.timeshift.atLive || c.concealing
                let hasVideo = c.hasVideo && self.streamAudioOnly != true
                let kind = self.freezeWatch.tick(
                    nowMs: now, videoFrames: -1, videoPtsMs: c.videoShownMs, audioFrames: c.audioPlayedMs, bytes: c.bytes,
                    samples: c.samples, hasVideo: hasVideo, hasAudio: c.hasAudio, hold: hold, buffering: c.waiting,
                    playlistStuckMs: hls ? FreezeWatch.playlistStuckMs(now) : -1, playlistTargetMs: FreezeWatch.playlistTargetMs)
                if kind != .none {
                    self.frozeUp(kind)
                    return
                }
                switch self.recovery.tick(nowMs: now, hold: hold, hasVideo: hasVideo, stablePair: self.freezeWatch.stablePair,
                                          limitMs: Int64(PlaybackRules.stallSeconds * 1000)) {
                case .none: break
                case .recovered:
                    self.journal("Playback recovered")
                    self.onRecovered?()
                case .incomplete: self.recoveryIncomplete()
                }
            }
        }
    }

    /// Voltou a ligar e a imagem e o som não andam juntos: dá o primeiro failover. Sem nenhum, fica como está (voltar a
    /// ligar outra vez cortava, em ciclo, um canal que ainda tem imagem, ou som); se tudo parar, a paragem trata disso.
    /// O canal continua a dar enquanto se procura ([playBackup] ou [backupUnavailable] respondem). Como no Android.
    private func recoveryIncomplete() {
        journal("Recovery incomplete")
        guard canFailOver, let ask = onStartFailed else {
            onRecovered?()
            return
        }
        searchingWhilePlaying = true
        backupAsked = true
        if !ask(nil) { backupUnavailable() }
    }

    /// Congelou com a ligação a dar: volta a ligar à mesma fonte; se voltar a congelar pouco depois, os failovers (conta
    /// como uma queda da fonte, como as paragens).
    private func frozeUp(_ kind: FreezeWatch.Kind) {
        // A paragem que esteja a contar não volta a ligar outra vez.
        stallTask?.cancel()
        recordDrop(keepWatching: false)
        let failover = freezes.stalled(nowMs: Self.uptimeMs(), failoverAllowed: openedLive && !onBackup && onStartFailed != nil)
        DebugLog.add("GoatFreeze: \(FreezeWatch.label(kind)) (\(failover ? "failovers" : "reconnecting"))")
        journal(FreezeWatch.label(kind), failover ? "trying other sources" : "reconnecting")
        recover(failover: failover)
    }

    /// Preso ou congelado: volta a ligar, ou ([failover]) procura os failovers do canal.
    private func recover(failover: Bool) {
        // Uma recuperação por confirmar que volta a falhar: não se insiste na mesma fonte.
        if failover || (recovery.pending && canFailOver), let ask = onStartFailed {
            stopBackends()
            backupAsked = true
            lastNoAnswer = false
            lastStarted = true
            if ask(nil) {
                state = .opening
                return
            }
        }
        afterFailure(started: true)
    }

    /// A ligação caiu e o gravador vai voltar a ligar. Um canal que dá um segundo e cai, sempre, nunca chega a falhar
    /// (cada religação dá vídeo): à terceira queda num minuto vai-se aos failovers, como num direto preso (como no Android).
    private func dropped() {
        journal("Dropped")
        recordDrop(keepWatching: true)
        guard openedLive, !onBackup, !backupAsked, let ask = onStartFailed else { return }
        let now = Self.uptimeMs()
        drops.append(now)
        drops.removeAll { now - $0 > Self.dropWindowMs }
        guard drops.count >= Self.dropsToFailOver else { return }
        drops.removeAll()
        DebugLog.add("Player: connection dropped \(Self.dropsToFailOver) times in \(Self.dropWindowMs / 1000) s (failovers)")
        // Fora do aviso do gravador: parar o gravador lá dentro era pará-lo a meio do que ele está a fazer.
        let key = openedKey
        Task { @MainActor [weak self] in
            guard let self, self.openedKey == key, self.openedLive, !self.onBackup, !self.backupAsked else { return }
            // O tempo visto fica registado (e a queda de agora não conta duas vezes em [afterFailure]).
            self.flushWatched()
            self.stopBackends()
            self.backupAsked = true
            self.lastNoAnswer = false
            self.lastStarted = true
            if ask(nil) {
                self.state = .opening
            } else {
                self.afterFailure(started: true)
            }
        }
    }

    /// A ligação da fonte caiu depois de dar: conta para a fiabilidade dela e fecha o tempo visto até aqui. Com
    /// [keepWatching] (o gravador volta a ligar sozinho, sem parar de dar), o tempo volta a contar desde já.
    /// Só conta depois da resposta ao voltar a ligar ([settleDrop]): se a conta estiver ocupada, outro aparelho ficou
    /// com a ligação e a fonte não teve culpa. Sem resposta em OutageRules.dropGraceMs, conta (como no Android).
    private func recordDrop(keepWatching: Bool) {
        guard openedLive, let key = watchSource else { return }
        flushWatched(restart: keepWatching)
        countPendingDrop()
        pendingDrop = key
        let grace = ProviderOutage.dropGraceMs(reconnectMs: Int64(retryDelay * 1000))
        pendingDropTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(grace))
            guard !Task.isCancelled else { return }
            self?.countPendingDrop()
        }
    }

    /// A fonte da queda à espera de [settleDrop] (ver [recordDrop]).
    @ObservationIgnored private var pendingDrop: String?
    @ObservationIgnored private var pendingDropTask: Task<Void, Never>?

    /// A queda à espera conta já contra a fonte (voltou a dar, falhou por outra razão, ou mudou de canal).
    private func countPendingDrop() {
        pendingDropTask?.cancel()
        pendingDropTask = nil
        guard let key = pendingDrop else { return }
        pendingDrop = nil
        onSourceDrop?(key)
    }

    /// A resposta [status] ao voltar a ligar depois de uma queda: a conta ocupada (ou o fornecedor todo em baixo) apaga
    /// a queda à espera; outra resposta conta-a.
    private func settleDrop(_ status: Int?) {
        guard pendingDrop != nil else { return }
        guard ProviderOutage.dropNotTheSource(status) else {
            countPendingDrop()
            return
        }
        pendingDropTask?.cancel()
        pendingDropTask = nil
        pendingDrop = nil
        journal("Drop not counted", "account busy or provider down (\(status.map(String.init) ?? "-"))")
    }

    /// Regista o tempo que a fonte a dar deu desde que começou a contar; com [restart], continua a contar daqui.
    private func flushWatched(restart: Bool = false) {
        guard let key = watchSource, let started = watchStartedAt else { return }
        let seconds = Int64(Date().timeIntervalSince(started))
        watchStartedAt = restart ? Date() : nil
        if !restart { watchSource = nil }
        if seconds > 0 { onSourceWatched?(key, seconds) }
    }

    /// Nenhuma forma abriu ou caiu a meio (ver [afterFailure]).
    private func fail() { afterFailure() }

    /// Não abriu: o erro e mais umas tentativas (desde a lista principal).
    private func showFailure() {
        state = .failed
        hideFreeze()
        // Sem nada para abrir (o catch-up do Stalker sem gravação deste programa): diz-se, sem voltar a tentar.
        let hopeless = formatUnsupported && !backupFailed
        let again = reconnectSeconds > 0 && !hopeless && retries < Self.maxStartRetries && (!attempts.isEmpty || linkResolver != nil)
        if again { retries += 1 }
        willRetry = again
        onFailed?()
        if again { scheduleRetry() }
    }

    /// A próxima tentativa daqui a [reconnectSeconds]. A voltar a ligar ([reconnecting]), a cápsula conta os segundos.
    private func scheduleRetry(reconnecting: Bool = false) {
        retry?.cancel()
        let delay = Double(max(1, reconnectSeconds))
        if reconnecting {
            retryDelay = delay
            nextTryAt = Date().addingTimeInterval(delay)
        }
        retry = Task { [weak self] in
            try? await Task.sleep(for: .seconds(delay))
            guard !Task.isCancelled, let self else { return }
            self.nextTryAt = nil
            // Outra volta desde o primeiro formato: o código da volta anterior já não conta.
            self.lastHTTPStatus = nil
            if !reconnecting { self.backupAsked = false }
            self.fallback.restart()
            self.start()
        }
    }

    /// O código HTTP com que o servidor recusou a tentativa atual, quando se sabe.
    private var currentHTTPStatus: Int? { lastHTTPStatus ?? goatCoreHTTPStatus }

    /// O do GoatCore. Pelo anel, um 502 é só o servidor local a dizer que a ligação falhou: o código do fornecedor (um
    /// 404, um 407…) está no gravador. Sem isto, um canal recusado contava como o fornecedor todo em baixo.
    private var goatCoreHTTPStatus: Int? {
        let own = goatCorePlayback?.httpStatus
        guard own == 502, let real = timeshift.httpStatus, !(200..<300).contains(real) else { return own }
        return real
    }

    /// Começou a dar: a forma que funcionou passa a ser a primeira (ao voltar a ligar, começa por ela).
    private func becamePlaying() {
        guard state != .playing else { return }
        DebugLog.add("Player: playing")
        journal("Playing")
        // Voltou a dar: uma queda à espera foi mesmo da fonte.
        countPendingDrop()
        watchdog?.cancel()
        state = .playing
        watchProgress()
        watchFreeze()
        // A fonte abriu (uma vez por abertura; as religações depois de cair não contam) e passa-se a contar o tempo visto.
        if openedLive, let key = openedSource {
            if !wasPlaying { onSourceOpened?(key, true) }
            watchSource = key
            watchStartedAt = Date()
        }
        wasPlaying = true
        retries = 0
        reconnects = 0
        nextTryAt = nil
        lastHTTPStatus = nil
        onPlaying?()
        // O GoatCore só diz "a dar" com a primeira imagem já no ecrã.
        positionValid = true
        hasPicture = true
        hideFreeze()
        let attempt = attempts.indices.contains(index) ? attempts[index] : nil
        format = attempt?.format
        // O outro formato é que deu (no direto, sem ser por uma recusa): fica a ser o preferido. A ordem das tentativas
        // não muda: ao voltar a ligar, começa-se sempre pela primeira (um .ts em baixo uns minutos volta a ser tentado
        // primeiro).
        // O formato da reserva é de outra conta: não se aprende.
        if let attempt, !onBackup, fallback.learns(candidateIndex: index, live: openedLive) {
            onFormatWorked?(attempt.format)
        }
        if onBackup { onBackupPlaying?() }
        applyAspect()
        goatCorePlayback?.isMuted = muted
        goatCorePlayback?.gain = openingGain
        scheduleTrackChoice()
        startAfr()
    }

    /// Abre um failover (o mesmo canal da lista de reserva, ou outro da própria lista) no lugar do da principal (depois
    /// de [onStartFailed], de [onBackupFailed] para o seguinte, ou "experimentar agora"). A ligação anterior fecha antes
    /// ([open] pára o motor e larga o anel; ver [whenConnectionFree]); o ecrã continua no canal da principal e o próximo
    /// canal (ou [play] outra vez) volta a ela.
    func playBackup(_ candidates: [StreamCandidate], userAgent: String?, referrer: String?, sourceKey: String? = nil,
                    linkResolver: (() async -> [StreamCandidate]?)? = nil) {
        guard openedKey != nil else { return }
        if searchingWhilePlaying {
            searchingWhilePlaying = false
            // Parou-se o leitor enquanto se procurava.
            if state == .idle { return }
            recordDrop(keepWatching: false)
        }
        recovery.cancel()
        flushWatched()
        countPendingDrop()
        if !onBackup { mainSource = openedSource }
        openedSource = openedLive ? sourceKey : nil
        if !onBackup {
            mainRequest = (openedCandidates, self.userAgent, self.referrer, self.linkResolver)
        }
        onBackup = true
        backupAsked = true
        retry?.cancel()
        pendingStart?.cancel()
        let agent = userAgent.map(SafeInput.stripControl) ?? ""
        self.userAgent = agent.isEmpty ? iptvUserAgent : agent
        self.referrer = referrer.map(SafeInput.stripControl)
        self.linkResolver = linkResolver
        attempts = candidates
        fallback.restart()
        wasPlaying = false
        reconnects = 0
        nextTryAt = nil
        lastHTTPStatus = nil
        state = .opening
        start()
    }

    /// A lista principal estava em baixo mas a reserva não tem este canal: tenta-se a principal como sempre.
    func openMain() {
        guard state == .opening, !onBackup, openedKey != nil else { return }
        begin(after: 0)
    }

    /// A procura na reserva não deu (sem reserva, sem o canal ou na dúvida): decide-se outra vez, sem failovers (o
    /// outro formato, voltar a ligar ou o erro).
    func backupUnavailable() {
        if searchingWhilePlaying {
            // O canal ainda dá (ou entretanto já está a voltar a ligar): não se mexe.
            searchingWhilePlaying = false
            backupAsked = false
            if state == .playing { onRecovered?() }
            return
        }
        guard state == .opening, !onBackup else { return }
        afterFailure(noAnswer: lastNoAnswer, started: lastStarted, failoverAllowed: false)
    }

    /// A reserva também falhou: as tentativas seguintes voltam a começar pela lista principal.
    private func restoreMain() {
        guard let main = mainRequest else { return }
        openedSource = mainSource
        onBackup = false
        backupFailed = true
        mainRequest = nil
        userAgent = main.userAgent
        referrer = main.referrer
        linkResolver = main.linkResolver
        attempts = main.candidates
        fallback.restart()
    }

    // MARK: GoatCore

    /// [atLive]: no anel, abre no direto (e não atrás dele, ao recuar na pausa do direto).
    private func startGoatCore(_ url: URL, ring: Bool = false, atLive: Bool = true) {
        var headers: [String: String] = [:]
        if !ring {
            // Os cabeçalhos que a lista pede para o canal (o cookie, o Origin…), e depois o User-Agent e o Referer.
            headers = StreamHeaders.extra(for: url.absoluteString)
            headers["User-Agent"] = userAgent
            if let referrer, !referrer.isEmpty { headers["Referer"] = referrer }
        }
        let g = goatCore
        g.primary = controlsDisplay
        g.isMuted = muted
        g.gain = openingGain
        g.setAspect(aspect)
        g.rate = speed
        g.audioLevel = audioLevel
        g.audioVoices = audioVoices
        g.audioDelayMs = audioDelayMs
        g.passthrough = passthrough
        g.deinterlace = deinterlace
        g.picture = controlsDisplay ? picture : PictureAdjust()
        g.upscale = controlsDisplay ? upscale : "off"
        g.adaptiveBuffer = adaptiveBuffer && openedLive
        g.adaptiveAtLive = atLive
        g.adaptiveDips = !(attempts.indices.contains(index) && attempts[index].isHLS)
        g.autoCrop = controlsDisplay && autoCrop
        g.videoOff = soundOnly
        // Um ficheiro aberto a meio (gravação, catch-up do Stalker): o ponto pedido; o anel tem o seu.
        let hls = !ring && attempts.indices.contains(index) && attempts[index].isHLS
        let channel = attempts.indices.contains(index) ? attempts[index].url : nil
        probeOpens += 1
        g.open(url, headers: headers, startMs: ring ? 0 : openStartMs, hls: hls, channel: channel)
    }

    /// Quantas vezes o GoatCore abriu o canal (a reconexão abre outra vez): "Testar este canal" conta as da janela.
    @ObservationIgnored private var probeOpens = 0

    /// Para "Testar este canal" (ver ChannelProbe): o que o GoatCore mediu do canal a dar, sem abrir nada.
    func probeSnapshot() -> ChannelProbeSnapshot? {
        guard let g = goatCorePlayback else { return nil }
        let real = attempts.indices.contains(index) ? attempts[index].url : ""
        let video = g.tracks.first { $0.kind == .video }
        return ChannelProbeSnapshot(
            counters: g.probe, totalBytes: g.probeTotalBytes, opens: probeOpens,
            host: real.isEmpty ? g.probe.host : StreamProbeRules.host(real),
            videoCodec: video?.codec ?? "", details: g.videoDetails,
            audio: g.tracks.filter { $0.kind == .audio }.map { ChannelProbe.readable($0.codec) },
            showing: state == .playing && hasPicture,
            unsupported: g.failure?.hasPrefix("unsupported") == true)
    }

    /// Para o NetMonitor (a página Ligação, o gráfico e o aviso das paragens): o que o GoatCore mediu neste segundo.
    func netSample() -> NetSample? {
        guard let g = goatCorePlayback, state != .idle else { return nil }
        let c = g.probe
        return NetSample(bytes: g.probeTotalBytes, bufferMs: max(0, c.bufferMs), replyMs: c.firstByteMs,
                         playing: state == .playing && !paused, paused: paused, reconnects: reconnects)
    }

    /// O outro formato do canal a dar (TS ⇄ HLS), quando é mesmo outro endereço: num link sem extensão o "outro" é o
    /// mesmo URL, que já falhou nesse formato. Para o aviso das paragens.
    var otherFormat: String? {
        guard attempts.indices.contains(index) else { return nil }
        let now = attempts[index]
        return attempts.first { $0.format != now.format && $0.url != now.url }?.format
    }

    /// A fonte que está a dar no historial de fiabilidade (SourceHistory.key: "lista|canal"), ou nil.
    var playingSourceKey: String? { openedSource }

    /// Para "Informação do stream" (ver StreamStatsMonitor): o que o leitor sabe do canal a dar, sem abrir nada. O
    /// [bitrate] leva a amostra deste segundo. A fonte (a lista e o failover) junta-a o AppModel.
    func statsMeasure(bitrate: StreamStatsRules.Bitrate) -> StreamStatsRules.Measure {
        var m = StreamStatsRules.Measure()
        m.engine = backendName
        m.reconnects = sessionReconnects
        m.container = format.map { $0 == StreamFormat.dash ? "DASH" : $0 == StreamFormat.hls ? "HLS" : "TS" } ?? ""
        if let q = hlsQuality, q.labels.count > 1, let label = q.label {
            m.hlsVariant = label
            m.hlsPinned = q.pinned >= 0
        }
        m.audioTrack = audioTracks.first { $0.id == currentAudio }?.name ?? ""
        guard let g = goatCorePlayback else {
            bitrate.clear()
            return m
        }
        let c = g.probe
        bitrate.add(atMs: ProbeCounters.nowMs(), totalBytes: g.probeTotalBytes)
        m.bitrateKbps = bitrate.kbps
        m.container = c.hls ? "HLS" : "TS"
        let video = g.tracks.first { $0.kind == .video }
        m.videoCodec = video?.codec ?? ""
        if let d = g.videoDetails {
            m.width = d.width
            m.height = d.height
            m.fps = Float(d.fps)
            m.interlaced = d.interlaced ? 1 : 0
            m.hdrTransfer = d.hdr10 ? 16 : (d.hlg ? 18 : -1)
            m.videoProfile = d.profile
            m.videoLevel = d.level
            m.bitDepth = d.bitDepth
        }
        m.deinterlacing = c.deinterlacing
        m.upscaling = c.upscaling
        let audio = g.audioTracks.first { $0.pid == (g.selectedAudio ?? g.audioTracks.first?.pid) }
        m.audioCodec = audio?.codec ?? ""
        m.audioChannels = audio?.channels ?? 0
        m.audioSampleRate = audio?.sampleRate ?? 0
        m.bufferMs = c.bufferMs
        // A camada da Apple mostra o que lhe chega: não conta imagens deitadas fora nem erros do descodificador.
        m.concealedFrames = g.concealedFrames
        return m
    }

    /// As faixas do GoatCore: só som (sem vídeo) é uma rádio.
    private func goatCoreTracks() {
        guard let tracks = goatCorePlayback?.tracks, !tracks.isEmpty else { return }
        let value = !tracks.contains { $0.kind == .video } && tracks.contains { $0.kind == .audio }
        if streamAudioOnly != value { streamAudioOnly = value }
    }

    private func goatCoreEvent(_ event: GoatCorePlayback.Event) {
        switch event {
        case .playing:
            // Depois de um salto na pausa do direto o canal continua "a dar": só volta a haver imagem.
            if state == .playing {
                positionValid = true
                hasPicture = true
                timeshift.seeking = false
                hideFreeze()
                return
            }
            becamePlaying()
        case .failed, .ended:
            // Pelo anel pode ser só o fim de uma ligação (há outra a seguir): continua no sítio certo.
            if continueRing() { return }
            lastHTTPStatus = goatCoreHTTPStatus
            if let why = goatCorePlayback?.failure, why.contains("DRM:") { drmFailure = why }
            formatFailure = goatCorePlayback?.failure.flatMap { $0.hasPrefix("unsupported") ? $0 : nil }
            DebugLog.add("Player: GoatCore \(event == .ended ? "ended" : "failed") (HTTP \(lastHTTPStatus.map(String.init) ?? "-"))")
            if state == .playing, goatCorePlayback?.failure?.hasPrefix("unsupported") == true, index + 1 < attempts.count {
                // Começou a dar, mas há nele um som ou uma imagem que este motor não toca: voltar a ligar dava o mesmo.
                // Passa ao seguinte, como se não tivesse chegado a abrir.
                state = .opening
                afterFailure(started: false)
            } else if state == .playing {
                fail()
            } else {
                next()
            }
        }
    }

    // MARK: Modo da TV (frame rate e HDR)

    /// O canal começou a dar: quando se souber a cadência dele, a TV muda para ela (conforme o modo, ver AfrSession).
    /// Sem medida ao fim de [afrMeasureMs], a cadência de recurso das Definições; sem ela, espera-se pela medida.
    private func startAfr() {
        afrTask?.cancel()
        guard controlsDisplay, afrMode != Prefs.AfrMode.off, displayManager != nil else { return }
        let since = Self.uptimeMs()
        afrTask = Task { [weak self] in
            var usedFallback = false
            while !Task.isCancelled {
                guard let self, self.state == .playing else { return }
                if self.openingMoving {
                    try? await Task.sleep(for: .milliseconds(50))
                    continue
                }
                if let fps = self.measuredFps {
                    DebugLog.add("Player: frame rate \(fps) fps")
                    self.matchDisplay(fps: fps)
                    return
                }
                if !usedFallback, Self.uptimeMs() - since >= Self.afrMeasureMs {
                    usedFallback = true
                    if let fps = Prefs.AfrFallback.fps(self.afrFallback) {
                        DebugLog.add("Player: frame rate unknown, using \(fps)")
                        self.matchDisplay(fps: fps)
                        return
                    }
                }
                try? await Task.sleep(for: .milliseconds(250))
            }
        }
    }

    /// Mudou o modo nas Definições: desligado, a TV volta ao normal; ligado, vale já para o canal a dar.
    private func afrModeChanged() {
        afr.reset()
        if afrMode == Prefs.AfrMode.off {
            afrTask?.cancel()
            clearDisplayCriteria()
        } else if state == .playing {
            startAfr()
        }
    }

    /// A cadência do canal a dar, quando já se sabe (nil = ainda não): a que o SPS diz (como no Android).
    private var measuredFps: Double? {
        guard let details = goatCorePlayback?.videoDetails, details.fps > 1 else { return nil }
        var fps = FrameRate.snap(details.fps)
        // Entrelaçado com o desentrelaçamento "suave": cada campo é uma imagem, 50/60 por segundo.
        if deinterlace == "yadif2x", details.interlaced, abs(fps - 25) < 0.5 || abs(fps - 29.97) < 0.1 || abs(fps - 30) < 0.1 { fps *= 2 }
        return fps
    }

    #if os(tvOS)
    /// Pede à TV a cadência [fps] (e o HDR do canal). Só funciona com "Igualar conteúdo" →
    /// "Igualar a frame rate" ligado no Apple TV.
    private func matchDisplay(fps: Double) {
        guard controlsDisplay, let manager = displayManager, let target = afr.onFps(mode: afrMode, fps: fps) else { return }
        // A descrição do formato leva a cor do VUI: a TV muda também para HDR10/HLG (salvo "Converter para SDR").
        guard let details = goatCorePlayback?.videoDetails else { return }
        if hdr == "sdr" || !(details.hdr10 || details.hlg) {
            manager.preferredDisplayCriteria = Self.criteria(fps: target, width: details.width, height: details.height)
        } else {
            manager.preferredDisplayCriteria = AVDisplayCriteria(refreshRate: Float(target), formatDescription: details.format)
        }
    }

    private func clearDisplayCriteria() {
        guard controlsDisplay else { return }
        displayManager?.preferredDisplayCriteria = nil
    }

    /// O gestor do modo da TV; nil se não houver (o simulador não o tem e rebentava ao pedi-lo).
    private var displayManager: AVDisplayManager? {
        guard let window = view.window, window.responds(to: NSSelectorFromString("avDisplayManager")) else { return nil }
        return window.avDisplayManager
    }

    /// "Igualar a frame rate" está ligado no Apple TV (sem ele a TV não muda de modo); nil se não se sabe.
    var displayMatchingEnabled: Bool? { displayManager?.isDisplayCriteriaMatchingEnabled }

    /// Um pedido de modo SDR com esta frame rate.
    private static func criteria(fps: Double, width: Int, height: Int) -> AVDisplayCriteria? {
        guard fps > 1 else { return nil }
        var description: CMVideoFormatDescription?
        let status = CMVideoFormatDescriptionCreate(allocator: kCFAllocatorDefault, codecType: kCMVideoCodecType_H264,
                                                    width: Int32(max(width, 16)), height: Int32(max(height, 16)),
                                                    extensions: nil, formatDescriptionOut: &description)
        guard status == noErr, let description else { return nil }
        return AVDisplayCriteria(refreshRate: Float(fps), formatDescription: description)
    }
    #else
    // O iPhone não muda o modo do ecrã.
    private func matchDisplay(fps: Double) {}
    private func clearDisplayCriteria() {}
    private var displayManager: AnyObject? { nil }
    var displayMatchingEnabled: Bool? { nil }
    #endif
}

// MARK: Faixas, imagem e controlo

extension PlayerEngine {
    /// Onde vai o vídeo, em ms desde o início do que se pediu (no catch-up, desde o minuto pedido).
    var positionMs: Int64 {
        let t = goatCorePlayback?.positionSeconds ?? 0
        return t.isFinite ? Int64(t * 1000) : 0
    }

    /// Sem som (o canal sem foco quando há dois a dar).
    func setMuted(_ muted: Bool) {
        self.muted = muted
        goatCorePlayback?.isMuted = muted
    }

    func togglePause() {
        guard state == .playing else { return }
        // Pausa do direto: se o ponto da pausa já saiu do anel, continua do mais antigo que há.
        if paused, let entry = timeshift.resumeEntry(positionMs: ringPosition) {
            reopenRing(entry, live: false)
            return
        }
        if paused { goatCorePlayback?.play() } else { goatCorePlayback?.pause() }
        paused.toggle()
    }

    /// Fixa a qualidade [index] do HLS a dar (de [hlsQuality]) até se mudar de canal; -1 volta ao Automático.
    func selectHlsQuality(_ index: Int) {
        guard controlsDisplay else { return }
        HlsQualityControl.shared.pin(index)
    }

    /// Altura do vídeo ("1080p"), quando já se sabe.
    var resolution: String? {
        let h = goatCorePlayback?.videoHeight ?? 0
        return h > 0 ? "\(h)p" : nil
    }

    /// O tamanho da imagem que está a dar, para saber onde ela acaba e começam as barras pretas.
    var pictureSize: CGSize { goatCorePlayback?.view.videoSize ?? .zero }

    /// O que se sabe da stream para a linha do HUD e a página da imagem: o tamanho, a cadência, o HDR e os formatos.
    struct HudStream {
        var height = 0
        var fps: Double = 0
        var hdr: String?
        var videoCodec = ""
        var audioChannels = 0
    }

    var hudStream: HudStream {
        var h = HudStream()
        guard let g = goatCorePlayback else { return h }
        h.height = g.videoHeight
        if let d = g.videoDetails {
            if d.height > 0 { h.height = d.height }
            h.fps = d.fps
            h.hdr = d.hdr10 ? "HDR10" : (d.hlg ? "HLG" : nil)
        }
        h.videoCodec = g.tracks.first { $0.kind == .video }?.codec ?? ""
        let audio = g.audioTracks.first { $0.pid == (g.selectedAudio ?? g.audioTracks.first?.pid) }

        h.audioChannels = audio?.channels ?? 0
        return h
    }

    // MARK: Escolha automática das faixas

    /// Uma faixa como a escolha automática a vê, com o id do motor.
    private struct TrackOption {
        let id: Int32
        let name: String
        let info: TrackInfo
    }

    /// O áudio e as legendas que faltam escolher nesta abertura (a língua preferida e o surround), cada um quando as
    /// faixas dele aparecem. Uma escolha feita à mão no menu ([selectAudio], [selectSubtitle]) ganha às Definições e
    /// volta a pôr-se ao reabrir o mesmo canal (catch-up, saltos, reconexões), até se mudar de canal.
    fileprivate func chooseTracks() {
        guard state == .playing else { return }
        chooseAudio()
        if subtitlesByLanguage { chooseSubtitle() }
    }

    private func chooseAudio() {
        let options = audioOptions()
        guard !options.isEmpty else { return }
        if trackChoice.isManual(.audio) {
            guard !manualApplied.contains(.audio), let m = manualAudio else { return }
            manualApplied.insert(.audio)
            let pick = options.first { $0.name == m.name } ?? options.first { m.code != nil && $0.info.code == m.code }
            if let pick, !pick.info.selected { setAudio(pick.id) }
            return
        }
        guard trackChoice.pending(.audio) else { return }
        let infos = options.map(\.info)
        // O que se escolheu à mão neste canal noutra vez ganha à língua; se a faixa hoje não existe, vale a língua.
        if let i = TrackMemory.find(infos, memo: rememberedAudio) {
            trackChoice.done(.audio)
            if !options[i].info.selected { setAudio(options[i].id) }
            return
        }
        if TrackPick.settled(infos, surround: preferSurround) { trackChoice.done(.audio) }
        if let i = TrackPick.audio(infos, language: preferredAudioLanguage, surround: preferSurround) { setAudio(options[i].id) }
    }

    private func chooseSubtitle() {
        let options = subtitleOptions()
        guard !options.isEmpty else { return }
        if trackChoice.isManual(.text) {
            guard !manualApplied.contains(.text) else { return }
            manualApplied.insert(.text)
            guard let m = manualSubtitle else {
                if options.contains(where: { $0.info.selected }) { setSubtitle(-1) }
                return
            }
            let pick = options.first { $0.name == m.name } ?? options.first { m.code != nil && $0.info.code == m.code }
            if let pick, !pick.info.selected { setSubtitle(pick.id) }
            return
        }
        guard trackChoice.pending(.text) else { return }
        trackChoice.done(.text)
        // A memória do canal: desligadas à mão, ou as legendas escolhidas nele (se hoje existirem).
        if rememberedSubtitle == TrackMemory.off {
            if options.contains(where: { $0.info.selected }) { setSubtitle(-1) }
            return
        }
        if let i = TrackMemory.find(options.map(\.info), memo: rememberedSubtitle) {
            if !options[i].info.selected { setSubtitle(options[i].id) }
            return
        }
        if let i = TrackPick.text(options.map(\.info), language: subtitleLanguage.isEmpty ? nil : subtitleLanguage), !options[i].info.selected {
            setSubtitle(options[i].id)
        }
    }

    /// A língua do áudio que vale: a das Definições ou, em "Automático", a da app.
    private var preferredAudioLanguage: String? { audioLanguage.isEmpty ? appLanguage : audioLanguage }

    /// Uma faixa escolhida à mão no menu ([index] em [options]; -1 = legendas desligadas): fica na memória do canal,
    /// para ele voltar assim. Devolve false se é a que as regras de sempre davam: a memória do canal limpa-se e deixa
    /// de ser uma escolha à mão (ao reabrir, as Definições voltam a decidir).
    private func rememberChoice(_ kind: TrackChoice.Kind, _ options: [TrackOption], _ index: Int) -> Bool {
        let infos = options.map(\.info)
        let memo = kind == .audio
            ? TrackMemory.audioChoice(infos, index: index, language: preferredAudioLanguage, surround: preferSurround)
            : TrackMemory.textChoice(infos, index: index, language: subtitlesByLanguage && !subtitleLanguage.isEmpty ? subtitleLanguage : nil)
        if kind == .audio { rememberedAudio = memo } else { rememberedSubtitle = memo }
        if let key = openedKey { onRememberTrack?(key, kind, memo) }
        return !memo.isEmpty
    }

    /// Volta a escolher as faixas uns instantes depois de abrir (as faixas só se sabem quando o vídeo começa).
    private func scheduleTrackChoice() {
        criteriaTask?.cancel()
        criteriaTask = Task { [weak self] in
            for delay in [0.8, 2.5] {
                try? await Task.sleep(for: .seconds(delay))
                guard !Task.isCancelled else { return }
                self?.chooseTracks()
            }
        }
    }

    /// Uma nova abertura do mesmo pedido (outra tentativa, uma reconexão, um salto no anel): as faixas escolhem-se
    /// outra vez, menos as que se escolheram à mão neste canal (essas repõem-se).
    private func resetTrackChoice() {
        trackChoice.onOpen(openedKey ?? "")
        manualApplied.removeAll()
    }

    private func audioOptions() -> [TrackOption] {
        goatCoreAudio.map { t in
            TrackOption(id: t.id, name: t.name,
                        info: TrackInfo(language: t.language, label: t.name, channels: t.channels, selected: t.selected, codec: t.codec, detail: t.detail))
        }
    }

    /// As legendas DVB (imagens), as páginas do teletexto e as de texto.
    private func subtitleOptions() -> [TrackOption] {
        goatCoreText.map { t in
            TrackOption(id: t.id, name: t.name,
                        info: TrackInfo(language: t.language, label: t.name, selected: t.selected, codec: t.codec, detail: t.detail))
        }
    }

    /// Linhas da "Informação do stream" (título, valor).
    var streamDetails: [(String, String)] {
        var rows: [(String, String)] = []
        let details = goatCorePlayback?.videoDetails
        for t in goatCorePlayback?.tracks ?? [] where t.kind == .video || t.kind == .audio {
            var parts = [t.codec + (t.language.map { " (\($0))" } ?? "")]
            // O vídeo pelo SPS: o tamanho, a cadência e o HDR.
            if t.kind == .video, let d = details {
                parts.append("\(d.width)×\(d.height)")
                if d.fps > 0 { parts.append(String(format: "%.2f fps", d.fps)) }
                if d.hdr10 { parts.append("HDR10") } else if d.hlg { parts.append("HLG") }
            }
            rows.append((t.kind == .video ? "video" : "audio", parts.joined(separator: " · ")))
        }
        return rows
    }

    /// As faixas de áudio do GoatCore como o menu as mostra (o id é o PID).
    /// As legendas no GoatCore: a língua e, no teletexto, o número da página ("Português · 888").
    /// [codec] e [detail]: o tipo das legendas e a página do teletexto, para a memória do canal (os nomes do Android,
    /// ver TrackInfo).
    private var goatCoreText: [(id: Int32, name: String, language: String?, selected: Bool, codec: String, detail: String?)] {
        guard let g = goatCorePlayback else { return [] }
        return g.textTracks.map { t in
            let language = t.language.map { Languages.code($0).map { Languages.displayName($0, locale: self.appLanguage ?? "en") } ?? $0 }
            let page = t.isTeletext ? String(t.page, radix: 16) : nil
            let name = t.isCaptions ? "CC1" : [language, page].compactMap { $0 }.joined(separator: " · ")
            let codec = t.isCaptions ? "cc" : (t.isTeletext ? "teletext" : (t.isWebVtt ? "webvtt" : "dvb"))
            // As legendas para surdos do teletexto (as fechadas não levam detalhe: há uma só).
            let detail = [page, t.hearingImpaired && !t.isCaptions ? "hi" : nil].compactMap { $0 }.joined(separator: " ")
            return (Int32(truncatingIfNeeded: t.key), name, t.language, t.key == g.selectedText, codec, detail.isEmpty ? nil : detail)
        }
    }

    private var goatCoreAudio: [(id: Int32, name: String, language: String?, selected: Bool, codec: String?, channels: Int, detail: String?)] {
        guard let g = goatCorePlayback else { return [] }
        let list = g.audioTracks
        let selected = g.selectedAudio ?? list.first?.pid
        let names = goatCoreAudioNames(list)
        return list.enumerated().map { i, t in
            (Int32(t.pid), names[i], t.language, t.pid == selected, Self.memoryCodec(t.codec), t.channels, AudioNames.detail(role: t.role))
        }
    }

    /// O nome de cada faixa de áudio: língua · papel · canais (o formato só se duas ficassem iguais), como no Android
    /// ("Português · 5.1", "English · Original", "Português · Audiodescrição", "Áudio 2 · 5.1").
    private func goatCoreAudioNames(_ list: [MediaTrack]) -> [String] {
        let locale = appLanguage ?? "en"
        let s = Strings(language: locale)
        let words = AudioNameWords(original: s.r("audio_label_original"), audioDescription: s.r("audio_label_description"),
                                   hearingImpaired: s.r("audio_label_hearing"), cleanEffects: s.r("audio_label_effects"),
                                   mono: s.r("audio_label_mono"), stereo: s.r("audio_label_stereo"),
                                   audioN: s.r("audio_label_n", "%d"))
        func language(_ t: MediaTrack) -> String {
            guard let raw = t.language ?? t.name, let code = Languages.code(raw) else { return "" }
            return Languages.displayName(code, locale: locale)
        }
        return AudioNames.labels(list.map { AudioNameInput(language: language($0), role: $0.role, channels: $0.channels, codec: AudioNames.codecName($0.codec)) },
                                 words: words)
    }

    /// O formato do áudio pelo nome curto da memória do canal (os mesmos do Android), a partir do do núcleo partilhado.
    private static func memoryCodec(_ codec: String) -> String? {
        switch codec {
        case "AAC_ADTS", "AAC_LATM": return "aac"
        case "AC3": return "ac3"
        case "EAC3": return "eac3"
        case "MPEG_AUDIO": return "mp2"
        default: return nil
        }
    }

    /// O Picture in Picture do canal a dar.
    var pictureInPicture: AVPictureInPictureController? {
        guard state == .playing else { return nil }
        return goatCorePlayback?.pictureInPicture
    }

    /// O motor em uso, para a informação do stream.
    var backendName: String { "GoatCore" }

    // MARK: Faixas

    var audioTracks: [Track] { goatCoreAudio.map { Track(id: $0.id, name: $0.name) } }

    var currentAudio: Int32 { goatCoreAudio.first { $0.selected }?.id ?? -1 }

    /// O menu das faixas: a escolha ganha às Definições até mudar de canal.
    /// Fica na memória do canal ([rememberChoice]); voltar à faixa de sempre limpa-a.
    func selectAudio(_ id: Int32) {
        let options = audioOptions()
        if rememberChoice(.audio, options, options.firstIndex { $0.id == id } ?? -1) {
            trackChoice.onManual(.audio)
            manualApplied.insert(.audio)
            manualAudio = options.first { $0.id == id }.map { (code: $0.info.code, name: $0.name) }
        } else {
            trackChoice.onAuto(.audio)
            manualAudio = nil
        }
        setAudio(id)
    }

    private func setAudio(_ id: Int32) { goatCorePlayback?.selectAudio(pid: Int(id)) }

    /// O teletexto do canal a dar (ver TeletextFeed).
    var teletextPages: TeletextFeed? { goatCorePlayback?.teletextPages }

    /// Inclui "Desligadas" (id -1) em primeiro.
    var subtitleTracks: [Track] {
        let tracks = goatCoreText
        guard !tracks.isEmpty else { return [] }
        return [Track(id: -1, name: "")] + tracks.map { Track(id: $0.id, name: $0.name) }
    }

    var currentSubtitle: Int32 { goatCorePlayback?.selectedText.map { Int32(truncatingIfNeeded: $0) } ?? -1 }

    /// O menu das legendas (-1 = desligadas): a escolha ganha às Definições até mudar de canal.
    /// Fica na memória do canal ([rememberChoice]); voltar ao que as Definições davam limpa-a.
    func selectSubtitle(_ id: Int32) {
        let options = subtitleOptions()
        if rememberChoice(.text, options, id < 0 ? -1 : (options.firstIndex { $0.id == id } ?? -1)) {
            trackChoice.onManual(.text)
            manualApplied.insert(.text)
            manualSubtitle = id < 0 ? nil : options.first { $0.id == id }.map { (code: $0.info.code, name: $0.name) }
        } else {
            trackChoice.onAuto(.text)
            manualSubtitle = nil
        }
        setSubtitle(id)
    }

    private func setSubtitle(_ id: Int32) { goatCorePlayback?.selectText(id < 0 ? nil : Int(id)) }

    // MARK: Imagem

    /// Ajustar: o vídeo inteiro; zoom: enche o ecrã cortando as pontas; esticar: enche deformando.
    func applyAspect() { goatCorePlayback?.setAspect(aspect) }
}

// MARK: Pausar o direto

extension PlayerEngine {
    /// Vai para [behindMs] atrás do direto (e continua a dar); a menos de 3 s, volta ao direto.
    func timeshiftSeek(behindMs: Int64) {
        guard state == .playing, timeshift.available else { return }
        if behindMs <= Timeshift.liveSnapMs { return timeshiftGoLive() }
        if timeshift.usesRing {
            if let entry = timeshift.entry(behind: behindMs) { reopenRing(entry, live: false) }
        }
    }

    /// Volta ao direto.
    func timeshiftGoLive() {
        guard state == .playing else { return }
        if timeshift.usesRing {
            if let entry = timeshift.liveEntry() {
                reopenRing(entry, live: true)
            } else if paused {
                togglePause()
            }
        }
    }

    /// O GoatCore volta a ler o anel a partir de [entry] (recuar, avançar, voltar ao direto, continuar
    /// depois do fim de uma ligação). O canal continua "a dar": sem a cápsula de sintonizar, nem a imagem congelada.
    fileprivate func reopenRing(_ entry: TimeshiftRing.Entry, live: Bool) {
        guard let url = timeshift.prepare(at: entry, live: live) else { return }
        DebugLog.add("Player: timeshift jump (\(live ? "live" : "behind"))")
        watchdog?.cancel()
        paused = false
        positionValid = false
        hasPicture = false
        startGoatCore(url, ring: true, atLive: live)
        resetTrackChoice()
        scheduleTrackChoice()
        // Se não voltar a dar, é como se o canal tivesse caído (volta a ligar, no direto).
        watchdog = Task { [weak self] in
            try? await Task.sleep(for: .seconds(15))
            guard !Task.isCancelled, let self, self.state == .playing, !self.positionValid else { return }
            DebugLog.add("Player: no picture after a timeshift jump")
            self.fail()
        }
    }

    /// Chegou ao fim do que lia no anel: se há onde continuar, continua (e devolve true).
    fileprivate func continueRing() -> Bool {
        guard timeshift.usesRing, let next = timeshift.entryAfterEnd() else { return false }
        reopenRing(next.entry, live: next.live)
        return true
    }

    /// O stream afinal não é TS: o gravador já largou a ligação; o GoatCore larga o anel e abre-o diretamente, sem a
    /// pausa do direto.
    fileprivate func openDirect() {
        guard attempts.indices.contains(index), let url = URL(string: attempts[index].url) else { return }
        goatCorePlayback?.stop()
        timeshiftTicker?.cancel()
        timeshift.clear()
        whenConnectionFree { [weak self] in self?.startGoatCore(url) }
    }

    /// Uma ligação de cada vez: se a do gravador da pausa do direto ainda está a fechar, espera por ela (até 3 s).
    fileprivate func whenConnectionFree(_ work: @escaping () -> Void) {
        // Uma ligação sua (sem anel): a do anel (o direto anterior, ou uma gravação) fecha primeiro. Um ficheiro do
        // disco (uma gravação a ver) não liga ao fornecedor; o segundo canal tem a sua.
        let local = attempts.indices.contains(index) && URL(string: attempts[index].url)?.isFileURL == true
        if ownsProviderConnection, !local { ChannelFeed.yieldConnection() }
        guard ownsProviderConnection, !local, timeshift.closing else { return work() }
        let attempt = index
        openTask = Task { [weak self] in
            await self?.timeshift.waitClosed()
            guard !Task.isCancelled, let self, self.index == attempt else { return }
            work()
        }
    }

    fileprivate func startTimeshiftTicker() {
        timeshiftTicker?.cancel()
        timeshiftTicker = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                self.updateTimeshift()
                try? await Task.sleep(for: .milliseconds(500))
            }
        }
    }

    /// O estado da pausa do direto, de meio em meio segundo.
    private func updateTimeshift() {
        defer { if openedLive, timeshift.atLive, speed != 1 { speed = 1 } }
        if timeshift.usesRing {
            timeshift.update(positionMs: ringPosition, paused: paused, settled: state == .playing && hasPicture && !timeshift.seeking,
                             programmeStart: programmeStart ?? { _ in nil })
        } else {
            timeshift.unavailable()
        }
    }

    /// Quanto vídeo já se mostrou desde que se começou a ler o anel: o relógio do GoatCore (que não conta as paragens à
    /// espera de dados nem os saltos do PCR).
    private var ringPosition: Int64 { goatCorePlayback?.playedMs ?? 0 }

    private static func uptimeMs() -> Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1000) }
}
