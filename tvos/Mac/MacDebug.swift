#if DEBUG
import AppKit

/// Só nas versões de teste, com "-LogClicks YES": diz no diário que vista do AppKit ficou com cada clique, de dentro para fora
/// (no CI não há outra forma de saber porque é que um clique se perdeu).
enum MacDebug {
    @MainActor static func logClicks() {
        guard UserDefaults.standard.bool(forKey: "LogClicks") else { return }
        NSEvent.addLocalMonitorForEvents(matching: .leftMouseDown) { event in
            let at = event.locationInWindow
            var chain: [String] = []
            var view = event.window?.contentView?.hitTest(at)
            while let v = view, chain.count < 12 {
                let r = v.convert(v.bounds, to: nil)
                chain.append("\(type(of: v)) \(Int(r.minX)),\(Int(r.minY)) \(Int(r.width))x\(Int(r.height))")
                view = v.superview
            }
            DebugLog.add("Click \(Int(at.x)),\(Int(at.y)): " + chain.joined(separator: " < "))
            return event
        }
    }
}
#endif
