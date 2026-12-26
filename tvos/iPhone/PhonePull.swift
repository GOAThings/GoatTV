import GoatCore
import SwiftUI

/*
 * O leitor do telemóvel entre grande e pequeno, num dos quatro cantos da página: a mesma imagem vai de um sítio ao outro, com o dedo ou sozinha, sem parar de
 * dar. Os sítios e os movimentos são os partilhados com o Android (PlayerPull, MiniWindow); aqui só se passa o dedo para lá, e se desenha. Enquanto se mexe só mudam o sítio, o tamanho e a opacidade: quem lê
 * a hora são os modificadores do fim, e nada do que está dentro deles se refaz.
 */
@MainActor @Observable
final class PhonePull {
    let clock = PopClock()
    @ObservationIgnored private let pull = PlayerPull(small: true)
    @ObservationIgnored private let window = MiniWindow()
    /// Está pequena, ou vai para lá.
    private(set) var small = true {
        didSet {
            #if DEBUG
            // ("-PullAt 0.4": uns segundos depois de ficar grande, vai até ali e pára, para uma imagem do caminho.)
            if !small, let at = UserDefaults.standard.string(forKey: "PullAt").flatMap(Double.init) { Task { @MainActor in await self.hold(at: CGFloat(at)) } }
            #endif
        }
    }
    /// A mexer-se, ou com o dedo nela: as duas páginas veem-se.
    private(set) var moving = false
    /// Com o dedo nela.
    private(set) var held = false
    /// Pequena, fica (ou ficou) num dos cantos de cima.
    private(set) var top = false
    /// Onde a imagem está grande, a contar do canto da página; e o canto onde fica pequena, que no iPhone anda com o menu (ver PhoneMenuBar).
    @ObservationIgnored private var places: PulledPlaces?
    @ObservationIgnored private var menu: MenuMotion?
    private var big: CGRect { places?.big ?? .zero }
    private var home: CGRect { places.map { $0.lying ? $0.away : $0.corner(left: window.left, top: window.top, menu) } ?? .zero }
    private func little(_ now: Double) -> CGRect { places?.lying == true ? home : window.at(home, now) }
    /// Para onde o dedo vai: sabe-se ao fim dos primeiros pontos, e daí em diante é isso. E quanto ele já tinha andado.
    @ObservationIgnored private var finger: Finger?
    @ObservationIgnored private var start = CGSize.zero
    /// Quando o dedo a largou. (O sistema também toma por um toque um puxão curto.)
    @ObservationIgnored private var left = Date.distantPast
    var justLeft: Bool { finger != nil || Date().timeIntervalSince(left) < 0.25 }

    private enum Finger { case pulling, sideways, nothing }

    init() {
        clock.tick = { [weak self] now in
            guard let self else { return false }
            let goes = !self.pull.rests(now)
            if !goes, self.moving {
                // (Mesmo no sítio: a mola pára a uma fração de ponto dele, e a imagem ficava esticada um nada.)
                self.pull.snap(small: self.small)
                self.moving = false
            }
            return goes || !self.window.rests(now)
        }
    }

    var still: Bool {
        get { pull.still }
        set { (pull.still, window.still) = (newValue, newValue) }
    }

    var frame: PlayerPull.Frame {
        let now = clock.now
        return pull.frame(big, little(now), now)
    }
    /// Quanto a imagem está esticada: faz-se do tamanho grande, e não se volta a medir.
    var scale: CGFloat { max(0.01, frame.picture.width / max(1, big.width)) }
    private var way: CGFloat { max(1, PlayerPull.way(big, home)) }

