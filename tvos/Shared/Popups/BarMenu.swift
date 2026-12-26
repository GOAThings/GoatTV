import GoatCore
import SwiftUI

/// As medidas da barra quando ela é que é o menu: as dos botões dela.
struct BarSizes: Equatable {
    /// A pílula (a altura dos botões), o ícone, dele ao nome, e as letras.
    var pill: CGFloat, icon: CGFloat, symbol: CGFloat, beside: CGFloat, text: CGFloat
    /// Da ponta da barra ao título, a seta de voltar, o que há de cada lado de uma escolha, e o visto.
    var inset: CGFloat, chevron: CGFloat, option: CGFloat, check: CGFloat
    /// Quanto mais do que num iPad se anda (os outros botões a fugir, as escolhas a chegar).
    var k: CGFloat = 1

    var look: BarChoices.Look {
        BarChoices.Look(inset: inset, chevron: chevron + beside, gap: 14 * k, after: 26 * k, end: 7 * k, shove: 44 * k, spread: 8 * k, come: 66 * k, leave: 28 * k)
    }
}

/// A barra do leitor quando ela própria passa a ser as escolhas de um dos botões (o áudio, a qualidade, as fontes): os outros fogem para os lados, o que se
/// carregou fica o título, com a seta de voltar, e a pílula branca vai do botão à escolha de agora. (Tudo o que se mexe: ver BarChoices.)
@MainActor @Observable
final class BarMenu {
    let clock = PopClock()
    private(set) var open = false
    private(set) var alive = false
    private var steps: [(page: String, row: Int)] = []
    var at: String? { steps.last?.page }
    /// A escolha em que se está.
    private(set) var chosen = 0
    /// As escolhas que ainda estão a sair, e onde estavam (com o título delas).
    private(set) var leaving: PopPage?
    @ObservationIgnored private(set) var leftX: [CGFloat] = []
    @ObservationIgnored private(set) var leftTitle: CGFloat = 0

    @ObservationIgnored var page: (String?) -> PopPage = { _ in PopPage(title: "", items: []) }
    @ObservationIgnored var gone: () -> Void = {}
    @ObservationIgnored private(set) var motion = BarChoices(BarSizes(pill: 44, icon: 22, symbol: 16, beside: 8, text: 16, inset: 13, chevron: 14, option: 18, check: 19).look)
    @ObservationIgnored private(set) var sizes = BarSizes(pill: 44, icon: 22, symbol: 16, beside: 8, text: 16, inset: 13, chevron: 14, option: 18, check: 19)
    /// O lugar do botão na barra, e se ele tem o nome escrito.
    private(set) var place = 0
    @ObservationIgnored private(set) var named = true
    @ObservationIgnored private(set) var rtl = false
    @ObservationIgnored private var width: CGFloat = 0

    init() { clock.tick = { [weak self] in self?.tick($0) ?? false } }

    /// Sai do botão que está no lugar [place] da barra (que tem [width]), em [button]; [inside]: o que ele tem antes do ícone.
    func show(place: Int, named: Bool, button: CGRect, inside: CGFloat, width: CGFloat, sizes: BarSizes, rtl: Bool, still: Bool) {
        guard !open else { return }
        if alive, steps.isEmpty, place == self.place {
            open = true
            return motion.again(clock.start())
        }
        (self.place, self.named, self.sizes, self.width, self.rtl) = (place, named, sizes, width, rtl)
        (steps, leaving) = ([], nil)
        motion = BarChoices(sizes.look)
        motion.still = still
        (open, alive) = (true, true)
        let page = self.page(nil), now = clock.start(), x = rtl ? width - button.maxX : button.minX
        motion.open(x: x, width: button.width, inside: x + inside, chosen: page.current, now: now)
        chosen = page.current
        lay(page, now)
    }

    func close() {
        guard open else { return }
        open = false
        motion.close(clock.start())
    }

    func shut() {
        guard alive else { return }
        motion.shut()
        end()
    }

