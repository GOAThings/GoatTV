import GoatCore
import SwiftUI

/// Um menu que cresce do seu botão (o "Mais" do leitor), ou da linha de um canal: a forma preta sai dele, a pílula branca trepa até à primeira linha, e ao
/// fechar volta tudo para lá. Uma linha com escolhas passa ela a título, e as escolhas abrem-se na mesma forma. (Tudo o que se mexe: ver GrowShape.)
@MainActor @Observable
final class GrowMenu {
    /// De que é que sai: um botão, com o nome dele no pé da forma; um nome que é a escolha de agora (as outras ficam alinhadas com ele); um botão que é só um
    /// ícone, e o título vê-se ao lado dele; ou uma linha, e a forma é logo preta e cresce para baixo se couber.
    enum Kind { case button, name, icon, row }

    let clock = PopClock()
    /// Aberto: as teclas e os toques são dele. À vista: aberto, ou ainda a recolher-se.
    private(set) var open = false
    private(set) var alive = false
    /// As páginas por onde se entrou, e a linha de cada uma na de antes.
    private var steps: [(page: String, row: Int)] = []
    var at: String? { steps.last?.page }
    /// Uma página dentro de outra.
    var nested: Bool { steps.count > 1 }
    /// A linha em que se está.
    private(set) var chosen = 0
    /// Entrou-se na página que está à vista (senão, voltou-se a ela).
    private(set) var forward = true
    /// As linhas que ainda estão a sair, e onde estavam.
    private(set) var leaving: PopPage?
    @ObservationIgnored private(set) var leftTops: [Int: CGFloat] = [:]
    /// A largura que elas tinham.
    @ObservationIgnored private(set) var leftWidth: CGFloat = 0

    /// As linhas de cada página (a primeira é a nil), com o que o modelo diz agora.
    @ObservationIgnored var page: (String?) -> PopPage = { _ in PopPage(title: "", items: []) }
    /// Já se recolheu.
    @ObservationIgnored var gone: () -> Void = {}

    @ObservationIgnored private(set) var shape = GrowShape(PopSizes.here.look)
    @ObservationIgnored private(set) var sizes = PopSizes.here
    @ObservationIgnored private(set) var kind = Kind.button
    /// Onde estava o botão ao abrir, onde está agora (os outros podem tê-lo empurrado), e onde a forma pode ficar.
    @ObservationIgnored private(set) var button = CGRect.zero
    @ObservationIgnored private var home = CGRect.zero
    @ObservationIgnored private var span: ClosedRange<CGFloat> = 0...0
    @ObservationIgnored private var area = CGRect.zero
    @ObservationIgnored private(set) var rtl = false
    /// Aberto do princípio ao fim: a largura das linhas, e quantas ocupa o que se diz quando não há nenhuma.
    @ObservationIgnored private(set) var width: CGFloat = 0
    @ObservationIgnored private(set) var noteRows = 0
    @ObservationIgnored private var count = 0
    @ObservationIgnored private var closesAt: Double?
    @ObservationIgnored private var then: (() -> Void)?

    /// Quanto espera antes de se recolher: o bastante para se ver a pílula afundar, ou o visto a mudar de linha.
    private static let soon = 0.10, shown = 0.60
    /// Com mais linhas do que isto não se medem todas.
    nonisolated static let many = 40

    init() { clock.tick = { [weak self] in self?.tick($0) ?? false } }

    // MARK: Abrir e fechar

    /// Sai de [button], com os cantos [round] (sem isso é redondo de todo). [area]: onde pode ficar; [span]: entre que pontas, se não forem as dela.
    func show(_ kind: Kind = .button, from button: CGRect, round: CGFloat = .greatestFiniteMagnitude, in area: CGRect, span: ClosedRange<CGFloat>? = nil,
              sizes: PopSizes = .here, rtl: Bool, still: Bool) {
        guard !open else { return }
        if alive, steps.isEmpty, kind == self.kind {
            // Ia a recolher-se, e volta para trás.
            (open, then) = (true, nil)
            return shape.again(clock.start())
        }
        (self.kind, self.sizes, self.button, home, self.area, self.rtl) = (kind, sizes, button, button, area, rtl)
        self.span = span ?? area.minX...max(area.minX, area.maxX)
        (steps, leaving, closesAt, then) = ([], nil, nil, nil)
        shape = GrowShape(sizes.look)
        shape.still = still
        #if os(tvOS)
        shape.lit = true
        #endif
        let page = self.page(nil), left = lay(page)
        let above = button.maxY + sizes.foot - area.minY, below = area.maxY - button.minY + sizes.foot
        let whole = sizes.pad * 2 + CGFloat(count) * sizes.pitch + button.height + sizes.foot
        let up = kind == .row || sizes.down ? whole > below && above > below : whole <= above || above >= below
        (open, alive) = (true, true)
        shape.open(button, round: min(round, button.height / 2), left: left, width: width, up: up, room: up ? above : below, rows: count, chosen: page.start,
                   plain: kind == .row, bare: page.items.isEmpty, now: clock.start())
        chosen = shape.chosen
    }

