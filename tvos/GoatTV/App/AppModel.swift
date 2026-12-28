import Foundation
#if os(tvOS)
import TVServices
#endif
import GoatCore
import Network
import Observation
#if canImport(UIKit)
import UIKit
#endif

/// O estado da app: conta, listas, canal a dar, guia. Tudo no thread principal; o trabalho pesado (descarregar e
/// ler listas e guias) corre fora dele, nas funções async do GoatCore.
@MainActor
@Observable
final class AppModel {
    enum Screen: Equatable {
        case starting
        /// Primeira vez: conta GOAT ou listas só nesta TV.
        case welcome
        /// Sem conta e sem listas: o formulário da primeira lista.
        case newPlaylist
        case activation
        case loading(String)
        case player
        case noPlaylists
        case error(ErrorInfo)
    }

    struct Activation: Equatable {
        var expires: Date?
        var code: String?
        var url: String?
        var qrText: String?
        var error: String?
    }

    // MARK: Estado

    private(set) var screen: Screen = .starting
    private(set) var activation = Activation()
    private(set) var strings = Strings(language: "auto") { didSet { libraryStamp &+= 1 } }

    private(set) var playlists: [Playlist] = []
    private(set) var content: PlaylistContent? { didSet { libraryStamp &+= 1 } }
    private(set) var prefs = Prefs() { didSet { libraryStamp &+= 1 } }
    private(set) var favorites: [String: [String]] = [:] { didSet { libraryStamp &+= 1 } }
    /// O canal à espera de se escolher a lista de favoritos ("Juntar a…", com várias listas ligadas); nil fechada.
    var favoritePicker: Channel?
    /// The app closed on its own last time (CrashCapture): ask to send the report.
    var crashPrompt = false
    private(set) var recents: [String: [String]] = [:] { didSet { libraryStamp &+= 1 } }
    private(set) var unlocked: Set<String> = [] { didSet { libraryStamp &+= 1 } }
    private(set) var email: String?
    private(set) var deviceName: String?

    private(set) var current: Channel? {
        // A qualidade do HLS escolhida à mão no leitor só vale até se mudar de canal.
        didSet { if oldValue?.key != current?.key { HlsQualityControl.shared.clearPin() } }
    }
    /// O canal que se via antes (seta direita volta a ele), só se lá se ficou uns segundos.
    private(set) var previous: Channel?
    /// O grupo de onde se escolheu o canal: ↑/↓ andam dentro dele.
    var groupId = SpecialCategory.all

    /// Muda quando chega guia novo (as vistas pedem os programas de novo).
    private(set) var guideVersion = 0
    /// Muda a cada mudança de canal (a barra de informação aparece).
    private(set) var zapCount = 0

    let player = PlayerEngine()
    /// O canal no centro de controlo e no ecrã bloqueado, e os comandos do sistema (ver NowPlaying).
    let nowPlaying = NowPlaying()
    /// Parado por um comando do sistema (pausa sem a pausa do direto): "reproduzir" volta ao direto.
    var remoteStopped = false
    /// Muda quando se pede o teletexto (Canal atual → Teletexto): o ecrã do player abre-o por cima do vídeo.
    var teletextRequest = 0
    /// Pediram-se os números do canal a dar (false) ou o teste dele (true): o ecrã do player mostra-os no canto da imagem, e volta a pôr nil.
    var numbersAsked: Bool?
    /// Parar se ninguém estiver a ver (idle_stop): a fase da contagem, que o aviso e o ecrã de parado mostram.
    private(set) var idlePhase = IdleWatch.Phase.watching
    /// O canal parado para gravar um programa que já deu (o fornecedor só deixa uma ligação), até se dizer "Ver outra vez": o id dele.
    private(set) var airedHold: String?
    /// Só há uma ligação e está a ser usada: gravar já este programa que já deu (o canal pára), ou quando ninguém estiver a ver?
    fileprivate(set) var airedAsk: AiredProgramme?
    /// Os segundos que faltam no aviso "Ainda estás a ver?".
    private(set) var idleSecondsLeft = 0
    @ObservationIgnored private let idleWatch = IdleWatch()
    @ObservationIgnored private var idleTask: Task<Void, Never>?
    /// A rede gasta dados móveis (do operador ou um ponto de acesso): ver mobile_data_quality.
    @ObservationIgnored private var expensiveNetwork = false
    @ObservationIgnored private var pathMonitor: NWPathMonitor?
    /// As gravações (só com a app aberta: ver RecordingManager).
    let recordings = RecordingManager()
    /// Com uma gravação a decorrer, o que se ia fazer (outro canal, catch-up, outra lista) à espera da resposta do cartão
    /// "Estás a gravar X" (o fornecedor só deixa uma ligação).
    struct SwitchPrompt: Identifiable {
        let id = UUID()
        let title: String
        let action: () -> Void
        /// Não há gravação, mas está-se em pausa ou atrás do direto, e o que está guardado perde-se.
        var live = false
    }

    private(set) var switchPrompt: SwitchPrompt?
    /// Os leitores dos canais extra (imagem na imagem ou ecrã dividido): até três, quatro no ecrã com o principal.
    let extraPlayers = [PlayerEngine(), PlayerEngine(), PlayerEngine()]
    static let maxExtras = 3

    /// Um canal extra: a lista dele (pode ser outra), o canal, os canais por onde ↑/↓ andam e o leitor que usa (fica
    /// o mesmo enquanto ele está aberto: fechar outro não o faz voltar a abrir).
    struct SecondView {
        let content: PlaylistContent
        var channel: Channel
        let zapList: [Channel]
        let engine: Int
    }

    /// Os canais extra, pela ordem em que se abriram (o lugar 1 do ecrã é o primeiro).
    private(set) var extras: [SecondView] = []
    /// O primeiro canal extra (o iPhone só tem um, sempre em ecrã dividido).
    var second: SecondView? { extras.first }
    var secondPlayer: PlayerEngine { extraPlayers[extras.first?.engine ?? 0] }
    func player(of extra: SecondView) -> PlayerEngine { extraPlayers[extra.engine] }
    /// Os failovers de cada leitor extra que ainda faltam experimentar (ver [extraStartFailover]).
    @ObservationIgnored var extraFailovers: [Int: [FailoverStream]] = [:]

    /// A cobertura da reserva de cada lista (o subtítulo da linha "Lista de reserva", ver BackupPlaylist.swift).
    var backupCoverage: [String: BackupCoverage] = [:]
    /// O índice da última reserva procurada (partir os nomes de milhares de canais faz-se uma vez).
    @ObservationIgnored var backupMatcher: (id: String, fetchedAt: Date, matcher: ChannelMatcher)?
    /// As listas em baixo há pouco (os canais delas vão logo à reserva).
    @ObservationIgnored var providerOutage = ProviderOutage()
    /// Os failovers do canal a dar: o que está a abrir, os que faltam (pela ordem) e os que já falharam (ver [failoverFailed]).
    var failoverNow: FailoverStream?
    var failoverQueue: [FailoverStream] = []
    /// O failover que está a abrir é por a fonte da principal ter um historial mau (e não por ter falhado): sem aviso.
    @ObservationIgnored var failoverQuiet = false
    var failoversFailed: [String] = []
    /// Esses, e se foi a pessoa que os escolheu (então a fonte do canal não falhou): o caminho que a ilha mostra (ver RouteShow).
    var failoversTried: [FailoverStream] = []
    @ObservationIgnored var failoverByHand = false
    /// A ligação do canal a dar (a página Ligação, o gráfico e o aviso das paragens); medida pelo PlayerScreen.
    @ObservationIgnored let net = NetMonitor()
    /// Os avisos da app, todos no mesmo sítio (ver IslandView).
    @ObservationIgnored let island = IslandHost()
    @ObservationIgnored private var secondContents: [String: PlaylistContent] = [:]
    /// A última vista de cada lista do segundo canal (ou da reserva), para não a refazer a cada pedido.
    @ObservationIgnored private var secondViews: [String: (options: ContentView.Options, content: PlaylistContent)] = [:]
    /// A lista aberta como veio do fornecedor: o [content] é ela com as opções da lista (nomes limpos, versões juntas;
    /// ver ContentView), feitas com [shownOptions]. A cache e o índice da conta ficam com os canais como vieram.
    @ObservationIgnored private var rawContent: PlaylistContent?
    /// Modo TV Pro: as fontes de cada canal da lista única (nil fora dele; ver ProMode.swift).
    @ObservationIgnored var proSet: ProSet?
    /// As fontes do Modo TV Pro que falharam há pouco (só nesta TV).
    let proHealth = ProHealth()
    /// A fiabilidade de cada fonte (as quedas, as aberturas falhadas, o tempo a ver), só neste aparelho (ver SourceHistory).
    let sourceHistory = SourceHistory()
    /// O que se escolheu à mão em cada canal (o áudio, as legendas e a proporção), só neste aparelho (ver ChannelMemory).
    let channelMemory = ChannelMemory()
    /// A proporção da imagem do canal a dar: a escolhida à mão nele ou, sem nenhuma, a das definições.
    private(set) var channelAspect = Prefs.Aspect.fit
    /// No Modo TV Pro, a lista da fonte que falhou (o aviso "<lista> não responde").
    @ObservationIgnored var proFailedFrom: String?
    /// A fonte do Modo TV Pro que falhou, à espera de saber se outra deu no lugar dela (ver proBackupPlaying).
    @ObservationIgnored var proPendingDemote: (set: ProSet, member: PlaylistContent, channel: Channel)?
    /// Os países sem tabela que se podem escolher no Modo TV Pro, pelas listas em cache (ver [scanProCountries]).
    var proCountries: [String] = []

    /// Vê, pelos grupos das listas em cache (não descarrega nada), que países sem tabela há para o Modo TV Pro.
    func scanProCountries() {
        let members = playlists.filter { !ProLineup.isPro($0.id) }
        let open = content
        let cache = self.cache
        Task {
            let codes = await Task.detached(priority: .utility) { () -> [String] in
                var names: [String] = []
                for m in members {
                    let c = open?.playlist == m ? open : cache.load(PlaylistContent.self, key: "content-\(m.id)")
                    guard let c, c.playlist == m else { continue }
                    names += c.listed.map(\.name)
                }
                return ProLineup.countriesIn(names)
            }.value
            proCountries = codes
        }
    }

    /// As escolhas do Modo TV Pro: o país do aparelho, as tabelas, e depois os países sem tabela das listas da pessoa,
    /// pelo nome (o que está escolhido fica sempre).
    func proLineupChoices() -> [String] {
        let tables = ProLineup.lineupIds
        var others: [String] = []
        for c in proCountries + [prefs.proLineup].compactMap({ $0 }) where !tables.contains(c) && !others.contains(c) { others.append(c) }
        let all = tables + others.sorted { ProContent.lineupName($0, strings).lowercased() < ProContent.lineupName($1, strings).lowercased() }
        // O país das definições do aparelho vem primeiro (se houver canais dele).
        let home = Locale.current.region?.identifier.lowercased()
        return all.filter { $0 == home } + all.filter { $0 != home }
    }
    @ObservationIgnored private var shownOptions: ContentView.Options?

    /// O programa a ver em catch-up (nil = em direto).
    private(set) var catchup: Catchup?
    /// O início (ms desde 1970) do que se pediu ao servidor no catch-up: a posição é isto + o tempo do vídeo.
    @ObservationIgnored private var catchupBase: Int64 = 0
    @ObservationIgnored private var stalkerArchiveTask: Task<Void, Never>?
    /// Lembretes de programas que ainda vão começar (só nesta TV).
    private(set) var reminders: [Reminder] = []
    /// Quando o temporizador desliga (nil = desligado).
    private(set) var sleepAt: Date?
    /// O programa até ao fim do qual ele espera ([SleepEnd.id]); nil = os minutos que se escolheram, ou desligado.
    private(set) var sleepUntil: String?
    @ObservationIgnored private var sleepFollow: Task<Void, Never>?
    /// A última resposta de [isRadio], e para quê.
    @ObservationIgnored var radioKnown: (channel: Channel, audioOnly: Bool?, radio: Bool)?
    /// Canais desta lista com o guia trocado na conta (channelKey → canal de guia).
    private(set) var epgMappings: [String: EpgMapping] = [:]
    @ObservationIgnored private var mappingsLoadedFor: String?
    /// Logótipos do país escolhido em "Origem dos logótipos" para a lista em uso ("playlistId:país", channelKey → URL).
    private var countryLogos: (key: String, logos: [String: String])?
    /// Os países dos grupos da lista aberta (ver groupCountryCounts): não é estado da interface.
    @ObservationIgnored private var countryCountsCache: (key: String, counts: [(code: String, count: Int)])?
    @ObservationIgnored private var countryGuide: (country: String, channels: [EpgGuideChannel])?

    // MARK: Dependências

    private let backend = Backend()
    private let session = SessionStore()
    var deviceMac: String { session.deviceMac }
    private let cache = DiskCache.caches()
    @ObservationIgnored private var settings: [String: JSON] = [:]
    @ObservationIgnored private var syncedSettings: [String: JSON] = [:]
    @ObservationIgnored private var settingsRev: Int64?
    /// O `index_hash` que a conta tem de cada lista, para só enviar o índice de canais quando muda.
    @ObservationIgnored private var indexHashes: [String: String?] = [:]
    @ObservationIgnored private var indexTask: Task<Void, Never>?
    @ObservationIgnored private var accountGuide: AccountGuide?
    @ObservationIgnored private var mainGuide: XMLTVGuide?
    @ObservationIgnored private var extraGuide: XMLTVGuide?
    @ObservationIgnored private var shortEpg: [String: [EpgEntry]] = [:]
    @ObservationIgnored private var activationTask: Task<Void, Never>?
    @ObservationIgnored private var guideTask: Task<Void, Never>?
    /// Os guias que [guideTask] está a tratar (nil: acabou), e a leitura dos que estavam guardados.
    @ObservationIgnored private var guideRequest: GuideRequest?
    @ObservationIgnored private var guideReading: Task<Void, Never>?
    /// A atualização por trás da lista no ecrã (ver refreshLater), e a lista dela.
    @ObservationIgnored private var refreshTask: Task<Void, Never>?
    @ObservationIgnored private var refreshing: String?
    /// Quando se confirmou que os canais de cada lista ainda são os mesmos.
    @ObservationIgnored private var checkedAt: [String: Date] = [:]
    /// Sobe a cada lista que se manda abrir: a que ainda se lia ou descarregava já não se mostra.
    @ObservationIgnored private var listRequest = 0
    /// A lista que se escolheu ainda se está a ler do disco: no ecrã continua a anterior.
    private(set) var switching = false
    @ObservationIgnored private var watchTask: Task<Void, Never>?
    @ObservationIgnored private var saveChain: Task<Void, Never>?
    @ObservationIgnored private var playingSince = Date()
    /// Sobe ao terminar sessão: o que ainda vinha a caminho vê que já não é desta sessão e não grava nada.
    @ObservationIgnored private var sessionGeneration = 0

    /// Ficar num canal pelo menos isto para ele contar como visto (recentes, canal anterior).
    private static let watchedSeconds: Double = 5
    private static let maxRecents = 20

    var loader: PlaylistLoader {
        let s = strings
        return PlaylistLoader(
            userAgent: prefs.userAgent.isEmpty ? iptvUserAgent : prefs.userAgent,
            gunzip: { Gzip.decompress($0) },
            channelName: { s.channelName($0) }
        )
    }

    /// Muda com tudo o que decide que grupos e canais se mostram: a lista, as definições, os favoritos, os recentes e o PIN.
    @ObservationIgnored private var libraryStamp = 0
    /// Os grupos e os canais de cada grupo como se mostram, já feitos: os ecrãs pedem-nos a cada desenho, e numa lista
    /// grande são dezenas de milhares de canais.
    @ObservationIgnored private var libraryMade: (stamp: Int, library: Library, groups: [Bool: [ChannelGroup]], channels: [String: [Channel]])?

    var library: Library? {
        guard let content else { return nil }
        // Lê-se sempre tudo, mesmo quando já está feito: é assim que os ecrãs que usam isto sabem quando mudou.
        let id = content.playlist.id
        let (prefs, favorites, recents, unlocked) = (self.prefs, self.favorites[id] ?? [], self.recents[id] ?? [], self.unlocked)
        if let made = libraryMade, made.stamp == libraryStamp { return made.library }
        let library = Library(content: content, prefs: prefs, favorites: favorites, recents: recents, unlocked: unlocked)
        libraryMade = (libraryStamp, library, [:], [:])
        return library
    }

    private func groups(forGuide: Bool) -> [ChannelGroup] {
        let strings = self.strings
        guard let library else { return [] }
        if let made = libraryMade?.groups[forGuide] { return made }
        let groups = library.groups(favoritesName: strings.favorites, recentName: strings.recents, allName: strings.all,
                                    othersName: strings.others, includeLocked: !forGuide, forGuide: forGuide)
        libraryMade?.groups[forGuide] = groups
        return groups
    }

    /// Os grupos da lista de grupos: os especiais e os normais (os bloqueados aparecem com cadeado).
    var groups: [ChannelGroup] { groups(forGuide: false) }

    /// Os grupos que o guia percorre (← →): sem os escondidos nem os bloqueados.
    var guideGroups: [ChannelGroup] { groups(forGuide: true) }

    /// Todos os grupos da lista, pela ordem escolhida, incluindo os escondidos (Definições → Grupos).
    var allGroups: [ChannelGroup] {
        (library?.orderedGroups(includeHidden: true) ?? []).map {
            $0.id == PlaylistContent.others ? ChannelGroup(id: $0.id, name: strings.others) : $0
        }
    }

    func groupChannels(_ groupId: String, includeHidden: Bool) -> [Channel] {
        library?.orderedChannels(groupId, includeHidden: includeHidden) ?? []
    }

    init() {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
        backend.client = "goattv/\(version) (apple-tv)"
        backend.onSessionEnded = { [weak self] in
            Task { @MainActor in self?.sessionEnded() }
        }
        loadReminders()
        // Os nomes das línguas (para ler as faixas) montam-se uma vez, fora do ecrã: o primeiro canal já os encontra prontos.
        Task.detached(priority: .utility) { _ = Languages.code("English") }
        player.onFailed = { [weak self] in self?.explainPlaybackFailure() }
        // A memória do canal: o leitor pergunta-a ao abrir e guarda nela o que se escolhe à mão (pela lista aberta: no
        // Modo TV Pro, a lista única, seja qual for a fonte a dar).
        player.channelMemory = { [weak self] key in
            guard let self, let list = self.content?.playlist.id else { return ("", "") }
            self.channelMemory.touch(list, key)
            return (self.channelMemory.audio(list, key), self.channelMemory.text(list, key))
        }
        player.onRememberTrack = { [weak self] key, kind, memo in
            guard let self, let list = self.content?.playlist.id else { return }
            if kind == .audio { self.channelMemory.setAudio(list, key, memo) } else { self.channelMemory.setText(list, key, memo) }
        }
        // A lista principal desistiu do canal: o mesmo canal na lista de reserva (ver BackupPlaylist.swift).
        player.onSourceOpened = { [weak self] key, ok in self?.sourceHistory.recordOpen(key, ok: ok) }
        player.onSourceDrop = { [weak self] key in self?.sourceHistory.recordDrop(key) }
        player.onSourceWatched = { [weak self] key, seconds in self?.sourceHistory.recordWatched(key, seconds: seconds) }
        player.onStartFailed = { [weak self] status in self?.startFailover(status: status) ?? false }
        player.hasFailovers = { [weak self] in self?.hasFailovers() ?? false }
        player.skipMain = { [weak self] in self?.skipToBackup() ?? false }
        player.onBackupPlaying = { [weak self] in self?.backupPlaying() }
        player.onBackupFailed = { [weak self] in self?.failoverFailed() ?? false }
        // Os canais extra também passam aos failovers (como no Android).
        for (i, engine) in extraPlayers.enumerated() {
            engine.onStartFailed = { [weak self] status in self?.extraStartFailover(engine: i, status: status) ?? false }
            engine.hasFailovers = { [weak self] in self?.extraHasFailovers(engine: i) ?? false }
            engine.onBackupFailed = { [weak self] in self?.extraFailoverFailed(engine: i) ?? false }
        }
        wireRecordings()
        // Pausar o direto: guarda-se só o programa que se está a ver.
        player.programmeStart = { [weak self] wall in self?.programmeStart(at: wall) }
        player.onFormatWorked = { [weak self] format in self?.formatWorked(format) }
        player.onPlaying = { [weak self] in
            self?.playbackError = nil
            self?.playbackStatus = nil
            self?.playbackRetry = 0
            // Voltou a ligar mas ainda falta confirmar a imagem e o som: espera-se por [onRecovered].
            if self?.player.recoveryPending == false { self?.mainPlaying() }
        }
        player.onRecovered = { [weak self] in self?.mainPlaying() }
        // Catch-up que caiu a meio: pede de novo a partir de onde ia.
        player.onDropped = { [weak self] in
            guard let self, let cu = self.catchup else { return false }
            // Uma gravação do disco que chegou ao fim (ou que deixou de se ler): volta ao direto.
            if cu.recording != nil {
                self.exitCatchup()
                return true
            }
            let position = self.catchupPosition
            Task { [weak self] in
                try? await Task.sleep(for: .seconds(Double(max(1, self?.prefs.reconnectSeconds ?? 5))))
                self?.seekCatchup(position)
            }
            return true
        }
    }

    // MARK: Erros do player

    /// O erro do canal a dar (explicado como no Android) e a linha de estado ("Nova tentativa (1/3) em 5 s…").
    private(set) var playbackError: ErrorInfo?
    private(set) var playbackStatus: String?
    /// A tentativa à espera no cartão de erro (0 = não volta a tentar sozinho), para a contagem e a linha que se enche.
    private(set) var playbackRetry = 0

    /// O canal não abriu: explica porquê (pergunta ao servidor Xtream se a conta está ocupada antes de o dizer).
    private func explainPlaybackFailure() {
        // Um jogo aberto no Sports Hub passa ao canal seguinte do jogo (país e língua primeiro).
        if sportsFallback() { return }
        guard let content else { return }
        // Entre tentativas fica o cartão da anterior (não encolhe para "A ver o que se passa…" e volta a crescer).
        if playbackError == nil {
            playbackError = ErrorInfo(title: strings.r("cant_open_channel").trimmingCharacters(in: CharacterSet(charactersIn: ".")))
            playbackStatus = strings.r("analysing_error")
            playbackRetry = 0
        }
        let playlist = current.flatMap { streamSource($0)?.content.playlist } ?? content.playlist
        let loader = self.loader
        let retrying = player.state == .failed && player.willRetry && player.retries > 0 && prefs.reconnectSeconds > 0
        let retries = player.retries
        let http = player.lastHTTPStatus
        let drm = player.drmFailure
        // Respondeu, mas não se tocou: um formato que não há, ou algo que não se leu.
        let badFormat = http == nil && player.formatFailure != nil
        let unsupported = player.formatUnsupported
        let inCatchup = catchup != nil
        Task { [weak self] in
            let connections = playlist.type == .xtream ? await loader.connections(playlist) : nil
            guard let self else { return }
            let busy = playlist.type == .xtream && connections.map { $0.active >= $0.max } == true
            let limit = connections?.max ?? content.account?.maxConnections
            var info: ErrorInfo
            if let drm, !busy {
                // Cifrado sem a chave (ou Widevine): como no Android.
                info = self.strings.errDrm(drm)
            } else if inCatchup, !busy {
                info = self.strings.errCatchup
            } else if busy {
                info = self.strings.errAccountBusy(limit: limit, sure: true)
            } else if let http {
                switch http {
                case 404: info = self.strings.errChannelGone
                case 429: info = self.strings.errChannelRateLimited
                case 500...599: info = self.strings.errProviderServer(http)
                case 400...499: info = self.strings.errChannelRefused(http)
                default: info = self.strings.errCantPlay
                }
            } else if badFormat {
                info = unsupported ? self.strings.errUnsupportedFormat : self.strings.errStreamFormat(self.prefs.streamFormat)
            } else if playlist.type == .xtream {
                info = self.strings.errAccountBusy(limit: limit, sure: false)
            } else {
                info = self.strings.errChannelUnreachable
            }
            if info.detail == nil { info.detail = self.strings.technical(self.player.backendName + (http.map { " · HTTP \($0)" } ?? "")) }
            // Os failovers também não abriram: o cartão diz quais.
            if self.player.backupFailed, !self.failoversFailed.isEmpty {
                info.cause = [info.cause, self.strings.r("backup_also_failed", self.failoversFailed.joined(separator: ", "))].compactMap { $0 }.joined(separator: "\n")
            }
            guard self.player.state == .failed else { return }
            self.playbackError = info
            self.playbackStatus = retrying
                ? self.strings.r("retry_in", "\(retries)", "\(PlayerEngine.maxStartRetries)", "\(self.prefs.reconnectSeconds)")
                : nil
            self.playbackRetry = retrying ? retries : 0
        }
    }

    /// OK no erro: tenta outra vez já.
    func retryPlayback() {
        playbackError = nil
        playbackStatus = nil
        playbackRetry = 0
        player.retryNow()
    }

    /// Um canal Xtream só abriu no outro formato: fica a ser o preferido (como no Android).
    private func formatWorked(_ format: String) {
        guard content?.playlist.type == .xtream, catchup == nil, format != prefs.streamFormat else { return }
        setPref("stream_format", .string(format))
    }

    // MARK: Arranque

    // MARK: Sem conta (listas só nesta TV)

    /// A TV usa listas próprias, sem conta.
    private(set) var isLocal = UserDefaults.standard.bool(forKey: "local")
    private static let localKey = "local.config"

