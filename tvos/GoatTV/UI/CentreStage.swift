import SwiftUI
import GoatCore

/*
 * O que se vê enquanto o canal não dá, como no Android (CentreStage.kt): a sintonizar e a voltar a ligar, uma linha no
 * topo ("Edge line"); a tentar os failovers, a cadeia das fontes ao centro ("Centre stage"); o aviso de que um failover
 * está a dar é a mesma linha no topo, a esvaziar-se. No ecrã dividido continua a cápsula no canto (TuningPill).
 */

private enum Stage {
    static let blue = Color(red: 0x7A / 255, green: 0x93 / 255, blue: 0xF8 / 255)
    static let cyan = Color(red: 0x46 / 255, green: 0xB3 / 255, blue: 0xF8 / 255)
    static let soft = Color(red: 0x9F / 255, green: 0xB4 / 255, blue: 0xFF / 255)
    static let dark = Color(red: 0x04 / 255, green: 0x06 / 255, blue: 0x0C / 255)
    static let node = Color(red: 0x14 / 255, green: 0x19 / 255, blue: 0x25 / 255)
    static let failed = Color(red: 1, green: 0x7B / 255, blue: 0x7B / 255)
    static let gradient = LinearGradient(colors: [cyan, blue], startPoint: .leading, endPoint: .trailing)

    /// A sombra por trás das linhas do topo: desce em curva até nada. É ela que dá leitura ao texto.
    static let topShade = LinearGradient(stops: [
        .init(color: .black.opacity(0.7), location: 0),
        .init(color: .black.opacity(0.42), location: 0.4),
        .init(color: .black.opacity(0.1), location: 0.75),
        .init(color: .clear, location: 1),
    ], startPoint: .top, endPoint: .bottom)

    static let shadeHeight: CGFloat = 220
    static let lineHeight: CGFloat = 6
}

/// Aparece passado [delay] (numa troca rápida o canal costuma dar antes e o ecrã não escurece), num fade curto.
private struct StageAppear: ViewModifier {
    let delay: Duration
    @State private var shown = false

    func body(content: Content) -> some View {
        content
            .opacity(shown ? 1 : 0)
            .task {
                if delay > .zero { try? await Task.sleep(for: delay) }
                withAnimation(.easeOut(duration: 0.22)) { shown = true }
            }
    }
}

/// A linha de luz de [from] a [to] (0–1 da largura): as pontas esbatem-se (a do início só se [fadeStart]) e o brilho à
/// volta é uma oval que se apaga.
private struct LightLine: View {
    let from: CGFloat
    let to: CGFloat
    let fadeStart: Bool
    var height: CGFloat = Stage.lineHeight

    var body: some View {
        GeometryReader { geo in
            let x0 = geo.size.width * from, x1 = geo.size.width * to
            let len = x1 - x0
            if len > 1 {
                let soft = min(96 / len, 0.5)
                ZStack(alignment: .topLeading) {
                    // O brilho: sem ponta esbatida no início estica-se para trás, para a luz não fugir de onde parte.
                    Ellipse()
                        .fill(EllipticalGradient(stops: [
                            .init(color: Stage.blue.opacity(0.28), location: 0),
                            .init(color: Stage.blue.opacity(0.11), location: 0.4),
                            .init(color: .clear, location: 1),
                        ], center: .center, startRadiusFraction: 0, endRadiusFraction: 0.5))
                        .frame(width: fadeStart ? len : len * 2, height: 72)
                        .offset(x: fadeStart ? x0 : x0 - len, y: height / 2 - 36)
                        .drawingGroup()
                    Rectangle()
                        .fill(LinearGradient(stops: [
                            .init(color: fadeStart ? Stage.cyan.opacity(0) : Stage.cyan, location: 0),
                            .init(color: Stage.cyan, location: soft),
                            .init(color: Stage.blue, location: 1 - soft),
                            .init(color: Stage.blue.opacity(0), location: 1),
                        ], startPoint: .leading, endPoint: .trailing))
                        .frame(width: len, height: height)
                        .offset(x: x0)
                }
            }
        }
        .frame(height: height)
    }
}

/// O fundo das linhas do topo: a sombra e o trilho claro onde a luz corre.
private struct EdgeTrack<Line: View>: View {
    @ViewBuilder let line: Line

