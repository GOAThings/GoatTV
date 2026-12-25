import AVKit
import GoatCore
import SwiftUI
import UIKit

/*
 * O que os ecrãs de Wide/ e os partilhados pedem a cada aparelho, no iPad (e, no pouco que lhe toca, no iPhone): o dedo em vez do rato, a
 * janela pequena do sistema e os botões de cima em ecrã inteiro. No Mac são os mesmos nomes, em Mac/MacPlatform.swift e
 * Mac/MacDesktop.swift.
 */

enum Desktop {
    /// Uma janela de computador? Não.
    static let on = false
    static let system = "iPadOS"
    /// A altura do princípio de cada página, com a procura, e o que ela acrescenta à margem de cima.
    static let bar: CGFloat = 60
    static let strip: CGFloat = 60
    /// A largura do menu: inteiro, e só com os ícones.
    static let menu: CGFloat = 236
    static let rail: CGFloat = 76
    /// A partir de que largura da janela a lista dos canais fica ao lado da imagem, e quanto ocupa. (As dos tablets Android, ver
    /// TabletFrame.kt.)
    static let beside: CGFloat = 900
    static func list(_ window: CGFloat) -> CGFloat { window < 1100 ? 300 : 342 }
    /// O tamanho de um botão: para um dedo, nunca menos de 44 pontos.
    static func touch(_ size: CGFloat) -> CGFloat { max(size, 44) }
}

/// Alguém ouve o ecrã em vez de o ver (VoiceOver), ou anda nele com um botão (Switch Control): o que está tapado não se faz sequer, para não dar com ele.
@MainActor @Observable
final class ScreenReader {
    private static let shared = ScreenReader()
    static var on: Bool { shared.running }
    private var running = ScreenReader.now

    private init() {
        for change in [UIAccessibility.voiceOverStatusDidChangeNotification, UIAccessibility.switchControlStatusDidChangeNotification] {
            NotificationCenter.default.addObserver(forName: change, object: nil, queue: .main) { _ in MainActor.assumeIsolated { ScreenReader.shared.running = ScreenReader.now } }
        }
    }

    private static var now: Bool {
        #if DEBUG
        // ("-ScreenReader 1": para os testes, que não têm um a sério.)
        if UserDefaults.standard.bool(forKey: "ScreenReader") { return true }
        #endif
        return UIAccessibility.isVoiceOverRunning || UIAccessibility.isSwitchControlRunning
    }
}

// MARK: O modo do sistema

extension Looks {
    static func systemIsLight() -> Bool { UIScreen.main.traitCollection.userInterfaceStyle == .light }
}

/// Dá à janela o modo das cores escolhidas (as horas, o teclado e as folhas do sistema vão com ele) e segue o do sistema, que é o da cena.
/// (O preferredColorScheme do SwiftUI muda o da cena toda: já não se sabia qual era o do sistema.)
struct SystemLook: UIViewRepresentable {
    /// As cores em uso são claras.
    let light: Bool

    final class Watcher: UIView {
        var light = false { didSet { dress() } }
        private weak var scene: UIWindowScene?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            dress()
            guard let scene = window?.windowScene, scene !== self.scene else { return }
            self.scene = scene
            Self.read(scene)
            scene.registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (scene: UIWindowScene, _: UITraitCollection) in Self.read(scene) }
        }

        private func dress() { window?.overrideUserInterfaceStyle = light ? .light : .dark }

        private static func read(_ scene: UIWindowScene) {
            let light = scene.traitCollection.userInterfaceStyle == .light
            if Looks.shared.systemLight != light { Looks.shared.systemLight = light }
        }
    }

    func makeUIView(context: Context) -> Watcher {
        let view = Watcher()
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ uiView: Watcher, context: Context) { uiView.light = light }
}

// MARK: A janela

extension GeometryProxy {
    /// Ver EnvironmentValues.windowButtons (só na vista que enche a janela).
    var windowButtons: CGSize {
        guard #available(iOS 26.0, *) else { return .zero }
        // A encher o ecrã, os botões só aparecem com o menu do iPad, puxado de cima: não tapam nada.
        let i = safeAreaInsets, screen = UIScreen.main.bounds.size
        if size.width + i.leading + i.trailing >= screen.width, size.height + i.top + i.bottom >= screen.height { return .zero }
        return containerCornerInsets.topLeading
    }
}

