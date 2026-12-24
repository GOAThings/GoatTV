import GoatCore
import SwiftUI
import UIKit

/// O ecrã principal, com as teclas do GoatTV Android: ← lista de canais, → canal anterior, ↑/↓ mudam de canal,
/// OK abre a barra com os botões (áudio, legendas, imagem, favorito, definições).
struct PlayerScreen: View {
    @Environment(AppModel.self) private var model

    enum Panel: Equatable {
        case none
        case channels
        case groups
        /// Pedir o PIN para abrir um grupo bloqueado.
        case pin(String)
        /// Pedir o PIN de um canal com PIN (ver AppModel.channelPin).
        case channelPin
        case search
        case recordings
        case sleep
        case second
        /// O canal de reserva do canal a ver (ver BackupChannelPanel).
        case backup
        /// O teletexto do canal, por cima do vídeo (ver TeletextTv).
        case teletext
        case settings(SettingsPanel.Page)
    }

    enum Focus: Hashable {
        case surface
        case channel(Int)
        case group(String)
        case gear
        case recordings
        case sports
        case swap
        case playlist(String)
        case addPlaylist
        /// A barra completa (OK): um botão, a linha do programa por cima deles, um canal da fila por baixo (a posição dele) e uma
        /// linha do "Mais".
        case hud(HudButton)
        case hudLine
        case hudCard(Int)
        case hudMore(HudButton)
        /// Um botão lateral da coluna dos grupos (o índice).
        case side(Int)
        /// Um programa no guia do canal ao lado da lista (pelo início).
        case programme(Int64)
        /// Um botão do aviso das paragens (NetHintCard).
        case net(String)
        /// Uma linha do menu das faixas (TrackPicker).
        case track(String)
    }

    /// O tema dos painéis (ver Prefs.PanelLook).
    @Environment(\.panelLook) private var look
    private var shadowTheme: Bool { look != Prefs.PanelLook.glass }

    @State private var panel: Panel = .none
    @State private var hud = false
    /// A fila dos últimos canais vistos, por baixo da barra completa (↓ nos botões), e o canal que se deixou nela com o último OK.
    @State private var hudRow = false
    @State private var hudBefore: String?
    /// O "Mais" da barra completa, no lugar dela.
    @State private var hudMore = false
    /// O botão da barra com o foco, ou o último que o teve: ao fechar o que ele abriu, volta-se a ele.
    @State private var hudButton: HudButton?
    @State private var zapCard = false
    @State private var zapToken = 0
    @State private var browseGroup = SpecialCategory.all
    /// A linha com foco da lista de canais e da de grupos, para quando o foco sai de lá (ver LongList).
    @State private var lastRows = LastRows()
    @State private var showGuide = false
    /// O canal do guia ao lado da lista (→ num canal): fica o mesmo enquanto o foco anda nos programas.
    @State private var guideChannel: Channel?
    /// O aviso "este canal está sempre a parar" está à vista (uma vez por canal, 30 s, como no Android).
    @State private var netHint = false
    /// O menu das faixas aberto ao centro (áudio ou legendas), como no Android.
    @State private var trackPicker: TrackKind?
    enum TrackKind { case audio, subtitles }
    @State private var playlistMenu = false
    /// Fecha os painéis e a barra ao fim de uns segundos sem mexer (ver [touch]).
    @State private var autoClose = AutoClose()
    /// A escrever num campo das Definições: o painel não fecha sozinho.
    @State private var typing = false
    @State private var now = nowMs()
    /// O guia de TV em grelha (o vídeo encolhe para o canto).
    @State private var tvGuide = false
    /// O guia com a imagem em cima já está montado: o vídeo pode começar a encolher (montar a grelha a meio da animação
    /// fazia-a saltar).
    @State private var stageOn = false
    /// O Sports Hub (painéis opacos por cima de tudo; o vídeo continua por trás).
    @State private var sportsHub = false
    /// O guia foi aberto pelo Voltar: fechá-lo conta como o 1.º Voltar para sair.
    @State private var guideFromBack = false
    /// Durante 2,5 s depois de um Voltar, o seguinte sai da app (o sistema trata-o).
    @State private var exitArmed = false
    @State private var exitToken = 0
    // Catch-up
    @State private var catchupPosition: Int64 = 0
    @State private var pendingSeek: Int64?
    @State private var seekToken = 0
    @State private var catchupBar = false
    @State private var catchupBarToken = 0
    // Pausar o direto: o salto por confirmar, em ms atrás do direto (← → somam-se, como no catch-up).
    @State private var tsPending: Int64?
    @State private var tsSeekToken = 0
    // Lembretes e temporizador
    @State private var reminder: AppModel.Reminder?
    @State private var sleepWarning: Int?
    // Versão nova (ver UpdateCard)
    @State private var updateHidesIn = updateCardSeconds
    // Canais extra (até 3, 4 no ecrã com o principal)
    @State private var split = false
    /// O canal na imagem grande (no dividido, no primeiro lugar): 0 é o principal, 1… os extra.
    @State private var bigTile = 0
    /// O canal com foco: é o que se ouve e o que ↑/↓ mudam (0 = o principal).
    @State private var focusTile = 0
    /// O lugar extra cujo canal a escolha vai mudar, ou nil para acrescentar um.
    @State private var pickerSlot: Int?
    @FocusState private var focus: Focus?

    /// Onde fica um vídeo: tamanho (nil = ecrã inteiro), canto e margens.
    private struct VideoBox {
        var size: CGSize?
        var alignment: Alignment = .center
        var top: CGFloat = 0
        var leading: CGFloat = 0
        var trailing: CGFloat = 0
        var z: Double = 0

        static let full = VideoBox()
    }

    /// O guia com a imagem em cima aberto: o vídeo encolhe para a janela dele.
    private var stageOpen: Bool { stageOn && tvGuide && StageColors.of(model.prefs) != nil }
    /// O guia à vista (o da imagem em cima só depois de montado).
    private var guideShown: Bool { tvGuide && (stageOn || StageColors.of(model.prefs) == nil) }
    private var tileCount: Int { 1 + model.extras.count }

    /// Os canais pela ordem dos lugares: o da imagem grande primeiro, os outros pela ordem deles.
    private var order: [Int] {
        let big = min(max(bigTile, 0), tileCount - 1)
        return [big] + (0..<tileCount).filter { $0 != big }
    }

    /// Onde fica o canal [tile] (0 = o principal). Com o guia aberto o principal continua em ecrã inteiro (o guia
    /// fica por cima, escurecido).
    private func box(of tile: Int) -> VideoBox {
        if guideShown || tileCount == 1 { return .full }
        let r = tileRects(tileCount, split: split)[order.firstIndex(of: tile) ?? 0]
        if r.width >= 1, r.height >= 1 { return .full }
        let w: CGFloat = 1920, h: CGFloat = 1080
        return VideoBox(size: CGSize(width: r.width * w, height: r.height * h), alignment: .topLeading,
                        top: r.minY * h, leading: r.minX * w, z: split ? 0 : 0.5)
    }

    /// Enquanto um canal extra não dá: a sintonizar, ou sem sinal (a voltar a tentar).
    private func extraStatus(_ p: PlayerEngine) -> String? {
        switch p.state {
        case .playing: return p.reconnects > 0 ? model.strings.r("no_signal") : nil
        case .failed: return model.strings.r("no_signal")
        default: return p.reconnects > 0 ? model.strings.r("no_signal") : model.strings.r("tuning")
        }
    }

