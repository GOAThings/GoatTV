import Foundation
import GoatShared

/// As definições do player guardadas no `settings` da conta (as mesmas chaves do GoatTV Android). Só as que esta
/// versão usa; as outras ficam intactas no JSON.
public struct Prefs: Equatable, Sendable {
    // Geral
    public var userAgent = ""
    public var language = "auto"
    public var accent = "itv"
    public var showFavoritesGroup = true
    public var showAllGroup = true
    public var showRecentGroup = true
    public var hiddenGroups: Set<String> = []
    public var groupOrder: [String: [String]] = [:]
    /// Filtro de países por lista: playlistId → os países à vista ("none" = os grupos sem país); vazio = sem filtro.
    public var groupCountries: [String: [String]] = [:]
    public var hiddenChannels: Set<String> = []
    public var channelOrder: [String: [String]] = [:]
    // Reprodução
    public var reconnectSeconds = 5
    /// `stream_format`: "ts", "m3u8" ou nil (automático).
    public var streamFormat: String?
    public var aspect = Aspect.fit
    /// Cortar as barras pretas que vêm na imagem (o 4:3 dentro do 16:9, os filmes com barras): só no modo Ajustar e na
    /// imagem principal (ver AutoCrop.swift e o núcleo partilhado, media/AutoCrop.kt).
    public var autoCrop = false
    /// O buffer do direto; o padrão é o automático (ver AdaptiveBuffer), e quem escolheu outro fica com ele.
    public var buffer = Buffer.auto
    /// O motor guardado (a definição antiga, que já não conta: o motor é sempre o GoatCore, ver AppModel).
    public var engine = "exo"
    /// "hw" ou "sw" (descodificador de vídeo).
    public var decoder = "hw"
    /// Auto frame rate: a TV muda de refresh rate para a cadência do canal. Continua a ser o ligado/desligado (as
    /// versões antigas só leem esta); o modo ([afrMode]) diz quando muda, e [afrModeValues] grava as duas a condizer.
    public var afr = false
    /// Quando o AFR muda o modo da TV ([AfrMode]); desligado sempre que [afr] for false.
    public var afrMode = AfrMode.off
    /// A cadência a usar quando a do canal não se consegue medir ([AfrFallback]).
    public var afrFallback = AfrFallback.none
    /// "auto" (HDR quando o canal é HDR) ou "sdr".
    public var hdr = "auto"
    /// A qualidade dos canais HLS com várias: "auto", "best", "data_saver" ou "lowest" (ver HlsQualityControl).
    public var hlsQuality = "auto"
    /// Só nos telemóveis: "auto" (com dados móveis conta como "data_saver") ou "same".
    public var mobileDataQuality = "auto"
    /// Parar se ninguém estiver a ver: "off", "2h", "4h" ou "6h" sem comandos (ver GoatShared.IdleWatch).
    public var idleStop = "off"
    /// iPhone: com a app em segundo plano ou o ecrã bloqueado, qualquer canal continua só com o som (a imagem pára, a
    /// ligação fica). No Apple TV não se aplica.
    public var backgroundAudio = false
    /// Desentrelaçar: "yadif2x", "yadif" ou "off".
    public var deinterlace = "yadif2x"
    /// Passthrough de áudio (Dolby/DTS para o recetor ou a TV).
    public var audioPassthrough = true
    /// Manter a imagem ao mudar de canal.
    public var freezeFrame = true
    /// Pausar o direto: o programa a ver guardado na cache, para pausar e recuar (ver Timeshift).
    public var timeshift = true
    /// Em pausa ou atrás do direto, mudar de canal pergunta primeiro (o que está guardado perde-se).
    public var protectPaused = true
    /// Atraso do som em ms (sincronia labial): + o som mais tarde, − mais cedo. 
    public var audioDelayMs = 0
    /// As opções do atraso do som (as mesmas do Android).
    public static let audioDelayOptions = [-300, -200, -150, -100, -50, 0, 50, 100, 150, 200, 300, 400, 500]
    /// Nivelar o volume entre canais: "off", "level" ou "night" (nivelar e comprimir). Só no som que a app descodifica.
    public var audioLevel = "off"
    /// Vozes mais claras: "off" ou "on". Com a saída em estéreo, o som com canal central mistura-se na app com os
    /// diálogos mais altos (ver AudioLeveling). Só no som que a app descodifica.
    public var audioVoices = "off"
    /// A imagem (`picture_brightness`, `picture_contrast`, `picture_saturation`: −5 a +5; `picture_sharpness`: 0 a 5);
    /// 0 = como vem (ver [PictureAdjust]). Não se aplica ao HDR, aos 10 bits nem acima de 1080 linhas.
    public var pictureBrightness = 0
    public var pictureContrast = 0
    public var pictureSaturation = 0
    public var pictureSharpness = 0
    /// Aumentar a imagem (`upscale`): "off", "sharp" ou "ai", os valores do Android. Na Apple os dois são o MetalFX
    /// (ver Upscaling no leitor); só no 8 bits SDR mais pequeno do que o ecrã e na imagem principal.
    public var upscale = "off"
    /// As quatro chaves, para as repor todas de uma vez ("Repor a imagem").
    public static let pictureKeys = ["picture_brightness", "picture_contrast", "picture_saturation", "picture_sharpness"]
    /// Faixa surround por defeito.
    public var surroundDefault = false
    /// A língua preferida do áudio (ISO 639-1); vazio = automático (a da app, quando o canal a tem).
    public var audioLanguage = ""
    /// A língua das legendas (ISO 639-1); vazio = sem legendas além das que o stream marca.
    public var subtitleLanguage = ""
    /// O tamanho das legendas (`subtitle_size`; as imagens DVB também): [SubtitleSize].
    public var subtitleSize = SubtitleSize.normal
    /// A cor e o fundo das legendas em texto (`subtitle_style`): [SubtitleStyle]. O padrão é o aspeto de sempre.
    public var subtitleStyle = SubtitleStyle.whiteBox
    /// Onde ficam as legendas (`subtitle_position`): em baixo ou mais acima, por cima da barra de informação.
    public var subtitlePosition = SubtitlePosition.normal
    /// Escala da interface, em % (80–120).
    public var uiScale = 100
    // Mudança de canal
    public var upDown = UpDown.zap
    public var reverseZap = false
    /// O atraso ao mudar de canal, em ms ([ZapDelay]: automático, desligado ou um tempo fixo).
    public var zapDelayMs = ZapDelay.auto
    public var infoSeconds = 4
    /// ↓ nos botões da barra do player mostra os últimos canais vistos (`hud_recents`).
    public var hudRecents = true
    public var startup = Startup.last
    /// Telemóvel: ao abrir, o ecrã inicial (recentes e grupos) ou já o último canal a dar.
    public var phoneStartup = PhoneStartup.home
    /// Voltar no player, com tudo fechado: abre o guia ou sai da app.
    public var backAction = BackAction.guide
    public var exitConfirm = true
    // Aspeto
    public var showNumbers = true
    public var showLogos = true
    public var logoSource = LogoSource.playlist
    public var channelLogos: [String: String] = [:]
    public var extraEpg: [String: String] = [:]
    /// As listas com as versões do mesmo canal juntas (`merge_variants`: playlistId → true; ver ChannelVariants).
    /// Desligado por defeito.
    public var mergeVariants: Set<String> = []
    /// Regras para limpar os nomes dos canais (`name_rules`: playlistId → [{find, replace}], pela ordem; ver ChannelNames).
    public var nameRules: [String: [NameRule]] = [:]
    /// O mesmo para os nomes dos grupos (`group_rules`: "PT | Desporto" → "Desporto"). Só muda o que se mostra (ver ContentView).
    public var groupRules: [String: [NameRule]] = [:]
    /// Nome escolhido canal a canal (`channel_names`: "playlistId:channelKey" → nome). Ganha às [nameRules].
    public var channelNames: [String: String] = [:]
    /// Lista de reserva por lista (`backup_playlist`: playlistId → playlistId): o mesmo canal de outra lista quando um
    /// canal em direto não abre (ver ChannelMatch). Um mapa no `settings`, como o guia extra.
    public var backupPlaylist: [String: String] = [:]
    /// Os failovers escolhidos à mão (`backup_channels`: "playlistId:channelKey" → os canais a tentar, pela ordem; lista
    /// vazia = "nenhum"). Cada um é uma chave na reserva, ou "main:" e a chave de outro canal da própria lista (ver
    /// ChannelMatch.mainPrefix). Gravado como era quando cada canal tinha um só (a 0.12.0 e o site percebem-no): "off",
    /// uma chave, ou um array quando há mais de um (ver [failoverValue]).
    public var backupChannels: [String: [String]] = [:]
    /// Como se escolhe o canal da reserva (`backup_mode`: playlistId → "manual"; sem entrada = automático).
    public var backupMode: [String: String] = [:]
    /// Modo TV Pro (`pro_lineup`): a tabela do país ("pt") da lista única feita com todas as listas; nil = desligado.
    public var proLineup: String?
    /// As listas que não entram no Modo TV Pro (`pro_skip`).
    public var proSkip: Set<String> = []
    /// Os botões extra na coluna dos grupos (`side_buttons`), de cima para baixo (ver o SideButtons do Kotlin).
    public var sideButtons: [String] = []
    /// A cor do seletor (`outline_color`): "default" é o azul Goat na barra de luz e branco no contorno.
    public var outlineColor = "default"
    /// O seletor das listas nos temas Vidro e Sólido (`selector_style`): "rail" (a barra de luz) ou "outline".
    public var selectorStyle = SelectorStyle.rail
    /// A abertura da app (`opening`): ver Opening.
    public var opening = Opening.doors
    /// A lista dos canais (`list_style`): ver ListStyle. Com vários canais ao mesmo tempo abre sempre a clássica.
    public var listStyle = ListStyle.classic
    /// Ao lado da imagem: a cor do canal à volta da lista (`beside_color`); desligada, fica preto.
    public var besideColor = false
    /// O guia da TV (`guide_style`): "classic" (por cima do vídeo) ou "stage" (a imagem numa janela em cima).
    public var guideStyle = GuideStyle.classic
    /// A cor do guia com a imagem em cima (`guide_color`): "black" ou "grey".
    public var guideColor = GuideColor.black
    /// As cores da app nos computadores (`app_colors`), as mesmas no Windows e no Mac; a TV, o iPhone e o iPad não ligam.
    public var appColors = AppColors.system
    /// Ligação: o gráfico da velocidade num canto do vídeo, e o aviso quando o canal está sempre a parar (como no Android).
    public var netGraph = false
    public var netWarnings = true
    /// O tema dos painéis (`panel_style`): "glass" (o vidro original), "shadow" (sem painel, sobre uma sombra) ou
    /// "solid" (os painéis pretos em dois tons).
    public var panelStyle = PanelLook.glass
    /// No tema Sombra, a linha com foco fica branca com o texto escuro (`white_selector`).
    public var whiteSelector = false
    public var panelTimeout = 15
    /// Opacidade do vidro, em % (0 = só o vídeo desfocado, 100 = opaco).
    public var glassOpacity = 60
    /// Vidro a sério (desfoca um pouco o vídeo e dobra-o na borda) ou limpo (só o véu sobre o vídeo): `glass_blur`.
    public var glassBlur = false
    /// Largura dos painéis laterais, em dp do Android (o tvOS usa o dobro em pontos).
    public var panelWidth = 340
    public var textSize = TextSize.normal
    public var sort = Sort.number
    // Guia
    public var playlistRefreshHours = 0
    public var epgRefreshHours = 12
    public var epgOffsetMin = 0
    /// Quantas horas do guia se guardam para trás (catch-up) e para a frente (ver GuideWindow).
    public var epgPastHours = GuideWindow.pastDefault
    public var epgFutureHours = GuideWindow.futureDefault
    public var epgInList = true
    /// Um lembrete muda sozinho para o canal ao fim de uns segundos (sem isto, só com "Ver").
    public var reminderSwitch = false
    /// Correção da hora pedida no catch-up, em minutos (o relógio ou o fuso do fornecedor errado).
    public var catchupOffsetMin = 0
    // Gravações
    public var recordPaddingBeforeMin = 1
    public var recordPaddingAfterMin = 2
    /// Ao fim de quantos dias uma gravação se apaga sozinha (0 = nunca; ver RecordingKeep).
    public var recordKeepDays = 0
    // Controlo parental
    public var pinHash: String?
    public var lockedGroups: Set<String> = []
    /// "playlistId:channelKey": canais que pedem o PIN para abrir (ficam na lista).
    public var lockedChannels: Set<String> = []
    /// As Definições também pedem o PIN.
    public var settingsPin = false
    // Várias listas de favoritos (Definições → Canais; desligado por defeito)
    public var favoriteListsOn = false
    /// playlistId → as listas de favoritos extra, além dos Favoritos de sempre (ver FavoriteLists.swift).
    public var favoriteLists: [String: [FavoriteList]] = [:]