/// (Uma janela do iPad arrasta-se pelo cimo, que é do sistema.)
struct WindowDrag: View {
    var onDouble: (() -> Void)?
    var body: some View { Color.clear.allowsHitTesting(false) }
}

extension View {
    /// Uma página que ocupa a janela sozinha (juntar a primeira lista): num computador fica numa coluna, com os botões dela.
    func desktopPage() -> some View { self }

    /// (O vídeo já enche o ecrã sozinho, ver PadMain.)
    func desktopFullScreen(_ expanded: Binding<Bool>) -> some View { self }

    /// (Não há uma barra de menus.)
    func menuBar(press: @escaping (PlayerKey) -> Bool, open: @escaping (PadPage) -> Void, search: @escaping () -> Void) -> some View { self }

    /// O volume é o do iPad.
    func appVolume(_ model: AppModel) -> some View { self }

    /// O Esc de um teclado ligado ao iPad, a escrever num campo.
    func onEscape(_ action: @escaping () -> Void) -> some View {
        onKeyPress(.escape) {
            action()
            return .handled
        }
    }

    func searchKeyboard() -> some View { submitLabel(.search).autocorrectionDisabled().textInputAutocapitalization(.never) }

    /// O espaço que uma página deixa no fim, para o mini-leitor não tapar as últimas linhas.
    func pageRoom(_ height: CGFloat) -> some View { safeAreaInset(edge: .bottom, spacing: 0) { Color.clear.frame(height: height) } }

    /// O fundo de uma página dentro de um NavigationStack: vê-se o que está por trás dela (ver RootBackdrop). [on]: não está numa folha.
    @ViewBuilder func pageGround(_ on: Bool = true) -> some View {
        if Looks.phone || !on { background(on ? Theme.page : .clear) } else { containerBackground(.clear, for: .navigation) }
    }

    /// Os cantos de uma folha aberta a partir do leitor. (Desde o iOS 26 as do sistema já são redondas, e as de baixo seguem o ecrã.)
    @ViewBuilder func playerSheet() -> some View {
        if #available(iOS 26, *) { self } else { presentationCornerRadius(TouchCorners.player.sheet) }
    }
}

// MARK: O dedo e os menus

enum Pointer {
    @MainActor static func hide() {}
    /// (Com o dedo, um toque é sempre só um.)
    @MainActor static var secondClick: Bool { false }
}

/// (Os menus do sistema do iPad não dizem quando abrem nem quando fecham; por cima do vídeo os cartões são nossos, ver HudCards.)
@MainActor
final class OpenMenus {
    static let shared = OpenMenus()
    let open = false
}

