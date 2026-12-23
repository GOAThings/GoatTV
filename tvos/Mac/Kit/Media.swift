import AVFoundation
import CoreAudio

// O som e o vídeo do sistema com os nomes que só o iOS e o tvOS têm (ver Views.swift).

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

extension AVError.Code {
    /// O sistema interrompeu o vídeo ao passar a app para segundo plano: no macOS não acontece.
    static var operationInterrupted: AVError.Code { AVError.Code(rawValue: -11_847) ?? .unknown }
}