    private func videoView(_ view: UIView, box: VideoBox, name: String?, audible: Bool, status: String? = nil, inStage: Bool = false) -> some View {
        let small = box.size != nil
        // Mais arredondado no dividido (canais maiores), como no Android.
        let corner = split ? Corners.split : Corners.pip
        return VideoSurface(view: view)
            .frame(width: box.size?.width, height: box.size?.height)
            .clipShape(RoundedRectangle(cornerRadius: small ? corner : (inStage ? Corners.pip / StageLayout.scale : 0), style: .continuous))
            .overlay {
                if small, !tvGuide {
                    RoundedRectangle(cornerRadius: corner, style: .continuous)
                        .strokeBorder(audible ? AnyShapeStyle(Theme.accent(model.prefs.accent)) : AnyShapeStyle(Color.white.opacity(0.35)), lineWidth: audible ? 5 : 2)
                }
            }
            .overlay {
                if let status, !tvGuide {
                    Text(status)
                        .font(.goat(size: 24, weight: .semibold))
                        .foregroundStyle(.white.opacity(0.8))
                }
            }
            .overlay(alignment: .bottomLeading) {
                if let name, small, !tvGuide {
                    HStack(spacing: 10) {
                        if audible { Image(systemName: "speaker.wave.2.fill") }
                        Text(name).lineLimit(1)
                    }
                    .font(.goat(size: 22, weight: .semibold))
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .background(Capsule().fill(Color.black.opacity(0.6)))
                    .padding(16)
                }
            }
            .padding(.top, box.top)
            .padding(.leading, box.leading)
            .padding(.trailing, box.trailing)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: box.alignment)
            .modifier(StageFit(on: inStage))
            .ignoresSafeArea()
            .zIndex(box.z)
    }

    /// O ecrã sem as reações (o body é este mais os onChange/task): numa só expressão o Swift não a conseguia verificar
    /// a tempo ("unable to type-check this expression in reasonable time").
    private var layers: some View {
        ZStack(alignment: .topLeading) {
            // O vídeo: em ecrã inteiro, pequeno no canto com o guia aberto, ou com o segundo canal ao lado.
            videoView(model.player.view, box: box(of: 0), name: model.current?.name, audible: tileCount == 1 || focusTile == 0, inStage: stageOpen)

            // Uma rádio (só som): o logótipo, o nome e o programa no lugar da imagem preta (com o principal em grande).
            if model.isRadio, tvGuide || box(of: 0).size == nil, model.player.state != .failed, let channel = model.current {
                RadioView(channel: channel, logo: model.logo(for: channel), programme: model.currentProgramme,
                          label: model.strings.r("radio_label"), playing: model.player.state == .playing && !model.player.paused,
                          accent: model.prefs.accent)
                    .modifier(StageFit(on: stageOpen))
                    .ignoresSafeArea()
                    .allowsHitTesting(false)
            }

            if !guideShown {
                ForEach(Array(model.extras.enumerated()), id: \.element.engine) { i, extra in
                    let p = model.player(of: extra)
                    videoView(p.view, box: box(of: i + 1), name: extra.channel.name, audible: focusTile == i + 1, status: extraStatus(p))
                }
            }

            surface

            playerStatus

            // "A dar da reserva": a linha no topo, como a de sintonizar (esvazia-se enquanto o aviso dura), como no Android.
            if let notice = model.sourceNotice, panel == .none, !hud, !tvGuide {
                SourceNotice(message: notice)
                    .transition(.opacity)
            }

            // Ligação → Gráfico no vídeo: a velocidade e o buffer num canto.
            if model.prefs.netGraph, !tvGuide, panel == .none, let channel = model.current {
                NetGraphCard(st: model.net.state, channel: channel.name)
                    .padding(.leading, 96)
                    .padding(.top, 54)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    .allowsHitTesting(false)
            }

            if let kind = trackPicker, panel == .none, !tvGuide {
                let s = model.strings
                TrackPicker(title: kind == .audio ? s.t("Audio", "Áudio") : s.t("Subtitles", "Legendas"),
                            options: trackChoices(kind), subtitleLook: kind == .subtitles,
                            focus: $focus, focusValue: { Focus.track($0) }, onClose: { closeTracks() })
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .transition(.opacity)
            }

            if netHint, panel == .none, !tvGuide {
                NetHintCard(st: model.net.state, actions: netHintActions, focus: $focus, focusValue: { Focus.net($0) })
                    .padding(.bottom, 64)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
                    .onExitCommand { closeNetHint() }
            }

            // O fundo do guia com a imagem em cima: fecha-se à volta do vídeo enquanto ele encolhe (e abre ao sair).
            if let c = StageColors.of(model.prefs) {
                StageBackdrop(colors: c, open: stageOpen).zIndex(0.9)
            }

            if tvGuide, let playing = model.current {
                GuideView(
                    playing: playing,
                    stage: StageColors.of(model.prefs),
                    startGroup: model.groupId,
                    onPlay: { channel, group in
                        model.play(channel, from: group)
                        closeGuide(fromBack: false)
                    },
                    onCatchup: { channel, entry in
                        model.playCatchup(channel, entry)
                        closeGuide(fromBack: false)
                        showCatchupBar()
                    },
                    onClose: { closeGuide(fromBack: guideFromBack) }
                )
                // Enquanto se monta fica quase invisível (a 0 não recebia o foco).
                .opacity(guideShown ? 1 : 0.02)
                // Gravar um canal com PIN pede-o por cima do guia: o foco passa para o teclado do PIN.
                .disabled(panel == .channelPin)
                .zIndex(1)
                .transition(.opacity)
            }

            if sportsHub {
                SportsHubView(
                    onPlayed: { sportsHub = false; focusLater(.surface) },
                    onClose: { sportsHub = false; focusLater(.surface) }
                )
                .zIndex(10)
                .transition(.opacity)
            }

            if let cu = model.catchup, !tvGuide {
                VStack {
                    HStack {
                        Spacer()
                        CatchupPill(paused: model.player.paused, label: catchupBadge(cu))
                    }
                    Spacer()
                    if seekBarShown, !hud {
                        CatchupBar(catchup: cu, positionMs: catchupPosition, pendingSeekMs: pendingSeek, paused: model.player.paused,
                                   badge: catchupBadge(cu))
                            .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                }
                .padding(.horizontal, 64)
                .padding(.vertical, 48)
                .ignoresSafeArea()
                .allowsHitTesting(false)
            }

            if tsActive, !tvGuide {
                let shifted = tsShifted
                let bar = seekBarShown && !hud
                VStack {
                    HStack {
                        Spacer()
                        // Atrás do direto, a cápsula no canto diz quanto (como a do catch-up).
                        if shifted, model.player.state == .playing {
                            CatchupPill(paused: model.player.paused, label: behindLabel(tsPending ?? timeshift.behindMs))
                        }
                    }
                    Spacer()
                    if bar {
                        TimeshiftBar(channel: model.current?.name ?? "", behindMs: timeshift.behindMs, windowMs: timeshift.windowMs,
                                     pendingBehindMs: tsPending, paused: model.player.paused, atLive: timeshift.atLive)
                            .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                }
                .padding(.horizontal, 64)
                .padding(.vertical, 48)
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .animation(.easeOut(duration: 0.18), value: bar)
            }

            if zapCard, !hud, panel == .none, let channel = model.current {
                ZStack(alignment: .bottomLeading) {
                    // O canto escurecido, a desvanecer até ao meio do ecrã (sem orla).
                    EllipticalGradient(stops: [.init(color: .black.opacity(0.75), location: 0), .init(color: .black.opacity(0.5), location: 0.35),
                                               .init(color: .black.opacity(0.15), location: 0.7), .init(color: .clear, location: 1)],
                                       center: .bottomLeading, startRadiusFraction: 0, endRadiusFraction: 1.5)
                    ZapCard(channel: channel, now: now)
                }
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .transition(.opacity)
            }

            if hud, panel == .none, let channel = model.current {
                VStack {
                    Spacer()
                    hudView(channel)
                }
                .overlayPreferenceValue(HudMoreButton.self) { button in
                    // O balão do "Mais", a sair do botão dele.
                    GeometryReader { geo in
                        if hudMore, let button { hudMoreView(channel, geo[button], geo.size) }
                    }
                }
                .ignoresSafeArea()
                // À frente dos canais também enquanto sai (ao abrir o guia, a imagem do dividido tapava-a).
                .zIndex(0.8)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }


            // Tema Sombra: sem painel, as listas e as Definições ficam à esquerda por cima de uma sombra.
            if shadowTheme, panel == .channels || panel == .groups || isPin || isSettings {
                Theme.panelShadow
                    .ignoresSafeArea()
                    .allowsHitTesting(false)
                    .transition(.opacity)
                // Com o guia de um canal ao lado da lista, a sombra continua até ao fim dele.
                if panel == .channels, showGuide {
                    Theme.guideShadow
                        .ignoresSafeArea()
                        .allowsHitTesting(false)
                        .transition(.opacity)
                }
            }

            // O PIN pedido no guia: o guia escurece, senão as letras dele liam-se através do painel.
            if tvGuide, panel == .channelPin {
                Color.black.opacity(0.8).ignoresSafeArea().allowsHitTesting(false).zIndex(1.5).transition(.opacity)
            }

            if panel == .channels || panel == .groups || isPin {
                HStack(alignment: .top, spacing: 20) {
                    sidePanel
                    if panel == .channels, showGuide, let channel = guideChannel ?? focusedChannel {
                        ChannelGuidePanel(channel: channel, now: now, focus: $focus, focusValue: { Focus.programme($0) }, onPlay: {
                            model.play(channel, from: browseGroup)
                            closePanel()
                        }, onCatchup: { e in
                            closePanel()
                            model.playCatchup(channel, e)
                            showCatchupBar()
                        }, onBack: closeChannelGuide)
                            .transition(.opacity)
                    }
                    // Com os grupos abertos, os canais saem (só os grupos no ecrã), como no Android.
                    Spacer(minLength: 0)
                }
                .padding(.leading, 40)
                .padding(.vertical, 40)
                .ignoresSafeArea()
                // O PIN pedido no guia fica por cima dele.
                .zIndex(tvGuide ? 2 : 0)
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            if panel == .search {
                HStack {
                    SearchPanel(onPick: pickSearch)
                        .onExitCommand(perform: closePanel)
                    Spacer(minLength: 0)
                }
                .padding(.leading, 40)
                .padding(.vertical, 40)
                .ignoresSafeArea()
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            if panel == .backup, let channel = model.current {
                HStack {
                    Group {
                        if model.proMode {
                            // Modo TV Pro: as fontes do canal, da melhor para a pior; OK abre uma.
                            ProSourcesPanel(channel: channel) { index in
                                closePanel()
                                model.tryProSource(index)
                            }
                        } else {
                            BackupChannelPanel(channel: channel) { target in
                                closePanel()
                                // Fecha a ligação à lista principal e abre a da reserva (o aviso aparece quando der).
                                model.tryBackup(target)
                            }
                        }
                    }
                    .onExitCommand(perform: closePanel)
                    Spacer(minLength: 0)
                }
                .padding(.leading, 40)
                .padding(.vertical, 40)
                .ignoresSafeArea()
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            if panel == .recordings {
                HStack {
                    RecordingsPanel(onPlay: { info in
                        closePanel()
                        model.playRecording(info)
                        showCatchupBar()
                    })
                    .onExitCommand(perform: closePanel)
                    Spacer(minLength: 0)
                }
                .padding(.leading, 40)
                .padding(.vertical, 40)
                .ignoresSafeArea()
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            // A gravar: a cápsula da gravação no canto da de voltar a ligar (à esquerda com o segundo canal à direita),
            // por baixo da do catch-up ou de quanto se está atrás do direto. Com um painel aberto sai (tapava o
            // cabeçalho dele), e com um cartão da gravação também: é ele que se abre nesse canto.
            if let rec = model.recordings.active.first, panel == .none, !tvGuide, !recordingCard {
                VStack {
                    HStack {
                        if model.extras.isEmpty { Spacer() }
                        RecPill(info: rec)
                        if !model.extras.isEmpty { Spacer() }
                    }
                    Spacer()
                }
                .padding(.top, 48 + recPillTop)
                .padding(.horizontal, 64)
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .transition(.opacity)
            }

            if panel == .second {
                HStack {
                    SecondChannelPicker(replacing: pickerSlot, onPick: { c, ch, g in
                        let slot = pickerSlot
                        model.openExtra(c, ch, groupId: g, slot: slot)
                        // O canal novo fica com o foco (e o som); mudar um deixa o foco nele.
                        focusTile = (slot ?? (model.extras.count - 1)) + 1
                        closePanel()
                    }, onClose: closePanel)
                    Spacer(minLength: 0)
                }
                .padding(.leading, 40)
                .padding(.vertical, 40)
                .ignoresSafeArea()
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            if panel == .sleep {
                HStack {
                    Spacer(minLength: 0)
                    SleepPicker(onPick: { minutes in
                        model.setSleepTimer(minutes)
                        closePanel()
                    }, onClose: closePanel)
                }
                .padding(.trailing, 40)
                .padding(.vertical, 40)
                .ignoresSafeArea()
                .transition(.move(edge: .trailing).combined(with: .opacity))
            }

            // Os cartões da gravação: a cápsula do canto abre-se para baixo com a pergunta (no mesmo sítio).
            if recordingCard, panel == .none, !tvGuide {
                VStack {
                    HStack(alignment: .top) {
                        if model.extras.isEmpty { Spacer() }
                        if let prompt = model.switchPrompt, prompt.live {
                            BehindLiveSwitchCard(prompt: prompt)
                        } else if let prompt = model.switchPrompt {
                            RecordingSwitchCard(prompt: prompt, info: model.recordings.active.first)
                        } else if let soon = model.recordings.prompt {
                            RecordingPromptCard(recording: soon)
                        }
                        if !model.extras.isEmpty { Spacer() }
                    }
                    Spacer()
                }
                .padding(.top, 48 + recPillTop)
                .padding(.horizontal, 64)
                .ignoresSafeArea()
                .transition(.opacity)
            }

            if let reminder, panel == .none, !tvGuide, !recordingCard {
                VStack {
                    Spacer()
                    HStack {
                        ReminderCard(reminder: reminder, onWatch: {
                            model.consumeReminder(reminder, watch: true)
                            self.reminder = nil
                            focusLater(.surface)
                        }, onDismiss: {
                            model.consumeReminder(reminder, watch: false)
                            self.reminder = nil
                            focusLater(.surface)
                        })
                        Spacer()
                    }
                }
                .padding(64)
                .ignoresSafeArea()
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            // Versão nova: um cartão no canto, só com o vídeo livre (como no Android); sem foco, não mexe nas teclas.
            if showUpdate, let notice = model.updateNotice {
                VStack {
                    Spacer()
                    HStack {
                        Spacer()
                        UpdateCard(notice: notice, hidesIn: updateHidesIn)
                    }
                }
                .padding(.trailing, 64)
                .padding(.bottom, 56)
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .transition(.offset(x: 170).combined(with: .opacity))
            }

            if let sleepWarning {
                SleepWarning(seconds: sleepWarning)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .allowsHitTesting(false)
            }

            // "Ainda estás a ver?" e o ecrã de parado (definição idle_stop).
            IdleOverlay()

            if panel == .teletext {
                TeletextTv(onClose: closePanel)
                    .transition(.opacity)
            }

            if case .settings(let page) = panel {
                // À esquerda, como as listas, em todos os temas.
                HStack {
                    SettingsPanel(start: page, onClose: closePanel)
                        .id(page)
                    Spacer(minLength: 0)
                }
                .padding(.leading, 40)
                .padding(.vertical, 40)
                .ignoresSafeArea()
                .transition(.move(edge: .leading).combined(with: .opacity))
            }
        }
        .animation(.easeOut(duration: 0.18), value: panel)
        .animation(.easeOut(duration: 0.18), value: showGuide)
        .animation(.easeOut(duration: 0.18), value: hud)
        .animation(.easeOut(duration: 0.16), value: hudMore)
        .animation(.easeOut(duration: 0.24), value: hudRow)
        .animation(.easeOut(duration: 0.18), value: zapCard)
        .animation(.easeOut(duration: 0.25), value: tvGuide)
        .animation(.easeOut(duration: 0.2), value: sportsHub)
        .animation(.easeOut(duration: 0.25), value: split)
        .animation(.easeOut(duration: 0.25), value: bigTile)
        .animation(.easeOut(duration: 0.25), value: tileCount)
    }

    // O corpo vem em partes (layers → changes → prompts → timers → body): numa só cadeia, o compilador do tvOS
    // desistia de lhe verificar os tipos ("unable to type-check this expression in reasonable time").

    private var changes: some View {
        layers
        // Só tem som o canal com foco.
        .onChange(of: focusTile) { _, _ in applyAudio() }
        .onChange(of: tvGuide) { _, open in
            guard open, StageColors.of(model.prefs) != nil else { stageOn = false; return }
            Task { @MainActor in
                // Montar a grelha ocupa a thread principal: espera-se por três voltas seguidas a tempo (no máximo 1 s).
                let limit = ContinuousClock.now + .seconds(1)
                var smooth = 0
                while smooth < 3, ContinuousClock.now < limit {
                    let before = ContinuousClock.now
                    try? await Task.sleep(for: .milliseconds(16))
                    smooth = ContinuousClock.now - before < .milliseconds(30) ? smooth + 1 : 0
                }
                if tvGuide { withAnimation(.easeInOut(duration: 0.32)) { stageOn = true } }
            }
        }
        // Botão "Abrir um grupo" de outra lista: com ela no ecrã (e o canal dela a começar), abre o grupo.
        .onChange(of: model.content?.playlist.id) { _, id in
            guard let pending = model.pendingSideGroup, pending.playlist == id else { return }
            model.pendingSideGroup = nil
            Task { @MainActor in
                try? await Task.sleep(for: .milliseconds(500))
                openSideGroup(pending.playlist, pending.group)
            }
        }
        // Um canal com PIN pedido (lista, guia, lembrete, Top Shelf): o teclado do PIN no painel; respondido, fecha.
        .onChange(of: model.channelPin) { _, request in
            if request != nil {
                hud = false
                zapCard = false
                panel = .channelPin
                touch()
            } else if panel == .channelPin {
                closePanel()
            }
        }
        .onChange(of: model.teletextRequest) { _, _ in
            guard model.player.teletextPages != nil else { return }
            panel = .teletext
        }
        .onChange(of: model.extras.map(\.channel.key)) { _, _ in
            // Um canal extra fechou: o foco e a imagem grande não podem ficar num lugar que já não existe.
            if focusTile >= tileCount { focusTile = tileCount - 1 }
            if bigTile >= tileCount { bigTile = 0 }
            if tileCount == 1 { split = false }
            applyAudio()
        }
    }

    private var prompts: some View {
        changes
        .animation(.easeOut(duration: 0.18), value: reminder)
        .animation(.easeOut(duration: 0.18), value: model.switchPrompt?.id)
        .animation(.easeOut(duration: 0.18), value: model.recordings.prompt?.id)
        .animation(.easeOut(duration: 0.18), value: model.recordings.active.first?.id)
        .animation(.easeOut(duration: 0.4), value: model.sourceNotice)
        .animation(.easeOut(duration: 0.25), value: netHint)
        // A ligação do canal a dar, de segundo a segundo (a página Ligação, o gráfico e o aviso das paragens).
        .task(id: model.current?.key) {
            model.net.reset()
            while !Task.isCancelled {
                model.net.sample(model.player.netSample())
                try? await Task.sleep(for: .seconds(1))
            }
        }
        // "Este canal está sempre a parar": uma vez por canal, quando nada está aberto por cima, durante 30 s.
        .task(id: "\(model.current?.key ?? "")|\(model.prefs.netWarnings)") {
            netHint = false
            guard model.prefs.netWarnings else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                if model.net.state.needsHint, panel == .none, !tvGuide, !hud { break }
            }
            guard !Task.isCancelled else { return }
            netHint = true
            try? await Task.sleep(for: .milliseconds(120))
            if let first = netHintActions.first { focus = .net(first.id) }
            try? await Task.sleep(for: .seconds(30))
            if !Task.isCancelled, netHint { closeNetHint() }
        }
        // Guia, Definições ou painéis por cima: o aviso sai (não fica escondido à espera).
        .onChange(of: panel) { _, now in if now != .none { netHint = false; trackPicker = nil } }
        // Um cartão de gravação que aparece fecha o que estiver aberto por cima do vídeo (fica ele com o foco).
        .onChange(of: model.switchPrompt?.id) { _, id in
            guard id != nil else { return focusLater(.surface) }
            hud = false
            tvGuide = false
            if panel != .none { panel = .none }
        }
        .onChange(of: model.recordings.prompt?.id) { _, id in if id == nil { focusLater(.surface) } }
        .animation(.easeOut(duration: 0.25), value: showUpdate)
        .defaultFocus($focus, .surface)
        .onAppear {
            focus = .surface
            if model.current == nil { showGroups() } else if model.prefs.startup == Prefs.Startup.list { openChannels() }
        }
        // Lista sem nada que se possa abrir: fica a lista de grupos, onde os bloqueados pedem o PIN.
        .onChange(of: model.current == nil) { _, empty in
            if empty { showGroups() }
        }
        .onChange(of: model.zapCount) { _, _ in
            tsPending = nil
            guard panel == .none, !hud, model.prefs.infoSeconds > 0 else { return }
            zapCard = true
            zapToken += 1
        }
        .onChange(of: focus) { old, new in
            touch()
            guard case .hud(let button)? = new else { return }
            // ↓ da linha do programa volta ao botão de onde se veio (como no Android), e não ao que estiver por baixo do fim dela.
            if old == .hudLine, let last = hudButton, last != button { focus = .hud(last) } else { hudButton = button }
        }
    }

    private var timers: some View {
        prompts
        .environment(\.panelActivity) { now in
            typing = now
            touch()
        }
        .onDisappear { autoClose.cancel() }
        .task(id: zapToken) {
            guard zapCard else { return }
            try? await Task.sleep(for: .seconds(max(model.prefs.infoSeconds, 1)))
            if !Task.isCancelled { zapCard = false }
        }
        .task {
            while !Task.isCancelled {
                now = nowMs()
                // Lembretes: um programa marcado vai começar.
                if reminder == nil, let due = model.dueReminder(now) { reminder = due }
                try? await Task.sleep(for: .seconds(15))
            }
        }
    }

    var body: some View {
        timers
        // A posição do catch-up, de segundo a segundo.
        .task(id: model.catchup) {
            while model.catchup != nil, !Task.isCancelled {
                catchupPosition = model.catchupPosition
                try? await Task.sleep(for: .seconds(1))
            }
        }
        .task(id: catchupBarToken) {
            guard catchupBar else { return }
            try? await Task.sleep(for: .seconds(5))
            if !Task.isCancelled { catchupBar = false }
        }
        // Na pausa do direto o mesmo, mas o salto é no disco (o leitor recomeça nesse ponto do anel).
        .task(id: tsSeekToken) {
            guard let target = tsPending else { return }
            try? await Task.sleep(for: .milliseconds(900))
            guard !Task.isCancelled else { return }
            tsPending = nil
            model.player.timeshiftSeek(behindMs: target)
            showCatchupBar()
        }
        // ← → no catch-up: junta os saltos e só pede ao servidor quando se pára de carregar.
        .task(id: seekToken) {
            guard let target = pendingSeek else { return }
            try? await Task.sleep(for: .milliseconds(900))
            guard !Task.isCancelled else { return }
            pendingSeek = nil
            model.seekCatchup(target)
            showCatchupBar()
        }
        // Temporizador: aviso no último minuto; ao acabar, para e sai para o ecrã inicial.
        .task(id: model.sleepAt) {
            sleepWarning = nil
            while let at = model.sleepAt, !Task.isCancelled {
                let left = at.timeIntervalSinceNow
                if left <= 0 {
                    sleepWarning = nil
                    model.sleepNow()
                    return
                }
                sleepWarning = left <= 60 ? Int(left.rounded(.up)) : nil
                try? await Task.sleep(for: .seconds(left <= 61 ? 1 : min(left - 60, 30)))
            }
        }
        // O cartão de versão nova desaparece sozinho; se algo o tapar, volta a contar quando reaparecer.
        .task(id: showUpdate ? model.updateNotice?.version : nil) {
            guard showUpdate else { return }
            updateHidesIn = updateCardSeconds
            while updateHidesIn > 0 {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled else { return }
                updateHidesIn -= 1
            }
            model.dismissUpdateNotice()
        }
        .task(id: exitToken) {
            guard exitArmed else { return }
            try? await Task.sleep(for: .seconds(2.5))
            if !Task.isCancelled { exitArmed = false }
        }
    }

    // MARK: Vídeo e teclas

    /// Um botão invisível do tamanho do ecrã: é ele que tem o foco quando não há nada aberto.
    private var surface: some View {
        Button(action: select) {
            Color.black.opacity(0.001).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(InvisibleButtonStyle())
        .focused($focus, equals: .surface)
        .disabled(panel != .none || hud || tvGuide || sportsHub || reminder != nil || recordingCard || model.idlePhase == .stopped || trackPicker != nil || netHint)
        .onMoveCommand(perform: move)
        .onPlayPauseCommand(perform: playPause)
        .onExitCommand(perform: backAction)
        // O logo da abertura ainda no canto: sai da frente do que se abrir.
        .onChange(of: panel) { OpeningTouch.onTouch?() }
        .onChange(of: showGuide) { OpeningTouch.onTouch?() }
        .onChange(of: model.current?.id) { OpeningTouch.onTouch?() }
        .contextMenu {
            if let channel = model.current {
                Button(model.isFavorite(channel) ? model.strings.removeFavorite : model.strings.addFavorite) {
                    model.toggleFavorite(channel)
                }
            }
        }
    }

    /// OK no vídeo: com a barra do catch-up ou da pausa do direto à vista, pausa e continua; senão abre a barra com os botões.
    private func select() {
        if trackPicker != nil { return closeTracks() }
        if sleepWarning != nil {
            model.setSleepTimer(nil)
            return
        }
        if errorShown, model.playbackError != nil {
            model.retryPlayback()
            return
        }
        if model.catchup != nil || tsShifted, seekBarShown { togglePause() } else { openHud() }
    }

    /// Play/Pausa: no catch-up e na pausa do direto pausa; senão abre a barra com os botões.
    private func playPause() {
        if model.catchup != nil || tsActive { togglePause() } else if !hud { openHud() }
    }

    // MARK: Pausar o direto

    private var timeshift: Timeshift { model.player.timeshift }

    /// A pausa do direto vale para este canal (o principal, em direto e sem o segundo canal).
    private var tsActive: Bool { model.catchup == nil && model.extras.isEmpty && timeshift.available }

    /// Em pausa, atrás do direto, ou a escolher para onde ir: as teclas são as do catch-up (← → recuar/avançar,
    /// OK pausa, ↑ ↓ só mostram a barra, Voltar direto).
    private var tsShifted: Bool { tsActive && (model.player.paused || !timeshift.atLive || tsPending != nil) }

    /// Pausa ou continua (o catch-up ou o direto), com a barra dele à vista em vez da dos botões.
    private func togglePause() {
        model.player.togglePause()
        if hud { closeHud() }
        showCatchupBar()
    }

    /// A barra do catch-up ou da pausa do direto está à vista: o OK é dela.
    private var seekBarShown: Bool {
        model.player.paused || pendingSeek != nil || tsPending != nil || (catchupBar && (model.catchup != nil || tsShifted))
    }

    /// Recua (negativo) ou avança [deltaMs]; o salto só se faz quando se pára de carregar.
    private func tsSeek(_ deltaMs: Int64) {
        let from = tsPending ?? timeshift.behindMs
        tsPending = min(max(0, from - deltaMs), timeshift.windowMs)
        tsSeekToken += 1
        showCatchupBar()
    }

    private func tsGoLive() {
        tsPending = nil
        model.player.timeshiftGoLive()
        catchupBar = false
    }

    /// O Voltar com tudo fechado (como no Android): sai do catch-up ou volta ao direto; abre o guia; ou, à segunda,
    /// sai da app. nil deixa o Voltar para o sistema, que sai para o ecrã inicial.
    /// O cartão de erro do canal à vista: falhou, ou está a tentar outra vez sozinho depois de falhar.
    private var errorShown: Bool {
        model.player.state == .failed || (model.player.state == .opening && model.playbackRetry > 0 && model.playbackError != nil)
    }

    private var backAction: (() -> Void)? {
        // O menu das faixas por cima: o Voltar fecha-o primeiro (mesmo que o foco lhe tenha fugido).
        if trackPicker != nil { return { closeTracks() } }
        if model.catchup != nil { return { model.exitCatchup() } }
        if tsShifted { return { tsGoLive() } }
        if !model.extras.isEmpty { return { closeFocusedExtra() } }
        if exitArmed { return nil }
        if model.prefs.backAction == Prefs.BackAction.guide {
            return {
                guideFromBack = true
                openGuide()
            }
        }
        if model.prefs.exitConfirm { return { armExit() } }
        return nil
    }

    private func applyAudio() {
        if focusTile >= tileCount { focusTile = 0 }
        model.player.setMuted(tileCount > 1 && focusTile != 0)
        let audible = focusTile > 0 ? model.extras[focusTile - 1].engine : nil
        for (i, p) in model.extraPlayers.enumerated() { p.setMuted(i != audible) }
    }

    /// Fecha o canal extra com foco (com o foco no principal, o último que se abriu).
    private func closeFocusedExtra() {
        guard !model.extras.isEmpty else { return }
        model.closeExtra(focusTile > 0 ? focusTile - 1 : model.extras.count - 1)
    }

    private func armExit() {
        exitArmed = true
        exitToken += 1
        model.showToast(model.strings.t("Press Back again to exit", "Carrega outra vez em Voltar para sair"))
    }

    private func openGuide() {
        hud = false
        zapCard = false
        panel = .none
        tvGuide = true
    }

    private func closeGuide(fromBack: Bool) {
        tvGuide = false
        guideFromBack = false
        // Fechar o guia que o Voltar abriu conta como o 1.º Voltar para sair.
        if fromBack {
            if model.prefs.exitConfirm { armExit() } else { exitArmed = true; exitToken += 1 }
        }
        focusLater(.surface)
    }

    private func showCatchupBar() {
        catchupBar = true
        catchupBarToken += 1
    }

    private func pickSearch(_ hit: AppModel.SearchHit) {
        if let p = hit.programme, p.startMs > nowMs() {
            model.toggleReminder(hit.channel, p)
        } else {
            model.play(hit.channel, from: model.groupFor(hit.channel))
            closePanel()
        }
    }

    private func move(_ direction: MoveCommandDirection) {
        if trackPicker != nil { return closeTracks() }
        if sleepWarning != nil {
            model.setSleepTimer(nil)
            return
        }
        // No catch-up e atrás do direto, ↑ ↓ mudam a velocidade.
        if (model.catchup != nil || tsShifted), direction == .up || direction == .down {
            model.player.speed = direction == .up ? PlaybackSpeed.faster(model.player.speed) : PlaybackSpeed.slower(model.player.speed)
            showCatchupBar()
            return
        }
        // No catch-up, ← → andam um minuto para trás e para a frente.
        if let cu = model.catchup, direction == .left || direction == .right {
            let from = pendingSeek ?? catchupPosition
            let step: Int64 = direction == .left ? -60_000 : 60_000
            pendingSeek = min(max(0, from + step), cu.durationMs)
            seekToken += 1
            showCatchupBar()
            return
        }
        // Na pausa do direto (em pausa ou atrás dele): ← → recuam/avançam 10 s, ↑ ↓ só mostram a barra.
        if tsShifted {
            switch direction {
            case .left: tsSeek(-Self.timeshiftStepMs)
            case .right: tsSeek(Self.timeshiftStepMs)
            default: showCatchupBar()
            }
            return
        }
        // Vários canais: ← → passam o foco (e o som) pela ordem dos lugares; ↑ ↓ mudam o canal com foco.
        if !model.extras.isEmpty {
            let o = order
            let at = o.firstIndex(of: focusTile) ?? 0
            switch direction {
            case .left: focusTile = o[(at - 1 + o.count) % o.count]
            case .right: focusTile = o[(at + 1) % o.count]
            case .up: if focusTile > 0 { model.zapExtra(focusTile - 1, -1) } else { model.zap(-1) }
            case .down: if focusTile > 0 { model.zapExtra(focusTile - 1, 1) } else { model.zap(1) }
            @unknown default: break
            }
            return
        }
        switch direction {
        case .left:
            openChannels()
        case .right:
            model.playPrevious()
        case .up:
            if model.prefs.upDown == Prefs.UpDown.list { openChannels() } else { model.zap(-1) }
        case .down:
            if model.prefs.upDown == Prefs.UpDown.list { openChannels() } else { model.zap(1) }
        @unknown default:
            break
        }
    }

    /// "A sintonizar…" / "A voltar a ligar…" no canto, ou o erro explicado ao centro.
    @ViewBuilder
    private var playerStatus: some View {
        let s = model.strings
        // O erro sai da frente enquanto há outra coisa por cima (um painel, as Definições, a barra completa): os painéis
        // deixam ver o que está por trás e os textos misturavam-se. Volta quando isso fecha.
        // Entre tentativas (a abrir outra vez sozinho) o cartão fica, em vez de sumir e voltar a cada tentativa.
        if let error = model.playbackError, errorShown, !tvGuide, panel == .none, !hud {
            // O cartão compacto do Android: o "!" vermelho, os passos e, em baixo, a próxima tentativa a contar.
            PlayerErrorCard(info: error, status: model.playbackStatus, retry: model.playbackRetry,
                            maxRetries: PlayerEngine.maxStartRetries, retrySeconds: model.prefs.reconnectSeconds)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .allowsHitTesting(false)
        } else if model.player.state == .opening || (model.player.reconnects > 0 && !tsShifted), !tvGuide {
            // Também enquanto espera pela próxima tentativa, com a última imagem ainda no ecrã. Com o segundo canal
            // no canto direito, a cápsula passa para a esquerda. Na pausa do direto quem volta a ligar é o gravador,
            // com o vídeo a dar do disco: a cápsula não tapa a da pausa.
            let player = model.player
            if model.extras.isEmpty {
                // Como no Android: a sintonizar e a voltar a ligar, a linha no topo; os failovers ao centro.
                let name = model.current?.name ?? ""
                Group {
                    if !player.wasPlaying, let chain = model.failoverChain {
                        FailoverStage(channel: name, labels: chain.labels, active: chain.active, position: chain.position, total: chain.total)
                    } else if panel == .none {
                        // Com um painel aberto (lista, Definições) a linha não fica por cima do cabeçalho dele.
                        ConnectingLine(channel: name, reconnecting: player.wasPlaying, attempt: player.reconnects,
                                       nextTryAt: player.nextTryAt, waitSeconds: player.retryDelay)
                    }
                }
                .id("\(model.current?.key ?? "")|\(player.wasPlaying)|\(model.failoverChain != nil)")
            } else {
            VStack {
                HStack {
                    TuningPill(channel: model.current?.name ?? "", reconnecting: player.wasPlaying, attempt: player.reconnects,
                               nextTryAt: player.nextTryAt, waitSeconds: player.retryDelay, failover: model.failoverConnecting)
                    if !model.extras.isEmpty { Spacer() }
                }
                Spacer()
            }
            // A gravar, fica por baixo da cápsula da gravação (no mesmo canto).
            .padding(.top, 48 + (!model.recordings.active.isEmpty && panel == .none ? recPillTop + capsuleHeight + 16 : 0))
            .padding(.horizontal, 64)
            .ignoresSafeArea()
            .allowsHitTesting(false)
            }
        }
    }

    /// O cartão de versão nova só aparece com nada aberto por cima do vídeo.
    private var showUpdate: Bool {
        model.updateNotice != nil && panel == .none && !hud && !tvGuide && reminder == nil && sleepWarning == nil &&
            model.catchup == nil && !(timeshift.available && (model.player.paused || !timeshift.atLive))
    }

    /// Há um cartão de gravação no ecrã (mudar de canal a gravar, ou uma marcada noutro canal).
    private var recordingCard: Bool { model.switchPrompt != nil || model.recordings.prompt != nil }

    /// No canto de cima à direita está a cápsula do catch-up ou de quanto se está atrás do direto.
    private var cornerPill: Bool {
        !tvGuide && (model.catchup != nil || (tsShifted && model.player.state == .playing))
    }

    /// A cápsula da gravação: por baixo da do catch-up/atrás do direto, quando essa está lá (a altura dela e o espaço).
    private var recPillTop: CGFloat { cornerPill ? 72 : 0 }

    /// "CATCH-UP", ou "GRAVADO" numa gravação do disco.
    private func catchupBadge(_ cu: Catchup) -> String {
        cu.recording != nil ? model.strings.r("recordings_recorded").uppercased(with: model.strings.locale) : "CATCH-UP"
    }

    /// Pausa do direto: cada ← → recua/avança isto.
    private static let timeshiftStepMs: Int64 = 10_000

    // MARK: Barra com botões (OK)

    /// O que se pode fazer agora no canal a dar: é daqui que saem os botões da barra e as linhas do "Mais" (ver HudRules).
    private func hudState(_ channel: Channel) -> HudState {
        var state = HudState()
        state.canPause = model.catchup != nil || tsActive
        state.offLive = model.catchup != nil || tsShifted
        if model.catchup == nil, let live = Guide.nowNext(model.programmes(for: channel), now: now).now {
            state.canStartOver = model.canCatchup(channel, live)
        }
        // Gravar é do anel da pausa do direto, por isso só com ela; a gravar, o botão pára.
        state.canRecord = model.recordingOf(channel) != nil || tsActive
        state.extras = model.extras.count
        state.canAddChannel = model.extras.count < AppModel.maxExtras
        // O canal de reserva (só no direto, numa lista com reserva); no Modo TV Pro, as fontes do canal.
        state.backup = model.catchup == nil && (model.proMode || model.content.map { model.backupOf($0.playlist.id) != nil } == true)
        // O comando da Apple TV não tem tecla para as Definições. (Guardar imagem fica só no Android: não há Fotografias onde a guardar.)
        state.settings = true
        return state
    }

    private func hudLook(_ channel: Channel) -> HudLook {
        HudLook(paused: model.player.paused, recording: model.recordingOf(channel) != nil, favorite: model.isFavorite(channel),
                aspect: model.channelAspect, split: split, pro: model.proMode, sleepAt: model.sleepAt)
    }

    private func openHud() {
        guard let channel = model.current else { return }
        zapCard = false
        hudRow = false
        hudMore = false
        hudButton = nil
        hud = true
        touch()
        // Na pausa (OK, OK pausa).
        focusLater(.hud(HudRules.first(HudRules.bar(hudState(channel)))))
    }

    private func closeHud() {
        hud = false
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(60))
            if panel == .none, !hud { focus = .surface }
        }
    }

    private func hudView(_ channel: Channel) -> some View {
        let state = hudState(channel)
        let buttons = HudRules.bar(state)
        let look = hudLook(channel)
        return PlayerHud(channel: channel, now: now, catchupPosition: model.catchup == nil ? nil : catchupPosition,
                         behindMs: tsShifted ? timeshift.behindMs : 0, buttons: buttons, look: look,
                         lately: hudRow ? model.watchedLately(before: hudBefore) : [], more: hudMore,
                         moreWidth: hudMore ? HudMore.width(HudRules.more(state), look, model.strings) : 0, focus: $focus,
                         action: { runHud($0, channel) }, onDown: openRow, onPick: pickCard, onUp: closeRow)
            .onPlayPauseCommand(perform: playPause)
            .onExitCommand(perform: closeHud)
            // A pausa chega um instante depois do canal, e o botão com o foco pode sair da barra (ex.: "Ir para o direto").
            .onChange(of: buttons) { old, now in
                guard !hudRow else { return }
                let first = HudRules.first(now)
                if let button = hudButton, now.contains(button), button != HudRules.first(old) || button == first { return }
                focusLater(.hud(first))
            }
    }

    private func hudMoreView(_ channel: Channel, _ button: CGRect, _ screen: CGSize) -> some View {
        HudMore(rows: HudRules.more(hudState(channel)), look: hudLook(channel), button: button, screen: screen, focus: $focus,
                action: { runHud($0, channel) }, onClose: {
            hudMore = false
            touch()
            focusLater(.hud(.more))
        })
        // Cresce do bico, que está no fundo do balão, e volta para ele.
        .transition(.scale(scale: 0.92, anchor: UnitPoint(x: button.midX / max(1, screen.width), y: 1)).combined(with: .opacity))
    }

    /// ↓ nos botões: a fila dos últimos canais vistos (Definições → Mudança de canal), no primeiro, que é o de antes. Sem outro
    /// canal visto, ou com ela desligada, não faz nada.
    private func openRow() {
        hudBefore = nil
        let lately = model.watchedLately(before: nil)
        guard model.prefs.hudRecents, !lately.isEmpty else { return }
        hudRow = true
        touch()
        focusLater(.hudCard(firstCard(lately)))
    }

    private func firstCard(_ lately: [Channel]) -> Int {
        HudRules.firstCard(current: lately.firstIndex { $0.key == model.current?.key } ?? -1, count: lately.count)
    }

    /// ↑ na fila: fecha-a e volta ao botão de onde se veio.
    private func closeRow() {
        hudRow = false
        touch()
        focusLater(.hud(hudButton ?? .channels))
    }

    /// OK num canal da fila: muda para ele e a fila fica, com o que se deixou no princípio e escolhido (OK, OK vai e volta).
    private func pickCard(_ channel: Channel) {
        touch()
        hudBefore = model.current?.key
        model.play(channel)
        // Sem mais nenhum canal que se possa mostrar (o de antes tem PIN), a fila fecha-se.
        let lately = model.watchedLately(before: hudBefore)
        if lately.isEmpty { closeRow() } else { focusLater(.hudCard(firstCard(lately))) }
    }

    /// O que faz cada botão da barra completa e cada linha do "Mais". Os que abrem outra coisa fecham-na.
    private func runHud(_ button: HudButton, _ channel: Channel) {
        touch()
        switch button {
        case .pause: togglePause()
        case .goLive:
            closeHud()
            if model.catchup != nil { model.exitCatchup() } else { tsGoLive() }
        case .startOver:
            guard let live = Guide.nowNext(model.programmes(for: channel), now: now).now else { return }
            closeHud()
            model.playCatchup(channel, live)
            showCatchupBar()
        case .channels:
            hud = false
            openChannels()
        case .guide: openGuide()
        case .record: if model.recordingOf(channel) != nil { model.stopRecording(channel) } else { model.recordNow(channel) }
        case .audio: openTracks(.audio)
        case .subtitles: openTracks(.subtitles)
        case .more:
            hudMore = true
            touch()
        case .favorite: model.toggleFavorite(channel)
        case .pictureFit: model.setChannelAspect(SideActions.next(SideActions.aspects, after: model.channelAspect))
        // O canal com foco passa para a imagem grande (se já lá está, troca com o seguinte).
        case .swap:
            let o = order
            if o.count > 1 { bigTile = focusTile != o[0] ? focusTile : o[1] }
        case .layout: split.toggle()
        case .closeChannel: closeFocusedExtra()
        // O primeiro canal extra, mais um, ou mudar o canal com foco (com o foco no principal, o último aberto).
        case .secondChannel, .addChannel: openPanel(.second, slot: nil)
        case .changeChannel: openPanel(.second, slot: focusTile > 0 ? focusTile - 1 : model.extras.count - 1)
        case .search: openPanel(.search)
        case .recordings: openPanel(.recordings)
        case .backup: openPanel(.backup)
        case .sleep: openPanel(.sleep)
        // Trocar o guia deste canal por outro (só com conta; sem conta explica porquê).
        case .guideChannel:
            if model.hasAccount { openSettings(.epgPick(channel.key, false, channel.name)) } else { model.showToast(model.strings.r("epg_needs_account")) }
        case .settings: openSettings(.root)
        case .savePicture: break
        }
    }

    /// Um painel aberto pela barra completa, no lugar dela. [slot]: na escolha de um canal, o lugar que muda (nil: mais um).
    private func openPanel(_ target: Panel, slot: Int? = nil) {
        hud = false
        if target == .second { pickerSlot = slot }
        panel = target
    }

    // MARK: Painéis

    /// Mexeu-se (uma tecla, o foco, o texto que se escreve): recomeça a contagem para os painéis e a barra fecharem sozinhos
    /// (Definições → Aspeto). Não passa por um @State: cada passo do foco redesenhava o ecrã inteiro uma segunda vez.
    private func touch() {
        autoClose.restart {
            // A barra com os botões fecha ao fim de 8 s (o "Mais" dela fica, como o menu das faixas); os painéis no tempo das definições.
            guard (hud && !hudMore) || (panel != .none && model.prefs.panelTimeout > 0) else { return }
            // O teletexto lê-se devagar: não fecha sozinho.
            if panel == .teletext { return }
            if typing, case .settings = panel { return }
            try? await Task.sleep(for: .seconds(hud && panel == .none ? 8 : model.prefs.panelTimeout))
            guard !Task.isCancelled else { return }
            if hud { closeHud() } else { closePanel() }
        }
    }

    private func openChannels(guide: Bool = false) {
        browseGroup = model.groupId
        lastRows.channel = nil
        showGuide = guide
        zapCard = false
        panel = .channels
        touch()
    }

    private func openSettings(_ page: SettingsPanel.Page) {
        hud = false
        zapCard = false
        panel = .settings(page)
        touch()
    }

    /// Os botões do aviso das paragens (como o netHintActions do Android); cada um fecha o aviso.
    private var netHintActions: [NetHintAction] {
        let s = model.strings
        var list: [NetHintAction] = []
        // Buffer maior.
        let bigger: String? = {
            switch model.prefs.buffer {
            case Prefs.Buffer.live: return Prefs.Buffer.small
            case Prefs.Buffer.small: return Prefs.Buffer.normal
            case Prefs.Buffer.normal: return Prefs.Buffer.large
            default: return nil
            }
        }()
        if let bigger {
            list.append(NetHintAction(id: "buffer", icon: "square.stack.3d.down.right", text: s.r("net_bigger_buffer")) {
                closeNetHint()
                model.setPref("buffer", .string(bigger))
            })
        }
        // O outro formato (TS ⇄ HLS), quando é mesmo outro endereço; o canal volta a abrir por ele.
        if let other = model.player.otherFormat, model.catchup == nil {
            list.append(NetHintAction(id: "format", icon: "arrow.left.arrow.right", text: s.r("net_try_format", other == StreamFormat.hls ? "HLS" : "TS")) {
                closeNetHint()
                model.setPref("stream_format", .string(other))
                if let channel = model.current { model.play(channel, force: true) }
            })
        }
        list.append(NetHintAction(id: "details", icon: "info.circle", text: s.r("net_details")) {
            closeNetHint()
            openSettings(.connection)
        })
        list.append(NetHintAction(id: "dont", icon: "xmark", text: s.r("net_dont_show")) {
            closeNetHint()
            model.setPref("net_warnings", .bool(false))
        })
        return list
    }

    /// Abre o menu das faixas ao centro (fecha o HUD e os painéis, como no Android).
    private func openTracks(_ kind: TrackKind) {
        hud = false
        zapCard = false
        if panel != .none { closePanel() }
        trackPicker = kind
        touch()
    }

    private func closeTracks() {
        trackPicker = nil
        focusLater(.surface)
    }

    /// As faixas do menu: as de áudio, ou "Desligadas" e as legendas.
    private func trackChoices(_ kind: TrackKind) -> [TrackRow] {
        let player = model.player
        switch kind {
        case .audio:
            return player.audioTracks.map { t in
                TrackRow(id: "a\(t.id)", label: t.name, selected: t.id == player.currentAudio) { player.selectAudio(t.id) }
            }
        case .subtitles:
            return player.subtitleTracks.map { t in
                TrackRow(id: "s\(t.id)", label: t.id < 0 ? model.strings.r("subtitles_off") : t.name,
                            selected: t.id == player.currentSubtitle) { player.selectSubtitle(t.id) }
            }
        }
    }

    private func closeNetHint() {
        netHint = false
        if case .net? = focus { focusLater(.surface) }
    }

    /// ← ou Voltar no guia do canal: volta à lista, no canal de onde se veio.
    private func closeChannelGuide() {
        let uid = guideChannel?.uid
        showGuide = false
        guideChannel = nil
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(60))
            if let uid { focus = .channel(uid) }
        }
    }

    private func closePanel() {
        panel = .none
        typing = false
        showGuide = false
        guideChannel = nil
        // Se o painel se fechou sozinho com o menu das listas aberto, da próxima vez os grupos abrem sem ele.
        playlistMenu = false
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(60))
            focus = .surface
        }
    }

    private var isPin: Bool {
        if case .pin = panel { return true }
        return panel == .channelPin
    }

    private var isSettings: Bool {
        if case .settings = panel { return true }
        return false
    }

    private var focusedChannel: Channel? {
        if case .channel(let uid)? = focus { return model.content?.channels.first { $0.uid == uid } }
        return model.current
    }

    private var outline: AnyShapeStyle { Theme.outline(model.prefs.outlineColor, accent: model.prefs.accent) }

    private var sidePanel: some View {
        VStack(alignment: .leading, spacing: 18) {
            if panel == .channels {
                channelHeader
                channelList
            } else if case .pin(let groupId) = panel {
                PinPad(title: model.strings.t("Enter the PIN", "Escreve o PIN"),
                       subtitle: model.groups.first { $0.id == groupId }?.name) { pin in
                    guard model.unlockGroup(groupId, pin: pin) else { return false }
                    showChannels(of: groupId)
                    return true
                }
                .padding(.top, 40)
            } else if panel == .channelPin, let request = model.channelPin {
                PinPad(title: model.strings.t("Enter the PIN", "Escreve o PIN"), subtitle: request.channel.name) { pin in
                    model.unlockChannel(pin)
                }
                .padding(.top, 40)
            } else {
                // ← nos grupos vai para a coluna de botões à esquerda (listas, gravações, definições); → volta.
                HStack(alignment: .top, spacing: 20) {
                    groupRail
                        // Por cima dos grupos: o nome do botão lateral com foco aparece ao lado dele, sobre a lista.
                        .zIndex(1)
                    VStack(alignment: .leading, spacing: 18) {
                        if shadowTheme && playlistMenu {
                            playlistColumn
                        } else {
                            groupHeader
                            groupList
                        }
                    }
                }
            }
        }
        .padding(.vertical, 28)
        .padding(.horizontal, 16)
        .frame(width: model.panelPoints(model.prefs.panelWidth) * (panel == .groups ? 0.85 : 1) + (panel == .groups ? 92 : 0))
        .frame(maxHeight: .infinity, alignment: .top)
        .panelBackground()
        .focusSection()
        .onExitCommand {
            if playlistMenu {
                playlistMenu = false
                focusLater(.swap)
            } else if panel == .channelPin {
                model.channelPin = nil
            } else if isPin {
                showGroups()
            } else if panel == .groups {
                showChannels(of: browseGroup)
            } else if showGuide {
                showGuide = false
                guideChannel = nil
            } else {
                closePanel()
            }
        }
    }

    private var groupName: String {
        model.groups.first { $0.id == browseGroup }?.name ?? model.strings.all
    }

    private var channelHeader: some View {
        let count = model.channels(in: browseGroup).count
        return HStack(alignment: .firstTextBaseline) {
            VStack(alignment: .leading, spacing: 2) {
                Text(groupName).font(Fonts.panelTitle).lineLimit(1)
                // No tema Sombra o cabeçalho é só o nome do grupo.
                if !shadowTheme {
                    Text([model.strings.channelCount(count), model.content?.playlist.name].compactMap { $0 }.joined(separator: " · "))
                        .font(Fonts.panelSubtitle)
                        .foregroundStyle(Theme.textDim)
                        .lineLimit(1)
                }
            }
            Spacer()
            Text("‹ " + model.strings.groups).font(Fonts.rowSubtitle).foregroundStyle(Theme.textFaint)
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 4)
    }

    private var channelList: some View {
        // A lista que se acabou de escolher ainda se lê do disco (um instante): não se mostram os canais da anterior.
        let channels = model.switching ? [] : model.channels(in: browseGroup)
        let guideVersion = model.guideVersion
        // Seletor branco: cada linha pinta a sua placa (não há destaque a deslizar).
        let plates = look == Prefs.PanelLook.shadowWhite || look == Prefs.PanelLook.solid
        // Abre no canal a dar (se estiver neste grupo), senão no primeiro.
        let playing = model.current
        let start = { place(of: playing, in: channels) ?? 0 }
        let focused = focusedPlace(in: channels)
        return ScrollViewReader { proxy in
            ScrollView(.vertical, showsIndicators: false) {
                VStack(spacing: 0) {
                    if channels.isEmpty, !model.switching {
                        Text(browseGroup == SpecialCategory.favorites
                             ? model.strings.t("No favourites yet.\nHold OK on a channel to add it.", "Ainda não tens favoritos.\nMantém OK num canal para o juntar.")
                             : model.strings.noChannels)
                            .font(Fonts.rowSubtitle)
                            .foregroundStyle(Theme.textDim)
                            .multilineTextAlignment(.leading)
                            .padding(30)
                    }
                    LongList(items: channels, centre: focused ?? lastRows.channel ?? start(),
                             height: ChannelRow.height(model.prefs) + (plates ? FillRowStyle.edge : RowButtonStyle.edge) * 2, spacing: 6) { channel in
                        ChannelListRow(channel: channel, now: now, guideVersion: guideVersion, playing: channel.uid == playing?.uid,
                                       plates: plates, outline: outline) {
                            model.play(channel, from: browseGroup)
                            closePanel()
                        }
                        .equatable()
                        .focused($focus, equals: .channel(channel.uid))
                        .accessibilityIdentifier("channel:\(channel.key)")
                        .contextMenu {
                            Button(model.isFavorite(channel) ? model.strings.removeFavorite : model.strings.addFavorite) {
                                model.toggleFavorite(channel)
                            }
                        }
                        .id(channel.uid)
                    }
                }
                .slidingHighlight(outline: outline)
                .padding(.vertical, 8)
                .padding(.horizontal, 6)
            }
            .onMoveCommand { direction in
                if direction == .left { showGroups() }
                if direction == .right, let channel = focusedChannel {
                    // Como no Android: → abre o guia deste canal e o foco passa para lá.
                    guideChannel = channel
                    showGuide = true
                }
            }
            .onChange(of: focused) { _, now in if let now { lastRows.channel = now } }
            // Já no sítio quando aparece; ao mudar de grupo ou de lista, vai para lá.
            .onAppear { if !channels.isEmpty { proxy.scrollTo(channels[start()].uid, anchor: .center) } }
            .task(id: model.switching ? nil : browseGroup) {
                guard !channels.isEmpty else { return }
                let target = channels[start()]
                proxy.scrollTo(target.uid, anchor: .center)
                try? await Task.sleep(for: .milliseconds(80))
                focus = .channel(target.uid)
            }
        }
    }

    /// O lugar de [channel] em [channels]. Em "Todos" sem nada escondido é o número dele na lista inteira, e não se procura.
    private func place(of channel: Channel?, in channels: [Channel]) -> Int? {
        guard let channel else { return nil }
        if channels.indices.contains(channel.uid), channels[channel.uid].key == channel.key { return channel.uid }
        return channels.firstIndex { $0.key == channel.key }
    }

    /// O lugar do canal com foco em [channels], se o foco está nesta lista.
    private func focusedPlace(in channels: [Channel]) -> Int? {
        guard case .channel(let uid)? = focus else { return nil }
        if channels.indices.contains(uid), channels[uid].uid == uid { return uid }
        return channels.firstIndex { $0.uid == uid }
    }

    private var groupHeader: some View {
        HStack(alignment: .center, spacing: 14) {
            VStack(alignment: .leading, spacing: 2) {
                Text(model.strings.groups).font(Fonts.panelTitle).lineLimit(1)
                if let name = model.content?.playlist.name {
                    Text(name).font(Fonts.panelSubtitle).foregroundStyle(Theme.textDim).lineLimit(1)
                }
            }
            Spacer()
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 4)
    }

    /// A coluna de botões à esquerda dos grupos: ⇄ troca de lista (só com mais de uma), as gravações (com um ponto
    /// vermelho enquanto grava), o Sports Hub e ⚙ as Definições. Assim o título dos grupos não fica cortado.
    private var groupRail: some View {
        VStack(spacing: 18) {
            // No Modo TV Pro não se troca de lista: a lista única já tem os canais de todas.
            if model.playlists.count > 1, !model.proMode {
                Button {
                    playlistMenu = true
                    if let id = model.content?.playlist.id { focusLater(.playlist(id)) }
                } label: {
                    Image(systemName: "arrow.left.arrow.right").font(.system(size: 26, weight: .semibold))
                }
                .buttonStyle(IconButtonStyle())
                .focused($focus, equals: .swap)
                .disabled(playlistMenu)
            }
            Button {
                panel = .recordings
            } label: {
                Image(systemName: model.recordings.active.isEmpty ? "record.circle" : "record.circle.fill").font(.system(size: 28))
                    .foregroundStyle(model.recordings.active.isEmpty ? AnyShapeStyle(.primary) : AnyShapeStyle(Color.red))
            }
            .buttonStyle(IconButtonStyle())
            .focused($focus, equals: .recordings)
            .accessibilityIdentifier("recordings")
            .disabled(playlistMenu)
            if SportsEngine.enabled {
                Button {
                    closePanel()
                    sportsHub = true
                } label: {
                    Image(systemName: "sportscourt").font(.system(size: 26, weight: .semibold))
                }
                .buttonStyle(IconButtonStyle())
                .focused($focus, equals: .sports)
                .accessibilityIdentifier("sports")
                .disabled(playlistMenu)
            }
            Button {
                panel = .settings(.root)
            } label: {
                Image(systemName: "gearshape.fill").font(.system(size: 28))
            }
            .buttonStyle(IconButtonStyle())
            .focused($focus, equals: .gear)
            .accessibilityIdentifier("gear")
            .disabled(playlistMenu)
            // Os botões laterais escolhidos (Definições → Aspeto → Botões laterais), depois de um traço.
            let side = model.sideButtons
            if !side.isEmpty {
                Rectangle().fill(Color.white.opacity(0.14)).frame(width: 44, height: 2)
                ForEach(Array(side.enumerated()), id: \.offset) { i, action in
                    Button {
                        runSideButton(action)
                    } label: {
                        Image(systemName: SideActions.symbol(action)).font(.system(size: 26, weight: .semibold))
                    }
                    .buttonStyle(IconButtonStyle())
                    .focused($focus, equals: .side(i))
                    .accessibilityIdentifier("side:" + action)
                    .disabled(playlistMenu)
                    .overlay(alignment: .leading) {
                        // Com foco, o nome num balão ao lado (por cima dos grupos).
                        if focus == .side(i) {
                            Text(sideLabel(action))
                                .font(.goat(size: 26, weight: .semibold))
                                .lineLimit(1)
                                .fixedSize()
                                .padding(.horizontal, 20)
                                .padding(.vertical, 10)
                                .background(RoundedRectangle(cornerRadius: Corners.card, style: .continuous).fill(Color(red: 0.05, green: 0.06, blue: 0.08).opacity(0.96)))
                                .overlay(RoundedRectangle(cornerRadius: Corners.card, style: .continuous).strokeBorder(Color.white.opacity(0.16), lineWidth: 1))
                                .offset(x: 104)
                                .allowsHitTesting(false)
                        }
                    }
                }
            }
        }
        .padding(.top, 4)
        // A altura toda do painel: com a secção só do tamanho dos botões, ← nas linhas de baixo não a encontrava.
        .frame(maxHeight: .infinity, alignment: .top)
        .focusSection()
    }

    /// O nome de um botão lateral; os que mudam de valor dizem também o atual ("Nivelar o volume: Noite").
    private func sideLabel(_ action: String) -> String {
        let name = SideActions.label(action, model)
        let s = model.strings
        switch action {
        case SideActions.audioLevel: return name + ": " + SideActions.valueName(action, model.prefs.audioLevel, s)
        case SideActions.deinterlace: return name + ": " + SideActions.valueName(action, model.prefs.deinterlace, s)
        case SideActions.nextTheme: return name + ": " + SideActions.valueName(action, model.prefs.panelStyle, s)
        case SideActions.hlsQuality:
            guard let q = model.player.hlsQuality, q.options.count > 1 else { return name }
            let chosen = q.selected < 0 ? s.r("auto") : (q.options.first { $0.index == q.selected }?.label ?? s.r("auto"))
            return name + ": " + chosen
        default: return name
        }
    }

    /// Um botão lateral (ver SideActions). Os que abrem outra coisa fecham o painel; os outros (atualizar, mudar um
    /// valor) deixam-no aberto e dizem o novo valor num aviso.
    private func runSideButton(_ action: String) {
        touch()
        let s = model.strings
        func cycle(_ key: String, _ order: [String], _ current: String) {
            let next = SideActions.next(order, after: current)
            model.setPref(key, .string(next))
            model.showToast(SideActions.label(action, model) + ": " + SideActions.valueName(action, next, s))
        }
        switch action {
        case SideActions.refreshGuide: model.refreshEpg()
        case SideActions.reloadChannels: model.reloadPlaylist()
        case SideActions.reconnect: model.retryPlayback()
        // Como no Android: abre as Definições já na página Ligação.
        case "connection": openSettings(.connection)
        case SideActions.aspect:
            let next = SideActions.next(SideActions.aspects, after: model.channelAspect)
            model.setChannelAspect(next)
            model.showToast(s.r("aspect") + ": " + SideActions.valueName(action, next, s))
        case SideActions.audioLevel: cycle("audio_level", SideActions.audioLevels, model.prefs.audioLevel)
        case SideActions.deinterlace: cycle("deinterlace", SideActions.deinterlaces, model.prefs.deinterlace)
        case SideActions.nextTheme: cycle("panel_style", SideActions.themes, model.prefs.panelStyle)
        case SideActions.lockAgain: model.lockAgain()
        // Automático → cada qualidade do stream a dar → Automático; com uma só, diz que não há por onde escolher.
        case SideActions.hlsQuality:
            guard let q = model.player.hlsQuality, q.options.count > 1 else {
                model.showToast(s.r("side_one_quality"))
                return
            }
            let order = [-1] + q.options.map(\.index)
            let next = order[((order.firstIndex(of: q.selected) ?? 0) + 1) % order.count]
            model.player.selectHlsQuality(next)
            let name = next < 0 ? s.r("auto") : (q.options.first { $0.index == next }?.label ?? "")
            model.showToast(s.r("hls_quality") + ": " + name)
        case "audio": openTracks(.audio)
        case "subtitles": openTracks(.subtitles)
        case "previous":
            closePanel()
            model.playPrevious()
        case "favorite":
            if let channel = model.current { model.toggleFavorite(channel) }
        case "guide":
            closePanel()
            openGuide()
        case "search": panel = .search
        case "recordings": panel = .recordings
        case "record":
            guard let channel = model.current else { return }
            if model.recordingOf(channel) != nil { model.stopRecording(channel) } else { model.recordNow(channel) }
        case "sleep": panel = .sleep
        case "sports":
            closePanel()
            sportsHub = true
        default:
            if let g = SideActions.groupOf(action) {
                openSideGroup(g.playlist, g.group)
                return
            }
            guard let id = SideActions.playlistId(action), let playlist = model.playlists.first(where: { $0.id == id }) else { return }
            model.switchPlaylist(playlist, leavePro: true)
            showChannels(of: SpecialCategory.all)
        }
    }

    /// Botão "Abrir um grupo": a lista de canais nesse grupo (o PIN primeiro, se estiver bloqueado). De outra lista,
    /// muda para ela e abre o grupo quando ela chegar (ver o onChange da lista); sem o grupo, fica em Todos.
    private func openSideGroup(_ playlistId: String, _ groupId: String) {
        if model.content?.playlist.id != playlistId {
            guard let playlist = model.playlists.first(where: { $0.id == playlistId }) else { return }
            model.pendingSideGroup = (playlistId, groupId)
            model.switchPlaylist(playlist, leavePro: true)
            return
        }
        let id = model.groups.contains { $0.id == groupId } ? groupId : SpecialCategory.all
        if model.isGroupLocked(id) {
            panel = .pin(id)
        } else {
            showChannels(of: id)
        }
    }

    /// Tema Sombra: as listas no lugar dos grupos (sem caixa por cima), com adicionar uma lista e a dica do site em
    /// baixo. ← ou Voltar regressam ao ⇄.
    private var playlistColumn: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(model.strings.r("playlists"))
                .font(Fonts.panelTitle)
                .lineLimit(1)
                .padding(.horizontal, 16)
                .padding(.bottom, 12)
            ForEach(model.playlists) { playlist in
                Button {
                    playlistMenu = false
                    if playlist.id != model.content?.playlist.id {
                        model.switchPlaylist(playlist)
                        showChannels(of: SpecialCategory.all)
                    } else {
                        focusLater(.swap)
                    }
                } label: {
                    RowContent(title: playlist.name, subtitle: playlist.type.label) {
                        if playlist.id == model.content?.playlist.id { Text("✓").font(Fonts.rowTitle).foregroundStyle(Theme.sky) }
                    }
                }
                .buttonStyle(FillRowStyle())
                .focused($focus, equals: .playlist(playlist.id))
                .contextMenu { playlistActions(playlist) }
            }
            Button {
                playlistMenu = false
                panel = .settings(.newPlaylistType)
            } label: {
                RowContent(title: model.strings.r("add_playlist"))
            }
            .buttonStyle(FillRowStyle())
            .focused($focus, equals: .addPlaylist)
            .padding(.top, 16)
            Text(model.strings.r("playlist_hold_hint") + "\n" + model.strings.r("playlists_site_tip"))
                .font(Fonts.rowSubtitle)
                .foregroundStyle(Theme.textDim)
                .padding(.horizontal, 24)
                .padding(.top, 8)
        }
        .focusSection()
        .onMoveCommand { direction in
            if direction == .left {
                playlistMenu = false
                focusLater(.swap)
            }
        }
    }

    /// O menu das listas por baixo do ⇄.
    private var playlistMenuView: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(model.playlists) { playlist in
                Button {
                    playlistMenu = false
                    model.switchPlaylist(playlist)
                    showChannels(of: SpecialCategory.all)
                } label: {
                    RowContent(title: playlist.name, subtitle: playlist.type.label) {
                        if playlist.id == model.content?.playlist.id { Text("✓").font(Fonts.rowTitle).foregroundStyle(Theme.sky) }
                    }
                }
                .buttonStyle(FillRowStyle(selected: playlist.id == model.content?.playlist.id))
                .focused($focus, equals: .playlist(playlist.id))
                .contextMenu { playlistActions(playlist) }
            }
            Text(model.strings.r("playlist_hold_hint"))
                .font(Fonts.rowSubtitle)
                .foregroundStyle(Theme.textFaint)
                .padding(.horizontal, 16)
                .padding(.top, 6)
        }
        .padding(10)
        .frame(width: 520)
        // O vidro do tema escolhido, como os outros painéis (antes era uma caixa escura fixa).
        .glass(radius: Corners.card, notice: true)
        .focusSection()
    }

    /// Manter OK numa lista (como no Android): voltar a buscar os canais e, na lista aberta, o guia.
    @ViewBuilder
    private func playlistActions(_ playlist: Playlist) -> some View {
        let isCurrent = playlist.id == model.content?.playlist.id
        Button(model.strings.r("reload_channels")) {
            playlistMenu = false
            if isCurrent {
                model.reloadPlaylist()
                focusLater(.swap)
            } else {
                model.switchPlaylist(playlist)
                showChannels(of: SpecialCategory.all)
            }
        }
        // O guia é o da lista aberta: nas outras, escolhê-las já o traz.
        if isCurrent {
            Button(model.strings.r("refresh_epg")) {
                playlistMenu = false
                model.refreshEpg()
                focusLater(.swap)
            }
        }
    }

    private func focusLater(_ target: Focus) {
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(60))
            focus = target
        }
    }

    private var groupList: some View {
        let groups = model.groups
        let focused = { () -> Int? in
            guard case .group(let id)? = focus else { return nil }
            return groups.firstIndex { $0.id == id }
        }()
        return ScrollViewReader { proxy in
            ScrollView(.vertical, showsIndicators: false) {
                LongList(items: groups, centre: focused ?? lastRows.group ?? groups.firstIndex { $0.id == browseGroup } ?? 0, height: Fonts.rowTitleHeight + FillRowStyle.edge * 2, spacing: 6) { group in
                    GroupRow(name: group.name, count: model.channels(in: group.id).count,
                             lock: model.isGroupLockable(group.id) ? (model.isGroupLocked(group.id) ? "🔒" : "🔓") : nil,
                             open: group.id == browseGroup) {
                        if model.isGroupLocked(group.id) {
                            panel = .pin(group.id)
                            touch()
                        } else {
                            showChannels(of: group.id)
                        }
                    }
                    .equatable()
                    .focused($focus, equals: .group(group.id))
                    .accessibilityIdentifier("group:\(group.id)")
                    .disabled(playlistMenu)
                    .id(group.id)
                }
                .slidingHighlight(plate: true)
                .padding(.vertical, 8)
                .padding(.horizontal, 6)
                // Com o menu das listas aberto por cima, os grupos escondem-se.
                .opacity(playlistMenu && !shadowTheme ? 0 : 1)
            }
            .overlay(alignment: .topTrailing) {
                // No tema Sombra as listas abrem na própria coluna (ver playlistColumn).
                if playlistMenu, !shadowTheme { playlistMenuView }
            }
            .onMoveCommand { direction in
                if direction == .right, !playlistMenu, case .group? = focus { showChannels(of: browseGroup) }
            }
            .onChange(of: focused) { _, now in if let now { lastRows.group = now } }
            .onAppear { proxy.scrollTo(browseGroup, anchor: .center) }
            .task {
                try? await Task.sleep(for: .milliseconds(80))
                focus = .group(browseGroup)
            }
        }
    }

    private func showGroups() {
        showGuide = false
        guideChannel = nil
        lastRows.group = nil
        panel = .groups
        touch()
    }

    private func showChannels(of group: String) {
        browseGroup = group
        lastRows.channel = nil
        panel = .channels
        touch()
    }
}