    public init() {}

    /// O aspeto dos painéis: o tema e, no Sombra, com ou sem o seletor branco (como Prefs.panelLook no Android).
    public enum PanelLook {
        public static let glass = "glass", shadow = "shadow", shadowWhite = "shadow_white"
        /// Os painéis pretos em dois tons: o tema "Sólido".
        public static let solid = "solid"
    }

    /// Os temas da TV, pela ordem das Definições: os três dos painéis e, a seguir, a lista ao lado da imagem (Prefs.Themes no Kotlin).
    public enum Themes {
        public static let all: [String] = GoatShared.Prefs.Themes.shared.IDS

        /// O que se grava ao escolher um.
        public static func saves(_ theme: String) -> [(key: String, value: String)] {
            GoatShared.Prefs.Themes.shared.saves(theme: theme).compactMap { pair in
                guard let key = pair.first as String?, let value = pair.second as String? else { return nil }
                return (key, value)
            }
        }
    }

    /// O tema, como se escolhe nas Definições (um dos [Themes]): a lista ao lado da imagem é tema também.
    public var theme: String { listStyle == ListStyle.classic ? panelStyle : listStyle }

    public var panelLook: String {
        if panelStyle == PanelLook.glass || panelStyle == PanelLook.solid { return panelStyle }
        return whiteSelector ? PanelLook.shadowWhite : PanelLook.shadow
    }