    /// Abre as listas guardadas nesta TV (ou o formulário da primeira).
    func startLocal() {
        isLocal = true
        UserDefaults.standard.set(true, forKey: "local")
        activationTask?.cancel()
        let raw = UserDefaults.standard.data(forKey: Self.localKey).flatMap { try? JSON.parse($0) } ?? .object([:])
        apply(Backend.parseConfig(raw))
        guard let playlist = startPlaylist() else {
            screen = .newPlaylist
            return
        }
        Task { await openList(playlist) }
    }

    /// Guarda nesta TV as listas, favoritos e definições (o mesmo formato da conta).
    private func persistLocal() {
        let json = JSON.object([
            "playlists": .array(playlists.map { p in
                var o = Backend.playlistBody(p)
                o["id"] = .string(p.id)
                return .object(o)
            }),
            "favorites": .object(favorites.mapValues { JSON.strings($0) }),
            "settings": .object(settings),
        ])
        UserDefaults.standard.set(json.encoded(), forKey: Self.localKey)
        syncedSettings = settings
    }

    /// Voltar no formulário da primeira lista: regressa às boas-vindas.
    func leaveNewPlaylist() {
        // Guardar a lista também fecha o formulário, mas ela já se está a abrir: esquecê-la aqui punha as boas-vindas
        // outra vez no arranque seguinte, sem as definições nem os favoritos mudados entretanto.
        guard screen == .newPlaylist else { return }
        isLocal = false
        UserDefaults.standard.set(false, forKey: "local")
        screen = .welcome
    }

    /// Escolhe a conta: do ecrã de boas-vindas, ou das Definições de uma TV sem conta.
    func connectAccount() {
        flushWatched()
        startActivation()
    }

    /// Voltar na ativação: regressa às listas desta TV (se as havia) ou às boas-vindas.
    func leaveActivation() {
        activationTask?.cancel()
        if isLocal, content != nil {
            screen = .player
        } else if isLocal {
            startLocal()
        } else {
            screen = .welcome
        }
    }

    /// Cria ([id] nil) ou altera uma lista: na conta, ou nesta TV. Devolve o erro a mostrar, ou nil.
    func savePlaylist(id: String?, form: PlaylistForm) async -> String? {
        if let problem = form.problem {
            // Numa Stalker o servidor é o URL do portal (como no Android: PlaylistProblem.PORTAL).
            return problem == .server && form.type == .stalker ? strings.r("missing_portal") : formProblem(problem)
        }
        let first = content == nil
        if isLocal || !hasAccount {
            let playlist = form.playlist(id: id ?? "local" + String(UUID().uuidString.prefix(12)).lowercased())
            if !isLocal {
                isLocal = true
                UserDefaults.standard.set(true, forKey: "local")
            }
            if let i = playlists.firstIndex(where: { $0.id == playlist.id }) { playlists[i] = playlist } else { playlists.append(playlist) }
            persistLocal()
            if first || id == nil || id == content?.playlist.id { open(playlist) }
            return nil
        }
        do {
            let saved = try await backend.savePlaylist(id: id, form.playlist(id: id ?? ""))
            if let i = playlists.firstIndex(where: { $0.id == saved.id }) { playlists[i] = saved } else { playlists.append(saved) }
            if first || id == nil || id == content?.playlist.id { open(saved) }
            return nil
        } catch let e as Backend.PlaylistRejected {
            return playlistError(e)
        } catch {
            return strings.saveOffline
        }
    }

    /// Apaga uma lista: da conta (em todas as TVs) ou desta TV. Devolve o erro a mostrar, ou nil.
    func deletePlaylist(_ playlist: Playlist) async -> String? {
        if !isLocal {
            do {
                try await backend.deletePlaylist(id: playlist.id)
            } catch let e as Backend.PlaylistRejected {
                return playlistError(e)
            } catch {
                return strings.saveOffline
            }
        }
        playlists.removeAll { $0.id == playlist.id }
        cache.remove("content-\(playlist.id)")
        if isLocal { persistLocal() }
        if let lineup = prefs.proLineup, proMode {
            Task { await loadPro(lineup, resume: false, quiet: true) }
        } else if content?.playlist.id == playlist.id {
            if let next = playlists.first {
                open(next)
            } else {
                player.stop()
                content = nil
                rawContent = nil
                current = nil
                clearTopShelf()
                screen = isLocal ? .newPlaylist : .noPlaylists
            }
        }
        return nil
    }

    /// Passa a ver [playlist] (a lista nova, ou a editada em uso, com os dados novos).
    private func open(_ playlist: Playlist) {
        // Modo TV Pro: a lista criada ou alterada entra na lista única, que se refaz.
        if let lineup = prefs.proLineup {
            cache.remove("content-\(playlist.id)")
            Task { await loadPro(lineup, resume: false, quiet: content != nil) }
            return
        }
        if content == nil || screen != .player { screen = .loading(playlist.name) }
        settings["last_playlist"] = .string(playlist.id)
        session.lastPlaylist = playlist.id
        saveSettings()
        cache.remove("content-\(playlist.id)")
        Task { await load(playlist, resume: true) }
    }

    private func formProblem(_ p: PlaylistForm.Problem) -> String {
        switch p {
        case .server: return strings.r("missing_server")
        case .username: return strings.r("missing_username")
        case .password: return strings.r("missing_password")
        case .url: return strings.r("missing_url")
        case .mac: return strings.r("invalid_mac")
        }
    }

    private func playlistError(_ e: Backend.PlaylistRejected) -> String {
        switch e.reason {
        case "username_required": return formProblem(.username)
        case "password_required": return formProblem(.password)
        case "m3u_required": return formProblem(.url)
        case "server_invalid": return strings.t("The server address isn't valid", "O endereço do servidor não é válido")
        case "m3u_invalid": return strings.t("The playlist address isn't valid", "O endereço da lista não é válido")
        case "epg_invalid": return strings.t("The guide address isn't valid", "O endereço do guia não é válido")
        default: return strings.saveFailed(e.status)
        }
    }

    #if DEBUG
    /// As definições com que um teste de interface começa: -UITestSettings "panel_style=solid,ui_scale=120,pin=1234,locked_groups=[demo:Movies|demo:News]".
    private static func testSettings() -> [String: JSON] {
        var settings: [String: JSON] = [:]
        for pair in (UserDefaults.standard.string(forKey: "UITestSettings") ?? "").split(separator: ",") {
            let parts = pair.split(separator: "=").map(String.init)
            guard parts.count == 2 else { continue }
            if parts[0] == "pin" {
                settings["parental_pin_sha256"] = .string(Prefs.hashPin(parts[1]))
                continue
            }
            if parts[1].hasPrefix("[") {
                settings[parts[0]] = .strings(parts[1].dropFirst().dropLast().split(separator: "|").map(String.init))
                continue
            }
            settings[parts[0]] = Bool(parts[1]).map { JSON.bool($0) } ?? Double(parts[1]).map { JSON.number($0) } ?? JSON.string(parts[1])
        }
        return settings
    }
    #endif

    func start() {
        guard screen == .starting else { return }
        if CrashCapture.crashedLastTime, let crash = CrashCapture.lastCrash {
            DebugLog.add("Last run closed unexpectedly: " + (crash.split(separator: "\n").first.map(String.init) ?? ""))
            // Os testes de interface fecham a app à força entre si: aí o cartão só tapava o ecrã.
            crashPrompt = UserDefaults.standard.string(forKey: "UITestPlaylist") == nil
        }
        startLiveConfig()
        #if DEBUG
        // Testes de interface (UITests/): começa sem conta, só com a lista de demonstração servida pelo runner.
        if let url = UserDefaults.standard.string(forKey: "UITestPlaylist") {
            func list(_ id: String, _ name: String) -> JSON { .object(["id": .string(id), "type": .string("m3u"), "name": .string(name), "url": .string(url), "epg_url": .string("")]) }
            var lists = [list("demo", "Demo")], settings = Self.testSettings()
            // (-UITestSpare 1: uma segunda lista, com os mesmos canais, a servir de reserva à primeira.)
            if UserDefaults.standard.bool(forKey: "UITestSpare") {
                lists.append(list("spare", "Spare"))
                settings["backup_playlist"] = .object(["demo": .string("spare")])
            }
            // (-UITestFavorites "lumen|orbit": já com favoritos.)
            let stars = UserDefaults.standard.string(forKey: "UITestFavorites").map { $0.split(separator: "|").map { JSON.string(String($0)) } } ?? []
            let demo = JSON.object(["playlists": .array(lists), "favorites": .object(stars.isEmpty ? [:] : ["demo": .array(stars)]), "settings": .object(settings)])
            UserDefaults.standard.set(demo.encoded(), forKey: Self.localKey)
            UserDefaults.standard.set(true, forKey: "local")
            isLocal = true
        }
        #endif
        checkForUpdate()
        if isLocal, session.load() == nil {
            startLocal()
            return
        }
        guard let saved = session.load() else {
            screen = .welcome
            return
        }
        backend.token = saved.token
        email = saved.email
        deviceName = saved.deviceName
        // Arranca já com o que ficou da última vez; a conta atualiza-se por trás.
        let savedConfig = cache.load(JSON.self, key: "config")
        DebugLog.add("Start: saved account settings \(savedConfig == nil ? "missing" : "found")")
        if let raw = savedConfig {
            apply(Backend.parseConfig(raw))
            if let playlist = startPlaylist() {
                if ProLineup.isPro(playlist.id) {
                    // Modo TV Pro: a lista única não fica em cache; refaz-se já com as listas que estão (sem esperar
                    // pela conta, como no Android). Antes, o arranque ficava no logótipo à espera da rede e depois em
                    // "A carregar" enquanto a refazia, sempre.
                    let lineup = ProLineup.lineupId(of: playlist.id)
                    Task {
                        await loadPro(lineup, resume: true)
                        await refreshAccount()
                    }
                    return
                }
                // Uma lista grande são dezenas de MB: lê-se fora da thread principal (o logótipo não para) e o tempo e
                // o tamanho ficam no registo do "Enviar relatório". A conta só se atualiza depois, para não começar uma
                // descarga da lista enquanto a cópia ainda se lê.
                let cache = self.cache
                let key = "content-\(playlist.id)"
                let generation = sessionGeneration
                Task {
                    let started = Date()
                    let raw = await Task.detached(priority: .userInitiated) { cache.load(PlaylistContent.self, key: key) }.value
                    let ms = Int(Date().timeIntervalSince(started) * 1000)
                    func mb(_ bytes: Int64?) -> String { bytes.map { String(format: "%.1f MB", Double($0) / 1_048_576) } ?? "no file" }
                    let total = await Task.detached(priority: .utility) { cache.totalSize() }.value
                    DebugLog.add("Start: saved channels \(raw.map { "\($0.channels.count)" } ?? "none") (\(mb(cache.size(key)))) read in \(ms) ms; all saved files \(mb(total))")
                    guard generation == sessionGeneration else { return }
                    if let cached = usableCache(raw, for: playlist) {
                        let ready = await prepare(cached)
                        guard generation == sessionGeneration else { return }
                        show(ready, resume: true)
                    }
                    await refreshAccount()
                }
                return
            }
        }
        Task { await refreshAccount() }
    }

    private func refreshAccount() async {
        let generation = sessionGeneration
        do {
            let renewed = try await backend.authRefresh()
            guard generation == sessionGeneration else { return }
            if let token = renewed {
                backend.token = token
                session.saveToken(token)
            }
        } catch Backend.Failure.http(let code) where code == 401 || code == 404 {
            guard generation == sessionGeneration else { return }
            DebugLog.add("Account: token refused (HTTP \(code))")
            sessionEnded()
            return
        } catch {
            // Sem rede agora: segue com o token que há.
            DebugLog.add("Account: token refresh failed: \(error)")
        }
        guard generation == sessionGeneration else { return }
        await syncConfig()
    }

    /// Lê a config da conta e reage ao que mudou (listas apagadas, alteradas ou novas; definições, favoritos).
    private func syncConfig() async {
        let generation = sessionGeneration
        do {
            // Com uma lista já no ecrã, só se lê a config se mudou (304 quando não).
            guard let config = try await backend.config(ifChanged: content != nil) else {
                if let playlist = content?.playlist, listDue { refreshLater(playlist) }
                return
            }
            guard generation == sessionGeneration else { return }
            cache.save(config.raw, as: "config")
            let previousPlaylist = content?.playlist
            let playlistsBefore = playlists
            let locksBefore = (prefs.pinHash, prefs.lockedGroups, prefs.lockedChannels)
            apply(config)
            adoptLocalProfile()
            // Listas que saíram da conta (apagadas no site, ou já não são desta TV): a cópia delas sai também.
            for gone in playlistsBefore where !playlists.contains(where: { $0.id == gone.id }) {
                cache.remove("content-\(gone.id)")
            }
            if locksBefore.0 != prefs.pinHash || locksBefore.1 != prefs.lockedGroups || locksBefore.2 != prefs.lockedChannels { locksChanged() }
            // A conta ficou sem listas para esta TV: fecha a que está aberta e mostra o aviso de conta sem listas.
            guard let playlist = startPlaylist() else {
                player.stop()
                content = nil
                rawContent = nil
                current = nil
                clearTopShelf()
                screen = .noPlaylists
                return
            }
            if previousPlaylist != playlist || content == nil {
                await load(playlist, resume: true)
            } else if ProLineup.isPro(playlist.id), playlistsBefore != playlists {
                // Modo TV Pro: mudaram as listas por trás da lista única.
                await load(playlist, resume: false, quiet: true)
            } else if listDue {
                refreshLater(playlist)
            }
        } catch Backend.Failure.http(let code) {
            guard generation == sessionGeneration else { return }
            DebugLog.add("Account: config HTTP \(code)")
            if content == nil { screen = .error(strings.errBackend(code)) }
        } catch {
            guard generation == sessionGeneration else { return }
            DebugLog.add("Account: config failed: \(error)")
            if content == nil { screen = .error(strings.errBackendOffline()) }
        }
    }

    // MARK: Mudanças da conta ao vivo

    @ObservationIgnored private var liveTask: Task<Void, Never>?

    /// Com a app à frente: espera por mudanças na conta (`/api/goattv/wait`, ver LiveWait) e relê a config logo que o
    /// site ou outra TV muda alguma coisa, sem esperar que a pessoa volte à app (como no Android). [stopLiveConfig]
    /// para (a app foi para segundo plano).
    func startLiveConfig() {
        guard liveTask == nil else { return }
        liveTask = Task { [weak self] in await self?.liveConfigLoop() }
    }

    func stopLiveConfig() {
        liveTask?.cancel()
        liveTask = nil
    }

    private func liveConfigLoop() async {
        var failures = 0
        func pause(_ ms: Int64) async { try? await Task.sleep(for: .milliseconds(ms)) }
        while !Task.isCancelled {
            let token = backend.token
            // Sem conta (só nesta TV), sem sessão, ou a config ainda não foi lida: volta a ver daqui a pouco.
            guard !isLocal, token != nil, backend.configETag != nil else {
                await pause(5_000)
                continue
            }
            let etag = backend.configETag
            let status: Int
            do {
                status = try await backend.configWait() ?? 0
            } catch {
                status = -1 // sem rede, ou o servidor não respondeu a tempo
            }
            if Task.isCancelled { return }
            if status != 204 { DebugLog.add("Account: wait \(status)") }
            switch ConfigWaitStep(status: status) {
            case .changed:
                failures = 0
                // A carregar: a config lê-se no fim.
                if case .loading = screen {} else { await syncConfig() }
                // A config não se leu agora: o servidor responderia logo outra vez.
                if backend.configETag == etag { await pause(ConfigWaitStep.retryDelayMs(failures: 1)) }
            case .again:
                failures = 0
            case .stop:
                // 404: servidor antigo, fica como antes. 401/403: até haver outra sessão.
                if status == 404 {
                    liveTask = nil
                    return
                }
                while !Task.isCancelled, backend.token == token { await pause(5_000) }
            case .retry:
                failures += 1
                await pause(ConfigWaitStep.retryDelayMs(failures: failures))
            }
        }
    }

    /// A TV estava sem conta e ligou-se uma: as definições e os favoritos daqui passam para a conta (como no
    /// Android): as definições se a conta ainda não tiver nenhumas; os favoritos nas listas da conta que são as
    /// mesmas (mesmo servidor e utilizador, ou mesmo URL) e ainda não têm. As listas em si não passam.
    @ObservationIgnored private var pendingLocalProfile: (playlists: [Playlist], favorites: [String: [String]], settings: [String: JSON])?

    private func adoptLocalProfile() {
        guard let local = pendingLocalProfile else { return }
        pendingLocalProfile = nil
        func same(_ a: Playlist, _ b: Playlist) -> Bool {
            a.type == b.type && (a.type != .m3u
                ? a.server?.lowercased() == b.server?.lowercased() && a.username == b.username
                : a.url == b.url)
        }
        var ids: [String: String] = [:]
        for lp in local.playlists { if let p = playlists.first(where: { same($0, lp) }) { ids[lp.id] = p.id } }
        func remap(_ json: JSON) -> JSON {
            var text = String(decoding: json.encoded(), as: UTF8.self)
            for (from, to) in ids { text = text.replacingOccurrences(of: "\"\(from)", with: "\"\(to)") }
            return (try? JSON.parse(Data(text.utf8))) ?? json
        }
        var moved = false
        if settings.isEmpty, !local.settings.isEmpty, let remapped = remap(.object(local.settings)).object {
            settings = remapped
            applySettings()
            saveSettings()
            moved = true
        }
        var adopted = false
        for (from, keys) in local.favorites where !keys.isEmpty {
            guard let to = ids[from], (favorites[to] ?? []).isEmpty else { continue }
            favorites[to] = keys
            adopted = true
        }
        if adopted {
            moved = true
            let body = JSON.object(favorites.mapValues { JSON.strings($0) })
            enqueueSave { [weak self] in _ = try? await self?.backend.updateProfile(["favorites": body]) }
        }
        if moved { showToast(strings.r("local_profile_moved")) }
    }

    private func apply(_ config: Backend.Config) {
        indexHashes = config.indexHashes
        playlists = config.playlists
        favorites = config.favorites
        settings = config.settings
        syncedSettings = config.settings
        settingsRev = config.settingsRev
        if let name = config.deviceName { deviceName = name }
        if let mail = config.email { email = mail }
        applySettings()
    }

    private func applySettings() {
        let oldWindow = GuideWindow(prefs)
        prefs = Prefs(settings: .object(settings))
        // Mais (ou menos) dias de guia: com uma lista aberta, volta a ler-se já com a janela nova.
        if GuideWindow(prefs) != oldWindow, content != nil { loadGuides(force: true, window: true) }
        recents = Backend.parseKeyLists(settings["recent_channels"])
        strings = Strings(language: prefs.language)
        player.reconnectSeconds = prefs.reconnectSeconds
        player.cachingMs = Prefs.Buffer.milliseconds(prefs.buffer)
        player.adaptiveBuffer = prefs.buffer == Prefs.Buffer.auto
        refreshChannelAspect()
        for engine in [player] + extraPlayers {
            engine.zapDelayMs = prefs.zapDelayMs
            engine.audioLanguage = prefs.audioLanguage
            engine.subtitleLanguage = prefs.subtitleLanguage
            engine.appLanguage = Self.isoLanguage(strings.lang)
            engine.freezeFrame = prefs.freezeFrame
            engine.preferSurround = prefs.surroundDefault
            engine.passthrough = prefs.audioPassthrough
            engine.deinterlace = prefs.deinterlace
            engine.audioDelayMs = prefs.audioDelayMs
            engine.subtitleLook = (size: prefs.subtitleSize, style: prefs.subtitleStyle, position: prefs.subtitlePosition)
            engine.audioLevel = prefs.audioLevel
            engine.audioVoices = prefs.audioVoices == "on"
            engine.picture = PictureAdjust(prefs)
            engine.upscale = prefs.upscale
            engine.autoCrop = prefs.autoCrop
            engine.hdr = prefs.hdr
        }
        // A qualidade dos HLS com várias (o leitor do canal principal também deixa escolher uma à mão).
        applyHlsPreference()
        for engine in extraPlayers {
            engine.controlsDisplay = false
            engine.ownsProviderConnection = false
            // Os canais extra só escolhem o áudio (como no Android).
            engine.subtitlesByLanguage = false
        }
        recordings.setPadding(before: prefs.recordPaddingBeforeMin, after: prefs.recordPaddingAfterMin)
        recordings.setKeepDays(prefs.recordKeepDays)
        player.afrFallback = prefs.afrFallback
        player.afrMode = prefs.afrMode
        // Pausar o direto: só no canal principal (o segundo abre o stream como sempre).
        player.timeshiftEnabled = prefs.timeshift
        Fonts.scale = CGFloat(Prefs.TextSize.scale(prefs.textSize)) * CGFloat(prefs.uiScale) / 100
        // Juntar versões, regras ou nomes da lista aberta mudaram (aqui ou noutro sítio): ela refaz-se.
        reapplyContentOptions()
    }

    /// A proporção da imagem só no canal a dar (o botão do leitor): fica na memória dele, neste aparelho. Escolher a
    /// das Definições outra vez limpa-a.
    func setChannelAspect(_ aspect: String) {
        guard let list = content?.playlist.id, let key = current?.key else { return }
        channelMemory.setAspect(list, key, aspect, global: prefs.aspect)
        refreshChannelAspect()
    }

    /// Põe no leitor a proporção do canal a dar (a dele ou, sem nenhuma, a das Definições).
    private func refreshChannelAspect() {
        var aspect = prefs.aspect
        if let list = content?.playlist.id, let key = current?.key { aspect = channelMemory.aspect(list, key, global: prefs.aspect) }
        if aspect != channelAspect { channelAspect = aspect }
        player.aspect = aspect
    }

    /// Muda uma definição da conta (nil repõe o padrão) e grava-a; vale também para as outras TVs.
    func setPref(_ key: String, _ value: JSON?) {
        setPrefs([key: value])
    }

    /// Várias definições de uma vez (ex.: o modo do AFR, que são duas chaves), numa só gravação.
    func setPrefs(_ values: [String: JSON?]) {
        for (key, value) in values {
            if let value { settings[key] = value } else { settings.removeValue(forKey: key) }
        }
        applySettings()
        saveSettings()
    }

    /// O código ISO 639-1 de uma língua da app ("pt-PT" → "pt", "zh-CN" → "zh").
    static func isoLanguage(_ lang: String) -> String? {
        let code = String(lang.split(separator: "-").first ?? "").lowercased()
        return code.isEmpty ? nil : code
    }

    // MARK: Organizar (Definições → Listas → lista)

    func isGroupHidden(_ groupId: String) -> Bool {
        guard let id = content?.playlist.id else { return false }
        return prefs.isHidden(id, groupId)
    }

    func setGroupHidden(_ groupId: String, _ hidden: Bool) {
        guard let id = content?.playlist.id else { return }
        var set = prefs.hiddenGroups
        if hidden { set.insert("\(id):\(groupId)") } else { set.remove("\(id):\(groupId)") }
        setPref("hidden_groups", .strings(set.sorted()))
    }

    // MARK: Filtro de países (Definições → Gerir grupos → Países)

    /// Os países dos grupos da lista aberta, com quantos grupos cada um (guardados até a lista mudar).
    var groupCountryCounts: [(code: String, count: Int)] {
        guard let content else { return [] }
        let key = "\(content.playlist.id):\(content.listed.count):\(content.listed.first?.name ?? "")"
        if let cached = countryCountsCache, cached.key == key { return cached.counts }
        let counts = GroupCountry.counts(content.listed.map(\.name))
        countryCountsCache = (key, counts)
        return counts
    }

    /// Os países escolhidos para a lista aberta; vazio = sem filtro.
    var groupCountries: Set<String> {
        guard let id = content?.playlist.id else { return [] }
        return Set(prefs.groupCountries[id] ?? [])
    }

    func setGroupCountry(_ code: String, _ on: Bool) {
        var set = groupCountries
        if on { set.insert(code) } else { set.remove(code) }
        saveGroupCountries(set)
    }

    /// Sem filtro: todos os países à vista.
    func clearGroupCountries() { saveGroupCountries([]) }

    private func saveGroupCountries(_ set: Set<String>) {
        guard let id = content?.playlist.id else { return }
        var map = prefs.groupCountries
        if set.isEmpty { map.removeValue(forKey: id) } else { map[id] = set.sorted() }
        setPref("group_countries", .object(map.mapValues { JSON.strings($0) }))
    }

    func isChannelHidden(_ channel: Channel) -> Bool {
        guard let id = content?.playlist.id else { return false }
        return prefs.isChannelHidden(id, channel.key)
    }

    func setChannelHidden(_ channel: Channel, _ hidden: Bool) {
        guard let id = content?.playlist.id else { return }
        var set = prefs.hiddenChannels
        if hidden { set.insert("\(id):\(channel.key)") } else { set.remove("\(id):\(channel.key)") }
        setPref("hidden_channels", .strings(set.sorted()))
    }

    /// Guia XMLTV extra de uma lista (para os canais que o guia dela não tem); nil tira-o.
    func setExtraEpg(_ playlistId: String, _ url: String?) {
        let clean = url?.trimmingCharacters(in: .whitespacesAndNewlines)
        var map = prefs.extraEpg
        if let clean, clean.hasPrefix("http://") || clean.hasPrefix("https://") { map[playlistId] = clean } else { map.removeValue(forKey: playlistId) }
        setPref("extra_epg", .object(map.mapValues { JSON.string($0) }))
        if content?.playlist.id == playlistId { loadGuides(force: true) }
    }

    /// "Juntar versões do mesmo canal" na lista [playlistId] (ver ContentView).
    func setMergeVariants(_ playlistId: String, _ on: Bool) {
        var set = prefs.mergeVariants
        if on { set.insert(playlistId) } else { set.remove(playlistId) }
        setPref("merge_variants", .object(Dictionary(uniqueKeysWithValues: set.map { ($0, JSON.bool(true)) })))
    }

