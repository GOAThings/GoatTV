import AppKit
import SwiftUI
import UserNotifications

/// A GoatTV no Mac: os ecrãs do iPad numa janela (ver PadMain), com o mesmo modelo e o mesmo leitor.
@main
struct GoatMacApp: App {
    @NSApplicationDelegateAdaptor(MacDelegate.self) private var delegate
    @State private var model = AppModel()

    init() {
        // What made the app close last time (for the bug report): first, so it sees everything after.
        CrashCapture.install(version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?")
        URLCache.shared = URLCache(memoryCapacity: 64 << 20, diskCapacity: 256 << 20, directory: nil)
    }

    var body: some Scene {
        // Uma janela só; fechá-la fecha a app (nunca fica um canal a dar sem janela).
        Window("GoatTV", id: "main") {
            MacRoot()
                .environment(model)
                .onAppear {
                    model.start()
                    // Um clique na notificação de um lembrete, ou a Siri, abre o canal (como um link da Top Shelf).
                    PhoneLinks.onOpen = { [model] in model.open($0) }
                }
                .onOpenURL { model.open($0) }
                // O canal na Central de Controlo e nas teclas do teclado (ver NowPlaying).
                .modifier(NowPlayingBridge(model: model))
                .frame(minWidth: 800, minHeight: 520)
        }
        .windowStyle(.hiddenTitleBar)
        .windowResizability(.contentMinSize)
        .defaultSize(width: 1360, height: 820)
    }
}

/// Os ecrãs, com o aspeto do iPad e a faixa de cima da janela a contar como margem.
private struct MacRoot: View {
    var body: some View {
        GeometryReader { geo in
            PhoneRoot()
                // A barra de título (que não se vê) já conta como margem: junta-se o que falta para a faixa.
                .safeAreaPadding(.top, max(0, Desktop.bar - geo.safeAreaInsets.top))
        }
        .background(Theme.background)
        .background(WindowSetup())
        .macLook()
        .preferredColorScheme(.dark)
    }
}

final class MacDelegate: NSObject, NSApplicationDelegate {
    func applicationWillFinishLaunching(_ notification: Notification) {
        NSWindow.allowsAutomaticWindowTabbing = false
        UNUserNotificationCenter.current().delegate = ReminderNotificationDelegate.shared
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        // Closed while open without a crash = killed by the system (see CrashCapture).
        CrashCapture.onScreen(true)
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }

    func applicationWillTerminate(_ notification: Notification) { CrashCapture.onScreen(false) }
}
