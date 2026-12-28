import GoatCore
import SwiftUI

/// As margens do guia (o vídeo continua em ecrã inteiro por trás).
enum GuideLayout {
    static let marginTop: CGFloat = 40
    static let marginSide: CGFloat = 56
}

private let channelColumn: CGFloat = 420
private let classicRowHeight: CGFloat = 84
/// A informação do programa escolhido, entre os grupos e a grelha.
private let heroHeight: CGFloat = 250
private let plateSpring = Animation.spring(response: 0.28, dampingFraction: 1)
/// Linhas desenhadas fora da vista, em cima e em baixo da grelha.
private let scrollMargin = 4
private let rulerHeight: CGFloat = 52
/// As cores do guia com a imagem numa janela em cima (Definições → Aspeto): os fundos lisos e os blocos translúcidos (a linha da hora atual vê-se por trás deles), como no Android.
struct StageColors {
    let top, sheet, edge, cell, past, selected: Color

    static let black = StageColors(top: .black, sheet: Theme.hex(0x0B0B0B), edge: Theme.hex(0x1C1C1C),
                                   cell: .white.opacity(0.075), past: .white.opacity(0.033), selected: Theme.hex(0x2B2B2B))
    static let grey = StageColors(top: Theme.hex(0x262626), sheet: Theme.hex(0x303030), edge: Theme.hex(0x3D3D3D),
                                  cell: .white.opacity(0.087), past: .white.opacity(0.04), selected: Theme.hex(0x525252))

    /// nil = o guia clássico.
    static func of(_ prefs: Prefs) -> StageColors? {
        guard prefs.guideStyle == Prefs.GuideStyle.stage else { return nil }
        return prefs.guideColor == Prefs.GuideColor.grey ? grey : black
    }
}

/// Onde fica o vídeo com este guia aberto, e onde começa o painel da grelha.
enum StageLayout {
    static let video = CGRect(x: 1140, y: 40, width: 720, height: 405)
    static let scale: CGFloat = 720 / 1920
    static let sheetTop: CGFloat = 470
}

/// O vídeo entre o ecrã inteiro e a janela do guia, só por transformação (a vista do player não muda de tamanho, e o
/// vídeo continua a dar sem falhas durante a animação).
struct StageFit: ViewModifier {
    let on: Bool
    func body(content: Content) -> some View {
        content
            .scaleEffect(on ? StageLayout.scale : 1, anchor: .topLeading)
            .offset(x: on ? StageLayout.video.minX : 0, y: on ? StageLayout.video.minY : 0)
    }
}

/// Uma faixa do ecrã menos o vídeo, que está entre o ecrã inteiro (0) e a janela do guia (1).
private struct StageHole: Shape {
    var progress: CGFloat
    let band: CGRect
    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let s = 1 + (StageLayout.scale - 1) * progress
        let hole = CGRect(x: StageLayout.video.minX * progress, y: StageLayout.video.minY * progress, width: 1920 * s, height: 1080 * s)
        let r = Corners.side.pip * progress
        return Path(band).subtracting(Path(roundedRect: hole, cornerSize: CGSize(width: r, height: r), style: .continuous))
    }
}

/// O fundo do guia com a imagem em cima, com o buraco por onde se vê o vídeo.
struct StageBackdrop: View {
    let colors: StageColors
    let open: Bool

    var body: some View {
        let p: CGFloat = open ? 1 : 0
        let top = StageLayout.sheetTop
        ZStack(alignment: .topLeading) {
            StageHole(progress: p, band: CGRect(x: 0, y: 0, width: 1920, height: top)).fill(colors.top)
            StageHole(progress: p, band: CGRect(x: 0, y: top, width: 1920, height: 1080 - top)).fill(colors.sheet)
            StageHole(progress: p, band: CGRect(x: 0, y: top, width: 1920, height: 2)).fill(colors.edge)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }
}

private let halfHour: Int64 = 30 * 60_000
/// Largura visível da grelha: 2 horas.
private let windowMs: Int64 = 4 * halfHour

/// Um bloco da grelha: um programa, ou um intervalo sem informação.
struct GuideSlot: Equatable {
    var entry: EpgEntry?
    var start: Int64
    var end: Int64
}

/// Guia de TV em grelha por cima do vídeo (como no Android): os grupos em cima, o programa escolhido como no HUD, e
/// canais nas linhas, horas nas colunas, com o vídeo em ecrã inteiro por trás (escurecido atrás da grelha). O foco é
/// gerido à mão (linha + hora): ← → seguem os programas, ↑ ↓ mantêm a hora. ↑ na primeira linha passa para o grupo
/// (← → muda de grupo). OK: em direto vê o canal; já passou e há arquivo vê em catch-up; ainda vai dar marca um
/// lembrete. Play/pausa volta à hora atual. Manter ← ou → salta um dia, para a mesma hora ([DayJump]).
struct GuideView: View {
    @Environment(AppModel.self) private var model

