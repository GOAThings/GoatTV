import GoatCore
import QuartzCore
import SwiftUI
#if os(macOS)
import AppKit
#else
import UIKit
#endif

/*
 * Os popups do leitor, iguais em todos os aparelhos: uma forma preta que sai de uma coisa que já lá está e volta para dentro dela, com uma pílula branca que
 * diz onde se está. Os sítios e os movimentos são os partilhados com o Android e o Windows (GoatCore/Popups.swift); aqui só se desenha.
 */

/// O que acontece ao menu depois de se carregar numa linha dele: fecha-se logo; fecha-se primeiro e só depois faz o que tem a fazer; vê-se o visto a passar
/// para ela, e só depois se fecha; ou fica aberto.
enum PopAfter { case close, then, show, stay }

/// Uma linha de um popup, ou uma das escolhas dele. É a mesma com o rato, o dedo, o teclado ou o comando.
struct PopItem: Identifiable {
    /// A mesma linha tem sempre o mesmo nome, ainda que mude o que diz.
    let id: String
    var title: String
    /// O que se diz dela a quem ouve o ecrã, se não for só o título.
    var spoken: String?
    var icon: String?
    /// O que está escolhido, do outro lado da linha.
    var value: String?
    /// É a de agora: tem o visto.
    var on = false
    /// A página que se abre no lugar desta.
    var into: String?
    /// O canal de que é a linha: o logótipo dele fica no lugar do ícone.
    var logo: Channel?
    var after = PopAfter.close
    var act: () -> Void = {}
}

/// Um campo onde se escreve, no lugar do título de uma página: o que lá está, o que diz vazio, e quem quer saber.
struct PopField {
    let text: String
    let prompt: String
    /// Escreve-se logo nele.
    var now = true
    let write: (String) -> Void
}

/// Uma página de um popup: o título e as linhas, da mais perto do botão para a mais longe. [note]: o que dizer quando não há nenhuma.
struct PopPage {
    var title: String
    var icon: String?
    var items: [PopItem]
    var note: String?
    /// A linha onde se começa.
    var start = 0
    var field: PopField?

    /// A que tem o visto, ou a primeira.
    var current: Int { items.firstIndex { $0.on } ?? 0 }
    /// O que muda o tamanho do que está escrito. (Com muitas linhas a largura é sempre a mesma.)
    var facts: [String] {
        (items.count > GrowMenu.many ? ["\(items.count)", items[0].id] : items.map { "\($0.id)|\($0.title)|\($0.value ?? "")|\($0.on)" }) + [note ?? "", title]
    }
}

/// Uma tecla do teclado ou do comando, para o popup que está aberto.
enum PopKey { case up, down, left, right, enter, back }

/// As medidas dos popups em cada aparelho: as letras e as linhas são do tamanho das da barra de onde saem.
struct PopSizes: Equatable {
    /// A pílula branca (e cada linha), o que fica entre duas, dos lados, antes e depois das linhas, e por baixo do pé.
    var pill: CGFloat, gap: CGFloat, side: CGFloat, pad: CGFloat, foot: CGFloat
    /// Os cantos da forma.
    var round: CGFloat
    /// Numa linha: da ponta da pílula ao ícone, o lugar do ícone, dele ao nome, e o tamanho das letras, do valor e do ícone.
    var inside: CGFloat, icon: CGFloat, beside: CGFloat, text: CGFloat, value: CGFloat, symbol: CGFloat
    /// A menor e a maior largura, e a distância às pontas do ecrã.
    var narrow: CGFloat, wide: CGFloat, edge: CGFloat
    /// Cresce para baixo, se couber (e não para cima).
    var down = false

    #if os(tvOS)
    /// Quanto fica do que um popup esconde: na TV, sem nada, o foco não podia voltar a tempo para lá.
    static let unseen = 0.015
    #else
    static let unseen = 0.0
    #endif