    private func end() {
        (open, alive, steps, leaving) = (false, false, [], nil)
        gone()
    }

    private func tick(_ now: Double) -> Bool {
        if let at = motion.backAt, now >= at { close() }
        if leaving != nil {
            let f = motion.frame(now)
            if f.old <= 0, f.oldTitle <= 0 { leaving = nil }
        }
        if !open, alive, motion.closed(now) {
            end()
            return false
        }
        return alive && (!motion.rests(now) || motion.backAt != nil)
    }

    private var items: [PopItem] { page(at).items }

    /// O rato está em cima da escolha [row]. (Acabada de escolher uma, a barra está para voltar ao que era: passar por cima de outra não conta.)
    func point(_ row: Int) {
        guard open, motion.backAt == nil, items.indices.contains(row), row != motion.chosen else { return }
        motion.choose(row, now: clock.start())
        chosen = row
    }

    private func move(_ by: Int) {
        let to = motion.chosen + by
        guard open, items.indices.contains(to) else { return }
        motion.choose(to, now: clock.start())
        chosen = to
    }

    func pick(_ row: Int? = nil) {
        let items = self.items, row = row ?? motion.chosen
        guard open, items.indices.contains(row) else { return }
        let item = items[row], now = clock.start()
        motion.choose(row, now: now)
        chosen = row
        if let into = item.into {
            leave(now)
            steps.append((into, row))
            let next = page(into)
            motion.turn(chosen: next.current, now: now)
            chosen = next.current
            return lay(next, now)
        }
        motion.pick(now)
        item.act()
    }

    /// Volta às escolhas de antes; nas primeiras, a barra volta ao que era.
    func back() {
        guard open else { return }
        guard let last = steps.last else { return close() }
        let now = clock.start()
        leave(now)
        steps.removeLast()
        motion.turn(chosen: last.row, now: now)
        chosen = last.row
        lay(page(at), now)
    }

    private func leave(_ now: Double) {
        let page = self.page(at)
        leftX = page.items.indices.map { motion.optionX($0, now) }
        leftTitle = motion.frame(now).titleX
        leaving = page
    }

    /// O que as escolhas dizem mudou.
    func refit(_ page: PopPage) {
        guard open else { return }
        lay(page, clock.start())
    }

    private func lay(_ page: PopPage, _ now: Double) { motion.lay(bar: width, title: sizes.titleWidth(page), widths: page.items.map { sizes.optionWidth($0) }, now: now) }

    func key(_ key: PopKey) {
        switch key {
        case .left, .right: move((key == .right) != rtl ? 1 : -1)
        case .enter: pick()
        case .back: back()
        case .up, .down: break
        }
    }

    /// O dedo, ou a roda do rato, desliza as escolhas. (Para a frente é para onde se lê.)
    func slide(_ by: CGFloat) -> Bool {
        guard open, motion.slide(rtl ? by : -by) != 0 else { return false }
        _ = clock.start()
        return true
    }
    #if !os(tvOS)
    @ObservationIgnored let finger = PopFinger()
    #endif
}

extension BarSizes {
    /// A largura do título (com a seta e o ícone) e a de uma escolha.
    func titleWidth(_ page: PopPage) -> CGFloat {
        var width = chevron + beside + GoatFont.width(page.title, size: text, weight: .semibold).rounded(.up) + 2
        if page.icon != nil { width += icon + beside }
        return width
    }

    func optionWidth(_ item: PopItem) -> CGFloat {
        var width = GoatFont.width(item.title, size: text, weight: .semibold).rounded(.up) + 2 + 2 * option
        // (O lugar do visto está sempre guardado: ele a passar de uma para outra não as empurra.)
        if item.into == nil { width += beside + check }
        if let value = item.value { width += beside + GoatFont.width(value, size: text, weight: .medium).rounded(.up) + 2 }
        return width
    }
}

