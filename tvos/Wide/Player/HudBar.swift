import GoatCore
import SwiftUI

/*
 * A barra de vidro com os botões do canal, por cima do vídeo: a mesma em todas as apps. Quais são, por que ordem e quais perdem o
 * nome quando não cabem todos dizem-no as regras partilhadas (HudRules): nunca desliza nem fica cortada.
 */

/// As medidas da barra: em ecrã inteiro, e na página (o vídeo é mais pequeno). Num iPad é uma só: um dedo precisa de 44 pontos.
struct HudSize {
    let bar: CGFloat
    let button: CGFloat
    let text: CGFloat
    let icon: CGFloat
    /// O espaço de cada lado de um botão: o normal e, sem lugar para todos os nomes, o mais curto.
    let roomy: CGFloat
    let tight: CGFloat

    static let full = Desktop.on ? HudSize(bar: 58, button: 46, text: 15, icon: 16, roomy: 16, tight: 10) : finger
    static let page = Desktop.on ? HudSize(bar: 50, button: 38, text: 14, icon: 15, roomy: 14, tight: 9) : finger
    private static let finger = HudSize(bar: 56, button: 44, text: 16, icon: 17, roomy: 16, tight: 10)
    /// Entre dois botões, e entre o ícone e o nome.
    static let gap: CGFloat = 2, beside: CGFloat = 8

    /// O ícone, com a folga dele.
    var glyph: CGFloat { icon + 7 }
}

/// Como a barra cabe numa largura: que espaço tem cada botão, quais têm o nome escrito, e se o fim dela (ver HudEnds) cabe inteiro.
struct HudFit {
    var edge: CGFloat
    var named: Set<HudButton> = []
    var whole = true

    init(_ items: [HudButton], titles: [String], size: HudSize, width: CGFloat) {
        edge = size.tight
        for whole in HudEnds.sizes {
            let room = width - 14 - HudEnds.width(size, size.tight, whole: whole)
            guard CGFloat(items.count) * (size.glyph + 2 * size.tight + HudSize.gap) <= room else { continue }
            let names = titles.map { Double(TextWidth.of($0, size: size.text, weight: 600) + HudSize.beside + 1) }
            // (Com um dedo ou um rato nenhum botão cresce ao ser escolhido, como na TV: cabem mais nomes.)
            let fit = HudRules.fit(items, names: names, icon: Double(size.glyph), width: Double(room), roomy: Double(2 * size.roomy + HudSize.gap),
                                   tight: Double(2 * size.tight + HudSize.gap), grows: false)
            (edge, self.whole) = (fit.tight ? size.tight : size.roomy, whole)
            named = Set(zip(items, fit.named).filter(\.1).map(\.0))
            return
        }
        // Uma janela muito pequena: só os ícones, encostados.
        (edge, whole) = (4, false)
    }
}

/// Um botão da barra: o ícone e o nome. O principal é branco com a escrita escura. Só com o ícone, o nome aparece por cima ao pousar o
/// rato.
struct HudBarButton: View {
    let symbol: String
    let title: String
    let size: HudSize
    var edge: CGFloat?
    var named = true
    var main = false
    /// O cartão dele está aberto.
    var open = false
    var tint: Color?
    let action: () -> Void

    var body: some View {
        Button(action: action) { HudBarLabel(symbol: symbol, title: title, size: size, edge: edge, named: named, main: main, open: open, tint: tint) }
            .buttonStyle(.plain)
            .accessibilityLabel(title)
    }
}

struct HudBarLabel: View {
    let symbol: String
    let title: String
    let size: HudSize
    var edge: CGFloat?
    var named = true
    var main = false
    /// O cartão dele está aberto.
    var open = false
    var tint: Color?
    @State private var over = false

    var body: some View {
        let ink = main ? Look.black.onSolid.color : OnPicture.text
        HStack(spacing: HudSize.beside) {
            Image(systemName: symbol).font(.system(size: size.icon, weight: .semibold)).foregroundStyle(main ? ink : tint ?? ink).frame(width: size.glyph)
            if named { Text(title).font(.goat(size: size.text, weight: .semibold)).lineLimit(1).fixedSize() }
        }
        .foregroundStyle(ink)
        .padding(.horizontal, edge ?? size.roomy)
        .frame(height: size.button)
        .background(main ? AnyShapeStyle(OnPicture.text) : AnyShapeStyle(OnPicture.text.opacity(over || open ? 0.16 : 0)),
                    in: RoundedRectangle(cornerRadius: TouchCorners.inside(TouchCorners.player.bar(size.bar), (size.bar - size.button) / 2), style: .continuous))
        .contentShape(Rectangle())
        .overlay(alignment: .top) {
            if over, !named, !open {
                Text(title).font(.goat(size: 13, weight: .semibold)).foregroundStyle(OnPicture.text).fixedSize()
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .background(Color.black.opacity(0.78), in: RoundedRectangle(cornerRadius: TouchCorners.player.tag, style: .continuous))
                    .offset(y: -40)
                    .allowsHitTesting(false)
            }
        }
        .onHover { over = $0 }
    }
}

extension View {
    /// O vidro por cima do vídeo: desfoca o que está por trás e escurece-o um pouco, igual em todas as cores da app.
    func pictureGlass(_ radius: CGFloat) -> some View { modifier(PictureGlass(shape: RoundedRectangle(cornerRadius: radius, style: .continuous))) }
}

private struct PictureGlass: ViewModifier {
    let shape: RoundedRectangle

    func body(content: Content) -> some View {
        content
            .background { shape.fill(Color.black.opacity(0.22)).background(.ultraThinMaterial, in: shape).environment(\.colorScheme, .dark) }
            .overlay { shape.strokeBorder(OnPicture.text.opacity(0.14), lineWidth: 1).allowsHitTesting(false) }
    }
}
