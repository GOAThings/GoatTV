import Accessibility
import GoatCore
import SwiftUI

/// Um número que se mexe como uma mola, ou em linha: sabe-se onde está a qualquer hora, e muda de destino a meio sem dar um salto.
private struct Moving {
    private(set) var to: Double
    private var from: Double
    private var speed = 0.0
    private var start = -Double.infinity
    /// nil: em linha, durante [length].
    private var spring: Spring?
    private var length = 0.0

    init(_ value: Double) {
        to = value
        from = value
    }

    /// A que horas pára.
    var end: Double { start + length }

    func value(_ now: Double) -> Double {
        let t = now - start
        if t >= length { return to }
        if t <= 0 { return from }
        if let spring { return from + spring.value(target: to - from, initialVelocity: speed, time: t) }
        let x = t / length
        return from + (to - from) * x * x * (3 - 2 * x)
    }

    private func velocity(_ now: Double) -> Double {
        let t = now - start
        guard let spring, t > 0, t < length else { return 0 }
        return spring.velocity(target: to - from, initialVelocity: speed, time: t)
    }

    /// Como as molas do telemóvel: quanto demora a responder e quanto ressalta (1 = nada).
    mutating func go(_ target: Double, _ response: Double, _ damping: Double, after: Double = 0, now: Double) {
        let next = Spring(response: response, dampingRatio: damping)
        let was = value(now), moving = after > 0 ? 0 : velocity(now)
        from = was
        speed = moving
        to = target
        start = now + after
        spring = next
        length = min(next.settlingDuration, 2)
    }

    mutating func ease(_ target: Double, _ duration: Double, after: Double = 0, now: Double) {
        from = value(now)
        to = target
        start = now + after
        spring = nil
        length = duration
    }

    mutating func snap(_ value: Double) { self = Moving(value) }
}

/// A hora dos movimentos da ilha.
private enum IslandTime {
    #if DEBUG
    /// ("-IslandSlow 6": seis vezes mais devagar, para um filme num Mac que não desenha todas as imagens; depois acelera-se.)
    static let slow = max(1, UserDefaults.standard.double(forKey: "IslandSlow"))
    #else
    static let slow = 1.0
    #endif

    static func of(_ date: Date) -> Double { date.timeIntervalSinceReferenceDate / slow }
}

/// Onde está cada coisa da ilha num momento.
private struct IslandPlace: Equatable {
    var main = CGRect.zero
    var radius: CGFloat = 0
    /// As pequenas, da mais perto da grande para a mais longe, e quanto se vê delas.
    var small: [CGRect] = []
    var seen = 0.0
    /// Quanto a primeira pequena já saiu da grande, e o que ainda as liga.
    var out = 0.0
    var stick = 0.0
    /// O cimo dela: mais abaixo, quando desce para o meio da imagem.
    var top: CGFloat = 0
    /// Quanto se vê de tudo (com "reduzir movimento", em vez de se mexer).
    var alpha = 0.0

    /// Do outro lado de [middle] (em árabe as pequenas ficam à esquerda).
    mutating func flip(around middle: Double) {
        func turned(_ r: CGRect) -> CGRect { CGRect(x: 2 * middle - r.maxX, y: r.minY, width: r.width, height: r.height) }
        main = turned(main)
        small = small.map(turned)
    }
}

/// Como a ilha se põe em cada aparelho. Os números do desenho dela são os da TV; [size] passa-os para os daqui.
struct IslandFit: Equatable {
    var size: CGFloat = 1
    /// A distância ao cimo do ecrã, e a que fica sempre dos lados.
    var top: CGFloat = 48
    var side: CGFloat = 48
    /// A maior largura de uma linha, e a de um cartão, já com o tamanho daqui (como as outras distâncias e o botão).
    var line: CGFloat = 1120
    var card: CGFloat = 840
    /// A altura de um botão.
    var button: CGFloat = 66
    /// A largura do ecrã: as pequenas só ficam ao lado da grande se lá couberem.
    var screen: CGFloat = 1920
    /// A altura do ecrã.
    var tall: CGFloat = 1080
    /// Sem comando: os botões carregam-se com o dedo ou o rato, e nada tem o foco.
    var touch = false
    /// A ilha verdadeira de um iPhone ao alto, no ecrã: a nossa sai de trás dela, diz as coisas à volta da câmara, e volta para lá. nil: não há.
    var camera: CGRect?
    /// Com uma câmara, onde ficam as pequenas: por baixo das horas, para não as taparem o tempo todo.
    var below: CGFloat = 0

    /// Um número da TV, aqui.
    func callAsFunction(_ number: CGFloat) -> CGFloat { number * size }
    /// O tamanho de uma letra: à volta da câmara há lugar para ela ser como as do sistema.
    func say(_ number: CGFloat) -> CGFloat { number * size * (camera == nil ? 1 : 1.25) }
}

private struct IslandFitKey: EnvironmentKey {
    static let defaultValue = IslandFit()
}

extension EnvironmentValues {
    var islandFit: IslandFit {
        get { self[IslandFitKey.self] }
        set { self[IslandFitKey.self] = newValue }
    }
}

/// Os poucos números que se mexem: a forma principal, o ponto, quanto a pequena já saiu dela e o pescoço (os mesmos do Android).
private struct IslandMotion {
    /// Para onde a ilha vai: a forma principal, e se há pequenas.
    struct Goal: Equatable {
        var width: CGFloat = 0
        var height: CGFloat = 0
        var radius: CGFloat = 0
        var big = false
        var pills = false
        /// Quanto desce do sítio dela.
        var down: CGFloat = 0

        /// Nada para mostrar.
        static let empty = Goal()
    }

    /// As medidas deste aparelho.
    var fit = IslandFit()
    var line: CGFloat { fit(112) }
    var small: CGFloat { fit(60) }
    private var dot: Double { Double(fit(66)) }
    private var gap: Double { Double(fit(18)) }

    private var w = Moving(0), h = Moving(0), r = Moving(0), d = Moving(0)
    /// O ponto a aparecer e a desaparecer.
    private var scale = Moving(0)
    /// Quanto a primeira pequena já saiu da grande: 0 está lá dentro, 1 ao lado.
    private var side = Moving(0)
    /// O que as liga enquanto estão perto: aperta e larga.
    private var hold = Moving(0), release = Moving(1)
    /// Quando abanou a cabeça (um PIN que não serve).
    private var shook = -Double.infinity
    /// Quanto se vê das pequenas, e de tudo.
    private var seen = Moving(0), fade = Moving(1)
    /// Onde fica o meio dela; nil: ainda não se disse (o do ecrã).
    private var centre: Moving?
    private(set) var goal = Goal.empty
    /// A maior altura desde que esteve parada: é o que se desenha.
    private(set) var reach: CGFloat = 0

    /// A que horas tudo pára.
    var end: Double { max(([w, h, r, d, scale, side, hold, release, seen, fade] + [centre].compactMap { $0 }).map(\.end).max() ?? 0, shook + PinKeys.shakes) }