    /// O nome de [channel] escolhido à mão na lista aberta, ou nil (o da lista, com as regras dela).
    func channelNameChoice(_ channel: Channel) -> String? {
        guard let id = content?.playlist.id else { return nil }
        return prefs.channelNames["\(id):\(channel.key)"]
    }

    /// Muda o nome de [channel] na lista aberta; vazio (ou nil) volta ao da lista.
    func setChannelName(_ channel: Channel, _ name: String?) {
        guard let id = content?.playlist.id else { return }
        var map = prefs.channelNames
        let key = "\(id):\(channel.key)"
        if let clean = name?.trimmingCharacters(in: .whitespacesAndNewlines), !clean.isEmpty { map[key] = clean } else { map.removeValue(forKey: key) }
        setPref("channel_names", .object(map.mapValues { JSON.string($0) }))
    }

    /// Volta a descarregar os canais da lista em uso.
    func reloadPlaylist() {
        guard let playlist = content?.playlist else { return }
        Task { await load(playlist, resume: false, quiet: true) }
    }

    /// Volta a descarregar o guia.
    func refreshEpg() {
        shortEpg = [:]
        loadGuides(force: true)
        showToast(strings.t("Updating the TV guide…", "A atualizar o guia…"))
    }

    // MARK: Botões laterais

    /// Os botões laterais (Definições → Aspeto → Botões laterais) que esta app sabe fazer: "Ligação" e "Guardar
    /// imagem" só existem no Android (escolhidos lá, aqui não aparecem na coluna).
    static let sideButtonsAndroidOnly: Set<String> = ["save_picture"]
    static let sideButtonsMax = 4

    var sideButtons: [String] { prefs.sideButtons.filter { !Self.sideButtonsAndroidOnly.contains($0) } }

    /// Botão "Abrir um grupo" de outra lista: (lista, grupo) a abrir quando ela estiver no ecrã.
    @ObservationIgnored var pendingSideGroup: (playlist: String, group: String)?

    /// Grava os botões laterais, de cima para baixo (sem repetidos, até [sideButtonsMax]); vazio tira a definição.
    func setSideButtons(_ actions: [String]) {
        var seen = Set<String>()
        let clean = actions.filter { seen.insert($0).inserted }.prefix(Self.sideButtonsMax)
        setPref("side_buttons", clean.isEmpty ? nil : .array(clean.map { JSON.string($0) }))
    }

    /// "Bloquear outra vez": os grupos desbloqueados com o PIN (e as Definições) voltam a pedi-lo.
    func lockAgain() {
        lockAll()
        showToast(strings.r("side_locked_again"), .done)
    }

    // MARK: Controlo parental

    @ObservationIgnored private var settingsUnlocked = false

    /// Tudo o que se desbloqueou volta a pedir o PIN.
    private func lockAll() {
        if !unlocked.isEmpty { unlocked = [] }
        settingsUnlocked = false
    }

    /// Ninguém esteve cá: ao fim de [relockAfter] sem a app à vista (a TV em repouso de um dia para o outro), ou quando ela parou sozinha. "Até a app fechar"
    /// podiam ser dias. O que estiver aberto por trás de um PIN fecha-se ([relocks]).
    private func relock() {
        guard prefs.pinHash != nil else { return }
        lockAll()
        relocks += 1
    }

    /// Quantas vezes isso aconteceu.
    private(set) var relocks = 0

    private static let relockAfter: Duration = {
        #if DEBUG
        // ("-RelockSeconds 3": um teste não espera dez minutos.)
        if let seconds = UserDefaults.standard.string(forKey: "RelockSeconds").flatMap(Double.init) { return .seconds(seconds) }
        #endif
        return .seconds(600)
    }()

    /// Desde quando a app não está à vista, e se nessa altura havia um canal a dar. (Este relógio também anda com o aparelho a dormir.)
    @ObservationIgnored private var hiddenAt: ContinuousClock.Instant?
    @ObservationIgnored private var hiddenPlaying = false

    /// Volta a dar [channel], que estava a dar antes de a app parar. Se entretanto ele pede o PIN, fica no lugar dele o primeiro que não o pede, com o teclado
    /// por cima.
    private func reopen(_ channel: Channel) {
        guard let library, library.asksPin(channel) else { return play(channel, remember: false) }
        let group = groupFor(channel)
        openFree(library)
        channelPin = ChannelPinRequest(channel: channel, group: group)
    }

    /// O primeiro canal que se pode abrir sem PIN. Com todos bloqueados não fica nenhum. false: não há.
    @discardableResult
    private func openFree(_ library: Library) -> Bool {
        guard let open = channels(in: SpecialCategory.all).first(where: { !library.isBlocked($0) }) ?? content?.channels.first(where: { !library.isBlocked($0) }) else {
            player.stop()
            catchup = nil
            current = nil
            return false
        }
        play(open, from: SpecialCategory.all, remember: false)
        return true
    }

    /// As tentativas erradas contam em todos os sítios que pedem o PIN, e continuam depois de fechar a app.
    @ObservationIgnored private var pinAttempts = PinAttempts(
        failures: UserDefaults.standard.integer(forKey: "pin.failures"),
        lastFailureAt: Int64(UserDefaults.standard.double(forKey: "pin.last_failure_at"))
    )

    private func savePinAttempts() {
        UserDefaults.standard.set(pinAttempts.failures, forKey: "pin.failures")
        UserDefaults.standard.set(Double(pinAttempts.lastFailureAt), forKey: "pin.last_failure_at")
    }

    func checkPin(_ pin: String) -> Bool {
        guard let hash = prefs.pinHash else { return true }
        let accepted = pinAttempts.check(now: nowMs(), correct: Prefs.hashPin(pin) == hash)
        savePinAttempts()
        return accepted
    }

    /// Quanto falta para se poder tentar o PIN outra vez, para mostrar; nil se já se pode.
    func pinWaitMessage() -> String? {
        let wait = pinAttempts.waitMs(now: nowMs())
        savePinAttempts()
        guard wait > 0 else { return nil }
        return strings.r("pin_wait", wait < 60_000 ? "\((wait + 999) / 1000) s" : "\((wait + 59_999) / 60_000) min")
    }

    /// O que dizer quando o PIN não entrou.
    func pinRejected() -> String { pinWaitMessage() ?? strings.r("wrong_pin") }

    /// Terminar sessão pede o PIN, quando há um (é por aí que se saía para as listas desta TV sem ele).
    var signOutNeedsPin: Bool { prefs.pinHash != nil }

    var settingsNeedPin: Bool { prefs.settingsPin && prefs.pinHash != nil && !settingsUnlocked }

    func unlockSettings(_ pin: String) -> Bool {
        guard checkPin(pin) else { return false }
        settingsUnlocked = true
        return true
    }

    func isGroupLocked(_ groupId: String) -> Bool { library?.isGroupLocked(groupId) ?? false }

    /// O grupo em que uma lista pode abrir: [groupId] ou, se ele voltou a pedir o PIN ("Bloquear outra vez", ou bloqueado agora nas Definições), "Todos".
    func openGroup(_ groupId: String) -> String { isGroupLocked(groupId) ? SpecialCategory.all : groupId }

    /// O grupo que uma lista com os grupos por cima mostra (iPhone e iPad): [wanted], ou o que está em uso. Pode não estar à vista (ex.: "Todos" escondido) ou
    /// pedir o PIN: fica o do canal a dar, "Todos", ou o primeiro que se possa ver.
    func shownGroup(_ wanted: String?) -> String {
        let groups = self.groups
        for id in [wanted ?? groupId, current?.categoryId, SpecialCategory.all] {
            if let id, groups.contains(where: { $0.id == id }), !isGroupLocked(id) { return id }
        }
        return groups.first { !isGroupLocked($0.id) }?.id ?? SpecialCategory.all
    }

    func isGroupLockable(_ groupId: String) -> Bool {
        guard let id = content?.playlist.id else { return false }
        return prefs.isLocked(id, groupId)
    }

    /// Confere o PIN; se estiver certo, o grupo fica desbloqueado até a app fechar.
    func unlockGroup(_ groupId: String, pin: String) -> Bool {
        guard let id = content?.playlist.id, prefs.pinHash != nil, checkPin(pin) else { return false }
        unlocked.insert("\(id):\(groupId)")
        return true
    }

    /// Define (ou tira, com nil) o PIN. Sem PIN não há grupos bloqueados.
    func setPin(_ pin: String?) {
        settings["parental_pin_sha256"] = pin.map { .string(Prefs.hashPin($0)) }
        if pin == nil {
            settings.removeValue(forKey: "parental_pin_sha256")
            settings["locked_groups"] = .array([])
            settings["locked_channels"] = .array([])
        }
        unlocked = []
        pinAttempts.reset()
        savePinAttempts()
        applySettings()
        saveSettings()
        locksChanged()
    }

    func toggleGroupLock(_ groupId: String) {
        guard let id = content?.playlist.id else { return }
        var set = prefs.lockedGroups
        let key = "\(id):\(groupId)"
        if set.contains(key) { set.remove(key) } else { set.insert(key) }
        setPref("locked_groups", .strings(set.sorted()))
        locksChanged()
    }

    /// O que pede o PIN mudou: a Top Shelf não mostra esses canais, nem eles entram na lista única do Modo TV Pro.
    private func locksChanged() {
        updateTopShelf()
        if let lineup = prefs.proLineup, proMode { Task { await loadPro(lineup, resume: false, quiet: true) } }
    }

    // MARK: Canais com PIN (como no Android: ficam na lista, e abrir pede o PIN)

    /// Um canal à espera do PIN: para o abrir, ou ([removeLock]) para lhe tirar o PIN. O ecrã mostra o teclado.
    struct ChannelPinRequest: Equatable {
        let id = UUID()
        let channel: Channel
        let group: String?
        var removeLock = false
        /// A lista do canal, se não for a aberta.
        var playlistId: String?
        /// O que fazer com o PIN certo, se não for abri-lo no principal: um canal extra, um programa que já deu, gravar.
        var then: (@MainActor () -> Void)?

        static func == (a: ChannelPinRequest, b: ChannelPinRequest) -> Bool { a.id == b.id }
    }

    var channelPin: ChannelPinRequest?

    /// O canal está marcado para pedir o PIN (a definição, com ou sem PIN dado nesta sessão).
    func isChannelLockedSetting(_ channel: Channel) -> Bool {
        guard let id = content?.playlist.id else { return false }
        return prefs.isChannelMarkedLocked(id, channel.key)
    }

    /// O canal pede o PIN para abrir: o cadeado nas linhas das listas (sem PIN posto, o bloqueio não está ativo).
    func hasPadlock(_ channel: Channel) -> Bool {
        guard let id = content?.playlist.id else { return false }
        return prefs.isChannelLocked(id, channel.key)
    }

    /// Com "Juntar versões", as outras cópias do canal (SD, HD…) vão com ele.
    func toggleChannelLock(_ channel: Channel) {
        guard let content else { return }
        setPref("locked_channels", .strings(prefs.togglingLock(content.playlist.id, channel.key, copies: content.variants[channel.key] ?? []).sorted()))
        locksChanged()
    }

    /// Os canais desta lista que pedem o PIN, pela ordem da lista (Controlo parental → Canais bloqueados).
    func lockedChannels() -> [Channel] {
        guard let content else { return [] }
        var seen = Set<String>()
        return content.channels.filter { prefs.isChannelMarkedLocked(content.playlist.id, $0.key) && seen.insert($0.key).inserted }
    }

    func askToRemoveLock(_ channel: Channel) {
        channelPin = ChannelPinRequest(channel: channel, group: nil, removeLock: true)
    }

    /// O PIN para o pedido em [channelPin]: certo, abre o canal (desbloqueado até a app fechar) ou tira-lhe o PIN.
    func unlockChannel(_ pin: String, for asked: ChannelPinRequest? = nil) -> Bool {
        guard let request = asked ?? channelPin, let id = request.playlistId ?? content?.playlist.id,
              prefs.pinHash != nil, checkPin(pin) else { return false }
        channelPin = nil
        if request.removeLock {
            if isChannelLockedSetting(request.channel) { toggleChannelLock(request.channel) }
        } else {
            unlocked.insert(Library.channelUnlockKey(id, request.channel.key))
            if let then = request.then { then() } else { play(request.channel, from: request.group) }
        }
        return true
    }

    /// [channel] (da lista aberta, e que não é o que está a dar) pede o PIN: pergunta-o, e com o certo faz [then].
    /// true = há que esperar por ele.
    private func asksPin(_ channel: Channel, _ then: @escaping @MainActor () -> Void) -> Bool {
        guard current?.key != channel.key, library?.asksPin(channel) == true else { return false }
        channelPin = ChannelPinRequest(channel: channel, group: nil, then: then)
        return true
    }

    /// A largura de um painel (dp do Android a dobrar, com a escala da interface).
    func panelPoints(_ dp: Int) -> CGFloat {
        CGFloat(dp) * 2 * CGFloat(prefs.uiScale) / 100
    }