    func close() {
        guard open else { return }
        (open, closesAt) = (false, nil)
        shape.close(left: home.minX, width: home.width, now: clock.start())
    }

    /// Desaparece já (o que está por baixo mudou de sítio).
    func shut() {
        guard alive else { return }
        then = nil
        shape.shut()
        end()
    }

    /// Onde está o botão agora. Se foi a janela que mudou de tamanho, já não está onde estava: fecha-se.
    func moved(_ button: CGRect, in area: CGRect) {
        guard alive else { return }
        if abs(area.width - self.area.width) > 1 || abs(area.height - self.area.height) > 1 { return shut() }
        home = button
    }

    /// Onde está o que está escrito no botão.
    func wordLeft(_ openness: Double) -> CGFloat { home.minX + (button.minX - home.minX) * CGFloat(openness) }

    /// Num botão que é só um ícone, onde o título começa, a contar da ponta dele.
    var iconic: CGFloat { (button.width + sizes.icon) / 2 + sizes.beside }

    private func end() {
        let next = then
        (open, alive, steps, leaving, then) = (false, false, [], nil, nil)
        gone()
        next?()
    }

    private func tick(_ now: Double) -> Bool {
        shape.tick(now)
        if let at = closesAt, now >= at { close() }
        if leaving != nil {
            let f = shape.frame(now)
            if f.old <= 0, at != nil || f.title <= 0 { leaving = nil }
        }
        if !open, alive, shape.closed(now) {
            end()
            return false
        }
        return alive && (!shape.rests(now) || closesAt != nil)
    }

    // MARK: As linhas

    private var items: [PopItem] { page(at).items }

    /// O rato ou o dedo está na linha [row].
    func point(_ row: Int) {
        guard open, closesAt == nil, items.indices.contains(row), row != shape.chosen else { return }
        shape.choose(row, now: clock.start())
        chosen = row
    }

    /// Uma linha mais longe do botão, ou mais perto; antes da primeira é ele, e o menu recolhe-se (ou volta à página de antes).
    private func move(_ by: Int) {
        guard open, closesAt == nil else { return }
        let to = shape.chosen + by
        if to < 0 { back() } else { point(to) }
    }

    func pick(_ row: Int? = nil) {
        let items = self.items, row = row ?? shape.chosen
        guard open, closesAt == nil, items.indices.contains(row) else { return }
        let item = items[row], now = clock.start()
        shape.choose(row, now: now)
        chosen = row
        if let into = item.into {
            // (O nome desta linha passa a ser o título: não se apaga com as outras.)
            leave(but: row, now)
            steps.append((into, row))
            let next = page(into), left = lay(next)
            forward = true
            shape.turn(rows: count, row: next.current, into: true, depth: steps.count, bare: next.items.isEmpty, now: now)
            chosen = shape.chosen
            return shape.fit(left: left, width: width, rows: count, bare: next.items.isEmpty, now: now)
        }
        shape.press(now)
        switch item.after {
        case .close: closesAt = now + Self.soon
        case .then:
            closesAt = now + Self.soon
            then = item.act
            return
        case .show:
            shape.check(now)
            closesAt = now + Self.shown
        case .stay: if !item.on { shape.check(now) }
        }
        item.act()
    }

    /// Volta à página de antes; na primeira, recolhe-se.
    func back() {
        guard open else { return }
        guard let last = steps.last else { return close() }
        let now = clock.start()
        leave(but: nil, now)
        steps.removeLast()
        let page = self.page(at), left = lay(page)
        forward = false
        shape.turn(rows: count, row: last.row, into: false, depth: steps.count, bare: page.items.isEmpty, now: now)
        chosen = shape.chosen
        shape.fit(left: left, width: width, rows: count, bare: page.items.isEmpty, now: now)
    }