    var body: some View {
        ZStack(alignment: .top) {
            Stage.topShade.frame(height: Stage.shadeHeight)
            Rectangle().fill(Color.white.opacity(0.12)).frame(height: Stage.lineHeight)
            line
        }
        .frame(maxWidth: .infinity, alignment: .top)
    }
}

/**
 * A sintonizar ou a voltar a ligar ("Edge line"): uma linha fina azul no topo do ecrã e uma linha de texto por baixo,
 * sem painel. A ligar, um pedaço de luz corre pela linha; à espera da próxima tentativa, a linha enche-se até ela.
 */
struct ConnectingLine: View {
    @Environment(AppModel.self) private var model
    let channel: String
    let reconnecting: Bool
    let attempt: Int
    let nextTryAt: Date?
    let waitSeconds: TimeInterval

    var body: some View {
        let s = model.strings
        TimelineView(.animation) { timeline in
            let now = timeline.date
            let left = nextTryAt.map { $0.timeIntervalSince(now) } ?? 0
            let waiting = left > 0 && waitSeconds > 0
            VStack(alignment: .leading, spacing: 0) {
                EdgeTrack {
                    if waiting {
                        LightLine(from: 0, to: min(max(1 - left / waitSeconds, 0), 1), fadeStart: false)
                    } else {
                        // Um pedaço de 22% da largura que entra pela esquerda e sai pela direita (1,3 s, a abrandar).
                        let t = now.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.3) / 1.3
                        let run = Self.easeInOut(t)
                        let x = -0.22 + 1.22 * run
                        LightLine(from: max(x, 0), to: min(x + 0.22, 1), fadeStart: true)
                    }
                }
                .overlay(alignment: .topLeading) {
                    HStack(alignment: .lastTextBaseline, spacing: 20) {
                        Text(Self.trimmed(reconnecting ? s.r("reconnecting") : s.r("tuning")))
                            .font(.goat(size: 34, weight: .semibold))
                        if waiting {
                            Text(s.r("seconds_short", "\(Int(left.rounded(.up)))"))
                                .font(.goat(size: 34, weight: .bold).monospacedDigit())
                                .foregroundStyle(Stage.soft)
                        }
                        Text(attempt > 0 ? s.r("reconnect_attempt", channel, "\(attempt)") : channel)
                            .font(.goat(size: 28).monospacedDigit())
                            .foregroundStyle(Theme.textDim)
                            .lineLimit(1)
                            .frame(maxWidth: 840, alignment: .leading)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(.leading, 96)
                    .padding(.top, 44)
                }
                Spacer(minLength: 0)
            }
        }
        // A sintonizar, só aparece se demorar (numa troca rápida não pisca); a voltar a ligar, logo.
        .modifier(StageAppear(delay: reconnecting ? .zero : .milliseconds(350)))
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }

    static func trimmed(_ text: String) -> String {
        var t = text
        while let last = t.last, last == "…" || last == "." { t.removeLast() }
        return t
    }

    /// A curva do Android (FastOutSlowIn), aproximada.
    static func easeInOut(_ t: Double) -> Double { t < 0.5 ? 2 * t * t : 1 - pow(-2 * t + 2, 2) / 2 }
}

/// "A lista X não responde. A dar da Y.": a linha no topo, como a de sintonizar, cheia e azul, com o aviso por baixo.
/// Esvazia-se da direita para a esquerda enquanto o aviso dura (5 s).
struct SourceNotice: View {
    let message: String
    @State private var start = Date()

    var body: some View {
        TimelineView(.animation) { timeline in
            let left = max(0, 1 - timeline.date.timeIntervalSince(start) / 5)
            VStack(spacing: 0) {
                EdgeTrack { LightLine(from: 0, to: left, fadeStart: false) }
                    .overlay(alignment: .topLeading) {
                        HStack(spacing: 20) {
                            SwapArrows().frame(width: 36, height: 36)
                            Text(message).font(.goat(size: 34, weight: .semibold)).lineLimit(1)
                        }
                        .padding(.leading, 96)
                        .padding(.trailing, 96)
                        .padding(.top, 44)
                    }
                Spacer(minLength: 0)
            }
        }
        .onChange(of: message) { _, _ in start = Date() }
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }
}

