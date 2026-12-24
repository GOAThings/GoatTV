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
        if #available(iOS 26, *) { self } else { presentationCornerRadius(Corners.player.sheet) }
    }

    /// O fundo de um balão, também na seta dele.
    func balloonLook() -> some View {
        foregroundStyle(Theme.text).presentationBackground(Theme.balloon).presentationCompactAdaptation(.popover)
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

/// Onde a grelha do guia está, e para onde se manda.
@MainActor @Observable
final class GuideScroll {
    fileprivate var position = ScrollPosition()
    @ObservationIgnored fileprivate var offset = CGPoint.zero
    /// Até onde se pode deslizar; nil: ainda não se sabe.
    @ObservationIgnored fileprivate var limit: CGPoint?

    /// (Um sítio aonde não se chega o SwiftUI tentava-o sempre outra vez, e a app deixava de responder.)
    private func reach(_ point: CGPoint) -> CGPoint {
        guard let limit else { return point }
        return CGPoint(x: min(max(0, point.x), limit.x), y: min(max(0, point.y), limit.y))
    }

    /// Já, sem deslizar.
    func move(to point: CGPoint) {
        let to = reach(point)
        if to != offset { position.scrollTo(point: to) }
    }

    /// Para o lado (outra hora) vai a deslizar; para outro grupo, já.
    func scrollTo(point: CGPoint) {
        guard abs(point.y - offset.y) < 1 else { return move(to: point) }
        glide(to: point, .smooth(duration: 0.4))
    }

    /// Larga-se com balanço.
    fileprivate func glide(to point: CGPoint, _ how: Animation = .easeOut(duration: 0.7)) {
        let to = reach(point)
        if to != offset { withAnimation(how) { position.scrollTo(point: to) } }
    }
}

extension View {
    /// Liga a grelha a [scroll]. [shown] diz o que interessa do que se vê (só quando muda se chama [onShown]); [onMove] recebe todos os
    /// movimentos.
    func guideScroll<T: Equatable>(_ scroll: GuideScroll, shown: @escaping (CGRect) -> T, onShown: @escaping (T) -> Void, onMove: @escaping (CGPoint) -> Void) -> some View {
        scrollPosition(Binding(get: { scroll.position }, set: { scroll.position = $0 }))
            .onScrollGeometryChange(for: T.self) { shown($0.visibleRect) } action: { _, new in onShown(new) }
            .onScrollGeometryChange(for: CGPoint.self) { g in
                CGPoint(x: max(0, g.contentSize.width + g.contentInsets.trailing - g.containerSize.width), y: max(0, g.contentSize.height + g.contentInsets.bottom - g.containerSize.height))
            } action: { _, new in scroll.limit = new }
            .onScrollGeometryChange(for: CGPoint.self) { $0.contentOffset } action: { _, new in
                scroll.offset = new
                onMove(new)
            }
    }

    /// Um sítio preso ao lado (ou por cima) da grelha: arrastá-lo leva-a com ele.
    func guideHandle(_ scroll: GuideScroll, _ axis: Axis) -> some View { modifier(GuideHandle(scroll: scroll, axis: axis)) }

    /// A grelha desliza numa direção de cada vez.
    func oneWay() -> some View { background(DirectionLock()) }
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

private struct DirectionLock: UIViewRepresentable {
    final class Finder: UIView {
        override func didMoveToWindow() {
            super.didMoveToWindow()
            var view = superview
            while let v = view {
                if let scroll = v as? UIScrollView {
                    scroll.isDirectionalLockEnabled = true
                    return
                }
                view = v.superview
            }
        }
    }

    func makeUIView(context: Context) -> Finder {
        let view = Finder()
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ uiView: Finder, context: Context) {}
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
