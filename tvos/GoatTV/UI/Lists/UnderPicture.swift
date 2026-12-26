import CoreText
import GoatCore
import SwiftUI
import UIKit

/// O que fica por baixo da imagem do canal, a [top] do cimo do ecrã (medidas do desenho).
struct UnderPicture<Content: View>: View {
    let look: BesideLook
    let top: Double
    @ViewBuilder let content: Content

    var body: some View {
        content
            .frame(width: CGFloat(look.picture.width) * look.unit, alignment: .topLeading)
            .padding(.leading, CGFloat(BesideSize.left) * look.unit)
            .padding(.top, CGFloat(top) * look.unit)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// Mostra o que há a dizer de [value], mas só quando se pára: a andar pela lista apaga-se, e não se faz nada enquanto as linhas se mexem. [rest]: quanto se
/// espera antes de mostrar o novo.
struct AtRest<Value: Equatable, Content: View>: View {
    let value: Value?
    var rest: Duration = .milliseconds(150)
    @ViewBuilder let content: (Value) -> Content
    @State private var shown: Value?
    @State private var alpha = 0.0

    var body: some View {
        ZStack(alignment: .topLeading) { if let shown { content(shown) } }
            .opacity(alpha)
            .task(id: value) {
                if value != shown {
                    if shown != nil {
                        withAnimation(.linear(duration: 0.09)) { alpha = 0 }
                        try? await Task.sleep(for: .milliseconds(90))
                    }
                    try? await Task.sleep(for: rest)
                    guard !Task.isCancelled else { return }
                    shown = value
                    // Fazê-lo custa mais do que um frame: só depois começa a ver-se.
                    try? await Task.sleep(for: .milliseconds(34))
                }
                if !Task.isCancelled, value != nil { withAnimation(.easeOut(duration: 0.2)) { alpha = 1 } }
            }
    }
}

extension BesideLook {
    /// A letra das palavras por baixo da imagem ([size] nas medidas do desenho).
    func font(_ size: CGFloat, _ weight: CGFloat, digits: Bool = false) -> Font { Font(uiFont(size, weight, digits: digits) as CTFont) }
    func uiFont(_ size: CGFloat, _ weight: CGFloat, digits: Bool = false) -> UIFont { GoatFont.ui(size * unit * text, weight: weight, digits: digits) }
}

/// O nome do escolhido e o que há a dizer dele. [more]: por baixo, como as escolhas de uma definição.
struct UnderWords<More: View>: View {
    let look: BesideLook
    let title: String
    let text: String?
    var lines = 3
    @ViewBuilder let more: More

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title)
                .font(look.font(30, 680)).tracking(-0.6 * look.unit)
                .foregroundStyle(.white)
                .lineLimit(1)
                .frame(height: 38 * look.unit * look.text)
            if let text, !text.isEmpty {
                Text(text)
                    .font(look.font(20, 450))
                    .lineSpacing(3 * look.unit)
                    .foregroundStyle(.white.opacity(0.62))
                    .lineLimit(lines)
                    .padding(.top, 8 * look.unit)
            }
            more
        }
    }
}

extension UnderWords where More == EmptyView {
    init(look: BesideLook, title: String, text: String?, lines: Int = 3) { self.init(look: look, title: title, text: text, lines: lines) { EmptyView() } }
}

/// Um programa por baixo da imagem: a imagem dele, a hora (ou o canal) e o nome.
struct ProgrammeCard: Identifiable {
    let id: String
    let channel: Channel
    let programme: EpgEntry?
    let top: String
    let title: String
    /// Quanto já passou do que está a dar agora.
    var done: Double?
    /// O canal também se vê, num canto da imagem (nos grupos).
    var named = false
}