    public enum SelectorStyle { public static let rail = "rail", outline = "outline" }
    /// As portas, por dentro do T, o logo para o canto, a TV antiga (com ou sem som), a original (o logo a acender) ou nenhuma.
    public enum Opening {
        public static let doors = "doors", through = "through", corner = "corner", original = "original", off = "off"
        public static let oldTv = "old_tv", oldTvSilent = "old_tv_silent"
        public static let all = [doors, through, corner, oldTv, oldTvSilent, original, off]
        /// As que passam com o Auto frame rate ligado (a TV fica preta uns segundos ao mudar de modo).
        public static let withAfr = [original, off]
    }

    /// A abertura que passa mesmo: com o Auto frame rate, a original (ou nenhuma, se foi essa a escolha).
    public var openingShown: String { AppleBridge.shared.openingShown(opening: opening, afrMode: afrMode) }
    /// O painel de sempre, ou os canais no preto, ao lado da imagem.
    public enum ListStyle { public static let classic = "classic", beside = "beside" }
    public enum GuideStyle { public static let classic = "classic", stage = "stage" }
    public enum GuideColor { public static let black = "black", grey = "grey" }
    /// As do sistema (preto no modo escuro, claro no modo claro), ou uma das seis, pela ordem das Definições. "channel": as da imagem do canal.
    public enum AppColors {
        public static let system = "system", black = "black", navy = "navy", graphite = "graphite", channel = "channel", light = "light", warm = "warm"
        public static let all = [system, black, navy, graphite, channel, light, warm]
    }

