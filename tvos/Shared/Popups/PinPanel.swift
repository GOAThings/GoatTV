import GoatCore
import SwiftUI

/// O PIN que se está a escrever: na ilha, por baixo do nome do que está bloqueado, com as teclas de um telemóvel. (Tudo o que se mexe: ver PinKeys.)
@MainActor @Observable
final class PinAsk: IslandKeys {
    let clock = PopClock()
    @ObservationIgnored let keys = PinKeys()
    @ObservationIgnored let name: String
    @ObservationIgnored let channel: Channel?
    @ObservationIgnored private let model: AppModel
    /// Diz se o PIN serve, e faz o que houver a fazer.
    @ObservationIgnored private let check: (String) -> Bool

    /// Primeiro vê-se só a linha; daí a um instante ela cresce e tem as teclas.
    private(set) var open = false
    /// Porque é que o último não serviu; nil, à espera de um.
    private(set) var wrong: String?
    private(set) var right = false
    /// Quantos algarismos já estão escritos, e a tecla em que se está.
    private(set) var written = 0
    private(set) var chosen = 4
    @ObservationIgnored private var asked = 0

    init(_ model: AppModel, name: String, channel: Channel?, check: @escaping (String) -> Bool) {
        (self.model, self.name, self.channel, self.check) = (model, name, channel, check)
        clock.tick = { [weak self] now in self.map { !$0.keys.rests(now) } ?? false }
    }

    static let key = "pin"

    /// Quanto se vê só a linha, e quanto se lê porque é que um PIN não serviu.
    func start(still: Bool) async {
        keys.still = still
        try? await Task.sleep(for: .milliseconds(650))
        guard !Task.isCancelled, !open else { return }
        open = true
        keys.open(pointed: Self.pointed, now: clock.start())
    }

    /// Há com que apontar (um comando, um teclado, um rato): a bola branca está logo no 5.
    #if os(iOS)
    private static let pointed = false
    #else
    private static let pointed = true
    #endif

    // MARK: As teclas

    /// (As teclas ficam como num telemóvel também nas línguas que se leem da direita.)
    func move(_ dx: Int, _ dy: Int) -> Bool {
        _ = keys.move(dx, dy, now: clock.start())
        chosen = keys.chosen
        return true
    }

    func ok() {
        // (Com os algarismos de um teclado a bola saiu: a primeira vez só volta.)
        if keys.circle(clock.now).seen <= 0 { _ = keys.move(0, 0, now: clock.start()) } else { press(keys.chosen) }
    }

    func press(_ key: Int) {
        let now = clock.start()
        keys.point(key, now: now)
        chosen = key
        if let digit = keys.press(now) { type(digit) } else { _ = erase() }
    }

    func point(_ key: Int) {
        keys.point(key, now: clock.start())
        chosen = keys.chosen
    }

    /// O dedo saiu: a bola branca só se vê onde se carrega.
    func leave() { keys.hide(clock.start(), after: 0.12) }

    func digit(_ n: Int) -> Bool {
        keys.hide(clock.start())
        type(n)
        return true
    }

    func erase() -> Bool {
        keys.erase(clock.start())
        written = keys.digits.count
        return true
    }

    var spot: (id: String, spoken: String) {
        let digit = PinKeys.digit(chosen).map(String.init)
        return ("pin:" + (digit ?? "erase"), digit ?? model.strings.r("recording_delete"))
    }

    private func type(_ n: Int) {
        guard open, !keys.red(clock.now) else { return }
        wrong = nil
        let whole = keys.type(n, now: clock.start())
        written = keys.digits.count
        guard whole else { return }
        Task { @MainActor in
            // (Primeiro vê-se a última bola encher.)
            try? await Task.sleep(for: .milliseconds(150))
            verify()
        }
    }

    private func verify() {
        guard keys.digits.count == PinKeys.length, !right else { return }
        // (O de quem pergunta pode acabar logo com isto: primeiro o que aqui se vê.)
        right = true
        guard check(keys.digits) else {
            right = false
            keys.wrong(clock.start())
            written = 0
            let why = model.pinRejected()
            wrong = why
            model.island.shake()
            asked += 1
            let mine = asked
            Task { @MainActor in
                try? await Task.sleep(for: .milliseconds(2_600))
                if mine == asked, wrong == why { wrong = nil }
            }
            return
        }
        keys.right(clock.start())
        let island = model.island, line = self.line
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(PinKeys.green))
            island.finish(Self.key, stay: IslandRule.backMs, last: line)
        }
    }

    /// O que a linha diz.
    var line: IslandPart {
        let s = model.strings, lock = right ? IslandColors.green : wrong != nil ? IslandColors.failed : .white
        var part = IslandPart(key: Self.key, title: name, sub: right ? s.r("pin_unlocked") : wrong ?? s.r(open ? "enter_pin" : "pin_locked"), channel: channel)
        let icon = right ? "checkmark" : "lock.fill"
        (part.icon, part.iconColor) = (icon, lock)
        if channel != nil { part.end = .mark(icon, lock) }
        part.spring = right ? IslandSpring(response: 0.50, damping: 0.84) : IslandSpring(response: 0.54, damping: 0.78)
        return part
    }
}

/// Pede o PIN de um canal ou de um grupo ([name], com o logótipo de [channel]) enquanto estiver no ecrã. [check] diz se serve, e faz o que houver a fazer.
struct PinNotice: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var still
    let name: String
    let channel: Channel?
    let onClose: () -> Void
    let check: (String) -> Bool
    @State private var ask: PinAsk?

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .task {
                guard ask == nil else { return }
                let made = PinAsk(model, name: name, channel: channel, check: check), close = onClose
                ask = made
                var part = made.line
                part.panel = IslandPanel(form: PinAsk.key, round: 75, shade: 0.5, keys: made, onBack: { close() }, content: AnyView(PinPanel(ask: made)))
                model.island.set(PinAsk.key, .question, part)
                await made.start(still: still)
            }
            // (Certo: a ilha ainda o diz.)
            .onDisappear { if ask?.right != true { model.island.finish(PinAsk.key) } }
    }
}