    let playing: Channel
    /// Com a imagem numa janela em cima: as cores; nil = o guia clássico.
    let stage: StageColors?
    let onPlay: (Channel, String) -> Void
    let onCatchup: (Channel, EpgEntry) -> Void
    let onClose: () -> Void

    @State private var group: String
    @State private var row = -1
    /// O menu que sai do bloco de um programa (mantendo OK), e onde ele está.
    @Environment(RowMenu.self) private var menus
    @State private var spot = RowSpot()
    @State private var windowStart: Int64
    @State private var focusTime: Int64
    @State private var onHeader = false
    // No topo, o botão de atualizar o guia (ao lado da hora): ↑ dos grupos, ou → no último grupo (como no Android).
    @State private var onRefresh = false
    @State private var now = nowMs()
    @State private var days = DayJump()
    /// A saltar de dia: enquanto a tecla não se larga, as repetições dela não andam de programa em programa.
    @State private var jumping = false
    @FocusState private var focused: Bool
    private let opened: Int64

    init(playing: Channel, stage: StageColors? = nil, startGroup: String, onPlay: @escaping (Channel, String) -> Void,
         onCatchup: @escaping (Channel, EpgEntry) -> Void, onClose: @escaping () -> Void) {
        self.playing = playing
        self.stage = stage
        self.onPlay = onPlay
        self.onCatchup = onCatchup
        self.onClose = onClose
        let t = nowMs()
        opened = t
        _group = State(initialValue: startGroup)
        _windowStart = State(initialValue: GuideView.floorHalfHour(t) - (stage != nil ? halfHour : 0))
        _focusTime = State(initialValue: t)
    }

    private var rowHeight: CGFloat { stage != nil ? 76 : classicRowHeight }
    private var groups: [ChannelGroup] { model.guideGroups }

    private func settle() {
        if !groups.contains(where: { $0.id == group }) { group = groups.first?.id ?? SpecialCategory.all }
    }

    private var channels: [Channel] { model.channels(in: group) }
    // Até onde o guia guarda programas (Definições → Guia).
    private var minTime: Int64 { GuideView.floorHalfHour(opened - GuideWindow(model.prefs).beforeMs) }
    private var maxTime: Int64 { opened + GuideWindow(model.prefs).afterMs }