    /// Está no meio da imagem, ou a caminho: pode ocupar o ecrã todo.
    func deep(_ now: Double) -> Bool { goal.down > 0 || d.value(now) > 0.5 }

    /// O meio dela passa para [x]: à vista, a deslizar com a imagem por cima de que está.
    mutating func centre(on x: Double, now: Double, still: Bool) {
        guard var moving = centre else { return centre = Moving(x) }
        if still || goal == .empty { moving.snap(x) } else { moving.ease(x, 0.38, now: now) }
        centre = moving
    }

    mutating func shake(_ now: Double) { shook = now }

    /// Tudo parou.
    mutating func rest() { reach = goal.height }

    /// Já está em [next], sem se mexer: a forma que veio de uma lista é que faz o caminho.
    mutating func settle(_ next: Goal) {
        goal = next
        reach = max(reach, next.height)
        w.snap(Double(next.width))
        h.snap(Double(next.height))
        r.snap(Double(next.radius))
        d.snap(Double(next.down))
        scale.snap(1)
        fade.snap(1)
        side.snap(next.pills ? 1 : 0)
        seen.snap(next.pills ? 1 : 0)
        hold.snap(0)
    }

    mutating func go(_ next: Goal, _ spring: IslandSpring? = nil, now: Double, still: Bool) {
        let from = goal
        guard next != from else { return }
        goal = next
        reach = max(reach, next.height)
        if still {
            appear(from, next, now)
        } else if next == Goal.empty {
            close(now)
        } else if from == Goal.empty {
            open(next, spring, now)
        } else {
            change(from, next, spring, now)
        }
    }

    /// Um ponto cresce, e abre-se.
    private mutating func open(_ next: Goal, _ spring: IslandSpring?, _ now: Double) {
        if scale.value(now) < 0.05 || fade.value(now) < 0.05 {
            if let camera = fit.camera {
                // Está atrás da verdadeira, e é do tamanho dela: só tem de crescer.
                w.snap(Double(camera.width))
                h.snap(Double(camera.height))
                r.snap(Double(camera.height / 2))
                scale.snap(1)
            } else {
                w.snap(dot)
                h.snap(min(dot, Double(next.height)))
                r.snap(fit(Corners.player.islandDot))
                scale.snap(0)
            }
            side.snap(0)
            seen.snap(0)
            hold.snap(0)
            d.snap(0)
            fade.snap(1)
        }
        if fit.camera != nil { fade.snap(1) }
        scale.go(1, 0.26, 0.8, now: now)
        let response = spring?.response ?? 0.5, damping = spring?.damping ?? 0.7
        w.go(next.width, response, damping, after: 0.05, now: now)
        r.go(next.radius, response, damping, after: 0.05, now: now)
        h.go(next.height, spring?.response ?? 0.42, spring?.damping ?? 0.8, after: 0.03, now: now)
        d.go(next.down, response, max(damping, 0.8), after: 0.03, now: now)
        // A pequena sai quando a grande já abriu, e só diz alguma coisa cá fora.
        if next.pills { seen.ease(1, 0.24, after: next.big ? 0.44 : 0.12, now: now) }
        if next.big, next.pills { out(now, after: 0.28) }
    }

    /// De uma coisa à outra, sem fechar.
    private mutating func change(_ from: Goal, _ next: Goal, _ spring: IslandSpring?, _ now: Double) {
        let grows = next.width > from.width || next.height > from.height
        let response = spring?.response ?? (grows ? 0.52 : 0.44), damping = spring?.damping ?? (next.width > from.width ? 0.72 : 0.86)
        scale.go(1, 0.26, 0.8, now: now)
        w.go(next.width, response, damping, now: now)
        h.go(next.height, response, damping, now: now)
        r.go(next.radius, response, damping, now: now)
        d.go(next.down, response, max(damping, 0.8), now: now)
        let beside = next.big && next.pills
        if beside, side.to < 1 { out(now) }
        if !beside, side.to > 0 {
            glue(now, after: 0)
            side.go(0, 0.42, 0.95, now: now)
        }
        // (A pequena que já se via vem com a grande; a que aparece agora espera que ela mude.)
        if next.pills, seen.to < 1 { seen.ease(1, 0.28, after: from.pills ? 0 : 0.12, now: now) }
        if !next.pills { seen.ease(0, 0.15, now: now) }
    }

    private mutating func out(_ now: Double, after: Double = 0) {
        glue(now, after: after)
        side.go(1, 0.56, 0.74, after: after, now: now)
    }

    private mutating func glue(_ now: Double, after: Double) {
        hold.snap(0)
        release.snap(1)
        hold.ease(1, 0.05, after: after, now: now)
        release.ease(0, 0.34, after: after + 0.38, now: now)
    }

    /// Volta ao ponto, e o ponto desaparece.
    private mutating func close(_ now: Double) {
        if let camera = fit.camera {
            // Volta para trás da verdadeira, e só lá é que desaparece.
            w.go(Double(camera.width), 0.36, 1, now: now)
            h.go(Double(camera.height), 0.36, 1, now: now)
            r.go(Double(camera.height / 2), 0.36, 1, now: now)
            d.go(0, 0.36, 1, now: now)
            side.go(0, 0.36, 1, now: now)
            seen.ease(0, 0.15, now: now)
            return fade.ease(0, 0.08, after: 0.4, now: now)
        }
        w.go(dot, 0.36, 1, now: now)
        h.go(min(dot, h.value(now)), 0.36, 1, now: now)
        r.go(fit(Corners.player.islandDot), 0.36, 1, now: now)
        side.go(0, 0.36, 1, now: now)
        seen.ease(0, 0.15, now: now)
        scale.ease(0, 0.15, after: 0.15, now: now)
    }

    /// Com "reduzir movimento" nada se mexe: aparece e desaparece.
    private mutating func appear(_ from: Goal, _ next: Goal, _ now: Double) {
        guard next != Goal.empty else { return fade.ease(0, 0.2, now: now) }
        w.snap(next.width)
        h.snap(next.height)
        r.snap(next.radius)
        d.snap(next.down)
        scale.snap(1)
        side.snap(next.big && next.pills ? 1 : 0)
        seen.snap(next.pills ? 1 : 0)
        hold.snap(0)
        if from == Goal.empty, fade.value(now) > 0.95 { fade.snap(0) }
        fade.ease(1, 0.2, now: now)
    }