/// A última linha com foco de cada lista. Guardá-la não redesenha nada: só serve quando o foco está fora da lista.
@MainActor private final class LastRows {
    var channel: Int?
    var group: Int?
}

/// Uma tarefa que recomeça de cada vez que se mexe em alguma coisa.
@MainActor private final class AutoClose {
    private var task: Task<Void, Never>?

    func restart(_ work: @escaping @MainActor () async -> Void) {
        task?.cancel()
        task = Task { await work() }
    }

    func cancel() { task?.cancel() }
}

/// Uma linha da lista de canais. Compara-se só o que decide o que se vê nela: a cada passo do foco o ecrã refaz-se, e as
/// linhas que não mudaram não se voltam a montar.
private struct ChannelListRow: View, Equatable {
    let channel: Channel
    let now: Int64
    let guideVersion: Int
    let playing: Bool
    /// Seletor branco: a linha pinta a sua placa.
    let plates: Bool
    let outline: AnyShapeStyle
    let action: () -> Void

    static func == (a: ChannelListRow, b: ChannelListRow) -> Bool {
        a.channel == b.channel && a.now == b.now && a.guideVersion == b.guideVersion && a.playing == b.playing && a.plates == b.plates
    }

    var body: some View {
        let row = Button(action: action) { ChannelRow(channel: channel, now: now, guideVersion: guideVersion) }
        if plates {
            row.buttonStyle(FillRowStyle())
        } else {
            row.buttonStyle(RowButtonStyle(outline: outline, sliding: true, marked: playing))
        }
    }
}