/// O que a ilha mostra: a linha, e por baixo dela as bolas e as teclas.
struct PinPanel: View {
    @Environment(\.islandFit) private var fit
    let ask: PinAsk

    var body: some View {
        let gap = fit(22.5), rest = fit(112 + 26 + 51 + 36 + 40) + 2 * fit.top + 3 * gap
        // Num iPhone deitado (ou numa janela baixa) as teclas encolhem, para caberem todas.
        let key = min(fit(117), max(fit(72), (fit.tall - rest) / 4))
        VStack(spacing: 0) {
            IslandLine(part: ask.line, tint: ask.right ? Theme.hex(0x5FE09A) : ask.wrong == nil ? nil : Theme.hex(0xFF8A80), lines: 3).frame(maxWidth: .infinity, alignment: .leading)
            VStack(spacing: 0) {
                PinDots(ask: ask).padding(.top, fit(26))
                PinPadView(ask: ask, key: key, gap: gap).padding(.top, fit(36)).padding(.bottom, fit(40))
            }
            // (Já escritas antes de a linha crescer para lhes dar lugar.)
            .frame(height: ask.open ? nil : 0, alignment: .top)
            .opacity(ask.open ? 1 : 0)
            .clipped()
        }
        // (Sempre com a mesma largura: a linha não muda de sítio com o que diz.)
        .frame(width: max(fit(600), 3 * key + 2 * gap + fit(80)))
    }
}

private struct PinDots: View {
    @Environment(\.islandFit) private var fit
    let ask: PinAsk

    var body: some View {
        let now = ask.clock.now, keys = ask.keys, size = fit(25.5), line = max(1.5, fit(3))
        let color = keys.done ? IslandColors.green : keys.red(now) ? IslandColors.red : .white
        HStack(spacing: fit(36)) {
            ForEach(0..<PinKeys.length, id: \.self) { k in
                ZStack {
                    if keys.full(k, now) { Circle().fill(color).scaleEffect(keys.dotScale(k, now)) } else { Circle().strokeBorder(Color.white.opacity(0.45), lineWidth: line) }
                }
                .frame(width: size, height: size)
            }
        }
        .frame(height: fit(51))
        .opacity(keys.seen(now))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("PIN")
        .accessibilityValue("\(ask.written)/\(PinKeys.length)")
    }
}

private struct PinPadView: View {
    @Environment(\.islandFit) private var fit
    let ask: PinAsk
    let key: CGFloat
    let gap: CGFloat

    private static let places = (0..<PinKeys.keys).filter { $0 != PinKeys.gap }

    var body: some View {
        let now = ask.clock.now, keys = ask.keys, pitch = key + gap, size = CGSize(width: 3 * key + 2 * gap, height: 4 * key + 3 * gap)
        let circle = keys.circle(now), wide = key * (1 - circle.sunk)
        ZStack(alignment: .topLeading) {
            ForEach(Self.places.filter { $0 != PinKeys.erase }, id: \.self) { place in
                Circle().fill(Color.white.opacity(0.125 * keys.keySeen(place, now))).scaleEffect(keys.keyScale(place, now)).frame(width: key, height: key)
                    .offset(x: CGFloat(place % 3) * pitch, y: CGFloat(place / 3) * pitch)
            }
            PopInk(window: CGRect(origin: .zero, size: size), round: 0,
                   pill: CGRect(x: circle.column * pitch + (key - wide) / 2, y: circle.row * pitch + (key - wide) / 2, width: wide, height: wide), pillSeen: circle.seen) { color in
                ZStack(alignment: .topLeading) {
                    ForEach(Self.places, id: \.self) { place in
                        sign(place, color)
                            .opacity(keys.keySeen(place, now))
                            .scaleEffect(keys.keyScale(place, now))
                            .frame(width: key, height: key)
                            .offset(x: CGFloat(place % 3) * pitch, y: CGFloat(place / 3) * pitch)
                    }
                }
            }
        }
        .frame(width: size.width, height: size.height, alignment: .topLeading)
        // (Num telefone as teclas são sempre assim, também em árabe.)
        .environment(\.layoutDirection, .leftToRight)
    }

    @ViewBuilder private func sign(_ place: Int, _ color: Color) -> some View {
        let digit = PinKeys.digit(place)
        let sign = Group {
            if let digit { Text("\(digit)").font(.goat(size: key * 0.42, weight: .medium).monospacedDigit()) } else { Image(systemName: "delete.left").font(.system(size: key * 0.32, weight: .medium)) }
        }
        .foregroundStyle(color)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        #if os(tvOS)
        sign.accessibilityHidden(true)
        #else
        if color == .white {
            Button { ask.press(place) } label: { sign }
                .buttonStyle(PinTouch(ask: ask, place: place))
                .onHover { if $0 { ask.point(place) } }
                .accessibilityLabel(digit.map(String.init) ?? "⌫")
                .accessibilityIdentifier("pin:" + (digit.map(String.init) ?? "erase"))
        } else {
            sign.accessibilityHidden(true)
        }
        #endif
    }
}

#if !os(tvOS)
/// Com o dedo, a bola branca só se vê onde se carrega; o rato leva-a com ele.
private struct PinTouch: ButtonStyle {
    let ask: PinAsk
    let place: Int

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(Circle())
            .onChange(of: configuration.isPressed) { _, on in
                if on { ask.point(place) } else if !Desktop.on { ask.leave() }
            }
    }
}
#endif
