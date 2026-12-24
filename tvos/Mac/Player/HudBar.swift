import AppKit
import SwiftUI

/*
 * A barra de botões por cima do vídeo, a mesma em todos os aparelhos (HUD 41): os mesmos botões, pela mesma ordem, e cabe sempre.
 * Nunca desliza nem fica cortada: sem espaço para todos os nomes, primeiro encolhem as folgas e depois os botões perdem o nome, por
 * uma ordem certa.
 */

enum HudButton: Hashable, CaseIterable {
    case pause, startOver, goLive, channels, guide, record, audio, subtitles, more

    /// Quais, e por que ordem. O que não se pode fazer agora não aparece.
    static func shown(canPause: Bool, live: Bool, canStartOver: Bool, canRecord: Bool) -> [HudButton] {
        var list: [HudButton] = canPause ? [.pause] : []
        // Atrás do direto ou num catch-up, voltar a ele fica no lugar do princípio do programa.
        if !live { list.append(.goLive) } else if canStartOver { list.append(.startOver) }
        list += [.channels, .guide]
        if canRecord { list.append(.record) }
        return list + [.audio, .subtitles, .more]
    }

    /// Os que perdem o nome primeiro.
    private var small: Bool { self == .audio || self == .subtitles || self == .more }

    /// Quem fica com o nome escrito em [room] pontos: [names], a largura do nome de cada um; [icon], a de um botão só com o ícone.
    /// A folga encolhe antes de se tirar algum.
    static func fit(_ list: [HudButton], names: [HudButton: CGFloat], icon: CGFloat, room: CGFloat, gaps: (wide: CGFloat, small: CGFloat)) -> (named: Set<HudButton>, gap: CGFloat) {
        func width(_ named: Set<HudButton>, _ gap: CGFloat) -> CGFloat {
            list.reduce(CGFloat(list.count - 1) * gap) { $0 + icon + (named.contains($1) ? names[$1] ?? 0 : 0) }
        }
        var named = Set(list)
        if width(named, gaps.wide) <= room { return (named, gaps.wide) }
        if width(named, gaps.small) <= room { return (named, gaps.small) }
        named = named.filter { !$0.small }
        // Depois os outros, a partir da direita: a pausa é a última a perdê-lo.
        for button in list.reversed() where named.contains(button) {
            if width(named, gaps.small) <= room { break }
            named.remove(button)
        }
        return (named, gaps.small)
    }
}

/// As medidas da barra: em ecrã inteiro, e na página (o vídeo é mais pequeno).
struct HudSize {
    let bar: CGFloat
    let button: CGFloat
    let radius: CGFloat
    let text: CGFloat
    let icon: CGFloat
    let edge: CGFloat

    static let full = HudSize(bar: 58, button: 46, radius: 17, text: 15, icon: 16, edge: 13)
    static let page = HudSize(bar: 50, button: 38, radius: 15, text: 14, icon: 15, edge: 11)
    /// Só com os ícones, numa janela pequena.
    static let small = HudSize(bar: 50, button: 36, radius: 15, text: 13.5, icon: 14, edge: 6)

    /// A largura de um botão só com o ícone.
    var iconWidth: CGFloat { icon + 8 + edge * 2 }

    /// A mais, com o nome escrito.
    func width(_ name: String) -> CGFloat { TextWidth.of(name, size: text, weight: 600) + 10 }
}

/// Um botão da barra: o ícone e o nome. O principal é branco com a escrita escura. Só com o ícone, o nome aparece ao parar o rato.
struct HudBarButton: View {
    let symbol: String
    let title: String
    let size: HudSize
    var named = true
    var main = false
    var tint: Color?
    let action: () -> Void

    var body: some View {
        Button(action: action) { HudBarLabel(symbol: symbol, title: title, size: size, named: named, main: main, tint: tint) }
            .buttonStyle(.plain)
            .help(named ? "" : title)
            .accessibilityLabel(title)
    }
}

struct HudBarLabel: View {
    let symbol: String
    let title: String
    let size: HudSize
    var named = true
    var main = false
    var tint: Color?
    @State private var over = false

    var body: some View {
        let ink = main ? Look.black.onSolid.color : OnPicture.text
        HStack(spacing: 9) {
            Image(systemName: symbol).font(.system(size: size.icon, weight: .semibold)).foregroundStyle(main ? ink : tint ?? ink)
                .frame(width: size.icon + 8)
            if named { Text(title).font(.goat(size: size.text, weight: .semibold)).lineLimit(1).fixedSize() }
        }
        .foregroundStyle(ink)
        .padding(.horizontal, size.edge)
        .frame(height: size.button)
        .background(main ? AnyShapeStyle(OnPicture.text) : AnyShapeStyle(OnPicture.text.opacity(over ? 0.16 : 0)),
                    in: RoundedRectangle(cornerRadius: size.radius - 5, style: .continuous))
        .contentShape(Rectangle())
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