    var body: some View {
        let list = channels
        let current = row >= 0 && row < list.count ? list[row] : nil
        let _ = model.guideVersion
        let selected = current.map { slotAt(model.programmes(for: $0), focusTime) }

        Button { menus.tap(select) } label: {
            if stage != nil {
                stageBody(list, current, selected)
            } else {
                classicBody(list, current, selected)
            }
        }
        .buttonStyle(InvisibleButtonStyle())
        .accessibilityIdentifier("tvguide")
        .accessibilityValue(GuideView.dayLabel(model.strings, windowStart))
        .focused($focused)
        // Manter OK num programa que ainda não acabou: gravar, gravar a série ou desmarcar (a tecla Menu do Android;
        // o Siri Remote não a tem). O menu sai do bloco dele.
        .holds(spot, model.strings.r("record")) { if !onHeader, let current, let entry = selected?.entry { hold(current, entry) } }
        .onMoveCommand(perform: move)
        .background {
            HeldArrows(first: DayJump.firstSeconds, every: DayJump.everySeconds, down: { days.press(focusTime, at: nowMs()) }, held: jump, up: { jumping = false })
        }
        .onExitCommand(perform: onClose)
        .onPlayPauseCommand { showTime(nowMs()) }
        .ignoresSafeArea()
        .onAppear {
            if row < 0 { row = max(0, list.firstIndex { $0.key == playing.key } ?? 0) }
            settle()
            focused = true
        }
        // Um grupo que voltou a pedir o PIN (ou que se escondeu) não fica aberto.
        .onChange(of: groups.map(\.id)) { settle() }
        .onChange(of: row) { _, _ in requestShortEpg() }
        .task {
            requestShortEpg()
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(30))
                now = nowMs()
            }
        }
    }

    /// Põe a grelha na hora [t], com um bocado do que vem antes quando a imagem está em cima.
    private func showTime(_ t: Int64) {
        windowStart = GuideView.floorHalfHour(t) - (stage != nil ? halfHour : 0)
        focusTime = t
    }

    private func jump(_ forward: Bool) {
        guard focused, !onHeader, row >= 0 else { return }
        jumping = true
        if let t = days.held(forward: forward, at: nowMs(), min: minTime, max: maxTime) { showTime(t) }
    }

    private func hold(_ channel: Channel, _ entry: EpgEntry) {
        guard model.canRecord(channel, entry) else { return }
        let model = self.model, box = spot.box(), wide = max(box.width, PopSizes.remote.narrow)
        menus.open(from: box, round: Corners.side.cell, page: { _ in ChannelRows.programme(channel, entry, model) }, back: { focused = true }) { color in
            // (Num bloco estreito o nome estende-se com a forma.)
            Text(entry.title).font(.goat(size: 27, weight: .semibold)).lineLimit(1).foregroundStyle(color).padding(.leading, 20).frame(width: wide - 24, alignment: .leading)
        }
    }

    // MARK: O guia clássico e o com a imagem em cima

    private func classicBody(_ list: [Channel], _ current: Channel?, _ selected: GuideSlot?) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            tabsRow
            Group {
                if let current, let selected {
                    hero(current, selected)
                } else {
                    Text(model.strings.t("No channels in this group", "Não há canais neste grupo"))
                        .font(Fonts.rowTitle).foregroundStyle(Theme.textDim)
                }
            }
            .padding(.leading, 40)
            .padding(.bottom, 20)
            .frame(maxWidth: .infinity, minHeight: heroHeight, maxHeight: heroHeight, alignment: .bottomLeading)
            grid(list, selected)
        }
        .padding(.horizontal, GuideLayout.marginSide)
        .padding(.vertical, GuideLayout.marginTop)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(alignment: .topLeading) {
            // O lado do logótipo e do programa, escurecido como o canto do zapping (o vídeo aí é claro).
            EllipticalGradient(stops: [.init(color: .black.opacity(0.6), location: 0), .init(color: .black.opacity(0.35), location: 0.45),
                                       .init(color: .black.opacity(0.1), location: 0.75), .init(color: .clear, location: 1)],
                               center: .center, startRadiusFraction: 0, endRadiusFraction: 0.5)
                .frame(width: 2100, height: 720)
                .offset(x: -1050, y: GuideLayout.marginTop + 60 + heroHeight / 2 - 360)
        }
        .background(
            // O vídeo vê-se em cima (por trás dos grupos e do programa) e quase nada por trás da grelha.
            LinearGradient(stops: [.init(color: .black.opacity(0.55), location: 0), .init(color: .black.opacity(0.15), location: 0.12),
                                   .init(color: .black.opacity(0.3), location: 0.24), .init(color: .black.opacity(0.8), location: 0.38),
                                   .init(color: .black.opacity(0.9), location: 0.52), .init(color: .black.opacity(0.95), location: 1)],
                           startPoint: .top, endPoint: .bottom)
        )
    }

    private func stageBody(_ list: [Channel], _ current: Channel?, _ selected: GuideSlot?) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Group {
                if let current, let selected {
                    stageHero(current, selected)
                } else {
                    Text(model.strings.t("No channels in this group", "Não há canais neste grupo"))
                        .font(Fonts.rowTitle).foregroundStyle(Theme.textDim)
                }
            }
            .padding(.leading, 72)
            .padding(.trailing, 56)
            .padding(.top, 44)
            .padding(.bottom, 28)
            .frame(width: StageLayout.video.minX, height: StageLayout.sheetTop, alignment: .topLeading)
            tabsRow
                .padding(.leading, 56)
                .padding(.trailing, 72)
                .padding(.top, 20)
            grid(list, selected)
                .padding(.horizontal, 56)
                .padding(.bottom, 16)
        }
        .frame(width: 1920, height: 1080, alignment: .topLeading)
    }

    private var tabsRow: some View {
        HStack {
            groupTabs
            Spacer(minLength: 24)
            refreshPill
            Spacer().frame(width: 20)
            Text(hhmm(Date(timeIntervalSince1970: Double(now) / 1000)))
                .font(.goat(size: 30, weight: .bold).monospacedDigit())
                .hudShadow()
        }
    }

    private func grid(_ list: [Channel], _ selected: GuideSlot?) -> some View {
        GeometryReader { geo in
            let timelineWidth = geo.size.width - channelColumn
            let perPage = max(1, Int((geo.size.height - rulerHeight) / rowHeight))
            // Como nas barras laterais: a linha escolhida fica parada (na 3.ª posição) e a lista desliza por baixo.
            let top = max(0, min(row - 2, list.count - perPage))
            // Linhas a mais em cima e em baixo, para as que entram já estarem lá enquanto a lista desliza.
            let first = max(0, top - scrollMargin)
            let rendered = list.isEmpty ? [] : Array(list[first..<min(list.count, top + perPage + scrollMargin)])
            let inWindow = now >= windowStart && now < windowStart + windowMs
            let nowX = channelColumn + CGFloat(now - windowStart) / CGFloat(windowMs) * timelineWidth
            ZStack(alignment: .topLeading) {
                VStack(alignment: .leading, spacing: 0) {
                    ruler(timelineWidth)
                    ZStack(alignment: .topLeading) {
                        ForEach(Array(rendered.enumerated()), id: \.element.uid) { offset, ch in
                            GuideRow(
                                channel: ch,
                                stage: stage,
                                rowHeight: rowHeight,
                                entries: model.programmes(for: ch),
                                selected: (first + offset == row && !onHeader) ? selected : nil,
                                isPlaying: ch.key == playing.key,
                                windowStart: windowStart,
                                timelineWidth: timelineWidth,
                                now: now
                            )
                            .offset(y: CGFloat(first + offset) * rowHeight)
                        }
                    }
                    .offset(y: -CGFloat(top) * rowHeight)
                    .animation(plateSpring, value: top)
                    .frame(width: geo.size.width, height: stage != nil ? CGFloat(perPage) * rowHeight : max(0, geo.size.height - rulerHeight), alignment: .topLeading)
                    .clipped()
                }
                // A linha da hora atual (a etiqueta com a hora fica na régua).
                if stage == nil, inWindow {
                    Rectangle()
                        .fill(Theme.hex(0xF2777E).opacity(0.9))
                        .frame(width: 3, height: geo.size.height - rulerHeight)
                        .offset(x: nowX - 1, y: rulerHeight)
                    Text(hhmm(Date(timeIntervalSince1970: Double(now) / 1000)))
                        .font(.goat(size: 20, weight: .bold).monospacedDigit())
                        .foregroundStyle(Theme.hex(0x0B0B0B))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 3)
                        .background(RoundedRectangle(cornerRadius: Corners.side.small, style: .continuous).fill(Theme.hex(0xF2777E)))
                        .fixedSize()
                        .frame(width: 160)
                        .offset(x: nowX - 80, y: 8)
                }
                // A placa branca do programa escolhido desliza de bloco em bloco (em "diferença": o texto por
                // baixo fica escuro).
                if let selected, !onHeader, row >= top, row < top + perPage {
                    let perMs = timelineWidth / CGFloat(windowMs)
                    let start = max(selected.start, windowStart)
                    let end = min(selected.end, windowStart + windowMs)
                    let rect = CGRect(x: channelColumn + CGFloat(start - windowStart) * perMs,
                                      y: rulerHeight + CGFloat(row - top) * rowHeight + 4,
                                      width: max(0, CGFloat(end - start) * perMs - 6), height: rowHeight - 8)
                    RoundedRectangle(cornerRadius: Corners.side.cell, style: .continuous)
                        .fill(Color.white)
                        .frame(width: rect.width, height: rect.height)
                        .rowSpot(spot, round: Corners.side.cell)
                        // (Com o menu do programa aberto quem está ali é ele: os cantos dela saíam de trás dos dele.)
                        .modifier(WhiteUnderMenu(rows: menus))
                        .offset(x: rect.minX, y: rect.minY)
                        .blendMode(.difference)
                        .animation(plateSpring, value: rect)
                }
            }
            .compositingGroup()
            // Com a imagem em cima: a linha da hora atual por trás dos blocos, que a deixam ver (a placa branca tapa-a).
            .background(alignment: .topLeading) {
                if stage != nil, inWindow {
                    ZStack(alignment: .topLeading) {
                        Rectangle().fill(Theme.hex(0xF2777E)).frame(width: 3, height: max(0, CGFloat(min(perPage, list.count)) * rowHeight + 4)).offset(x: nowX - 1, y: rulerHeight - 8)
                        Circle().fill(Theme.hex(0xF2777E)).frame(width: 12, height: 12).offset(x: nowX - 6, y: rulerHeight - 14)
                    }
                }
            }
        }
    }

    /// O programa escolhido, à esquerda da janela do vídeo.
    private func stageHero(_ ch: Channel, _ slot: GuideSlot) -> some View {
        let s = model.strings
        let e = slot.entry
        let live = e == nil || e!.isOn(at: now)
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 24) {
                if model.prefs.showLogos {
                    ChannelLogo(url: model.logo(for: ch), name: ch.name, size: CGSize(width: 104, height: 64), shadow: true)
                }
                ChannelLine(channel: ch, size: 26)
            }
            Text(e?.title ?? s.noGuideInfo).font(.goat(size: 60, weight: .bold)).lineLimit(1).padding(.top, 14)
            if let e {
                let length = live ? s.r("minutes_left", "\(max(0, (e.endMs - now + 59_999) / 60_000))")
                    : s.t("%@ min", "%@ min", "\((e.endMs - e.startMs) / 60_000)")
                let day = live ? "" : GuideView.dayLabel(s, e.startMs) + " "
                let line = (e.info?.line).map { "  ·  " + $0 } ?? ""
                Text(day + "\(hhmm(e.start)) — \(hhmm(e.end))  ·  " + length + line)
                    .font(.goat(size: 26, weight: .medium).monospacedDigit())
                    .foregroundStyle(Theme.textDim)
                    .lineLimit(1)
                    .padding(.top, 6)
            }
            if let summary = e?.info?.summary {
                Text(summary).font(.goat(size: 25)).lineLimit(3).padding(.top, 12)
            }
            Spacer(minLength: 0)
            ViewThatFits(in: .horizontal) {
                hints(ch, e, live: live, backToNow: true, changeDay: true)
                hints(ch, e, live: live, backToNow: true, changeDay: false)
                hints(ch, e, live: live, backToNow: false, changeDay: false)
            }
        }
    }

    // MARK: Teclas

    private func move(_ direction: MoveCommandDirection) {
        let list = channels
        switch direction {
        case .up:
            if onHeader {
                onRefresh = true
            } else if row <= 0 {
                onHeader = true
            } else {
                row -= 1
            }
        case .down:
            if onRefresh {
                onRefresh = false
            } else if onHeader {
                onHeader = false
            } else {
                row = min(row + 1, max(0, list.count - 1))
            }
        case .left, .right:
            let forward = direction == .right
            if jumping { return }
            if onRefresh {
                if !forward { onRefresh = false }
            } else if onHeader {
                guard !groups.isEmpty else { return }
                let i = groups.firstIndex { $0.id == group } ?? 0
                if forward && i == groups.count - 1 {
                    onRefresh = true
                    return
                }
                group = groups[((i + (forward ? 1 : -1)) % groups.count + groups.count) % groups.count].id
                row = 0
            } else if row >= 0, row < list.count {
                let entries = model.programmes(for: list[row])
                let slot = slotAt(entries, focusTime)
                if forward {
                    if slot.end < maxTime { moveTo(slotAt(entries, slot.end)) }
                } else if slot.start < windowStart, windowStart > minTime {
                    // Um programa que começa antes da grelha: primeiro mostra-se o início dele.
                    windowStart -= halfHour
                    focusTime = max(slot.start, windowStart)
                } else if slot.start - 1 >= minTime {
                    moveTo(slotAt(entries, slot.start - 1))
                }
            }
        @unknown default:
            break
        }
    }

    private func select() {
        if onRefresh {
            model.refreshEpg()
            return
        }
        let list = channels
        guard !onHeader, row >= 0, row < list.count else { return }
        let ch = list[row]
        let slot = slotAt(model.programmes(for: ch), focusTime)
        let t = nowMs()
        if let e = slot.entry, !e.isOn(at: t) {
            if e.startMs > t {
                model.toggleReminder(ch, e)
            } else if model.canCatchup(ch, e) {
                onCatchup(ch, e)
            } else {
                model.showToast(model.strings.t("This programme isn't available on catch-up", "Este programa não está disponível em catch-up"))
            }
        } else {
            onPlay(ch, group)
        }
    }

    private func moveTo(_ slot: GuideSlot) {
        focusTime = max(slot.start, minTime)
        while focusTime < windowStart { windowStart -= halfHour }
        while focusTime >= windowStart + windowMs { windowStart += halfHour }
        // Ficar com o início do bloco visível, mas sem saltar a grelha para trás de mais.
        focusTime = max(focusTime, windowStart)
    }

    /// O bloco na hora [t] da linha: o programa, ou o intervalo vazio até à meia hora seguinte.
    private func slotAt(_ entries: [EpgEntry], _ t: Int64) -> GuideSlot {
        if let e = entries.first(where: { $0.startMs <= t && $0.endMs > t }) { return GuideSlot(entry: e, start: e.startMs, end: e.endMs) }
        let half = GuideView.floorHalfHour(t)
        let prevEnd = entries.last(where: { $0.endMs <= t })?.endMs ?? Int64.min
        let nextStart = entries.first(where: { $0.startMs > t })?.startMs ?? Int64.max
        return GuideSlot(entry: nil, start: max(prevEnd, half), end: min(nextStart, half + halfHour))
    }

    /// Canais sem guia completo: pede o EPG curto do canal escolhido (Xtream).
    private func requestShortEpg() {
        let list = channels
        guard row >= 0, row < list.count else { return }
        model.requestShortEpg(list[row])
    }

    // MARK: Partes

    /// Os grupos em separadores; com foco (↑ na primeira linha) o atual fica branco e ← → mudam. Como no Android, o anterior
    /// continua à vista, à esquerda do atual. Só se montam os que cabem na linha: há listas com centenas de grupos, e a cada
    /// tecla refaziam-se todos.
    private var groupTabs: some View {
        let groups = self.groups
        let first = max(0, (groups.firstIndex { $0.id == group } ?? 0) - 1)
        return HStack(spacing: 8) {
            ForEach(groups[first..<min(groups.count, first + 16)]) { g in
                let on = g.id == group
                let lit = on && onHeader && !onRefresh
                Text(g.name)
                    .font(.goat(size: 26, weight: .semibold))
                    .lineLimit(1)
                    .fixedSize()
                    .foregroundStyle(lit ? Color.black : (on ? Theme.text : Theme.textDim))
                    .padding(.horizontal, 26)
                    .padding(.vertical, 10)
                    .background(Capsule().fill(lit ? Color.white : Color.white.opacity(on ? 0.14 : 0)))
                    .transition(.move(edge: .leading).combined(with: .opacity))
            }
        }
        .animation(.easeOut(duration: 0.2), value: first)
        .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)
        // Com muitos grupos (o Modo TV Pro), o último não fica cortado a direito junto ao relógio: desvanece.
        .mask(HStack(spacing: 0) {
            Color.black
            LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 60)
        })
    }

    /// Atualizar o guia, ao lado da hora: só o ícone; com o foco, também o nome (placa branca, como os grupos).
    private var refreshPill: some View {
        let label = model.strings.r("refresh_epg")
        return HStack(spacing: 12) {
            Image(systemName: "arrow.clockwise")
                .font(.system(size: 26, weight: .semibold))
            if onRefresh {
                Text(label).font(.goat(size: 26, weight: .semibold)).lineLimit(1)
            }
        }
        .foregroundStyle(onRefresh ? Color.black : Theme.textDim)
        .padding(.horizontal, onRefresh ? 26 : 14)
        .padding(.vertical, 10)
        .background(Capsule().fill(onRefresh ? Color.white : Color.white.opacity(0.10)))
        .accessibilityLabel(label)
    }

    /// O programa escolhido, como no HUD: logótipo, canal, título, horas (e o que falta, se está a dar) e o que o OK faz.
    private func hero(_ ch: Channel, _ slot: GuideSlot) -> some View {
        let s = model.strings
        let e = slot.entry
        let live = e == nil || e!.isOn(at: now)
        return HStack(alignment: .bottom, spacing: 32) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: ch), name: ch.name, size: CGSize(width: 208, height: 116), shadow: true)
            }
            VStack(alignment: .leading, spacing: 6) {
                ChannelLine(channel: ch, size: 24)
                Text(e?.title ?? s.noGuideInfo).font(.goat(size: 48, weight: .bold)).lineLimit(1)
                if let e, live {
                    ProgrammeTimes(entry: e, now: now, barWidth: 112)
                } else if let e {
                    Text("\(GuideView.dayLabel(s, e.startMs)) \(hhmm(e.start)) — \(hhmm(e.end))  ·  " + s.t("%@ min", "%@ min", "\((e.endMs - e.startMs) / 60_000)"))
                        .font(.goat(size: 26, weight: .medium))
                        .foregroundStyle(Theme.textDim)
                        .lineLimit(1)
                }
                // Numa só linha: a última dica só aparece se couber (línguas com palavras longas), em vez de ficar espremida.
                ViewThatFits(in: .horizontal) {
                    hints(ch, e, live: live, backToNow: true, changeDay: true)
                    hints(ch, e, live: live, backToNow: true, changeDay: false)
                    hints(ch, e, live: live, backToNow: false, changeDay: false)
                }
                .padding(.top, 8)
            }
            .hudShadow()
            // O que o guia diz do programa (episódio, género, descrição, imagem), à direita, onde há espaço (como no Android).
            if let e, let info = e.info, !onHeader {
                Spacer(minLength: 48)
                ProgrammeDetails(entry: e, info: info)
                    .frame(width: 880, alignment: .bottomLeading)
                    .padding(.trailing, 40)
            }
        }
    }

    /// O que as teclas fazem no programa escolhido.
    private func hints(_ ch: Channel, _ e: EpgEntry?, live: Bool, backToNow: Bool, changeDay: Bool) -> some View {
        let s = model.strings
        return HStack(spacing: 34) {
            if onRefresh {
                KeyHint(key: "OK", label: s.r("refresh_epg_sub"))
            } else if onHeader {
                KeyHint(key: "← →", label: s.t("Change group", "Mudar de grupo"))
                // ↑ chega logo ao botão de atualizar, por muitos grupos que haja.
                KeyHint(key: "↑", label: s.r("refresh_epg"))
            } else if live {
                KeyHint(key: "OK", label: s.t("Watch", "Ver"))
            } else if let e, e.startMs > now {
                KeyHint(key: "OK", label: model.hasReminder(ch, e) ? s.t("Remove reminder", "Tirar lembrete") : s.t("Remind me", "Lembrar"))
            } else if let e, model.canCatchup(ch, e) {
                KeyHint(key: "OK", label: s.t("Watch on catch-up", "Ver em catch-up"))
            } else {
                Text(s.t("Not available on catch-up", "Sem catch-up")).font(.goat(size: 25)).foregroundStyle(Theme.textFaint)
            }
            if !onHeader, let e, model.canRecord(ch, e) { KeyHint(key: s.t("Hold OK", "Manter OK"), label: s.r("record")) }
            if !onHeader, backToNow, now < windowStart || now >= windowStart + windowMs { KeyHint(key: "▶︎❚❚", label: s.t("Back to now", "Voltar a agora")) }
            if !onHeader, changeDay { KeyHint(key: s.r("hold_sides"), label: s.r("change_day")) }
        }
    }


    private func ruler(_ timelineWidth: CGFloat) -> some View {
        HStack(spacing: 0) {
            // Noutro dia, o nome dele vê-se bem: a grelha é igual em todos.
            let day = GuideView.dayLabel(model.strings, windowStart)
            Text(day)
                .font(.goat(size: 25, weight: .medium))
                .foregroundStyle(day == GuideView.dayLabel(model.strings, now) ? Theme.textDim : Theme.text)
                .frame(width: channelColumn, alignment: .leading)
            ZStack(alignment: .leading) {
                ForEach(0..<4, id: \.self) { i in
                    let x = timelineWidth / 4 * CGFloat(i) + 12
                    let nowX = CGFloat(now - windowStart) / CGFloat(windowMs) * timelineWidth
                    let hidden = stage == nil && now >= windowStart && now < windowStart + windowMs && abs(x + 36 - nowX) < 120
                    // A hora que fica por baixo da etiqueta vermelha não se mostra.
                    Text(hhmm(Date(timeIntervalSince1970: Double(windowStart + Int64(i) * halfHour) / 1000)))
                        .font(.goat(size: 25, weight: .medium))
                        .foregroundStyle(Theme.textDim)
                        .opacity(hidden ? 0 : 1)
                        .offset(x: x)
                }
            }
            .frame(width: timelineWidth, alignment: .leading)
        }
        .frame(height: rulerHeight)
    }

    // MARK: Datas

    static func floorHalfHour(_ t: Int64) -> Int64 {
        let date = Date(timeIntervalSince1970: Double(t) / 1000)
        var c = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: date)
        c.minute = (c.minute ?? 0) < 30 ? 0 : 30
        c.second = 0
        let floored = Calendar.current.date(from: c) ?? date
        return Int64(floored.timeIntervalSince1970 * 1000)
    }

    /// "Hoje", "Ontem", "Amanhã" ou o dia da semana (com [long], por extenso: "segunda-feira 28").
    static func dayLabel(_ s: Strings, _ t: Int64, long: Bool = false) -> String {
        let date = Date(timeIntervalSince1970: Double(t) / 1000)
        let cal = Calendar.current
        if cal.isDateInToday(date) { return s.t("Today", "Hoje") }
        if cal.isDateInYesterday(date) { return s.t("Yesterday", "Ontem") }
        if cal.isDateInTomorrow(date) { return s.t("Tomorrow", "Amanhã") }
        let f = DateFormatter()
        f.locale = s.locale
        f.setLocalizedDateFormatFromTemplate(long ? "EEEEd" : "EEEd")
        return f.string(from: date)
    }
}