    /// Para um dedo: cada linha tem 44 pontos.
    static let finger = PopSizes(pill: 44, gap: 2, side: 8, pad: 10, foot: 3, round: 30, inside: 17, icon: 22, beside: 12, text: 16, value: 15, symbol: 16,
                                 narrow: 272, wide: 420, edge: 10)
    /// O mesmo num telemóvel, onde quase tudo sai de cima do ecrã.
    static let phone = PopSizes(pill: 46, gap: 2, side: 8, pad: 10, foot: 3, round: 30, inside: 17, icon: 22, beside: 12, text: 16, value: 15, symbol: 16,
                                narrow: 286, wide: 350, edge: 10, down: true)
    /// Para um rato.
    static let mouse = PopSizes(pill: 38, gap: 2, side: 6, pad: 8, foot: 4, round: 25, inside: 14, icon: 22, beside: 10, text: 14.5, value: 14, symbol: 14,
                                narrow: 236, wide: 380, edge: 10)
    /// Numa TV, com o comando (as medidas dos filmes, de 1280, vezes 1,5).
    static let remote = PopSizes(pill: 69, gap: 3, side: 12, pad: 15, foot: 5, round: 45, inside: 27, icon: 36, beside: 20, text: 27, value: 25, symbol: 26,
                                 narrow: 440, wide: 720, edge: 54)

    #if os(tvOS)
    static let here = remote
    #elseif os(macOS)
    static let here = mouse
    #else
    static let here = MainActor.assumeIsolated { UIDevice.current.userInterfaceIdiom == .phone } ? phone : finger
    #endif

    var pitch: CGFloat { pill + gap }
}

enum PopColors {
    /// As letras por baixo da pílula branca.
    static let ink = Color(red: 11 / 255, green: 12 / 255, blue: 16 / 255)
}

/// A forma preta: uma sombra macia, o preto e uma orla muito fina.
struct PopBlack: View {
    let box: CGRect
    let round: CGFloat
    var edge = 1.0, seen = 1.0

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: max(0, min(round, min(box.width, box.height) / 2)), style: .continuous)
        shape.fill(Color.black)
            .overlay { shape.strokeBorder(Color.white.opacity(0.11 * edge), lineWidth: 1) }
            .shadow(color: .black.opacity(0.42 * edge), radius: 20, y: 9)
            .frame(width: max(1, box.width), height: max(1, box.height))
            .offset(x: box.minX, y: box.minY)
            .opacity(seen)
            .allowsHitTesting(false)
    }
}

/// O que está escrito num popup, com a pílula branca por cima: o que ela tapa vê-se escuro. [ink] escreve tudo numa cor, contado do canto da camada.
struct PopInk<Ink: View>: View {
    /// A parte da camada que se vê, e os cantos dela.
    let window: CGRect
    let round: CGFloat
    let pill: CGRect
    var pillSeen = 1.0
    @ViewBuilder let ink: (Color) -> Ink

    var body: some View {
        ZStack(alignment: .topLeading) {
            ink(.white)
                .offset(x: -window.minX, y: -window.minY)
                .frame(width: max(1, window.width), height: max(1, window.height), alignment: .topLeading)
            if pill.width > 1, pillSeen > 0 {
                ink(PopColors.ink)
                    .offset(x: -pill.minX, y: -pill.minY)
                    .frame(width: pill.width, height: max(1, pill.height), alignment: .topLeading)
                    .background(Color.white)
                    .clipShape(RoundedRectangle(cornerRadius: pill.height / 2, style: .continuous))
                    .offset(x: pill.minX - window.minX, y: pill.minY - window.minY)
                    .opacity(pillSeen)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
            }
        }
        .frame(width: max(1, window.width), height: max(1, window.height), alignment: .topLeading)
        .clipShape(RoundedRectangle(cornerRadius: max(0, round), style: .continuous))
        .offset(x: window.minX, y: window.minY)
    }
}

/// O que uma linha diz: o ícone, o nome, o que está escolhido, e o visto se é a de agora.
struct PopRow: View {
    let item: PopItem
    let sizes: PopSizes
    let color: Color
    var check: CGFloat = 1

