import GoatCore
import SwiftUI

/// O que os menus da barra do Mac fazem: quem sabe é o ecrã principal (ver PadMain), que se põe aqui quando está à vista.
@MainActor @Observable
final class MacCommand {
    static let shared = MacCommand()

    var press: ((PlayerKey) -> Bool)?
    var open: ((PadPage) -> Void)?
    var search: (() -> Void)?
    var ready: Bool { press != nil }
}

/// Os menus da app: as páginas e o que se faz ao canal a dar, com as teclas que levam o Command. (As teclas sozinhas, como o espaço ou o
/// M, são do PlayerKeys: num menu, valiam também a escrever na procura.)
struct MacCommands: Commands {
    let model: AppModel

    var body: some Commands {
        let s = model.strings, command = MacCommand.shared
        // Uma janela só.
        CommandGroup(replacing: .newItem) {}
        CommandGroup(replacing: .saveItem) { Button(s.r("close")) { NSApp.terminate(nil) }.keyboardShortcut("w", modifiers: .command) }
        CommandGroup(replacing: .appSettings) {
            Button(s.r("settings") + "…") { command.open?(.settings) }.keyboardShortcut(",", modifiers: .command).disabled(!command.ready)
        }
        // (As teclas trata-as o MenuSize, para valerem também sem o Shift e no teclado numérico: aqui é para se saber que há.)
        CommandGroup(after: .toolbar) {
            Button(s.r("menu_size") + " +") { MenuSize.shared.step(1) }.keyboardShortcut("+", modifiers: .command)
            Button(s.r("menu_size") + " −") { MenuSize.shared.step(-1) }.keyboardShortcut("-", modifiers: .command)
            Button(s.r("menu_size") + " 100 %") { MenuSize.shared.set(100) }.keyboardShortcut("0", modifiers: .command)
        }
        CommandMenu(s.r("search_channels")) {
            page(s.r("home_screen"), .home, "1")
            page(s.r("tv_guide"), .guide, "2")
            page(s.r("favorites"), .favorites, "3")
            page(s.r("recordings"), .recordings, "4")
            Button(s.r("search")) { MacCommand.shared.search?() }.keyboardShortcut("f", modifiers: .command).disabled(!command.ready)
            Divider()
            key(s.r("change_channel") + " ↑", .previousChannel, .upArrow)
            key(s.r("change_channel") + " ↓", .nextChannel, .downArrow)
            key(s.r("key_action_last"), .lastChannel, nil)
            Divider()
            key(s.r("record"), .record, "r")
        }
        CommandMenu(s.r("playback")) {
            key(s.r("pause").capitalizedFirst + " / " + s.r("resume"), .pause, nil)
            key("− 30 s", .back, nil)
            key("+ 30 s", .forward, nil)
            Divider()
            key(s.r("volume") + " +", .louder, nil)
            key(s.r("volume") + " −", .quieter, nil)
            key(s.r("mute"), .mute, nil)
            Divider()
            key(s.r("picture_in_picture"), .smallWindow, nil)
            key(s.r("full_screen"), .fullScreen, nil)
        }
    }

    private func page(_ title: String, _ page: PadPage, _ key: KeyEquivalent) -> some View {
        Button(title) { MacCommand.shared.open?(page) }.keyboardShortcut(key, modifiers: .command).disabled(!MacCommand.shared.ready)
    }

    @ViewBuilder private func key(_ title: String, _ key: PlayerKey, _ shortcut: KeyEquivalent?) -> some View {
        let button = Button(title) { _ = MacCommand.shared.press?(key) }.disabled(!MacCommand.shared.ready)
        if let shortcut { button.keyboardShortcut(shortcut, modifiers: .command) } else { button }
    }
}
