import GoatCore
import SwiftUI

/*
 * O vídeo do iPad a ir com o dedo. Na página do canal, puxado para baixo, encolhe e fica no canto de baixo para onde o levaram, por cima da página de onde se
 * veio; em ecrã inteiro, puxá-lo sai dele; e deslizar para um lado muda de canal. As contas são as dos tablets Android (CornerPull). Enquanto se mexe só mudam o
 * sítio, o tamanho e a opacidade: quem lê a hora são os modificadores do fim, e a camada do vídeo é sempre a mesma. (Num Mac não há dedo: fica tudo como estava.)
 */
@MainActor @Observable
final class PadPull {
    /// Para onde se puxa: para um canto, ou para fora do ecrã inteiro.
    enum Way { case corner, out }

    let clock = PopClock()
    /// Com o dedo nela, ou largada e ainda a caminho; nil: no sítio dela.
    private(set) var way: Way?
    /// Acabou agora de chegar: o que muda de tamanho nesse instante já lá está, e não se anima.
    private(set) var arrived = false
    @ObservationIgnored private var places = PadPlaces()
    @ObservationIgnored private var finger: Finger?
    @ObservationIgnored private var start = CGSize.zero
    @ObservationIgnored private var by = CGSize.zero
    @ObservationIgnored private var held = false
    /// Largada: para onde vai. nil: de volta ao sítio dela.
    @ObservationIgnored private var end: End?
    @ObservationIgnored private let flight = CornerFlight()
    @ObservationIgnored private var landed: () -> Void = {}
    @ObservationIgnored private var leftAt = Date.distantPast
    /// Com as animações reduzidas vai na mesma com o dedo, e ao largar já lá está.
    @ObservationIgnored var still = false

    private enum Finger { case pulling, sideways, nothing }
    private enum End { case left, right, page }

    /// O que o dedo quis, ao largar.
    enum Drop: Equatable {
        /// Fica no canto ([left]: o da esquerda do ecrã); sai do ecrã inteiro; volta para o sítio dela; o canal a seguir (1) ou o de antes (−1).
        case corner(left: Bool), out, back, channel(Int), nothing
    }

    /// O dedo ainda a tem.
    var gripped: Bool { held && finger == .pulling }

    /// (O sistema também toma por um toque um puxão curto.)
    var justLeft: Bool { finger != nil || Date().timeIntervalSince(leftAt) < 0.25 }

    init() {
        #if DEBUG
        MainWatch.start()
        #endif
        clock.tick = { [weak self] now in
            guard let self, self.way != nil, !self.held else { return false }
            guard self.flight.rests(now) else { return true }
            self.finish()
            return false
        }
    }

    // MARK: Onde está

    struct Frame {
        var rect = CGRect.zero
        /// Quanto está esticada (faz-se do tamanho com que se lhe pegou), quanto já está pequena, e da página do canal (0) para a de trás (1).
        var scale: CGFloat = 1, done: CGFloat = 0, turned: CGFloat = 0
    }

    /// Onde estava quando o dedo lhe pegou.
    var base: CGRect { way == .out ? places.full : places.page }
    private var small: CGRect { way == .out ? places.page : places.right }
    private var reach: CGFloat { max(1, way == .out ? CornerPull.wayOut(places.full.height) : CornerPull.way(places.page, places.right)) }

    private var target: CGRect {
        switch end {
        case .left: places.left
        case .right: places.right
        case .page: places.page
        case nil: base
        }
    }

    var frame: Frame {
        let now = clock.now, base = self.base
        guard way != nil else { return Frame(rect: base) }
        let rect = held ? CornerPull.picture(base, small, by: by, way: reach) : flight.rect(to: target, now: now)
        let done = held ? CornerPull.done(by.height, way: reach) : flight.done(now)
        return Frame(rect: rect, scale: max(0.01, rect.width / max(1, base.width)), done: done, turned: held ? CornerPull.turned(done) : flight.turned(now))
    }

    func place(_ places: PadPlaces) {
        guard places != self.places else { return }
        self.places = places
        if way != nil { _ = clock.start() }
    }

    // MARK: O dedo

