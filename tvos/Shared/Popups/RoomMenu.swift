import GoatCore
import SwiftUI

/// Uma linha das escolhas ao lado da imagem. [apart]: antes dela há um traço.
struct RoomRow: Identifiable {
    enum Kind {
        /// Uma de várias (uma faixa): estar nela é escolhê-la.
        case pick(on: Bool, act: () -> Void)
        /// Um nome com umas bolas a seguir (o tamanho das letras): ← → passam de uma para outra.
        case marks([RoomMark], chosen: Int, act: (Int) -> Void)
        /// Um nome com uma régua (o brilho); [label]: como se diz o valor.
        case scale(ClosedRange<Int>, value: Int, label: (Int) -> String, act: (Int) -> Void)
        /// Uma coisa que se faz.
        case run(enabled: Bool, act: () -> Void)
    }

    let id: String
    let title: String
    var apart = false
    let kind: Kind

    var on: Bool { if case .pick(let on, _) = kind { on } else { false } }
}

/// O que está numa bola: um "A" deste tamanho ou com este aspeto, ou onde as legendas ficam.
struct RoomMark {
    enum Look { case size(String), style(String), position(String) }

    let label: String
    let look: Look
}

/// [sample]: uma legenda a fingir, para se ver o aspeto que se escolhe quando ninguém está a falar.
struct RoomPage {
    let title: String
    let icon: String
    var rows: [RoomRow]
    var note: String?
    var sample: String?
}

/// As escolhas que se veem na imagem (as legendas, o brilho e as cores): ela afasta-se para o lado e elas ficam no preto que deixou. O que se escolhe vê-se logo
/// nela; OK ou Voltar trazem-na de volta. (Tudo o que se mexe: ver MakeRoom.)
@MainActor @Observable
final class RoomMenu {
    let clock = PopClock()
    private(set) var open = false
    private(set) var alive = false
    /// A linha em que se está.
    private(set) var at = 0
    /// Está numa das linhas do aspeto das legendas: mostra-se uma a fingir.
    private(set) var sampling = false
    @ObservationIgnored let room = MakeRoom()
    @ObservationIgnored var page: () -> RoomPage = { RoomPage(title: "", icon: "", rows: []) }
    @ObservationIgnored var gone: () -> Void = {}

    init() { clock.tick = { [weak self] in self?.tick($0) ?? false } }

    func show(still: Bool) {
        guard !open else { return }
        let rows = page().rows
        room.still = still
        at = rows.firstIndex { $0.on } ?? 0
        (open, alive, sampling) = (true, true, Self.styles(rows, at))
        room.open(at, now: clock.start())
    }

    /// Nesta linha muda-se o aspeto das legendas.
    private static func styles(_ rows: [RoomRow], _ at: Int) -> Bool {
        if rows.indices.contains(at), case .marks = rows[at].kind { true } else { false }
    }

    func close() {
        guard open else { return }
        (open, sampling) = (false, false)
        room.close(clock.start())
    }

    func shut() {
        guard alive else { return }
        room.shut()
        end()
    }

    private func end() {
        (open, alive, sampling) = (false, false, false)
        gone()
    }

    private func tick(_ now: Double) -> Bool {
        if !open, alive, room.closed(now) {
            end()
            return false
        }
        return alive && !room.rests(now)
    }

    /// Passa para a linha [row]; [act]: numa faixa, é escolhê-la.
    func choose(_ row: Int, act: Bool = true) {
        let rows = page().rows
        guard open, rows.indices.contains(row) else { return }
        room.choose(row, now: clock.start())
        at = row
        sampling = Self.styles(rows, row)
        if act, case .pick(let on, let pick) = rows[row].kind, !on {
            room.check(clock.start())
            pick()
        }
    }

    /// ← → na linha em que se está.
    private func turn(_ by: Int) {
        let rows = page().rows
        guard open, rows.indices.contains(at) else { return }
        switch rows[at].kind {
        case .marks(let marks, let chosen, let act): if marks.indices.contains(chosen + by) { act(chosen + by) }
        case .scale(let range, let value, _, let act): if range.contains(value + by) { act(value + by) }
        default: break
        }
    }

