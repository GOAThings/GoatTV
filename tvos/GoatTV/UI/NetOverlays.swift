import SwiftUI
import GoatCore

/*
 * A ligação do canal a dar: o veredicto no topo da página Ligação. (Os números no canto do vídeo são em ChannelNumbers, e
 * as palavras em NetWords.)
 */

/**
 * O veredicto no topo da página Ligação: o que se passa numa frase e, quando chega pouco, uma barra com o que
 * chega contra o que o canal precisa (o traço branco).
 */
struct NetVerdictCard: View {
    @Environment(AppModel.self) private var model
    let st: NetState

    var body: some View {
        let s = model.strings
        let tone = st.verdict.tone
        let shape = RoundedRectangle(cornerRadius: Corners.side.panel, style: .continuous)
        HStack(alignment: .top, spacing: 28) {
            Image(systemName: st.verdict == .slow ? st.link.icon : (st.verdict == .good ? "checkmark" : "exclamationmark.triangle.fill"))
                .font(.system(size: 40, weight: .semibold))
                .foregroundStyle(tone)
                .frame(width: 80, height: 80)
                .background(RoundedRectangle(cornerRadius: Corners.side.card, style: .continuous).fill(tone.opacity(0.22)))
            VStack(alignment: .leading, spacing: 8) {
                Text(s.netTitle(st)).font(Fonts.rowTitle)
                Text(s.netText(st)).font(Fonts.rowSubtitle).foregroundStyle(Theme.textDim).fixedSize(horizontal: false, vertical: true)
                if st.verdict == .slow, let getting = st.gettingKbps, let needs = st.needsKbps {
                    // A escala vai até um terço acima do que o canal precisa: o traço fica a 3/4.
                    let scale = Double(needs) * 4 / 3
                    GeometryReader { geo in
                        ZStack(alignment: .leading) {
                            Capsule().fill(Color.white.opacity(0.10)).frame(height: 16)
                            Capsule().fill(tone).frame(width: geo.size.width * min(max(Double(getting) / scale, 0.02), 1), height: 16)
                            Rectangle().fill(Color.white).frame(width: 4, height: 28).offset(x: geo.size.width * 0.75 - 2)
                        }
                        .frame(maxHeight: .infinity)
                    }
                    .frame(height: 28)
                    .padding(.top, 16)
                    HStack {
                        Text(s.r("net_bar_getting", mbps(getting)))
                        Spacer()
                        Text(s.r("net_bar_needs", mbps(needs)))
                    }
                    .font(.goat(size: 20).monospacedDigit())
                    .foregroundStyle(Theme.textDim)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(32)
        .background(shape.fill(LinearGradient(colors: [tone.opacity(0.20), tone.opacity(0.06)], startPoint: .topLeading, endPoint: .bottomTrailing)))
        .overlay(shape.strokeBorder(tone.opacity(0.35), lineWidth: 2))
        .padding(.horizontal, 8)
        .padding(.bottom, 12)
    }
}
