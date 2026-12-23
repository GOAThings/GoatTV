import SwiftUI

/// Onde a grelha do guia está, e para onde se manda. No Mac é outro, com os mesmos nomes (o do SwiftUI só há desde o macOS
/// 15; ver Mac/MacGuideScroll.swift).
typealias GuideScroll = ScrollPosition

extension View {
    /// Liga a grelha a [position]. [shown] diz o que interessa do que se vê (só quando muda se chama [onShown]); [onMove]
    /// recebe todos os movimentos.
    func guideScroll<T: Equatable>(_ position: Binding<GuideScroll>, shown: @escaping (CGRect) -> T, onShown: @escaping (T) -> Void,
                                   onMove: @escaping (CGPoint) -> Void) -> some View {
        scrollPosition(position)
            .onScrollGeometryChange(for: T.self) { shown($0.visibleRect) } action: { _, new in onShown(new) }
            .onScrollGeometryChange(for: CGPoint.self) { $0.contentOffset } action: { _, new in onMove(new) }
    }
}
