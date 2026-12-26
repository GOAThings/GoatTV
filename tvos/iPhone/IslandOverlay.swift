import SwiftUI
import UIKit

/// A ilha dos avisos do iPhone e do iPad: numa janela por cima de todas, para se ver também com uma folha aberta. Só fica com os toques que
/// são do cartão dela; os outros passam para a app.
@MainActor
final class IslandOverlay: UIWindow {
    private static var shown: IslandOverlay?
    private let model: AppModel

    static func show(_ model: AppModel, in scene: UIWindowScene) {
        guard shown?.windowScene !== scene else { return }
        shown = IslandOverlay(model, scene)
    }

    private init(_ model: AppModel, _ scene: UIWindowScene) {
        self.model = model
        super.init(windowScene: scene)
        windowLevel = .alert + 1
        backgroundColor = .clear
        overrideUserInterfaceStyle = .dark
        rootViewController = IslandController(rootView: AnyView(IslandRoot().environment(model)))
        rootViewController?.view.backgroundColor = .clear
        isHidden = false
    }

    @available(*, unavailable) required init?(coder: NSCoder) { nil }

    /// As horas e a bateria saem da frente enquanto a ilha diz alguma coisa no sítio delas.
    static func cover(_ on: Bool) { (shown?.rootViewController as? IslandController)?.covered = on }

    /// O teclado e as teclas continuam a ser da janela da app.
    override var canBecomeKey: Bool { false }

    override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? { model.island.catches(point) ? super.hitTest(point, with: event) : nil }
    /// (O VoiceOver pergunta assim: o que está por baixo dela é da app.)
    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool { model.island.catches(point) }
}

private struct IslandRoot: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        TouchIsland()
            #if DEBUG
            .background { IslandStill() }
            #endif
            .environment(\.layoutDirection, model.strings.lang == "ar" ? .rightToLeft : .leftToRight)
            .onChange(of: model.island.covers) { _, on in IslandOverlay.cover(on) }
    }
}

#if DEBUG
/// ("-UITestIslandStill /pasta/imagem.png": uma imagem parada da app por baixo da ilha, para um filme dela muito devagar. As horas são as do sistema.)
private struct IslandStill: View {
    private static let image = UserDefaults.standard.string(forKey: "UITestIslandStill").flatMap(UIImage.init(contentsOfFile:))

    var body: some View {
        if let image = Self.image {
            GeometryReader { geo in
                Image(uiImage: image).resizable().overlay(alignment: .top) { Color(red: 0.02, green: 0.027, blue: 0.047).frame(height: geo.safeAreaInsets.top) }
                    .frame(width: geo.size.width, height: geo.size.height + geo.safeAreaInsets.top + geo.safeAreaInsets.bottom)
                    .offset(y: -geo.safeAreaInsets.top)
            }
            .allowsHitTesting(false)
        }
    }
}
#endif

/// A barra das horas e a do fundo são como a janela da app as quer.
private final class IslandController: UIHostingController<AnyView> {
    private var app: UIViewController? { view.window?.windowScene?.windows.first { !($0 is IslandOverlay) }?.rootViewController }

    var covered = false {
        didSet { if covered != oldValue { UIView.animate(withDuration: 0.2 * IslandTime.slow, delay: covered ? 0 : 0.25 * IslandTime.slow) { self.setNeedsStatusBarAppearanceUpdate() } } }
    }

    override var childForStatusBarHidden: UIViewController? { covered ? nil : app }
    override var prefersStatusBarHidden: Bool { covered }
    override var preferredStatusBarUpdateAnimation: UIStatusBarAnimation { .fade }
    override var childForStatusBarStyle: UIViewController? { app }
    override var childForHomeIndicatorAutoHidden: UIViewController? { app }
}

/// Põe a janela da ilha por cima da app.
private struct IslandHook: UIViewRepresentable {
    let model: AppModel

    final class Hook: UIView {
        var model: AppModel?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if let model, let scene = window?.windowScene { IslandOverlay.show(model, in: scene) }
        }
    }

    func makeUIView(context: Context) -> Hook {
        let view = Hook()
        view.model = model
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ uiView: Hook, context: Context) {}
}

/// A ilha, por cima de tudo (no Mac está na própria janela: ver MacPlatform).
struct IslandLayer: View {
    @Environment(AppModel.self) private var model

    var body: some View { IslandHook(model: model).frame(width: 0, height: 0) }
}
