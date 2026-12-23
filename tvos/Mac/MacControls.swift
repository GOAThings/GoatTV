import SwiftUI

extension VideoPane {
    /// Os botões por cima do vídeo num Mac. Por agora são os do iPad.
    @ViewBuilder var desktopControls: some View {
        if multi { multiOverlay } else { overlay }
    }
}

/// As linhas das Definições → Aspeto que só um computador tem. Por agora, nenhuma.
struct DesktopAppearanceRows: View {
    var body: some View { EmptyView() }
}
