import SwiftUI

/// O tamanho dos menus num computador (uma TV ligada a ele vê-se de longe): ⌘+ e ⌘− mudam-no, e ⌘0 volta ao normal. Os passos são os do
/// Windows, e a escolha é só deste computador. (No iPhone e no iPad fica sempre no normal. Lê-se também fora da thread principal, onde se
/// fazem as medidas dos ecrãs.)
@Observable
final class MenuSize: @unchecked Sendable {
    static let shared = MenuSize()

    /// Os tamanhos que há, em percentagem do normal.
    static let steps = [75, 85, 100, 110, 125, 150, 175, 200]
    private static let key = "menu_size"

    private(set) var percent: Int
    var scale: CGFloat { CGFloat(percent) / 100 }

    private init() {
        let kept = UserDefaults.standard.integer(forKey: Self.key)
        percent = Self.steps.contains(kept) ? kept : 100
    }

    func step(_ by: Int) {
        let at = (Self.steps.firstIndex(of: percent) ?? 2) + by
        set(Self.steps[min(max(at, 0), Self.steps.count - 1)])
    }

    func set(_ next: Int) {
        percent = next
        UserDefaults.standard.set(next, forKey: Self.key)
    }
}