    /// OK: faz o que a linha tem a fazer, ou a imagem volta.
    func pick() {
        let rows = page().rows
        guard open else { return }
        if rows.indices.contains(at), case .run(let enabled, let act) = rows[at].kind { if enabled { act() } } else { close() }
    }

    func key(_ key: PopKey, rtl: Bool) {
        switch key {
        case .up: choose(at - 1)
        case .down: choose(at + 1)
        case .left, .right: turn((key == .right) != rtl ? 1 : -1)
        case .enter: pick()
        case .back: close()
        }
    }

    // MARK: Onde está cada coisa

    /// Quanto se veem os botões do leitor, que saem para dar o lugar às escolhas. (Lê a hora: quem pergunta volta a perguntar em cada frame.)
    var hud: Double { alive ? room.hud(clock.now) : 1 }
}

/// O que sai do caminho quando a imagem se afasta para o lado: os botões do leitor.
struct RoomAside: ViewModifier {
    let room: RoomMenu

    func body(content: Content) -> some View { content.opacity(max(PopSizes.unseen, room.hud)).allowsHitTesting(!room.open) }
}

/// As legendas enquanto se escolhe o aspeto delas: dentro da imagem, e uma a fingir ([sample]) nas linhas que o mudam.
struct RoomSubtitles: ViewModifier {
    let room: RoomMenu
    let player: PlayerEngine
    let sample: String

    func body(content: Content) -> some View {
        content
            .onChange(of: room.sampling) { _, on in player.subtitleSample = on ? sample : nil }
            .onChange(of: room.open) { _, open in player.subtitlesInside = open }
    }
}

/// O preto que a imagem deixa quando se afasta para o lado.
struct RoomBlack: View {
    let menu: RoomMenu

    var body: some View { if menu.alive { Color.black.ignoresSafeArea().allowsHitTesting(false) } }
}

/// Onde a imagem fica: [stage], o palco todo; [picture], a parte dele que ela enche mesmo (sem as barras pretas). [upright]: num telemóvel ao alto as escolhas
/// ficam por baixo dela, e ela só encolhe um pouco.
struct RoomFit {
    let stage: CGSize
    let picture: CGRect
    let aside: CGRect

    /// Quanto da largura a imagem ocupa, num telemóvel ao alto.
    static let upright: CGFloat = 0.86

    init(stage: CGSize, picture size: CGSize, rtl: Bool, upright: Bool = false) {
        self.stage = stage
        // O que se vê de uma imagem com este tamanho, ao meio do palco (sem ele, enche-o).
        let whole = CGRect(origin: .zero, size: stage), known = size.width > 0 && size.height > 0 ? size : stage
        let shape = known.height > 0 ? known.width / known.height : 16 / 9
        let wide = min(stage.width, stage.height * shape), tall = shape > 0 ? wide / shape : stage.height
        picture = CGRect(x: whole.midX - wide / 2, y: whole.midY - tall / 2, width: wide, height: tall)
        if upright {
            let width = wide * Self.upright, gap = (stage.width - width) / 2
            aside = CGRect(x: gap, y: gap * 0.6, width: width, height: width / max(0.1, shape))
        } else {
            let width = min(stage.width * MakeRoom.picture, stage.height * 0.8 * shape), height = width / max(0.1, shape)
            aside = CGRect(x: rtl ? stage.width * MakeRoom.edge : stage.width * (1 - MakeRoom.edge) - width, y: whole.midY - height / 2, width: width, height: height)
        }
    }
}

extension View {
    /// A imagem, que se afasta para dar lugar às escolhas de [menu].
    func makesRoom(for menu: RoomMenu, _ fit: RoomFit) -> some View { modifier(RoomPicture(menu: menu, fit: fit)) }
}

private struct RoomPicture: ViewModifier {
    @Environment(\.layoutDirection) private var direction
    let menu: RoomMenu
    let fit: RoomFit