    /// Onde está cada coisa às [now], num ecrã com [width]; [pills]: a largura de cada pequena; [mirrored]: em árabe, elas ficam do outro lado.
    func place(_ now: Double, width: Double, pills: [Double], mirrored: Bool) -> IslandPlace {
        let size = scale.value(now)
        var place = IslandPlace()
        guard size > 0.01 else { return place }
        let mainW = max(2, w.value(now)), mainH = max(2, h.value(now)), out = side.value(now)
        let shown = min(1, max(0, seen.value(now)))
        let top = Double(fit.top) + d.value(now), line = Double(self.line), small = Double(self.small), edge = Double(fit.side)
        var total = mainW
        for (i, pill) in pills.enumerated() { total += (gap + pill) * (i == 0 ? out : shown) }
        // Por cima da imagem, sem nunca sair do ecrã.
        let half = total / 2, middle = min(max(centre?.value(now) ?? width / 2, half + edge), max(half + edge, width - half - edge))
        let left = middle - half + Double(PinKeys.shake(now - shook) * fit(44))
        place.top = CGFloat(top)
        // O ponto a aparecer (e a desaparecer) cresce do meio dele.
        place.main = CGRect(x: left + mainW * (1 - size) / 2, y: top + mainH * (1 - size) / 2, width: mainW * size, height: mainH * size)
        place.radius = CGFloat(min(r.value(now), mainH / 2) * size)
        let y = top + max(0, (min(mainH, line) - small) / 2)
        var x = left + mainW
        for (i, pill) in pills.enumerated() {
            if i == 0 {
                let inside = left + (mainW - pill) / 2
                place.small.append(CGRect(x: inside + (left + mainW + gap - inside) * out, y: y, width: pill, height: small))
                x += (gap + pill) * out
            } else {
                place.small.append(CGRect(x: x + gap * shown, y: y, width: pill, height: small))
                x += (gap + pill) * shown
            }
        }
        place.seen = shown
        place.out = out
        place.stick = hold.value(now) * release.value(now)
        place.alpha = min(1, max(0, fade.value(now)))
        if mirrored { place.flip(around: middle) }
        return place
    }
}

/// A ilha, por cima de tudo: em cima ao meio, sempre preta. Sai de um ponto, abre-se à medida do que tem para dizer, passa de uma coisa à
/// outra sem fechar, e volta ao ponto. As pequenas saem de dentro dela, ligadas por um pescoço enquanto estão perto.
struct IslandView: View {
    /// Uma coisa em grande, a entrar, à vista ou a sair.
    private struct Slot: Identifiable {
        let id: Int
        var part: IslandPart
        private(set) var size = CGSize.zero
        /// Já à vista, mudou de largura: até a forma lá chegar, fica encostado ao princípio dela (e não ao meio), para o que já lá estava não dar um salto.
        private var changed = false
        var leaving = false
        var alpha = Moving(0), grown = Moving(0), pop = Moving(0)

        var end: Double { max(alpha.end, grown.end, pop.end) }

        init(id: Int, part: IslandPart) {
            self.id = id
            self.part = part
        }

        mutating func measured(_ now: CGSize, at clock: Double) {
            if size != .zero, now.width != size.width, alpha.value(clock) > 0.5 { changed = true }
            size = now
        }

        /// Quanto está para o lado do meio da forma, que tem agora [wide] de largura.
        func aside(_ wide: CGFloat) -> CGFloat { changed && !leaving ? (size.width - wide) / 2 : 0 }