    var body: some View {
        HStack(spacing: sizes.beside) {
            if let channel = item.logo {
                PopLogo(channel: channel, wide: sizes.pill * PopLogo.wide)
            } else if let icon = item.icon {
                Image(systemName: icon).font(.system(size: sizes.symbol, weight: .semibold)).frame(width: sizes.icon)
            }
            Text(item.title).font(.goat(size: sizes.text, weight: .semibold)).frame(maxWidth: .infinity, alignment: .leading)
            if let value = item.value { Text(value).font(.goat(size: sizes.value, weight: .medium)).monospacedDigit().opacity(0.66).fixedSize() }
            if item.on { Image(systemName: "checkmark").font(.system(size: sizes.symbol * 0.9, weight: .bold)).frame(width: sizes.icon).scaleEffect(check) }
        }
        .lineLimit(1)
        .foregroundStyle(color)
        .padding(.horizontal, sizes.side + sizes.inside)
    }
}

/// O logótipo de um canal numa linha, numa placa dele: assim vê-se no preto e por baixo da pílula branca. A de um que é escuro e não tem fundo próprio é clara.
struct PopLogo: View {
    let channel: Channel
    let wide: CGFloat
    @State private var measured = false

    /// Que parte da altura de uma linha ele tem de largura.
    static let wide: CGFloat = 0.93
    private static let plate = Color(red: 0x24 / 255, green: 0x27 / 255, blue: 0x2F / 255), light = Color(red: 0xE9 / 255, green: 0xEB / 255, blue: 0xF0 / 255)

    var body: some View {
        let url = channel.logo.flatMap(URL.init(string:)), dark = measured || url.flatMap(LogoTone.cached) == true, tall = wide * 0.66
        ChannelLogo(url: url, name: channel.name, size: CGSize(width: wide * 0.78, height: tall * 0.72))
            .frame(width: wide, height: tall)
            .background(dark ? Self.light : Self.plate, in: RoundedRectangle(cornerRadius: tall * 0.28, style: .continuous))
            .task(id: url) {
                measured = false
                if let url { measured = await LogoTone.isDark(url) }
            }
    }
}

/// Um botão que se vê só no que está desenhado por baixo dele; diz logo quando se carrega.
struct PopTouch: ButtonStyle {
    let pressed: () -> Void

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(Rectangle())
            .onChange(of: configuration.isPressed) { _, on in if on { pressed() } }
    }
}

#if os(tvOS)
/// Com o comando: fica com o foco enquanto um popup está aberto, e dá-lhe as teclas. Não se vê: quem diz onde se está é a pílula branca.
struct PopRemote: View {
    /// O nome da linha em que se está, para os testes, e o que se diz dela a quem ouve o ecrã.
    let id: String
    let spoken: String
    /// Voltar é do sistema: sai da app.
    var leaves = false
    /// Abriu-se com OK mantido: largá-lo não é carregar na primeira linha.
    var fromHold = false
    /// Não larga o foco: quem está por trás (o guia, quando o menu dele se recolhe) pedia-o de volta, e as teclas iam para lá.
    var keeps = false
    /// OK mantido; false: não faz nada, e largá-lo é carregar nele.
    var hold: () -> Bool = { false }
    let key: (PopKey) -> Void
    @FocusState private var focused: Bool
    /// OK já foi carregado com isto aberto, e já fez o que tinha a fazer, mantido.
    @State private var down = false
    @State private var held = false

    var body: some View {
        Button {
            defer { held = false }
            if !held, down || !fromHold { key(.enter) }
        } label: { Color.black.opacity(0.001).frame(maxWidth: .infinity, maxHeight: .infinity) }
            .buttonStyle(PopRemoteStyle { on in if on { (down, held) = (true, false) } })
            // (Um toque curto de mais para o botão chegar a mostrar-se carregado também é carregar.)
            .background { if fromHold { PressStart { (down, held) = (true, false) } } }
            .simultaneousGesture(LongPressGesture(minimumDuration: 0.6).onEnded { _ in held = hold() })
            .focused($focused)
            .accessibilityLabel(spoken)
            .accessibilityIdentifier(id)
            .onMoveCommand { direction in
                switch direction {
                case .up: key(.up)
                case .down: key(.down)
                case .left: key(.left)
                case .right: key(.right)
                @unknown default: break
                }
            }
            .onExitCommand(perform: leaves ? nil : { key(.back) })
            .onAppear { DispatchQueue.main.async { focused = true } }
            // (Pedido ao mesmo tempo pelos dois, ficava para o último: volta-se a ver, enquanto isto cá está.)
            .task {
                while keeps, !Task.isCancelled {
                    if !focused { focused = true }
                    try? await Task.sleep(for: .milliseconds(120))
                }
            }
    }
}