extension View {
    /// Uma coisa da barra, no lugar [place]: foge para o lado enquanto ela é um menu, e o botão de onde ele saiu dá o lugar ao título.
    func away(_ place: Int, for menu: BarMenu) -> some View { modifier(BarAway(place: place, menu: menu)) }
}

private struct BarAway: ViewModifier {
    let place: Int
    let menu: BarMenu

    func body(content: Content) -> some View {
        // (É sempre a mesma vista: o botão não perde o foco nem o que lá está a meio.)
        let now = menu.alive ? menu.clock.now : 0, d = place - menu.place
        let seen = !menu.alive ? 1 : d == 0 && !menu.motion.still ? 0 : menu.motion.frame(now).others
        content
            .opacity(max(PopSizes.unseen, seen))
            .offset(x: menu.alive && d != 0 ? menu.motion.otherShift(d, now) * (menu.rtl ? -1 : 1) : 0)
            .allowsHitTesting(!menu.open)
            .accessibilityHidden(menu.open)
    }
}

/// O título e as escolhas, por cima dos botões da barra e com o tamanho dela.
struct BarMenuLayer: View {
    let menu: BarMenu
    /// Para os testes, com a escolha em que se está (só na TV).
    var name = "bar"

    var body: some View {
        if menu.alive {
            let page = menu.page(menu.at)
            GeometryReader { geo in
                BarChoicesView(menu: menu, page: page, size: geo.size)
                    #if os(tvOS)
                    .overlay { if menu.open { PopRemote(name: name, page: page, chosen: menu.chosen, key: menu.key) } }
                    #endif
            }
            .onChange(of: page.facts) { menu.refit(menu.page(menu.at)) }
            .accessibilityElement(children: .contain)
            .accessibilityAction(.escape) { menu.back() }
            // (Os sítios contam-se da esquerda, em todas as línguas.)
            .environment(\.layoutDirection, .leftToRight)
        }
    }
}

private struct BarChoicesView: View {
    let menu: BarMenu
    let page: PopPage
    let size: CGSize

    var body: some View {
        let now = menu.clock.now, motion = menu.motion, f = motion.frame(now), sizes = menu.sizes
        let tall = sizes.pill * (1 - f.pillSunk), x = menu.rtl ? size.width - f.pillX - f.pillWidth : f.pillX
        PopInk(window: CGRect(origin: .zero, size: size), round: 0, pill: CGRect(x: x, y: (size.height - tall) / 2, width: f.pillWidth, height: tall), pillSeen: f.pillSeen) { color in
            BarInk(menu: menu, page: page, f: f, now: now, size: size, color: color)
        }
        // Ainda há mais para o fim: as últimas apagam-se na ponta.
        .mask {
            let more = min(1, f.more / (24 * sizes.k)) * f.openness, reach = 44 * sizes.k
            HStack(spacing: 0) {
                Color.black
                LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black.opacity(1 - more), location: 0.8)], startPoint: .leading, endPoint: .trailing).frame(width: reach)
            }
            .scaleEffect(x: menu.rtl ? -1 : 1)
        }
        #if !os(tvOS)
        .modifier(PopSlides(on: menu.open, box: CGRect(origin: .zero, size: size), across: true, finger: menu.finger, slide: menu.slide))
        #endif
    }
}

private struct BarInk: View {
    let menu: BarMenu
    let page: PopPage
    let f: BarChoices.Frame
    let now: Double
    let size: CGSize
    let color: Color

    private var live: Bool { color == .white && menu.open }

    /// Uma coisa que começa em [x], a contar do princípio da barra, com [width].
    private func place(_ x: CGFloat, _ width: CGFloat, _ seen: Double) -> PopPlace {
        PopPlace(x: menu.rtl ? size.width - x - width : x, y: 0, width: width, height: size.height, seen: seen, rtl: menu.rtl)
    }

