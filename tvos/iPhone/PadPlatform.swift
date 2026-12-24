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
    /// O tamanho de um botão: para um dedo, nunca menos de 44 pontos.
    static func touch(_ size: CGFloat) -> CGFloat { max(size, 44) }
}

// MARK: O modo do sistema

extension Looks {
    static func systemIsLight() -> Bool { UIScreen.main.traitCollection.userInterfaceStyle == .light }
}

/// Segue o modo do sistema. (O da cena, e não o da janela: a janela tem o modo das cores escolhidas.)
struct SystemLook: UIViewRepresentable {
    final class Watcher: UIView {
        private weak var scene: UIWindowScene?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            guard let scene = window?.windowScene, scene !== self.scene else { return }
            self.scene = scene
            Self.read(scene)
            scene.registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (scene: UIWindowScene, _: UITraitCollection) in Self.read(scene) }
        }

        private static func read(_ scene: UIWindowScene) {
            let light = scene.traitCollection.userInterfaceStyle == .light
            #if DEBUG
            DebugLog.add("System look: scene \(scene.traitCollection.userInterfaceStyle.rawValue), screen \(UIScreen.main.traitCollection.userInterfaceStyle.rawValue), colours \(Looks.shared.choice.rawValue)")
            #endif
            if Looks.shared.systemLight != light { Looks.shared.systemLight = light }
        }
    }

    func makeUIView(context: Context) -> Watcher {
        let view = Watcher()
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ uiView: Watcher, context: Context) {}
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

    /// O que seria uma folha, num balão preso a um botão.
    func inBalloon(width: CGFloat, height: CGFloat) -> some View { environment(\.balloon, true).frame(width: width, height: height).balloonLook() }

    /// Uma página que pode estar num balão: então, o fundo dela é o dele.
    func balloonGround() -> some View { modifier(BalloonGround()) }

    /// No botão de um menu por cima do vídeo: os botões ficam à vista enquanto ele estiver aberto (ver OpenMenus).
    func marksOpening() -> some View { simultaneousGesture(TapGesture().onEnded { OpenMenus.shared.opened() }) }

    /// O fundo de um balão, também na seta dele.
    func balloonLook() -> some View {
        foregroundStyle(Theme.text).presentationBackground(Theme.balloon).presentationCompactAdaptation(.popover)
    }
}

private struct BalloonKey: EnvironmentKey {
    static let defaultValue = false
}

extension EnvironmentValues {
    /// Dentro de um balão (ver inBalloon).
    fileprivate var balloon: Bool {
        get { self[BalloonKey.self] }
        set { self[BalloonKey.self] = newValue }
    }
}

private struct BalloonGround: ViewModifier {
    @Environment(\.balloon) private var balloon

    @ViewBuilder func body(content: Content) -> some View {
        if balloon { content.scrollContentBackground(.hidden).containerBackground(Theme.balloon, for: .navigation) } else { content }
    }
}

// MARK: O dedo e os menus

enum Pointer {
    @MainActor static func hide() {}
    /// (Com o dedo, um toque é sempre só um.)
    @MainActor static var secondClick: Bool { false }
}

/// Um menu do sistema aberto por cima do vídeo. O iPad não diz quando ele fecha: conta-se um bocado a partir de quando se abriu.
@MainActor
final class OpenMenus {
    static let shared = OpenMenus()
    private var until = Date.distantPast
    var open: Bool { Date() < until }

    func opened() { until = Date().addingTimeInterval(12) }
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
    let hud: HudState
    let full: Bool

    var body: some View { EmptyView() }
}

/// O cimo da imagem em ecrã inteiro: voltar à página, as horas, o AirPlay, a janela pequena e o "Mais".
struct StageTop: View {
    @Environment(AppModel.self) private var model
    @Environment(\.windowButtons) private var windowButtons
    @Environment(\.windowTop) private var windowTop
    let tiles: Tiles
    let actions: PlayerActions
    let hud: HudState