    func body(content: Content) -> some View {
        // (São sempre as mesmas vistas à volta dela: se mudassem, o vídeo saía do ecrã e voltava.)
        let now = menu.alive ? menu.clock.now : 0, part = menu.alive ? menu.room.part(now) : 0
        let stage = CGRect(origin: .zero, size: fit.stage), window = menu.alive ? fit.picture : stage
        let scale = 1 + (fit.aside.width / max(1, fit.picture.width) - 1) * part
        let x = fit.picture.minX + (fit.aside.minX - fit.picture.minX) * part, y = fit.picture.minY + (fit.aside.minY - fit.picture.minY) * part
        let round = menu.alive ? menu.room.round(MakeRoom.round * fit.stage.width / 1280, now) / max(0.01, scale) : 0
        content
            .environment(\.layoutDirection, direction)
            .frame(width: stage.width, height: stage.height)
            .offset(x: -window.minX, y: -window.minY)
            .frame(width: window.width, height: window.height, alignment: .topLeading)
            .clipShape(RoundedRectangle(cornerRadius: round, style: .continuous))
            .scaleEffect(scale, anchor: .topLeading)
            .offset(x: menu.alive ? x : 0, y: menu.alive ? y : 0)
            .frame(width: stage.width, height: stage.height, alignment: .topLeading)
            // (Os sítios contam-se da esquerda.)
            .environment(\.layoutDirection, .leftToRight)
    }
}

/// As escolhas, no preto ao lado da imagem: por cima do palco todo, enquanto ela está afastada.
struct RoomMenuLayer: View {
    let menu: RoomMenu
    let rtl: Bool

    var body: some View {
        if menu.alive {
            let page = menu.page()
            GeometryReader { geo in
                ZStack(alignment: rtl ? .topTrailing : .topLeading) {
                    #if !os(tvOS)
                    // Os botões do leitor continuam por baixo, sem se verem; tocar na imagem trá-la de volta.
                    if menu.open { Color.clear.contentShape(Rectangle()).onTapGesture { menu.close() }.accessibilityHidden(true) }
                    #endif
                    RoomRows(menu: menu, page: page, sizes: RoomSizes(geo.size), lead: geo.size.width * MakeRoom.words, tall: geo.size.height)
                        .environment(\.layoutDirection, rtl ? .rightToLeft : .leftToRight)
                    #if os(tvOS)
                    if menu.open {
                        PopRemote(id: "room:" + (page.rows.indices.contains(menu.at) ? page.rows[menu.at].id : ""), spoken: page.rows.indices.contains(menu.at) ? page.rows[menu.at].title : page.title) { menu.key($0, rtl: rtl) }
                    }
                    #endif
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: rtl ? .topTrailing : .topLeading)
            }
            .environment(\.layoutDirection, .leftToRight)
            .accessibilityElement(children: .contain)
            .accessibilityAddTraits(menu.open ? .isModal : [])
            .accessibilityAction(.escape) { menu.close() }
        }
    }
}

#if !os(tvOS)
/// O mesmo num telemóvel ao alto: o preto da imagem ([picture], no cimo do ecrã) desce por cima da página até ao fundo, e as escolhas ficam por baixo dela.
struct RoomMenuBelow: View {
    let menu: RoomMenu
    let picture: CGSize
    let rtl: Bool

    var body: some View {
        if menu.alive {
            let page = menu.page(), top = picture.height * RoomFit.upright + picture.width * 0.075
            GeometryReader { geo in
                ZStack(alignment: .topLeading) {
                    RoomCurtain(menu: menu, from: picture.height, top: geo.safeAreaInsets.top)
                    // (A página continua por baixo, sem se ver.)
                    if menu.open { Color.clear.contentShape(Rectangle()).onTapGesture { menu.close() }.accessibilityHidden(true) }
                    RoomRows(menu: menu, page: page, sizes: RoomSizes(below: picture.width), lead: 22, tall: 0)
                        .frame(height: max(1, geo.size.height - top), alignment: .top).offset(y: top)
                        .environment(\.layoutDirection, rtl ? .rightToLeft : .leftToRight)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: rtl ? .topTrailing : .topLeading)
            }
            .environment(\.layoutDirection, .leftToRight)
            .accessibilityElement(children: .contain)
            .accessibilityAddTraits(menu.open ? .isModal : [])
            .accessibilityAction(.escape) { menu.close() }
        }
    }
}