struct ProgrammeCards: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    let cards: [ProgrammeCard]
    let look: BesideLook
    /// O mosaico pequeno de um canal.
    let badge: (Channel) async -> ListPicture?

    var body: some View {
        let u = look.unit, gap = CGFloat(BesideSize.cardGap), width = (CGFloat(look.picture.width) - gap * CGFloat(BesideSize.cards - 1)) / CGFloat(BesideSize.cards) * u
        HStack(alignment: .top, spacing: gap * u) {
            ForEach(Array(cards.enumerated()), id: \.element.id) { i, card in
                VStack(alignment: .leading, spacing: 0) {
                    ProgrammeTile(channel: card.channel, programme: card.programme, size: CGSize(width: width, height: (width * 9 / 16).rounded())) { picture in
                        ZStack(alignment: .topLeading) {
                            Color.clear
                            if card.named, picture, model.prefs.showLogos { ChannelBadge(channel: card.channel, get: badge).padding(8 * u) }
                            if let done = card.done { bar(done, width).frame(maxHeight: .infinity, alignment: .bottom) }
                        }
                    }
                    Text(card.top)
                        .font(look.font(15, 600, digits: true))
                        .foregroundStyle(.white.opacity(i == 0 && !card.named ? 0.95 : 0.6))
                        .frame(height: 20 * u * look.text)
                        .padding(.top, 9 * u)
                    Text(card.title)
                        .font(look.font(18, 620)).tracking(-0.2 * u)
                        .foregroundStyle(.white)
                        .frame(height: 24 * u * look.text)
                }
                .lineLimit(1)
                .frame(width: width, alignment: .leading)
            }
        }
    }

    private func bar(_ done: Double, _ width: CGFloat) -> some View {
        let u = look.unit, long = width - 24 * u
        return ZStack(alignment: .leading) {
            Capsule().fill(.white.opacity(0.32))
            Capsule().fill(.white).frame(width: max(4 * u, long * CGFloat(min(max(done, 0), 1))))
        }
        .frame(width: long, height: 4 * u)
        .padding(.horizontal, 12 * u)
        .padding(.vertical, 10 * u)
    }
}

private struct ChannelBadge: View {
    let channel: Channel
    let get: (Channel) async -> ListPicture?
    @State private var picture: ListPicture?

    var body: some View {
        // (A imagem traz uma margem à volta.)
        let pad = ListPicture.pad
        ZStack {
            if let picture {
                Image(decorative: picture.image, scale: 1).resizable()
                    .frame(width: picture.size.width + 2 * pad, height: picture.size.height + 2 * pad)
                    .padding(-pad)
            }
        }
        .task(id: channel.uid) { picture = await get(channel) }
    }
}

// MARK: As escolhas

/// Uma escolha por baixo da imagem.
struct Chip {
    let label: String
    var swatch: AnyShapeStyle?

    /// As medidas do desenho: as margens dentro dela, o espaço entre duas, e a amostra de uma cor.
    static let side: CGFloat = 22, edge: CGFloat = 11, gap: CGFloat = 12, dot: CGFloat = 18, apart: CGFloat = 10, line: CGFloat = 25, round: CGFloat = 14

    /// Quantas filas no máximo; com mais do que isso, as escolhas são uma página.
    private static let rows = 2
    /// Uma escolha com duas letras, e o espaço a seguir.
    private static let smallest: CGFloat = 76

    /// Todas elas cabem por baixo da imagem, depois do nome da linha e do que se diz dela ([about]).
    static func fit(_ chips: [Chip], _ about: String?, _ look: BesideLook) -> Bool {
        let wide = CGFloat(look.picture.width)
        // (Tantas nunca cabem, por mais curtas que sejam: não se medem os nomes de todas as línguas para o saber.)
        guard CGFloat(chips.count) * smallest <= wide * CGFloat(rows) else { return false }
        let font = look.uiFont(19, 620)
        var line = 1, x: CGFloat = 0
        for chip in chips {
            let words = (chip.label as NSString).size(withAttributes: [.font: font]).width / look.unit
            let w = words + 2 * side + (chip.swatch == nil ? 0 : dot + apart)
            if x > 0, x + w > wide { (line, x) = (line + 1, 0) }
            if line > rows { return false }
            x += w + gap
        }
        var top = CGFloat(look.picture.wordsTop) + 38 * look.text
        if let about, !about.isEmpty {
            let font = look.uiFont(20, 450), high = (about as NSString).boundingRect(with: CGSize(width: wide * look.unit, height: 10_000), options: .usesLineFragmentOrigin, attributes: [.font: font], context: nil).height
            top += 8 + min(3, (high / font.lineHeight).rounded()) * (font.lineHeight / look.unit + 3)
        }
        return top + 20 + CGFloat(line) * (Self.line * look.text + 2 * edge) + CGFloat(line - 1) * gap <= CGFloat(look.high) - 6
    }
}