    /// [menu]: o do iPhone, com que os cantos de baixo andam.
    func place(_ places: PulledPlaces, menu: MenuMotion?) {
        if self.places == nil {
            // O canto onde ficou da última vez; da primeira, em baixo, do lado contrário ao botão do menu.
            let kept = UserDefaults.standard
            window.snap(left: kept.object(forKey: Self.leftKey) as? Bool ?? places.rtl, top: kept.bool(forKey: Self.topKey))
            top = window.top
            stays = (window.left, window.top)
        }
        (self.places, self.menu) = (places, menu)
        // (Desenha-se outra vez, já nos sítios novos.)
        _ = clock.start()
    }

    private static let leftKey = "phone_mini_left", topKey = "phone_mini_top"

    /// O canto de que ela se lembra: para onde um botão a leva, também depois de um puxão que não deu em nada.
    @ObservationIgnored private var stays = (left: false, top: false)

    /// Passa a ser desse canto, e vai para lá de onde está, sem um salto.
    private func turn(left: Bool, top: Bool) {
        guard places?.lying == false else { return window.snap(left: left, top: top) }
        guard window.left != left || window.top != top else { return }
        let now = clock.start(), from = little(now)
        window.snap(left: left, top: top)
        window.go(from, to: home, now: now)
    }

    /// Mudou de canto.
    private func keep() {
        if top != window.top { top = window.top }
        stays = (window.left, window.top)
        UserDefaults.standard.set(window.left, forKey: Self.leftKey)
        UserDefaults.standard.set(window.top, forKey: Self.topKey)
    }

    /// Com um botão, um toque, ou por se ter aberto um canal.
    func go(small: Bool) {
        free()
        guard small != self.small || pull.held else { return }
        (self.small, moving) = (small, true)
        if top != window.top { top = window.top }
        pull.go(small: small, now: clock.start())
    }

    /// Já lá está, sem se mexer.
    func snap(small: Bool) {
        free()
        pull.snap(small: small)
        (self.small, moving) = (small, false)
        _ = clock.start()
    }

    /// O dedo já não é dela, mesmo que ninguém o tenha dito.
    private func free() {
        finger = nil
        if held { held = false }
        if window.held { window.snap(left: window.left, top: window.top) }
    }

    // MARK: O dedo

    /// O dedo andou. [may]: pode puxá-la para baixo (true) ou para cima. Devolve se ela vai com o dedo.
    @discardableResult
    func moved(_ drag: DragGesture.Value, may: (Bool) -> Bool) -> Bool {
        if finger == nil {
            touches += 1
            steps = []
            finger = !PlayerPull.upright(drag.translation) ? .sideways : may(drag.translation.height > 0) ? .pulling : .nothing
            // (Sem o bocado que ele andou até se perceber o que queria: senão ela dava um salto.)
            start = drag.translation
            if finger == .pulling {
                let now = clock.start()
                // Puxada para baixo vai para um dos cantos de baixo, venha de onde vier.
                if places?.lying == false { if moving { turn(left: window.left, top: false) } else { window.snap(left: window.left, top: false) } }
                (moving, held) = (true, true)
                pull.grab(now)
            }
        }
        step(drag)
        guard finger == .pulling else { return false }
        let now = clock.start(), by = drag.translation - start
        pull.drag(by.height, way: way)
        // E do lado para onde o dedo for.
        if let places, !places.lying {
            let from = little(now)
            if window.lean(by.width, width: places.size.width) { window.go(from, to: home, now: now) }
        }
        return true
    }

    /// O dedo saiu. nil: não a estava a puxar; senão, se fica pequena. [onSide]: deslizou para um lado (o canal a seguir ou o de antes).
    func dropped(_ drag: DragGesture.Value, width: CGFloat, rtl: Bool = false, onSide: (Int) -> Void = { _ in }) -> Bool? {
        defer {
            (finger, left) = (nil, Date())
            if held { held = false }
        }
        guard finger == .pulling else {
            let to = finger == .sideways ? PlayerPull.channel(drag.translation.width, speed: speed(drag).width, width: width, rtl: rtl) : 0
            if to != 0 { onSide(to) }
            return nil
        }
        small = pull.drop(speed(drag).height, way: way, now: clock.start())
        if places?.lying == false { if small { keep() } else { turn(left: stays.left, top: stays.top) } }
        return small
    }