    var appVersion: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
    }

    /// O canal mudou aqui depois do que a conta diz (a gravação não chegou, ou a config é antiga): vale o daqui.
    private func adoptNewerLastChannel() {
        guard session.lastAt > Int64(settings["last_channel_at"]?.int ?? 0),
              let playlistId = session.lastPlaylist, let channelKey = session.lastChannel else { return }
        settings["last_playlist"] = .string(playlistId)
        settings["last_channel"] = .string(channelKey)
        settings["last_channel_at"] = .number(Double(session.lastAt))
        saveSettings()
    }

    private func startPlaylist() -> Playlist? {
        adoptNewerLastChannel()
        if let lineup = prefs.proLineup, !playlists.isEmpty, pendingOpen.map({ ProLineup.isPro($0.playlist) }) ?? true {
            // Modo TV Pro: abre sempre a lista única (as listas da pessoa ficam por trás dela).
            return ProContent.playlist(lineup, strings)
        }
        // A deste aparelho: ver uma coisa no telemóvel não muda onde a TV abre (nem o contrário).
        let lastId = pendingOpen?.playlist ?? session.lastPlaylist ?? settings["last_playlist"]?.text
        return playlists.first { $0.id == lastId } ?? playlists.first
    }

    /// Os canais guardados de [playlist], ou nil (e o porquê no registo, que vai no "Enviar relatório": abrir a app
    /// sem eles mostra "A carregar" enquanto a lista se descarrega toda). Lêem-se fora da thread principal: numa lista
    /// grande são dezenas de milhares.
    private func cachedContent(for playlist: Playlist) async -> PlaylistContent? {
        let cache = self.cache
        let raw = await Task.detached(priority: .userInitiated) { cache.load(PlaylistContent.self, key: "content-\(playlist.id)") }.value
        return usableCache(raw, for: playlist)
    }

    /// Uma lista pronta a pôr no ecrã: como veio, e como se mostra com [options] (ver ContentView).
    private struct ReadyList {
        let raw: PlaylistContent
        let options: ContentView.Options
        let content: PlaylistContent
    }

    /// Arruma [raw] para o ecrã, fora da thread principal: limpar os nomes e juntar as versões de uma lista grande demora.
    private func prepare(_ raw: PlaylistContent) async -> ReadyList {
        let options = ContentView.options(prefs, playlistId: raw.playlist.id)
        if options.none { return ReadyList(raw: raw, options: options, content: raw) }
        let content = await Task.detached(priority: Task.currentPriority) { ContentView.apply(raw, options) }.value
        return ReadyList(raw: raw, options: options, content: content)
    }

    /// [loaded] (a cópia lida do disco) se ainda serve para [playlist].
    private func usableCache(_ loaded: PlaylistContent?, for playlist: Playlist) -> PlaylistContent? {
        let key = "content-\(playlist.id)"
        guard let cached = loaded else {
            // Sem ficheiro: o tvOS pode limpar a pasta Caches (pouco espaço) ou a lista nunca chegou a gravar-se.
            DebugLog.add("Cache: no saved channels (\(cache.exists(key) ? "file unreadable" : "no file"))")
            return nil
        }
        if cached.playlist == playlist { return cached }
        // Só mudou o nome (na conta ou noutra TV): os canais são os mesmos, não é preciso descarregá-los de novo.
        var renamed = cached.playlist
        renamed.name = playlist.name
        if renamed == playlist {
            return PlaylistContent(playlist: playlist, categories: cached.categories, channels: cached.channels,
                                   account: cached.account, guideUrl: cached.guideUrl, fetchedAt: cached.fetchedAt)
        }
        let changed = Self.changedFields(cached.playlist, playlist)
        DebugLog.add("Cache: saved channels are for another version of the playlist (changed: \(changed.joined(separator: ", ")))")
        return nil
    }

    /// Os nomes (não os valores) dos campos que mudaram entre duas versões de uma lista.
    private static func changedFields(_ a: Playlist, _ b: Playlist) -> [String] {
        var out: [String] = []
        if a.type != b.type { out.append("type") }
        if a.server != b.server { out.append("server") }
        if a.username != b.username { out.append("username") }
        if a.password != b.password { out.append("password") }
        if a.url != b.url { out.append("url") }
        if a.epgUrl != b.epgUrl { out.append("epgUrl") }
        if a.serial != b.serial || a.deviceId != b.deviceId || a.deviceId2 != b.deviceId2 || a.signature != b.signature {
            out.append("stalker")
        }
        return out.isEmpty ? ["unknown"] : out
    }

    private func isDue(_ hours: Int, since date: Date?) -> Bool {
        guard let date else { return true }
        if hours <= 0 { return Date().timeIntervalSince(date) > 3600 }
        return Date().timeIntervalSince(date) >= Double(hours) * 3600
    }

    /// A lista no ecrã está na hora de se atualizar?
    private var listDue: Bool {
        guard let content else { return true }
        return isDue(prefs.playlistRefreshHours, since: max(content.fetchedAt, checkedAt[content.playlist.id] ?? .distantPast))
    }

    // MARK: Ativação

    private func startActivation() {
        screen = .activation
        activation = Activation()
        activationTask?.cancel()
        activationTask = Task { await runActivation() }
    }

    private func runActivation() async {
        while !Task.isCancelled {
            let start: Backend.DeviceStart
            do {
                start = try await backend.deviceStart(deviceName: Self.deviceLabel())
            } catch Backend.Failure.http(let code) {
                activation.error = strings.activateServerError(code)
                try? await Task.sleep(for: .seconds(code == 429 ? 30 : 10))
                continue
            } catch is CancellationError {
                return
            } catch {
                activation.error = strings.activateOffline
                try? await Task.sleep(for: .seconds(5))
                continue
            }
            activation = Activation(
                expires: Date().addingTimeInterval(Double(start.expiresIn)),
                code: start.code,
                url: start.verificationURL.replacingOccurrences(of: "https://", with: "").replacingOccurrences(of: "http://", with: ""),
                qrText: start.verificationURLComplete ?? start.verificationURL,
                error: nil
            )
            let expires = Date().addingTimeInterval(Double(start.expiresIn))
            var interval = Double(start.interval)
            // Pergunta de tantos em tantos segundos até aprovar ou expirar; ao expirar, pede código novo.
            poll: while Date() < expires, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(interval))
                guard let result = try? await backend.devicePoll(secret: start.deviceSecret) else { continue }
                switch result {
                case .approved(let approval):
                    approved(approval)
                    return
                case .expired:
                    break poll
                case .slowDown:
                    interval += 5
                case .pending:
                    break
                }
            }
        }
    }

    private func approved(_ a: Backend.Approval) {
        if isLocal { pendingLocalProfile = (playlists, favorites, settings) }
        isLocal = false
        UserDefaults.standard.set(false, forKey: "local")
        session.save(.init(token: a.token, userId: a.userId, email: a.email, deviceId: a.deviceId, deviceName: a.deviceName))
        backend.token = a.token
        email = a.email
        deviceName = a.deviceName
        screen = .loading("")
        Task { await refreshAccount() }
    }

    /// O nome desta TV na conta (aparece em thegoat.systems → Dispositivos).
    static func deviceLabel() -> String {
        let name = UIDevice.current.name
        return name.isEmpty ? "Apple TV" : name
    }

    private func sessionEnded() {
        guard screen != .activation else { return }
        endSession(message: strings.sessionEnded)
    }

    /// "Terminar sessão" pedido pela pessoa: avisa o servidor (que apaga esta TV da conta) e apaga a sessão local.
    /// Quando a sessão acaba sozinha (401, 404, TV desligada no site) não se avisa: ver [sessionEnded].
    func signOut() {
        // O token antes de a sessão local ser apagada. Fora da sessão e do modelo, sem esperar: a sessão local
        // acaba já, responda o servidor o que responder.
        if let token = backend.token {
            let backend = backend
            Task.detached { await backend.logout(token: token) }
        }
        endSession()
    }

    private func endSession(message: String? = nil) {
        sessionGeneration &+= 1
        guideTask?.cancel()
        guideRequest = nil
        stopRefreshing()
        checkedAt = [:]
        indexTask?.cancel()
        watchTask?.cancel()
        player.stop()
        session.clear()
        cache.clear()
        clearTopShelf()
        backend.token = nil
        content = nil
        rawContent = nil
        current = nil
        previous = nil
        unlocked = []
        playlists = []
        favorites = [:]
        settings = [:]
        syncedSettings = [:]
        accountGuide = nil
        mainGuide = nil
        extraGuide = nil
        shortEpg = [:]
        epgMappings = [:]
        mappingsLoadedFor = nil
        screen = .welcome
        if let message { showToast(message, .warning) }
    }

    func retry() {
        // Sem conta não há sessão para renovar: o servidor recusava-a e a app voltava às boas-vindas.
        if !hasAccount {
            guard let playlist = startPlaylist() else {
                screen = .newPlaylist
                return
            }
            Task { await load(playlist, resume: true) }
            return
        }
        screen = content == nil ? .loading("") : .player
        Task { await refreshAccount() }
    }

    // MARK: Listas

    /// Abre [playlist]. Com o Modo TV Pro ligado, só [leavePro] (a pessoa escolheu "Usar esta lista") o desliga; as
    /// outras vezes a lista única refaz-se.
    func switchPlaylist(_ playlist: Playlist, leavePro: Bool = false) {
        if prefs.proLineup != nil, !ProLineup.isPro(playlist.id) {
            guard leavePro else { return reloadPlaylist() }
            setPref("pro_lineup", nil)
        }
        guard playlist.id != content?.playlist.id else { return }
        // Outra lista abre outro canal: com uma gravação a decorrer, pergunta primeiro.
        if guardRecording(nil, { [weak self] in self?.switchPlaylistNow(playlist) }) { return }
        switchPlaylistNow(playlist)
    }

    private func switchPlaylistNow(_ playlist: Playlist) {
        // A lista única não é a "última lista": desligar o Modo TV Pro volta à última da pessoa.
        if !ProLineup.isPro(playlist.id) {
            settings["last_playlist"] = .string(playlist.id)
            session.lastPlaylist = playlist.id
            saveSettings()
        }
        switching = true
        Task { await openList(playlist) }
    }

    /// Abre [playlist]: a cópia guardada, logo, ou descarregada se não há nenhuma que sirva.
    private func openList(_ playlist: Playlist) async {
        listRequest += 1
        let request = listRequest
        let generation = sessionGeneration
        stopRefreshing()
        var ready: ReadyList?
        if let cached = await cachedContent(for: playlist) { ready = await prepare(cached) }
        // Entretanto escolheu-se outra lista, ou terminou a sessão.
        guard request == listRequest else { return }
        switching = false
        guard generation == sessionGeneration else { return }
        guard let ready else { return await load(playlist, resume: true) }
        show(ready, resume: true)
        if listDue { refreshLater(playlist) }
    }

    /// Volta a descarregar a lista no ecrã, por trás e sem pressa: só depois de o canal estar a dar há um bocado, e com
    /// prioridade baixa. Uma lista grande são segundos de trabalho, e quase sempre vem igual.
    private func refreshLater(_ playlist: Playlist) {
        if refreshing == playlist.id { return }
        stopRefreshing()
        refreshing = playlist.id
        refreshTask = Task(priority: .utility) { [weak self] in
            try? await Task.sleep(for: Calm.settle)
            guard !Task.isCancelled, let self else { return }
            if self.content?.playlist.id == playlist.id { await self.load(playlist, resume: true, quiet: true) }
            if !Task.isCancelled { self.refreshing = nil }
        }
    }

    private func stopRefreshing() {
        refreshTask?.cancel()
        refreshTask = nil
        refreshing = nil
    }

    /// Descarrega a lista. [quiet]: já há canais no ecrã, só se trocam quando chegar a nova.
    private func load(_ playlist: Playlist, resume: Bool, quiet: Bool = false) async {
        if ProLineup.isPro(playlist.id) {
            return await loadPro(ProLineup.lineupId(of: playlist.id), resume: resume, quiet: quiet, fresh: quiet)
        }
        let generation = sessionGeneration
        if !quiet {
            listRequest += 1
            switching = false
        }
        let request = listRequest
        /// Já não é para pôr no ecrã: terminou a sessão, ou entretanto abriu-se outra lista.
        func stale() -> Bool {
            generation != sessionGeneration || (quiet ? content != nil && content?.playlist.id != playlist.id : request != listRequest)
        }
        if !quiet || content == nil { screen = .loading(playlist.name) }
        DebugLog.add("Playlist \(playlist.type.rawValue) loading\(quiet ? " (quiet)" : "")")
        do {
            let loaded = try await loader.load(playlist)
            guard !stale() else { return }
            DebugLog.add("Playlist loaded: \(loaded.categories.count) groups, \(loaded.channels.count) channels")
            if loaded.channels.isEmpty {
                if content == nil || !quiet { screen = .error(strings.errPlaylistEmpty(playlist.name)) }
                return
            }
            // Veio igual ao que já está no ecrã (é o costume): não se grava, não se troca e não se manda nada.
            let known = quiet && content?.playlist.id == playlist.id ? rawContent : nil
            let cache = self.cache
            let key = "content-\(playlist.id)"
            let (same, stored) = await Task.detached(priority: Task.currentPriority) { () -> (Bool, Bool) in
                let same = known.map { loaded.isSame(as: $0) } ?? false
                if same, cache.exists(key) {
                    cache.touch(key)
                    return (true, true)
                }
                return (same, cache.save(loaded, as: key))
            }.value
            if !stored { DebugLog.add("Cache: couldn't save \(loaded.channels.count) channels (the next start downloads them again)") }
            guard !stale() else { return }
            checkedAt[playlist.id] = Date()
            if same {
                DebugLog.add("Playlist: same as the saved one")
                return
            }
            let ready = await prepare(loaded)
            guard !stale() else { return }
            show(ready, resume: resume && !(quiet && content?.playlist.id == playlist.id), fresh: true)
        } catch is CancellationError {
            return
        } catch {
            guard !stale() else { return }
            DebugLog.add("Playlist failed: \(error)")
            if content == nil || !quiet { screen = .error(strings.explainPlaylistError(playlist.name, error)) }
        }
    }

    /// Modo TV Pro: abre a lista única da tabela [lineupId], feita com as listas da pessoa (as da cache, as outras
    /// descarregadas; com [fresh], todas descarregadas de novo, e a cache só se a descarga falhar).
    private func loadPro(_ lineupId: String, resume: Bool, quiet: Bool = false, fresh: Bool = false) async {
        let generation = sessionGeneration
        let target = ProContent.playlist(lineupId, strings)
        if !quiet || content == nil { screen = .loading(target.name) }
        let members = playlists.filter { !prefs.proSkip.contains($0.id) && !ProLineup.isPro($0.id) }
        var cached: [PlaylistContent?] = []
        for m in members { cached.append(await cachedContent(for: m)) }
        guard generation == sessionGeneration else { return }
        let loader = self.loader
        DebugLog.add("Pro: building \(lineupId) from \(members.count) playlists\(fresh ? " (fresh)" : "")")
        let results: [(content: PlaylistContent?, downloaded: Bool)] = await withTaskGroup(of: (Int, PlaylistContent?, Bool).self) { group in
            for (i, (m, old)) in zip(members, cached).enumerated() {
                if let old, !fresh {
                    group.addTask { (i, Optional(old), false) }
                } else {
                    group.addTask {
                        if let c = try? await loader.load(m), !c.channels.isEmpty { return (i, Optional(c), true) }
                        return (i, old, false)
                    }
                }
            }
            var out = [(content: PlaylistContent?, downloaded: Bool)](repeating: (nil, false), count: members.count)
            for await (i, c, d) in group { out[i] = (c, d) }
            return out
        }
        guard generation == sessionGeneration else { return }
        let cache = self.cache
        let downloaded = results.filter(\.downloaded).compactMap(\.content)
        await Task.detached(priority: Task.currentPriority) {
            for c in downloaded { cache.save(c, as: "content-\(c.playlist.id)") }
        }.value
        let ok = results.compactMap { $0.content }
        guard !ok.isEmpty else {
            if content == nil || !quiet { screen = .error(strings.errPlaylistEmpty(target.name)) }
            return
        }
        // Cada lista com as opções dela (nomes limpos, versões juntas), como apareceria sozinha, e sem os canais que pedem o PIN.
        var viewed: [PlaylistContent] = []
        for c in ok { viewed.append(await prepare(c).content.withoutLocked(prefs)) }
        let lists = viewed
        let result = await Task.detached(priority: .userInitiated) { ProLineup.build(lineupId, members: lists) }.value
        guard generation == sessionGeneration, prefs.proLineup == lineupId else { return }
        if !result.nearMisses.isEmpty { DebugLog.add("Pro: in More channels, close to the table: " + result.nearMisses.prefix(60).joined(separator: " | ")) }
        let built = ProContent.build(lineupId, members: lists, result: result, health: proHealth, history: sourceHistory, strings: strings)
        DebugLog.add("Pro: \(built.content.channels.count) channels in \(built.content.categories.count) groups")
        if built.content.channels.isEmpty {
            if content == nil || !quiet { screen = .error(strings.errPlaylistEmpty(target.name)) }
            return
        }
        let ready = await prepare(built.content)
        guard generation == sessionGeneration, prefs.proLineup == lineupId else { return }
        proSet = built.set
        show(ready, resume: resume && !(quiet && content?.playlist.id == target.id))
    }

    /// Modo TV Pro: liga com a tabela [lineup] ("pt": abre a lista única) ou desliga (nil: volta à última lista da pessoa).
    func setProLineup(_ lineup: String?) {
        guard prefs.proLineup != lineup else { return }
        setPref("pro_lineup", lineup.map { JSON.string($0) })
        if let lineup {
            switchPlaylistNow(ProContent.playlist(lineup, strings))
        } else if let playlist = startPlaylist() {
            switchPlaylistNow(playlist)
        }
    }

    /// A lista [playlistId] entra ([on]) ou não na lista única do Modo TV Pro; com ele ligado, a lista única refaz-se.
    func setProMember(_ playlistId: String, _ on: Bool) {
        var skip = prefs.proSkip
        guard skip.contains(playlistId) == on else { return }
        if on { skip.remove(playlistId) } else { skip.insert(playlistId) }
        setPref("pro_skip", .array(skip.sorted().map { JSON.string($0) }))
        if let lineup = prefs.proLineup, proMode { Task { await loadPro(lineup, resume: false, quiet: true) } }
    }

    /// Manda à conta o índice de grupos e canais (para o site o poder organizar), se for diferente do que ela tem. Só se
    /// faz com canais acabados de descarregar ([fresh]), ou se a conta não tem nenhum: numa lista de dezenas de milhares de
    /// canais são segundos de contas e megabytes. Corre por trás; sem rede ou com erro, tenta-se na próxima carga.
    private func uploadIndex(_ content: PlaylistContent, fresh: Bool) {
        let id = content.playlist.id
        guard !isLocal, UserDefaults.standard.string(forKey: "UITestPlaylist") == nil, let known = indexHashes[id],
              fresh || known == nil else { return }
        indexTask?.cancel()
        let backend = backend
        let sent = SentIndexes.of(id)
        indexTask = Task(priority: .utility) { [weak self] in
            if !fresh { try? await Task.sleep(for: Calm.settle) }
            guard !Task.isCancelled, let index = await Task.detached(priority: .utility, operation: { ChannelIndex(content) }).value,
                  !Task.isCancelled, index.worthSending(accountHash: known, sentShape: sent?.shape, sentAt: sent?.at) else { return }
            if let status = try? await backend.putPlaylistIndex(id, index), status == 200 {
                self?.indexHashes[id] = index.hash
                SentIndexes.remember(id, index.shape)
            }
        }
    }

    /// As listas cuja assinatura a acabar já se avisou nesta sessão da app (uma vez chega).
    @ObservationIgnored private var subscriptionWarned = Set<String>()

    /// Na última semana da assinatura (ver SubscriptionRules), avisa uma vez ao abrir a lista.
    private func warnSubscription(_ content: PlaylistContent) {
        guard let account = content.account, let ends = account.expiresAtMs,
              account.endsSoon(nowMs: Int64(Date().timeIntervalSince1970 * 1000)),
              subscriptionWarned.insert(content.playlist.id).inserted else { return }
        showToast(strings.r("subscription_ends", content.playlist.name, strings.date(ms: ends)), .warning)
    }

    /// Põe a lista no ecrã. [resume]: abre o último canal visto (ou o primeiro). [fresh]: os canais acabam de vir do fornecedor.
    private func show(_ ready: ReadyList, resume: Bool, fresh: Bool = false) {
        let raw = ready.raw
        // As opções da lista podem ter mudado enquanto ela se arrumava.
        let options = ContentView.options(prefs, playlistId: raw.playlist.id)
        let loaded = options == ready.options ? ready.content : ContentView.apply(raw, options)
        let samePlaylist = content?.playlist.id == loaded.playlist.id
        if !ProLineup.isPro(loaded.playlist.id) { proSet = nil }
        // A lista principal passou a ser a da conta de canais extra: ficam só os que cabem no plano dela.
        if let limit = loaded.account?.maxConnections, limit > 0 {
            var users = 1
            let before = extras.count
            closeExtras { v in
                guard self.sameAccount(v.content.playlist, loaded.playlist) else { return false }
                users += 1
                return users > limit
            }
            if extras.count < before { showToast(strings.r("second_closed_same_account"), .warning) }
        }
        rawContent = raw
        shownOptions = options
        content = loaded
        uploadIndex(raw, fresh: fresh)
        warnSubscription(loaded)
        screen = .player
        if !samePlaylist {
            accountGuide = nil
            mainGuide = nil
            extraGuide = nil
            shortEpg = [:]
            groupId = SpecialCategory.all
            epgMappings = [:]
            mappingsLoadedFor = nil
            countryLogos = nil
        }
        loadGuides()
        if hasAccount { loadEpgMappings(loaded) }
        guard let library else { return }
        let before = channelPin
        // Um canal pedido à Siri antes de a lista estar pronta.
        if let name = pendingName {
            pendingName = nil
            playByName(name)
            if current != nil, channelPin == before { return }
        }
        // Um canal escolhido na Top Shelf.
        if let open = pendingOpen {
            if open.playlist == loaded.playlist.id {
                pendingOpen = nil
                // (De um grupo bloqueado pede o PIN dele, como em qualquer outro sítio.)
                if let channel = loaded.byKey[open.key] {
                    play(channel, from: channel.categoryId)
                    consumeReminderOpened(open.key)
                    openedFromOutside = true
                    if channelPin == before { return }
                }
            } else if let playlist = playlists.first(where: { $0.id == open.playlist }) {
                Task { @MainActor in self.switchPlaylist(playlist) }
            } else {
                pendingOpen = nil
            }
        }
        // O que se pediu de fora pede o PIN, e o teclado precisa do leitor: abre-se por baixo o canal do costume, e ele fica por cima, à espera.
        let asked = channelPin == before ? nil : channelPin
        defer { if let asked, channelPin == nil { channelPin = asked } }
        if resume || current == nil || !samePlaylist {
            let lastKey = session.lastPlaylist == loaded.playlist.id
                ? session.lastChannel
                : (settings["last_playlist"]?.text == loaded.playlist.id ? settings["last_channel"]?.text : nil)
            let last = lastKey.flatMap { loaded.byKey[$0] }.flatMap { library.isBlocked($0) ? nil : $0 }
            if let channel = last ?? channels(in: SpecialCategory.all).first(where: { !library.isBlocked($0) }) {
                // O último canal abre no grupo dele (como no Android); sem nenhum, começa-se por "Todos".
                if channel != current { play(channel, from: last?.categoryId ?? SpecialCategory.all, remember: false) }
            } else {
                // Tudo bloqueado ou escondido: nunca abre um canal assim. A lista de grupos pede o PIN.
                player.stop()
                catchup = nil
                current = nil
                showToast(strings.t("Every channel in this playlist is locked", "Todos os canais desta lista estão bloqueados"), .warning)
            }
        } else if let current, let updated = loaded.byKey[current.key] {
            self.current = updated
        }
    }

    // MARK: Canais

    /// Com [opening] a false, só muda de canal: quem chama abre logo outro stream (ex.: catch-up).
    /// [force]: já se respondeu ao cartão da gravação (ou não é preciso perguntar).
    func play(_ channel: Channel, from group: String? = nil, remember: Bool = true, opening: Bool = true, force: Bool = false) {
        guard let content else { return }
        // Escolher um canal (também o mesmo) é um comando: tira do ecrã de parado e recomeça a contagem.
        idleWatchAgain()
        // Um canal com PIN, ou de um grupo bloqueado: primeiro o PIN (o ecrã pergunta, ver channelPin).
        if opening, !force, library?.asksPin(channel) == true {
            channelPin = ChannelPinRequest(channel: channel, group: group)
            return
        }
        if channelPin != nil { channelPin = nil }
        if opening, !force, guardRecording(channel, { [weak self] in
            self?.play(channel, from: group, remember: remember, opening: opening, force: true)
        }) { return }
        if let group { groupId = group }
        catchup = nil
        remoteStopped = false
        playbackError = nil
        playbackStatus = nil
        playbackRetry = 0
        if let current, current.key != channel.key, remember, Date().timeIntervalSince(playingSince) >= Self.watchedSeconds {
            previous = current
        }
        flushWatched()
        current = channel
        refreshChannelAspect()
        playingSince = Date()
        zapCount += 1
        if opening {
            // Modo TV Pro: dá a melhor fonte (a lista dela), com o nome e o número da lista única.
            let src = streamSource(channel) ?? (content: content, channel: channel)
            if proMode { DebugLog.add("Pro: \(channel.name) from \(src.content.playlist.name)") }
            let candidates = streamCandidates(playlist: src.content.playlist, channel: src.channel, preferred: prefs.streamFormat,
                                              allowedFormats: src.content.account?.allowedFormats ?? [])
            let stalker = loader.stalker
            let playlist = src.content.playlist
            let source = src.channel
            defer { updateWatching() }
            player.journalName = "\"\(channel.name)\"" + (proMode ? " (from \(playlist.name))" : "")
            Journal.add("Open " + player.journalName)
            player.play(candidates, channelKey: channel.key, live: true, userAgent: source.userAgent ?? prefs.userAgent,
                        referrer: source.referrer, pausable: true, sourceKey: mainSourceKey(channel),
                        linkResolver: playlist.type == .stalker ? { await stalker.candidates(playlist, channel: source) } : nil)
        }
        saveLast(channel, watched: false)
        watchTask?.cancel()
        watchTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(Self.watchedSeconds))
            guard !Task.isCancelled, let self, self.current?.key == channel.key else { return }
            self.saveLast(channel, watched: true)
        }
        loadShortEpgIfNeeded(channel)
    }

    /// ↑/↓: o canal seguinte ou anterior do grupo (dá a volta nas pontas).
    func zap(_ delta: Int) {
        guard let library, let current else { return }
        let step = prefs.reverseZap ? -delta : delta
        // Num grupo escolhido não há filtro: o que conta é o bloqueio neste momento, e os bloqueados saltam-se.
        for group in [groupId, SpecialCategory.all] {
            let list = channels(in: group)
            var index = list.firstIndex { $0.key == current.key } ?? 0
            for _ in list.indices {
                index = ((index + step) % list.count + list.count) % list.count
                let next = list[index]
                if library.isBlocked(next) { continue }
                if next.key != current.key { play(next) }
                return
            }
        }
    }

    /// O grupo de onde vem um canal (para ↑/↓ andarem nele): o que está em uso, se o tiver, senão o dele (como no Android).
    func groupFor(_ channel: Channel) -> String {
        channels(in: groupId).contains { $0.key == channel.key } ? groupId : channel.categoryId
    }

    // MARK: Pesquisa

    struct SearchHit: Identifiable, Equatable {
        let channel: Channel
        var programme: EpgEntry?
        var id: String { "\(channel.uid):\(programme?.startMs ?? 0)" }
    }

    /// O que se encontrou, por secções: os canais, o que está a dar, o que ainda vai dar e o que já deu.
    struct SearchParts {
        let channels, live, later, past: [SearchHit]

        init(_ hits: [SearchHit], now: Int64) {
            channels = hits.filter { $0.programme == nil }
            live = hits.filter { $0.programme?.isOn(at: now) == true }
            later = hits.filter { h in h.programme.map { $0.startMs > now } == true }
            past = hits.filter { h in h.programme.map { $0.endMs <= now } == true }
        }
    }

    /// Procura canais pelo nome e programas pelo título (sem acentos nem maiúsculas), como no Android: os que estão a dar ou ainda vão
    /// dar, e os das últimas 24 h que ainda se podem ver em catch-up, do mais recente para trás. Corre fora da thread principal: numa
    /// lista grande são dezenas de milhares de canais e o guia deles.
    func search(_ query: String) async -> [SearchHit] {
        guard let content, let library else { return [] }
        let q = Self.searchKey(query)
        guard q.count >= 2 else { return [] }
        let guides = self.guides
        let now = nowMs()
        let found = await Task.detached(priority: .userInitiated) { () -> (channels: [Channel], shows: [(Channel, [EpgEntry])]) in
            let visible = content.channels.filter {
                !(library.isGroupLocked($0.categoryId) || library.isGroupHidden($0.categoryId) || library.isChannelHidden($0))
            }
            let channels = Array(visible.lazy.filter { Self.searchKey($0.name).contains(q) }.prefix(40))
            let from = now - 86_400_000, until = now + 12 * 3_600_000
            var shows: [(Channel, [EpgEntry])] = []
            // Os que já deram não contam para o limite: tiravam o lugar aos que estão a dar.
            var ahead = 0
            for ch in visible where ahead < 40 {
                let hits = guides.programmes(for: ch).filter { $0.endMs > from && $0.startMs < until && Self.searchKey($0.title).contains(q) }
                if hits.isEmpty { continue }
                shows.append((ch, hits))
                ahead += min(2, hits.lazy.filter { $0.endMs > now }.count)
            }
            return (channels, shows)
        }.value
        var ahead: [SearchHit] = [], past: [SearchHit] = []
        for (ch, hits) in found.shows {
            ahead += hits.lazy.filter { $0.endMs > now }.prefix(2).map { SearchHit(channel: ch, programme: $0) }
            if past.count < 40 { past += hits.filter { $0.endMs <= now && self.canCatchup(ch, $0) }.suffix(2).map { SearchHit(channel: ch, programme: $0) } }
        }
        func start(_ hit: SearchHit) -> Int64 { hit.programme?.startMs ?? 0 }
        return found.channels.map { SearchHit(channel: $0) } + ahead.prefix(40).sorted { start($0) < start($1) } + past.prefix(40).sorted { start($0) > start($1) }
    }

    nonisolated private static func searchKey(_ s: String) -> String {
        s.lowercased().folding(options: .diacriticInsensitive, locale: nil)
    }

    // MARK: Catch-up

    func canCatchup(_ channel: Channel, _ entry: EpgEntry) -> Bool {
        guard let src = streamSource(channel) else { return false }
        return Catchup.available(playlist: src.content.playlist, channel: src.channel, entry: entry)
    }

    /// Vê [entry] em catch-up, desde o início (ou desde [positionMs]).
    func playCatchup(_ channel: Channel, _ entry: EpgEntry, positionMs: Int64 = 0) {
        // Um canal com PIN: primeiro o PIN, como no direto.
        if asksPin(channel, { [weak self] in self?.playCatchup(channel, entry, positionMs: positionMs) }) { return }
        // O catch-up do servidor usa a ligação: com uma gravação a decorrer, pergunta primeiro.
        if guardRecording(nil, { [weak self] in self?.playCatchup(channel, entry, positionMs: positionMs) }) { return }
        let cu = Catchup(channel: channel, title: entry.title, startMs: entry.startMs, endMs: entry.endMs, positionMs: max(0, positionMs))
        if current?.key != channel.key {
            // Abrir o direto e logo a seguir o catch-up gastava duas ligações à conta.
            let src = streamSource(channel)
            var srcCu = cu
            if let src { srcCu.channel = src.channel }
            let opens = src.map { $0.content.playlist.type == .stalker } == true || src.flatMap { catchupCandidates(playlist: $0.content.playlist, catchup: srcCu, timezone: $0.content.account?.timezone,
                                                            correctionMin: prefs.catchupOffsetMin) } != nil
            play(channel, from: groupFor(channel), opening: !opens, force: true)
        }
        startCatchup(cu)
    }

    private func startCatchup(_ cu: Catchup) {
        defer {
            // Pôs-se a ver outra coisa com o canal parado: o ecrã de parado sai.
            if idlePhase == .stopped {
                remoteStopped = false
                idleWatchAgain()
            }
            updateWatching()
        }
        player.journalName = "\"\(cu.channel.name)\"" + (cu.recording == nil ? " [catch-up]" : " [recording]")
        Journal.add("Open " + player.journalName)
        noteRecordingPosition()
        resumeTask?.cancel()
        if let file = cu.recording {
            resumeTask = Task { [weak self] in
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(10))
                    self?.noteRecordingPosition()
                }
            }
            // Uma gravação do disco: o ficheiro, já no ponto pedido (sem ligação ao fornecedor).
            catchup = cu
            catchupBase = cu.startMs
            player.play([StreamCandidate(url: file, format: StreamFormat.ts)], channelKey: cu.channel.key, live: false, userAgent: nil,
                        referrer: nil, startMs: cu.positionMs)
            return
        }
        // Modo TV Pro: o catch-up da melhor fonte (a lista dela).
        guard let src = streamSource(cu.channel) else { return }
        if src.content.playlist.type == .stalker { return startStalkerCatchup(cu) }
        var srcCu = cu
        srcCu.channel = src.channel
        guard let start = catchupCandidates(playlist: src.content.playlist, catchup: srcCu, timezone: src.content.account?.timezone,
                                            correctionMin: prefs.catchupOffsetMin) else { return }
        catchup = cu
        catchupBase = start.startMs
        player.play(start.candidates, channelKey: cu.channel.key, live: false, userAgent: srcCu.channel.userAgent ?? prefs.userAgent,
                    referrer: srcCu.channel.referrer)
    }

    /// Stalker: o portal dá a gravação do programa todo (pela tabela do dia, ver StalkerClient.archive): abre-se nela, já
    /// no ponto pedido. Sem gravação, o cartão de erro do catch-up (sem voltar a tentar sozinho).
    private func startStalkerCatchup(_ cu: Catchup) {
        guard let src = streamSource(cu.channel) else { return }
        catchup = cu
        catchupBase = cu.startMs
        let playlist = src.content.playlist
        let sourceChannel = src.channel
        let stalker = loader.stalker
        let wanted = cu.startMs + cu.positionMs
        let generation = sessionGeneration
        stalkerArchiveTask?.cancel()
        stalkerArchiveTask = Task { [weak self] in
            let recording = await stalker.archive(playlist, channel: sourceChannel, wantedMs: wanted, startMs: cu.startMs, endMs: cu.endMs)
            guard !Task.isCancelled, let self, self.sessionGeneration == generation, self.catchup == cu else { return }
            if let recording {
                self.catchupBase = recording.startMs
                self.player.play([recording.candidate], channelKey: cu.channel.key, live: false, userAgent: sourceChannel.userAgent ?? Stalker.userAgent,
                                 referrer: sourceChannel.referrer, startMs: max(0, wanted - recording.startMs))
            } else {
                DebugLog.add("Catch-up: the portal has no recording of this programme")
                self.player.play([], channelKey: cu.channel.key, live: false, userAgent: nil, referrer: nil)
            }
        }
    }

    /// Onde se ficou em cada gravação (o URI do ficheiro → ms), só neste aparelho (como o RecordingResume do Android).
    @ObservationIgnored private let recordingResume = UserDefaults(suiteName: "recording_resume") ?? .standard
    /// A ver uma gravação: guarda onde vai a cada 10 s (além de ao sair dela).
    @ObservationIgnored private var resumeTask: Task<Void, Never>?

    /// Numa gravação a dar, guarda onde vai (a abrir ainda não se sabe: não guarda nada).
    private func noteRecordingPosition() {
        guard let file = catchup?.recording, player.state == .playing, player.positionValid else { return }
        recordingResume.set(Int(catchupPosition), forKey: file)
    }

    /// Onde vai o catch-up, em ms desde o início do programa.
    var catchupPosition: Int64 {
        guard let catchup else { return 0 }
        guard player.state == .playing, player.positionValid else { return catchup.positionMs }
        return catchupBase - catchup.startMs + player.positionMs
    }

    /// Avança/recua para [positionMs]; passar do direto (ou do fim) volta ao direto.
    func seekCatchup(_ positionMs: Int64) {
        guard let cu = catchup else { return }
        if catchupGoesLive(positionMs) {
            exitCatchup()
            return
        }
        var next = cu
        next.positionMs = catchupLanding(positionMs)
        startCatchup(next)
    }

    /// [positionMs] já passa do que o servidor tem: o salto volta ao direto.
    func catchupGoesLive(_ positionMs: Int64) -> Bool {
        guard let catchup else { return false }
        // Uma gravação acaba no fim do ficheiro.
        if catchup.recording != nil { return positionMs >= catchup.durationMs }
        return positionMs >= nowMs() - catchup.startMs - Catchup.minAgeMs || positionMs >= catchup.durationMs
    }

    /// Onde um salto para [positionMs] vai mesmo parar. O servidor só abre em minutos certos: a avançar vai para o
    /// seguinte, senão ficava no mesmo sítio; a recuar, para o início desse minuto.
    func catchupLanding(_ positionMs: Int64) -> Int64 {
        guard let catchup else { return positionMs }
        // Num ficheiro do disco salta-se para onde se pediu (não há minutos certos).
        if catchup.recording != nil { return max(0, positionMs) }
        let target = max(0, positionMs)
        let extra = (catchup.startMs + target) % 60_000
        return max(0, target > catchupPosition ? target + (60_000 - extra) % 60_000 : target - extra)
    }

    func exitCatchup() {
        guard catchup != nil, let current else { return }
        noteRecordingPosition()
        resumeTask?.cancel()
        let wasRecording = catchup?.recording != nil
        catchup = nil
        updateWatching()
        // Voltar ao direto depois de ver uma gravação do disco precisa da ligação: com uma gravação de outro canal a
        // decorrer, pergunta (e, ficando, continua no direto sem abrir nada).
        play(current, remember: false, force: !wasRecording)
    }

    // MARK: Lembretes

    struct Reminder: Codable, Equatable, Identifiable {
        let playlistId: String
        let channelKey: String
        let channelName: String
        let title: String
        let startMs: Int64
        var id: String { "\(playlistId):\(channelKey):\(startMs)" }
    }

    private static let remindersKey = "reminders"
    static let reminderAheadMs: Int64 = 60_000
    private static let reminderGraceMs: Int64 = 10 * 60_000

    private func loadReminders() {
        guard let data = UserDefaults.standard.data(forKey: Self.remindersKey),
              let list = try? JSONDecoder().decode([Reminder].self, from: data) else { return }
        let now = nowMs()
        reminders = list.filter { $0.startMs > now - Self.reminderGraceMs }
        syncReminderNotifications()
    }

    private func saveReminders() {
        if let data = try? JSONEncoder().encode(reminders) { UserDefaults.standard.set(data, forKey: Self.remindersKey) }
        syncReminderNotifications()
    }

    /// iPhone e Mac: as notificações dos lembretes acompanham a lista (ver ReminderNotifications). Na Apple TV não há.
    private func syncReminderNotifications() {
        #if !os(tvOS)
        let startingNow = strings.r("starting_now")
        // Os logótipos dos canais da lista aberta (lidos aqui, na thread principal), para a imagem da notificação.
        var logos: [String: URL] = [:]
        if let content {
            for r in reminders where r.playlistId == content.playlist.id {
                if let channel = content.byKey[r.channelKey], let url = logo(for: channel) { logos[r.id] = url }
            }
        }
        ReminderNotifications.sync(reminders, watch: strings.r("watch"), logos: logos) { "\(startingNow) · \($0.channelName)" }
        #endif
    }

    func hasReminder(_ channel: Channel, _ entry: EpgEntry) -> Bool {
        guard let id = content?.playlist.id else { return false }
        return reminders.contains { $0.playlistId == id && $0.channelKey == channel.key && $0.startMs == entry.startMs }
    }

    /// Marca/desmarca o lembrete de um programa que ainda vai começar.
    func toggleReminder(_ channel: Channel, _ entry: EpgEntry) {
        guard let id = content?.playlist.id else { return }
        if let i = reminders.firstIndex(where: { $0.playlistId == id && $0.channelKey == channel.key && $0.startMs == entry.startMs }) {
            reminders.remove(at: i)
            let text = strings.t("Reminder removed", "Lembrete tirado")
            notify(AppNotice(text, .off, channel: channel, title: text, sub: entry.title, key: "reminder"))
        } else {
            reminders.append(Reminder(playlistId: id, channelKey: channel.key, channelName: channel.name, title: entry.title, startMs: entry.startMs))
            reminders.sort { $0.startMs < $1.startMs }
            let set = strings.r("reminder_set", entry.title)
            notify(AppNotice(strings.t("You'll be reminded: %@", "Lembrete marcado: %@", "\(entry.title)"), .bell, channel: channel,
                             title: IslandRule.title(set, name: entry.title) ?? set, sub: "\(entry.title) · \(Self.time(entry.startMs))", key: "reminder"))
        }
        saveReminders()
    }

    /// O lembrete a mostrar agora (o programa começa dentro de 1 min, ou começou há pouco).
    func dueReminder(_ now: Int64) -> Reminder? {
        guard let id = content?.playlist.id else { return nil }
        return reminders.first { $0.playlistId == id && $0.startMs <= now + Self.reminderAheadMs && $0.startMs > now - Self.reminderGraceMs }
    }

    /// O lembrete já foi mostrado: sai da lista (e, com [watch], muda para o canal).
    func consumeReminder(_ reminder: Reminder, watch: Bool) {
        reminders.removeAll { $0 == reminder }
        saveReminders()
        // (De um grupo bloqueado pede o PIN dele, como no Android.)
        guard watch, let content, let channel = content.byKey[reminder.channelKey] else { return }
        play(channel, from: groupFor(channel))
    }

    /// Uma hora ("21:30") para um aviso.
    static func time(_ ms: Int64) -> String { hhmm(Date(timeIntervalSince1970: Double(ms) / 1000)) }

    /// Com "os lembretes mudam de canal": os segundos até o lembrete mudar sozinho (como no Android).
    static let reminderSwitchSeconds = 10

    // MARK: Temporizador

    func setSleepTimer(_ minutes: Int?, announce: Bool = true) {
        sleepFollow?.cancel()
        sleepUntil = nil
        sleepAt = minutes.map { Date().addingTimeInterval(Double($0) * 60) }
        guard announce else { return }
        let title = strings.t("Sleep timer", "Temporizador")
        if let minutes {
            #if os(tvOS)
            let text = strings.t("The TV turns off in %@ min", "Desliga daqui a %@ min", "\(minutes)")
            #else
            let text = strings.r("sleep_set", "\(minutes)")
            #endif
            notify(AppNotice(text, .sleep, title: title, sub: text, key: "sleep"))
        } else {
            notify(AppNotice(strings.t("Sleep timer off", "Temporizador desligado"), .sleep, title: title, sub: strings.t("Off", "Desligado"), key: "sleep"))
        }
    }

    /// O fim do que está a dar no canal principal: o programa do guia (em direto ou atrás dele), o que já deu ou a gravação. nil sem guia, ou já no
    /// último minuto.
    var sleepEnd: SleepEnd? {
        let end = watchedEnd
        return SleepRules.offers(end, nowMs: nowMs()) ? end : nil
    }

    private var watchedEnd: SleepEnd? {
        let now = nowMs()
        if let cu = catchup {
            return SleepRules.archive(cu.channel.key, title: cu.title, startMs: cu.startMs, endMs: cu.endMs, positionMs: catchupPosition, speed: Double(player.speed), nowMs: now)
        }
        guard let channel = current else { return nil }
        let behind = player.timeshift.available ? player.timeshift.behindMs : 0
        return programmes(for: channel).first { $0.isOn(at: now - behind) }
            .map { SleepRules.live(channel.key, title: $0.title, startMs: $0.startMs, endMs: $0.endMs, behindMs: behind) }
    }

    /// Liga o temporizador para o fim de [end], e vai atrás dele: uma pausa, um salto ou o guia a mudar também mudam a hora.
    func sleepAfter(_ end: SleepEnd) {
        sleepFollow?.cancel()
        sleepUntil = end.id
        sleepAt = Date(timeIntervalSince1970: Double(end.atMs) / 1000)
        let text = strings.r("sleep_programme") + " · " + Self.time(end.atMs)
        notify(AppNotice(text, .sleep, title: strings.t("Sleep timer", "Temporizador"), sub: text, key: "sleep"))
        sleepFollow = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(SleepRules.checkSeconds))
                guard !Task.isCancelled, let self, let at = self.sleepAt else { return }
                let ms = Int64(at.timeIntervalSince1970 * 1000), next = SleepRules.follow(ms, id: end.id, end: self.watchedEnd, nowMs: nowMs())
                if next != ms { self.sleepAt = Date(timeIntervalSince1970: Double(next) / 1000) }
            }
        }
    }

    /// O temporizador acabou: para o vídeo e sai para o ecrã inicial do Apple TV.
    func sleepNow() {
        sleepFollow?.cancel()
        sleepUntil = nil
        sleepAt = nil
        flushWatched()
        player.stop()
        // Sair para o ecrã inicial só existe em API privada: fora da versão do TestFlight (a Apple rejeita-a).
        #if !TESTFLIGHT
        _ = UIApplication.shared.perform(NSSelectorFromString("suspend"))
        #endif
    }

    /// Pede os programas curtos (Xtream) de um canal sem guia (ex.: ao passar por ele no guia).
    func requestShortEpg(_ channel: Channel) {
        loadShortEpgIfNeeded(channel)
    }

    // MARK: Parar se ninguém estiver a ver


    /// Liga a contagem do idle_stop e a escuta dos comandos (na raiz das duas apps, ver NowPlayingBridge) e da rede
    /// (mobile_data_quality). Só a primeira vez faz alguma coisa.
    func startIdleWatch() {
        startNetworkWatch()
        guard idleTask == nil else { return }
        idleTask = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard let self else { return }
                self.idleTick()
            }
        }
        IdleInput.install { [weak self] in self?.noteInput() ?? false }
    }

    private func idleTick() {
        // Uma gravação a usar a ligação deste canal, ou nada a dar: a contagem espera.
        var active = player.state != .idle && !remoteStopped
        if let current {
            if recordingOf(current) != nil { active = false }
        } else {
            active = false
        }
        idleWatch.tick(nowMs(), limitMs: IdleWatch.limitMs(prefs.idleStop), active: active)
        publishIdle()
    }

    private func publishIdle() {
        let left = idleWatch.secondsLeft(nowMs())
        if left != idleSecondsLeft { idleSecondsLeft = left }
        let phase = airedHold != nil ? .stopped : idleWatch.phase
        guard phase != idlePhase else { return }
        let before = idlePhase
        idlePhase = phase
        if phase == .stopped {
            stopForIdle()
        } else if before == .stopped {
            updateWatching()
        }
    }

    /// Ninguém estava a ver: larga o canal (e os extra) e a ligação ao fornecedor; o centro de controlo e o ecrã
    /// bloqueado ficam com o canal parado ("reproduzir" volta a abri-lo). O que se desbloqueou volta a pedir o PIN.
    private func stopForIdle() {
        flushWatched()
        closeSecond()
        player.stop()
        remoteStopped = true
        relock()
        updateWatching()
    }

    /// Um comando do utilizador (tecla, toque, comando do sistema): recomeça a contagem. Devolve true se mostrava o
    /// aviso (então o comando só serve para o fechar).
    @discardableResult
    func noteInput() -> Bool {
        let prompt = idlePhase == .prompt
        idleWatch.onInput(nowMs())
        if idlePhase != .watching { publishIdle() }
        return prompt
    }

    /// Escolheu-se um canal, ou "continuar" no ecrã bloqueado: sai do ecrã de parado e recomeça a contagem.
    func idleWatchAgain() {
        airedHold = nil
        idleWatch.watchAgain(nowMs())
        if idlePhase != .watching { publishIdle() }
    }

    /// Pára o canal para gravar já um programa que já deu ([id]) com a ligação dele.
    fileprivate func holdForAired(_ id: String) {
        airedHold = id
        publishIdle()
    }

    /// "Ver outra vez" no ecrã de parado: volta a abrir o mesmo canal.
    func watchAgain() {
        idleWatchAgain()
        if let current { reopen(current) }
    }

    // MARK: Dados móveis

    /// Com dados móveis (isExpensive: operador ou ponto de acesso) e mobile_data_quality = auto, os HLS poupam dados;
    /// na Wi-Fi ou no cabo volta a definição de sempre. A rede muda a meio do canal e o leitor refaz o plano.
    private func startNetworkWatch() {
        guard pathMonitor == nil else { return }
        let monitor = NWPathMonitor()
        monitor.pathUpdateHandler = { [weak self] path in
            let expensive = path.isExpensive
            Task { @MainActor in
                guard let self, self.expensiveNetwork != expensive else { return }
                self.expensiveNetwork = expensive
                self.applyHlsPreference()
            }
        }
        monitor.start(queue: DispatchQueue(label: "cc.slokker.goattv.path", qos: .utility))
        pathMonitor = monitor
    }

    private func applyHlsPreference() {
        HlsQualityControl.shared.preference = HlsQualityControl.effective(prefs.hlsQuality, mobileData: prefs.mobileDataQuality, expensive: expensiveNetwork)
    }

    // MARK: Segundo canal

    /// As duas listas usam a mesma conta do fornecedor (a mesma lista, ou o mesmo servidor e utilizador).
    func sameAccount(_ a: Playlist, _ b: Playlist) -> Bool { a.sharesConnections(with: b) }

    /// Pode-se abrir mais um canal de [playlist] ([replacing]: o lugar extra que vai mudar de canal e larga a sua ligação)?
    func secondAllowed(_ playlist: Playlist, replacing: Int? = nil) -> Bool {
        connectionFree(playlist, limit: connectionLimit(playlist.id), except: replacing.map { $0 + 1 })
    }

    /// O limite de ligações da lista [id], se já se leram os canais dela.
    private func connectionLimit(_ id: String) -> Int? {
        (content?.playlist.id == id ? content : secondContents[id])?.account?.maxConnections
    }

    /// A conta de [playlist] tem uma ligação livre? Contam os canais no ecrã (0 é o principal, 1… os extra) e as
    /// gravações a decorrer; um canal a ver e a gravar usa o mesmo anel, conta uma vez. [except]: o canal que vai mudar,
    /// ou passar à reserva, e larga a sua ligação. Só se limita quando o fornecedor diz o limite (o max_connections da
    /// conta Xtream): há quem deixe várias, e sem saber deixa-se tentar (se recusar, o canal diz "sem sinal").
    func connectionFree(_ playlist: Playlist, limit: Int?, except: Int? = nil) -> Bool {
        var open: [ProviderConnection] = []
        // Uma gravação do disco não usa a ligação (nem o leitor parado por não estar ninguém a ver).
        if except != 0, let content, let current, catchup?.recording == nil, idlePhase != .stopped {
            let ring = catchup == nil ? recordings.ringURL(content.playlist.id, current.key) : nil
            open.append(ProviderConnection(content.playlist, limit: content.account?.maxConnections, ringURL: ring))
        }
        for (slot, v) in extras.enumerated() where slot + 1 != except {
            open.append(ProviderConnection(v.content.playlist, limit: v.content.account?.maxConnections))
        }
        for r in recordings.connections {
            let source = content?.playlist.id == r.playlistId ? content?.playlist : playlists.first { $0.id == r.playlistId }
            guard let source else { continue }
            open.append(ProviderConnection(source, limit: connectionLimit(r.playlistId), ringURL: r.url))
        }
        return playlist.hasProviderRoom(limit: limit, open: open)
    }

    /// Uma gravação marcada pode abrir a sua ligação ([switching]: no lugar do canal principal)?
    private func canOpenScheduled(_ r: ScheduledRecording, switching: Bool) -> Bool {
        if !switching, let v = recordings.watching, !(v.live && r.sameChannel(v.playlistId, v.channelKey)) { return false }
        guard let playlist = playlists.first(where: { $0.id == r.playlistId }) else { return true }
        return connectionFree(playlist, limit: connectionLimit(playlist.id), except: 0)
    }

    /// Os canais de [playlist] para escolher o segundo canal (a lista em uso, da cache, ou descarregados), com as opções dela.
    func loadForSecond(_ playlist: Playlist) async throws -> PlaylistContent {
        if let content, content.playlist.id == playlist.id { return content }
        let loaded: PlaylistContent
        if let known = secondContents[playlist.id] {
            loaded = known
        } else if let cached = await cachedContent(for: playlist) {
            loaded = cached
        } else {
            loaded = try await loader.load(playlist)
        }
        secondContents[playlist.id] = loaded
        let options = ContentView.options(prefs, playlistId: playlist.id)
        if let v = secondViews[playlist.id], v.options == options, v.content.fetchedAt == loaded.fetchedAt { return v.content }
        let viewed = await prepare(loaded).content
        secondViews[playlist.id] = (options, viewed)
        return viewed
    }

    /// As definições mudaram: se as opções da lista aberta (juntar versões, regras, nomes) são outras, ela refaz-se.
    private func reapplyContentOptions() {
        guard let raw = rawContent else { return }
        let options = ContentView.options(prefs, playlistId: raw.playlist.id)
        guard options != shownOptions else { return }
        shownOptions = options
        Task {
            let viewed = await prepare(raw).content
            // Entretanto abriu-se outra lista ou voltaram a mudar as opções: vem aí outra vista.
            guard rawContent === raw, shownOptions == options else { return }
            content = viewed
            if let current, let updated = viewed.byKey[current.key] { self.current = updated }
        }
    }

    private func secondLibrary(_ c: PlaylistContent) -> Library {
        Library(content: c, prefs: prefs, favorites: favorites[c.playlist.id] ?? [], recents: recents[c.playlist.id] ?? [], unlocked: unlocked)
    }

    func groupsForSecond(_ c: PlaylistContent) -> [ChannelGroup] {
        secondLibrary(c).groups(favoritesName: strings.favorites, recentName: strings.recents, allName: strings.all, othersName: strings.others)
    }

    func channelsForSecond(_ c: PlaylistContent, _ groupId: String) -> [Channel] {
        // (Um grupo que voltou a pedir o PIN com a escolha aberta já não se mostra.)
        let library = secondLibrary(c)
        return library.isGroupLocked(groupId) ? [] : library.channels(in: groupId)
    }

    /// Abre um canal extra (ou, com [slot], muda o desse lugar).
    func openExtra(_ c: PlaylistContent, _ channel: Channel, groupId: String, slot: Int? = nil) {
        // Uma gravação pode ter ficado com a ligação enquanto se escolhia o canal.
        let replacing = slot.flatMap { extras.indices.contains($0) ? $0 + 1 : nil }
        guard connectionFree(c.playlist, limit: c.account?.maxConnections, except: replacing) else {
            return showToast(strings.r("second_one_connection"), .warning)
        }
        // Um canal com PIN: primeiro o PIN, como no principal.
        if secondLibrary(c).asksPin(channel) {
            channelPin = ChannelPinRequest(channel: channel, group: groupId, playlistId: c.playlist.id) { [weak self] in
                self?.openExtra(c, channel, groupId: groupId, slot: slot)
            }
            return
        }
        let list = channelsForSecond(c, groupId)
        let zap = list.isEmpty ? [channel] : list
        if let slot, extras.indices.contains(slot) {
            extras[slot] = SecondView(content: c, channel: channel, zapList: zap, engine: extras[slot].engine)
            playExtra(slot)
            return
        }
        guard extras.count < Self.maxExtras,
              let engine = extraPlayers.indices.first(where: { i in !extras.contains { $0.engine == i } }) else { return }
        extras.append(SecondView(content: c, channel: channel, zapList: zap, engine: engine))
        playExtra(extras.count - 1)
    }

    /// O segundo canal do iPhone: abre-o, ou muda o que lá está.
    func openSecond(_ c: PlaylistContent, _ channel: Channel, groupId: String) {
        openExtra(c, channel, groupId: groupId, slot: extras.isEmpty ? nil : 0)
    }

    private func playExtra(_ slot: Int) {
        guard extras.indices.contains(slot) else { return }
        let v = extras[slot]
        let engine = extraPlayers[v.engine]
        extraFailovers[v.engine] = nil
        // Um canal da lista única do Modo TV Pro dá da melhor fonte (como o principal).
        let src = streamSource(v.channel, in: v.content) ?? (content: v.content, channel: v.channel)
        let candidates = streamCandidates(playlist: src.content.playlist, channel: src.channel, preferred: prefs.streamFormat,
                                          allowedFormats: src.content.account?.allowedFormats ?? [])
        engine.reconnectSeconds = prefs.reconnectSeconds
        engine.cachingMs = Prefs.Buffer.milliseconds(prefs.buffer)
        engine.adaptiveBuffer = prefs.buffer == Prefs.Buffer.auto
        let stalker = loader.stalker
        let playlist = src.content.playlist, channel = src.channel
        engine.play(candidates, channelKey: v.channel.key, live: true, userAgent: channel.userAgent ?? prefs.userAgent,
                    referrer: channel.referrer,
                    linkResolver: playlist.type == .stalker ? { await stalker.candidates(playlist, channel: channel) } : nil)
    }

    /// ↑/↓ no canal extra do lugar [slot] (dá a volta nas pontas, como o principal).
    func zapExtra(_ slot: Int, _ delta: Int) {
        guard extras.indices.contains(slot) else { return }
        var s = extras[slot]
        let library = secondLibrary(s.content)
        let list = s.zapList.filter { !library.isBlocked($0) }
        guard list.count > 1 else { return }
        let step = prefs.reverseZap ? -delta : delta
        let key = s.channel.key
        let i = list.firstIndex { $0.key == key } ?? 0
        s.channel = list[((i + step) % list.count + list.count) % list.count]
        extras[slot] = s
        playExtra(slot)
    }

    func zapSecond(_ delta: Int) { zapExtra(0, delta) }

    /// Fecha o canal extra do lugar [slot] (os outros continuam no leitor deles).
    func closeExtra(_ slot: Int) {
        guard extras.indices.contains(slot) else { return }
        let v = extras.remove(at: slot)
        extraFailovers[v.engine] = nil
        extraPlayers[v.engine].stop()
        if extras.isEmpty { player.setMuted(false) }
    }

    /// Fecha todos os canais extra (ou só os de que [drop] diz que sim).
    func closeExtras(where drop: (SecondView) -> Bool = { _ in true }) {
        let dropped = extras.indices.filter { drop(extras[$0]) }
        for slot in dropped.reversed() { closeExtra(slot) }
    }

    func closeSecond() { closeExtras() }

    func playPrevious() {
        guard let previous else { return }
        play(previous)
    }

    /// Os últimos canais vistos, sem o que está a dar: o primeiro é o de antes dele (a fila por baixo da barra do player). [before]: o
    /// canal que se deixou agora mesmo na fila, que só passa a [previous] quando se fica nele uns segundos.
    func watchedLately(before: String?) -> [Channel] {
        let left = before == current?.key ? nil : before
        return library?.watchedLately(playing: current?.key, before: left ?? previous?.key) ?? []
    }

    func channels(in group: String) -> [Channel] {
        guard let library else { return [] }
        if let made = libraryMade?.channels[group] { return made }
        let channels = library.channels(in: group)
        libraryMade?.channels[group] = channels
        return channels
    }

    func isFavorite(_ channel: Channel) -> Bool {
        guard let id = content?.playlist.id else { return false }
        return favorites[id]?.contains(channel.key) ?? false
    }

    /// A estrela (o Menu, o manter OK…): com várias listas de favoritos ligadas pergunta primeiro a lista
    /// ([favoritePicker]); senão junta/tira dos Favoritos.
    func toggleFavorite(_ channel: Channel) {
        if prefs.favoriteListsOn, content != nil {
            favoritePicker = channel
            return
        }
        toggleMainFavorite(channel)
    }

    /// Junta/tira dos Favoritos de sempre (sem perguntar a lista).
    /// [quiet]: sem o aviso (vê-se o visto na lista de onde se mudou).
    func toggleMainFavorite(_ channel: Channel, quiet: Bool = false) {
        guard let id = content?.playlist.id else { return }
        var list = favorites[id] ?? []
        let added = !list.contains(channel.key)
        if added { list.append(channel.key) } else { list.removeAll { $0 == channel.key } }
        favorites[id] = list
        if !quiet { notifyFavorite(added ? strings.favoriteAdded(channel.name) : strings.favoriteRemoved(channel.name), channel, added) }
        saveFavorites()
    }

    /// Um favorito posto ou tirado, dos Favoritos de sempre ou da lista [list].
    private func notifyFavorite(_ text: String, _ channel: Channel, _ added: Bool, list: String? = nil) {
        notify(AppNotice(text, added ? .star : .unstar, channel: channel, title: strings.r(added ? "favorite_added_title" : "favorite_removed_title"),
                         sub: [channel.name, list].compactMap { $0 }.joined(separator: " · "), key: "favorite"))
    }

    // MARK: Várias listas de favoritos (Definições → Canais, desligado por defeito)

    /// As listas de favoritos extra da lista aberta (nenhuma com a opção desligada).
    var favoriteLists: [FavoriteList] { library?.favoriteLists ?? [] }

    func isInFavoriteList(_ channel: Channel, _ listId: String) -> Bool {
        favoriteLists.first { $0.id == listId }?.keys.contains(channel.key) ?? false
    }

    private func saveFavoriteLists(_ playlistId: String, _ lists: [FavoriteList]) {
        var all = prefs.favoriteLists
        all[playlistId] = lists
        setPref(FavoriteLists.key, FavoriteLists.json(all))
    }

    /// Põe ou tira o canal da lista [listId] (com aviso, como os Favoritos).
    func toggleInFavoriteList(_ channel: Channel, _ listId: String, quiet: Bool = false) {
        guard let id = content?.playlist.id else { return }
        let lists = prefs.favoriteLists[id] ?? []
        guard let name = lists.first(where: { $0.id == listId })?.name else { return }
        let (updated, added) = FavoriteLists.toggle(lists, id: listId, key: channel.key)
        saveFavoriteLists(id, updated)
        guard !quiet else { return }
        notifyFavorite(added ? strings.r("favorite_list_added", channel.name, name) : strings.r("favorite_list_removed", channel.name, name), channel, added, list: name)
    }

    /// Uma lista nova ("Lista 2"…), já com [channel] se vier; nil se já há o máximo.
    @discardableResult
    func addFavoriteList(with channel: Channel? = nil, quiet: Bool = false) -> FavoriteList? {
        guard let id = content?.playlist.id else { return nil }
        let lists = prefs.favoriteLists[id] ?? []
        let listId = FavoriteLists.makeId()
        var updated = FavoriteLists.add(lists, id: listId, name: FavoriteLists.nextName(lists, base: strings.r("favorite_list_base")))
        if updated.count == lists.count { return nil }
        if let channel { updated = FavoriteLists.toggle(updated, id: listId, key: channel.key).lists }
        saveFavoriteLists(id, updated)
        let made = updated.first { $0.id == listId }
        if !quiet, let channel, let made { notifyFavorite(strings.r("favorite_list_added", channel.name, made.name), channel, true, list: made.name) }
        return made
    }

    func renameFavoriteList(_ listId: String, to name: String) {
        guard let id = content?.playlist.id else { return }
        saveFavoriteLists(id, FavoriteLists.rename(prefs.favoriteLists[id] ?? [], id: listId, name: name))
    }

    func removeFavoriteList(_ listId: String) {
        guard let id = content?.playlist.id else { return }
        saveFavoriteLists(id, FavoriteLists.remove(prefs.favoriteLists[id] ?? [], id: listId))
    }

    /// Move um favorito [delta] posições (−1 = para cima).
    func moveFavorite(_ channel: Channel, by delta: Int) {
        guard let id = content?.playlist.id, var list = favorites[id], let from = list.firstIndex(of: channel.key) else { return }
        let to = min(max(from + delta, 0), list.count - 1)
        guard to != from else { return }
        list.insert(list.remove(at: from), at: to)
        favorites[id] = list
        saveFavorites()
    }

    private func saveFavorites() {
        if isLocal {
            persistLocal()
            return
        }
        let body = JSON.object(favorites.mapValues { JSON.strings($0) })
        enqueueSave { [weak self] in
            guard let self else { return }
            do {
                let (status, _) = try await self.backend.updateProfile(["favorites": body])
                if !(200..<300).contains(status), status != 401 { self.showToast(self.strings.saveFailed(status), .warning) }
            } catch {
                self.showToast(self.strings.saveOffline, .warning)
            }
        }
    }

    /// O logótipo a mostrar: o escolhido no canal, senão o da origem geral (guia ou país), senão o da lista.
    func logo(for channel: Channel) -> URL? {
        guard let id = content?.playlist.id else { return channel.logo.flatMap(URL.init(string:)) }
        if let chosen = prefs.channelLogos["\(id):\(channel.key)"] {
            return URL(string: chosen.isEmpty ? (channel.logo ?? "") : chosen)
        }
        let source = prefs.logoSource
        if source == Prefs.LogoSource.guide, let icon = epgMappings[channel.key]?.icon {
            return URL(string: icon)
        }
        if Prefs.LogoSource.isCountry(source) {
            if let m = epgMappings[channel.key], let icon = m.icon, m.country?.lowercased() == source.lowercased() { return URL(string: icon) }
            if let c = countryLogos, c.key == "\(id):\(source)", let icon = c.logos[channel.key] { return URL(string: icon) }
        }
        return channel.logo.flatMap(URL.init(string:))
    }

    // MARK: Guia da conta: trocar o guia e o logótipo de um canal (só com conta)

    enum EpgResult<T> {
        case ok(T)
        case error(String)
    }

    private func epgCall<T>(_ work: () async throws -> T) async -> EpgResult<T> {
        do {
            return .ok(try await work())
        } catch let rejected as Backend.Rejected {
            // Limites da conta (associações, países novos): a frase do servidor em vez do código.
            if let message = rejected.message { return .error(message) }
            if rejected.status == 429 { return .error(strings.r("too_many_requests")) }
            return .error(strings.t("The guide server answered %@", "O servidor do guia respondeu %@", "\(rejected.status)"))
        } catch Backend.Failure.http(let code) {
            return .error(strings.t("The guide server answered %@", "O servidor do guia respondeu %@", "\(code)"))
        } catch {
            return .error(strings.t("No connection to the guide server", "Sem ligação ao servidor do guia"))
        }
    }

    /// Lê as associações da lista (uma vez por lista) e, se a origem dos logótipos for um país, os logótipos dele.
    private func loadEpgMappings(_ content: PlaylistContent) {
        let id = content.playlist.id
        Task {
            if mappingsLoadedFor != id {
                if case .ok(let map) = await epgCall({ try await backend.epgMappings(playlistId: id) }), self.content?.playlist.id == id {
                    epgMappings = map
                    mappingsLoadedFor = id
                }
            }
            await loadCountryLogos()
        }
    }

    /// Com um país em "Origem dos logótipos", associa os canais de guia desse país aos da lista (tvg-id ou nome).
    private func loadCountryLogos() async {
        guard let content, Prefs.LogoSource.isCountry(prefs.logoSource) else { return }
        let country = prefs.logoSource
        let key = "\(content.playlist.id):\(country)"
        if countryLogos?.key == key { return }
        var guide = countryGuide?.country == country ? countryGuide?.channels : nil
        if guide == nil, case .ok(let r) = await epgCountryChannels(country) {
            guide = r.channels.filter { $0.icon != nil }
            countryGuide = (country, guide ?? [])
        }
        guard let guide else { return }
        let channels = content.channels
        let logos = await Task.detached(priority: .utility) {
            Dictionary(Guide.match(channels, guide).compactMap { ch, g in g.icon.map { (ch.key, $0) } }, uniquingKeysWith: { a, _ in a })
        }.value
        guard self.content?.playlist.id == content.playlist.id else { return }
        countryLogos = (key, logos)
    }

    func epgSearch(_ query: String) async -> EpgResult<[EpgCountryResult]> {
        let q = query.trimmingCharacters(in: .whitespaces)
        if q.count < 2 { return .ok([]) }
        return await epgCall { try await backend.epgSearch(q) }
    }

    func epgSuggest(_ channel: Channel) async -> EpgResult<[EpgGuideChannel]> {
        guard let id = content?.playlist.id else { return .ok([]) }
        return await epgCall { try await backend.epgSuggest(playlistId: id, channelKey: channel.key, name: channel.name) }
    }

    func epgCountries() async -> EpgResult<[EpgCountryInfo]> {
        await epgCall { try await backend.epgCountries() }
    }

    func epgCountryChannels(_ country: String) async -> EpgResult<EpgCountryResult> {
        await epgCall { try await backend.epgCountryChannels(country) }
    }

    /// O guia de [channel] passa a ser o do canal de guia [guide] (de [country]). Grava na conta.
    func setEpgMapping(_ channel: Channel, country: String, guide: EpgGuideChannel) async -> Bool {
        guard let id = content?.playlist.id, let guideId = guide.id else { return false }
        let r = await epgCall { try await backend.putEpgMapping(playlistId: id, channelKey: channel.key, country: country, channelId: guideId, channelName: channel.name) }
        if case .error(let message) = r {
            showToast(message, .warning)
            return false
        }
        let name = guide.name ?? guideId
        epgMappings[channel.key] = EpgMapping(country: country, channelId: guideId, channelName: channel.name, guideName: name, icon: guide.icon)
        mappingsLoadedFor = id
        showToast(strings.t("%@ now uses the guide of %@", "%@ passa a usar o guia de %@", "\(channel.name)", "\(name)"), .done)
        refreshAccountGuide(again: guide.now == nil)
        return true
    }

    /// [channel] volta ao guia da lista.
    func removeEpgMapping(_ channel: Channel) async -> Bool {
        guard let id = content?.playlist.id else { return false }
        let r = await epgCall { try await backend.deleteEpgMapping(playlistId: id, channelKey: channel.key) }
        if case .error(let message) = r {
            showToast(message, .warning)
            return false
        }
        epgMappings.removeValue(forKey: channel.key)
        showToast(strings.t("%@ uses the playlist's guide again", "%@ volta ao guia da lista", "\(channel.name)"), .done)
        refreshAccountGuide(again: false)
        return true
    }

    /// A lista inteira passa a usar o guia de [country] (os canais com o mesmo tvg-id ou nome). Os já trocados ficam.
    func applyEpgCountry(_ country: String, name countryName: String) {
        guard let content else { return }
        let id = content.playlist.id
        showToast(strings.t("Matching channels with %@…", "A associar os canais a %@…", "\(countryName)"))
        Task {
            let guide: [EpgGuideChannel]
            switch await epgCountryChannels(country) {
            case .error(let message):
                showToast(message, .warning)
                return
            case .ok(let r):
                guide = r.channels.filter { $0.id != nil }
            }
            let matches = Guide.match(content.channels.filter { epgMappings[$0.key] == nil }, guide)
            if matches.isEmpty {
                showToast(strings.t("No channel of this playlist is in %@'s guide", "Nenhum canal desta lista está no guia de %@", "\(countryName)"), .warning)
                return
            }
            var added = 0
            var lastError: String?
            // Poucos pedidos de cada vez e com pausa: o servidor aceita 300 pedidos em 10 s.
            for start in stride(from: 0, to: matches.count, by: 4) {
                let chunk = Array(matches[start..<min(matches.count, start + 4)])
                for (ch, g) in chunk {
                    let r = await epgCall { try await backend.putEpgMapping(playlistId: id, channelKey: ch.key, country: country, channelId: g.id!, channelName: ch.name) }
                    switch r {
                    case .ok:
                        epgMappings[ch.key] = EpgMapping(country: country, channelId: g.id, channelName: ch.name, guideName: g.name, icon: g.icon)
                        added += 1
                    case .error(let message):
                        lastError = message
                    }
                }
                if added == 0, lastError != nil { break }
                try? await Task.sleep(for: .milliseconds(200))
            }
            mappingsLoadedFor = id
            showToast(added > 0 ? strings.t("%@ channels now use %@'s guide", "%@ canais passam a usar o guia de %@", "\(added)", "\(countryName)")
                      : lastError ?? strings.t("No connection to the guide server", "Sem ligação ao servidor do guia"), added > 0 ? .done : .warning)
            if added > 0 { refreshAccountGuide(again: true) }
        }
    }

    /// Todos os canais da lista voltam ao guia da lista.
    func resetEpgMappings() {
        guard let id = content?.playlist.id else { return }
        Task {
            var lastError: String?
            for key in Array(epgMappings.keys) {
                switch await epgCall({ try await backend.deleteEpgMapping(playlistId: id, channelKey: key) }) {
                case .ok: epgMappings.removeValue(forKey: key)
                case .error(let message): lastError = message
                }
            }
            showToast(lastError ?? strings.t("Every channel uses the playlist's guide again", "Todos os canais voltaram ao guia da lista"), lastError == nil ? .done : .warning)
            refreshAccountGuide(again: false)
        }
    }

    var hasAccount: Bool { backend.token != nil && !isLocal }

    // MARK: Relatórios

    enum ReportState: Equatable {
        case idle, sending
        case sent(String)
        case failed(String)
    }

    /// O último envio de um relatório (Definições → Conta).
    private(set) var report: ReportState = .idle

    /// Envia um relatório para a zona admin do site: o registo desta app e o do sistema (sem palavras-passe,
    /// utilizadores, tokens nem URLs das listas) e o que a pessoa escreveu. Com conta, fica ligado a ela.
    func sendReport(_ message: String) {
        guard report != .sending else { return }
        report = .sending
        var machine = utsname()
        uname(&machine)
        let model = withUnsafeBytes(of: machine.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
        let device = "\(UIDevice.current.systemName) \(UIDevice.current.systemVersion) · \(model)"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "?"
        let header = "GoatTV \(appVersion) (\(build)) · \(device)\n" +
            "Account: \(hasAccount ? "yes" : "no") · playlists: \(playlists.isEmpty ? "none" : playlists.map(\.type.rawValue).joined(separator: ", "))"
        var addresses: [String] = playlists.flatMap { [$0.server, $0.url, $0.epgUrl].compactMap { $0 } }
        if let guide = content?.guideUrl { addresses.append(guide) }
        let hosts: [String] = addresses.compactMap { BugReport.host(of: $0) }
        let values: [String] = playlists.flatMap { [$0.server, $0.username, $0.password, $0.url, $0.epgUrl, $0.serial, $0.deviceId, $0.deviceId2, $0.signature].compactMap { $0 } }
        let account: [String] = [backend.token, email].compactMap { $0 }
        let secrets = values + hosts + account
        let backend = backend
        let strings = strings
        Task {
            // O que o player fez nos últimos dias (o registo da app e o do sistema só têm os últimos minutos).
            let history = Journal.report
            let crash = CrashCapture.lastCrash
            let head = header + (crash.map { "\n\n--- Last unexpected close ---\n" + $0 } ?? "")
                + (history.isEmpty ? "" : "\n\n--- Playback history ---\n" + history) + "\n\n--- App ---\n" + DebugLog.text + "\n\n--- System ---\n"
            // Fora da interface: num registo grande, isto demora.
            let log = await Task.detached {
                BugReport.report(head: head, log: DebugLog.system(), secrets: secrets)
            }.value
            var body: [String: JSON] = [
                "app": .string("goattv"), "version": .string(appVersion), "platform": .string("apple-tv"),
                "device": .string(device), "log": .string(log),
            ]
            let text = String(message.trimmingCharacters(in: .whitespacesAndNewlines).prefix(2000))
            if !text.isEmpty { body["message"] = .string(text) }
            do {
                let id = try await backend.sendReport(body)
                DebugLog.add("Report \(id) sent")
                if crash != nil { CrashCapture.sent() }
                report = .sent(id)
            } catch Backend.ReportFailure.tooMany {
                report = .failed(strings.r("report_too_many"))
            } catch Backend.ReportFailure.http(let status) {
                report = .failed(strings.r("report_failed", "HTTP \(status)"))
            } catch {
                report = .failed(strings.r("report_failed", error.localizedDescription))
            }
        }
    }

    /// O guia da conta volta a ser pedido (mudou uma associação). Com [again], pede-o outra vez daqui a 90 s: um país
    /// que ainda não estava em uso só tem programas no servidor no minuto seguinte.
    private func refreshAccountGuide(again: Bool) {
        guard let id = content?.playlist.id else { return }
        let backend = self.backend
        let window = GuideWindow(prefs)
        Task { [weak self] in
            for attempt in 0..<(again ? 2 : 1) {
                if attempt > 0 { try? await Task.sleep(for: .seconds(90)) }
                guard let reply = try? await backend.epgGuide(playlistId: id, etag: nil), (200..<300).contains(reply.status) else { continue }
                let data = reply.data
                let etag = reply.etag
                let guide = await Task.detached { AccountGuide.parse(playlistId: id, etag: etag, data: data, window: window) }.value
                guard self?.content?.playlist.id == id else { return }
                self?.setGuide(account: guide)
            }
        }
    }

    /// Logótipo escolhido para [channel]: um URL, "" para o da lista, ou nil para seguir a origem geral.
    func channelLogoChoice(_ channel: Channel) -> String? {
        guard let id = content?.playlist.id else { return nil }
        return prefs.channelLogos["\(id):\(channel.key)"]
    }

    func setChannelLogo(_ channel: Channel, _ url: String?) {
        guard let id = content?.playlist.id else { return }
        var map = prefs.channelLogos
        map["\(id):\(channel.key)"] = url
        setPref("channel_logos", .object(map.mapValues { JSON.string($0) }))
    }

    /// Muda a origem dos logótipos (e, se for um país, vai buscar os dele).
    func setLogoSource(_ source: String?) {
        setPref("logo_source", source.map { JSON.string($0) })
        Task { await loadCountryLogos() }
    }

    // MARK: Reordenar grupos e canais

    /// Move um grupo [delta] posições (−1 = para cima).
    func moveGroup(_ groupId: String, _ delta: Int) {
        guard let id = content?.playlist.id, let library else { return }
        var ids = library.orderedGroups(includeHidden: true).map(\.id)
        guard let from = ids.firstIndex(of: groupId) else { return }
        let to = min(max(0, from + delta), ids.count - 1)
        guard from != to else { return }
        ids.insert(ids.remove(at: from), at: to)
        var order = prefs.groupOrder
        order[id] = ids
        setPref("group_order", .object(order.mapValues { JSON.strings($0) }))
    }

    func resetGroupOrder() {
        guard let id = content?.playlist.id, prefs.groupOrder[id] != nil else { return }
        var order = prefs.groupOrder
        order.removeValue(forKey: id)
        setPref("group_order", .object(order.mapValues { JSON.strings($0) }))
    }

    /// Move um canal [delta] posições dentro do grupo.
    func moveChannel(_ groupId: String, _ channelKey: String, _ delta: Int) {
        guard let id = content?.playlist.id, let library else { return }
        var keys = library.orderedChannels(groupId, includeHidden: true).map(\.key)
        guard let from = keys.firstIndex(of: channelKey) else { return }
        let to = min(max(0, from + delta), keys.count - 1)
        guard from != to else { return }
        keys.insert(keys.remove(at: from), at: to)
        var order = prefs.channelOrder
        order["\(id):\(groupId)"] = keys
        setPref("channel_order", .object(order.mapValues { JSON.strings($0) }))
    }

    func resetChannelOrder(_ groupId: String) {
        guard let id = content?.playlist.id, prefs.channelOrder["\(id):\(groupId)"] != nil else { return }
        var order = prefs.channelOrder
        order.removeValue(forKey: "\(id):\(groupId)")
        setPref("channel_order", .object(order.mapValues { JSON.strings($0) }))
    }

    // MARK: Último canal e recentes

    private func flushWatched() {
        guard let current, Date().timeIntervalSince(playingSince) >= Self.watchedSeconds else { return }
        watchTask?.cancel()
        saveLast(current, watched: true)
    }

    private func saveLast(_ channel: Channel, watched: Bool) {
        guard let playlistId = content?.playlist.id else { return }
        var changed = false
        // Só quando o canal mudou neste aparelho: uma TV ligada não desfaz o que se escolheu noutro.
        if session.lastPlaylist != playlistId || session.lastChannel != channel.key {
            let now = nowMs()
            session.lastPlaylist = playlistId
            session.lastChannel = channel.key
            session.lastAt = now
            settings["last_playlist"] = .string(playlistId)
            settings["last_channel"] = .string(channel.key)
            settings["last_channel_at"] = .number(Double(now))
            changed = true
        }
        if watched {
            let old = recents[playlistId] ?? []
            let updated = Array(([channel.key] + old.filter { $0 != channel.key }).prefix(Self.maxRecents))
            if updated != old {
                recents[playlistId] = updated
                settings["recent_channels"] = .object(recents.mapValues { JSON.strings($0) })
                changed = true
            }
        }
        if changed { saveSettings() }
    }

    // MARK: Gravar na conta

    /// Os pedidos à conta vão um de cada vez, pela ordem em que foram feitos.
    private func enqueueSave(_ work: @escaping @MainActor () async -> Void) {
        let previousTask = saveChain
        saveChain = Task { @MainActor in
            await previousTask?.value
            await work()
        }
    }

    /// Grava só o que mudou no `settings` desde a última vez, em `settings_merge`. Num 409 (alguém gravou
    /// entretanto, ex.: no site), põe as alterações daqui por cima das do servidor e tenta outra vez.
    private func saveSettings() {
        if isLocal {
            persistLocal()
            return
        }
        enqueueSave { [weak self] in
            guard let self else { return }
            for _ in 0..<4 {
                let base = self.syncedSettings
                let patch = SettingsMerge.diff(base, self.settings)
                if patch.isEmpty { return }
                var body: [String: JSON] = ["settings_merge": .object(patch)]
                if SettingsMerge.hasTopLevelArray(patch), let rev = self.settingsRev { body["settings_rev"] = .number(Double(rev)) }
                let result: (status: Int, body: JSON?)
                do {
                    result = try await self.backend.updateProfile(body)
                } catch {
                    return // sem rede: fica para a próxima gravação
                }
                let status = result.status
                let reply = result.body
                guard (200..<300).contains(status) || status == 409 else {
                    if status != 401 { self.showToast(self.strings.saveFailed(status), .warning) }
                    return
                }
                if let rev = reply?["settings_rev"]?.int { self.settingsRev = Int64(rev) }
                if let server = reply?["settings"]?.object {
                    let rebased = SettingsMerge.rebase(server: server, base: base, local: self.settings)
                    self.syncedSettings = server
                    if rebased != self.settings {
                        self.settings = rebased
                        self.applySettings()
                    }
                } else {
                    self.syncedSettings = SettingsMerge.apply(base, patch)
                }
                if (200..<300).contains(status) { return }
            }
        }
    }

    // MARK: Guia

    /// Os guias da lista aberta tal como estão agora, para os ler também fora da thread principal.
    private struct Guides: Sendable {
        let account: AccountGuide?
        let main: XMLTVGuide?
        let extra: XMLTVGuide?
        let short: [String: [EpgEntry]]
        let offsetMin: Int

        /// Os programas de um canal (guia da conta, da lista ou extra; senão o curto do Xtream), já com o desvio.
        func programmes(for channel: Channel) -> [EpgEntry] {
            var list = Guide.entries(for: channel, account: account, main: main, extra: extra)
            if list.isEmpty { list = short[channel.key] ?? [] }
            return Guide.shifted(list, minutes: offsetMin)
        }
    }

    private var guides: Guides {
        Guides(account: accountGuide, main: mainGuide, extra: extraGuide, short: shortEpg, offsetMin: prefs.epgOffsetMin)
    }

    func programmes(for channel: Channel) -> [EpgEntry] { guides.programmes(for: channel) }

    // MARK: Sports Hub

    @ObservationIgnored private let sportsEngine = SportsEngine()
    /// O último Sports Hub da lista aberta: o ecrã abre já com ele enquanto faz as contas de novo.
    private(set) var sportsLast: SportsHubData?
    @ObservationIgnored private var sportsLastPlaylist: String?
    /// Os canais ainda por tentar do jogo aberto no Sports Hub, se o que está a dar falhar.
    @ObservationIgnored private var sportsQueue: [String] = []
    @ObservationIgnored private var sportsPlaying: String?

    /// Os jogos do guia nos canais de desporto à vista (ver SportsHub.kt), com os canais pelo país e língua da pessoa.
    func sportsHub() async -> SportsHubData? {
        guard let content, let library else { return nil }
        let playlistId = content.playlist.id
        let all = library.channels(in: SpecialCategory.all)
        var groups: [String: String] = [:]
        for ch in all where groups[ch.categoryId] == nil { groups[ch.categoryId] = content.listedName(ch.categoryId) ?? "" }
        // Um grupo de desporto vale para os canais todos; senão vê-se o nome do canal (fora do main: são milhares).
        let groupList = groups
        let picked = await Task.detached(priority: .userInitiated) { () -> [Channel] in
            let sportsGroups = Set(groupList.filter { SportsEngine.isSportsChannel(name: "", group: $0.value) }.keys)
            return all.filter { sportsGroups.contains($0.categoryId) || SportsEngine.isSportsChannel(name: $0.name, group: "") }
        }.value
        let guides = self.guides
        let country = Locale.current.region?.identifier.lowercased()
        let language = String(strings.lang.prefix(2))
        let engine = sportsEngine
        let result = await Task.detached(priority: .userInitiated) {
            let sources = picked.map { (channel: $0, group: groupList[$0.categoryId] ?? "", entries: guides.programmes(for: $0)) }
            return engine.build(playlistId: playlistId, sources: sources, now: nowMs(), country: country, language: language)
        }.value
        if self.content?.playlist.id == playlistId {
            sportsLast = result
            sportsLastPlaylist = playlistId
        }
        return result
    }

    /// O último Sports Hub, se for da lista aberta.
    var sportsCached: SportsHubData? { sportsLastPlaylist == content?.playlist.id ? sportsLast : nil }

    /// Abre o jogo no primeiro canal (ou em `from`); se falhar, passa aos seguintes (ver explainPlaybackFailure).
    func playGame(_ game: SportsGameInfo, from key: String? = nil) {
        guard let content else { return }
        var keys = game.channels.map(\.key)
        if let key { keys = [key] + keys.filter { $0 != key } }
        let channels = keys.compactMap { content.byKey[$0] }
        guard let first = channels.first else { return }
        sportsQueue = channels.dropFirst().prefix(Self.maxSportsTries).map(\.key)
        sportsPlaying = first.key
        play(first, from: groupFor(first))
    }

    /// No Sports Hub, quantos canais de reserva se tentam a seguir ao primeiro.
    static let maxSportsTries = 4

    /// O canal falhou: se era um jogo do Sports Hub, abre o seguinte (e avisa) e devolve true.
    private func sportsFallback() -> Bool {
        guard let failed = current, failed.key == sportsPlaying, let content else { return false }
        while let key = sportsQueue.first {
            sportsQueue.removeFirst()
            if let next = content.byKey[key] {
                sportsPlaying = next.key
                showToast(strings.r("sports_trying", next.name))
                play(next, from: groupFor(next))
                return true
            }
        }
        sportsPlaying = nil
        return false
    }

    /// Quando começou o programa do guia do canal a dar que dá às [wallMs] (ms desde 1970), ou nil sem guia para essa hora.
    func programmeStart(at wallMs: Int64) -> Int64? {
        guard let current else { return nil }
        return programmes(for: current).first { $0.startMs <= wallMs && $0.endMs > wallMs }?.startMs
    }

    func nowNext(for channel: Channel) -> (now: EpgEntry?, next: EpgEntry?) {
        Guide.nowNext(programmes(for: channel))
    }

    /// Guias já atualizados desde que a app abriu (para "sempre que a app abre").
    @ObservationIgnored private var guidesChecked = Set<String>()

    /// Os guias de que a lista aberta precisa (ver loadGuides).
    private struct GuideRequest: Equatable {
        let playlistId: String
        let main: String?
        let extra: String?
        let window: GuideWindow
    }

    /// Abre os guias: primeiro os guardados em disco (logo), depois atualiza os que estão na hora (ou todos, com [force]).
    /// [force]: descarrega já. [window]: a janela do guia mudou, e o guia da conta pede-se todo (sem o ETag).
    private func loadGuides(force: Bool = false, window windowChanged: Bool = false) {
        guard let content else { return }
        let id = content.playlist.id
        let request = GuideRequest(playlistId: id, main: content.guideUrl, extra: prefs.extraEpg[id], window: GuideWindow(prefs))
        // Já se está a tratar destes mesmos (a lista atualizou-se por trás a meio do guia): não recomeça a descarga.
        if !force, guideRequest == request { return }
        guideTask?.cancel()
        guideRequest = request
        let reading = Task { [weak self] in
            guard let self else { return }
            await self.openSavedGuides(request)
        }
        guideReading = reading
        guideTask = Task(priority: force ? .userInitiated : .utility) { [weak self] in
            await reading.value
            guard let self, !Task.isCancelled else { return }
            await self.updateGuides(request, force: force, windowChanged: windowChanged)
            if !Task.isCancelled { self.guideRequest = nil }
        }
    }

    /// Os guias guardados em disco, lidos fora da thread principal (de um guia grande só se lê o índice: ver PackedProgrammes).
    private func openSavedGuides(_ request: GuideRequest) async {
        let id = request.playlistId
        let cache = self.cache
        let wanted = (account: accountGuide == nil, main: mainGuide == nil && request.main != nil, extra: extraGuide == nil && request.extra != nil)
        let saved = await Task.detached(priority: .userInitiated) {
            (account: wanted.account ? cache.load(AccountGuide.self, key: "guide-account-\(id)") : nil,
             main: wanted.main ? cache.load(XMLTVGuide.self, key: "guide-main-\(id)") : nil,
             extra: wanted.extra ? cache.load(XMLTVGuide.self, key: "guide-extra-\(id)") : nil)
        }.value
        guard content?.playlist.id == id else { return }
        if accountGuide == nil { accountGuide = saved.account }
        if mainGuide == nil, let guide = saved.main, guide.url == request.main { mainGuide = guide }
        if extraGuide == nil, let guide = saved.extra, guide.url == request.extra { extraGuide = guide }
        guideVersion += 1
    }

    private func updateGuides(_ request: GuideRequest, force: Bool, windowChanged: Bool) async {
        let id = request.playlistId
        let refreshHours = prefs.epgRefreshHours
        /// O guia [guide] de [url] ainda serve? (sem nenhum, ou de outro endereço, não)
        func due(_ key: String, _ guide: XMLTVGuide?, _ url: String) -> Bool {
            guard !force, let guide, guide.url == url else { return true }
            if refreshHours <= 0 { return !guidesChecked.contains(key) }
            return Date().timeIntervalSince(guide.fetchedAt) >= Double(refreshHours) * 3600
        }
        // Com os guias que há, renovar não tem pressa: primeiro o canal arranca, e se os canais também se estão a renovar,
        // primeiro eles (o guia procura-se pelos canais da lista).
        let missing = (request.main != nil && mainGuide?.url != request.main) || (request.extra != nil && extraGuide?.url != request.extra)
            || (hasAccount && accountGuide == nil)
        if !force, !missing {
            try? await Task.sleep(for: Calm.settle)
            await refreshTask?.value
        }
        func current() -> Bool { !Task.isCancelled && content?.playlist.id == id }
        guard current() else { return }

        // Guia da conta (associações feitas no site ou no Android): pequeno; com o ETag, um 304 não traz nada.
        if hasAccount, let reply = try? await backend.epgGuide(playlistId: id, etag: windowChanged ? nil : accountGuide?.etag),
           (200..<300).contains(reply.status) {
            let cache = self.cache
            let guide = try? await Calm.run {
                let guide = AccountGuide.parse(playlistId: id, etag: reply.etag, data: reply.data, window: request.window)
                let key = "guide-account-\(id)"
                return cache.save(guide, as: key) ? cache.load(AccountGuide.self, key: key) ?? guide : guide
            }
            guard current() else { return }
            if let guide { setGuide(account: guide) }
        }
        if let url = request.main, due("main:\(id)", mainGuide, url), let guide = await downloadGuide(url, as: "guide-main-\(id)", window: request.window) {
            guard current() else { return }
            guidesChecked.insert("main:\(id)")
            if !guide.programmes.isEmpty || mainGuide?.url != url { setGuide(main: guide) }
        }
        if let url = request.extra, due("extra:\(id)", extraGuide, url), let guide = await downloadGuide(url, as: "guide-extra-\(id)", window: request.window) {
            guard current() else { return }
            guidesChecked.insert("extra:\(id)")
            if !guide.programmes.isEmpty || extraGuide?.url != url { setGuide(extra: guide) }
        }
    }

    /// Descarrega o guia de [url], só com os canais da lista aberta, e guarda-o em [key]; nil se falhou.
    private func downloadGuide(_ url: String, as key: String, window: GuideWindow) async -> XMLTVGuide? {
        guard let channels = content?.channels else { return nil }
        let loader = self.loader
        let cache = self.cache
        let started = Date()
        let guide = try? await Calm.run {
            let guide = try await loader.loadGuide(url: url, channels: channels, window: window)
            // O que se acabou de gravar lê-se do ficheiro: assim o guia não fica em memória.
            if !guide.programmes.isEmpty, cache.save(guide, as: key) { return cache.load(XMLTVGuide.self, key: key) ?? guide }
            return guide
        }
        if let guide { DebugLog.add("Guide: \(guide.programmes.count) channels in \(Int(Date().timeIntervalSince(started) * 1000)) ms") }
        return guide
    }

    private func setGuide(account: AccountGuide? = nil, main: XMLTVGuide? = nil, extra: XMLTVGuide? = nil) {
        if let account { accountGuide = account }
        if let main { mainGuide = main }
        if let extra { extraGuide = extra }
        guideVersion += 1
        // As séries marcam os programas novos que o guia vai trazendo.
        recordings.expandSeries { [weak self] rule, entry in self?.seriesInstance(rule, entry) }
    }

    /// Canal Xtream sem guia: pede os próximos programas ao servidor.
    private func loadShortEpgIfNeeded(_ channel: Channel) {
        guard let content, content.playlist.type != .m3u, let streamId = channel.streamId, shortEpg[channel.key] == nil,
              !hasGuide(channel) else { return }
        let loader = self.loader
        let playlist = content.playlist
        let reading = guideReading
        Task { [weak self] in
            // O guia guardado ainda se está a ler: quase sempre tem este canal, e escusa-se o pedido.
            await reading?.value
            guard let self, self.content?.playlist.id == playlist.id, self.shortEpg[channel.key] == nil, !self.hasGuide(channel) else { return }
            self.shortEpg[channel.key] = []
            guard let list = try? await (playlist.type == .stalker ? loader.stalker.shortEpg(playlist, streamId: streamId) : loader.shortEpg(playlist, streamId: streamId)), !list.isEmpty else { return }
            self.shortEpg[channel.key] = list
            self.guideVersion += 1
        }
    }

    private func hasGuide(_ channel: Channel) -> Bool {
        !Guide.entries(for: channel, account: accountGuide, main: mainGuide, extra: extraGuide).isEmpty
    }

    // MARK: Avisos

    /// "Limpar failovers" (Definições): esquece as fontes que falharam, no histórico de cada fonte e no Modo TV Pro. Os
    /// canais voltam a abrir primeiro pela lista principal (como no Android).
    func clearFailovers() {
        sourceHistory.clear()
        proHealth.clear()
        showToast(strings.r("failovers_cleared"), .done)
    }

    /// Um aviso curto, na ilha.
    func notify(_ notice: AppNotice) {
        // (A ilha está a mostrar de que fonte ele dá: não é preciso dizê-lo outra vez.)
        if notice.mark == .source, notice.key == "source", island.tellsSource, island.big?.part.key == "connection" { return }
        island.say(notice.part)
    }

    /// Uma frase.
    func showToast(_ message: String, _ mark: NoticeMark = .info) { notify(AppNotice(message, mark)) }

    /// A app vai para segundo plano: guarda o canal, para o vídeo (liberta a ligação Xtream), fecha o segundo canal
    /// e devolve a TV ao modo normal.
    func didEnterBackground() {
        stopLiveConfig()
        // O sistema não deixa gravar em segundo plano: as gravações param aqui (com uns segundos para fechar os ficheiros).
        if !recordings.active.isEmpty || recordings.airedNow != nil {
            let task = UIApplication.shared.beginBackgroundTask(withName: "recordings")
            Task { @MainActor in
                for _ in 0..<40 where !self.recordings.active.isEmpty || self.recordings.airedNow != nil { try? await Task.sleep(for: .milliseconds(250)) }
                UIApplication.shared.endBackgroundTask(task)
            }
        }
        recordings.appEnded()
        updateTopShelf()
        flushWatched()
        closeSecond()
        (hiddenAt, hiddenPlaying) = (.now, player.state != .idle)
        // No Picture in Picture o canal continua a dar fora da app; para (e liberta a ligação) quando ele fechar.
        keptForPip = player.inPictureInPicture
        #if os(iOS)
        // Uma rádio continua só com o som (em segundo plano e com o ecrã bloqueado: os controlos ficam no ecrã bloqueado).
        keptForRadio = !keptForPip && isRadio && player.state != .idle
        // "Ouvir em segundo plano": qualquer canal continua só com o som (a imagem pára, a ligação fica). O PiP ganha.
        keptForSound = !keptForPip && !keptForRadio && backgroundAudioOn && player.state != .idle
        #endif
        if keptForRadio {
            // A rádio continua.
        } else if keptForSound {
            player.soundOnly = true
        } else if keptForPip {
            player.onPipEnded = { [weak self] in
                guard let self, self.backgrounded else { return }
                self.player.stop()
            }
        } else {
            player.stop()
        }
        backgrounded = true
    }

    @ObservationIgnored private(set) var backgrounded = false
    /// Ao ir para segundo plano o canal estava no Picture in Picture e continuou a dar.
    @ObservationIgnored private var keptForPip = false
    /// Ao ir para segundo plano dava uma rádio, que continuou (só o iPhone).
    @ObservationIgnored private var keptForRadio = false
    /// Ao ir para segundo plano o canal continuou só com o som ("Ouvir em segundo plano", só o iPhone).
    @ObservationIgnored private var keptForSound = false

    /// "Ouvir em segundo plano" escolhido no leitor do iPhone, só até a app fechar; nil = o das definições.
    private(set) var backgroundAudioSession: Bool?

    /// Com a app em segundo plano, um canal com imagem continua só com o som (o da sessão, ou Prefs.backgroundAudio).
    var backgroundAudioOn: Bool { backgroundAudioSession ?? prefs.backgroundAudio }

    func setBackgroundAudioSession(_ on: Bool) {
        backgroundAudioSession = on
    }

    /// De volta à app: o canal (ou o catch-up) volta a dar.
    func didBecomeActive() {
        startLiveConfig()
        recordings.appActive()
        checkForUpdate()
        guard backgrounded else { return }
        backgrounded = false
        let away = hiddenAt.map { ContinuousClock.now - $0 } ?? .zero
        // A imagem volta já (na imagem-chave do momento), também no canal que se abrir a seguir.
        let keptSound = keptForSound
        keptForSound = false
        player.soundOnly = false
        // Voltou do Picture in Picture (ou da rádio, ou do som em segundo plano): o canal nunca parou.
        if keptForPip || keptForRadio || keptSound, player.state != .idle {
            // Como no Android: ao abrir a app, a imagem volta da janela pequena para a página.
            if keptForPip { player.leavePictureInPicture() }
            keptForPip = false
            keptForRadio = false
            return
        }
        keptForPip = false
        keptForRadio = false
        if away >= Self.relockAfter { relock() }
        guard screen == .player, let current else { return }
        // (Sem nada a dar quando se saiu, um canal que pede o PIN fica por abrir.)
        if !hiddenPlaying, library?.asksPin(current) == true { return }
        // Parado para gravar um programa que já deu: continua a gravar.
        if airedHold != nil { return }
        if let cu = catchup, !asksPin(cu) {
            var resume = cu
            resume.positionMs = catchupPosition
            startCatchup(resume)
        } else {
            reopen(current)
        }
    }

    // MARK: Top Shelf

    /// Canal escolhido na Top Shelf, à espera da lista dele.
    @ObservationIgnored private var pendingOpen: (playlist: String, key: String)?

    /// Canal pedido à Siri ("põe a RTP 1 na GoatTV"), à espera de a lista carregar: o nome dito.
    @ObservationIgnored private var pendingName: String?

    /// Um canal aberto de fora (notificação, Siri, link): o iPhone sai do ecrã inicial para o mostrar. Fica ligado até o
    /// ecrã o tratar (ao arrancar pela notificação, o ecrã ainda não existe).
    var openedFromOutside = false

    /// Aberto pela notificação do lembrete (iPhone): o lembrete desse canal já fez o que tinha a fazer, o cartão não aparece.
    private func consumeReminderOpened(_ key: String) {
        if let due = dueReminder(nowMs()), due.channelKey == key {
            reminders.removeAll { $0 == due }
            saveReminders()
        }
    }

    /// Siri (ver PlayChannelIntent, iPhone): abre o canal da lista aberta com esse nome, como o "Enviar para a TV" (o nome
    /// igual, ou o que a comparação das listas de reserva acha sem dúvida). Grupos bloqueados e canais escondidos ficam de
    /// fora; um canal com PIN pede o PIN. Com a lista a carregar, fica para quando carregar.
    func playByName(_ name: String) {
        let wanted = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !wanted.isEmpty else { return }
        guard let content, let library else {
            pendingName = wanted
            return
        }
        let allowed = content.channels
            .filter { !library.isGroupLocked($0.categoryId) && !library.isGroupHidden($0.categoryId) && !library.isChannelHidden($0) }
        let pool = allowed.map { ChannelMatch.Entry($0, in: content) }
        // Dito só em parte ("Lumen" para "Lumen Cinema"): serve quando um só canal tem esse nome.
        var seen = Set<String>()
        let partial = allowed.filter { $0.name.localizedCaseInsensitiveContains(wanted) && seen.insert($0.key).inserted }
        guard let channel = TvSend.byName(wanted, pool: pool).flatMap({ content.byKey[$0] }) ?? (partial.count == 1 ? partial[0] : nil) else {
            showToast(strings.r("no_channel_number", wanted), .warning)
            return
        }
        play(channel, from: groupFor(channel))
        openedFromOutside = true
    }

    /// goattv://play?playlist=<id>&channel=<channelKey> (um canal da Top Shelf): abre-o. goattv://play?name=<nome>: pela Siri.
    func open(_ url: URL) {
        if url.scheme == "goattv", url.host == "play",
           let name = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.first(where: { $0.name == "name" })?.value {
            playByName(name)
            return
        }
        guard url.scheme == "goattv", url.host == "play",
              let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems,
              let playlistId = query.first(where: { $0.name == "playlist" })?.value,
              let key = query.first(where: { $0.name == "channel" })?.value else { return }
        if let content, content.playlist.id == playlistId {
            if let channel = content.byKey[key] {
                play(channel, from: groupFor(channel))
                consumeReminderOpened(key)
                openedFromOutside = true
            }
            return
        }
        pendingOpen = (playlistId, key)
        if content != nil, let playlist = playlists.first(where: { $0.id == playlistId }) { switchPlaylist(playlist) }
    }

    /// O que a Top Shelf mostra ("continuar a ver" com os recentes, e os favoritos da lista em uso, sem escondidos nem bloqueados), no App Group
    /// partilhado com a extensão. Fica lá sem PIN e depois de a app fechar, por isso conta o bloqueio tal como está nas
    /// definições, mesmo que esteja desbloqueado nesta sessão. Sem App Group (a IPA normal), não faz nada.
    func updateTopShelf() {
        guard hasTopShelf, let content, let dir = AppGroup.container()?.url else { return }
        func items(_ keys: [String]) -> JSON {
            let channels = keys.compactMap { content.byKey[$0] }
                .filter { !isChannelHidden($0) && !prefs.isLocked(content.playlist.id, $0.categoryId) && !prefs.isChannelMarkedLocked(content.playlist.id, $0.key) }
            return .array(channels.prefix(12).map { ch in
                var item: [String: JSON] = ["key": .string(ch.key), "name": .string(ch.name)]
                if let logo = logo(for: ch) { item["logo"] = .string(logo.absoluteString) }
                if let now = nowNext(for: ch).now { item["now"] = .string(now.title) }
                return .object(item)
            })
        }
        let id = content.playlist.id
        let shelf = JSON.object([
            "playlist": .string(id),
            "sections": .array([
                // Primeiro o que se estava a ver (o último canal à cabeça), depois os favoritos.
                .object(["title": .string(strings.continueWatching), "items": items(recents[id] ?? [])]),
                .object(["title": .string(strings.favorites), "items": items(favorites[id] ?? [])]),
            ]),
        ])
        do {
            try shelf.encoded().write(to: dir.appendingPathComponent("topshelf.json"), options: .atomic)
        } catch {
            NSLog("GoatTV TopShelf: não deu para gravar: %@", "\(error)")
        }
        #if os(tvOS)
        TVTopShelfContentProvider.topShelfContentDidChange()
        #endif
    }

    /// Tira da Top Shelf o que lá ficou (ao terminar sessão, ou sem listas). Sem App Group, não faz nada.
    private func clearTopShelf() {
        guard hasTopShelf, let dir = AppGroup.container()?.url else { return }
        try? FileManager.default.removeItem(at: dir.appendingPathComponent("topshelf.json"))
        try? FileManager.default.removeItem(at: dir.appendingPathComponent("topshelf-cards", isDirectory: true))
        #if os(tvOS)
        TVTopShelfContentProvider.topShelfContentDidChange()
        #endif
    }

    /// Para o diagnóstico (Definições → Conta → Top Shelf): a extensão, os App Groups da assinatura e o que a
    /// extensão fez da última vez. nil sem extensão (a IPA normal).
    struct TopShelfStatus {
        var appGroups: [String]?
        var extensionGroups: [String]?
        var shared: String?
        var lastRun: String?
    }

    /// Só a IPA com a Top Shelf traz a extensão (há serviços de assinatura que não assinam extensões, por isso a normal vai sem ela).
    private var hasTopShelf: Bool {
        Bundle.main.builtInPlugInsURL.map { FileManager.default.fileExists(atPath: $0.appendingPathComponent("TopShelf.appex").path) } ?? false
    }

    var topShelfStatus: TopShelfStatus? {
        guard let plugins = Bundle.main.builtInPlugInsURL,
              let ext = Bundle(url: plugins.appendingPathComponent("TopShelf.appex")) else { return nil }
        let container = AppGroup.container()
        var lastRun: String?
        if let url = container?.url.appendingPathComponent(AppGroup.statusFile),
           let data = try? Data(contentsOf: url),
           let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: String] {
            lastRun = [json["time"], json["status"]].compactMap { $0 }.joined(separator: " · ")
        }
        return TopShelfStatus(appGroups: AppGroup.profileGroups(), extensionGroups: AppGroup.profileGroups(ext),
                              shared: container?.id, lastRun: lastRun)
    }

    // MARK: Versão nova

    /// A versão mais recente com IPA, se for mais nova do que esta (Definições mostram-na no topo).
    private(set) var updateVersion: String?
    @ObservationIgnored private var updateCheckedAt: Date?

    /// Versão nova encontrada sozinha, por avisar, com as novidades das notas da versão: um cartão na
    /// ilha (ver UpdateReadyNotice, e UpdateNotice no iPhone e no Mac).
    struct UpdateNotice: Equatable {
        let version: String
        let highlights: [String]
    }

    private(set) var updateNotice: UpdateNotice?

    func dismissUpdateNotice() {
        updateNotice = nil
    }

    /// Vê se há versão nova (no máximo de 12 em 12 h). Na Apple TV não se instala por dentro da app: avisa uma vez
    /// por versão (o cartão no player da TV, a folha no iPhone) e as Definições dizem onde a ir buscar.
    /// [force]: pedida nas Definições ("Procurar atualizações"): procura já e diz se não há nada novo.
    func checkForUpdate(force: Bool = false) {
        #if DEBUG
        if UserDefaults.standard.string(forKey: "UITestPlaylist") != nil {
            // (-UITestUpdate 1: uma versão nova a fingir.)
            guard UserDefaults.standard.bool(forKey: "UITestUpdate") else { return }
            Task { [weak self] in
                try? await Task.sleep(for: .seconds(14))
                self?.updateNotice = UpdateNotice(version: "1.2", highlights: ["Menus come out of the button you press", "Pull the channel down to make it small", "Backup channels in one list"])
            }
            return
        }
        #endif
        // A versão do TestFlight atualiza-se pelo TestFlight: nunca procura a IPA do GitHub (nem o aviso nem o
        // "Descarrega o GoatTV.ipa" das Definições, que a Apple não aceita).
        #if TESTFLIGHT
        if force { showToast(strings.t("Updates arrive through TestFlight", "As atualizações chegam pelo TestFlight")) }
        return
        #endif
        if !force, let at = updateCheckedAt, Date().timeIntervalSince(at) < 12 * 3600 { return }
        updateCheckedAt = Date()
        let current = appVersion
        if force { showToast(strings.r("checking")) }
        Task { [weak self] in
            var request = URLRequest(url: AppUpdate.latestRelease)
            request.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
            request.timeoutInterval = 20
            guard let (data, response) = try? await URLSession.shared.data(for: request),
                  (response as? HTTPURLResponse)?.statusCode == 200,
                  let json = try? JSON.parse(data),
                  let version = AppUpdate.version(fromLatest: json) else {
                if force { self?.showToast(self?.strings.r("update_check_failed") ?? "", .warning) }
                return
            }
            guard AppUpdate.isNewer(version, than: current) else {
                if force { self?.showToast(self?.strings.r("up_to_date") ?? "", .done) }
                return
            }
            let highlights = AppUpdate.highlights(AppUpdate.notes(fromLatest: json))
            guard let self else { return }
            if force { self.showToast(self.strings.r("update_to", version)) }
            self.updateVersion = version
            guard UserDefaults.standard.string(forKey: "update.notified") != version else { return }
            UserDefaults.standard.set(version, forKey: "update.notified")
            // Depois de a lista abrir, para o aviso não se perder no ecrã de carregar.
            try? await Task.sleep(for: .seconds(8))
            self.updateNotice = UpdateNotice(version: version, highlights: highlights)
        }
    }
}