    private func leave(but row: Int?, _ now: Double) {
        let page = self.page(at), seen = shape.visible(now)
        leftTops = Dictionary(uniqueKeysWithValues: page.items.indices.filter { $0 != row && seen.contains($0) }.map { ($0, shape.rowTop($0, now)) })
        (leaving, leftWidth) = (page, width)
    }

    /// O que as linhas dizem mudou.
    func refit(_ page: PopPage) {
        guard open else { return }
        let left = lay(page)
        shape.fit(left: left, width: width, rows: count, bare: page.items.isEmpty, now: clock.start())
    }

    /// O teclado do ecrã tapa de [top] para baixo (nil: não está cá): a forma fica com o que sobra. Devolve quanto tem de subir, se o pé dela estava lá.
    func keyboard(_ top: CGFloat?) -> CGFloat {
        guard alive else { return 0 }
        let free = top.map { $0 - 8 } ?? .infinity, foot = button.maxY + sizes.foot, lift = shape.up ? max(0, foot - free) : 0
        shape.limit(shape.up ? foot - lift - area.minY : min(area.maxY, free) - button.minY + sizes.foot)
        refit(page(at))
        return lift
    }

    /// Mede a página, e diz onde a forma fica.
    private func lay(_ page: PopPage) -> CGFloat {
        let from = min(max(span.lowerBound, area.minX), button.minX), to = max(min(span.upperBound, area.maxX), button.maxX)
        let titled = kind == .icon && at == nil ? iconic + sizes.titleWidth(page) + sizes.side + sizes.inside : 0
        width = min(max(min(max(sizes.width(of: page), titled, sizes.narrow), sizes.wide), button.width), max(1, area.width))
        noteRows = page.note.map { sizes.lines($0, width: width) } ?? 0
        count = page.items.count + noteRows
        // (Ao meio do botão; num nome, as linhas alinhadas com o que ele diz, do lado por onde se começa a ler; um ícone fica por cima dos das linhas.)
        let out = kind == .icon ? max(sizes.side + sizes.inside + sizes.icon / 2 - button.width / 2, sizes.side) : sizes.side + sizes.inside
        var left = button.midX - width / 2
        if kind == .name || kind == .icon, button.width + 2 * out <= width { left = rtl ? button.maxX + out - width : button.minX - out }
        left = min(max(left, from), max(from, to - width))
        return min(left, max(area.minX, area.maxX - width))
    }

    /// Uma tecla, com ele aberto.
    func key(_ key: PopKey) {
        switch key {
        case .up: move(shape.up ? 1 : -1)
        case .down: move(shape.up ? -1 : 1)
        case .left, .right:
            let items = self.items
            if (key == .right) != rtl { if items.indices.contains(shape.chosen), items[shape.chosen].into != nil { pick() } } else if at != nil { back() }
        case .enter: pick()
        case .back: back()
        }
    }

    /// O dedo, ou a roda do rato, desliza as linhas. (Para cima é ver as que estão por baixo.) Devolve se elas andaram.
    func slide(_ by: CGFloat) -> Bool {
        guard open else { return false }
        let used = shape.up ? shape.slide(by) : -shape.slide(-by)
        if used != 0 { _ = clock.start() }
        return used != 0
    }
    #if !os(tvOS)
    @ObservationIgnored let finger = PopFinger()
    #endif
}

extension PopSizes {
    var look: GrowShape.Look { GrowShape.Look(pitch: pitch, pill: pill, side: side, pad: pad, foot: foot, round: round) }

    /// A largura que as linhas pedem.
    func width(of page: PopPage) -> CGFloat {
        // (A procurar, a largura não muda a cada letra.)
        guard page.items.count <= GrowMenu.many, page.field == nil else { return wide }
        var widest: CGFloat = 0
        for item in page.items {
            var one = GoatFont.width(item.title, size: text, weight: .semibold)
            if item.logo != nil { one += pill * PopLogo.wide + beside } else if item.icon != nil { one += icon + beside }
            // (Na linha os algarismos têm todos a largura do zero: "11:30" pedia menos do que ocupa, e cortava o nome.)
            if let shown = item.value { one += beside + GoatFont.width(String(shown.map { $0.isNumber ? "0" : $0 }), size: value, weight: .medium) }
            widest = max(widest, one)
        }
        // (O visto passa de uma linha para outra: o lugar dele conta em todas.)
        if page.items.contains(where: \.on) { widest += beside + icon }
        // (À justa, o SwiftUI corta o nome.)
        return (widest + 2 * (side + inside) + 4).rounded(.up)
    }

