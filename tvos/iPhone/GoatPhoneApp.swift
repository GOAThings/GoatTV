import AVFoundation
import UserNotifications
import SwiftUI

@main
struct GoatPhoneApp: App {
    @UIApplicationDelegateAdaptor(PhoneOrientation.self) private var orientation
    @State private var model = AppModel()
    @Environment(\.scenePhase) private var scenePhase

    init() {
        // (As cores do iPad, ou as de sempre no iPhone: perguntam-se aqui pela primeira vez, na thread principal.)
        _ = Looks.shared
        // What made the app close last time (for the bug report): first, so it sees everything after.
        CrashCapture.install(version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?")
        URLCache.shared = URLCache(memoryCapacity: 64 << 20, diskCapacity: 256 << 20, directory: nil)
        // Com o botão de silêncio ligado, o som do vídeo continua a ouvir-se. A categoria .playback (com o modo de fundo
        // "audio" do Info.plist) também deixa uma rádio continuar em segundo plano e com o ecrã bloqueado, e o som ir
        // por AirPlay (ver AirPlayButton).
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        try? AVAudioSession.sharedInstance().setActive(true)
    }

    var body: some Scene {
        WindowGroup {
            PhoneRoot()
                .font(.goat(.body))
                .environment(model)
                // (O iPhone é sempre escuro; no iPad é o SystemLook que trata disto.)
                .preferredColorScheme(Looks.phone ? .dark : nil)
                .background { if !Looks.phone { SystemLook(light: Looks.shared.now.light) } }
                #if DEBUG
                .modifier(TestWidth())
                #endif
                .onAppear {
                    model.start()
                    // Um toque na notificação de um lembrete, ou a Siri, abre o canal (como um link da Top Shelf).
                    PhoneLinks.onOpen = { [model] in model.open($0) }
                }
                .onOpenURL { model.open($0) }
                // O canal no centro de controlo e no ecrã bloqueado (ver NowPlaying).
                .modifier(NowPlayingBridge(model: model))
                .onChange(of: scenePhase) { _, phase in
                    if phase == .background { model.didEnterBackground() }
                    if phase == .active { model.didBecomeActive() }
                    // Closed while on screen without a crash = killed by the system (see CrashCapture).
                    CrashCapture.onScreen(phase == .active)
                }
        }
    }
}

/// O botão de ecrã inteiro prende a orientação pedida, até o telemóvel ficar mesmo nela: a partir daí volta a rodar com a mão.
final class PhoneOrientation: NSObject, UIApplicationDelegate {
    /// O iPad roda para os quatro lados (o multitarefa obriga a isso).
    private static let free: UIInterfaceOrientationMask = UIDevice.current.userInterfaceIdiom == .pad ? .all : .allButUpsideDown
    private static var mask: UIInterfaceOrientationMask = free

    /// As notificações dos lembretes (ver ReminderNotifications): o delegado tem de estar posto antes de a app acabar de
    /// arrancar, para o toque que a abriu chegar.
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = ReminderNotificationDelegate.shared
        return true
    }

    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        Self.mask
    }

    static func force(_ target: UIInterfaceOrientationMask) {
        mask = target
        apply()
        scene?.requestGeometryUpdate(.iOS(interfaceOrientations: target))
    }

    static func deviceMoved() {
        let device = UIDevice.current.orientation
        guard (mask == .portrait && device == .portrait) || (mask == .landscape && device.isLandscape) else { return }
        mask = free
        apply()
    }

    private static var scene: UIWindowScene? {
        UIApplication.shared.connectedScenes.first as? UIWindowScene
    }

    private static func apply() {
        // (Todas: a ilha dos avisos tem a janela dela, por cima da app.)
        scene?.windows.forEach { $0.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations() }
    }
}