    /// As listas usam a barra de luz (o tema Sombra tem o seu foco e nunca a usa).
    public var usesRail: Bool { selectorStyle == SelectorStyle.rail && panelStyle != PanelLook.shadow }

    public enum Aspect { public static let fit = "fit", zoom = "zoom", fill = "fill" }
    public enum Buffer {
        public static let live = "live", small = "small", normal = "normal", large = "large"
        /// Automático: o GoatCore adapta-se à ligação (ver AdaptiveBuffer); os outros motores ficam com o normal.
        public static let auto = "auto"
        /// O buffer de rede, em ms (o automático é o normal).
        public static func milliseconds(_ b: String) -> Int {
            switch b {
            case live: return 500
            case small: return 1000
            case large: return 4000
            default: return 2000
            }
        }
    }
    /// Quando o AFR muda o modo da TV: nunca, só no primeiro canal (depois fica, sem o ecrã apagar a cada zap; volta
    /// ao normal ao sair do leitor) ou em cada canal. Desligado não se grava: é `afr` a false (ver [afrModeValues]).
    public enum AfrMode {
        public static let off = "off", start = "start", always = "always"
        public static let all = [off, start, always]
    }

    /// A cadência assumida quando a do canal não se mede (nenhuma, 50 ou 59,94 imagens por segundo).
    public enum AfrFallback {
        public static let none = "none", hz50 = "50", hz5994 = "59.94"
        public static let all = [none, hz50, hz5994]
        public static func fps(_ value: String) -> Double? {
            switch value {
            case hz50: return 50
            case hz5994: return 59.94
            default: return nil
            }
        }
    }

