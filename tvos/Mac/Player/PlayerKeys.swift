import AppKit
import SwiftUI

/// Ouve o teclado enquanto o ecrã principal está à vista. As teclas não são do leitor a escrever num campo, nem com uma folha, um
/// menu ou um balão aberto. [handle] diz se a usou.
struct PlayerKeys: NSViewRepresentable {
    /// (No iPad, só com o canal em grande.)
    let on: Bool
    /// (Só no iPad: aqui todas as teclas passam sempre por aqui.)
    var pop = false
    var digits = false
    /// Há um popup aberto, que pode ter um campo onde se escreve: ↑ ↓, o Enter e o Esc são dele na mesma.
    var field = false
    let handle: (PlayerKey) -> Bool

    func makeNSView(context: Context) -> Listener { Listener() }
    func updateNSView(_ nsView: Listener, context: Context) { (nsView.handle, nsView.field) = (handle, field) }

    final class Listener: NSView {
        var handle: ((PlayerKey) -> Bool)?
        var field = false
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
            guard let window, event.window === window, window.attachedSheet == nil, let key = Self.key(event) else { return false }
            if window.firstResponder is NSTextView, !field || ![.louder, .quieter, .choose, .leave].contains(key) { return false }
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
            let typed = event.charactersIgnoringModifiers?.lowercased() ?? ""
            if typed.count == 1, let digit = Int(typed) { return .digit(digit) }
            switch typed {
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