/// Duas setas opostas (trocar de fonte).
private struct SwapArrows: View {
    var body: some View {
        Canvas { ctx, size in
            let u = size.width / 24
            var p = Path()
            func line(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat) {
                p.move(to: CGPoint(x: x1 * u, y: y1 * u))
                p.addLine(to: CGPoint(x: x2 * u, y: y2 * u))
            }
            line(3, 8, 16, 8); line(3, 8, 7, 4); line(3, 8, 7, 12)
            line(21, 16, 8, 16); line(21, 16, 17, 12); line(21, 16, 17, 20)
            ctx.stroke(p, with: .color(Stage.soft), style: StrokeStyle(lineWidth: 3.6, lineCap: .round, lineJoin: .round))
        }
    }
}

/**
 * A tentar os failovers: a cadeia das fontes num carrossel. A que se está a tentar fica ao centro; quando falha, o anel
 * dela vira um ✕, a ligação à seguinte enche-se de azul e o carrossel desliza para ela.
 */
struct FailoverStage: View {
    @Environment(AppModel.self) private var model
    let channel: String
    let labels: [String]
    let active: Int
    let position: Int
    let total: Int

    var body: some View {
        let s = model.strings
        ZStack {
            Stage.dark.opacity(0.88)
            VStack(spacing: 0) {
                Text(channel).font(.goat(size: 48, weight: .bold)).lineLimit(1)
                Text("\(s.r("backup_connecting"))  ·  \(s.r("backup_position", "\(position)", "\(total)"))")
                    .font(.goat(size: 30).monospacedDigit())
                    .foregroundStyle(Theme.textDim)
                    .padding(.top, 8)
                FailoverCarousel(labels: labels, active: active)
                    .padding(.top, 12)
            }
        }
        .modifier(StageAppear(delay: .zero))
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }
}

private enum NodeState { case failed, trying, next }

private extension HorizontalAlignment {
    /// O centro do failover que se está a tentar, alinhado com o centro do ecrã.
    struct ActiveNode: AlignmentID {
        static func defaultValue(in d: ViewDimensions) -> CGFloat { d[HorizontalAlignment.center] }
    }
    static let activeNode = HorizontalAlignment(ActiveNode.self)
}

/// As fontes em fila, a [active] ao centro; o deslize até à seguinte é uma mola, e as pontas esbatem-se.
private struct FailoverCarousel: View {
    let labels: [String]
    let active: Int

    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(labels.enumerated()), id: \.offset) { i, label in
                let state: NodeState = i < active ? .failed : (i == active ? .trying : .next)
                if i > 0 { ChainLink(to: state) }
                ChainNode(label: label, state: state)
                    .alignmentGuide(.activeNode) { d in i == active ? d[HorizontalAlignment.center] : (i < active ? -10_000 : 10_000) }
            }
        }
        .fixedSize()
        .frame(maxWidth: .infinity, alignment: Alignment(horizontal: .activeNode, vertical: .center))
        .padding(.vertical, 48)
        .animation(.spring(response: 0.7, dampingFraction: 0.8), value: active)
        // As pontas esbatem-se: a parte de cada lado (30% da metade do ecrã) onde as fontes se apagam.
        .mask(LinearGradient(stops: [
            .init(color: .clear, location: 0),
            .init(color: .black, location: 0.15),
            .init(color: .black, location: 0.85),
            .init(color: .clear, location: 1),
        ], startPoint: .leading, endPoint: .trailing))
        .clipped()
    }
}

private struct ChainNode: View {
    let label: String
    let state: NodeState

