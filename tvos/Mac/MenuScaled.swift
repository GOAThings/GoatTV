import AppKit
import SwiftUI

/// Os ecrãs no tamanho escolhido (ver MenuSize): uma vista do AppKit com outra escala, e eles lá dentro com o espaço que assim lhes sobra.
/// (O scaleEffect do SwiftUI só muda o que se vê: os cliques, e o que desliza, ficavam no sítio de antes.)
struct MenuScaled<Content: View>: NSViewRepresentable {
    let scale: CGFloat
    /// Do tamanho do que tem dentro, como um balão; senão enche o espaço que lhe dão.
    var fits = false
    @ViewBuilder let content: Content

    final class Scaler: NSView {
        let screens: NSHostingView<AnyView>
        var scale: CGFloat = 1 { didSet { if scale != oldValue { fit() } } }

        init(_ content: AnyView, fits: Bool) {
            screens = NSHostingView(rootView: content)
            super.init(frame: .zero)
            // (O tamanho é o que a vista tem, e não o que os ecrãs pedem. A faixa de cima da janela já lhes foi dada: ver MacRoot.)
            screens.sizingOptions = fits ? [.intrinsicContentSize] : []
            screens.safeAreaRegions = []
            addSubview(screens)
        }

        required init?(coder: NSCoder) { fatalError() }

        override var isFlipped: Bool { true }

        override func setFrameSize(_ newSize: NSSize) {
            super.setFrameSize(newSize)
            fit()
        }

        private func fit() {
            guard frame.width > 0, frame.height > 0 else { return }
            setBoundsSize(NSSize(width: frame.width / scale, height: frame.height / scale))
            screens.frame = bounds
        }
    }

    func makeNSView(context: Context) -> Scaler {
        let view = Scaler(root(context.environment), fits: fits)
        view.scale = scale
        return view
    }

    func updateNSView(_ view: Scaler, context: Context) {
        view.screens.rootView = root(context.environment)
        view.scale = scale
    }

    func sizeThatFits(_ proposal: ProposedViewSize, nsView: Scaler, context: Context) -> CGSize? {
        guard fits else { return nil }
        let size = nsView.screens.intrinsicContentSize
        return CGSize(width: size.width * scale, height: size.height * scale)
    }

    /// Lá dentro vale o mesmo que cá fora; um ponto tem é mais (ou menos) píxeis. (Os estilos não passam sozinhos: ver macLook.)
    private func root(_ environment: EnvironmentValues) -> AnyView {
        var inside = environment
        inside.displayScale *= scale
        return AnyView(content.macLook().environment(\.self, inside))
    }
}

extension View {
    /// O que se abre à parte (um balão) no tamanho dos menus.
    @ViewBuilder func menuScaled() -> some View {
        let scale = MenuSize.shared.scale
        if scale == 1 { self } else { MenuScaled(scale: scale, fits: true) { self } }
    }
}

extension MenuSize {
    /// ⌘+ (também sem o Shift, e no teclado numérico), ⌘− e ⌘0, em qualquer sítio da app, também a escrever.
    @MainActor static func watchKeys() {
        NSEvent.addLocalMonitorForEvents(matching: .keyDown) { event in MainActor.assumeIsolated { MenuSize.pressed(event) } ? nil : event }
    }

    @MainActor private static func pressed(_ event: NSEvent) -> Bool {
        guard event.modifierFlags.intersection([.command, .control, .option]) == .command else { return false }
        switch event.charactersIgnoringModifiers ?? "" {
        case "+", "=": shared.step(1)
        case "-", "_": shared.step(-1)
        case "0": shared.set(100)
        default: return false
        }
        return true
    }
}
