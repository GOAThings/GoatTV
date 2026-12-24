import AppKit

/// Os comandos do utilizador para o "Ainda estás a ver?" (ver AppModel.noteInput e o IdleInput dos outros aparelhos): os
/// cliques, as teclas e a roda do rato. Com o aviso à vista, o primeiro só serve para o fechar (não chega à app).
@MainActor
enum IdleInput {
    private static var monitor: Any?

    static func install(onInput: @escaping () -> Bool) {
        guard monitor == nil else { return }
        monitor = NSEvent.addLocalMonitorForEvents(matching: [.leftMouseDown, .rightMouseDown, .otherMouseDown, .keyDown, .scrollWheel]) { event in
            MainActor.assumeIsolated { onInput() } ? nil : event
        }
    }
}