        /// E quanto o que está na outra ponta (o anel, o sinal) anda para ficar sempre encostado a ela.
        func pull(_ wide: CGFloat) -> CGFloat { changed && !leaving ? wide - size.width : 0 }
    }

    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.islandFit) private var fit
    @Environment(\.layoutDirection) private var direction
    @State private var motion = IslandMotion()
    /// A grande e, enquanto saem, as anteriores.
    @State private var slots: [Slot] = []
    /// As pequenas que se desenham (também enquanto se apagam) e a largura de cada uma.
    @State private var pills: [IslandSmall] = []
    @State private var widths: [String: CGFloat] = [:]
    /// Nada se mexe: não se volta a desenhar.
    @State private var settled = true
    @State private var turn = 0
    /// Uma forma que vem a voar de uma lista de canais, e o ecrã para onde vai.
    @State private var flight: IslandFlight?
    @State private var screen = CGSize(width: 1920, height: 1080)

    /// Onde fica o meio do logótipo na linha da ilha, e a largura dele.
    private static let logoX: CGFloat = 74, logoWidth: CGFloat = 112

    private static var clock: Double { IslandTime.of(.now) }

    var body: some View {
        let host = model.island, card = host.big?.part.card, panel = host.big?.part.panel, tap = host.big?.part.tap
        GeometryReader { geo in
            TimelineView(.animation(paused: settled)) { timeline in
                drawing(geo.size.width, now: settled ? Double.infinity : IslandTime.of(timeline.date))
            }
            .onChange(of: geo.size, initial: true) { _, size in
                screen = size
                aim()
            }
            .onChange(of: host.middle ?? geo.size.width / 2, initial: true) { _, x in
                motion.centre(on: Double(x), now: Self.clock, still: still)
                wake()
            }
        }
        // (As contas são a partir da esquerda, em todas as línguas.)
        .environment(\.layoutDirection, .leftToRight)
        .background { if fit.touch, let card, card.modal { Behind(shade: 0.4, onBack: card.onBack) } }
        .background {
            ZStack { if let panel, let shade = panel.shade { Behind(shade: shade, onBack: { panel.onBack?() }) } }
                .animation(.easeOut(duration: 0.3), value: panel?.shade)
        }
        .ignoresSafeArea()
        // (Na TV as teclas passam pelo leitor, ver IslandHost.hasKeys.)
        .allowsHitTesting(fit.touch && (card != nil || panel?.keys != nil || tap != nil))
        .onChange(of: host.big, initial: true) { _, big in follow(big) }
        .onChange(of: host.pills, initial: true) { _, now in
            if !now.isEmpty { pills = now }
            aim()
        }
        .onChange(of: fit) { aim() }
        .onChange(of: fit.camera != nil, initial: true) { _, on in host.set(roof: on) }
        .onChange(of: host.deep) { aim() }
        .onChange(of: host.shakes) {
            if !still { motion.shake(Self.clock) }
            wake()
        }
        // Com um canal a vir de uma lista, a ilha espera por ele em vez de se abrir.
        .onChange(of: host.expecting) { _, expecting in if !expecting, host.arrival == nil { aim() } }
        .onChange(of: host.arrivals) { _, _ in land() }
    }

    /// A forma de uma lista chegou: voa de onde estava para o sítio da ilha, e passa a ser ela.
    private func land() {
        guard let shape = model.island.arrival else { return }
        let now = Self.clock
        let goal = wanted ?? IslandMotion.Goal(width: fit(460), height: motion.line, radius: fit(Corners.player.island), big: true, pills: !model.island.pills.isEmpty)
        let flying = IslandFlight(left: Double(shape.frame.minX), top: Double(shape.frame.minY), width: Double(shape.frame.width), height: Double(shape.frame.height), now: now)
        flying.go(centreX: middle, top: Double(fit.top), width: Double(goal.width), height: Double(goal.height), now: now)
        motion.settle(goal)
        flight = flying
        wake()
        Task { @MainActor in
            while !flying.landed(Self.clock) { try? await Task.sleep(for: .milliseconds(16)) }
            // Daqui em diante as palavras são as da ilha, já à vista de todo.
            if let i = slots.lastIndex(where: { !$0.leaving }) {
                slots[i].alpha.snap(1)
                slots[i].grown.snap(1)
            }
            flight = nil
            model.island.landed()
            aim()
        }
    }

    /// Para onde uma forma voa: o meio da ilha.
    private var middle: Double { Double(model.island.middle ?? screen.width / 2) }

    /// Só a faixa de cima do ecrã, até onde a ilha chega.
    private func drawing(_ width: CGFloat, now: Double) -> some View {
        let sizes = pills.map { Double(widths[$0.key] ?? 0) }, mirrored = direction == .rightToLeft
        var place = motion.place(now, width: Double(width), pills: sizes, mirrored: mirrored)
        let shape = flight == nil ? nil : model.island.arrival
        if let flight, let shape {
            let w = flight.width(now), h = flight.height(now)
            place.main = CGRect(x: flight.centreX(now) - w / 2, y: flight.centreY(now) - h / 2, width: w, height: h)
            place.radius = min(CGFloat(flight.travel(Double(shape.radius), Double(motion.goal.radius), now)), CGFloat(h) / 2)
        }
        return ZStack(alignment: .topLeading) {
            if place.main.width > 0 { IslandForm(place: place, fit: fit) }
            ZStack(alignment: .topLeading) {
                ForEach(slots) { bigView($0, place, now) }
            }
            .frame(width: width, alignment: .topLeading)
            .frame(maxHeight: .infinity, alignment: .topLeading)
            // O que diz só se vê dentro dela.
            .clipShape(IslandWindow(place: place))
            if let flight, let shape, let tile = shape.tile { traveller(tile, shape, flight, place, now) }
            ForEach(Array(pills.enumerated()), id: \.element.key) { i, small in
                let at = place.small.indices.contains(i) ? place.small[i].origin : CGPoint.zero
                IslandSmallText(small: small)
                    .environment(\.layoutDirection, direction)
                    .fixedSize()
                    .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in
                        widths[small.key] = width
                        aim()
                    }
                    .opacity(place.seen)
                    .offset(x: at.x, y: at.y)
            }
        }
        // (A voar, pelo ecrã todo.)
        .frame(width: width, height: flight == nil && !motion.deep(now) ? fit.top + max(motion.reach, motion.line) + fit(72) : screen.height, alignment: .topLeading)
        .opacity(place.alpha)
        // (Só o cartão recebe os toques, ver IslandHost.catches: desde que aparece, no sítio onde vai ficar.)
        .onChange(of: motion.place(.infinity, width: Double(width), pills: sizes, mirrored: mirrored).main) { _, now in model.island.set(frame: now) }
    }

    /// O logótipo que vem com a forma, do sítio que tinha na lista até ao que tem no que a ilha diz.
    private func traveller(_ tile: ListPicture, _ shape: IslandArrival, _ flight: IslandFlight, _ place: IslandPlace, _ now: Double) -> some View {
        let x = CGFloat(flight.travel(Double(shape.tileX), Double(Self.logoX), now)), width = CGFloat(flight.travel(Double(shape.tileWidth), Double(Self.logoWidth), now))
        let scale = width / tile.size.width, pad = 2 * ListPicture.pad
        return Image(decorative: tile.image, scale: 1)
            .resizable()
            .frame(width: (tile.size.width + pad) * scale, height: (tile.size.height + pad) * scale)
            .position(x: direction == .rightToLeft ? place.main.maxX - x : place.main.minX + x, y: place.main.midY)
    }

    private func bigView(_ slot: Slot, _ place: IslandPlace, _ now: Double) -> some View {
        // A voar, as palavras só se veem a meio do caminho, e vão com a forma.
        let said = flight.map { $0.words(now) }, alpha = said.map { slot.leaving ? 0 : $0 } ?? min(1, max(0, slot.alpha.value(now)))
        let grown = said.map { 1.10 - 0.10 * $0 } ?? 0.84 + 0.16 * slot.grown.value(now)
        return IslandBig(part: slot.part, pop: slot.pop.value(now), chosen: model.island.hasKeys && !slot.leaving ? model.island.choice : nil, flying: flight != nil, pull: fit.camera == nil ? slot.pull(place.main.width) : 0,
                         place: { if !slot.leaving { model.island.place($0, $1) } })
            .environment(\.layoutDirection, direction)
            .fixedSize()
            .onGeometryChange(for: CGSize.self) { $0.size } action: { size in
                guard let i = slots.firstIndex(where: { $0.id == slot.id }) else { return }
                slots[i].measured(size, at: Self.clock)
                aim()
            }
            .scaleEffect(CGFloat(grown), anchor: UnitPoint(x: 0.5, y: 0.4))
            .blur(radius: still || flight != nil ? 0 : fit(CGFloat((1 - alpha) * 18)))
            .opacity(alpha)
            .offset(x: place.main.midX - slot.size.width / 2 + (fit.camera == nil ? slot.aside(place.main.width) * (direction == .rightToLeft ? -1 : 1) : 0), y: flight == nil ? place.top : place.main.midY - slot.size.height / 2)
    }

    /// A grande mudou: a mesma muda no sítio; outra entra enquanto esta sai.
    private func follow(_ big: IslandHost.Big?) {
        let now = Self.clock
        if let i = slots.lastIndex(where: { !$0.leaving }) {
            if let big, slots[i].id == big.id {
                let before = slots[i].part.end
                slots[i].part = big.part
                // O anel que passa ao visto: o sinal salta outra vez.
                if case .mark = big.part.end, before != big.part.end { pop(&slots[i], after: 0, now) }
                return wake()
            }
            slots[i].leaving = true
            slots[i].alpha.ease(0, 0.15, now: now)
            if !still { slots[i].grown.ease(0.25, 0.15, now: now) }
        }
        if let big {
            var slot = Slot(id: big.id, part: big.part)
            slot.alpha.ease(1, 0.24, after: 0.12, now: now)
            if still { slot.grown.snap(1) } else { slot.grown.go(1, 0.46, 0.8, after: 0.06, now: now) }
            pop(&slot, after: 0.26, now)
            slots.append(slot)
            AccessibilityNotification.Announcement([big.part.title, big.part.sub, big.part.card?.text, big.part.card?.buttons.first?.label]
                .compactMap { $0 }.joined(separator: ". ")).post()
        }
        aim()
    }

    /// O sinal salta para o lugar.
    private func pop(_ slot: inout Slot, after: Double, _ now: Double) {
        slot.pop.snap(still ? 1 : 0)
        if !still { slot.pop.go(1, 0.5, 0.46, after: after, now: now) }
    }

    /// Diz à forma para onde ir, quando já se sabe o tamanho do que ela vai dizer.
    private func aim() {
        motion.fit = fit
        guard !model.island.expecting else { return }
        guard let goal = wanted else { return wake() }
        // A meio do voo muda-lhe o destino, sem um salto.
        if let flight, goal != IslandMotion.Goal.empty {
            flight.go(centreX: middle, top: Double(fit.top), width: Double(goal.width), height: Double(goal.height), now: Self.clock)
            motion.settle(goal)
        } else if flight == nil {
            motion.go(goal, slots.last { !$0.leaving }?.part.spring, now: Self.clock, still: still)
        }
        wake()
    }

    /// A forma que o que há para dizer pede; nil: ainda não se sabe o tamanho dele.
    private var wanted: IslandMotion.Goal? {
        let beside = !model.island.pills.isEmpty
        if let slot = slots.last(where: { !$0.leaving }) {
            guard slot.size != .zero else { return nil }
            // Num telemóvel ao alto não há lugar para elas ao lado de um cartão: voltam quando ele sair.
            let whole = pills.reduce(slot.size.width) { $0 + fit(18) + (widths[$1.key] ?? 0) }
            let panel = slot.part.panel
            var radius = fit(panel?.round ?? (slot.part.card == nil ? Corners.player.island : Corners.player.islandCard))
            if let camera = fit.camera {
                // (Os cantos seguem os do ecrã. As pequenas voltam quando ela sair, para o sítio delas.)
                if panel?.middle != true { radius = slot.part.card == nil && panel == nil ? 38 : 44 }
                return IslandMotion.Goal(width: slot.size.width, height: slot.size.height, radius: radius, big: true, pills: false,
                                         down: panel?.middle == true ? max(down(slot.size.height), camera.height + 14) : 0)
            }
            return IslandMotion.Goal(width: slot.size.width, height: slot.size.height, radius: radius, big: true, pills: beside && whole <= fit.screen - 2 * fit.side,
                                     down: panel?.middle == true ? down(slot.size.height) : 0)
        }
        guard beside, let first = pills.first else { return IslandMotion.Goal.empty }
        guard let width = widths[first.key] else { return nil }
        return IslandMotion.Goal(width: width, height: motion.small, radius: fit(Corners.player.islandSmall), big: false, pills: true, down: fit.camera == nil ? 0 : fit.below - fit.top)
    }

    /// Quanto desce uma coisa com a altura [high], para ficar ao meio da imagem sem sair do ecrã.
    private func down(_ high: CGFloat) -> CGFloat {
        let middle = model.island.deep ?? screen.height / 2
        return max(0, min(middle - high / 2 - fit.top, screen.height - high - 2 * fit.top))
    }

    /// Desenha-se a cada frame até tudo parar; depois arruma-se o que já saiu.
    private func wake() {
        turn += 1
        settled = false
        let mine = turn
        Task { @MainActor in
            let end = max(motion.end, slots.map(\.end).max() ?? 0)
            try? await Task.sleep(for: .seconds(min(3, max(0.05, end - Self.clock + 0.05)) * IslandTime.slow))
            while flight != nil { try? await Task.sleep(for: .milliseconds(50)) }
            guard mine == turn else { return }
            slots.removeAll(where: \.leaving)
            if model.island.pills.isEmpty { pills = [] }
            motion.rest()
            settled = true
        }
    }
}