    var body: some View {
        let s = model.strings
        HStack(spacing: 10) {
            button("chevron.backward", s.r("leave_full_screen"), actions.fullScreen)
            Spacer()
            Text(Date(), style: .time).font(.goat(size: 16, weight: .semibold)).monospacedDigit().foregroundStyle(OnPicture.dim).padding(.trailing, 6)
            AirPlayButton().frame(width: 46, height: 46).pictureGlass(15)
            if model.player.pictureInPicture != nil { button("pip.enter", s.r("picture_in_picture"), actions.smallWindow) }
            Menu { PlayerMenu(tiles: tiles, actions: actions) } label: { label("ellipsis") }
                .buttonStyle(.plain)
                .marksOpening()
                .accessibilityLabel(s.r("more"))
        }
        // (Numa janela, ao lado dos botões dela, que estão nesse canto.)
        .padding(.leading, max(28, windowButtons.width + 6)).padding(.trailing, 28)
        .padding(.top, windowTop + (windowButtons == .zero ? 24 : 2)).padding(.bottom, 50)
        .background(LinearGradient(colors: [.black.opacity(0.5), .clear], startPoint: .top, endPoint: .bottom).allowsHitTesting(false))
    }

    private func button(_ symbol: String, _ title: String, _ action: @escaping () -> Void) -> some View {
        Button {
            action()
            hud.touch()
        } label: { label(symbol) }
            .buttonStyle(.plain)
            .accessibilityLabel(title)
    }

    private func label(_ symbol: String) -> some View {
        Image(systemName: symbol).font(.system(size: 17, weight: .semibold)).foregroundStyle(OnPicture.text)
            .frame(width: 46, height: 46).contentShape(Rectangle()).pictureGlass(15)
    }
}

/// O fim da barra dos botões: na página, o AirPlay, a janela pequena e o ecrã inteiro; em ecrã inteiro estão em cima (ver StageTop).
struct HudEnds: View {
    @Environment(AppModel.self) private var model
    let full: Bool
    let size: HudSize
    let fit: HudFit
    let hud: HudState
    let actions: PlayerActions

    static let sizes = [true]
    static func width(_ size: HudSize, _ edge: CGFloat, full: Bool, whole: Bool) -> CGFloat { full ? 0 : 17 + 3 * (size.glyph + 2 * edge + HudSize.gap) }

    var body: some View {
        if !full {
            let s = model.strings, edge = min(fit.edge, size.tight)
            Rectangle().fill(OnPicture.text.opacity(0.18)).frame(width: 1, height: size.bar * 0.46).padding(.horizontal, 8)
            AirPlayButton().frame(width: size.glyph + 2 * edge, height: size.button)
            if model.player.pictureInPicture != nil { button("pip.enter", s.r("picture_in_picture"), edge, actions.smallWindow) }
            button("arrow.up.left.and.arrow.down.right", s.r("full_screen"), edge, actions.fullScreen)
        }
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

    /// Já, sem deslizar.
    func move(to point: CGPoint) { position.scrollTo(point: point) }

    /// Para o lado (outra hora) vai a deslizar; para outro grupo, já.
    func scrollTo(point: CGPoint) {
        guard abs(point.y - offset.y) < 1 else { return move(to: point) }
        withAnimation(.smooth(duration: 0.4)) { position.scrollTo(point: point) }
    }

    /// Larga-se com balanço.
    fileprivate func glide(to point: CGPoint) { withAnimation(.easeOut(duration: 0.7)) { position.scrollTo(point: point) } }
}

extension View {
    /// Liga a grelha a [scroll]. [shown] diz o que interessa do que se vê (só quando muda se chama [onShown]); [onMove] recebe todos os
    /// movimentos.
    func guideScroll<T: Equatable>(_ scroll: GuideScroll, shown: @escaping (CGRect) -> T, onShown: @escaping (T) -> Void, onMove: @escaping (CGPoint) -> Void) -> some View {
        scrollPosition(Binding(get: { scroll.position }, set: { scroll.position = $0 }))
            .onScrollGeometryChange(for: T.self) { shown($0.visibleRect) } action: { _, new in onShown(new) }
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
