import SwiftUI

/// Os canais ao mesmo tempo no iPad (até quatro), todos a 16:9, na grelha que os deixa maiores no espaço que há: dois
/// ficam lado a lado numa imagem larga e um por cima do outro num iPad em ecrã inteiro. Com [big], esse fica na imagem
/// grande e os outros numa tira por baixo (ou ao lado, se assim ela ficar maior).
struct TileGrid: Layout {
    var big: Int?
    var gap: CGFloat = 6

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        proposal.replacingUnspecifiedDimensions()
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, r) in zip(subviews, Self.frames(subviews.count, in: bounds.size, big: big, gap: gap)) {
            view.place(at: CGPoint(x: bounds.minX + r.minX, y: bounds.minY + r.minY), anchor: .topLeading, proposal: ProposedViewSize(r.size))
        }
    }

    static func frames(_ count: Int, in size: CGSize, big: Int?, gap: CGFloat) -> [CGRect] {
        guard count > 1 else { return [CGRect(origin: .zero, size: size)] }
        if let big, (0..<count).contains(big) { return withBig(big, of: count, in: size, gap: gap) }
        // Quantas colunas deixam as imagens maiores (com um empate, mais colunas: lado a lado antes de por cima).
        var cols = 1
        var width: CGFloat = 0
        for c in 1...count {
            let rows = CGFloat((count + c - 1) / c)
            let w = min((size.width - gap * CGFloat(c - 1)) / CGFloat(c), (size.height - gap * (rows - 1)) / rows * 16 / 9)
            if w > width - 4 { (cols, width) = (c, w) }
        }
        let height = width * 9 / 16
        let rows = (count + cols - 1) / cols
        let top = (size.height - height * CGFloat(rows) - gap * CGFloat(rows - 1)) / 2
        return (0..<count).map { i in
            let row = i / cols
            // A última linha pode não estar cheia: fica ao centro.
            let across = CGFloat(row == rows - 1 ? count - row * cols : cols)
            let left = (size.width - width * across - gap * (across - 1)) / 2
            return CGRect(x: left + CGFloat(i % cols) * (width + gap), y: top + CGFloat(row) * (height + gap), width: width, height: height)
        }
    }

    private static func withBig(_ big: Int, of count: Int, in size: CGSize, gap: CGFloat) -> [CGRect] {
        let small = CGFloat(count - 1)
        // A tira por baixo (cabem três lado a lado) e a tira ao lado (cabem três umas por cima das outras).
        let underWidth = min((size.width - 2 * gap) / 3, size.height * 0.3 * 16 / 9), underHeight = underWidth * 9 / 16
        let sideWidth = min(size.width * 0.28, (size.height - 2 * gap) / 3 * 16 / 9), sideHeight = sideWidth * 9 / 16
        let overBig = min(size.width, (size.height - underHeight - gap) * 16 / 9)
        let besideBig = min(size.width - sideWidth - gap, size.height * 16 / 9)
        let others = (0..<count).filter { $0 != big }
        var frames = [CGRect](repeating: .zero, count: count)
        if overBig >= besideBig {
            let height = overBig * 9 / 16
            let top = (size.height - height - gap - underHeight) / 2
            let left = (size.width - small * underWidth - (small - 1) * gap) / 2
            frames[big] = CGRect(x: (size.width - overBig) / 2, y: top, width: overBig, height: height)
            for (k, i) in others.enumerated() {
                frames[i] = CGRect(x: left + CGFloat(k) * (underWidth + gap), y: top + height + gap, width: underWidth, height: underHeight)
            }
        } else {
            let height = besideBig * 9 / 16
            let left = (size.width - besideBig - gap - sideWidth) / 2
            let top = (size.height - small * sideHeight - (small - 1) * gap) / 2
            frames[big] = CGRect(x: left, y: (size.height - height) / 2, width: besideBig, height: height)
            for (k, i) in others.enumerated() {
                frames[i] = CGRect(x: left + besideBig + gap, y: top + CGFloat(k) * (sideHeight + gap), width: sideWidth, height: sideHeight)
            }
        }
        return frames
    }
}