    var body: some View {
        let trying = state == .trying
        let shape = RoundedRectangle(cornerRadius: Corners.card, style: .continuous)
        HStack(spacing: 18) {
            Group {
                switch state {
                case .failed: CrossMark()
                case .trying: SpinningRing()
                case .next: Circle().stroke(Color.white.opacity(0.16), lineWidth: 4)
                }
            }
            .frame(width: 34, height: 34)
            .transition(.scale(scale: 0.3).combined(with: .opacity))
            Text(label)
                .font(.goat(size: 30, weight: .semibold))
                .lineLimit(1)
                .frame(maxWidth: 460, alignment: .leading)
                .fixedSize(horizontal: true, vertical: false)
        }
        .padding(.leading, 24)
        .padding(.trailing, 32)
        .padding(.vertical, 20)
        .background(shape.fill(Stage.node))
        .overlay(shape.strokeBorder(state == .trying ? Stage.blue : (state == .failed ? Stage.failed.opacity(0.45) : Color.white.opacity(0.12)), lineWidth: 3))
        .background {
            // O brilho azul à volta do que se está a tentar, a respirar.
            if trying {
                TimelineView(.animation) { tl in
                    let t = tl.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.8) / 1.8
                    let breath = 0.55 + 0.45 * (0.5 - 0.5 * cos(t * 2 * .pi))
                    shape.fill(Stage.blue.opacity(0.5 * breath)).blur(radius: 18)
                }
            }
        }
        .opacity(state == .trying ? 1 : (state == .failed ? 0.62 : 0.45))
        .animation(.easeInOut(duration: 0.42), value: state)
    }
}

/// O anel a rodar no azul Goat (o failover que se está a tentar).
private struct SpinningRing: View {
    var body: some View {
        TimelineView(.animation) { tl in
            let turn = tl.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1) * 360
            ZStack {
                Circle().stroke(Color.white.opacity(0.16), lineWidth: 4)
                Circle()
                    .trim(from: 0, to: 100.0 / 360)
                    .stroke(Stage.gradient, style: StrokeStyle(lineWidth: 4, lineCap: .round))
                    .rotationEffect(.degrees(turn - 90))
            }
            .padding(2)
        }
    }
}

private struct CrossMark: View {
    var body: some View {
        Canvas { ctx, size in
            let p = 4.4
            var path = Path()
            path.move(to: CGPoint(x: p, y: p)); path.addLine(to: CGPoint(x: size.width - p, y: size.height - p))
            path.move(to: CGPoint(x: size.width - p, y: p)); path.addLine(to: CGPoint(x: p, y: size.height - p))
            ctx.stroke(path, with: .color(Stage.failed), style: StrokeStyle(lineWidth: 4.4, lineCap: .round))
        }
    }
}

/**
 * A ligação até um nó no estado [to]: a caminho de uma que falhou fica vermelha e apagada; a caminho da que se está a
 * tentar enche-se de azul e uma faísca corre por ela; até às seguintes, cinzenta.
 */
private struct ChainLink: View {
    let to: NodeState

    var body: some View {
        let filled = to != .next
        ZStack(alignment: .leading) {
            Rectangle().fill(Color.white.opacity(0.18)).frame(height: 4)
            Rectangle()
                .fill(to == .failed ? Stage.failed.opacity(0.5) : Stage.blue)
                .frame(width: filled ? 128 : 0, height: 4)
                .animation(.easeInOut(duration: 0.52), value: filled)
            if to == .trying {
                TimelineView(.animation) { tl in
                    let t = ConnectingLine.easeInOut(tl.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.1) / 1.1)
                    let fade = min(max(min(t, 1 - t) * 6, 0), 1)
                    Circle()
                        .fill(RadialGradient(colors: [.white.opacity(0.95 * fade), Stage.blue.opacity(0.5 * fade), .clear],
                                             center: .center, startRadius: 0, endRadius: 12))
                        .frame(width: 24, height: 24)
                        .offset(x: 128 * t - 12)
                }
            }
        }
        .frame(width: 128, height: 24)
    }
}

private let errorRed = Color(red: 0xF2 / 255, green: 0x77 / 255, blue: 0x7E / 255)

/**
 * O erro do canal ao centro ("Compact card", como no Android): o vídeo escurece um pouco e, no cartão, o "!" vermelho,
 * o que foi e porquê, os passos numerados e, numa barra em baixo, a próxima tentativa (a contar para trás) ou o detalhe
 * técnico, e as teclas. A voltar a tentar sozinho, uma linha azul no fundo do cartão enche-se até à tentativa.
 */
struct PlayerErrorCard: View {
    @Environment(AppModel.self) private var model
    let info: ErrorInfo
    let status: String?
    /// A tentativa à espera (0 = não volta a tentar sozinho).
    let retry: Int
    let maxRetries: Int
    let retrySeconds: Int