    func titleWidth(_ page: PopPage) -> CGFloat { (GoatFont.width(page.title, size: text, weight: .semibold) + 4).rounded(.up) }

    /// Quantas linhas uma frase ocupa, das de um menu com esta largura.
    func lines(_ note: String, width: CGFloat) -> Int {
        let room = max(1, width - 2 * (side + inside)), rows = (GoatFont.width(note, size: value, weight: .regular) * 1.08 / room).rounded(.up)
        return max(1, Int(((rows * value * 1.32 + 18) / pitch).rounded(.up)))
    }
}

/// O menu no ecrã, por cima de tudo o que está na mesma camada. [face]: o que está escrito no botão, tal e qual, numa cor.
struct GrowMenuLayer<Face: View>: View {
    let menu: GrowMenu
    /// Para os testes, com a linha em que se está (só na TV).
    var name = "menu"
    @ViewBuilder let face: (Color) -> Face

    var body: some View {
        if menu.alive {
            let page = menu.page(menu.at)
            ZStack(alignment: .topLeading) {
                // Um toque fora fecha-o.
                #if !os(tvOS)
                if menu.open { Color.clear.contentShape(Rectangle()).onTapGesture { menu.close() }.ignoresSafeArea().accessibilityHidden(true) }
                #endif
                Grown(menu: menu, page: page, face: face)
                #if os(tvOS)
                if menu.open { PopRemote(name: name, page: page, chosen: menu.chosen, fromHold: menu.kind == .row, key: menu.key) }
                #endif
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            #if os(iOS)
            .modifier(AboveKeyboard(menu: menu))
            #elseif os(tvOS)
            // (Na TV escreve-se no teclado do sistema.)
            .onChange(of: menu.at) { _, at in if menu.forward, let field = menu.page(at).field { TvKeyboard.shared.ask(field.text, done: field.write) } }
            #endif
            .onChange(of: page.facts) { menu.refit(menu.page(menu.at)) }
            .accessibilityElement(children: .contain)
            .accessibilityAddTraits(menu.open ? .isModal : [])
            .accessibilityAction(.escape) { menu.back() }
            // (Os sítios contam-se da esquerda, em todas as línguas.)
            .environment(\.layoutDirection, .leftToRight)
        }
    }
}

/// A forma e o que está escrito nela, num momento.
private struct Grown<Face: View>: View {
    let menu: GrowMenu
    let page: PopPage
    @ViewBuilder let face: (Color) -> Face

    var body: some View {
        let now = menu.clock.now, f = menu.shape.frame(now)
        PopBlack(box: f.box, round: f.round, edge: f.edge, seen: f.seen)
        PopInk(window: f.box, round: f.round, pill: f.pill, pillSeen: f.pillSeen) { color in
            GrowInk(menu: menu, page: page, f: f, now: now, color: color, face: face(color))
        }
        .opacity(f.seen)
        #if !os(tvOS)
        .modifier(PopSlides(on: menu.open && menu.shape.most > 0, box: f.box, finger: menu.finger, slide: menu.slide))
        #endif
    }
}

private struct GrowInk<Face: View>: View {
    let menu: GrowMenu
    let page: PopPage
    let f: GrowShape.Frame
    let now: Double
    let color: Color
    let face: Face

    /// O que se escreve em branco também se carrega; por baixo da pílula é só o desenho.
    private var live: Bool { color == .white && menu.open }