/// Uma linha da lista de grupos (comparada como a dos canais).
private struct GroupRow: View, Equatable {
    let name: String
    let count: Int
    let lock: String?
    /// É o grupo da lista de canais de onde se veio.
    let open: Bool
    let action: () -> Void

    static func == (a: GroupRow, b: GroupRow) -> Bool {
        a.name == b.name && a.count == b.count && a.lock == b.lock && a.open == b.open
    }

    var body: some View {
        Button(action: action) {
            RowContent(title: name) {
                if let lock { Text(lock).font(Fonts.rowValue) }
                Text("\(count)").font(Fonts.rowValue).opacity(0.75)
            }
        }
        .buttonStyle(FillRowStyle(marked: open, sliding: true))
    }
}

/// Ao mudar de canal, em baixo à esquerda: o mesmo estilo do HUD, sem cartão, por cima de um canto escurecido.
struct ZapCard: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let now: Int64

    var body: some View {
        let _ = model.guideVersion
        let current = Guide.nowNext(model.programmes(for: channel), now: now).now
        HStack(spacing: 36) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 216, height: 124), shadow: true)
            }
            VStack(alignment: .leading, spacing: 6) {
                ChannelLine(channel: channel, size: 24)
                Text(current?.title ?? channel.name).font(.goat(size: 42, weight: .bold)).lineLimit(1)
                ProgrammeTimes(entry: current, now: now, barWidth: 220)
            }
            .hudShadow()
        }
        .frame(maxWidth: 1180, alignment: .leading)
        .padding(96)
    }
}