/// O que precisa de resposta escurece o resto; tocar aí é a resposta de ficar como está.
private struct Behind: View {
    let shade: Double
    let onBack: () -> Void

    var body: some View {
        Color.black.opacity(shade).contentShape(Rectangle()).onTapGesture(perform: onBack).transition(.opacity).accessibilityHidden(true)
    }
}

/// O que se vê do que a ilha diz: a forma principal.
private struct IslandWindow: Shape {
    let place: IslandPlace

    func path(in rect: CGRect) -> Path { Path(roundedRect: place.main, cornerRadius: place.radius, style: .continuous) }
}

/// A forma preta: a principal, as pequenas e o pescoço entre elas, com uma sombra suave e um fio claro à volta.
private struct IslandForm: View {
    let place: IslandPlace
    let fit: IslandFit

    var body: some View {
        Canvas { context, _ in
            let main = Path(roundedRect: place.main, cornerRadius: place.radius, style: .continuous)
            // A primeira é o resto da grande de onde saiu; as outras aparecem ao lado dela.
            var small: [(path: Path, alpha: Double)] = []
            for (i, rect) in place.small.enumerated() {
                let alpha: Double = i == 0 ? (place.out > 0.01 ? 1 : 0) : place.seen
                if alpha > 0 { small.append((path: Path(roundedRect: rect, cornerRadius: fit(Corners.player.islandSmall), style: .continuous), alpha: alpha)) }
            }
            // (Atrás da câmara não se vê: a sombra e o fio aparecem à medida que sai de lá.)
            let away = fit.camera.map { Double(min(1, max(0, max(place.main.height - $0.height, place.main.minY - $0.minY) / 24))) } ?? 1
            context.drawLayer { layer in
                layer.addFilter(.shadow(color: .black.opacity(0.5 * away), radius: fit(22), y: fit(10)))
                layer.fill(main, with: .color(.black))
                for one in small { layer.fill(one.path, with: .color(.black.opacity(one.alpha))) }
                if let neck { layer.fill(neck, with: .color(.black)) }
            }
            let line = 0.1 * away * (1 - min(1, max(0, place.stick))), width = max(1, fit(2))
            context.stroke(main, with: .color(.white.opacity(line)), lineWidth: width)
            for one in small { context.stroke(one.path, with: .color(.white.opacity(line * one.alpha)), lineWidth: width) }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private var neck: Path? {
        guard place.stick > 0.01, let small = place.small.first else { return nil }
        let r1 = min(place.main.height, fit(112)) / 2, r2 = small.height / 2, right = small.midX > place.main.midX
        let a = CGPoint(x: right ? place.main.maxX - r1 : place.main.minX + r1, y: place.main.minY + r1)
        let b = CGPoint(x: right ? small.minX + r2 : small.maxX - r2, y: small.midY)
        // Ainda dentro da grande, não há o que ligar.
        guard right ? b.x > a.x : b.x < a.x else { return nil }
        let p = IslandRule.neck(from: a, radius: r1, to: b, radius: r2, stick: place.stick)
        guard p.count == 8 else { return nil }
        return Path { path in
            path.move(to: p[0])
            path.addCurve(to: p[3], control1: p[1], control2: p[2])
            path.addLine(to: p[4])
            path.addCurve(to: p[7], control1: p[5], control2: p[6])
            path.closeSubpath()
        }
    }
}

/// Uma linha da ilha: o canal ou o símbolo, o texto (duas linhas), e o anel ou o sinal. [pop]: quanto do sinal já saltou.
struct IslandLine: View {
    @Environment(AppModel.self) private var model
    @Environment(\.islandFit) private var fit
    let part: IslandPart
    var pop = 1.0
    /// A forma ainda vem a voar de uma lista: o logótipo vai com ela, e aqui não se vê.
    var flying = false
    /// Quanto o anel ou o sinal anda para ficar encostado à ponta da forma, enquanto ela muda de largura.
    var pull: CGFloat = 0
    /// A cor da segunda linha (um PIN certo ou errado), e quantas ela pode ocupar.
    var tint: Color?
    var lines = 1

    static let dim = Color.white.opacity(0.62)

    private var channel: Channel? { model.prefs.showLogos ? part.channel : nil }

    // As larguras de uma linha, da ponta esquerda para a direita, nos números da TV.
    private var before: CGFloat { channel != nil ? 18 : 24 }
    private var after: CGFloat { part.end == nil ? 52 : 28 }
    /// O que sobra para o texto numa linha com a maior largura.
    private var room: CGFloat {
        let mark: CGFloat = channel != nil ? 112 + 26 : (part.digits != nil ? 130 : (part.icon != nil ? 64 + 26 : 24))
        return max(160, fit.line / fit.size - before - mark - (part.end == nil ? 0 : 16 + 26 + 64) - after)
    }

    var body: some View {
        HStack(spacing: fit(26)) {
            if let digits = part.digits { Text(digits).font(.goat(size: fit(50), weight: .bold).monospacedDigit()).lineLimit(1).padding(.leading, fit(20)).padding(.trailing, fit(6)) }
            IslandLead(part: part, width: 112, flying: flying)
            text
                // Sem nada à esquerda o texto não encosta à curva.
                .padding(.leading, channel == nil && part.icon == nil && part.digits == nil ? fit(24) : 0)
                .padding(.trailing, part.end == nil ? 0 : fit(16))
            if let end = part.end { IslandEndView(end: end, pop: pop).modifier(IslandPulled(pull: pull)) }
        }
        .padding(.leading, fit(before))
        .padding(.trailing, fit(after))
        .frame(minHeight: fit(112))
    }

    @ViewBuilder
    private var text: some View {
        if part.sub != nil || part.wait != nil {
            UpTo(width: fit(min(760, room))) {
                VStack(alignment: .leading, spacing: fit(4)) {
                    HStack(alignment: .firstTextBaseline, spacing: fit(12)) {
                        if let lead = part.lead { Text(lead).font(.goat(size: fit(28), weight: .medium).monospacedDigit()).opacity(0.5) }
                        Text(part.title).font(.goat(size: fit(28), weight: .semibold).monospacedDigit())
                    }
                    .lineLimit(1)
                    if let wait = part.wait {
                        IslandWaiting(text: wait, on: part.waiting) { second }
                    } else {
                        second
                    }
                }
            }
        } else if let width = GoatFont.twoLines(part.title, size: fit(28), weight: .semibold, most: fit(min(950, room))) {
            // Uma frase comprida: duas linhas do mesmo tamanho.
            Text(part.title)
                .font(.goat(size: fit(28), weight: .semibold))
                .lineLimit(3)
                .frame(width: width, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.vertical, fit(16))
        } else {
            Text(part.title).font(.goat(size: fit(28), weight: .semibold)).lineLimit(1)
        }
    }

    @ViewBuilder
    private var second: some View {
        if let sub = part.sub { Text(sub).font(.goat(size: fit(24)).monospacedDigit()).foregroundStyle(tint ?? Self.dim).lineLimit(lines) }
    }
}

/// Uma linha à volta da câmara de um iPhone: o canal (ou o símbolo) e o sinal dos lados dela, e as palavras por baixo, ao meio.
private struct IslandAround: View {
    @Environment(AppModel.self) private var model
    @Environment(\.islandFit) private var fit
    let part: IslandPart
    let pop: Double
    let camera: CGRect

    /// O que cada lado ocupa: o mesmo nos dois, para a câmara ficar ao meio.
    private var side: CGFloat {
        let lead: CGFloat = part.digits != nil ? 46 : (model.prefs.showLogos && part.channel != nil ? fit(104) : (part.icon != nil ? fit(64) : 0))
        let widest = max(lead, part.end == nil ? 0 : fit(64))
        return widest > 0 ? widest + 16 + 9 : 30
    }

    var body: some View {
        words
            .multilineTextAlignment(.center)
            .padding(.horizontal, 24)
            .padding(.top, camera.height + 7)
            .padding(.bottom, 15)
            .frame(minWidth: camera.width + 2 * side)
            .overlay(alignment: .top) {
                HStack(spacing: 0) {
                    if let digits = part.digits {
                        Text(digits).font(.goat(size: 21, weight: .bold).monospacedDigit()).lineLimit(1)
                    } else {
                        IslandLead(part: part, width: 104)
                    }
                    Spacer(minLength: 0)
                    if let end = part.end { IslandEndView(end: end, pop: pop) }
                }
                .frame(height: fit(76))
                .padding(.horizontal, 16)
                .padding(.top, 8)
            }
    }

    @ViewBuilder
    private var words: some View {
        let size = fit.say(28), most = fit.card - 48
        if part.sub != nil || part.wait != nil {
            UpTo(width: most) {
                VStack(spacing: 2) {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        if let lead = part.lead { Text(lead).font(.goat(size: size, weight: .medium).monospacedDigit()).opacity(0.5) }
                        Text(part.title).font(.goat(size: size, weight: .semibold).monospacedDigit())
                    }
                    .lineLimit(1)
                    if let wait = part.wait { IslandWaiting(text: wait, on: part.waiting, place: .center) { second } } else { second }
                }
            }
        } else if let width = GoatFont.twoLines(part.title, size: size, weight: .semibold, most: most) {
            Text(part.title).font(.goat(size: size, weight: .semibold)).lineLimit(3).frame(width: width).fixedSize(horizontal: false, vertical: true)
        } else {
            Text(part.title).font(.goat(size: size, weight: .semibold)).lineLimit(1)
        }
    }

    @ViewBuilder
    private var second: some View {
        if let sub = part.sub { Text(sub).font(.goat(size: fit.say(24)).monospacedDigit()).foregroundStyle(IslandLine.dim).lineLimit(1) }
    }
}

/// Uma linha que, enquanto se espera ([on]), diz [text] com uma luz a passar, e depois o que lá estava ([then]). Estão lá sempre as duas: o tamanho é um só.
private struct IslandWaiting<Then: View>: View {
    @Environment(\.islandFit) private var fit
    @Environment(\.accessibilityReduceMotion) private var still
    let text: String
    let on: Bool
    var place = Alignment.leading
    @ViewBuilder let then: Then