    /// O atraso ao mudar de canal (ver ZapPacer): automático, desligado, ou sempre 1 ou 2 s (em ms).
    public enum ZapDelay {
        public static let auto = -1, off = 0
        public static let all = [auto, off, 1_000, 2_000]
    }

    /// As margens das gravações, em minutos (as mesmas opções do Android).
    public static let paddingOptions = [0, 1, 2, 5, 10]
    /// Os dias que uma gravação se guarda; 0 = até se apagar à mão.
    public static let keepDaysOptions = [0, 7, 14, 30, 60, 90]

    public enum UpDown { public static let zap = "zap", list = "list" }
    public enum Startup { public static let last = "last", list = "list" }
    public enum PhoneStartup { public static let home = "home", last = "last" }
    public enum Sort { public static let number = "number", name = "name" }
    /// O aspeto das legendas: as contas são as do núcleo partilhado (SubtitleLook), iguais às do Android.
    public enum SubtitleSize {
        public static let small = "small", normal = "normal", large = "large", extraLarge = "extra_large"
        public static let all = [small, normal, large, extraLarge]
        /// O tamanho em relação ao normal.
        public static func scale(_ size: String) -> Double { AppleBridge.shared.subtitleScale(size: size) }
    }
    public enum SubtitleStyle {
        public static let whiteShadow = "white_shadow", whiteBox = "white_box", yellowShadow = "yellow_shadow", yellowBox = "yellow_box"
        public static let all = [whiteShadow, whiteBox, yellowShadow, yellowBox]
        /// O texto numa caixa preta (senão, sem fundo e com sombra).
        public static func boxed(_ style: String) -> Bool { AppleBridge.shared.subtitleBoxed(style: style) }
        /// A cor do texto em ARGB.
        public static func textColor(_ style: String) -> UInt32 { UInt32(truncatingIfNeeded: AppleBridge.shared.subtitleTextColor(style: style)) }
    }
    public enum SubtitlePosition {
        public static let normal = "normal", raised = "raised"
        public static let all = [normal, raised]
        /// A distância do fundo do vídeo ao fundo das legendas, em fração da altura.
        public static func gap(_ position: String) -> Double { AppleBridge.shared.subtitleGap(position: position) }
        /// Onde fica uma imagem DVB (tudo em fração do ecrã do emissor) com o tamanho e o sítio escolhidos.
        public static func place(x: Double, y: Double, width: Double, height: Double, size: String, position: String)
            -> (x: Double, y: Double, width: Double, height: Double) {
            let r = AppleBridge.shared.subtitlePlace(x: x, y: y, width: width, height: height, size: size, position: position)
            return (Double(r.x), Double(r.y), Double(r.width), Double(r.height))
        }
    }
    public enum TextSize {
        public static let small = "small", normal = "normal", large = "large"
        public static func scale(_ size: String) -> Double { size == small ? 0.9 : (size == large ? 1.15 : 1) }
    }
    public enum BackAction { public static let guide = "guide", exit = "exit" }
    public enum LogoSource {
        public static let playlist = "playlist", guide = "guide"
        public static func isCountry(_ s: String) -> Bool { s != playlist && s != guide }
    }