/// Número, nome do canal e ★ se for favorito (por cima do título no zapping e no guia).
struct ChannelLine: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    var size: CGFloat = 26

    var body: some View {
        HStack(spacing: 14) {
            if model.prefs.showNumbers {
                Text(verbatim: "\(channel.num)").font(.goat(size: size, weight: .semibold).monospacedDigit()).foregroundStyle(Theme.textFaint)
            }
            Text(model.isFavorite(channel) ? "\(channel.name)  ★" : channel.name)
                .font(.goat(size: size, weight: .bold))
                .foregroundStyle(Theme.textDim)
                .lineLimit(1)
        }
    }
}

/// "14:15 — 15:45", uma barra pequena e quanto falta; sem guia, o aviso.
struct ProgrammeTimes: View {
    @Environment(AppModel.self) private var model
    let entry: EpgEntry?
    let now: Int64
    var barWidth: CGFloat = 112

    var body: some View {
        HStack(spacing: 18) {
            if let entry {
                Text("\(hhmm(entry.start)) — \(hhmm(entry.end))").fixedSize()
                ProgressLine(value: entry.progress(now: now), height: 5).frame(width: barWidth)
                Text(model.strings.r("minutes_left", "\(max(0, (entry.endMs - now + 59_999) / 60_000))")).fixedSize()
            } else {
                Text(model.strings.noGuideInfo)
            }
        }
        .font(.goat(size: 26, weight: .medium).monospacedDigit())
        .foregroundStyle(Theme.textDim)
        .lineLimit(1)
    }
}