extension PopRemote {
    /// Numa página com linhas: a [chosen] é a de agora.
    init(name: String, page: PopPage, chosen: Int, fromHold: Bool = false, key: @escaping (PopKey) -> Void) {
        let item = page.items.indices.contains(chosen) ? page.items[chosen] : nil
        self.init(id: name + ":" + (item?.id ?? ""), spoken: item?.spoken ?? item?.title ?? page.title, fromHold: fromHold, key: key)
    }
}

private struct PopRemoteStyle: ButtonStyle {
    let pressed: (Bool) -> Void

    func makeBody(configuration: Configuration) -> some View { configuration.label.onChange(of: configuration.isPressed) { _, on in pressed(on) } }
}

/// OK a ser carregado de novo, esteja o foco onde estiver: o que já estava carregado quando isto apareceu não conta. Só vê: a tecla segue para quem é.
private struct PressStart: UIViewRepresentable {
    let act: () -> Void

    func makeUIView(context: Context) -> Catcher { Catcher() }
    func updateUIView(_ view: Catcher, context: Context) { view.act = act }

    final class Catcher: UIView, UIGestureRecognizerDelegate {
        var act: () -> Void = {}
        private var press: UILongPressGestureRecognizer?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if let press { press.view?.removeGestureRecognizer(press) }
            press = nil
            guard let window else { return }
            let press = UILongPressGestureRecognizer(target: self, action: #selector(pressed))
            press.minimumPressDuration = 0
            press.allowedPressTypes = [NSNumber(value: UIPress.PressType.select.rawValue)]
            press.cancelsTouchesInView = false
            press.delegate = self
            window.addGestureRecognizer(press)
            self.press = press
        }

        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

        @objc private func pressed(_ recognizer: UILongPressGestureRecognizer) { if recognizer.state == .began { act() } }
    }
}
#endif

/// Uma coisa escrita, no sítio dela a contar do canto da camada: o que diz lê-se do lado da língua, mas os sítios contam-se sempre da esquerda.
struct PopPlace: ViewModifier {
    let x: CGFloat
    let y: CGFloat
    let width: CGFloat
    let height: CGFloat
    var seen = 1.0
    let rtl: Bool

    func body(content: Content) -> some View {
        content
            .frame(width: max(0, width), height: max(0, height), alignment: .leading)
            .environment(\.layoutDirection, rtl ? .rightToLeft : .leftToRight)
            .opacity(seen)
            .offset(x: x, y: y)
    }
}

#if !os(tvOS)
/// O dedo num popup que desliza. A linha vai atrás do dedo, e por isso o botão dela achava que se tinha carregado nele: largar depois de deslizar não escolhe
/// nada. E as linhas ainda andam um bocado depois de se largar, como numa lista; pousar o dedo pára-as.
@MainActor
final class PopFinger {
    private let clock = PopClock()
    /// Quanto as linhas ainda andam por segundo, depois de o dedo sair.
    private var speed: CGFloat = 0
    private var slid = false
    private var caught = false
    private var turns = 0

    func down() {
        caught = speed != 0
        speed = 0
    }

    func drag() {
        if !slid { turns += 1 }
        (slid, speed) = (true, 0)
    }

    /// Largou-se a [speed] pontos por segundo; [slide] diz se as linhas ainda andaram.
    func up(_ speed: CGFloat, _ slide: @escaping (CGFloat) -> Bool) {
        // (O botão da linha também só agora sabe que o dedo saiu: ainda tem de o encontrar a deslizar.)
        let turn = turns
        Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(100))
            if let self, self.turns == turn { self.slid = false }
        }
        guard abs(speed) > 80 else { return }
        self.speed = speed
        var last = clock.start()
        clock.tick = { [weak self] now in
            guard let self, self.speed != 0 else { return false }
            let time = min(now - last, 0.05)
            last = now
            // (A travagem de uma lista do sistema.)
            if !slide(self.speed * CGFloat(time)) && time > 0 { self.speed = 0 }
            self.speed *= CGFloat(pow(0.998, time * 1000))
            if abs(self.speed) < 20 { self.speed = 0 }
            return self.speed != 0
        }
    }

    /// Carregou-se mesmo na linha, e não foi só o fim de um movimento.
    func tapped() -> Bool {
        defer { caught = false }
        return !slid && !caught
    }
}

