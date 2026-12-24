import SwiftUI
import GoatCore

// O que aparece ao centro do ecrã, por cima do vídeo: o erro do canal explicado e o menu das faixas. (A sintonizar, a voltar a ligar e os
// failovers são da ilha dos avisos.)

private enum Stage {
    static let blue = Color(red: 0x7A / 255, green: 0x93 / 255, blue: 0xF8 / 255)
    static let cyan = Color(red: 0x46 / 255, green: 0xB3 / 255, blue: 0xF8 / 255)
    static let soft = Color(red: 0x9F / 255, green: 0xB4 / 255, blue: 0xFF / 255)
}

/// A linha de luz de [from] a [to] (0–1 da largura): as pontas esbatem-se (a do início só se [fadeStart]) e o brilho à
/// volta é uma oval que se apaga.
private struct LightLine: View {
    let from: CGFloat
    let to: CGFloat
    let fadeStart: Bool
    let height: CGFloat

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
            .glass(radius: Corners.player.panel, notice: true)
            .clipShape(RoundedRectangle(cornerRadius: Corners.player.panel, style: .continuous))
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
                .background(RoundedRectangle(cornerRadius: Corners.player.small).fill(Color.white.opacity(0.06)))
                .overlay(RoundedRectangle(cornerRadius: Corners.player.small).strokeBorder(Color.white.opacity(0.22), lineWidth: 2))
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
            // Só na parte direita do fundo, sem entrar na curva dos cantos.
            .padding(.horizontal, Corners.player.panel * 0.8)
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
        .playerCorners()
        .focusSection()
        .onAppear {
            let start = options.first { $0.selected }?.id ?? options.first?.id ?? "close"
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { focus.wrappedValue = focusValue(start) }
        }
        .onExitCommand(perform: onClose)
    }
}