private struct RoomCurtain: View {
    let menu: RoomMenu
    let from: CGFloat
    /// (E por cima da imagem, onde estão as horas do telemóvel.)
    let top: CGFloat

    var body: some View {
        let part = min(1, max(0, menu.room.part(menu.clock.now)))
        GeometryReader { geo in
            Color.black.frame(height: max(0, (geo.size.height + geo.safeAreaInsets.bottom - from) * part)).offset(y: from)
            Color.black.frame(height: top).offset(y: -top).opacity(part)
        }
        .allowsHitTesting(false)
    }
}
#endif

/// As medidas das linhas, conforme o palco: as letras, a altura, as bolas e a largura que há.
private struct RoomSizes {
    let unit: CGFloat
    let words: CGFloat
    let row: CGFloat
    let mark: CGFloat
    let width: CGFloat

    /// Por baixo da imagem, num telemóvel com esta largura.
    init(below wide: CGFloat) { (unit, words, row, mark, width) = (0.3, 20, 50, 46, wide - 44) }

    init(_ size: CGSize) {
        unit = size.width / 1280
        words = min(max(29 * unit, 19), 44)
        row = max(words * 1.87, Self.least)
        mark = min(max(54 * unit, 38), 81)
        width = size.width * (1 - MakeRoom.picture - MakeRoom.edge - MakeRoom.words) - 28 * max(1, unit)
    }

    #if os(macOS)
    private static let least: CGFloat = 40
    #else
    private static let least: CGFloat = 46
    #endif
}

private struct RoomRows: View {
    let menu: RoomMenu
    let page: RoomPage
    let sizes: RoomSizes
    /// O que fica antes das linhas, e a altura em que ficam ao meio.
    let lead: CGFloat
    let tall: CGFloat

    var body: some View {
        ScrollViewReader { scroll in
            // (No Mac há outro com este nome, ver Mac/Look.)
            SwiftUI.ScrollView(showsIndicators: false) {
                VStack(alignment: .leading, spacing: 0) {
                    heading(sizes)
                    Color.clear.frame(height: min(max(20 * sizes.unit, 6), 30))
                    if let note = page.note {
                        Text(note).font(.goat(size: sizes.words * 0.62)).foregroundStyle(Color.white.opacity(0.6)).fixedSize(horizontal: false, vertical: true)
                            .padding(.vertical, 8).modifier(RoomArrives(menu: menu, row: 1))
                    }
                    ForEach(Array(page.rows.enumerated()), id: \.element.id) { i, row in
                        if row.apart {
                            Color.white.opacity(0.15).frame(width: sizes.width * 0.9, height: 1).padding(.vertical, max(14 * sizes.unit, 7)).modifier(RoomArrives(menu: menu, row: i))
                        }
                        RoomLine(menu: menu, row: row, index: i, sizes: sizes).id(row.id)
                    }
                }
                .padding(.vertical, 14)
                .frame(minHeight: tall, alignment: .leading)
            }
            #if os(tvOS)
            // (Anda sozinho com a linha em que se está: o foco é de outro.)
            .scrollDisabled(true)
            #endif
            .onChange(of: menu.at) { _, at in
                guard page.rows.indices.contains(at) else { return }
                withAnimation(.smooth(duration: 0.3)) { scroll.scrollTo(page.rows[at].id) }
            }
        }
        .frame(width: max(1, sizes.width))
        .padding(.leading, lead)
    }

    /// O que isto é, com a seta de voltar: a mesma coisa que tocar na imagem.
    @ViewBuilder private func heading(_ sizes: RoomSizes) -> some View {
        let letters = max(sizes.words * 0.6, 14)
        let words = HStack(spacing: 9 * max(1, sizes.unit)) {
            Image(systemName: "chevron.backward").font(.system(size: letters * 0.8, weight: .bold))
            Image(systemName: page.icon).font(.system(size: letters, weight: .medium))
            Text(page.title).font(.goat(size: letters, weight: .medium)).lineLimit(1)
        }
        .foregroundStyle(Color.white.opacity(0.6))
        .frame(minHeight: 40)
        .modifier(RoomArrives(menu: menu, row: 0))
        #if os(tvOS)
        words
        #else
        Button { menu.close() } label: { words.contentShape(Rectangle()) }.buttonStyle(.plain).accessibilityLabel(page.title).accessibilityAddTraits(.isHeader)
        #endif
    }
}