    var body: some View {
        let motion = menu.motion, sizes = menu.sizes
        ZStack(alignment: .topLeading) {
            title(page, word: menu.named || menu.at != nil ? 1 : f.chevron, live: live)
                .modifier(place(f.titleX, sizes.titleWidth(page), f.title * (motion.still ? f.openness : 1)))
            ForEach(Array(page.items.enumerated()), id: \.element.id) { i, item in
                let seen = motion.optionSeen(i, now)
                option(item, i, check: item.on ? motion.checkScale(now) : 1, hit: live && seen > 0.3)
                    .modifier(place(motion.optionX(i, now), sizes.optionWidth(item), seen))
            }
            if page.items.isEmpty, let note = page.note {
                Text(note).font(.goat(size: sizes.text, weight: .medium)).foregroundStyle(color.opacity(0.7)).lineLimit(1).fixedSize()
                    .modifier(place(sizes.inset + sizes.titleWidth(page) + 26 * sizes.k, size.width, f.openness))
            }
            if let old = menu.leaving {
                title(old, word: 1, live: false).modifier(place(menu.leftTitle, sizes.titleWidth(old), f.oldTitle))
                ForEach(Array(old.items.enumerated()), id: \.element.id) { i, item in
                    if menu.leftX.indices.contains(i) { option(item, i, check: 1, hit: false).modifier(place(menu.leftX[i], sizes.optionWidth(item), f.old)) }
                }
            }
        }
    }

    /// O título, com o que o botão tinha: a seta de voltar antes do ícone, e o nome.
    @ViewBuilder private func title(_ page: PopPage, word: Double, live: Bool) -> some View {
        let sizes = menu.sizes
        let words = HStack(spacing: sizes.beside) {
            Image(systemName: "chevron.backward").font(.system(size: sizes.symbol * 0.85, weight: .bold)).frame(width: sizes.chevron).opacity(f.chevron * 0.62)
            if let icon = page.icon { Image(systemName: icon).font(.system(size: sizes.symbol, weight: .semibold)).frame(width: sizes.icon) }
            Text(page.title).font(.goat(size: sizes.text, weight: .semibold)).fixedSize().opacity(word)
        }
        .foregroundStyle(color)
        .frame(maxHeight: .infinity)
        #if os(tvOS)
        words.accessibilityHidden(true)
        #else
        if live {
            Button { menu.back() } label: { words }.buttonStyle(PopTouch {}).accessibilityLabel(page.title).accessibilityAddTraits(.isHeader)
        } else {
            words.accessibilityHidden(true)
        }
        #endif
    }

    /// Uma escolha: o nome, o que está escolhido nela se abre outras, e o lugar do visto.
    @ViewBuilder private func option(_ item: PopItem, _ i: Int, check: CGFloat, hit: Bool) -> some View {
        let sizes = menu.sizes
        let words = HStack(spacing: sizes.beside) {
            Text(item.title).font(.goat(size: sizes.text, weight: .semibold)).fixedSize()
            if let value = item.value { Text(value).font(.goat(size: sizes.text, weight: .medium)).fixedSize().opacity(0.66) }
            if item.into == nil {
                Image(systemName: "checkmark").font(.system(size: sizes.symbol * 0.9, weight: .bold)).frame(width: sizes.check).scaleEffect(check).opacity(item.on ? 1 : 0)
            }
        }
        .foregroundStyle(color)
        .padding(.horizontal, sizes.option)
        .frame(maxHeight: .infinity)
        #if os(tvOS)
        words.accessibilityHidden(true)
        #else
        if hit {
            Button { if menu.finger.tapped() { menu.pick(i) } } label: { words }
                // (A pílula só vai para a linha em que se toca: pousar o dedo pode ser só para deslizar.)
                .buttonStyle(PopTouch { menu.finger.down() })
                .onHover { if $0 { menu.point(i) } }
                .accessibilityLabel(item.title)
                .accessibilityValue(item.value ?? "")
                .accessibilityAddTraits(item.on ? .isSelected : [])
        } else {
            words.accessibilityHidden(true)
        }
        #endif
    }
}