/// As escolhas de uma definição: a que está a valer a branco, e um contorno à volta daquela em que se está ([at]; -1: em nenhuma).
struct Chips: View {
    let chips: [Chip]
    let chosen: Int
    let at: Int
    let look: BesideLook

    var body: some View {
        let u = look.unit, round = Chip.round * u
        ChipFlow(gap: Chip.gap * u) {
            ForEach(chips.indices, id: \.self) { i in
                let on = i == chosen
                HStack(spacing: Chip.apart * u) {
                    if let swatch = chips[i].swatch { Circle().fill(swatch).frame(width: Chip.dot * u, height: Chip.dot * u) }
                    Text(chips[i].label)
                        .font(look.font(19, 620)).tracking(-0.2 * u)
                        .foregroundStyle(on ? Theme.hex(0x0A0B0E) : Color.white)
                        .lineLimit(1)
                        .fixedSize()
                        .frame(height: Chip.line * u * look.text)
                }
                .padding(.horizontal, Chip.side * u)
                .padding(.vertical, Chip.edge * u)
                .background(RoundedRectangle(cornerRadius: round, style: .continuous).fill(on ? Color.white : Theme.hex(0x1B1E26)))
                .overlay {
                    if i == at { RoundedRectangle(cornerRadius: round + 6 * u, style: .continuous).strokeBorder(Theme.accentStart(look.accent), lineWidth: 3 * u).padding(-6 * u) }
                }
            }
        }
        .padding(.top, 20 * u)
    }
}

/// Umas a seguir às outras, e as que não cabem na fila seguinte.
private struct ChipFlow: Layout {
    let gap: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize { flow(subviews, proposal.width ?? .infinity).size }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, spot) in zip(subviews, flow(subviews, bounds.width).spots) { view.place(at: CGPoint(x: bounds.minX + spot.x, y: bounds.minY + spot.y), proposal: .unspecified) }
    }

    private func flow(_ views: Subviews, _ wide: CGFloat) -> (spots: [CGPoint], size: CGSize) {
        var spots: [CGPoint] = [], x: CGFloat = 0, y: CGFloat = 0, high: CGFloat = 0, most: CGFloat = 0
        for view in views {
            let size = view.sizeThatFits(.unspecified)
            if x > 0, x + size.width > wide + 0.5 { (x, y, high) = (0, y + high + gap, 0) }
            spots.append(CGPoint(x: x, y: y))
            x += size.width + gap
            high = max(high, size.height)
            most = max(most, x - gap)
        }
        return (spots, CGSize(width: most, height: y + high))
    }
}

/// A ListStage no ecrã do SwiftUI. É sempre a mesma: não se faz outra quando o ecrã se refaz.
struct StageSurface: UIViewRepresentable {
    let stage: ListStage

    func makeUIView(context: Context) -> UIView {
        let host = StageHost()
        host.isUserInteractionEnabled = false
        host.addSubview(stage)
        return host
    }

    func updateUIView(_ view: UIView, context: Context) {
        if stage.superview !== view { view.addSubview(stage) }
        view.setNeedsLayout()
    }

    private final class StageHost: UIView {
        override func layoutSubviews() {
            super.layoutSubviews()
            for view in subviews where view.frame != bounds { view.frame = bounds }
        }
    }
}