    var body: some View {
        let s = model.strings
        ZStack {
            Color.black.opacity(0.35).ignoresSafeArea()
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .top, spacing: 26) {
                    Text("!")
                        .font(.goat(size: 36, weight: .heavy))
                        .foregroundStyle(errorRed)
                        .frame(width: 64, height: 64)
                        .background(Circle().fill(errorRed.opacity(0.16)))
                        .overlay(Circle().strokeBorder(errorRed.opacity(0.65), lineWidth: 3))
                    VStack(alignment: .leading, spacing: 0) {
                        Text(info.title).font(.goat(size: 38, weight: .bold)).fixedSize(horizontal: false, vertical: true)
                        if let cause = info.cause {
                            Text(cause).font(.goat(size: 28)).foregroundStyle(Theme.textDim)
                                .fixedSize(horizontal: false, vertical: true)
                                .padding(.top, 6)
                        }
                        if !info.fixes.isEmpty {
                            VStack(alignment: .leading, spacing: 10) {
                                ForEach(Array(info.fixes.enumerated()), id: \.offset) { i, fix in
                                    HStack(alignment: .firstTextBaseline, spacing: 0) {
                                        Text("\(i + 1)").font(.goat(size: 26, weight: .bold)).foregroundStyle(Stage.soft)
                                            .frame(width: 34, alignment: .leading)
                                        Text(fix).font(.goat(size: 26)).fixedSize(horizontal: false, vertical: true)
                                    }
                                }
                            }
                            .padding(.top, 26)
                        }
                    }
                }
                .padding(.horizontal, 52)
                .padding(.top, 44)
                .padding(.bottom, 32)
                Rectangle().fill(Color.white.opacity(0.08)).frame(height: 2)
                ZStack(alignment: .bottomLeading) {
                    HStack(spacing: 32) {
                        ErrorStatusText(detail: info.detail, status: status, retry: retry, maxRetries: maxRetries, retrySeconds: retrySeconds)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        HStack(spacing: 24) {
                            ErrorKey(key: "OK", label: s.r("retry"))
                            ErrorKey(key: "↑ ↓", label: s.r("change_channel"))
                            ErrorKey(key: "←", label: s.r("channel_list_hint"))
                        }
                        .fixedSize()
                    }
                    .padding(.horizontal, 52)
                    .padding(.vertical, 22)
                    if retry > 0, retrySeconds > 0 {
                        RetryLine(retry: retry, seconds: retrySeconds)
                    }
                }
            }
            .frame(minWidth: 960, maxWidth: 1160, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
            .glass(notice: true)
            .clipShape(RoundedRectangle(cornerRadius: Corners.panel, style: .continuous))
        }
    }
}

/// A linha da esquerda na barra do cartão: a próxima tentativa a contar para trás, o estado ou o detalhe técnico. A
/// contagem vive só aqui, para que só este texto se refaça a cada segundo (como no Android).
private struct ErrorStatusText: View {
    @Environment(AppModel.self) private var model
    let detail: String?
    let status: String?
    let retry: Int
    let maxRetries: Int
    let retrySeconds: Int
    @State private var deadline = Date()

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let left = max(0, Int(ceil(deadline.timeIntervalSince(ctx.date))))
            let line = retry > 0 ? model.strings.r("retry_in", "\(retry)", "\(maxRetries)", "\(left)") : status
            Text((line ?? detail) ?? "")
                .font(.goat(size: line != nil ? 26 : 20, weight: retry > 0 ? .semibold : .regular))
                .foregroundStyle(retry > 0 ? Stage.soft : (line != nil ? Theme.textDim : Theme.textFaint))
                .lineLimit(1)
                .truncationMode(.tail)
        }
        .onAppear { deadline = Date().addingTimeInterval(Double(retrySeconds)) }
        .onChange(of: retry) { _, _ in deadline = Date().addingTimeInterval(Double(retrySeconds)) }
    }
}

/// Atalho do comando, à medida do cartão: a tecla num chip e o que faz.
private struct ErrorKey: View {
    let key: String
    let label: String

    var body: some View {
        HStack(spacing: 12) {
            Text(key)
                .font(.goat(size: 22, weight: .semibold))
                .padding(.horizontal, 14)
                .padding(.vertical, 2)
                .background(RoundedRectangle(cornerRadius: Corners.small).fill(Color.white.opacity(0.06)))
                .overlay(RoundedRectangle(cornerRadius: Corners.small).strokeBorder(Color.white.opacity(0.22), lineWidth: 2))
            Text(label).font(.goat(size: 24)).foregroundStyle(Theme.textDim).lineLimit(1)
        }
    }
}