/// Uma linha do guia: o canal e os programas da janela visível.
private struct GuideRow: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let stage: StageColors?
    let rowHeight: CGFloat
    let entries: [EpgEntry]
    let selected: GuideSlot?
    let isPlaying: Bool
    let windowStart: Int64
    let timelineWidth: CGFloat
    let now: Int64

    private struct Cell: Identifiable {
        let id: String
        let title: String
        let startLabel: Int64?
        let start: Int64
        let end: Int64
        let past: Bool
        let live: Bool
        let selected: Bool
        let icon: String?
        /// Quanto já passou (o que está a dar).
        var progress: Double? = nil
    }

    var body: some View {
        let prefs = model.prefs
        HStack(spacing: 0) {
            HStack(spacing: 14) {
                if prefs.showNumbers {
                    Text(verbatim: "\(channel.num)").font(.goat(size: 23).monospacedDigit()).lineLimit(1).minimumScaleFactor(0.6).foregroundStyle(Theme.textDim).frame(width: 64, alignment: .leading)
                }
                if prefs.showLogos {
                    ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 64, height: 44))
                }
                Text(channel.name)
                    .font(.goat(size: 27, weight: selected != nil ? .semibold : .regular))
                    .lineLimit(1)
                // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: 20)).foregroundStyle(Theme.textDim) }
                // O canal a dar: o ponto de "em direto".
                if isPlaying { Circle().fill(Theme.hex(0xF2777E)).frame(width: 12, height: 12) }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .frame(width: channelColumn - 12, height: rowHeight - 8)
            .background(RoundedRectangle(cornerRadius: Corners.side.cell, style: .continuous).fill(selected != nil ? (stage?.selected ?? Color.white.opacity(0.08)) : Color.clear))
            .padding(.trailing, 12)

            ZStack(alignment: .topLeading) {
                ForEach(cells) { c in
                    cellView(c)
                }
            }
            .frame(width: timelineWidth, height: rowHeight - 8, alignment: .topLeading)
            .clipped()
        }
        .frame(height: rowHeight)
    }

    private var cells: [Cell] {
        let windowEnd = windowStart + windowMs
        let noInfo = model.strings.noGuideInfo
        var list: [Cell] = []
        let visible = entries.filter { $0.endMs > windowStart && $0.startMs < windowEnd }
        if visible.isEmpty, let sel = selected, sel.entry == nil {
            // À volta do bloco escolhido (por baixo dele, a placa branca saía cinzenta).
            if sel.start > windowStart {
                list.append(Cell(id: "before", title: noInfo, startLabel: nil, start: windowStart, end: min(sel.start, windowEnd), past: false, live: false, selected: false, icon: nil))
            }
            if sel.end < windowEnd {
                list.append(Cell(id: "after", title: noInfo, startLabel: nil, start: max(sel.end, windowStart), end: windowEnd, past: false, live: false, selected: false, icon: nil))
            }
        } else if visible.isEmpty, selected?.entry == nil {
            list.append(Cell(id: "empty", title: noInfo, startLabel: nil, start: windowStart, end: windowEnd, past: false, live: false, selected: false, icon: nil))
        }
        for e in visible {
            let past = e.endMs <= now
            var icon: String?
            if e.startMs > now, model.hasReminder(channel, e) { icon = "bell.fill" }
            if past, model.canCatchup(channel, e) { icon = "clock.arrow.circlepath" }
            // Marcado para gravar (ou a gravar): o ícone de gravar (cheio numa série).
            switch model.recordMark(channel, e) {
            case .one: icon = "record.circle"
            case .series: icon = "record.circle.fill"
            case .unmarked: break
            }
            list.append(Cell(
                id: "\(e.startMs)", title: e.title, startLabel: e.startMs >= windowStart ? e.startMs : nil,
                start: max(e.startMs, windowStart), end: min(e.endMs, windowEnd),
                past: past, live: e.isOn(at: now), selected: selected?.entry == e, icon: icon,
                progress: e.isOn(at: now) ? e.progress(now: now) : nil
            ))
        }
        // Bloco vazio escolhido (sem informação nessa hora).
        if let selected, selected.entry == nil {
            list.append(Cell(id: "sel", title: noInfo, startLabel: nil, start: max(selected.start, windowStart),
                             end: min(selected.end, windowEnd), past: false, live: false, selected: true, icon: nil))
        }
        return list
    }

    @ViewBuilder
    private func cellView(_ c: Cell) -> some View {
        let perMs = timelineWidth / CGFloat(windowMs)
        let left = CGFloat(c.start - windowStart) * perMs
        let width = CGFloat(c.end - c.start) * perMs - 6
        if width >= 8 {
            // O escolhido não muda aqui: a placa que desliza (em diferença) pinta-o de branco e o texto de escuro.
            let ink: Color = c.past && !c.selected ? Theme.textFaint : Theme.text
            HStack(spacing: 10) {
                if let icon = c.icon, width > 80 {
                    Image(systemName: icon).font(.system(size: 20)).foregroundStyle(Theme.textDim)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(c.title)
                        .font(.goat(size: 26, weight: c.selected ? .semibold : .regular))
                        .foregroundStyle(ink)
                        .lineLimit(1)
                    // No que está a dar a barra já diz onde vai: a hora de início sairia por cima dela.
                    if stage == nil, let start = c.startLabel, !c.live, width > 180 {
                        Text(hhmm(Date(timeIntervalSince1970: Double(start) / 1000)))
                            .font(.goat(size: 20))
                            .foregroundStyle(Theme.textFaint.opacity(c.past && !c.selected ? 0.6 : 1))
                    }
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16)
            .frame(width: width, height: rowHeight - 8, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: Corners.side.cell, style: .continuous)
                    .fill(stage.map { c.selected ? .clear : (c.past ? $0.past : $0.cell) } ?? Color.white.opacity(c.live ? 0.1 : (c.past ? 0.025 : 0.06)))
            )
            // O que está a dar: quanto já passou, numa barra fina em baixo.
            .overlay(alignment: .bottomLeading) {
                if stage == nil, let p = c.progress, !c.selected {
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color.white.opacity(0.18))
                        Capsule().fill(Theme.accent(model.prefs.accent)).frame(width: (width - 32) * p)
                    }
                    .frame(width: width - 32, height: 4)
                    .padding(.leading, 16)
                    .padding(.bottom, 9)
                }
            }
            .offset(x: left)
        }
    }
}