#if os(tvOS)
// MARK: GoatRemote (o comando no telemóvel, ver PhoneChannels)

@MainActor
extension AppModel {
    /// Há canais para o telemóvel: a lista está no ecrã, não a carregar nem na ativação.
    func phoneReady() -> Bool { content != nil && screen == .player }

    /// Os grupos e canais como o ecrã os mostra, sem os escondidos nem os bloqueados nas definições (mesmo desbloqueados).
    func phoneChannelList() -> PhoneChannelList? {
        guard phoneReady(), let content, let library else { return nil }
        let id = content.playlist.id
        var logos: [String: String] = [:]
        let groups = library.orderedGroups(includeHidden: false)
            .filter { !PhoneChannelList.isLockedSetting(prefs, id, $0.id) }
            .map { (group: ChannelGroup) -> PhoneChannelList.Group in
                let channels = library.channels(in: group.id)
                for ch in channels { logos[ch.key] = logo(for: ch)?.absoluteString ?? "" }
                let named = group.id == PlaylistContent.others ? ChannelGroup(id: group.id, name: strings.others) : group
                return PhoneChannelList.Group(named, channels)
            }
        return PhoneChannelList(
            playlist: content.playlist,
            groups: groups,
            prefs: prefs,
            favorites: Set(favorites[id] ?? []),
            lists: library.favoriteLists,
            current: current?.key,
            logos: logos,
            byKey: content.byKey
        )
    }