/// A barra larga do programa no HUD, com a cor de destaque e um botão branco no ponto em que vai.
struct WideProgress: View {
    @Environment(AppModel.self) private var model
    let value: Double?
    /// Com o foco (OK pausa): a barra mais grossa e o botão maior, com aro.
    var focused = false

    var body: some View {
        GeometryReader { geo in
            let x = geo.size.width * min(max(value ?? 0, 0), 1)
            let line: CGFloat = focused ? 9 : 6
            ZStack(alignment: .leading) {
                Capsule().fill(Color.white.opacity(focused ? 0.32 : 0.22)).frame(height: line)
                if value != nil || focused {
                    if value != nil { Capsule().fill(Theme.accent(model.prefs.accent)).frame(width: x, height: line) }
                    let ring: CGFloat = focused ? 46 : 30, dot: CGFloat = focused ? 28 : 18
                    Circle().fill(Color.white.opacity(focused ? 0.3 : 0.25)).frame(width: ring, height: ring).offset(x: x - ring / 2)
                    Circle().fill(Color.white).frame(width: dot, height: dot).offset(x: x - dot / 2)
                }
            }
            .frame(height: geo.size.height)
        }
        .frame(height: 30)
    }
}

/// A barra larga como botão (OK pausa o direto): só a barra, que cresce com o foco.
struct ProgressButtonStyle: ButtonStyle {
    let value: Double?