/// Tudo o que está escrito no campo onde se está fica escolhido.
@MainActor func selectAllText() { UIApplication.shared.sendAction(#selector(UIResponderStandardEditActions.selectAll(_:)), to: nil, from: nil, for: nil) }

/// Com um teclado ligado ao iPad: as teclas do leitor que o sistema não usa. Só com o canal em grande.
struct PlayerKeys: View {
    let on: Bool
    /// Há um popup aberto: as setas e o Enter são dele.
    var pop = false
    /// Está-se a escrever um PIN: os algarismos e o apagar.
    var digits = false
    /// (Só no Mac.)
    var field = false
    let handle: (PlayerKey) -> Bool

    var body: some View {
        if on {
            ZStack {
                key(.pause, .space)
                key(.previousChannel, .upArrow, .command)
                key(.nextChannel, .downArrow, .command)
                key(.fullScreen, "f")
                key(.channels, "l")
                key(.guide, "g")
                key(.record, "r")
                key(.leave, .escape)
                if pop {
                    key(.louder, .upArrow)
                    key(.quieter, .downArrow)
                    key(.back, .leftArrow)
                    key(.forward, .rightArrow)
                    key(.choose, .return)
                }
                if digits {
                    ForEach(0..<10, id: \.self) { key(.digit($0), KeyEquivalent(Character("\($0)"))) }
                    key(.lastChannel, .delete)
                }
            }
            .opacity(0)
            .accessibilityHidden(true)
        }
    }

    private func key(_ key: PlayerKey, _ shortcut: KeyEquivalent, _ with: EventModifiers = []) -> some View {
        Button("") { _ = handle(key) }.keyboardShortcut(shortcut, modifiers: with)
    }
}

@MainActor func soundKey(_ key: PlayerKey) -> Bool { false }

// MARK: Por cima do vídeo

/// A janela pequena é a do sistema (Picture in Picture): sai da app e volta com o botão dela.
@MainActor
final class SmallWindow {
    static let shared = SmallWindow()
    let open = false

    func show(_ model: AppModel, onBack: @escaping () -> Void, onClose: @escaping () -> Void) { model.player.pictureInPicture?.startPictureInPicture() }
    func close() {}
}

struct StageExtras: View {
    let hud: HudModel
    let full: Bool

    var body: some View { EmptyView() }
}

/// O fim da barra dos botões: o AirPlay, a janela pequena e o ecrã inteiro (nele, o botão que sai).
struct HudEnds: View {
    @Environment(AppModel.self) private var model
    let full: Bool
    let size: HudSize
    let fit: HudFit
    let hud: HudModel
    let actions: PlayerActions

    static let sizes = [true]
    static func width(_ size: HudSize, _ edge: CGFloat, whole: Bool) -> CGFloat { 17 + 3 * (size.glyph + 2 * edge + HudSize.gap) }

    var body: some View {
        let s = model.strings, edge = min(fit.edge, size.tight)
        Rectangle().fill(OnPicture.text.opacity(0.18)).frame(width: 1, height: size.bar * 0.46).padding(.horizontal, 8)
        AirPlayButton().frame(width: size.glyph + 2 * edge, height: size.button)
        if model.player.pictureInPicture != nil { button("pip.enter", s.r("picture_in_picture"), edge, actions.smallWindow) }
        button(full ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right", s.r(full ? "leave_full_screen" : "full_screen"), edge, actions.fullScreen)
    }

    private func button(_ symbol: String, _ title: String, _ edge: CGFloat, _ action: @escaping () -> Void) -> some View {
        HudBarButton(symbol: symbol, title: title, size: size, edge: edge, named: false) {
            action()
            hud.touch()
        }
    }
}

// MARK: A grelha do guia

/// Onde a grelha do guia está, e para onde se manda: fala com a vista do sistema que está por baixo da do SwiftUI. (Pelo ScrollPosition dele,
/// pedir um sítio aonde não se chega, como puxar os nomes de um grupo com poucos canais, deixava a app sem responder.)
@MainActor
final class GuideScroll: NSObject {
    private weak var view: UIScrollView?
    /// Pedido antes de haver grelha: vai-se para lá assim que ela tiver tamanho.
    private var asked: CGPoint?
    private var link: CADisplayLink?
    private var flight: (from: CGPoint, to: CGPoint, start: CFTimeInterval, time: CFTimeInterval)?

    fileprivate var offset: CGPoint { view?.contentOffset ?? .zero }

    fileprivate func attach(_ view: UIScrollView) {
        // Desliza numa direção de cada vez.
        view.isDirectionalLockEnabled = true
        self.view = view
        settle()
    }

    fileprivate func settle() {
        guard let asked, let view, view.contentSize.width > 0, view.bounds.width > 0 else { return }
        self.asked = nil
        view.contentOffset = reach(asked, view)
    }

    /// O sítio mais perto de [point] aonde se chega.
    private func reach(_ point: CGPoint, _ view: UIScrollView) -> CGPoint {
        let inset = view.adjustedContentInset, size = view.contentSize, room = view.bounds.size
        return CGPoint(x: min(max(0, point.x), max(0, size.width + inset.right - room.width)), y: min(max(0, point.y), max(0, size.height + inset.bottom - room.height)))
    }

    /// Já, sem deslizar.
    func move(to point: CGPoint) {
        land()
        guard let view, view.contentSize.width > 0, view.bounds.width > 0 else { return asked = point }
        view.setContentOffset(reach(point, view), animated: false)
    }

    /// Para o lado (outra hora) vai a deslizar; para outro grupo, já.
    func scrollTo(point: CGPoint) {
        if abs(point.y - offset.y) < 1 { glide(to: point, 0.4) } else { move(to: point) }
    }

    /// Vai a deslizar, a travar. (Com a animação do sistema, os nomes e as horas só sabiam onde ela acabava.)
    fileprivate func glide(to point: CGPoint, _ time: CFTimeInterval = 0.7) {
        guard let view else { return }
        let to = reach(point, view)
        guard to != view.contentOffset else { return }
        flight = (view.contentOffset, to, CACurrentMediaTime(), time)
        guard link == nil else { return }
        let new = CADisplayLink(target: self, selector: #selector(step))
        new.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        new.add(to: .main, forMode: .common)
        link = new
    }

    @objc private func step() {
        // (Um dedo na grelha pára-a.)
        guard let flight, let view, !view.isTracking else { return land() }
        let t = min(1, (CACurrentMediaTime() - flight.start) / flight.time), done = 1 - pow(1 - t, 3)
        view.contentOffset = CGPoint(x: flight.from.x + (flight.to.x - flight.from.x) * done, y: flight.from.y + (flight.to.y - flight.from.y) * done)
        if t == 1 { land() }
    }

    private func land() {
        link?.invalidate()
        (link, flight) = (nil, nil)
    }
}

extension View {
    /// Liga a grelha a [scroll]. [shown] diz o que interessa do que se vê (só quando muda se chama [onShown]); [onMove] recebe todos os
    /// movimentos.
    func guideScroll<T: Equatable>(_ scroll: GuideScroll, shown: @escaping (CGRect) -> T, onShown: @escaping (T) -> Void, onMove: @escaping (CGPoint) -> Void) -> some View {
        onScrollGeometryChange(for: T.self) { shown($0.visibleRect) } action: { _, new in onShown(new) }
            // (Assim que a grelha tem tamanho.)
            .onScrollGeometryChange(for: CGSize.self) { CGSize(width: $0.contentSize.width, height: $0.containerSize.width) } action: { _, _ in scroll.settle() }
            .onScrollGeometryChange(for: CGPoint.self) { $0.contentOffset } action: { _, new in onMove(new) }
    }

    /// Um sítio preso ao lado (ou por cima) da grelha: arrastá-lo leva-a com ele.
    func guideHandle(_ scroll: GuideScroll, _ axis: Axis) -> some View { modifier(GuideHandle(scroll: scroll, axis: axis)) }

    /// No que está dentro da grelha: é daqui que se encontra a vista do sistema.
    func guideContent(_ scroll: GuideScroll) -> some View { background(Finder(scroll: scroll)) }
}

private struct GuideHandle: ViewModifier {
    let scroll: GuideScroll
    let axis: Axis
    @State private var from: CGPoint?

    private func point(_ start: CGPoint, _ moved: CGSize) -> CGPoint {
        axis == .vertical ? CGPoint(x: start.x, y: max(0, start.y - moved.height)) : CGPoint(x: max(0, start.x - moved.width), y: start.y)
    }

    func body(content: Content) -> some View {
        content.contentShape(Rectangle()).highPriorityGesture(DragGesture(minimumDistance: 8)
            .onChanged { drag in
                let start = from ?? scroll.offset
                from = start
                scroll.move(to: point(start, drag.translation))
            }
            .onEnded { drag in
                scroll.glide(to: point(from ?? scroll.offset, drag.predictedEndTranslation))
                from = nil
            })
    }
}

private struct Finder: UIViewRepresentable {
    let scroll: GuideScroll

    final class Seeker: UIView {
        var scroll: GuideScroll?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            guard window != nil else { return }
            var view = superview
            while let v = view {
                if let found = v as? UIScrollView {
                    scroll?.attach(found)
                    return
                }
                view = v.superview
            }
        }
    }

    func makeUIView(context: Context) -> Seeker {
        let view = Seeker()
        view.scroll = scroll
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ uiView: Seeker, context: Context) {}
}

#if DEBUG
/// Nas versões de teste, "-PadWidth 400" mostra a app numa coluna dessa largura, como ao lado de outra (Split View): só para as imagens.
struct TestWidth: ViewModifier {
    private let width = CGFloat(UserDefaults.standard.double(forKey: "PadWidth"))

    @ViewBuilder func body(content: Content) -> some View {
        if width > 0 {
            content.environment(\.horizontalSizeClass, .compact).frame(width: width).frame(maxWidth: .infinity, alignment: .leading)
        } else {
            content
        }
    }
}
#endif
