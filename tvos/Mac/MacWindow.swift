import AppKit
import SwiftUI

/// A janela da app: sem barra de título (os ecrãs vão até ao cimo e os três botões redondos ficam por cima do menu),
/// escura, e uma só. (Só se mexe nela na thread principal; as medidas dos ecrãs é que se fazem noutras.)
@Observable
final class MacWindow: @unchecked Sendable {
    static let shared = MacWindow()

    /// A altura da barra de título, que não se vê mas o SwiftUI soma à da janela.
    @MainActor static let titleBar = NSWindow.frameRect(forContentRect: .zero, styleMask: .titled).height

    /// Em ecrã inteiro (os botões da janela saem do caminho).
    private(set) var full = false
    @ObservationIgnored private weak var window: NSWindow?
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
        window.appearance = NSAppearance(named: .darkAqua)
        window.backgroundColor = NSColor(Theme.background)
        window.collectionBehavior.insert(.fullScreenPrimary)
        full = window.styleMask.contains(.fullScreen)
        for (name, on) in [(NSWindow.willEnterFullScreenNotification, true), (NSWindow.willExitFullScreenNotification, false)] {
            NotificationCenter.default.addObserver(forName: name, object: window, queue: .main) { [weak self] _ in
                self?.full = on
                if !on { self?.asked = false }
            }
        }
    }

    @MainActor func setFull(_ on: Bool) {
        guard let window, on != full else { return }
        if on { asked = true } else if !asked { return }
        window.toggleFullScreen(nil)
    }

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
    /// ecrã inteiro não estão lá.
    var windowButtons: CGSize { MacWindow.shared.full ? .zero : CGSize(width: 78, height: 28) }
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

/// Um sítio por onde se arrasta a janela.
struct WindowDrag: NSViewRepresentable {
    final class Handle: NSView {
        override var mouseDownCanMoveWindow: Bool { false }

        override func mouseDown(with event: NSEvent) {
            guard let window else { return }
            if event.clickCount == 2 { MacWindow.doubleClick(window) } else { window.performDrag(with: event) }
        }
    }

    func makeNSView(context: Context) -> Handle { Handle() }
    func updateNSView(_ nsView: Handle, context: Context) {}
}
