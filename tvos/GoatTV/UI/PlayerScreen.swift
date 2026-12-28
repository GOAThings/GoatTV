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
        /// Escolher um segundo canal, no tema "ao lado da imagem" (nos outros é uma página do "Mais").
        case second
        /// O canal de reserva do canal a ver (ver BackupChannelPanel).
        case backup
        /// Os números do canal, no canto da imagem (ver ChannelNumbers).
        case numbers
        /// O teletexto do canal, por cima do vídeo (ver TeletextTv).
        case teletext
        case settings(SettingsPanel.Page)
    }

    enum Focus: Hashable {
        case surface
        /// A lista ao lado da imagem (as teclas são todas dela).
        case list
        case channel(Int)
        case group(String)
        case gear
        case recordings
        case sports
        case swap
        case playlist(String)
        case addPlaylist
        /// A barra completa (OK): um botão, a linha do programa por cima deles, e um canal da fila por baixo (a posição dele).
        case hud(HudButton)
        case hudLine
        case hudCard(Int)
        /// Um botão lateral da coluna dos grupos (o índice).
        case side(Int)
        /// Um programa no guia do canal ao lado da lista (pelo início).
        case programme(Int64)
    }

    @Environment(\.layoutDirection) private var direction
    /// O tema dos painéis (ver Prefs.PanelLook).
    @Environment(\.panelLook) private var look
    private var shadowTheme: Bool { look != Prefs.PanelLook.glass }

    @State private var panel: Panel = .none
    @State private var hud = false
    /// A fila dos últimos canais vistos, por baixo da barra completa (↓ nos botões), e o canal que se deixou nela com o último OK.
    @State private var hudRow = false
    @State private var hudBefore: String?
    /// O que se pode fazer quando o canal não abre.
    @State private var trouble = ChannelTrouble()
    /// Os popups dos botões da barra completa: o "Mais", o áudio e a qualidade, as legendas e a imagem.
    @State private var pops = PlayerPops()
    /// O botão da barra com o foco, ou o último que o teve: ao fechar o que ele abriu, volta-se a ele.
    @State private var hudButton: HudButton?
    /// O canal que já dá há um bocado e não se pode pausar: os botões da pausa e da gravação saem da barra ([PauseWatch]).
    @State private var noPause: String?
    @State private var zapCard = false
    @State private var zapToken = 0
    /// A lista do tema "ao lado da imagem"; nil com a clássica. Prepara-se assim que o primeiro canal dá.
    @State private var newList: ListController?
    @State private var newListReady = false
    /// Com uma delas, o canal para onde se muda diz-se na ilha: de quem ela fala, e a mudança em que isso se decidiu.
    @State private var zapSaid: String?
    @State private var zapSeen = 0
    @State private var browseGroup = SpecialCategory.all
    /// A linha com foco da lista de canais e da de grupos, para quando o foco sai de lá (ver LongList).
    @State private var lastRows = LastRows()
    @State private var showGuide = false
    /// O canal do guia ao lado da lista (→ num canal): fica o mesmo enquanto o foco anda nos programas.
    @State private var guideChannel: Channel?
    /// O aviso "este canal está sempre a parar" está à vista (uma vez por canal, 30 s, como no Android).
    @State private var netHint = false
    @State private var playlistMenu = false
    /// O menu que sai de uma linha (mantendo OK), e se se está a manter OK no vídeo.
    @Environment(RowMenu.self) private var menus
    @State private var refocusing: Task<Void, Never>?
    @State private var held = RowSpot()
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
    // Versão nova (ver UpdateReadyNotice)
    @State private var updateHidesIn = updateCardSeconds
    // Canais extra (até 3, 4 no ecrã com o principal)
    @State private var split = false
    /// O canal na imagem grande (no dividido, no primeiro lugar): 0 é o principal, 1… os extra.
    @State private var bigTile = 0
    /// O canal com foco: é o que se ouve e o que ↑/↓ mudam (0 = o principal).
    @State private var focusTile = 0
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

    /// Onde o vídeo fica ao lado das escolhas de um popup: a imagem, sem as barras pretas; com vários canais, o ecrã todo.
    private var roomFit: RoomFit {
        let alone = tileCount == 1 && model.channelAspect == Prefs.Aspect.fit
        return RoomFit(stage: CGSize(width: 1920, height: 1080), picture: alone ? model.player.pictureSize : .zero, rtl: direction == .rightToLeft)
    }

    private func videoView(_ view: UIView, box: VideoBox, name: String?, audible: Bool, status: String? = nil, inStage: Bool = false) -> some View {
        let small = box.size != nil
        // Mais arredondado no dividido (canais maiores), como no Android.
        let corner = split ? Corners.player.split : Corners.player.pip
        return VideoSurface(view: view)
            .frame(width: box.size?.width, height: box.size?.height)
            .clipShape(RoundedRectangle(cornerRadius: small ? corner : (inStage ? Corners.side.pip / StageLayout.scale : 0), style: .continuous))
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
                // (Com a barra aberta, o logótipo e o nome dela ficavam em cima da etiqueta.)
                if let name, small, !tvGuide, !hud {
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
            // (Para o lado, a dar lugar às legendas ou ao brilho: ver RoomMenu.)
            .makesRoom(for: pops.room, roomFit)
            .ignoresSafeArea()
            .zIndex(box.z)
    }

    /// O ecrã sem as reações (o body é este mais os onChange/task): numa só expressão o Swift não a conseguia verificar
    /// a tempo ("unable to type-check this expression in reasonable time").
    private var layers: some View {
        ZStack(alignment: .topLeading) {
            RoomBlack(menu: pops.room)
            // O vídeo: em ecrã inteiro, pequeno no canto com o guia aberto, ou com o segundo canal ao lado.
            videoView(model.player.view, box: box(of: 0), name: model.current?.name, audible: tileCount == 1 || focusTile == 0, inStage: stageOpen)

            // Uma rádio (só som): o logótipo, o nome e o programa no lugar da imagem preta (com o principal em grande).
            if model.isRadio, !besideOpen, tvGuide || box(of: 0).size == nil, model.player.state != .failed, let channel = model.current {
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

            // Um canal que não abre: a imagem do programa, desfocada e escura, no lugar da dele. (O que se pode fazer di-lo a ilha.)
            if !tvGuide, !besideOpen, tileCount == 1 {
                BehindFailure { _, programme in
                    guard let url = programme?.info?.image.flatMap(URL.init(string:)) else { return nil }
                    return await PictureStore.load(url, for: CGSize(width: 320, height: 180))?.cgImage
                }
                .ignoresSafeArea()
            }

            // Os números do canal, num canto: o cartão, ou só a linha pequena (Ligação → Gráfico no vídeo).
            if !tvGuide, panel == .none || panel == .numbers, model.current != nil {
                NumbersLayer(numbers: pops.numbers, player: model.player, stays: model.prefs.netGraph).ignoresSafeArea().zIndex(0.86)
            }

            // O fundo do guia com a imagem em cima: fecha-se à volta do vídeo enquanto ele encolhe (e abre ao sair).
            if let c = StageColors.of(model.prefs) {
                StageBackdrop(colors: c, open: stageOpen).zIndex(0.9)
            }

            if tvGuide, let playing = model.current {
                GuideView(
                    playing: playing,
                    stage: StageColors.of(model.prefs),
                    startGroup: model.openGroup(model.groupId),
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
                // As horas andam sempre da esquerda para a direita, também em árabe (e o vídeo fica do lado direito): só o texto é que se lê ao contrário.
                .environment(\.layoutDirection, .leftToRight)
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
                let bar = seekBarShown && !hud
                VStack {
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
                    // O canto escurecido, a desvanecer até ao meio do ecrã (sem orla): o bastante para o texto branco se ler por cima de um
                    // rodapé branco (as notícias), até ao fim de um título comprido.
                    EllipticalGradient(stops: [.init(color: .black.opacity(0.88), location: 0), .init(color: .black.opacity(0.80), location: 0.35),
                                               .init(color: .black.opacity(0.60), location: 0.6), .init(color: .black.opacity(0.26), location: 0.8),
                                               .init(color: .clear, location: 1)],
                                       center: .bottomLeading, startRadiusFraction: 0, endRadiusFraction: 1.2)
                        .scaleEffect(x: 1, y: 0.55, anchor: .bottom)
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
                        .modifier(RoomAside(room: pops.room))
                }
                .overlayPreferenceValue(HudPlaces.self) { places in
                    GeometryReader { geo in popsLayer(channel, places.mapValues { geo[$0] }, geo.size) }
                }
                .ignoresSafeArea()
                // À frente dos canais também enquanto sai (ao abrir o guia, a imagem do dividido tapava-a).
                .zIndex(0.8)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }

            // As legendas e a imagem, no preto que o vídeo deixou.
            RoomMenuLayer(menu: pops.room, rtl: direction == .rightToLeft)
                .ignoresSafeArea()
                .zIndex(0.85)

            // Tema Sombra: sem painel, as listas e as Definições ficam à esquerda por cima de uma sombra.
            if shadowTheme, listOpen && newList == nil || isSettings && !beside {
                Theme.panelShadow
                    .ignoresSafeArea()
                    .allowsHitTesting(false)
                    .transition(.opacity)
                // Com o guia de um canal ao lado da lista, a sombra continua até ao fim dele.
                if panel == .channels, showGuide, newList == nil {
                    Theme.guideShadow
                        .ignoresSafeArea()
                        .allowsHitTesting(false)
                        .transition(.opacity)
                }
            }

            // (Aberta antes de haver canal, fica até acabar de se fechar: é ela que leva a imagem de volta ao sítio.)
            if let list = newList, newListReady || listOpen || besidePages || list.shown { newListView(list) }

            if listOpen && newList == nil {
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
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            if panel == .search, beside {
                BesidePlain { SearchPanel(bare: $0, onPick: pickSearch).onExitCommand(perform: closePanel) }.transition(.opacity)
            } else if panel == .search {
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

            // Os canais de reserva dele (no Modo TV Pro, as fontes): a ilha abre-se com a lista. Experimentar uma fecha a ligação à lista principal e abre a dela.
            if panel == .backup, let channel = model.current {
                SourcesNotice(channel: channel, onTry: { model.tryBackup($0) }, onAddPlaylist: { panel = .settings(.newPlaylistType) }, onClose: { if panel == .backup { closePanel() } })
            }

            if panel == .second {
                BesideSecond(onPick: { content, channel, group in
                    closePanel()
                    model.openExtra(content, channel, groupId: group)
                    // O canal novo fica com o foco (e o som).
                    focusTile = model.extras.count
                }, onClose: closePanel).transition(.opacity)
            }

            if panel == .recordings, beside {
                BesideRecordings(onPlay: playRecording, onClose: closePanel).transition(.opacity)
            } else if panel == .recordings {
                HStack {
                    RecordingsPanel(onPlay: playRecording)
                        .onExitCommand(perform: closePanel)
                    Spacer(minLength: 0)
                }
                .padding(.leading, 40)
                .padding(.vertical, 40)
                .ignoresSafeArea()
                .transition(.move(edge: .leading).combined(with: .opacity))
            }

            notices

            // Pede-se um PIN: a ilha tem as teclas de um telemóvel. (Também por cima do guia.)
            if isPin { pinNotice }
            // O PIN, os canais de reserva e gravar um programa que já deu (pede-se do guia, que fica por trás) ficam com as teclas do comando.
            if isPin || panel == .backup || model.airedAsk != nil { IslandRemote().zIndex(3) }

            // O ecrã de parado (definição idle_stop); a pergunta antes dele é da ilha.
            IdleOverlay()

            if panel == .teletext {
                TeletextTv(onClose: closePanel)
                    .transition(.opacity)
            }

            if case .settings(let page) = panel {
                // À esquerda, como as listas, em todos os temas; ao lado da imagem, sem painel. (São sempre as mesmas: mudar de tema nelas não as fecha.)
                HStack {
                    SettingsPanel(start: page, aside: beside, onClose: closePanel)
                        .id(page)
                    Spacer(minLength: 0)
                }
                .padding(.leading, beside ? 0 : 40)
                .padding(.vertical, beside ? 0 : 40)
                .ignoresSafeArea()
                .transition(beside ? AnyTransition.opacity : AnyTransition.move(edge: .leading).combined(with: .opacity))
            }
        }
        .animation(.easeOut(duration: 0.18), value: panel)
        .animation(.easeOut(duration: 0.18), value: showGuide)
        .animation(.easeOut(duration: 0.18), value: hud)
        .animation(.easeOut(duration: 0.24), value: hudRow)
        .animation(.easeOut(duration: 0.18), value: zapCard)
        .animation(.easeOut(duration: 0.25), value: tvGuide)
        .animation(.easeOut(duration: 0.2), value: sportsHub)
        .animation(.easeOut(duration: 0.25), value: split)
        .animation(.easeOut(duration: 0.25), value: bigTile)
        .animation(.easeOut(duration: 0.25), value: tileCount)
    }

    /// O que o leitor tem para dizer na ilha dos avisos (ver PlayerIsland): a ligação, as perguntas, os cartões e as pequenas.
    private var notices: some View {
        let player = model.player, away = tvGuide || sportsHub
        let connecting = (player.state == .opening || player.reconnects > 0) && !tsShifted
        return Group {
            ConnectionNotice(connecting: connecting, hidden: away, trouble: trouble, told: zapInIsland)
                .onChange(of: troubles, initial: true) { _, now in
                    trouble.set(backup: now[0], others: true, busy: now[1])
                    (trouble.onBackup, trouble.onOthers) = ({ openPanel(.backup) }, { openChannels() })
                }
            CrashNotice()
            ZapNotice(connecting: connecting, shown: zapInIsland && !away, token: model.zapCount, stay: Double(model.prefs.infoSeconds))
            SwitchNotice()
            AiredNotice()
            PlannedRecordingNotice()
            SleepNotice(seconds: sleepWarning)
            StillWatchingNotice()
            ReminderNotice(reminder: reminder, onAnswer: answerReminder)
            PauseWatch(channel: model.current?.key, playing: player.state == .playing, available: timeshift.available) { noPause = $0 }
            NetHintNotice(shown: netHint, actions: netHintActions, onClose: { netHint = false })
            UpdateReadyNotice(shown: showUpdate, hidesIn: updateHidesIn)
            SmallNotices(archive: model.catchup.map(catchupBadge), behind: tsShifted && player.state == .playing ? { tsPending ?? timeshift.behindMs } : nil,
                         paused: player.paused, hidden: away)
            #if DEBUG
            if UserDefaults.standard.bool(forKey: "UITestIsland") { IslandDemo() }
            #endif
        }
    }

    /// Num canal que não abre: se ele tem outras fontes, e se há outra coisa aberta (então a ilha diz só que não há resposta).
    private var troubles: [Bool] { [model.current.map { hudState($0).backup } ?? false, hud || panel != .none || tileCount > 1] }

    private func answerReminder(_ watch: Bool) {
        guard let reminder else { return }
        self.reminder = nil
        model.consumeReminder(reminder, watch: watch)
    }

    /// Não há nada aberto por cima do vídeo: um cartão da ilha pode ficar com o foco.
    private var nothingOpen: Bool {
        panel == .none && !hud && !tvGuide && !sportsHub && model.idlePhase != .stopped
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
        // Sem a barra não há de onde os popups saiam.
        .onChange(of: hud) { _, on in
            guard !on else { return }
            pops.more.shut()
            pops.bar.shut()
            pops.room.close()
        }
        // O menu de uma linha a fechar-se: a contagem para o painel dela se fechar recomeça.
        .onChange(of: menus.menu.open) { touch() }
        .modifier(RoomSubtitles(room: pops.room, player: model.player, sample: model.strings.r("subtitles")))
        // Um grupo que volta a pedir o PIN não fica aberto; e o que se abriu com ele fecha-se, quando se volta à app muito depois.
        .onChange(of: model.openGroup(browseGroup)) { _, open in browseGroup = open }
        .onChange(of: model.relocks) { if panel != .none, model.channelPin == nil { closePanel() } }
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
        .onChange(of: model.numbersAsked) { _, test in
            guard let test else { return }
            model.numbersAsked = nil
            panel = .numbers
            pops.numbers.show(test: test)
        }
        .onChange(of: pops.numbers.open) { _, open in if !open, panel == .numbers { closePanel() } }
        // Outro painel por cima, ou o guia: o cartão não fica à espera por trás.
        .onChange(of: panel == .numbers && !tvGuide) { _, on in if !on { pops.numbers.close() } }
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
        .onChange(of: nothingOpen, initial: true) { _, free in
            model.island.set(free: free)
            if free, model.island.hasKeys { focusLater(.surface) }
        }
        // Um cartão da ilha com botões: as teclas chegam-lhe pelo vídeo, que tem de estar com o foco.
        .onChange(of: model.island.hasKeys) { _, keys in if keys, nothingOpen { focusLater(.surface) } }
        // Outro canal, uma lista ou uma das barras: as pequenas da ilha voltam a ver-se um bocado.
        .onChange(of: "\(model.current?.key ?? "")|\(hud)|\(panel)|\(model.player.paused)|\(catchupBarToken)") { _, _ in model.island.stir() }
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
            try? await Task.sleep(for: .seconds(30))
            if !Task.isCancelled { netHint = false }
        }
        // Guia, Definições ou painéis por cima: o aviso sai (não fica escondido à espera).
        .onChange(of: panel) { _, now in if now != .none { netHint = false } }
        // Respondeu-se à pergunta de gravar um programa que já deu: o foco volta ao programa de onde se pediu.
        .onChange(of: model.airedAsk == nil) { _, answered in
            guard answered, model.airedHold == nil else { return }
            Task { @MainActor in
                // (Depois de a ilha o largar.)
                try? await Task.sleep(for: .milliseconds(60))
                menus.refocus()
            }
        }
        // Um cartão de gravação que aparece fecha o que estiver aberto por cima do vídeo (fica ele com o foco). Ao parar para gravar um programa que já
        // deu, quanto falta vê-se no lugar do guia, ou da lista, de onde se pediu.
        .onChange(of: [model.switchPrompt?.id.uuidString, model.airedHold]) { _, now in
            guard now.contains(where: { $0 != nil }) else { return }
            hud = false
            tvGuide = false
            if panel != .none { closePanel() }
        }
        .defaultFocus($focus, .surface)
        .onAppear {
            focus = .surface
            if model.current == nil { showGroups() } else if model.prefs.startup == Prefs.Startup.list { openChannels() }
        }
        // Lista sem nada que se possa abrir: fica a lista de grupos, onde os bloqueados pedem o PIN.
        .onChange(of: model.current == nil) { _, empty in
            if empty { showGroups() }
        }
        .onChange(of: model.zapCount) { _, count in
            tsPending = nil
            zapSeen = count
            guard panel == .none, !hud, model.prefs.infoSeconds > 0 else { return zapSaid = nil }
            zapToken += 1
            // No tema "ao lado da imagem", di-lo a ilha.
            zapSaid = newList == nil ? nil : model.current?.key
            if newList == nil { zapCard = true }
        }
        .onChange(of: listStyle, initial: true) { _, style in makeList(style) }
        // A lista prepara-se assim que o primeiro canal dá: na tecla só se mexe.
        .task(id: newList != nil) {
            newListReady = false
            guard newList != nil else { return }
            while !Task.isCancelled, model.player.state != .playing { try? await Task.sleep(for: .milliseconds(200)) }
            try? await Task.sleep(for: .milliseconds(1500))
            if !Task.isCancelled { newListReady = true }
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
                try? await Task.sleep(for: left <= 61 ? toNextSecond(Int64(left * 1000)) : .seconds(min(left - 60, 30)))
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
        .disabled(!nothingOpen)
        .onMoveCommand(perform: move)
        .onPlayPauseCommand(perform: playPause)
        .onExitCommand(perform: backAction)
        // O logo da abertura ainda no canto: sai da frente do que se abrir.
        .onChange(of: panel) { OpeningTouch.onTouch?() }
        .onChange(of: showGuide) { OpeningTouch.onTouch?() }
        .onChange(of: model.current?.id) { OpeningTouch.onTouch?() }
        .holds(held, model.strings.r("more"), open: hold)
    }

    /// Manter OK no vídeo: o menu do canal a dar. (Não há nada à vista de onde sair: sai do sítio da ilha.)
    private func hold() {
        guard nothingOpen, !model.island.hasKeys, let channel = model.current else { return }
        let model = self.model, group = model.groupId
        menus.open(icon: "ellipsis", page: { ChannelRows.page($0, channel, group, model) }, back: { refocus(.surface) })
    }

    /// OK no vídeo: com a barra do catch-up ou da pausa do direto à vista, pausa e continua; senão abre a barra com os botões.
    private func select() {
        // (Largar OK, depois de o manter, não é carregar nele.)
        if menus.menu.alive { return }
        if model.island.hasKeys { return model.island.press() }
        if model.island.tapped() { return }
        if sleepWarning != nil {
            model.setSleepTimer(nil)
            return
        }
        // (A ilha ainda não desceu com os botões.)
        if model.stuck {
            model.retryPlayback()
            return
        }
        if model.catchup != nil || tsShifted, seekBarShown { togglePause() } else { openHud() }
    }

    /// Play/Pausa: no catch-up e na pausa do direto pausa; senão abre a barra com os botões.
    private func playPause() {
        if model.island.hasKeys, model.island.modal { return }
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
    private var backAction: (() -> Void)? {
        if model.island.hasBack { return { model.island.back() } }
        // Um popup da barra ainda aberto: o Voltar fecha-o primeiro (mesmo que o foco lhe tenha fugido).
        if pops.open { return { pops.close() } }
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
        } else if let p = hit.programme, p.endMs <= nowMs() {
            closePanel()
            model.playCatchup(hit.channel, p)
            showCatchupBar()
        } else {
            model.play(hit.channel, from: model.groupFor(hit.channel))
            closePanel()
        }
    }

    private func move(_ direction: MoveCommandDirection) {
        if model.island.hasKeys, model.island.move(direction == .left ? -1 : direction == .right ? 1 : 0, direction == .up ? -1 : direction == .down ? 1 : 0) { return }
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

    /// O cartão de versão nova só aparece com nada aberto por cima do vídeo.
    private var showUpdate: Bool {
        model.updateNotice != nil && panel == .none && !hud && !tvGuide && reminder == nil && sleepWarning == nil &&
            model.catchup == nil && !(timeshift.available && (model.player.paused || !timeshift.atLive))
    }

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
        // Enquanto o canal abre, os dois já lá estão, apagados: a barra não salta quando ele chega.
        state.opening = model.prefs.timeshift && model.catchup == nil && model.extras.isEmpty && noPause != channel.key && model.player.state != .failed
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
        pops.shut()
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
                         behindMs: tsShifted ? timeshift.behindMs : 0, buttons: buttons, look: look, ready: { HudRules.ready($0, state) },
                         lately: hudRow ? model.watchedLately(before: hudBefore) : [], pops: pops, focus: $focus,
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

    /// Os popups que saem dos botões, por cima do ecrã todo.
    private func popsLayer(_ channel: Channel, _ places: [HudButton?: CGRect], _ screen: CGSize) -> some View {
        PlayerPopsLayer(pops: pops, channel: channel, rows: HudRules.more(hudState(channel)), look: hudLook(channel), beside: beside, places: places, screen: screen,
                        act: { runHud($0, channel) }, refocus: { if hud { refocus(.hud(pops.from)) } },
                        extra: { model.extras.isEmpty ? nil : focusTile > 0 ? focusTile - 1 : model.extras.count - 1 }) { slot in
            // O canal novo fica com o foco (e o som); mudar um deixa o foco nele.
            focusTile = (slot ?? (model.extras.count - 1)) + 1
            closeHud()
        }
            .onChange(of: pops.open) { _, open in
                touch()
                // Ao fechar, o foco volta ao botão de onde saiu.
                if !open, hud { refocus(.hud(pops.from)) }
            }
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
        case .audio: pops.ask(.audio)
        case .subtitles: pops.ask(.subtitles)
        case .more: pops.ask(.more)
        case .favorite: if model.prefs.favoriteListsOn { pops.ask(.lists) } else { model.toggleFavorite(channel) }
        case .pictureFit: model.setChannelAspect(SideActions.next(SideActions.aspects, after: model.channelAspect))
        // O canal com foco passa para a imagem grande (se já lá está, troca com o seguinte).
        case .swap:
            let o = order
            if o.count > 1 { bigTile = focusTile != o[0] ? focusTile : o[1] }
        case .layout: split.toggle()
        case .closeChannel: closeFocusedExtra()
        // O primeiro canal extra, mais um, ou mudar o canal com foco (com o foco no principal, o último aberto).
        // (No "Mais" estes são páginas dele: ver PlayerPops.)
        case .secondChannel where beside: openPanel(.second)
        case .secondChannel, .addChannel: pops.ask(.add)
        case .changeChannel: pops.ask(.change)
        case .search: openPanel(.search)
        case .recordings: openPanel(.recordings)
        case .backup: openPanel(.backup)
        case .sleep: openSleep()
        // Trocar o guia deste canal por outro (só com conta; sem conta explica porquê).
        case .guideChannel:
            if model.hasAccount { openSettings(.epgPick(channel.key, false, channel.name)) } else { model.showToast(model.strings.r("epg_needs_account")) }
        case .settings: openSettings(.root)
        case .savePicture: break
        }
    }

    /// Um painel aberto pela barra completa, no lugar dela.
    private func openPanel(_ target: Panel) {
        hud = false
        panel = target
    }

    /// O temporizador por um botão à parte: o mesmo menu do "Mais", a sair do sítio da ilha.
    private func openSleep() {
        hud = false
        menus.open(icon: "moon.fill", page: { [model] _ in PopPages.sleep(model) })
    }

    // MARK: O tema "ao lado da imagem"

    /// A lista escolhida; com vários canais ao mesmo tempo abre a clássica.
    private var listStyle: String { tileCount > 1 ? Prefs.ListStyle.classic : model.prefs.listStyle }
    /// Os canais ou os grupos abertos.
    private var listOpen: Bool { panel == .channels || panel == .groups }
    private var beside: Bool { listStyle == Prefs.ListStyle.beside }
    /// As páginas dele que não são a lista: a imagem do canal fica ao lado também para elas.
    private var besidePages: Bool { beside && (isSettings || [.recordings, .search, .second].contains(panel)) }
    /// A imagem do canal está encolhida ao lado.
    private var besideOpen: Bool { newList.map { listOpen || besidePages || $0.shown } ?? false }
    private var zapInIsland: Bool {
        guard newList != nil else { return false }
        // Acabou de mudar, e o ecrã ainda não deu por isso (ver o onChange de zapCount): já conta, senão a ilha começava por dizer outra coisa.
        if zapSeen != model.zapCount { return !hud && model.prefs.infoSeconds > 0 }
        return zapSaid != nil && zapSaid == model.current?.key
    }

    private func makeList(_ style: String) {
        newList?.stop()
        Self.shrink(model.player.view, to: nil)
        let island = model.island
        guard style != Prefs.ListStyle.classic else {
            newList = nil
            island.tileOf = nil
            return
        }
        let list = ListController(), video = model.player.view
        list.onPicture = { [weak video] rect in if let video { Self.shrink(video, to: rect) } }
        island.tileOf = { [weak list] channel in list?.tile(channel) }
        newList = list
    }

    /// Põe a imagem do canal em [rect], só por transformação: continua a dar sem falhas. nil: em todo o ecrã.
    private static func shrink(_ video: UIView, to rect: CGRect?) {
        guard let rect, let space = video.superview?.bounds, space.width > 0 else { return video.transform = .identity }
        let scale = rect.width / space.width
        video.transform = CGAffineTransform(translationX: rect.midX - space.midX, y: rect.midY - space.midY).scaledBy(x: scale, y: scale)
    }

    private func newListView(_ list: ListController) -> some View {
        let level: ListDriver.Level? = panel == .channels ? .channels : panel == .groups ? (playlistMenu ? .playlists : .groups) : nil
        let shortcuts = listShortcuts
        return NewChannelList(controller: list, level: level, aside: besidePages, group: model.openGroup(listOpen ? browseGroup : model.groupId), guide: panel == .channels && showGuide ? guideChannel : nil,
                              now: now, focus: $focus, shortcuts: shortcuts.all, own: shortcuts.own, run: { runList($0, list) }, back: listBack, touch: touch, onPlay: { channel in
            model.play(channel, from: browseGroup)
            closePanel()
        }, onCatchup: { channel, entry in
            closePanel()
            model.playCatchup(channel, entry)
            showCatchupBar()
        }, onGuideBack: closeChannelGuide)
    }

    /// Os atalhos à esquerda dos grupos: os botões da coluna da lista clássica (as listas, as gravações, os desportos e as Definições) e, a partir de [own], os
    /// escolhidos nelas.
    private var listShortcuts: (all: [ListShortcut], own: Int) {
        let s = model.strings
        var all: [ListShortcut] = []
        if model.playlists.count > 1, !model.proMode { all.append(ListShortcut(id: "swap", name: s.r("playlists"), icon: "arrow.left.arrow.right", about: s.r("beside_about_change"))) }
        all.append(ListShortcut(id: "recordings", name: s.r("recordings"), icon: "record.circle", about: s.r("beside_about_recordings")))
        if SportsEngine.enabled { all.append(ListShortcut(id: "sports", name: s.r("sports_hub"), icon: "sportscourt")) }
        all.append(ListShortcut(id: "gear", name: s.r("settings"), icon: "gearshape.fill", about: s.r("beside_about_settings")))
        let own = all.count, about = s.r("beside_about_own", "\(AppModel.sideButtonsMax)")
        return (all + model.sideButtons.map { ListShortcut(id: "side:" + $0, name: sideLabel($0), icon: SideActions.symbol($0), about: about) }, own)
    }

    private func listBack() {
        if playlistMenu {
            playlistMenu = false
        } else if panel == .groups {
            showChannels(of: browseGroup)
        } else {
            closePanel()
        }
    }

    private func runList(_ order: ListController.Order, _ list: ListController) {
        switch order {
        case .groups: showGroups()
        case .close: closePanel()
        case .back: listBack()
        case .guide(let channel):
            guideChannel = channel
            showGuide = true
        case .play(let channel):
            list.choose()
            model.play(channel, from: browseGroup)
            closePanel()
        case .pick(let row): pickRow(row)
        case .shortcut(let it): runShortcut(it.id)
        }
    }

    private func pickRow(_ row: ListRow) {
        if playlistMenu {
            playlistMenu = false
            if row.id == NewChannelList.add { return panel = .settings(.newPlaylistType) }
            guard let playlist = model.playlists.first(where: { $0.id == row.id }) else { return }
            model.switchPlaylist(playlist)
            showChannels(of: SpecialCategory.all)
        } else if model.isGroupLocked(row.id) {
            panel = .pin(row.id)
            touch()
        } else {
            showChannels(of: row.id)
        }
    }

    private func runShortcut(_ id: String) {
        switch id {
        case "swap": playlistMenu = true
        case "recordings": panel = .recordings
        case "sports":
            closePanel()
            sportsHub = true
        case "gear": panel = .settings(.root)
        default: runSideButton(String(id.dropFirst("side:".count)))
        }
    }

    private func playRecording(_ info: RecordingInfo) {
        closePanel()
        model.playRecording(info)
        showCatchupBar()
    }

    // MARK: Painéis

    /// Mexeu-se (uma tecla, o foco, o texto que se escreve): recomeça a contagem para os painéis e a barra fecharem sozinhos
    /// (Definições → Aspeto). Não passa por um @State: cada passo do foco redesenhava o ecrã inteiro uma segunda vez.
    private static let hudStays: Double = {
        #if DEBUG
        // ("-HudSeconds 60": as máquinas onde as imagens dos testes se tiram são lentas.)
        if let seconds = UserDefaults.standard.string(forKey: "HudSeconds").flatMap(Double.init) { return seconds }
        #endif
        return 8
    }()

    private func touch() {
        autoClose.restart {
            // A barra com os botões fecha ao fim de 8 s (com um popup dela aberto não); os painéis no tempo das definições.
            guard (hud && !pops.open) || (panel != .none && model.prefs.panelTimeout > 0), !menus.menu.open else { return }
            // O teletexto, os números e os canais de reserva leem-se devagar: não fecham sozinhos.
            if panel == .teletext || panel == .numbers || panel == .backup { return }
            if typing, case .settings = panel { return }
            try? await Task.sleep(for: .seconds(hud && panel == .none ? Self.hudStays : Double(model.prefs.panelTimeout)))
            guard !Task.isCancelled else { return }
            if hud { closeHud() } else { closePanel() }
        }
    }

    private func openChannels(guide: Bool = false) {
        browseGroup = model.openGroup(model.groupId)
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
    private var netHintActions: [IslandButton] {
        guard netHint else { return [] }
        let s = model.strings
        var list: [IslandButton] = []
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
            list.append(IslandButton(label: s.r("net_bigger_buffer")) {
                netHint = false
                model.setPref("buffer", .string(bigger))
            })
        }
        // O outro formato (TS ⇄ HLS), quando é mesmo outro endereço; o canal volta a abrir por ele.
        if let other = model.player.otherFormat, model.catchup == nil {
            list.append(IslandButton(label: s.r("net_try_format", other == StreamFormat.hls ? "HLS" : "TS")) {
                netHint = false
                model.setPref("stream_format", .string(other))
                if let channel = model.current { model.play(channel, force: true) }
            })
        }
        list.append(IslandButton(label: s.r("net_details")) {
            netHint = false
            openSettings(.connection)
        })
        list.append(IslandButton(label: s.r("net_dont_show")) {
            netHint = false
            model.setPref("net_warnings", .bool(false))
        })
        return list
    }

    /// Abre o menu das faixas ao centro (fecha o HUD e os painéis, como no Android).
    /// O áudio ou as legendas, sem passar pela barra (um botão lateral): ela abre-se, porque é dela que eles saem.
    private func openTracks(_ page: PlayerPops.Page) {
        if panel != .none { closePanel() }
        openHud()
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(320))
            if hud { pops.ask(page) }
        }
    }

    /// ← ou Voltar no guia do canal: volta à lista, no canal de onde se veio.
    private func closeChannelGuide() {
        let uid = guideChannel?.uid
        showGuide = false
        guideChannel = nil
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(60))
            if newList != nil { focus = .list } else if let uid { focus = .channel(uid) }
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

    /// O PIN de um grupo, para ver os canais dele, ou o de um canal.
    @ViewBuilder private var pinNotice: some View {
        if case .pin(let groupId) = panel {
            PinNotice(name: model.groups.first { $0.id == groupId }?.name ?? "", channel: nil, onClose: showGroups) { pin in
                guard model.unlockGroup(groupId, pin: pin) else { return false }
                showChannels(of: groupId)
                return true
            }
            .id(groupId)
        } else if let request = model.channelPin {
            PinNotice(name: request.channel.name, channel: request.channel, onClose: { model.channelPin = nil }) { model.unlockChannel($0) }.id(request.id)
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
                        Text(model.strings.nothing(in: browseGroup))
                            .font(Fonts.rowSubtitle)
                            .foregroundStyle(Theme.textDim)
                            .multilineTextAlignment(.leading)
                            .padding(30)
                    }
                    LongList(items: channels, centre: focused ?? lastRows.channel ?? start(),
                             height: ChannelRow.height(model.prefs) + (plates ? FillRowStyle.edge : RowButtonStyle.edge) * 2, spacing: 6,
                             onStop: { stopped(.channel($0.uid)) }) { channel in
                        ChannelListRow(channel: channel, now: now, guideVersion: guideVersion, playing: channel.uid == playing?.uid,
                                       plates: plates, outline: outline) {
                            menus.tap {
                                model.play(channel, from: browseGroup)
                                closePanel()
                            }
                        }
                        .equatable()
                        .focused($focus, equals: .channel(channel.uid))
                        .accessibilityIdentifier("channel:\(channel.key)")
                        .rowMenu(round: Corners.side.row, page: { [model, browseGroup] in ChannelRows.page($0, channel, browseGroup, model) }, back: { refocus(.channel(channel.uid)) }) { _ in
                            ChannelRow(channel: channel, now: now, guideVersion: guideVersion).padding(.horizontal, plates ? 24 : 18)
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
                                .background(RoundedRectangle(cornerRadius: Corners.side.card, style: .continuous).fill(Color(red: 0.05, green: 0.06, blue: 0.08).opacity(0.96)))
                                .overlay(RoundedRectangle(cornerRadius: Corners.side.card, style: .continuous).strokeBorder(Color.white.opacity(0.16), lineWidth: 1))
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
        case SideActions.nextTheme: return name + ": " + SideActions.themeName(model.prefs.theme, s)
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
            let mark: NoticeMark = action == SideActions.audioLevel ? .sound : .picture
            model.notify(.value(s.r(key), SideActions.valueName(action, next, s), mark))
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
            model.notify(.value(s.r("aspect"), SideActions.valueName(action, next, s), .aspect))
        case SideActions.audioLevel: cycle("audio_level", SideActions.audioLevels, model.prefs.audioLevel)
        case SideActions.deinterlace: cycle("deinterlace", SideActions.deinterlaces, model.prefs.deinterlace)
        case SideActions.nextTheme:
            let next = SideActions.next(SideActions.themes, after: model.prefs.theme)
            for (key, value) in Prefs.Themes.saves(next) { model.setPref(key, .string(value)) }
            model.notify(.value(s.r("panel_style"), SideActions.themeName(next, s), .theme))
        case SideActions.lockAgain: model.lockAgain()
        // Automático → cada qualidade do stream a dar → Automático; com uma só, diz que não há por onde escolher.
        case SideActions.hlsQuality:
            guard let q = model.player.hlsQuality, q.options.count > 1 else {
                model.showToast(s.r("side_one_quality"), .quality)
                return
            }
            let order = [-1] + q.options.map(\.index)
            let next = order[((order.firstIndex(of: q.selected) ?? 0) + 1) % order.count]
            model.player.selectHlsQuality(next)
            let name = next < 0 ? s.r("auto") : (q.options.first { $0.index == next }?.label ?? "")
            model.notify(.value(s.r("hls_quality"), name, .quality))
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
        case "sleep":
            closePanel()
            openSleep()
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
                    menus.tap {
                        playlistMenu = false
                        if playlist.id != model.content?.playlist.id {
                            model.switchPlaylist(playlist)
                            showChannels(of: SpecialCategory.all)
                        } else {
                            focusLater(.swap)
                        }
                    }
                } label: { playlistRow(playlist) }
                .buttonStyle(FillRowStyle())
                .focused($focus, equals: .playlist(playlist.id))
                .rowMenu(round: Corners.side.row, page: playlistPage(playlist), back: { afterPlaylist(playlist) }) { _ in playlistRow(playlist).padding(.horizontal, 24) }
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
                    menus.tap {
                        playlistMenu = false
                        model.switchPlaylist(playlist)
                        showChannels(of: SpecialCategory.all)
                    }
                } label: { playlistRow(playlist) }
                .buttonStyle(FillRowStyle(selected: playlist.id == model.content?.playlist.id))
                .focused($focus, equals: .playlist(playlist.id))
                .rowMenu(round: Corners.side.row, page: playlistPage(playlist), back: { afterPlaylist(playlist) }) { _ in playlistRow(playlist).padding(.horizontal, 24) }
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
        .glass(radius: Corners.side.card, notice: true)
        .focusSection()
    }

    private func playlistRow(_ playlist: Playlist) -> some View {
        RowContent(title: playlist.name, subtitle: playlist.type.label) {
            if playlist.id == model.content?.playlist.id { Text("✓").font(Fonts.rowTitle).foregroundStyle(Theme.sky) }
        }
    }

    /// Manter OK numa lista: voltar a buscar os canais e, na lista aberta, o guia.
    private func playlistPage(_ playlist: Playlist) -> (String?) -> PopPage {
        { [model] _ in
            ChannelRows.playlist(playlist, model) {
                playlistMenu = false
                if playlist.id == model.content?.playlist.id { focusLater(.swap) } else { showChannels(of: SpecialCategory.all) }
            }
        }
    }

    /// O menu dela fechou-se: o foco volta à linha, se ela ainda lá está.
    private func afterPlaylist(_ playlist: Playlist) { if playlistMenu { refocus(.playlist(playlist.id)) } }

    private func focusLater(_ target: Focus) {
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(60))
            focus = target
        }
    }

    /// O foco volta a [target], de onde saiu um menu que se fecha. O que esteve desligado enquanto ele durou volta a ligar-se agora, e o sistema escolhe às
    /// vezes outro botão por si, ou nenhum: insiste-se até ele lá ficar.
    private func refocus(_ target: Focus) {
        focus = target
        refocusing?.cancel()
        refocusing = Task { @MainActor in
            var kept = 0
            for _ in 0..<12 {
                try? await Task.sleep(for: .milliseconds(50))
                guard !Task.isCancelled, !pops.open, !menus.menu.open else { return }
                if focus == target { kept += 1 } else { (kept, focus) = (0, target) }
                if kept == 2 { return }
            }
        }
    }

    /// A lista andou sozinha, com um deslizar depressa no comando, e o foco perdeu-se pelo caminho, ou ficou numa linha que já não se vê: passa para [target], que
    /// está à vista.
    private func stopped(_ target: Focus) {
        switch (focus, target) {
        case (nil, _), (.group, .group), (.channel, .channel): break
        default: return
        }
        guard !pops.open, !menus.menu.open, !playlistMenu, !showGuide else { return }
        refocus(target)
    }

    private var groupList: some View {
        let groups = model.groups
        let focused = { () -> Int? in
            guard case .group(let id)? = focus else { return nil }
            return groups.firstIndex { $0.id == id }
        }()
        return ScrollViewReader { proxy in
            ScrollView(.vertical, showsIndicators: false) {
                LongList(items: groups, centre: focused ?? lastRows.group ?? groups.firstIndex { $0.id == browseGroup } ?? 0, height: Fonts.rowTitleHeight + FillRowStyle.edge * 2, spacing: 6,
                         onStop: { stopped(.group($0.id)) }) { group in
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
        browseGroup = model.openGroup(group)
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

/// Quanto tempo leva a pausa do direto a chegar: num canal que já dá há mais do que isto sem ela, não vai haver ([giveUp] diz qual).
private struct PauseWatch: View {
    let channel: String?
    let playing: Bool
    let available: Bool
    let giveUp: (String?) -> Void

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .task(id: "\(channel ?? "")|\(playing)|\(available)") {
                if available { return giveUp(nil) }
                guard playing, let channel else { return }
                try? await Task.sleep(for: .seconds(2.5))
                if !Task.isCancelled { giveUp(channel) }
            }
    }
}

/// Botão da barra do HUD (como o GlassChipButton do Android): sem foco só ícone e texto, sem fundo (a barra clara por
/// trás é que os junta); com foco, branco com o texto escuro. Cantos de controlo, paralelos aos da barra.
struct HudChipStyle: ButtonStyle {
    var leading: CGFloat = 28
    var trailing: CGFloat = 34
    /// Já se pode carregar nele; senão, só guarda o lugar e está apagado.
    var ready = true

    func makeBody(configuration: Configuration) -> some View {
        Chip(configuration: configuration, leading: leading, trailing: trailing, ready: ready)
    }

    private struct Chip: View {
        let configuration: Configuration
        let leading: CGFloat
        let trailing: CGFloat
        let ready: Bool
        @Environment(\.isFocused) private var focused

        var body: some View {
            configuration.label
                .font(.goat(size: 25, weight: .semibold))
                .foregroundStyle((focused ? Color.black : Color.white.opacity(0.85)).opacity(ready ? 1 : 0.38))
                .animation(.easeOut(duration: 0.2), value: ready)
                .padding(.leading, leading)
                .padding(.trailing, trailing)
                .padding(.vertical, 16)
                .background(RoundedRectangle(cornerRadius: Corners.player.control, style: .continuous)
                    .fill(focused ? Color.white : (configuration.isPressed ? Color.white.opacity(0.8) : .clear)))
                .scaleEffect(focused ? 1.05 : 1)
                .animation(.easeOut(duration: 0.12), value: focused)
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
