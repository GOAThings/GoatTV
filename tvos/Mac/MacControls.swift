import SwiftUI

extension VideoPane {
    /// Os botões por cima do vídeo num Mac. Por agora são os do iPad.
    @ViewBuilder var desktopControls: some View {
        if multi { multiOverlay } else { overlay }
    }
}
