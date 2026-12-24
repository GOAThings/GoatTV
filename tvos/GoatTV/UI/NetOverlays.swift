import SwiftUI
import GoatCore

/*
 * A ligação do canal a dar, como no Android (NetOverlays.kt): o veredicto no topo da página Ligação, o gráfico num
 * canto do vídeo (Ligação → Gráfico no vídeo) e o aviso "este canal está sempre a parar", com o que experimentar.
 */

private let netOk = Color(red: 0x4C / 255, green: 0xC3 / 255, blue: 0x8A / 255)

extension NetVerdict {
    /// A cor do veredicto: verde se aguenta, âmbar se há um problema, neutro enquanto mede.
    var tone: Color {
        switch self {
        case .good: return netOk
        case .slow, .gaps, .slowReply: return Theme.warning
        case .measuring: return Theme.textDim
        }
    }
}

extension Strings {
    func netTitle(_ st: NetState) -> String {
        switch st.verdict {
        case .measuring: return r("net_measuring")
        case .good: return r("net_good")
        case .slow: return r(st.link.wifi ? "net_slow_wifi" : "net_slow")
        case .gaps: return r("net_gaps")
        case .slowReply: return r("net_slow_reply")
        }
    }

    func netText(_ st: NetState) -> String {
        switch st.verdict {
        case .measuring: return r("net_measuring_sub")
        case .good: return r("net_good_sub", "\(st.bufferMs / 1000)")
        case .slow: return r("net_slow_sub", mbps(st.needsKbps ?? 0), mbps(st.gettingKbps ?? 0))
        case .gaps: return r("net_gaps_sub")
        case .slowReply: return r("net_slow_reply_sub", String(format: "%.1f", Double(st.replyMs ?? 0) / 1000))
        }
    }

    /// O veredicto numa palavra (valor da linha "Ligação" e cápsula do gráfico).
    func netShort(_ v: NetVerdict) -> String {
        switch v {
        case .measuring: return r("net_short_measuring")
        case .good: return r("net_short_good")
        case .slow: return r("net_short_slow")
        case .gaps: return r("net_short_gaps")
        case .slowReply: return r("net_short_reply")
        }
    }

    func netLink(_ l: NetLink) -> String {
        l.cable ? r("net_cable") : (l.wifi ? r("net_wifi_plain") : r("net_unknown"))
    }
}

extension NetLink {
    var icon: String { cable ? "cable.connector" : "wifi" }
}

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
        let shape = RoundedRectangle(cornerRadius: Corners.panel, style: .continuous)
        HStack(alignment: .top, spacing: 28) {
            Image(systemName: st.verdict == .slow ? st.link.icon : (st.verdict == .good ? "checkmark" : "exclamationmark.triangle.fill"))
                .font(.system(size: 40, weight: .semibold))
                .foregroundStyle(tone)
                .frame(width: 80, height: 80)
                .background(RoundedRectangle(cornerRadius: Corners.card, style: .continuous).fill(tone.opacity(0.22)))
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

/// O gráfico num canto do vídeo (Ligação → Gráfico no vídeo).
struct NetGraphCard: View {
    @Environment(AppModel.self) private var model
    let st: NetState
    let channel: String

    var body: some View {
        let s = model.strings
        let tone = st.verdict.tone
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 20) {
                Text(channel).font(Fonts.rowTitle).lineLimit(1)
                Spacer(minLength: 0)
                Text(s.netShort(st.verdict))
                    .font(.goat(size: 20, weight: .semibold))
                    .foregroundStyle(tone)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 8)
                    .background(Capsule().fill(tone.opacity(0.18)))
            }
            Text(s.r("net_last_minute")).font(.goat(size: 20)).foregroundStyle(Theme.textFaint).padding(.top, 20)
            NetChart(history: st.history, needs: st.needsKbps.map { Double($0) / 1000 })
                .frame(height: 148)
                .padding(.top, 12)
            HStack(spacing: 16) {
                stat(s.r("net_getting"), st.gettingKbps.map { s.r("net_mbit", mbps($0)) } ?? "—", st.verdict == .slow ? tone : Theme.text)
                stat(s.r("buffer"), "\(st.bufferMs / 1000) s", Theme.text)
                stat(s.r("net_stops"), "\(st.stops)", st.stops > 0 ? Theme.warning : Theme.text)
            }
            .padding(.top, 20)
            Text(s.netLink(st.link)).font(.goat(size: 20)).foregroundStyle(Theme.textFaint).padding(.top, 20)
        }
        .padding(.horizontal, 36)
        .padding(.vertical, 32)
        .frame(width: 680)
        .glass(notice: true)
    }

    private func stat(_ label: String, _ value: String, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.goat(size: 20)).foregroundStyle(Theme.textFaint).lineLimit(1)
            Text(value).font(.goat(size: 28, weight: .semibold).monospacedDigit()).foregroundStyle(color).lineLimit(1)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: Corners.card, style: .continuous).fill(Color.white.opacity(0.05)))
    }
}