/// O que chega com a linha [row], sem mudar de tamanho com ela.
private struct RoomArrives: ViewModifier {
    let menu: RoomMenu
    let row: Int

    func body(content: Content) -> some View { content.opacity(menu.room.rowSeen(row, menu.clock.now)) }
}

private struct RoomLine: View {
    @Environment(\.layoutDirection) private var direction
    let menu: RoomMenu
    let row: RoomRow
    let index: Int
    let sizes: RoomSizes

    /// A de agora está em grande, e cresce do lado por onde se começa a ler.
    private func grown<V: View>(_ view: V, _ now: Double) -> some View { view.scaleEffect(menu.room.rowScale(index, now), anchor: direction == .rightToLeft ? .trailing : .leading) }

    var body: some View {
        let now = menu.clock.now, room = menu.room, seen = room.rowSeen(index, now)
        Group {
            switch row.kind {
            case .pick(let on, _):
                grown(HStack(spacing: 14 * max(1, sizes.unit)) {
                    name
                    if on { Image(systemName: "checkmark").font(.system(size: sizes.words * 0.7, weight: .bold)).foregroundStyle(Self.blue).scaleEffect(room.checkScale(now)) }
                    Spacer(minLength: 0)
                }, now)
                .modifier(RoomTap { menu.choose(index) })
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
            case .marks(let marks, let chosen, let act):
                grown(ViewThatFits(in: .horizontal) {
                    HStack(spacing: 16) { name; balls(marks, chosen, act) }
                    VStack(alignment: .leading, spacing: 6) { name; balls(marks, chosen, act) }
                }, now)
            case .scale(let range, let value, let label, let act):
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        grown(name, now)
                        Spacer(minLength: 8)
                        Text(label(value)).font(.goat(size: sizes.words * 0.66, weight: .medium)).monospacedDigit().foregroundStyle(Color.white.opacity(0.6))
                    }
                    RoomRuler(range: range, value: value, unit: sizes.unit) { value in
                        menu.choose(index, act: false)
                        act(value)
                    }
                }
                .frame(width: sizes.width * 0.94)
                .padding(.vertical, 4)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(row.title)
                .accessibilityValue(label(value))
                .accessibilityAdjustableAction { way in
                    let to = value + (way == .increment ? 1 : -1)
                    if range.contains(to) { act(to) }
                }
            case .run(let enabled, let act):
                grown(HStack(spacing: 0) { name.opacity(enabled ? 1 : 0.4); Spacer(minLength: 0) }, now)
                    .modifier(RoomTap { menu.choose(index, act: false); if enabled { act() } })
                    .accessibilityElement(children: .combine)
                    .accessibilityAddTraits(.isButton)
            }
        }
        .frame(maxWidth: .infinity, minHeight: sizes.row, alignment: .leading)
        .opacity(room.rowAlpha(index, now))
        .offset(x: (1 - seen) * 38 * max(1, sizes.unit) * (direction == .rightToLeft ? 1 : -1))
    }

    private static let blue = Color(red: 0x5F / 255, green: 0xB4 / 255, blue: 0xFA / 255)

    private var name: some View { Text(row.title).font(.goat(size: sizes.words, weight: .semibold)).foregroundStyle(.white).lineLimit(2).multilineTextAlignment(.leading) }

    private func balls(_ marks: [RoomMark], _ chosen: Int, _ act: @escaping (Int) -> Void) -> some View {
        HStack(spacing: 8 * max(1, sizes.unit)) {
            ForEach(Array(marks.enumerated()), id: \.offset) { i, mark in
                RoomBall(mark: mark, on: i == chosen, size: sizes.mark)
                    .modifier(RoomTap { menu.choose(index, act: false); act(i) })
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(row.title + ", " + mark.label)
                    .accessibilityAddTraits(i == chosen ? [.isButton, .isSelected] : .isButton)
            }
        }
        .fixedSize()
    }
}