    var body: some View {
        let shape = menu.shape, sizes = menu.sizes, width = menu.width, x = menu.rtl ? f.box.maxX - width : f.box.minX
        ZStack(alignment: .topLeading) {
            // (Sendo muitas, só se escrevem as que se podem ver.)
            ForEach(page.items.indices.clamped(to: Range(shape.visible(now))).map { (at: $0, item: page.items[$0]) }, id: \.item.id) { i, item in
                let shown = shape.rowSeen(i, now)
                row(item, i, check: shape.checkScale(i, now), hit: live && shown > 0.3)
                    .modifier(PopPlace(x: x, y: shape.rowTop(i, now), width: width, height: sizes.pill, seen: shown, rtl: menu.rtl))
            }
            if let old = menu.leaving {
                ForEach(menu.leftTops.sorted { $0.key < $1.key }, id: \.key) { i, top in
                    if old.items.indices.contains(i) {
                        // (Com a largura que tinham: numa página mais estreita os nomes saltavam.)
                        PopRow(item: old.items[i], sizes: sizes, color: color)
                            .modifier(PopPlace(x: menu.rtl ? f.box.maxX - menu.leftWidth : f.box.minX, y: top, width: menu.leftWidth, height: sizes.pill, seen: f.old, rtl: menu.rtl))
                    }
                }
                .accessibilityHidden(true)
            }
            if let note = page.note {
                Text(note).font(.goat(size: sizes.value)).foregroundStyle(color.opacity(0.66)).fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, sizes.side + sizes.inside)
                    .modifier(PopPlace(x: x, y: shape.rowTop(page.items.count + (shape.up ? menu.noteRows - 1 : 0), now), width: width,
                                       height: CGFloat(menu.noteRows) * sizes.pitch, seen: shape.rowSeen(page.items.count, now), rtl: menu.rtl))
            }
            // O nome do botão, no pé; nas escolhas de uma linha, o título delas, que é ela. (Um campo onde se procura fica no lugar dele.)
            let first = menu.at == nil ? page.field : nil
            face
                .modifier(PopPlace(x: menu.wordLeft(f.openness), y: menu.button.minY, width: menu.button.width, height: menu.button.height,
                                   seen: f.word * (first == nil ? 1 : 1 - shape.headSeen(now)), rtl: menu.rtl))
                .accessibilityHidden(true)
            #if !os(tvOS)
            if let first, live {
                GrowField(menu: menu, field: first, back: nil)
                    .modifier(PopPlace(x: x, y: menu.button.midY - sizes.pill / 2, width: width, height: sizes.pill, seen: min(1, f.openness * 1.4), rtl: menu.rtl))
            }
            #endif
            if menu.kind == .icon, menu.at == nil {
                // (O título fica do lado do ícone onde há lugar: depois dele ou, com ele no fim da forma, antes.)
                let left = menu.wordLeft(f.openness), wide = sizes.titleWidth(page), after = left + menu.button.width / 2 < x + width / 2
                Text(page.title).font(.goat(size: sizes.text, weight: .semibold)).lineLimit(1).foregroundStyle(color)
                    .modifier(PopPlace(x: after ? left + menu.iconic : left + menu.button.width - menu.iconic - wide, y: menu.button.midY - sizes.pill / 2, width: wide, height: sizes.pill,
                                       seen: f.word * shape.headSeen(now), rtl: menu.rtl))
                    .accessibilityHidden(true)
            }
            // (Ao voltar atrás, o título de que se sai sobe para a linha dele; o da página que fica no pé, com umas dentro das outras, aparece lá parado.)
            if let titled = menu.forward ? (menu.at == nil ? nil : page) : menu.open ? menu.leaving : nil {
                title(titled, back: menu.forward)
                    .modifier(PopPlace(x: x, y: menu.button.midY - sizes.pill / 2 + f.titleShift, width: width, height: sizes.pill, seen: f.title, rtl: menu.rtl))
            }
            if let parked = menu.forward ? (menu.nested ? menu.leaving : nil) : (menu.at == nil ? nil : page) {
                title(parked, back: !menu.forward).modifier(PopPlace(x: x, y: menu.button.midY - sizes.pill / 2, width: width, height: sizes.pill, seen: f.foot, rtl: menu.rtl))
            }
        }
    }

    @ViewBuilder private func row(_ item: PopItem, _ i: Int, check: CGFloat, hit: Bool) -> some View {
        let row = PopRow(item: item, sizes: menu.sizes, color: color, check: item.on ? check : 1).frame(maxHeight: .infinity)
        #if os(tvOS)
        row.accessibilityHidden(true)
        #else
        if hit {
            Button { if menu.finger.tapped() { menu.pick(i) } } label: { row }
                // (A pílula só vai para a linha em que se toca: pousar o dedo pode ser só para deslizar.)
                .buttonStyle(PopTouch { menu.finger.down() })
                .onHover { if $0 { menu.point(i) } }
                .accessibilityLabel(item.spoken ?? item.title)
                .accessibilityValue(item.value ?? "")
                .accessibilityAddTraits(item.on ? .isSelected : [])
        } else {
            row.accessibilityHidden(true)
        }
        #endif
    }

