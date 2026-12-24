import GoatShared
import SwiftUI

/*
 * A barra de vidro com os botões do canal, por cima do vídeo: a mesma em todas as apps. Quais são, por que ordem e quais perdem o
 * nome quando não cabem todos dizem-no as regras partilhadas com o Android e o Windows (HudRules): nunca desliza nem fica cortada.
 */

/// Os botões que um computador tem na barra (os nomes são os das regras).
enum HudKey: String {
    case pause = "PAUSE", startOver = "START_OVER", goLive = "GO_LIVE", channels = "CHANNELS", guide = "GUIDE", record = "RECORD"
    case audio = "AUDIO", subtitles = "SUBTITLES", more = "MORE", layout = "LAYOUT", addChannel = "ADD_CHANNEL", changeChannel = "CHANGE_CHANNEL"
}

struct HudItem: Identifiable {
    let key: HudKey
    fileprivate let rule: GoatShared.HudButton
    var id: String { key.rawValue }

    /// Os da barra com um canal, pela ordem das regras.
    static func bar(canPause: Bool, offLive: Bool, canStartOver: Bool, canRecord: Bool) -> [HudItem] {
        items(GoatShared.HudRules.shared.bar(s: state(canPause, offLive, canStartOver, canRecord, extras: 0, more: true)))
    }

    /// Com vários canais: os do conjunto, e o som e as legendas do que se ouve. [change]: ouve-se um dos extra, que se pode trocar.
    static func several(count: Int, free: Bool, change: Bool) -> [HudItem] {
        let now = state(false, false, false, false, extras: count, more: free)
        let all = items(GoatShared.HudRules.shared.more(s: now) + GoatShared.HudRules.shared.bar(s: now))
        let wanted: [HudKey] = [.layout, .addChannel] + (change ? [.changeChannel] : []) + [.audio, .subtitles]
        return wanted.compactMap { key in all.first { $0.key == key } }
    }

    private static func state(_ canPause: Bool, _ offLive: Bool, _ canStartOver: Bool, _ canRecord: Bool, extras: Int, more: Bool) -> GoatShared.HudState {
        GoatShared.HudState(canPause: canPause, offLive: offLive, canStartOver: canStartOver, canRecord: canRecord, extras: Int32(extras), canAddChannel: more,
                            backup: false, canSavePicture: false, settings: false)
    }

    private static func items(_ rules: [GoatShared.HudButton]) -> [HudItem] { rules.compactMap { rule in HudKey(rawValue: rule.name).map { HudItem(key: $0, rule: rule) } } }
}

/// As medidas da barra: em ecrã inteiro, e na página (o vídeo é mais pequeno).
struct HudSize {
    let bar: CGFloat
    let button: CGFloat
    let radius: CGFloat
    let text: CGFloat
    let icon: CGFloat
    /// O espaço de cada lado de um botão: o normal e, sem lugar para todos os nomes, o mais curto.
    let roomy: CGFloat
    let tight: CGFloat

    static let full = HudSize(bar: 58, button: 46, radius: 17, text: 15, icon: 16, roomy: 16, tight: 10)
    /// (Para um dedo, os botões não têm menos de 44 pontos.)
    static let page = Desktop.on ? HudSize(bar: 50, button: 38, radius: 15, text: 14, icon: 15, roomy: 14, tight: 9)
        : HudSize(bar: 56, button: 44, radius: 17, text: 15, icon: 17, roomy: 15, tight: 10)
    /// Entre dois botões, e entre o ícone e o nome.
    static let gap: CGFloat = 2, beside: CGFloat = 8

    /// O ícone, com a folga dele.
    var glyph: CGFloat { icon + 7 }
}

/// Como a barra cabe numa largura: que espaço tem cada botão, quais têm o nome escrito, e se o fim dela (ver HudEnds) cabe inteiro.
struct HudFit {
    var edge: CGFloat
    var named: Set<String> = []
    var whole = true

    /// Num tablet, em ecrã inteiro ([full]) só a pausa tem o nome.
    init(_ items: [HudItem], titles: [String], size: HudSize, width: CGFloat, full: Bool) {
        edge = size.tight
        for whole in HudEnds.sizes {
            let room = width - 14 - HudEnds.width(size, size.tight, full: full, whole: whole)
            guard CGFloat(items.count) * (size.glyph + 2 * size.tight + HudSize.gap) <= room else { continue }
            let names = titles.map { KotlinFloat(float: Float(TextWidth.of($0, size: size.text, weight: 600) + HudSize.beside + 1)) }
            let fit = GoatShared.HudRules.shared.fit(bar: items.map(\.rule), names: names, icon: Float(size.glyph), width: Float(room),
                                                     roomy: Float(2 * size.roomy + HudSize.gap), tight: Float(2 * size.tight + HudSize.gap))
            (edge, self.whole) = (fit.tight ? size.tight : size.roomy, whole)
            named = Set(zip(items, fit.named).filter { $0.1.boolValue }.map { $0.0.id })
            if full, !Desktop.on { (edge, named) = (size.roomy, named.intersection([HudKey.pause.rawValue])) }
            return
        }
        // Uma janela muito pequena: só os ícones, encostados.
        (edge, whole) = (4, false)
    }
}

/// "1080p · 50 fps · 5.1": o que se está a receber, numa linha sossegada, igual em todas as apps.
enum StreamLine {
    static func text(height: Int, fps: Double, sound: String?, hdr: String?) -> String {
        GoatShared.HudRules.shared.streamLine(height: Int32(height), fps: Float(fps), sound: sound, hdr: hdr)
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
    var tint: Color?
    let action: () -> Void

    var body: some View {
        Button(action: action) { HudBarLabel(symbol: symbol, title: title, size: size, edge: edge, named: named, main: main, tint: tint) }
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
        .background(main ? AnyShapeStyle(OnPicture.text) : AnyShapeStyle(OnPicture.text.opacity(over ? 0.16 : 0)),
                    in: RoundedRectangle(cornerRadius: size.radius - 5, style: .continuous))
        .contentShape(Rectangle())
        .overlay(alignment: .top) {
            if over, !named {
                Text(title).font(.goat(size: 13, weight: .semibold)).foregroundStyle(OnPicture.text).fixedSize()
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .background(Color.black.opacity(0.78), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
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
