import GoatCore
import MediaPlayer
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// O canal a dar no centro de controlo, no ecrã bloqueado (iPhone) e na app Comando da Apple TV: o nome, o programa e
/// o logótipo; e os comandos (reproduzir, pausa, canal seguinte e anterior), como a sessão de media do Android.
@MainActor
final class NowPlaying {
    struct Info: Equatable {
        var key: String
        var title: String
        var programme: String?
        var logo: URL?
        var playing: Bool
        var radio: Bool
    }

    var onPlay: (() -> Void)?
    var onPause: (() -> Void)?
    var onNext: (() -> Void)?
    var onPrevious: (() -> Void)?

    private var shown: Info?
    private var artwork: (url: URL, art: MPMediaItemArtwork)?
    private var artTask: Task<Void, Never>?
    private var registered = false

    /// Mostra [info] (nil: nada a dar, sai do centro de controlo).
    func update(_ info: Info?) {
        guard info != shown else { return }
        let logoChanged = info?.logo != shown?.logo
        shown = info
        let center = MPNowPlayingInfoCenter.default()
        guard let info else {
            center.nowPlayingInfo = nil
            #if os(macOS)
            center.playbackState = .stopped
            #endif
            return
        }
        register()
        var d: [String: Any] = [
            MPMediaItemPropertyTitle: info.title,
            MPNowPlayingInfoPropertyIsLiveStream: true,
            MPNowPlayingInfoPropertyPlaybackRate: info.playing ? 1.0 : 0.0,
            MPNowPlayingInfoPropertyMediaType: NSNumber(value: (info.radio ? MPNowPlayingInfoMediaType.audio : MPNowPlayingInfoMediaType.video).rawValue),
        ]
        if let programme = info.programme { d[MPMediaItemPropertyArtist] = programme }
        if let a = artwork, a.url == info.logo { d[MPMediaItemPropertyArtwork] = a.art }
        center.nowPlayingInfo = d
        #if os(macOS)
        // O macOS não sabe sozinho se o canal está a dar, e sem isto as teclas do teclado não chegam cá.
        center.playbackState = info.playing ? .playing : .paused
        #endif
        if logoChanged { loadArtwork(info.logo) }
    }

    /// O logótipo do canal (da cache das imagens, como os da lista), e põe-no quando chegar.
    private func loadArtwork(_ url: URL?) {
        artTask?.cancel()
        guard let url else { return }
        if artwork?.url == url { return }
        artTask = Task { [weak self] in
            guard let loaded = try? await URLSession.shared.data(from: url), let image = UIImage(data: loaded.0) else { return }
            guard !Task.isCancelled, let self else { return }
            let art = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
            self.artwork = (url, art)
            guard self.shown?.logo == url else { return }
            let center = MPNowPlayingInfoCenter.default()
            var d = center.nowPlayingInfo ?? [:]
            d[MPMediaItemPropertyArtwork] = art
            center.nowPlayingInfo = d
        }
    }

    /// Os comandos do sistema (os botões do ecrã bloqueado, dos auriculares, do centro de controlo e da app Comando).
    private func register() {
        guard !registered else { return }
        registered = true
        let c = MPRemoteCommandCenter.shared()
        c.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.onPlay?() }
            return .success
        }
        c.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.onPause?() }
            return .success
        }
        c.togglePlayPauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                if self.shown?.playing == true { self.onPause?() } else { self.onPlay?() }
            }
            return .success
        }
        c.nextTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.onNext?() }
            return .success
        }
        c.previousTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.onPrevious?() }
            return .success
        }
        // Em direto não há onde saltar (os saltos são os do ecrã, pela pausa do direto ou pelo catch-up).
        c.skipForwardCommand.isEnabled = false
        c.skipBackwardCommand.isEnabled = false
        c.changePlaybackPositionCommand.isEnabled = false
    }
}