    var body: some View {
        let slide = still ? 0 : fit(12)
        ZStack(alignment: place) {
            then.opacity(on ? 0 : 1).offset(y: on ? -slide : 0)
            words.opacity(on ? 1 : 0).offset(y: on ? 0 : slide).accessibilityHidden(!on)
        }
        .animation(.easeInOut(duration: 0.26), value: on)
    }

    private var words: some View {
        TimelineView(.animation(paused: !on || still)) { timeline in
            let turn = IslandTime.of(timeline.date).truncatingRemainder(dividingBy: 1.5) / 1.5 * 1.6 - 0.3, dim = Color.white.opacity(0.5)
            Text(text)
                .font(.goat(size: fit.say(24)).monospacedDigit())
                .lineLimit(1)
                .foregroundStyle(still ? AnyShapeStyle(IslandLine.dim) : AnyShapeStyle(LinearGradient(colors: [dim, .white, dim], startPoint: UnitPoint(x: turn - 0.34, y: 0.5), endPoint: UnitPoint(x: turn + 0.34, y: 0.5))))
        }
    }
}

/// Anda com a ponta da forma (para trás ou para a frente do sítio dele). Por cima das palavras, se elas ainda lá não cabem.
private struct IslandPulled: ViewModifier {
    @Environment(\.islandFit) private var fit
    @Environment(\.layoutDirection) private var direction
    let pull: CGFloat