    /// O canal [key] da lista aberta, se o telemóvel o puder ver e abrir (nunca pede o PIN).
    func phoneChannel(_ key: String) -> Channel? {
        guard phoneReady(), let content, let channel = content.byKey[key],
              PhoneChannelList.allowed(prefs, content.playlist.id, channel) else { return nil }
        return channel
    }

    /// O canal a ver (o mesmo que o /channels diria) e, com guia, o programa e o seguinte, para o /now. nil sem lista;
    /// sem canal (ou um que o telemóvel não pode ver) vai tudo a null.
    func phoneNow() -> Data? {
        guard phoneReady() else { return nil }
        guard let key = current?.key, let channel = phoneChannel(key) else { return PhoneChannelList.nowJSON(current: nil, now: nil, next: nil) }
        let (now, next) = nowNext(for: channel)
        return PhoneChannelList.nowJSON(current: channel.key, now: now, next: next)
    }

    /// O que está a dar e o seguinte em cada canal que o telemóvel vê, para o /guide (o JSON monta-se fora daqui).
    /// nil sem lista.
    func phoneGuideItems() -> [(key: String, now: EpgEntry?, next: EpgEntry?)]? {
        guard let list = phoneChannelList() else { return nil }
        var seen = Set<String>()
        var items: [(key: String, now: EpgEntry?, next: EpgEntry?)] = []
        for group in list.groups {
            for channel in group.channels where seen.insert(channel.key).inserted {
                guard let shown = phoneChannel(channel.key), shown.uid == channel.uid else { continue }
                let (now, next) = nowNext(for: shown)
                if now != nil || next != nil { items.append((channel.key, now, next)) }
            }
        }
        return items
    }