/// Deslizar o que não cabe num popup, com o dedo ou com a roda do rato. [slide]: devolve se alguma coisa andou.
struct PopSlides: ViewModifier {
    let on: Bool
    /// Onde a forma está: só conta em cima dela.
    let box: CGRect
    var across = false
    let finger: PopFinger
    let slide: (CGFloat) -> Bool
    @GestureState private var dragging = false
    @State private var last: CGFloat = 0
    @State private var speed: CGFloat = 0
    @State private var moved = 0.0

    func body(content: Content) -> some View {
        content
            .simultaneousGesture(DragGesture(minimumDistance: 12).updating($dragging) { _, on, _ in on = true }.onChanged { drag in
                finger.drag()
                let to = across ? drag.translation.width : drag.translation.height
                _ = slide(to - last)
                (last, speed, moved) = (to, across ? drag.velocity.width : drag.velocity.height, CACurrentMediaTime())
            }, including: on ? .all : .subviews)
            // (Assim também acaba se o sistema ficar com o gesto. Parado antes de largar, não há balanço.)
            .onChange(of: dragging) { _, on in
                guard !on else { return }
                finger.up(CACurrentMediaTime() - moved < 0.08 ? speed : 0, slide)
                (last, speed) = (0, 0)
            }
            #if os(macOS)
            .background { if on { PopWheel(box: box, across: across) { _ = slide($0) } } }
            #endif
    }
}
#endif

#if os(macOS)
/// A roda do rato em cima de um popup.
private struct PopWheel: NSViewRepresentable {
    let box: CGRect
    let across: Bool
    let slide: (CGFloat) -> Void

    func makeNSView(context: Context) -> Listener { Listener() }
    func updateNSView(_ view: Listener, context: Context) { (view.box, view.across, view.slide) = (box, across, slide) }

    final class Listener: NSView {
        var box = CGRect.zero, across = false
        var slide: (CGFloat) -> Void = { _ in }
        private var monitor: Any?

        override var isFlipped: Bool { true }
        /// (Só ouve a roda: os cliques são de quem está por cima.)
        override func hitTest(_ point: NSPoint) -> NSView? { nil }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if let monitor { NSEvent.removeMonitor(monitor) }
            monitor = nil
            guard window != nil else { return }
            monitor = NSEvent.addLocalMonitorForEvents(matching: .scrollWheel) { [weak self] event in
                MainActor.assumeIsolated { self?.turned(event) ?? false } ? nil : event
            }
        }

        private func turned(_ event: NSEvent) -> Bool {
            guard let window, event.window === window, box.contains(convert(event.locationInWindow, from: nil)) else { return false }
            let by = across && abs(event.scrollingDeltaX) > abs(event.scrollingDeltaY) ? event.scrollingDeltaX : event.scrollingDeltaY
            slide(by * (event.hasPreciseScrollingDeltas ? 1 : 14))
            return true
        }
    }
}
#endif

#if os(tvOS)
/// Enquanto a ilha espera uma resposta (um PIN, uma pergunta), as teclas do comando são dela, esteja o que estiver por trás.
struct IslandRemote: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let island = model.island, spot = island.spot
        PopRemote(id: spot.id, spoken: spot.spoken, leaves: !island.hasBack, keeps: true, hold: island.hold) { key in
            switch key {
            case .up: _ = island.move(0, -1)
            case .down: _ = island.move(0, 1)
            case .left: _ = island.move(-1, 0)
            case .right: _ = island.move(1, 0)
            case .enter: island.press()
            case .back: island.back()
            }
        }
        .ignoresSafeArea()
    }
}
#endif