/// A linha da velocidade no último minuto (encostada à direita), com a do que o canal precisa a tracejado.
private struct NetChart: View {
    let history: [Double]
    let needs: Double?

    var body: some View {
        Canvas { ctx, size in
            guard history.count >= 2 else { return }
            let top = max(history.max() ?? 0, needs ?? 0, 1) * 1.2
            func y(_ v: Double) -> CGFloat { size.height - CGFloat(v / top) * size.height }
            let step = size.width / 59
            let startX = size.width - step * CGFloat(history.count - 1)
            var line = Path()
            for (i, v) in history.enumerated() {
                let p = CGPoint(x: startX + CGFloat(i) * step, y: y(v))
                if i == 0 { line.move(to: p) } else { line.addLine(to: p) }
            }
            var fill = line
            fill.addLine(to: CGPoint(x: size.width, y: size.height))
            fill.addLine(to: CGPoint(x: startX, y: size.height))
            fill.closeSubpath()
            ctx.fill(fill, with: .linearGradient(Gradient(colors: [Theme.sky.opacity(0.4), .clear]),
                                                 startPoint: .zero, endPoint: CGPoint(x: 0, y: size.height)))
            ctx.stroke(line, with: .color(Theme.sky), style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
            if let needs {
                var dash = Path()
                dash.move(to: CGPoint(x: 0, y: y(needs)))
                dash.addLine(to: CGPoint(x: size.width, y: y(needs)))
                ctx.stroke(dash, with: .color(Theme.warning), style: StrokeStyle(lineWidth: 4, dash: [16, 12]))
            }
        }
    }
}

/// Um botão do aviso; a ação já fecha o aviso.
struct NetHintAction: Identifiable {
    let id: String
    let icon: String
    let text: String
    let perform: () -> Void
}

/**
 * O aviso "este canal está sempre a parar": a causa, com os números, e o que experimentar.
 * Aparece sozinho (uma vez por canal) quando o canal parou várias vezes em 10 minutos.
 */
struct NetHintCard<Focus: Hashable>: View {
    @Environment(AppModel.self) private var model
    let st: NetState
    let actions: [NetHintAction]
    let focus: FocusState<Focus?>.Binding
    let focusValue: (String) -> Focus

    var body: some View {
        let s = model.strings
        HStack(alignment: .top, spacing: 32) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 44, weight: .semibold))
                .foregroundStyle(Theme.warning)
                .frame(width: 88, height: 88)
                .background(RoundedRectangle(cornerRadius: Corners.card, style: .continuous).fill(Theme.warning.opacity(0.20)))
            VStack(alignment: .leading, spacing: 8) {
                Text(s.r("net_hint_title")).font(.goat(size: 34, weight: .semibold))
                Group {
                    if st.verdict == .slow, let getting = st.gettingKbps, let needs = st.needsKbps {
                        Text(s.r("net_hint_slow", "\(st.stops)", mbps(getting), mbps(needs)))
                    } else {
                        Text(s.r("net_hint_gaps", "\(st.stops)"))
                    }
                }
                .font(Fonts.rowSubtitle)
                .foregroundStyle(Theme.textDim)
                .fixedSize(horizontal: false, vertical: true)
                HStack(spacing: 4) {
                    ForEach(actions) { a in
                        Button(action: a.perform) { Label(a.text, systemImage: a.icon) }
                            .buttonStyle(HudChipStyle())
                            .focused(focus, equals: focusValue(a.id))
                    }
                }
                .padding(.top, 20)
                .focusSection()
            }
        }
        .padding(.horizontal, 48)
        .padding(.vertical, 40)
        .frame(maxWidth: 1520, alignment: .leading)
        .glass(notice: true)
    }
}