    /// O dedo saiu, segundo o sistema. Se ninguém disser entretanto que a largou (nem sempre é a primeira coisa que se sabe), foi ele que ficou com o dedo.
    func gone() {
        let touch = touches
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(80))
            guard touch == touches else { return }
            if window.held { settle(.zero) } else { cancelled() }
        }
    }

    /// Quantas vezes o dedo já lhe pegou; e por onde andou da última.
    @ObservationIgnored private var touches = 0
    @ObservationIgnored private var steps: [(time: Date, by: CGSize)] = []

    private func step(_ drag: DragGesture.Value) {
        steps.append((drag.time, drag.translation))
        if steps.count > 12 { steps.removeFirst() }
    }

    /// A velocidade com que a largou. (Num piparote muito curto o sistema às vezes diz que é zero: conta-se pelo que o dedo andou no último instante.)
    private func speed(_ drag: DragGesture.Value) -> CGSize {
        let told = drag.velocity
        guard hypot(told.width, told.height) < 60, let from = steps.first(where: { drag.time.timeIntervalSince($0.time) < 0.12 }) else { return told }
        let time = max(0.016, drag.time.timeIntervalSince(from.time)), by = drag.translation - from.by
        #if DEBUG
        DebugLog.add("Pull: let go at \(told), counted \(by) in \(time)")
        #endif
        return CGSize(width: by.width / time, height: by.height / time)
    }

    /// O sistema ficou com o dedo (um aviso, um gesto dele): ela volta para onde estava.
    private func cancelled() {
        guard finger != nil else { return }
        let pulled = finger == .pulling
        free()
        left = Date()
        guard pulled else { return }
        pull.go(small: small, now: clock.start())
        turn(left: stays.left, top: stays.top)
    }

    /// Pequena, vai com o dedo para qualquer lado.
    func carry(_ drag: DragGesture.Value) {
        let now = clock.start()
        if !window.held {
            touches += 1
            steps = []
            start = drag.translation
            window.grab(now)
        }
        step(drag)
        window.drag(drag.translation - start)
    }

    func settle(_ drag: DragGesture.Value) {
        #if DEBUG
        if !window.held { DebugLog.add("Pull: let go too late") }
        #endif
        settle(speed(drag))
    }

    /// O dedo largou-a, a andar a [speed]: fica no canto para onde ia.
    func settle(_ speed: CGSize) {
        guard window.held, let places else { return }
        let now = clock.start(), from = little(now)
        window.drop(from, speed: speed, page: places.size)
        window.go(from, to: home, now: now, speed: speed)
        left = Date()
        keep()
    }

    #if DEBUG
    private func hold(at part: CGFloat) async {
        try? await Task.sleep(for: .seconds(4))
        moving = true
        pull.grab(clock.start())
        pull.drag(part * way, way: way)
        _ = clock.start()
    }
    #endif
}

private func - (a: CGSize, b: CGSize) -> CGSize { CGSize(width: a.width - b.width, height: a.height - b.height) }

/// Os sítios da imagem, a contar do canto da página.
struct PulledPlaces: Equatable {
    let size: CGSize
    /// A altura da imagem grande; e até onde vai a página sem o menu, numa janela estreita do iPad.
    let high: CGFloat
    let foot: CGFloat
    /// Deitado, em ecrã inteiro.
    let lying: Bool
    let rtl: Bool

    var big: CGRect { CGRect(x: 0, y: 0, width: size.width, height: high) }

    /// O tamanho dela em pequena, com a forma da grande.
    var mini: CGSize { Self.mini(size.width, high) }
    static func mini(_ width: CGFloat, _ high: CGFloat) -> CGSize {
        let wide = MiniWindow.width(width, tall: high > width).rounded()
        return CGSize(width: wide, height: (wide * high / max(1, width)).rounded())
    }

