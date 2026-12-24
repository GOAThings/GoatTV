import AVKit
import SwiftUI

/// O botão do AirPlay (o do sistema), como no iPhone (ver iPhone/AirPlayButton.swift).
struct AirPlayButton: NSViewRepresentable {
    func makeNSView(context: Context) -> AVRoutePickerView {
        let picker = AVRoutePickerView()
        picker.isRoutePickerButtonBordered = false
        picker.setRoutePickerButtonColor(.white, for: .normal)
        picker.setRoutePickerButtonColor(NSColor(red: 0x38 / 255, green: 0xBD / 255, blue: 0xF8 / 255, alpha: 1), for: .active)
        return picker
    }

    func updateNSView(_ nsView: AVRoutePickerView, context: Context) {}
}