    func body(content: Content) -> some View {
        let mirrored = direction == .rightToLeft, soft = fit(24)
        content
            .environment(\.layoutDirection, direction)
            .background {
                if pull < 0 {
                    HStack(spacing: 0) {
                        LinearGradient(colors: [.clear, .black], startPoint: .leading, endPoint: .trailing).frame(width: soft)
                        Color.black
                    }
                    .padding(.leading, -soft)
                    .padding(.trailing, -fit(28))
                    .padding(.vertical, -soft)
                    .environment(\.layoutDirection, .leftToRight)
                    .scaleEffect(x: mirrored ? -1 : 1)
                }
            }
            .offset(x: mirrored ? -pull : pull)
            // (O que anda conta-se a partir da esquerda, em todas as línguas.)
            .environment(\.layoutDirection, .leftToRight)
    }
}

/// O que está à esquerda: o canal ou um símbolo.
private struct IslandLead: View {
    @Environment(AppModel.self) private var model
    @Environment(\.islandFit) private var fit
    let part: IslandPart
    let width: CGFloat
    var flying = false

    var body: some View {
        let channel = model.prefs.showLogos ? part.channel : nil
        if let channel, let tile = model.island.tileOf?(channel) {
            // Com uma das listas de canais novas, o mosaico dela.
            let scale = fit(width) / tile.size.width, pad = 2 * ListPicture.pad
            Image(decorative: tile.image, scale: 1)
                .resizable()
                .frame(width: (tile.size.width + pad) * scale, height: (tile.size.height + pad) * scale)
                .frame(width: fit(width), height: fit(76))
                .opacity(flying ? 0 : 1)
        } else if let channel {
            ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: fit(width * 0.62), height: fit(42)))
                .frame(width: fit(width), height: fit(76))
                .background(RoundedRectangle(cornerRadius: fit(Corners.player.islandLogo), style: .continuous).fill(Theme.hex(0x1D1F26)))
        } else if let icon = part.icon {
            IslandMark(icon: icon, color: part.iconColor)
        }
    }
}

/// O que está à direita: um anel ou um sinal.
private struct IslandEndView: View {
    @Environment(\.islandFit) private var fit
    let end: IslandEnd
    var pop = 1.0

    var body: some View {
        switch end {
        case .turning(let color, let closed):
            IslandRing(color: color, closed: closed).frame(width: fit(60), height: fit(60))
        case .countdown(let until, let seconds, let color):
            CountdownRing(nextTryAt: until, waitSeconds: seconds, lineWidth: fit(5), fontSize: fit(24), color: color).frame(width: fit(60), height: fit(60))
        case .mark(let icon, let color):
            // O sinal salta para o lugar, a rodar um pouco.
            IslandMark(icon: icon, color: color).scaleEffect(CGFloat(max(0.001, pop))).rotationEffect(.degrees((1 - pop) * -50))
        }
    }
}

/// O que a ilha diz em grande: uma linha ou, com botões ou mais texto, um cartão. [pop]: quanto do sinal já saltou.
private struct IslandBig: View {
    @Environment(\.islandFit) private var fit
    let part: IslandPart
    let pop: Double
    /// O botão escolhido, se as teclas são do cartão (na TV).
    let chosen: Int?
    /// A forma ainda vem a voar de uma lista: o logótipo vai com ela, e aqui não se vê.
    var flying = false
    var pull: CGFloat = 0
    /// Onde ficou cada botão: o meio e o cimo dele.
    let place: @MainActor (Int, CGPoint) -> Void

    var body: some View {
        Group {
            if let panel = part.panel {
                // (Um toque nele não passa para o que está por trás.)
                panel.content.padding(.top, panel.middle ? 0 : fit.camera.map { $0.height + 4 } ?? 0).contentShape(Rectangle()).modifier(IslandTouch(run: panel.keys == nil ? nil : {}))
            } else if let card = part.card {
                cardView(card)
            } else if let camera = fit.camera {
                IslandAround(part: part, pop: pop, camera: camera).contentShape(Rectangle()).modifier(IslandTouch(run: part.tap?.run))
            } else {
                IslandLine(part: part, pop: pop, flying: flying, pull: pull).contentShape(Rectangle()).modifier(IslandTouch(run: part.tap?.run))
            }
        }
        .foregroundStyle(.white)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("island:\(part.key)")
    }