    /// O título de umas escolhas, no pé: a linha de onde se entrou, com a seta de voltar antes dela. [back]: carrega-se nele para voltar.
    @ViewBuilder private func title(_ page: PopPage, back: Bool) -> some View {
        let sizes = menu.sizes
        let words = PopRow(item: PopItem(id: "title", title: page.title, icon: page.icon), sizes: sizes, color: color)
            .frame(maxHeight: .infinity)
            .overlay(alignment: .leading) {
                Image(systemName: "chevron.backward").font(.system(size: sizes.symbol * 0.8, weight: .bold)).foregroundStyle(color.opacity(0.62)).padding(.leading, sizes.side)
            }
        #if os(tvOS)
        words.accessibilityHidden(true)
        #else
        if live, back, let field = page.field {
            GrowField(menu: menu, field: field) { menu.back() }
        } else if live, back {
            Button { menu.back() } label: { words }.buttonStyle(PopTouch {}).accessibilityLabel(page.title).accessibilityAddTraits(.isHeader)
        } else {
            words.opacity(page.field == nil || !back ? 1 : 0).accessibilityHidden(true)
        }
        #endif
    }
}

#if !os(tvOS)
/// O campo da procura, no lugar do título da página: escreve-se logo nele.
private struct GrowField: View {
    let menu: GrowMenu
    let field: PopField
    /// A seta de voltar; nil, na primeira página: aí é uma lupa.
    let back: (() -> Void)?
    @State private var text = ""
    @FocusState private var writing: Bool

    var body: some View {
        let sizes = menu.sizes, side = sizes.pill * 0.7
        HStack(spacing: sizes.beside * 0.6) {
            if let back {
                Button(action: back) { Image(systemName: "chevron.backward").font(.system(size: sizes.symbol, weight: .bold)).foregroundStyle(Color.white.opacity(0.62)).frame(width: side, height: sizes.pill).contentShape(Rectangle()) }
                    .buttonStyle(.plain)
            } else {
                Image(systemName: "magnifyingglass").font(.system(size: sizes.symbol, weight: .semibold)).foregroundStyle(Color.white.opacity(0.62)).frame(width: side)
            }
            TextField("", text: $text, prompt: Text(field.prompt).foregroundStyle(Color.white.opacity(0.45)))
                .textFieldStyle(.plain).font(.goat(size: sizes.text, weight: .medium)).foregroundStyle(.white).focused($writing).autocorrectionDisabled()
                #if os(iOS)
                .textInputAutocapitalization(.never).submitLabel(.search)
                #endif
        }
        .padding(.leading, sizes.side).padding(.trailing, sizes.side + sizes.inside)
        .frame(maxHeight: .infinity)
        .background(Color.white.opacity(0.10), in: Capsule())
        .padding(.horizontal, sizes.side)
        .onAppear { text = field.text }
        // (Ainda a aparecer, num Mac o campo não aceita que se escreva nele: insiste-se.)
        .task {
            for wait in [0, 60, 150, 300] where field.now && !writing {
                try? await Task.sleep(for: .milliseconds(wait))
                if Task.isCancelled { return }
                writing = true
            }
        }
        .onChange(of: text) { _, now in
            field.write(now)
            // (O Enter escolhe a primeira do que se encontrou.)
            menu.point(0)
        }
        .onSubmit { if Desktop.on { menu.pick() } }
    }
}
#endif

#if os(iOS)
/// Com o teclado do ecrã por cima do pé da forma, ela sobe com ele.
private struct AboveKeyboard: ViewModifier {
    let menu: GrowMenu
    /// O cimo da camada, a contar do ecrã, e quanto ela subiu.
    @State private var top: CGFloat = 0
    @State private var lift: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .offset(y: -lift)
            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: { top = $0 }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { note in
                guard let keys = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
                let here = keys.minY < UIScreen.main.bounds.height - 1 && keys.height > 80
                withAnimation(.easeOut(duration: 0.25)) { lift = menu.keyboard(here ? keys.minY - top : nil) }
            }
    }
}
#endif
