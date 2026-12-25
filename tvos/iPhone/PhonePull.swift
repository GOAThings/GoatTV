import GoatCore
import SwiftUI

/*
 * O leitor do telemóvel entre grande e pequeno: a mesma imagem vai de um sítio ao outro, com o dedo ou sozinha, sem parar de dar. Os sítios e os movimentos são
 * os partilhados com o Android (PlayerPull); aqui só se passa o dedo para lá, e se desenha. Enquanto se mexe só mudam o sítio, o tamanho e a opacidade: quem lê
 * a hora são os modificadores do fim, e nada do que está dentro deles se refaz.
 */
@MainActor @Observable
final class PhonePull {
    let clock = PopClock()
    @ObservationIgnored private let pull = PlayerPull(small: true)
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
    /// Onde a imagem está grande e onde está pequena, a contar do canto da página.
    @ObservationIgnored private var big = CGRect.zero
    @ObservationIgnored private var resting = CGRect.zero
    /// No iPhone a pequena anda com o menu (ver PhoneMenuBar): o lugar dela é o de cada momento.
    @ObservationIgnored private var landing: (() -> CGRect)?
    private var little: CGRect { landing?() ?? resting }
    /// Para onde o dedo vai: sabe-se ao fim dos primeiros pontos, e daí em diante é isso. E quanto ele já tinha andado.
    @ObservationIgnored private var finger: Finger?
    @ObservationIgnored private var start: CGFloat = 0
    /// Quando o dedo a largou. (O sistema também toma por um toque um puxão curto.)
    @ObservationIgnored private var left = Date.distantPast
    var justLeft: Bool { finger != nil || Date().timeIntervalSince(left) < 0.25 }

    private enum Finger { case pulling, sideways, nothing }

    init() {
        clock.tick = { [weak self] now in
            guard let self, !self.pull.rests(now) else {
                if let self, !self.pull.held { self.moving = false }
                return false
            }
            return true
        }
    }

    var still: Bool {
        get { pull.still }
        set { pull.still = newValue }
    }

    var frame: PlayerPull.Frame { pull.frame(big, little, clock.now) }
    /// Quanto a imagem está esticada: faz-se do tamanho grande, e não se volta a medir.
    var scale: CGFloat { max(0.01, frame.picture.width / max(1, big.width)) }
    private var way: CGFloat { max(1, PlayerPull.way(big, little)) }

    func place(_ places: PulledPlaces, menu: MenuMotion?) {
        big = places.big
        resting = places.little
        landing = menu.flatMap { menu in places.lying ? nil : { places.landing(menu.frame.player) } }
        // (Desenha-se outra vez, já nos sítios novos.)
        _ = clock.start()
    }

    /// Com um botão, um toque, ou por se ter aberto um canal.
    func go(small: Bool) {
        guard small != self.small || pull.held else { return }
        (self.small, moving) = (small, true)
        pull.go(small: small, now: clock.start())
    }

    /// Já lá está, sem se mexer.
    func snap(small: Bool) {
        pull.snap(small: small)
        (self.small, moving) = (small, false)
        _ = clock.start()
    }

    // MARK: O dedo

    /// O dedo andou. [may]: pode puxá-la para baixo (true) ou para cima. Devolve se ela vai com o dedo.
    @discardableResult
    func moved(_ drag: DragGesture.Value, may: (Bool) -> Bool) -> Bool {
        if finger == nil {
            finger = !PlayerPull.upright(drag.translation) ? .sideways : may(drag.translation.height > 0) ? .pulling : .nothing
            // (Sem o bocado que ele andou até se perceber o que queria: senão ela dava um salto.)
            start = drag.translation.height
            if finger == .pulling {
                (moving, held) = (true, true)
                pull.grab(clock.start())
            }
        }
        guard finger == .pulling else { return false }
        pull.drag(drag.translation.height - start, way: way)
        _ = clock.start()
        return true
    }

    /// O dedo saiu. nil: não a estava a puxar; senão, se fica pequena. [onSide]: deslizou para um lado (o canal a seguir ou o de antes).
    func dropped(_ drag: DragGesture.Value, width: CGFloat, rtl: Bool = false, onSide: (Int) -> Void = { _ in }) -> Bool? {
        defer {
            (finger, left) = (nil, Date())
            if held { held = false }
        }
        guard finger == .pulling else {
            let to = finger == .sideways ? PlayerPull.channel(drag.translation.width, speed: drag.velocity.width, width: width, rtl: rtl) : 0
            if to != 0 { onSide(to) }
            return nil
        }
        small = pull.drop(drag.velocity.height, way: way, now: clock.start())
        return small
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

/// Os dois sítios da imagem, a contar do canto da página.
struct PulledPlaces: Equatable {
    let size: CGSize
    /// A altura da imagem grande, e a barra do leitor pequeno.
    let high: CGFloat
    let row: CGRect
    /// Deitado, em ecrã inteiro.
    let lying: Bool
    let rtl: Bool

    var big: CGRect { CGRect(x: 0, y: 0, width: size.width, height: high) }

    /// Na barra do leitor pequeno, do lado por onde se começa a ler. Deitado, é para onde ela vai enquanto se puxa: mais abaixo, e mais pequena.
    var little: CGRect {
        guard !lying else { return CGRect(x: size.width * 0.25, y: size.height * 1.25, width: size.width * 0.5, height: size.height * 0.5) }
        let slot = MiniPlayer.picture, tall = min(slot.height, slot.width * high / max(1, size.width)), wide = tall * size.width / max(1, high)
        let left = rtl ? row.maxX - MiniPlayer.edge - slot.width : row.minX + MiniPlayer.edge
        return CGRect(x: left + (slot.width - wide) / 2, y: row.midY - tall / 2, width: wide, height: tall)
    }

    /// No leitor pequeno do iPhone, que está em [player].
    func landing(_ player: CGRect) -> CGRect {
        let slot = MenuPlayer.picture(player.height), tall = min(slot.height, slot.width * high / max(1, size.width)), wide = tall * size.width / max(1, high)
        let left = rtl ? player.maxX - MenuPlayer.edge - slot.width : player.minX + MenuPlayer.edge
        return CGRect(x: left + (slot.width - wide) / 2, y: player.midY - tall / 2, width: wide, height: tall)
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
    /// Os da imagem no leitor pequeno do iPhone.
    static let menu: CGFloat = 17
    private static let small = UIDevice.current.userInterfaceIdiom == .phone ? menu : TouchCorners.player.miniPicture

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

/// A barra do leitor pequeno, que aparece com a imagem no fim do caminho. [middle]: onde fica o meio dela.
struct PulledBar: ViewModifier {
    let pull: PhonePull
    let middle: CGFloat

    func body(content: Content) -> some View {
        let f = pull.frame
        content.offset(y: f.picture.midY - middle).opacity(f.bar)
    }
}
