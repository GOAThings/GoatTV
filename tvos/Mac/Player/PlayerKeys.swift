import AppKit
import SwiftUI

/// As teclas do leitor, as mesmas do Windows.
enum PlayerKey {
    case pause, back, forward, louder, quieter, mute, previousChannel, nextChannel, lastChannel, record
    case fullScreen, smallWindow, channels, guide, choose, leave
}

/// Ouve o teclado enquanto o ecrã principal está à vista. As teclas não são do leitor a escrever num campo, nem com uma folha, um
/// menu ou um balão aberto. [handle] diz se a usou.
struct PlayerKeys: NSViewRepresentable {
    let handle: (PlayerKey) -> Bool

    func makeNSView(context: Context) -> Listener { Listener() }
    func updateNSView(_ nsView: Listener, context: Context) { nsView.handle = handle }

    final class Listener: NSView {
        var handle: ((PlayerKey) -> Bool)?
        private var monitor: Any?

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if let monitor { NSEvent.removeMonitor(monitor) }
            monitor = nil
            guard window != nil else { return }
            monitor = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { [weak self] event in
                MainActor.assumeIsolated { self?.pressed(event) ?? false } ? nil : event
            }
        }

        private func pressed(_ event: NSEvent) -> Bool {
            guard let window, event.window === window, window.attachedSheet == nil, !(window.firstResponder is NSTextView), let key = Self.key(event) else { return false }
            return handle?(key) ?? false
        }

        private static func key(_ event: NSEvent) -> PlayerKey? {
            let with = event.modifierFlags.intersection([.command, .option, .control, .shift])
            if with == .command { return event.keyCode == 126 ? .previousChannel : (event.keyCode == 125 ? .nextChannel : nil) }
            guard with.isEmpty else { return nil }
            switch event.keyCode {
            case 49: return .pause
            case 123: return .back
            case 124: return .forward
            case 126: return .louder
            case 125: return .quieter
            case 116: return .previousChannel
            case 121: return .nextChannel
            case 51: return .lastChannel
            case 36, 76: return .choose
            case 53: return .leave
            default: break
            }
            // (Uma letra carregada muito tempo não a faz outra vez.)
            guard !event.isARepeat else { return nil }
            switch event.charactersIgnoringModifiers?.lowercased() {
            case "m": return .mute
            case "f": return .fullScreen
            case "w": return .smallWindow
            case "l": return .channels
            case "g": return .guide
            case "r": return .record
            default: return nil
            }
        }
    }
}