    /// O cartão: em cima o canal ou o símbolo com o título, por baixo o texto e os botões.
    private func cardView(_ card: IslandCard) -> some View {
        let around = fit.camera != nil
        return VStack(alignment: .leading, spacing: 0) {
            if let camera = fit.camera {
                // O canal e o sinal dos lados da câmara, e as palavras por baixo, com a largura toda.
                HStack(spacing: 0) {
                    IslandLead(part: part, width: 128)
                    Spacer(minLength: camera.width + 12)
                    if let end = part.end { IslandEndView(end: end, pop: pop) }
                }
                .frame(minHeight: camera.height - 2)
                titles(card).padding(.top, 9)
            } else {
                HStack(spacing: fit(26)) {
                    IslandLead(part: part, width: 128)
                    titles(card)
                    if let end = part.end { IslandEndView(end: end, pop: pop) }
                }
            }
            if !card.points.isEmpty {
                VStack(alignment: .leading, spacing: fit(10)) {
                    ForEach(Array(card.points.enumerated()), id: \.offset) { _, point in
                        HStack(alignment: .top, spacing: fit(20)) {
                            Circle().fill(IslandLine.dim).frame(width: fit(8), height: fit(8)).padding(.top, fit(12))
                            Text(point).font(.goat(size: fit.say(24))).opacity(0.85).lineLimit(2).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
                .padding(.top, fit(20))
            }
            if !card.buttons.isEmpty {
                IslandButtons(spacing: fit(16)) {
                    ForEach(Array(card.buttons.enumerated()), id: \.offset) { i, button in
                        if fit.touch {
                            Button(action: button.run) { IslandButtonFace(label: button.label, chosen: i == 0) }.buttonStyle(.plain).accessibilityIdentifier("island:button:\(i)")
                        } else {
                            IslandButtonFace(label: button.label, chosen: i == chosen)
                                .onGeometryChange(for: CGPoint.self) { proxy in
                                    let frame = proxy.frame(in: .named("island-buttons"))
                                    return CGPoint(x: frame.midX, y: frame.minY)
                                } action: { place(i, $0) }
                                .accessibilityElement()
                                .accessibilityLabel(button.label)
                                .accessibilityAddTraits(i == chosen ? [.isButton, .isSelected] : .isButton)
                                .accessibilityIdentifier("island:button:\(i)")
                        }
                    }
                }
                .coordinateSpace(.named("island-buttons"))
                .padding(.top, fit(28))
            }
        }
        .padding(.horizontal, around ? 20 : fit(36))
        .padding(.top, around ? 12 : fit(34))
        .padding(.bottom, around ? 20 : fit(32))
        .frame(width: fit.card, alignment: .leading)
        // (Um toque no cartão não passa para o que está por trás dele.)
        .contentShape(Rectangle())
        #if !os(tvOS)
        .onTapGesture {}
        #endif
    }

    /// O que um cartão diz: do que é, o título e a explicação.
    private func titles(_ card: IslandCard) -> some View {
        VStack(alignment: .leading, spacing: fit(4)) {
            if let sub = part.sub { Text(sub).font(.goat(size: fit.say(24)).monospacedDigit()).foregroundStyle(IslandLine.dim).lineLimit(1) }
            Text(part.title)
                .font(.goat(size: fit.say(part.sub == nil ? 30 : 32), weight: .bold))
                .lineLimit(2)
                .fixedSize(horizontal: false, vertical: true)
            if let text = card.text {
                Text(text)
                    .font(.goat(size: fit.say(24)).monospacedDigit())
                    .foregroundStyle(IslandLine.dim)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, fit(2))
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Com o dedo ou o rato: um toque aqui. (Na TV as teclas passam pelo leitor.)
private struct IslandTouch: ViewModifier {
    let run: (() -> Void)?

    func body(content: Content) -> some View {
        #if os(tvOS)
        content
        #else
        if let run { content.onTapGesture(perform: run) } else { content }
        #endif
    }
}

/// Um símbolo na sua cor, por cima de um fundo leve dela.
private struct IslandMark: View {
    @Environment(\.islandFit) private var fit
    let icon: String
    let color: Color

    var body: some View {
        Image(systemName: icon)
            .font(.system(size: fit(30), weight: .semibold))
            .foregroundStyle(color)
            .frame(width: fit(64), height: fit(64))
            .background(RoundedRectangle(cornerRadius: fit(Corners.player.islandMark), style: .continuous).fill(color.opacity(0.14)))
            .accessibilityHidden(true)
    }
}

/// Um pedaço de anel às voltas; quando abre, fecha-se.
private struct IslandRing: View {
    @Environment(\.islandFit) private var fit
    let color: Color
    let closed: Bool

    var body: some View {
        let line = fit(5)
        TimelineView(.animation) { timeline in
            let turn = IslandTime.of(timeline.date).truncatingRemainder(dividingBy: 1.09) / 1.09 * 360
            ZStack {
                Circle().stroke(Color.white.opacity(0.16), lineWidth: line)
                Circle()
                    .trim(from: 0, to: closed ? 1 : 0.29)
                    .stroke(color, style: StrokeStyle(lineWidth: line, lineCap: .round))
                    .animation(.easeOut(duration: 0.28), value: closed)
                    .rotationEffect(.degrees(turn - 90))
            }
            .padding(line / 2)
        }
        .accessibilityHidden(true)
    }
}

/// Uma pequena: um ponto (a gravar, a pulsar) ou um símbolo, e o texto dela.
private struct IslandSmallText: View {
    @Environment(\.islandFit) private var fit
    let small: IslandSmall

    var body: some View {
        HStack(spacing: fit(14)) {
            Group {
                if let icon = small.icon {
                    Image(systemName: icon).font(.system(size: fit(24), weight: .semibold)).foregroundStyle(small.color)
                } else {
                    Circle().fill(small.color).frame(width: fit(18), height: fit(18))
                        .phaseAnimator([1.0, 0.45]) { dot, alpha in dot.opacity(alpha) } animation: { _ in .easeInOut(duration: 0.9) }
                }
            }
            .accessibilityHidden(true)
            TimelineView(.periodic(from: .now, by: 1)) { _ in
                Text(small.text()).font(.goat(size: fit(24), weight: .semibold).monospacedDigit()).foregroundStyle(.white).lineLimit(1)
            }
        }
        .padding(.leading, fit(20))
        .padding(.trailing, fit(24))
        .frame(height: fit(60))
        // (Sem isto, o ponto a pulsar ficava para trás quando ela muda de sítio: a animação dele apanhava também esse caminho.)
        .geometryGroup()
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("island:small:\(small.key)")
    }
}

/// Um botão de um cartão da ilha: em cápsula, branco o escolhido (sem comando, o primeiro).
private struct IslandButtonFace: View {
    @Environment(\.islandFit) private var fit
    let label: String
    let chosen: Bool
    @State private var over = false

    var body: some View {
        Text(label)
            .font(.goat(size: fit.say(26), weight: .semibold))
            .foregroundStyle(chosen ? Theme.hex(0x0B0C10) : .white)
            .lineLimit(1)
            .padding(.horizontal, fit(32))
            .frame(minHeight: fit.button)
            .background(RoundedRectangle(cornerRadius: fit(Corners.player.islandButton), style: .continuous).fill(chosen ? Color.white : Color.white.opacity(over ? 0.22 : 0.13)))
            .animation(.easeOut(duration: 0.12), value: chosen)
            .contentShape(Rectangle())
            #if !os(tvOS)
            .onHover { over = $0 }
            #endif
    }
}

/// Os botões em fila, a passar para a linha de baixo os que não couberem.
private struct IslandButtons: Layout {
    let spacing: CGFloat

    private func places(_ width: CGFloat, _ subviews: Subviews) -> [CGRect] {
        var x: CGFloat = 0, y: CGFloat = 0, tall: CGFloat = 0
        return subviews.map { view in
            let size = view.sizeThatFits(.unspecified)
            if x > 0, x + size.width > width {
                x = 0
                y += tall + spacing
                tall = 0
            }
            defer {
                x += size.width + spacing
                tall = max(tall, size.height)
            }
            return CGRect(origin: CGPoint(x: x, y: y), size: size)
        }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 768
        return CGSize(width: width, height: places(width, subviews).map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, place) in zip(subviews, places(bounds.width, subviews)) {
            view.place(at: CGPoint(x: bounds.minX + place.minX, y: bounds.minY + place.minY), proposal: ProposedViewSize(place.size))
        }
    }
}