/// A linha no fundo do cartão: enche-se até à próxima tentativa (recomeça a cada tentativa).
private struct RetryLine: View {
    let retry: Int
    let seconds: Int
    @State private var fill: CGFloat = 0

    var body: some View {
        LightLine(from: 0, to: fill, fadeStart: false, height: 5)
            .frame(maxWidth: .infinity)
            .onAppear { start() }
            .onChange(of: retry) { _, _ in start() }
    }

    private func start() {
        fill = 0
        withAnimation(.linear(duration: Double(seconds))) { fill = 1 }
    }
}

/// Uma faixa no menu das faixas (o nome, um detalhe opcional e se é a que está a dar).
struct TrackRow: Identifiable {
    let id: String
    let label: String
    var details: String? = nil
    let selected: Bool
    let select: () -> Void
}

/**
 * A escolha da faixa de áudio ou das legendas (no HUD), como no Android: um cartão de vidro ao centro, por cima do
 * vídeo, com o foco na faixa que está a dar. Nas legendas, por baixo, o atalho do aspeto: o tamanho, o estilo e o
 * sítio, e cada linha passa à opção seguinte sem fechar (as mesmas definições de Definições → Legendas).
 */
struct TrackPicker<Focus: Hashable>: View {
    @Environment(AppModel.self) private var model
    let title: String
    let options: [TrackRow]
    let subtitleLook: Bool
    let focus: FocusState<Focus?>.Binding
    let focusValue: (String) -> Focus
    let onClose: () -> Void

    var body: some View {
        let s = model.strings
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.goat(size: 40, weight: .semibold)).padding(.leading, 24).padding(.bottom, 16)
            if options.isEmpty {
                Text(s.r("no_tracks")).font(.goat(size: 28)).foregroundStyle(Theme.textDim).padding(24)
                // Sem faixas, o foco fica num botão para fechar.
                Button(action: onClose) { Text(s.r("close")).font(Fonts.rowTitle) }
                    .buttonStyle(FillRowStyle())
                    .focused(focus, equals: focusValue("close"))
            }
            ForEach(options) { o in
                Button {
                    o.select()
                    onClose()
                } label: {
                    HStack(spacing: 20) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(o.label).font(Fonts.rowTitle).lineLimit(1)
                            if let details = o.details, !details.isEmpty {
                                Text(details).font(Fonts.rowSubtitle).opacity(0.7).lineLimit(1)
                            }
                        }
                        Spacer(minLength: 0)
                        if o.selected { Text("✓").font(.goat(size: 30, weight: .semibold)) }
                    }
                }
                .buttonStyle(FillRowStyle(selected: o.selected))
                .focused(focus, equals: focusValue(o.id))
            }
            if subtitleLook {
                Spacer().frame(height: 16)
                ForEach(["subtitle_size", "subtitle_style", "subtitle_position"], id: \.self) { key in
                    let opts = s.subtitleLookOptions(key)
                    let p = model.prefs
                    let now = key == "subtitle_size" ? p.subtitleSize : key == "subtitle_style" ? p.subtitleStyle : p.subtitlePosition
                    let at = opts.firstIndex { $0.value == now } ?? 0
                    Button {
                        guard !opts.isEmpty else { return }
                        model.setPref(key, .string(opts[(at + 1) % opts.count].value))
                        // A linha refaz-se com o valor novo: o foco fica nela.
                        DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { focus.wrappedValue = focusValue(key) }
                    } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(s.r(key)).font(Fonts.rowTitle).lineLimit(1)
                            if at < opts.count { Text(opts[at].label).font(Fonts.rowSubtitle).opacity(0.7).lineLimit(1) }
                        }
                    }
                    .buttonStyle(FillRowStyle())
                    .focused(focus, equals: focusValue(key))
                }
            }
        }
        .padding(.horizontal, 24)
        .padding(.vertical, 32)
        .frame(width: 840)
        .glass()
        .focusSection()
        .onAppear {
            let start = options.first { $0.selected }?.id ?? options.first?.id ?? "close"
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { focus.wrappedValue = focusValue(start) }
        }
        .onExitCommand(perform: onClose)
    }
}