    func makeBody(configuration: Configuration) -> some View {
        Bar(value: value)
    }

    private struct Bar: View {
        let value: Double?
        @Environment(\.isFocused) private var focused

        var body: some View {
            WideProgress(value: value, focused: focused)
                .animation(.easeOut(duration: 0.15), value: focused)
        }
    }
}

extension View {
    /// Sombra para o texto ler-se por cima do vídeo.
    /// Uma sombra curta e escura que contorna as letras, e outra larga e leve por baixo.
    func hudShadow() -> some View {
        shadow(color: .black.opacity(0.85), radius: 1.5, y: 1).shadow(color: .black.opacity(0.45), radius: 6)
    }
}

/// Botão da barra (ícone e texto numa cápsula), como os do Android.
struct ChipButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        Chip(configuration: configuration)
    }

    private struct Chip: View {
        let configuration: Configuration
        @Environment(\.isFocused) private var focused

        var body: some View {
            configuration.label
                .font(.goat(size: 25, weight: .semibold))
                .foregroundStyle(focused ? Color.black : Theme.text)
                .padding(.horizontal, 26)
                .padding(.vertical, 14)
                // Cantos como os dos painéis (em cápsula eram mais redondos do que o resto, como no Android).
                .background(RoundedRectangle(cornerRadius: Corners.control, style: .continuous).fill(focused ? Color.white : Color.white.opacity(0.1)))
                .scaleEffect(focused ? 1.05 : 1)
                .animation(.easeOut(duration: 0.12), value: focused)
        }
    }
}