/// Um toque numa linha. (Na TV carrega-se com o comando: ver RoomMenu.key.)
private struct RoomTap: ViewModifier {
    let act: () -> Void

    func body(content: Content) -> some View {
        #if os(tvOS)
        content
        #else
        content.contentShape(Rectangle()).onTapGesture(perform: act)
        #endif
    }
}

/// Uma bola: branca, a escolhida. (As letras de um estilo têm a cor dele, que em cima do branco não se via: aí a escolhida tem um anel.)
private struct RoomBall: View {
    let mark: RoomMark
    let on: Bool
    let size: CGFloat

    var body: some View {
        let styled = if case .style = mark.look { true } else { false }
        let full = on && !styled, ink = full ? PopColors.ink : Color.white
        ZStack {
            Circle().fill(full ? Color.white : Color.white.opacity(0.13))
            if on, !full { Circle().strokeBorder(Color.white, lineWidth: max(2.5, size / 20)) }
            switch mark.look {
            case .size(let value): letter(size * 0.42 * min(max(CGFloat(Prefs.SubtitleSize.scale(value)), 0.75), 1.5), ink)
            case .style(let value):
                let boxed = Prefs.SubtitleStyle.boxed(value)
                letter(size * 0.36, Self.color(Prefs.SubtitleStyle.textColor(value)))
                    .shadow(color: .black.opacity(boxed ? 0 : 0.9), radius: 2, x: 1.5, y: 1.5)
                    .padding(.horizontal, boxed ? 5 : 0).padding(.vertical, boxed ? 1 : 0)
                    .background(Color.black.opacity(boxed ? 1 : 0), in: RoundedRectangle(cornerRadius: 3))
            case .position(let value):
                // Um ecrã pequeno, com a legenda em baixo ou mais acima.
                let line = max(2, size / 24)
                RoundedRectangle(cornerRadius: 3).strokeBorder(ink, lineWidth: line)
                    .overlay(alignment: .top) { Capsule().fill(ink).frame(width: size * 0.26, height: line).offset(y: size * 0.36 * (value == Prefs.SubtitlePosition.raised ? 0.42 : 0.74) - line / 2) }
                    .frame(width: size * 0.5, height: size * 0.36)
            }
        }
        .frame(width: size, height: size)
    }

    private func letter(_ size: CGFloat, _ color: Color) -> some View { Text(verbatim: "A").font(.goat(size: size, weight: .bold)).foregroundStyle(color) }

    private static func color(_ argb: UInt32) -> Color { Color(red: Double(argb >> 16 & 0xFF) / 255, green: Double(argb >> 8 & 0xFF) / 255, blue: Double(argb & 0xFF) / 255) }
}

/// A régua: do meio para o lado do valor, com a bola branca nele.
private struct RoomRuler: View {
    @Environment(\.layoutDirection) private var direction
    let range: ClosedRange<Int>
    let value: Int
    let unit: CGFloat
    let act: (Int) -> Void

    var body: some View {
        GeometryReader { geo in
            let knob = 17 * max(1, unit), thick = 5 * max(1, unit), room = max(1, geo.size.width - knob), steps = CGFloat(max(1, range.upperBound - range.lowerBound))
            let x = { (v: Int) in knob / 2 + room * CGFloat(v - range.lowerBound) / steps }
            let zero = x(min(max(0, range.lowerBound), range.upperBound)), here = x(value)
            ZStack(alignment: .leading) {
                Capsule().fill(Color.white.opacity(0.24)).frame(height: thick)
                Capsule().fill(Color.white).frame(width: abs(here - zero), height: thick).padding(.leading, min(zero, here))
                Circle().fill(Color.white).frame(width: knob, height: knob).padding(.leading, here - knob / 2)
            }
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            #if !os(tvOS)
            .gesture(DragGesture(minimumDistance: 0).onChanged { drag in
                let part = min(1, max(0, (drag.location.x - knob / 2) / room)), from = direction == .rightToLeft ? 1 - part : part
                let to = range.lowerBound + Int((from * steps).rounded())
                if to != value { act(to) }
            })
            #endif
        }
        .frame(height: 34 * max(1, unit * 0.8))
    }
}
