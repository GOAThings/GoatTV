import SwiftUI

@main
struct GoatTVApp: App {
    @State private var model = AppModel()
    /// Os canais para o GoatRemote no telemóvel (porta 6471), só com a app ativa.
    @State private var phone = PhoneChannels()
    @Environment(\.scenePhase) private var scenePhase

    init() {
        // What made the app close last time (for the bug report): first, so it sees everything after.
        CrashCapture.install(version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?")
        // Logótipos dos canais: ficam em cache (memória e disco) entre aberturas.
        URLCache.shared = URLCache(memoryCapacity: 64 << 20, diskCapacity: 256 << 20, directory: nil)
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .font(.goat(.body))
                .environment(model)
                .preferredColorScheme(.dark)
                .onAppear {
                    model.start()
                    phone.attach(model)
                }
                .onOpenURL { model.open($0) }
                // O canal no centro de controlo e na app Comando (ver NowPlaying).
                .modifier(NowPlayingBridge(model: model))
                .onChange(of: scenePhase) { _, phase in
                    if phase == .background { model.didEnterBackground() }
                    if phase == .active { model.didBecomeActive() }
                    // Closed while on screen without a crash = killed by the system (see CrashCapture).
                    CrashCapture.onScreen(phase == .active)
                }
                .onChange(of: scenePhase, initial: true) { _, phase in phone.scenePhase(phase) }
        }
    }
}