extension AppModel {
    /// O canal a dar é uma rádio (só som: ver RadioRules): o ecrã da rádio e, no iPhone, o som continua em segundo plano.
    var isRadio: Bool {
        guard let current else { return false }
        let group = content?.categoryName(current.categoryId)
        let audioOnly = player.streamAudioOnly
        // O ecrã pergunta-o a cada desenho, e a resposta vem do núcleo em Kotlin: só se volta a perguntar se mudou alguma coisa.
        if let known = radioKnown, known.channel == current, known.audioOnly == audioOnly { return known.radio }
        let radio = RadioRules.isRadio(hint: RadioRules.hint(current, group: group), tracksKnown: audioOnly != nil,
                                       hasVideo: audioOnly == false, hasAudio: audioOnly == true)
        radioKnown = (current, audioOnly, radio)
        return radio
    }

    /// O canal de que se diz o nome: o da gravação, ou do programa que já deu, enquanto estiver a dar, e nunca o que ficou por baixo (como no Android, ver NowShown).
    var channelShown: Channel? { catchup?.channel ?? current }

    /// O programa a dar (o do guia, ou o título da gravação ou do catch-up).
    var currentProgramme: String? {
        if let catchup { return catchup.title.isEmpty ? nil : catchup.title }
        return current.flatMap { nowNext(for: $0).now?.title }
    }

    /// O que o centro de controlo mostra; nil sem nada a dar.
    var nowPlayingInfo: NowPlaying.Info? {
        guard let current = channelShown, player.state != .idle || remoteStopped else { return nil }
        return NowPlaying.Info(key: current.key, title: current.name, programme: currentProgramme, logo: logo(for: current),
                               playing: player.state == .playing && !player.paused && !remoteStopped, radio: isRadio)
    }

    /// Os comandos do sistema vão para o leitor: a pausa é a do direto (ou a do catch-up); sem ela, pára o stream e
    /// "reproduzir" volta ao direto. O seguinte e o anterior mudam de canal (como o CH+ e o CH− no Android).
    func connectNowPlaying() {
        // Os botões do ecrã bloqueado e dos auriculares também contam como alguém a ver (ver idle_stop).
        nowPlaying.onPlay = { [weak self] in
            self?.idleWatchAgain()
            self?.remotePlay()
        }
        nowPlaying.onPause = { [weak self] in
            self?.noteInput()
            self?.remotePause()
        }
        nowPlaying.onNext = { [weak self] in
            guard let self else { return }
            self.noteInput()
            self.zap(self.prefs.reverseZap ? -1 : 1)
        }
        nowPlaying.onPrevious = { [weak self] in
            guard let self else { return }
            self.noteInput()
            self.zap(self.prefs.reverseZap ? 1 : -1)
        }
    }

    /// A pausa guarda o sítio: o catch-up, ou a pausa do direto neste canal. Com a app em segundo plano não (ninguém a
    /// vê e a ligação ficava aberta): pára o stream e liberta a ligação.
    private var remoteCanPause: Bool { !backgrounded && (catchup != nil || (extras.isEmpty && player.timeshift.available)) }

    func remotePlay() {
        if remoteStopped, let current {
            play(current, remember: false)
        } else if player.paused {
            player.togglePause()
        }
    }

    private func remotePause() {
        guard player.state == .playing, !player.paused else { return }
        if remoteCanPause {
            player.togglePause()
        } else {
            player.stop()
            remoteStopped = true
        }
    }
}

/// Liga o centro de controlo ao modelo (na raiz das duas apps): atualiza-se quando muda o canal, o programa ou a pausa,
/// e de meio em meio minuto (o programa seguinte começa sem mais nada mudar).
struct NowPlayingBridge: ViewModifier {
    let model: AppModel

    func body(content: Content) -> some View {
        content
            .onAppear {
                model.connectNowPlaying()
                model.startIdleWatch()
            }
            .onChange(of: model.nowPlayingInfo, initial: true) { _, info in model.nowPlaying.update(info) }
            .task {
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(30))
                    model.nowPlaying.update(model.nowPlayingInfo)
                }
            }
    }
}