    /// 0 = sempre que se abre a app; o resto em horas (as mesmas opções do Android).
    public static let refreshOptions: Set<Int> = [0, 3, 6, 8, 12, 24]
    public static let refreshChoices = [0, 3, 6, 8, 12, 24]

    public func isLocked(_ playlistId: String, _ groupId: String) -> Bool {
        pinHash != nil && lockedGroups.contains("\(playlistId):\(groupId)")
    }

    /// O canal pede o PIN (há PIN e está marcado); desbloqueado nesta sessão ou não, isso é da sessão.
    public func isChannelLocked(_ playlistId: String, _ channelKey: String) -> Bool {
        pinHash != nil && lockedChannels.contains("\(playlistId):\(channelKey)")
    }

    public func isChannelMarkedLocked(_ playlistId: String, _ channelKey: String) -> Bool {
        lockedChannels.contains("\(playlistId):\(channelKey)")
    }

    /// Quantas regras limpam os nomes de [playlistId], as dos canais e as dos grupos.
    public func ruleCount(_ playlistId: String) -> Int { (nameRules[playlistId]?.count ?? 0) + (groupRules[playlistId]?.count ?? 0) }

    public func isHidden(_ playlistId: String, _ groupId: String) -> Bool { hiddenGroups.contains("\(playlistId):\(groupId)") }

    public func isChannelHidden(_ playlistId: String, _ channelKey: String) -> Bool {
        hiddenChannels.contains("\(playlistId):\(channelKey)")
    }

