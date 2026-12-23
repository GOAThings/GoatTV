import AppKit
import CoreAudio
import SystemConfiguration
import SwiftUI

// O aparelho, o ecrã e o sistema com os nomes do UIKit (ver Views.swift).

/// Para os ecrãs partilhados, um Mac é um iPad: é o desenho dele que aqui se usa (ver PadMain).
final class UIDevice {
    enum Idiom { case phone, pad }

    static let current = UIDevice()
    /// (Um Mac não se roda: nunca chega.)
    static let orientationDidChangeNotification = Notification.Name("cc.slokker.goattv.mac.never")

    let userInterfaceIdiom = Idiom.pad
    let systemName = "macOS"

    var systemVersion: String {
        let v = ProcessInfo.processInfo.operatingSystemVersion
        return "\(v.majorVersion).\(v.minorVersion).\(v.patchVersion)"
    }

    /// O nome que o dono deu ao Mac ("MacBook Pro do Rui").
    var name: String { SCDynamicStoreCopyComputerName(nil, nil) as String? ?? "Mac" }
}

/// O botão do ecrã inteiro do iPhone roda-o; aqui não há nada para rodar.
enum PhoneOrientation {
    enum Side { case portrait, landscape }
    static func force(_ side: Side) {}
    static func deviceMoved() {}
}

/// Sem vibração.
struct UIImpactFeedbackGenerator {
    enum Style { case light }
    let style: Style
    func impactOccurred() {}
}

/// O ecrã principal.
enum UIScreen {
    @MainActor static var main: NSScreen { NSScreen.main ?? NSScreen.screens.first ?? NSScreen() }
}

extension NSScreen {
    /// O tamanho em píxeis.
    var nativeBounds: CGRect {
        CGRect(x: 0, y: 0, width: frame.width * backingScaleFactor, height: frame.height * backingScaleFactor)
    }
}

final class UIPasteboard {
    static let general = UIPasteboard()

    var string: String? {
        get { NSPasteboard.general.string(forType: .string) }
        set {
            NSPasteboard.general.clearContents()
            if let newValue { NSPasteboard.general.setString(newValue, forType: .string) }
        }
    }
}

@MainActor
final class UIApplication: NSObject {
    static let shared = UIApplication()

    /// No navegador.
    @discardableResult
    func open(_ url: URL) -> Bool { NSWorkspace.shared.open(url) }

    /// O fim do temporizador (ver AppModel.sleepNow): o canal já parou, e a app sai da frente.
    @objc func suspend() { NSApp.hide(nil) }

    /// Fechar o que está a meio antes de a app parar: num Mac ela não pára por ficar atrás das outras.
    func beginBackgroundTask(withName name: String) -> Int { 0 }
    func endBackgroundTask(_ task: Int) {}
}

/// Quanta memória ainda há para a app (o macOS não dá um limite a cada uma: conta-se a do Mac).
func os_proc_available_memory() -> Int { Int(clamping: ProcessInfo.processInfo.physicalMemory) }

/// O som do sistema. (Num Mac não há sessão de som por app: só se pergunta quantos canais leva a saída.)
final class AVAudioSession {
    private static let one = AVAudioSession()
    static func sharedInstance() -> AVAudioSession { one }

    /// Os canais da saída de som em uso; 2 sem se saber.
    var maximumOutputNumberOfChannels: Int {
        var device = AudioObjectID(kAudioObjectUnknown)
        var size = UInt32(MemoryLayout<AudioObjectID>.size)
        var address = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDefaultOutputDevice, mScope: kAudioObjectPropertyScopeGlobal,
                                                 mElement: kAudioObjectPropertyElementMain)
        guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &address, 0, nil, &size, &device) == noErr else { return 2 }
        address.mSelector = kAudioDevicePropertyStreamConfiguration
        address.mScope = kAudioObjectPropertyScopeOutput
        guard AudioObjectGetPropertyDataSize(device, &address, 0, nil, &size) == noErr, size > 0 else { return 2 }
        let raw = UnsafeMutableRawPointer.allocate(byteCount: Int(size), alignment: MemoryLayout<AudioBufferList>.alignment)
        defer { raw.deallocate() }
        guard AudioObjectGetPropertyData(device, &address, 0, nil, &size, raw) == noErr else { return 2 }
        let buffers = UnsafeMutableAudioBufferListPointer(raw.assumingMemoryBound(to: AudioBufferList.self))
        return max(2, buffers.reduce(0) { $0 + Int($1.mNumberChannels) })
    }
}