/// Os detalhes de um programa no cimo do guia: a imagem (se houver e se se conseguir ir buscar) e, ao lado, o episódio ·
/// género e a descrição.
private struct ProgrammeDetails: View {
    let entry: EpgEntry
    let info: EpgInfo
    /// A imagem que não se conseguiu ir buscar.
    @State private var missing: URL?

    var body: some View {
        let picture = info.image.flatMap(URL.init(string:))
        HStack(alignment: .bottom, spacing: 24) {
            if let picture, picture != missing {
                ProgrammePicture(url: picture, film: ProgrammeImage.isFilm(entry), size: CGSize(width: 256, height: 144)) { missing = picture }
                    .clipShape(RoundedRectangle(cornerRadius: Corners.side.picture(256), style: .continuous))
            }
            VStack(alignment: .leading, spacing: 6) {
                if let line = info.line {
                    Text(line).font(.goat(size: 24, weight: .semibold)).foregroundStyle(Theme.textDim).lineLimit(1)
                }
                if let summary = info.summary {
                    Text(summary).font(.goat(size: 24)).foregroundStyle(Theme.textDim).lineLimit(4)
                }
            }
            .hudShadow()
        }
    }
}

/// Uma tecla do comando com o que faz (ex.: "OK  Ver").
struct KeyHint: View {
    @Environment(\.corners) private var corners
    let key: String
    let label: String

    var body: some View {
        HStack(spacing: 12) {
            Text(key)
                .font(.goat(size: 21, weight: .bold))
                .padding(.horizontal, 12)
                .padding(.vertical, 4)
                .overlay(RoundedRectangle(cornerRadius: corners.small).strokeBorder(Color.white.opacity(0.4), lineWidth: 2))
            Text(label).font(.goat(size: 25)).foregroundStyle(Theme.textDim).lineLimit(1)
        }
    }
}