/// Botão da barra do HUD (como o GlassChipButton do Android): sem foco só ícone e texto, sem fundo (a barra clara por
/// trás é que os junta); com foco, branco com o texto escuro. Cantos de controlo, paralelos aos da barra.
struct HudChipStyle: ButtonStyle {
    var leading: CGFloat = 28
    var trailing: CGFloat = 34
    /// Fica branco mesmo sem o foco (o "Mais" do HUD, com o balão dele aberto).
    var held = false

    func makeBody(configuration: Configuration) -> some View {
        Chip(configuration: configuration, leading: leading, trailing: trailing, held: held)
    }

    private struct Chip: View {
        let configuration: Configuration
        let leading: CGFloat
        let trailing: CGFloat
        let held: Bool
        @Environment(\.isFocused) private var focused

        var body: some View {
            let lit = focused || held
            configuration.label
                .font(.goat(size: 25, weight: .semibold))
                .foregroundStyle(lit ? Color.black : Color.white.opacity(0.85))
                .padding(.leading, leading)
                .padding(.trailing, trailing)
                .padding(.vertical, 16)
                .background(RoundedRectangle(cornerRadius: Corners.control, style: .continuous)
                    .fill(lit ? Color.white : (configuration.isPressed ? Color.white.opacity(0.8) : .clear)))
                .scaleEffect(lit ? 1.05 : 1)
                .animation(.easeOut(duration: 0.12), value: lit)
        }
    }
}

/// Botão só com ícone (a roda dentada dos Grupos).
struct IconButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        IconButton(configuration: configuration)
    }

    private struct IconButton: View {
        let configuration: Configuration
        @Environment(\.isFocused) private var focused

        var body: some View {
            configuration.label
                .foregroundStyle(focused ? Color.black : Theme.textDim)
                .frame(width: 64, height: 64)
                .background(Circle().fill(focused ? Color.white : Color.white.opacity(0.08)))
                .scaleEffect(focused ? 1.08 : 1)
                .animation(.easeOut(duration: 0.12), value: focused)
        }
    }
}