    /// O logótipo que o ecrã mostra para o canal [key], se o telemóvel o puder ver.
    func phoneLogoURL(_ key: String) -> String? {
        guard let channel = phoneChannel(key) else { return nil }
        return PhoneChannelList.logoURL(channel, logos: [channel.key: logo(for: channel)?.absoluteString ?? ""])
    }

    /// O telemóvel escolheu [channel]: como escolhê-lo na lista de canais (o último canal grava-se na mesma).
    func playFromPhone(_ channel: Channel) {
        play(channel, from: groupFor(channel))
    }

    /// "Enviar para a TV" (ver `TvSend`): abre o canal que a GoatTV do telemóvel estava a ver. Pela lista e chave
    /// quando esta TV tem essa lista (a mesma conta), senão pelo nome nos canais que se podem ver sem PIN; no Modo TV
    /// Pro procura-se na lista única. O código da resposta e o nome do canal aberto.
    func openFromPhone(_ request: TvSend.Request) -> (status: Int, name: String) {
        guard phoneReady(), let content else { return (TvSend.noLists, "") }
        let from = request.from.isEmpty ? strings.r("send_from_phone") : strings.r("send_from", request.from)
        let route = TvSend.route(request, openId: content.playlist.id, playlists: playlists.map(\.id), proOnTv: proMode)
        if route == .switchList {
            // A outra lista abre-se e o canal fica pendente até ela carregar (como um canal da Top Shelf).
            guard let playlist = playlists.first(where: { $0.id == request.playlist }) else { return (TvSend.notFound, "") }
            pendingOpen = (request.playlist, request.channel)
            switchPlaylist(playlist)
            showToast(from)
            return (TvSend.ok, request.name)
        }
        var channel = route == .here ? phoneChannel(request.channel) : nil
        if channel == nil {
            let pool = content.channels.filter { PhoneChannelList.allowed(prefs, content.playlist.id, $0) }.map { ChannelMatch.Entry($0, in: content) }
            channel = TvSend.byName(request.name, pool: pool).flatMap { phoneChannel($0) }
        }
        guard let channel else { return (TvSend.notFound, "") }
        playFromPhone(channel)
        showToast(from)
        return (TvSend.ok, channel.name)
    }
}
#endif