    /// As definições em [s] (o `settings` da conta ou desta TV): lidas pelo núcleo partilhado com o Android
    /// (shared/…/data/Prefs.kt), que é quem sabe o formato; aqui só se copiam os campos que a Apple usa.
    public init(settings s: JSON) {
        self.init()
        let p = AppleBridge.shared.prefs(json: String(decoding: s.encoded(), as: UTF8.self))
        userAgent = p.userAgent
        language = p.language
        accent = p.accent
        showFavoritesGroup = p.showFavoritesGroup
        showAllGroup = p.showAllGroup
        showRecentGroup = p.showRecentGroup
        hiddenGroups = p.hiddenGroups
        groupOrder = p.groupOrder
        groupCountries = p.groupCountries
        hiddenChannels = p.hiddenChannels
        channelOrder = p.channelOrder
        reconnectSeconds = Int(p.reconnectSeconds)
        streamFormat = p.streamFormat
        aspect = p.aspect
        autoCrop = p.autoCrop
        buffer = p.buffer
        engine = p.engine
        decoder = p.decoder
        afr = p.afr
        afrMode = p.afrMode
        afrFallback = p.afrFallback
        hdr = p.hdr
        hlsQuality = p.hlsQuality
        mobileDataQuality = p.mobileDataQuality
        idleStop = p.idleStop
        backgroundAudio = p.backgroundAudio
        deinterlace = p.deinterlace
        audioPassthrough = p.audioPassthrough
        freezeFrame = p.freezeFrame
        timeshift = p.timeshift
        protectPaused = p.protectPaused
        audioDelayMs = Int(p.audioDelayMs)
        audioLevel = p.audioLevel
        audioVoices = p.audioVoices
        pictureBrightness = Int(p.pictureBrightness)
        pictureContrast = Int(p.pictureContrast)
        pictureSaturation = Int(p.pictureSaturation)
        pictureSharpness = Int(p.pictureSharpness)
        upscale = p.upscale
        surroundDefault = p.surroundDefault
        audioLanguage = p.audioLanguage
        subtitleLanguage = p.subtitleLanguage
        subtitleSize = p.subtitleSize
        subtitleStyle = p.subtitleStyle
        subtitlePosition = p.subtitlePosition
        uiScale = Int(p.uiScale)
        upDown = p.upDown
        reverseZap = p.reverseZap
        zapDelayMs = Int(p.zapDelayMs)
        infoSeconds = Int(p.infoSeconds)
        hudRecents = p.hudRecents
        startup = p.startup
        phoneStartup = p.phoneStartup
        backAction = p.backAction
        exitConfirm = p.exitConfirm
        showNumbers = p.showNumbers
        showLogos = p.showLogos
        logoSource = p.logoSource
        channelLogos = p.channelLogos
        extraEpg = p.extraEpg
        mergeVariants = p.mergeVariants
        nameRules = p.nameRules.mapValues { $0.map { NameRule(find: $0.find, replace: $0.replace) } }
        groupRules = p.groupRules.mapValues { $0.map { NameRule(find: $0.find, replace: $0.replace) } }
        channelNames = p.channelNames
        backupPlaylist = p.backupPlaylist
        backupChannels = p.backupChannels
        backupMode = p.backupMode
        proLineup = p.proLineup
        proSkip = p.proSkip
        sideButtons = p.sideButtons
        outlineColor = p.outlineColor
        selectorStyle = p.selectorStyle
        opening = p.opening
        listStyle = p.listStyle
        besideColor = p.besideColor
        guideStyle = p.guideStyle
        guideColor = p.guideColor
        appColors = p.appColors
        netGraph = p.netGraph
        netWarnings = p.netWarnings
        panelStyle = p.panelStyle
        whiteSelector = p.whiteSelector
        panelTimeout = Int(p.panelTimeout)
        glassOpacity = Int(p.glassOpacity)
        glassBlur = p.glassBlur
        panelWidth = Int(p.panelWidth)
        textSize = p.textSize
        sort = p.sort
        playlistRefreshHours = Int(p.playlistRefreshHours)
        epgRefreshHours = Int(p.epgRefreshHours)
        epgOffsetMin = Int(p.epgOffsetMin)
        epgPastHours = Int(p.epgPastHours)
        epgFutureHours = Int(p.epgFutureHours)
        epgInList = p.epgInList
        reminderSwitch = p.reminderSwitch
        catchupOffsetMin = Int(p.catchupOffsetMin)
        recordPaddingBeforeMin = Int(p.recordPaddingBeforeMin)
        recordPaddingAfterMin = Int(p.recordPaddingAfterMin)
        recordKeepDays = Int(p.recordKeepDays)
        pinHash = p.pinHash
        lockedGroups = p.lockedGroups
        lockedChannels = p.lockedChannels
        settingsPin = p.settingsPin
        favoriteListsOn = p.favoriteListsOn
        favoriteLists = p.favoriteLists.mapValues { $0.map { FavoriteList(id: $0.id, name: $0.name, keys: $0.keys) } }
    }

    /// O que gravar para o modo [mode] do AFR: as duas chaves a condizer (desligado apaga o modo).
    public static func afrModeValues(_ mode: String) -> [String: JSON?] {
        mode == AfrMode.start || mode == AfrMode.always
            ? ["afr": .bool(true), "afr_mode": .string(mode)]
            : ["afr": .bool(false), "afr_mode": nil]
    }

    /// Os failovers [list] como se gravam (ver [backupChannels]).
    public static func failoverValue(_ list: [String]) -> JSON {
        switch list.count {
        case 0: return .string(ChannelMatch.off)
        case 1: return .string(list[0])
        default: return .array(list.map(JSON.string))
        }
    }

    /// O PIN nunca é guardado em claro, nem na conta ("i-tv:" é o sal de sempre, igual no Android).
    public static func hashPin(_ pin: String) -> String {
        AppleBridge.shared.prefsHashPin(pin: pin)
    }
}