    /// O dedo andou. [full]: em ecrã inteiro. [may]: pode puxá-la. Devolve se ela começou agora a ir com ele.
    func moved(_ drag: DragGesture.Value, full: Bool, may: () -> Bool) -> Bool {
        var began = false
        if finger == nil {
            // (Ainda a caminho de um sítio, ou com outra coisa por cima, o dedo não é dela.)
            if way != nil || !may() {
                finger = .nothing
            } else if !PlayerPull.upright(drag.translation) {
                finger = .sideways
            } else {
                finger = drag.translation.height > 0 ? .pulling : .nothing
            }
            // (Sem o bocado que ele andou até se perceber o que queria: senão ela dava um salto.)
            start = drag.translation
            if finger == .pulling {
                grab(full ? .out : .corner)
                began = true
            }
        }
        guard finger == .pulling else { return false }
        by = CGSize(width: drag.translation.width - start.width, height: drag.translation.height - start.height)
        _ = clock.start()
        return began
    }

    private func grab(_ way: Way) {
        #if DEBUG
        DebugLog.add("Pull: the finger took it")
        #endif
        (by, held, end, arrived) = (.zero, true, nil, false)
        self.way = way
        _ = clock.start()
    }

    /// O dedo saiu, a andar a [speed] por segundo. [then]: ela já chegou.
    func dropped(_ translation: CGSize, speed: CGSize, rtl: Bool, then landed: @escaping () -> Void) -> Drop {
        defer { (finger, leftAt) = (nil, Date()) }
        switch finger {
        case .sideways:
            let to = PlayerPull.channel(translation.width, speed: speed.width, width: (places.full.width + places.page.width) / 2, rtl: rtl)
            return to == 0 ? .nothing : .channel(to)
        case .pulling: break
        case .nothing, nil: return .nothing
        }
        let from = frame, stays = CornerPull.stays(by.height, speed: speed.height, way: reach), drop: Drop
        if !stays {
            end = nil
            drop = .back
        } else if way == .out {
            end = .page
            drop = .out
        } else {
            let left = CornerPull.left(from.rect.midX, speed: speed.width, from: places.from, to: places.to)
            end = left ? .left : .right
            drop = .corner(left: left)
        }
        self.landed = landed
        held = false
        #if DEBUG
        DebugLog.add("Pull: let go, \(drop)")
        #endif
        if still {
            finish()
        } else {
            flight.go(from.rect, to: target, speed: speed, done: from.done, end: stays ? 1 : 0, now: clock.start())
        }
        return drop
    }

    private func finish() {
        (way, held, end, arrived) = (nil, false, nil, true)
        #if DEBUG
        DebugLog.add("Pull: in its place")
        #endif
        landed()
        landed = {}
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(120))
            if way == nil { arrived = false }
            #if DEBUG
            DebugLog.add("Pull: settled")
            #endif
        }
    }

    #if DEBUG
    /// ("-PullAt 0.5,-160": uns segundos depois de se abrir um canal vai até ali e pára, para uma imagem do caminho. "0.5,0,full": em ecrã inteiro.)
    func hold(full: Bool) async {
        guard let words = UserDefaults.standard.string(forKey: "PullAt")?.split(separator: ","), let part = Double(words[0]), full == (words.count > 2), way == nil else { return }
        try? await Task.sleep(for: .seconds(4))
        guard !Task.isCancelled else { return }
        grab(full ? .out : .corner)
        by = CGSize(width: words.count > 1 ? Double(words[1]) ?? 0 : 0, height: part * reach)
        finger = .pulling
        _ = clock.start()
    }
    #endif
}

#if DEBUG
/// Com "-LogShown YES": quando a thread principal ficou presa, e quanto tempo.
enum MainWatch {
    private static let queue = DispatchQueue(label: "main-watch", qos: .userInteractive)
    private static let timer = DispatchSource.makeTimerSource(queue: queue)
    nonisolated(unsafe) private static var started = false
    nonisolated(unsafe) private static var asked = false