// MARK: Gravações

/// O que a app diz às gravações (o canal a ver, o guia das séries) e o que o ecrã lhes pede: gravar agora, marcar no
/// guia, ver, parar, apagar; e o cartão que pergunta antes de largar a ligação de uma gravação.
@MainActor
extension AppModel {
    fileprivate func wireRecordings() {
        let warnedKey = "recordings.warned"
        recordings.onEvent = { [weak self] event in
            guard let self else { return }
            let s = self.strings
            switch event {
            case .started(let info):
                #if os(tvOS)
                // A primeira vez: o tvOS pode apagar a cache (onde ficam as gravações) com pouco espaço.
                if !UserDefaults.standard.bool(forKey: warnedKey) {
                    UserDefaults.standard.set(true, forKey: warnedKey)
                    self.showToast(s.r("recording_now", info.title) + " · " + Self.cacheWarning(s), .record)
                    return
                }
                #endif
                self.notifyRecordingNow(info)
            case .finished(let info):
                if info.reason == RecordingReason.appEnded { return }
                if info.state == RecordingState.done || info.reason == RecordingReason.user {
                    let minutes = (info.fileEndMs - info.fileStartMs) / 60_000
                    self.notify(.of(s.r("recording_saved", info.title), info.title, .done, channel: self.channel(info.playlistId, info.channelKey),
                                    more: minutes > 0 ? s.r("minutes", "\(minutes)") : nil, key: "recording"))
                } else if info.reason == RecordingReason.lowSpace {
                    self.showToast(s.r("recording_stopped_space"), .warning)
                } else if info.savedAtMs != nil, info.state == RecordingState.failed {
                    self.showToast(s.r("recording_aired_failed", info.title), .warning)
                } else if info.state != RecordingState.failed || info.reason == RecordingReason.connection {
                    self.showToast(s.r("recording_stopped_connection"), .warning)
                }
            case .skipped(let r, let reason):
                switch reason {
                case RecordingPlan.skipUser: break
                case RecordingPlan.skipHls: self.showToast(s.r("recording_hls_only"), .warning)
                case RecordingPlan.skipSpace: self.showToast(s.r("recording_no_space"), .warning)
                case RecordingPlan.skipConnectionLimit:
                    self.showToast(s.r("recording_skipped", r.title) + " · " + s.r("second_one_connection"), .warning)
                default:
                    self.notify(.of(s.r("recording_skipped", r.title), r.title, .off, channel: self.channel(r.playlistId, r.channelKey), key: "recording"))
                }
            }
        }
        // Uma marcada noutro canal: ninguém disse que não, ou disse que sim; muda-se (também de lista, se for de outra).
        recordings.onSwitch = { [weak self] r in self?.openChannel(playlistId: r.playlistId, key: r.channelKey) }
        recordings.guide = { [weak self] playlistId, key in
            guard let self, let content = self.content, content.playlist.id == playlistId, let channel = content.byKey[key] else { return nil }
            return self.programmes(for: channel)
        }
        recordings.canOpenSource = { [weak self] r, switching in self?.canOpenScheduled(r, switching: switching) ?? true }
        recordings.beforeOwnFeed = { [weak self] in self?.player.releaseForRecording() }
        recordings.afterOwnFeed = { [weak self] in self?.player.reopenAfterRecording() }
        recordings.airedRoom = { [weak self] p in self?.airedRoom(p) ?? .full }
        recordings.airedOrigin = { [weak self] p in
            guard let self, let content = self.content, content.playlist.id == p.playlistId, let channel = content.byKey[p.channelKey] else { return nil }
            return self.airedOrigin(channel, p)
        }
        recordings.inUse = { [weak self] info in
            guard let self else { return false }
            return self.catchup?.recording == self.recordings.files.videoFile(info.id).absoluteString
        }
    }

    // MARK: Gravar um programa que já deu (ver AiredProgramme)

    /// Dá para gravar: ainda não acabou, ou já deu e o servidor tem-no.
    func canRecord(_ channel: Channel, _ entry: EpgEntry) -> Bool { entry.endMs > nowMs() || canCatchup(channel, entry) }

    /// Pede a gravação de [entry], que já deu; pedida, desiste dela.
    private func recordAired(_ channel: Channel, _ entry: EpgEntry) {
        let s = strings
        guard let id = content?.playlist.id, canCatchup(channel, entry) else { return }
        if let p = recordings.schedule.aired.first(where: { $0.same(id, channel.key, entry.startMs) }) { return cancelAired(p.id) }
        if asksPin(channel, { [weak self] in self?.recordAired(channel, entry) }) { return }
        if let info = recordings.list.first(where: { $0.playlistId == id && $0.channelKey == channel.key && $0.programmeStartMs == entry.startMs && $0.state == RecordingState.done }) {
            return showToast(s.r("recording_saved", info.title), .done)
        }
        let now = nowMs(), w = AiredRecording.window(entry.startMs, entry.endMs, prefs.recordPaddingBeforeMin, prefs.recordPaddingAfterMin, now: now)
        let p = AiredProgramme(id: RecordingManager.newId(now), playlistId: id, channelKey: channel.key, channelName: channel.name, logo: logoString(channel), title: entry.title,
                               startMs: entry.startMs, endMs: entry.endMs, fromMs: w.fromMs, toMs: w.toMs, groupId: channel.categoryId)
        let busy = airedRoom(p) == .full
        recordings.addAired(p)
        if busy { airedAsk = p } else { notify(.of(s.r("recording_now", p.title), p.title, .record, channel: channel, key: "recording")) }
    }

    /// A resposta a [airedAsk]: já ([now]: o canal pára enquanto se grava; [say]: diz-se num aviso), ou quando ninguém estiver a ver.
    func answerAired(now: Bool, say: Bool = false) {
        guard let p = airedAsk else { return }
        airedAsk = nil
        guard recordings.schedule.aired.contains(where: { $0.id == p.id }) else { return }
        if now {
            recordings.airedFirst(p.id)
            holdForAired(p.id)
            if say { notify(.of(strings.r("recording_now", p.title), p.title, .record, channel: channel(p.playlistId, p.channelKey), key: "recording")) }
        } else {
            let waits = strings.r("recording_waits")
            notify(AppNotice(waits, .record, channel: channel(p.playlistId, p.channelKey), title: p.title, sub: waits, key: "recording"))
        }
    }

    func cancelAired(_ id: String) {
        if airedAsk?.id == id { airedAsk = nil }
        recordings.cancelAired(id)
        showToast(strings.r("recording_cancelled"), .off)
    }

    /// "Hoje 21:00", "sáb. 27 21:00".
    func dayTime(_ ms: Int64) -> String {
        let s = strings, date = Date(timeIntervalSince1970: Double(ms) / 1000), cal = Calendar.current
        let day: String
        if cal.isDateInToday(date) { day = s.r("today") } else if cal.isDateInYesterday(date) { day = s.r("yesterday") } else if cal.isDateInTomorrow(date) { day = s.r("tomorrow") } else {
            let f = DateFormatter()
            f.locale = s.locale
            f.setLocalizedDateFormatFromTemplate("EEEd")
            day = f.string(from: date)
        }
        return day + " " + Self.time(ms)
    }

    /// A linha de baixo de um programa que já deu, por gravar: canal, dia e hora, quanto já tem e, sem ser o que se está a copiar, porque espera.
    func airedLine(_ p: AiredProgramme) -> String {
        let live = recordings.airedNow.flatMap { $0.id == p.id ? $0 : nil }, percent = (live ?? p).percent
        var parts = [p.channelName, "\(dayTime(p.startMs)) – \(Self.time(p.endMs))"]
        if live != nil || percent > 0 { parts.append("\(percent) %") }
        if live == nil { parts.append(strings.r("recording_waits")) }
        return parts.joined(separator: " · ")
    }

    /// Quando uma gravação se apaga sozinha, nos últimos dias dela (ver RecordingKeep).
    func deletesLine(_ info: RecordingInfo) -> String? {
        let now = nowMs()
        guard let at = RecordingKeep.due(info, recordings.schedule, now: now), RecordingKeep.soon(at, now: now) else { return nil }
        return strings.r("recording_deletes", dayTime(at).replacingOccurrences(of: " " + Self.time(at), with: ""))
    }

    /// Com o canal parado para gravar um programa que já deu: o que dizer (quanto falta e, no fim, que já está); [on]: ainda grava.
    var airedHeld: (title: String, percent: String?, on: Bool)? {
        guard let id = airedHold else { return nil }
        let s = strings
        if let p = recordings.airedNow.flatMap({ $0.id == id ? $0 : nil }) ?? recordings.schedule.aired.first(where: { $0.id == id }) {
            return (s.r("recording_now", p.title), "\(p.percent) %", true)
        }
        guard let info = recordings.list.first(where: { $0.id == id }), info.state != RecordingState.failed else { return (s.r("recording_stopped_connection"), nil, false) }
        return (s.r("recording_saved", info.title), nil, false)
    }

    /// A conta deste programa tem uma ligação livre agora?
    private func airedRoom(_ p: AiredProgramme) -> AiredRecording.Room {
        guard let playlist = playlists.first(where: { $0.id == p.playlistId }) ?? (content?.playlist.id == p.playlistId ? content?.playlist : nil) else { return .full }
        let busy = recordings.watching != nil, watching = busy && content.map { sameAccount($0.playlist, playlist) } == true
        let tiles = busy ? extras.filter { sameAccount($0.content.playlist, playlist) }.count : 0
        let live = recordings.active.filter { a in playlists.first { $0.id == a.playlistId }.map { sameAccount($0, playlist) } == true }.count
        let limit = connectionLimit(playlist.id).flatMap { $0 > 0 ? $0 : nil }
        return AiredRecording.room(watching: watching, others: tiles + live, limit: playlist.type == .stalker ? 1 : limit)
    }

    /// De onde se pede [p], a partir de cada ponto (no Modo TV Pro, da melhor fonte do canal).
    private func airedOrigin(_ channel: Channel, _ p: AiredProgramme) -> AiredCopy.Origin? {
        guard let src = streamSource(channel) else { return nil }
        let playlist = src.content.playlist, source = src.channel, timezone = src.content.account?.timezone, correction = prefs.catchupOffsetMin, stalker = loader.stalker
        let agent = SafeInput.stripControl(source.userAgent ?? (playlist.type == .stalker ? Stalker.userAgent : prefs.userAgent))
        return { position in
            if playlist.type == .stalker {
                guard let r = await stalker.archive(playlist, channel: source, wantedMs: p.fromMs + position, startMs: p.fromMs, endMs: p.toMs) else { return nil }
                return AiredSource(candidates: [r.candidate], startMs: r.startMs, userAgent: agent, referrer: source.referrer)
            }
            let cu = Catchup(channel: source, title: p.title, startMs: p.fromMs, endMs: p.toMs, positionMs: position)
            guard let start = catchupCandidates(playlist: playlist, catchup: cu, timezone: timezone, correctionMin: correction) else { return nil }
            return AiredSource(candidates: start.candidates, startMs: start.startMs, userAgent: agent.isEmpty ? iptvUserAgent : agent, referrer: source.referrer)
        }
    }

    /// O aviso do Apple TV: as gravações ficam na cache, que o tvOS pode limpar.
    static func cacheWarning(_ s: Strings) -> String {
        s.t("tvOS may delete recordings when the Apple TV runs low on space.",
            "O tvOS pode apagar as gravações quando a Apple TV ficar com pouco espaço.")
    }

    /// Só se grava com a app aberta.
    static func openAppWarning(_ s: Strings) -> String {
        s.t("Recording only runs while GoatTV is open.", "Só se grava com o GoatTV aberto.")
    }

    /// Diz às gravações o que o leitor está a ver (uma gravação do disco não usa a ligação: é como não ver nada).
    func updateWatching() {
        guard let content, let current, catchup?.recording == nil, idlePhase != .stopped else {
            recordings.watching = nil
            return
        }
        recordings.watching = RecordingPlan.Watching(content.playlist.id, current.key, live: catchup == nil)
    }

    /// Abre o canal [key] da lista [playlistId] (outra lista: muda primeiro).
    func openChannel(playlistId: String, key: String) {
        if let content, content.playlist.id == playlistId {
            if let channel = content.byKey[key] { play(channel, from: groupFor(channel), force: true) }
            return
        }
        pendingOpen = (playlistId, key)
        if let playlist = playlists.first(where: { $0.id == playlistId }) { switchPlaylistNow(playlist) }
    }

    /// [action] precisa da ligação ao fornecedor para outra coisa ([channel] em direto, ou nil: um catch-up do
    /// servidor, outra lista). Com uma gravação de outra coisa a decorrer, pergunta primeiro e devolve true.
    fileprivate func guardRecording(_ channel: Channel?, _ action: @escaping () -> Void) -> Bool {
        let active = recordings.active
        let id = content?.playlist.id
        if let first = active.first, !(channel.map { c in active.allSatisfy { $0.playlistId == id && $0.channelKey == c.key } } ?? false) {
            switchPrompt = SwitchPrompt(title: first.title, action: action)
            return true
        }
        // Em pausa ou atrás do direto: mudar apaga o anel. O mesmo canal não muda nada.
        let leaving = channel == nil || channel?.key != current?.key
        if leaving, prefs.protectPaused, catchup == nil, player.timeshift.worthAsking {
            switchPrompt = SwitchPrompt(title: current?.name ?? "", action: action, live: true)
            return true
        }
        return false
    }

    /// A resposta ao cartão: parar a gravação e fazer o que se pediu, ou ficar a gravar ([stop] false).
    func answerSwitch(stop: Bool) {
        guard let p = switchPrompt else { return }
        switchPrompt = nil
        guard stop else { return }
        if !p.live { recordings.stopAll() }
        p.action()
    }

    /// A resposta ao aviso de uma marcada ("Mudar para X para gravar" ou "Não gravar").
    func answerRecordingPrompt(_ id: String, switchChannel: Bool) {
        recordings.answer(id, switchChannel: switchChannel)
    }

    /// A gravação a decorrer de [channel] (da lista aberta).
    func recordingOf(_ channel: Channel) -> RecordingInfo? {
        recordings.activeFor(content?.playlist.id, channel.key)
    }

    private func logoString(_ channel: Channel) -> String? { logo(for: channel)?.absoluteString ?? channel.logo }

    /// O canal [key] da lista [playlistId], se for a que está aberta (para o logótipo dele num aviso).
    func channel(_ playlistId: String?, _ key: String?) -> Channel? {
        guard let content, content.playlist.id == playlistId, let key else { return nil }
        return content.byKey[key]
    }

    /// "A gravar", o programa e até quando (com guia).
    private func notifyRecordingNow(_ info: RecordingInfo) {
        let guide = info.programmeEndMs - info.programmeStartMs < RecordingPlan.maxNoEpgMs
        let times = guide ? "\(Self.time(info.programmeStartMs)) – \(Self.time(info.programmeEndMs))" : nil
        notify(AppNotice(strings.r("recording_now", info.title), .record, channel: channel(info.playlistId, info.channelKey), title: strings.r("recording_pill"),
                         sub: [info.title, times].compactMap { $0 }.joined(separator: " · "), key: "recording"))
    }

    /// "Gravar" no leitor: o programa a dar, desde o início que o anel da pausa do direto ainda tem.
    func recordNow(_ channel: Channel) {
        let s = strings
        guard catchup == nil, channel.key == current?.key, let feed = player.timeshift.feed else {
            return showToast(s.r("recording_not_recordable"), .warning)
        }
        let p = nowNext(for: channel).now
        let meta = RecordingManager.Meta(playlistId: content?.playlist.id, channelKey: channel.key, channelName: channel.name,
                                         logo: logoString(channel), title: p?.title ?? channel.name, programmeStartMs: p?.startMs,
                                         programmeEndMs: p?.endMs, groupId: channel.categoryId)
        switch recordings.recordNow(feed: feed, meta: meta) {
        case nil: break
        case .noSpace?: showToast(s.r("recording_no_space"), .warning)
        case .otherChannel?: showToast(s.r("recording_other_channel"), .warning)
        case .already?:
            if let info = recordingOf(channel) { notifyRecordingNow(info) } else { showToast(s.r("recording_now", p?.title ?? channel.name), .record) }
        case .notRecordable?: showToast(s.r("recording_not_recordable"), .warning)
        }
    }

    /// "Parar a gravação" de [channel].
    func stopRecording(_ channel: Channel) {
        if let info = recordingOf(channel) { recordings.stop(info.id) }
    }

    func stopRecording(id: String) { recordings.stop(id) }

    func deleteRecording(_ id: String) {
        // A ver esta gravação: sai dela primeiro (volta ao direto do canal a dar).
        if catchup?.recording == recordings.files.videoFile(id).absoluteString { exitCatchup() }
        recordingResume.removeObject(forKey: recordings.files.videoFile(id).absoluteString)
        recordings.delete(id)
        showToast(strings.r("recording_deleted"), .done)
    }

    func cancelScheduled(_ id: String) {
        recordings.cancel(id)
        showToast(strings.r("recording_cancelled"), .off)
    }

    func cancelSeries(_ seriesId: String) {
        recordings.cancelSeries(seriesId)
        showToast(strings.r("recording_cancelled"), .off)
    }

    /// Como está marcado um programa no guia.
    enum RecordMark { case unmarked, one, series }

    func recordMark(_ channel: Channel, _ entry: EpgEntry) -> RecordMark {
        guard let id = content?.playlist.id else { return .unmarked }
        if entry.endMs <= nowMs() { return recordings.schedule.aired.contains { $0.same(id, channel.key, entry.startMs) } ? .one : .unmarked }
        if recordings.seriesFor(id, channel.key, entry.title) != nil { return .series }
        if recordings.scheduledFor(id, channel.key, entry.startMs) != nil { return .one }
        // O programa a gravar agora também conta como marcado.
        if let active = recordingOf(channel), active.programmeStartMs == entry.startMs { return .one }
        return .unmarked
    }

    /// A marcada de [entry] em [channel] (com as tentativas do canal e o User-Agent).
    private func scheduledRecording(_ channel: Channel, _ entry: EpgEntry, seriesId: String? = nil) -> ScheduledRecording? {
        guard let content, let src = streamSource(channel) else { return nil }
        let playlist = content.playlist
        // O Stalker dá o link na hora (e caduca): não dá para guardar para depois.
        guard src.content.playlist.type != .stalker else { return nil }
        // Modo TV Pro: grava da melhor fonte (a gravação fica na lista única, como o canal).
        let candidates = streamCandidates(playlist: src.content.playlist, channel: src.channel, preferred: prefs.streamFormat,
                                          allowedFormats: src.content.account?.allowedFormats ?? [])
        let agent = SafeInput.stripControl(src.channel.userAgent ?? prefs.userAgent)
        return ScheduledRecording(id: "s-\(entry.startMs)-" + UUID().uuidString.prefix(6).lowercased(), playlistId: playlist.id,
                                  channelKey: channel.key, channelName: channel.name, logo: logoString(channel), title: entry.title,
                                  startMs: entry.startMs, endMs: entry.endMs, candidates: candidates,
                                  userAgent: agent.isEmpty ? iptvUserAgent : agent, referrer: src.channel.referrer, seriesId: seriesId,
                                  groupId: channel.categoryId)
    }

    fileprivate func seriesInstance(_ rule: SeriesRule, _ entry: EpgEntry) -> ScheduledRecording? {
        guard let content, content.playlist.id == rule.playlistId, let channel = content.byKey[rule.channelKey] else { return nil }
        return scheduledRecording(channel, entry, seriesId: rule.id)
    }

    /// Gravar [entry] de [channel]: o programa a dar no canal a ver grava-se já (do anel); os outros ficam marcados.
    func recordProgramme(_ channel: Channel, _ entry: EpgEntry) {
        let s = strings
        let now = nowMs()
        guard entry.endMs > now else { return recordAired(channel, entry) }
        // Um canal com PIN: a gravação marcada muda para ele à hora sem o pedir, por isso pede-se aqui.
        if asksPin(channel, { [weak self] in self?.recordProgramme(channel, entry) }) { return }
        if entry.startMs <= now, current?.key == channel.key, catchup == nil { return recordNow(channel) }
        guard let r = scheduledRecording(channel, entry) else { return showToast(s.r("recording_not_recordable"), .warning) }
        guard r.url != nil else { return showToast(s.r("recording_hls_only"), .warning) }
        if let overlap = recordings.add(r).first { return showToast(s.r("recording_overlap", overlap.title), .warning) }
        notify(.of(s.r("recording_scheduled", entry.title), entry.title, .record, channel: channel, more: Self.time(entry.startMs), key: "recording"))
    }

    /// "Gravar a série": este programa (se ainda não grava) e os seguintes com o mesmo título neste canal.
    func recordSeries(_ channel: Channel, _ entry: EpgEntry) {
        guard let id = content?.playlist.id else { return }
        if asksPin(channel, { [weak self] in self?.recordSeries(channel, entry) }) { return }
        let rule = SeriesRule(id: "series-" + UUID().uuidString.prefix(8).lowercased(), playlistId: id, channelKey: channel.key,
                              channelName: channel.name, logo: logoString(channel), title: entry.title)
        var first = recordings.scheduledFor(id, channel.key, entry.startMs) ?? (entry.startMs > nowMs() ? scheduledRecording(channel, entry) : nil)
        first?.seriesId = rule.id
        recordings.addSeries(rule, first: first) { [weak self] rule, entry in self?.seriesInstance(rule, entry) }
        notify(.of(strings.r("recording_series_scheduled", entry.title), entry.title, .record, channel: channel, key: "recording"))
    }

    /// Desmarca o programa (e a série dele).
    func cancelRecordMark(_ channel: Channel, _ entry: EpgEntry) {
        guard let id = content?.playlist.id else { return }
        if entry.endMs <= nowMs() { return recordAired(channel, entry) }
        if let rule = recordings.seriesFor(id, channel.key, entry.title) { recordings.cancelSeries(rule.id) }
        if let r = recordings.scheduledFor(id, channel.key, entry.startMs) { recordings.cancel(r.id) }
        if let active = recordingOf(channel), active.programmeStartMs == entry.startMs { recordings.stop(active.id) }
        let text = strings.r("recording_cancelled")
        notify(AppNotice(text, .off, channel: channel, title: text, sub: entry.title, key: "recording"))
    }

    /// O botão de gravar num programa (telemóvel), como a tecla Menu do Android: gravar → gravar a série → desmarcar.
    func cycleRecording(_ channel: Channel, _ entry: EpgEntry) {
        // Um que já deu não tem série: grava-se do servidor, ou desiste-se.
        if entry.endMs <= nowMs() { return recordAired(channel, entry) }
        switch recordMark(channel, entry) {
        case .unmarked: recordProgramme(channel, entry)
        case .one: recordSeries(channel, entry)
        case .series: cancelRecordMark(channel, entry)
        }
    }

    /// O canal da gravação tem PIN (ele, ou o grupo dele): vê-la pede-o, menos com o que já se deu nesta sessão ([unlocked]).
    func recordingLocked(_ info: RecordingInfo, unlocked: Set<String> = []) -> Bool {
        RecordingLock.asksPin(info, prefs, unlocked: unlocked, group: channel(info.playlistId, info.channelKey)?.categoryId)
    }

    /// O que se estava a ver do que já deu ([cu]) pede agora o PIN: o do canal, ou o da gravação.
    private func asksPin(_ cu: Catchup) -> Bool {
        guard let file = cu.recording else { return library?.asksPin(cu.channel) == true }
        return recordings.list.first { recordings.files.videoFile($0.id).absoluteString == file }.map { recordingLocked($0, unlocked: unlocked) } == true
    }

    /// Vê uma gravação do disco no leitor (com a barra e os saltos do catch-up; sem ligação ao fornecedor).
    func playRecording(_ info: RecordingInfo) {
        let file = recordings.files.videoFile(info.id)
        guard FileManager.default.fileExists(atPath: file.path), current != nil else { return }
        let known: Channel? = content.flatMap { c in
            guard c.playlist.id == info.playlistId, let key = info.channelKey else { return nil }
            return c.byKey[key]
        }
        let channel = known
            ?? Channel(uid: -1, key: "rec:\(info.id)", num: 0, name: info.channelName, logo: info.logo, categoryId: "")
        // De um canal com PIN: primeiro o PIN, como para o abrir.
        if recordingLocked(info, unlocked: unlocked) {
            var asked = channel
            asked.key = info.channelKey ?? ""
            channelPin = ChannelPinRequest(channel: asked, group: nil, playlistId: info.playlistId) { [weak self] in self?.playRecording(info) }
            return
        }
        let end = info.recording ? nowMs() : info.fileEndMs
        // Continua onde se ficou da outra vez (ver RecordingResume).
        let from = RecordingResume.startAt(savedMs: Int64(recordingResume.integer(forKey: file.absoluteString)), durationMs: end - info.fileStartMs)
        startCatchup(Catchup(channel: channel, title: info.title, startMs: info.fileStartMs, endMs: max(end, info.fileStartMs + 1),
                             positionMs: from, recording: file.absoluteString))
    }
}
