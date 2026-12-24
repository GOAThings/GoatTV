import Foundation
import GoatShared

/// Os botões do HUD do leitor: os da barra e, a seguir, os que ficam no "Mais" (os nomes são os do Kotlin).
public enum HudButton: String, Sendable {
    /// Pausar ou continuar.
    case pause = "PAUSE"
    case startOver = "START_OVER"
    case goLive = "GO_LIVE"
    /// Os canais do grupo, por baixo da barra.
    case channels = "CHANNELS"
    case guide = "GUIDE"
    /// Gravar, ou parar a gravação deste canal.
    case record = "RECORD"
    case audio = "AUDIO"
    case subtitles = "SUBTITLES"
    case more = "MORE"

    case favorite = "FAVORITE"
    case search = "SEARCH"
    case recordings = "RECORDINGS"
    case secondChannel = "SECOND_CHANNEL"
    case swap = "SWAP"
    /// Dividido ou imagem na imagem.
    case layout = "LAYOUT"
    case addChannel = "ADD_CHANNEL"
    case changeChannel = "CHANGE_CHANNEL"
    case closeChannel = "CLOSE_CHANNEL"
    case pictureFit = "PICTURE_FIT"
    /// O canal de reserva; no Modo TV Pro, as fontes.
    case backup = "BACKUP"
    case guideChannel = "GUIDE_CHANNEL"
    case sleep = "SLEEP"
    case savePicture = "SAVE_PICTURE"
    case settings = "SETTINGS"
}

/// O que se pode fazer agora no canal a dar (o que não se pode não aparece).
public struct HudState: Equatable, Sendable {
    /// Há o que pausar: a pausa do direto, ou o catch-up.
    public var canPause = false
    /// Fora do direto: no catch-up, em pausa ou atrás do direto.
    public var offLive = false
    /// O programa a dar pode ver-se do início.
    public var canStartOver = false
    /// Dá para gravar, ou este canal já está a gravar (o botão pára).
    public var canRecord = false
    /// Os canais no ecrã além do principal, e se cabe mais um.
    public var extras = 0
    public var canAddChannel = true
    public var backup = false
    public var canSavePicture = false
    /// As Definições também vão no "Mais" (o comando da Apple TV não tem outra maneira de lá ir).
    public var settings = false
    /// O canal está a abrir ou a voltar a ligar: a pausa e a gravação, que são um instante depois dele, já guardam o lugar ([HudRules.ready]).
    public var opening = false

    public init() {}

    fileprivate var shared: GoatShared.HudState {
        GoatShared.HudState(canPause: canPause, offLive: offLive, canStartOver: canStartOver, canRecord: canRecord, extras: Int32(extras),
                            canAddChannel: canAddChannel, backup: backup, canSavePicture: canSavePicture, settings: settings,
                            opening: opening)
    }
}

/// O HUD do leitor: que botões tem a barra e por que ordem, quais perdem o nome quando não cabem todos, e o que fica no
/// "Mais". As regras são as do Android (shared/…/playback/HudRules.kt).
public enum HudRules {
    /// Como a barra cabe: com os espaços mais curtos ([tight]) e quais dos botões mostram o nome.
    public struct Fit: Equatable, Sendable {
        public let tight: Bool
        public let named: [Bool]
    }

    /// Os botões da barra (nunca mais de oito).
    public static func bar(_ state: HudState) -> [HudButton] {
        AppleBridge.shared.hudBar(state: state.shared).compactMap(HudButton.init(rawValue:))
    }

    /// O resto, no "Mais".
    public static func more(_ state: HudState) -> [HudButton] {
        AppleBridge.shared.hudMore(state: state.shared).compactMap(HudButton.init(rawValue:))
    }

    /// Já se pode carregar no botão. Enquanto o canal abre, a pausa e a gravação ficam apagadas no sítio delas, e os outros não saltam.
    public static func ready(_ button: HudButton, _ state: HudState) -> Bool {
        AppleBridge.shared.hudReady(button: button.rawValue, state: state.shared)
    }

    /// O botão escolhido ao abrir na TV: a pausa (OK, OK pausa) ou, sem ela, os canais.
    public static func first(_ bar: [HudButton]) -> HudButton {
        HudButton(rawValue: AppleBridge.shared.hudFirst(bar: bar.map(\.rawValue))) ?? .channels
    }

    /// Como [bar] cabe em [width]. [names]: quanto o nome de cada botão lhe acrescenta à largura; [icon]: a do ícone; [roomy] e
    /// [tight]: o espaço à volta de cada botão, o normal e o mais curto; [grows]: um botão sem nome mostra-o enquanto está escolhido (na TV).
    public static func fit(_ bar: [HudButton], names: [Double], icon: Double, width: Double, roomy: Double, tight: Double, grows: Bool = true) -> Fit {
        let fit = AppleBridge.shared.hudFit(bar: bar.map(\.rawValue), names: names.map { KotlinDouble(double: $0) }, icon: icon, width: width,
                                            roomy: roomy, tight: tight, grows: grows)
        return Fit(tight: fit.tight, named: fit.named.map(\.boolValue))
    }

    /// A fila "Vistos há pouco" (↓ na barra): [recents], do mais recente para o mais antigo, sem o que está a dar ([playing]), e
    /// primeiro o canal de onde se veio agora ([before]).
    public static func watchedLately(_ recents: [String], playing: String?, before: String?) -> [String] {
        GoatShared.HudRules.shared.watchedLately(recents: recents, playing: playing, before: before)
    }

    /// Que cartão se escolhe ao abrir uma fila de canais: nos vistos há pouco o primeiro (o que está a dar não está lá, [current] é
    /// −1); nos canais de um grupo, o seguinte ao que está a dar.
    public static func firstCard(current: Int, count: Int) -> Int {
        Int(GoatShared.HudRules.shared.firstCard(current: Int32(clamping: current), count: Int32(clamping: count)))
    }

    /// A linha discreta do stream: "1080p · 50 fps · 5.1", e o HDR quando há. [sound]: os canais do som, já na língua da app.
    public static func streamLine(height: Int, fps: Double, sound: String?, hdr: String?) -> String {
        GoatShared.HudRules.shared.streamLine(height: Int32(clamping: height), fps: Float(fps), sound: sound, hdr: hdr)
    }
}

/// Os separadores que muitas listas trazem no meio dos canais ("##### 4K #####"): não servem para sugerir (ver ListDividers.kt).
public enum ListDividers {
    public static func isDivider(_ name: String) -> Bool { GoatShared.ListDividers.shared.isDivider(name: name) }
}
