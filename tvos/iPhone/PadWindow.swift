import SwiftUI

extension GeometryProxy {
    /// Ver EnvironmentValues.windowButtons (só na vista que enche a janela).
    var windowButtons: CGSize {
        guard #available(iOS 26.0, *) else { return .zero }
        // A encher o ecrã, os botões só aparecem com o menu do iPad, puxado de cima: não tapam nada.
        let i = safeAreaInsets, screen = UIScreen.main.bounds.size
        if size.width + i.leading + i.trailing >= screen.width, size.height + i.top + i.bottom >= screen.height { return .zero }
        return containerCornerInsets.topLeading
    }
}