    @MainActor static func start() {
        guard !started, UserDefaults.standard.bool(forKey: "LogShown") else { return }
        started = true
        timer.schedule(deadline: .now(), repeating: 0.05)
        timer.setEventHandler {
            guard !asked else { return }
            asked = true
            let began = Date()
            DispatchQueue.main.async {
                let held = Int(Date().timeIntervalSince(began) * 1000)
                if held > 150 { DebugLog.add("Pull: the main thread was held for \(held) ms") }
                queue.async { asked = false }
            }
        }
        timer.resume()
    }
}
#endif

/// Os sítios da imagem, a contar do canto do ecrã: na página do canal, a enchê-lo, e nos dois cantos de baixo; e de onde até onde vai a página.
struct PadPlaces: Equatable {
    var page = CGRect(x: 0, y: 0, width: 16, height: 9), full = CGRect(x: 0, y: 0, width: 16, height: 9)
    var left = CGRect(x: 0, y: 10, width: 8, height: 4.5), right = CGRect(x: 8, y: 10, width: 8, height: 4.5)
    var from: CGFloat = 0, to: CGFloat = 16
}

// MARK: Em cada frame

/// O vídeo, com o que está por cima dele: no sítio dele ([rect]), ou a ir com o dedo. [drag]: o mini-leitor a ser arrastado.
struct PadPlaced: ViewModifier {
    let pull: PadPull
    let rect: CGRect
    let round: CGFloat
    let drag: CGSize
    /// Os cantos com que acaba.
    let last: CGFloat

    func body(content: Content) -> some View {
        let going = pull.way != nil, f = pull.frame
        let place = going ? f.rect : rect.offsetBy(dx: drag.width, dy: drag.height), scale = going ? f.scale : 1
        let corner = going ? (pull.way == .corner ? last * f.done / scale : 0) : round
        let shape = PulledShape(high: going ? f.rect.height / scale : nil, round: corner)
        content
            .clipShape(shape)
            // A sombra é de uma forma à parte: a do vídeo refazia-se a cada imagem.
            .background { if corner > 0 { shape.fill(Color.black).shadow(color: .black.opacity(0.45), radius: 20 / scale, y: 8 / scale).opacity(going ? f.done : 1) } }
            .overlay { if corner > 0 { shape.strokeBorder(Color.white.opacity(0.14), lineWidth: 1 / scale).opacity(going ? f.done : 1).allowsHitTesting(false) } }
            .scaleEffect(scale)
            .offset(x: place.midX - rect.width / 2, y: place.midY - rect.height / 2)
    }
}

/// A forma da imagem: toda, ou com a altura [high], a meio dela. (A que tem ao encolher pode ser mais baixa do que a do sítio de onde saiu: o ecrã inteiro.)
private struct PulledShape: InsettableShape {
    let high: CGFloat?
    var round: CGFloat
    var inset: CGFloat = 0

    var animatableData: CGFloat {
        get { round }
        set { round = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let high = self.high ?? rect.height, box = CGRect(x: rect.minX, y: rect.midY - high / 2, width: rect.width, height: high).insetBy(dx: inset, dy: inset)
        return RoundedRectangle(cornerRadius: max(0, round - inset), style: .continuous).path(in: box)
    }

    func inset(by amount: CGFloat) -> PulledShape {
        var shape = self
        shape.inset += amount
        return shape
    }
}

/// Os botões por cima dela: apagam-se na primeira metade do caminho.
struct PadPulledButtons: ViewModifier {
    let pull: PadPull

    func body(content: Content) -> some View { content.opacity(pull.way == nil ? 1 : max(0, 1 - 2 * Double(pull.frame.done))) }
}

/// A página do canal, que se apaga a caminho de um canto.
struct PadLeaving: ViewModifier {
    let pull: PadPull

    func body(content: Content) -> some View { content.opacity(pull.way == .corner ? CornerPull.page(pull.frame.turned) : 1) }
}

/// A página de onde se veio, que aparece quando a do canal já se apagou quase toda. [covered]: o canal tapa-a; não se vê, mas está pronta.
struct PadBehind: ViewModifier {
    let pull: PadPull
    let covered: Bool

    func body(content: Content) -> some View {
        let seen = covered ? 0 : pull.way == .corner ? CornerPull.behind(pull.frame.turned) : 1
        content.opacity(seen).allowsHitTesting(!covered)
    }
}
