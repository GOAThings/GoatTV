import AppKit
import SwiftUI

/// A janela da app: sem barra de título (os ecrãs vão até ao cimo e os três botões redondos ficam por cima do menu),
/// e uma só. (Só se mexe nela na thread principal; as medidas dos ecrãs é que se fazem noutras.)
@Observable
final class MacWindow: @unchecked Sendable {
    static let shared = MacWindow()

    /// A altura da barra de título, que não se vê mas o SwiftUI soma à da janela.
    @MainActor static let titleBar = NSWindow.frameRect(forContentRect: .zero, styleMask: .titled).height

    /// Em ecrã inteiro (os botões da janela saem do caminho).
    private(set) var full = false
    @ObservationIgnored private weak var window: NSWindow?
    @ObservationIgnored private var color = Look.black.background
    /// Foi a app a pedir o ecrã inteiro (o vídeo), e não o botão verde: ao sair do vídeo, sai-se também dele.
    @ObservationIgnored private var asked = false

    @MainActor fileprivate func adopt(_ window: NSWindow) {
        guard self.window !== window else { return }
        self.window = window
        window.titlebarAppearsTransparent = true
        window.titleVisibility = .hidden
        window.styleMask.insert(.fullSizeContentView)
        window.isMovableByWindowBackground = false
        window.tabbingMode = .disallowed
        window.backgroundColor = NSColor(color.color)
        window.collectionBehavior.insert(.fullScreenPrimary)
        // O botão vermelho fecha a app (é a janela única) enquanto ela ainda lá está, para se poder perguntar (ver MacDelegate).
        let close = window.standardWindowButton(.closeButton)
        close?.target = NSApp
        close?.action = #selector(NSApplication.terminate(_:))
        full = window.styleMask.contains(.fullScreen)
        for (name, on) in [(NSWindow.willEnterFullScreenNotification, true), (NSWindow.willExitFullScreenNotification, false)] {
            NotificationCenter.default.addObserver(forName: name, object: window, queue: .main) { [weak self] _ in
                self?.full = on
                if !on { self?.asked = false }
            }
        }
    }

    /// A cor da janela, por trás dos ecrãs.
    @MainActor func paint(_ tone: Tone) {
        color = tone
        window?.backgroundColor = NSColor(tone.color)
    }

    @MainActor func setFull(_ on: Bool) {
        guard let window, on != full else { return }
        if on { asked = true } else if !asked { return }
        window.toggleFullScreen(nil)
    }

    @MainActor func minimize() { window?.miniaturize(nil) }

    /// Dois cliques na faixa de cima: o que a pessoa escolheu nas Definições do Sistema (ampliar, minimizar ou nada).
    @MainActor static func doubleClick(_ window: NSWindow) {
        switch UserDefaults.standard.string(forKey: "AppleActionOnDoubleClick") {
        case "Minimize": window.performMiniaturize(nil)
        case "None": break
        default: window.performZoom(nil)
        }
    }
}

extension GeometryProxy {
    /// O espaço dos três botões redondos da janela, no canto de cima à esquerda (ver EnvironmentValues.windowButtons). Em
    /// ecrã inteiro não estão lá. (Não mudam com o tamanho dos menus: o espaço deles, nas medidas dos ecrãs, é que muda.)
    var windowButtons: CGSize {
        let scale = MenuSize.shared.scale
        return MacWindow.shared.full ? .zero : CGSize(width: 78 / scale, height: 28 / scale)
    }
}

/// Encontra a janela onde a app está e arranja-a.
struct WindowSetup: NSViewRepresentable {
    final class Finder: NSView {
        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if let window { MacWindow.shared.adopt(window) }
        }
    }

    func makeNSView(context: Context) -> Finder { Finder() }
    func updateNSView(_ nsView: Finder, context: Context) {}
}

/// Um sítio por onde se arrasta a janela. [onDouble]: dois cliques; nil: o que o sistema faz (ampliar, por exemplo).
struct WindowDrag: NSViewRepresentable {
    var onDouble: (() -> Void)?

    final class Handle: NSView {
        var onDouble: (() -> Void)?
        override var mouseDownCanMoveWindow: Bool { false }

        override func mouseDown(with event: NSEvent) {
            guard let window else { return }
            if event.clickCount < 2 { window.performDrag(with: event) } else if let onDouble { onDouble() } else { MacWindow.doubleClick(window) }
        }
    }

    func makeNSView(context: Context) -> Handle { Handle() }
    func updateNSView(_ nsView: Handle, context: Context) { nsView.onDouble = onDouble }
}
