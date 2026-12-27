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
        MacLook.thinScrollBars()
        Looks.shared.followSystem()
    }

    var body: some Scene {
        // Uma janela só; fechá-la fecha a app (nunca fica um canal a dar sem janela).
        Window("GoatTV", id: "main") {
            MacRoot()
                .environment(model)
                .onAppear {
                    delegate.model = model
                    model.start()
                    // Um clique na notificação de um lembrete, ou a Siri, abre o canal (como um link da Top Shelf).
                    PhoneLinks.onOpen = { [model] in model.open($0) }
                }
                .onOpenURL { model.open($0) }
                // De volta à app: as mudanças da conta, as marcações e a versão nova. (O canal nunca parou: num Mac continua com
                // a janela atrás das outras.)
                .onReceive(NotificationCenter.default.publisher(for: NSApplication.didBecomeActiveNotification)) { _ in model.didBecomeActive() }
                // O canal na Central de Controlo e nas teclas do teclado (ver NowPlaying).
                .modifier(NowPlayingBridge(model: model))
                .frame(minWidth: 800, minHeight: 520 - MacWindow.titleBar)
        }
        .windowStyle(.hiddenTitleBar)
        .windowResizability(.contentMinSize)
        .defaultSize(width: 1360, height: 820)
        .commands { MacCommands(model: model) }
    }
}

/// Os ecrãs, com o aspeto do iPad e a faixa de cima da janela a contar como margem.
private struct MacRoot: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        GeometryReader { geo in
            PhoneRoot()
                // A barra de título (que não se vê) já conta como margem: junta-se o que falta para a faixa.
                .safeAreaPadding(.top, max(0, Desktop.bar - geo.safeAreaInsets.top))
        }
        .background(WindowSetup())
        .macLook()
        // Em árabe tudo ao contrário, como no Windows (a língua é a da app, e não só a do sistema).
        .environment(\.layoutDirection, model.strings.lang == "ar" ? .rightToLeft : .leftToRight)
        .preferredColorScheme(Looks.shared.now.light ? .light : .dark)
        // (Por trás de tudo, enquanto a janela muda de tamanho.)
        .onChange(of: Looks.shared.now.background, initial: true) { _, tone in MacWindow.shared.paint(tone) }
    }
}

final class MacDelegate: NSObject, NSApplicationDelegate {
    var model: AppModel?

    func applicationWillFinishLaunching(_ notification: Notification) {
        NSWindow.allowsAutomaticWindowTabbing = false
        UNUserNotificationCenter.current().delegate = ReminderNotificationDelegate.shared
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        // Closed while open without a crash = killed by the system (see CrashCapture).
        CrashCapture.onScreen(true)
        #if DEBUG
        MacDebug.logClicks()
        #endif
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }

    /// Fechar a app é o "ir para segundo plano" dos telemóveis: guarda-se o canal, larga-se a ligação e as gravações acabam de escrever os
    /// ficheiros (uns segundos). A gravar, pergunta-se primeiro.
    func applicationShouldTerminate(_ sender: NSApplication) -> NSApplication.TerminateReply {
        guard let model else { return .terminateNow }
        if !model.recordings.active.isEmpty, !stopsRecording(model.strings) { return .terminateCancel }
        model.didEnterBackground()
        guard !model.recordings.active.isEmpty || model.recordings.airedNow != nil else { return .terminateNow }
        Task { @MainActor in
            for _ in 0..<40 where !model.recordings.active.isEmpty || model.recordings.airedNow != nil { try? await Task.sleep(for: .milliseconds(250)) }
            sender.reply(toApplicationShouldTerminate: true)
        }
        return .terminateLater
    }

    /// Parar a gravação e fechar, ou continuar a gravar com a janela no Dock?
    @MainActor private func stopsRecording(_ s: Strings) -> Bool {
        let alert = NSAlert()
        alert.messageText = s.r("closing_recording")
        for key in ["closing_minimize", "closing_stop", "cancel"] { alert.addButton(withTitle: s.r(key)) }
        switch alert.runModal() {
        case .alertFirstButtonReturn:
            MacWindow.shared.minimize()
            return false
        case .alertSecondButtonReturn: return true
        default: return false
        }
    }

    func applicationWillTerminate(_ notification: Notification) { CrashCapture.onScreen(false) }
}