    /// Deitado, para onde ela vai enquanto se puxa: mais abaixo, e mais pequena.
    var away: CGRect { CGRect(x: size.width * 0.25, y: size.height * 1.25, width: size.width * 0.5, height: size.height * 0.5) }

    /// Um dos cantos: com o menu do iPhone é ele que o diz.
    @MainActor func corner(left: Bool, top: Bool, _ menu: MenuMotion?) -> CGRect {
        let mini = mini
        if let menu { return menu.corner(left: left, top: top, size: mini) }
        return CGRect(x: left ? PhoneMenu.side : size.width - PhoneMenu.side - mini.width, y: top ? PhoneMenu.head : foot - PhoneMenu.gap - mini.height, width: mini.width, height: mini.height)
    }
}

/// A imagem do canal, feita do tamanho grande e só esticada daí em diante: a camada do vídeo é sempre a mesma.
struct PulledPicture: ViewModifier {
    let pull: PhonePull

    func body(content: Content) -> some View {
        let at = pull.frame.picture
        content.scaleEffect(pull.scale, anchor: .topLeading).offset(x: at.minX, y: at.minY)
    }
}

/// Os cantos dela, que só aparecem pelo caminho.
struct PulledCorners: ViewModifier {
    let pull: PhonePull
    static let small: CGFloat = 16

    func body(content: Content) -> some View {
        content.clipShape(RoundedRectangle(cornerRadius: Self.small * min(1, max(0, pull.frame.value)) / pull.scale, style: .continuous))
    }
}

/// O que está por baixo da imagem grande, a [bottom] do cimo: vai com ela, e apaga-se. O que está escrito vai-se logo, a um quarto do caminho, senão liam-se duas
/// páginas uma por cima da outra; o fundo dele leva o tempo todo. [covered]: não se vê, mas está pronto.
struct PulledPage: ViewModifier {
    let pull: PhonePull
    let bottom: CGFloat
    let covered: Bool

    func body(content: Content) -> some View {
        let f = pull.frame
        content.opacity(covered ? 0 : min(1, max(0, (f.page - Self.words) / (1 - Self.words))))
            .background { Theme.background.ignoresSafeArea().opacity(covered ? 0 : f.page) }
            .offset(y: covered ? 0 : max(0, f.picture.maxY - bottom)).allowsHitTesting(!covered).accessibilityHidden(covered)
    }

    /// Quanto ainda se vê do fundo quando o que está escrito acaba de se apagar. (O mesmo do Android: PhonePull.WORDS.)
    private static let words = 0.7
}

/// A página de onde se veio, por trás. [covered]: o canal tapa-a toda; não se desenha, mas está pronta para quando se puxar.
struct PulledBehind: ViewModifier {
    let pull: PhonePull
    let covered: Bool

    func body(content: Content) -> some View {
        content.scaleEffect(covered ? 1 : pull.frame.behind).opacity(covered ? 0 : 1).allowsHitTesting(!covered).accessibilityHidden(covered)
    }
}

/// O que acompanha a imagem pequena (a sombra dela, os botões): aparece com ela, no fim do caminho.
struct PulledWith: ViewModifier {
    let pull: PhonePull

    func body(content: Content) -> some View {
        let f = pull.frame
        content.frame(width: f.picture.width, height: f.picture.height).offset(x: f.picture.minX, y: f.picture.minY).opacity(f.bar)
    }
}

/// A sombra dela, de uma forma à parte: a do vídeo refazia-se a cada imagem.
struct PulledShade: View {
    let pull: PhonePull

    var body: some View {
        RoundedRectangle(cornerRadius: PulledCorners.small, style: .continuous).fill(.black).shadow(color: .black.opacity(0.45), radius: 20, y: 8)
            .modifier(PulledWith(pull: pull)).allowsHitTesting(false).accessibilityHidden(true)
    }
}
