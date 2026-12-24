import GoatCore
import SwiftUI

/// O guia de um canal ao lado da lista (→ num canal), como o ChannelEpgPanel do Android: o que está a dar em grande, com a imagem,
/// quanto falta e a descrição, e os outros programas por ordem, cada um com a sua imagem (com as últimas 6 horas, para o
/// catch-up). A caixa, as linhas e o seletor são os da lista de canais, em todos os temas.
/// OK: o que está a dar vê o canal; o que já passou vê em catch-up (se houver); o que ainda vai dar marca um lembrete.
/// Manter OK num programa que não acabou: gravar, gravar a série ou desmarcar (a tecla Menu do Android). ← ou Voltar
/// regressa à lista.
struct ChannelGuidePanel<Focus: Hashable>: View {
    @Environment(AppModel.self) private var model
    @Environment(\.panelLook) private var look
    @Environment(\.layoutDirection) private var direction
    let channel: Channel
    let now: Int64
    let focus: FocusState<Focus?>.Binding
    /// O valor de foco de cada programa (pelo início).
    let focusValue: (Int64) -> Focus
    let onPlay: () -> Void
    let onCatchup: (EpgEntry) -> Void
    /// Um OK conta como uso: o painel não fecha sozinho logo a seguir (ex.: depois do aviso do catch-up).
    @Environment(\.panelActivity) private var panelActivity
    let onBack: () -> Void
    /// Sem painel seu, a encher o sítio que lhe dão: o fundo é de quem o mostra (as listas de canais novas).
    var bare: CGSize?
    /// O primeiro programa à vista (pelo início): é dele o dia do cabeçalho.
    @State private var first: Int64?

    /// Quanto do que já passou se mostra (para o catch-up).
    private static var pastShownMs: Int64 { 6 * 3_600_000 }
    /// Quanto o painel é mais largo do que a lista de canais (dp do Android).
    private static var wider: Int { 150 }

    /// Seletor branco e Modo TV Pro: cada linha pinta a sua placa, como na lista de canais (não há destaque a deslizar).
    private var plates: Bool { look == Prefs.PanelLook.shadowWhite || look == Prefs.PanelLook.solid }
    private var outline: AnyShapeStyle { Theme.outline(model.prefs.outlineColor, accent: model.prefs.accent) }

    /// Mais largo do que a lista de canais, sem passar da margem direita do ecrã (com a lista larga, ou a interface em grande).
    private var width: CGFloat {
        if let bare { return bare.width }
        return min(model.panelPoints(model.prefs.panelWidth + Self.wider), 1920 - 40 - model.panelPoints(model.prefs.panelWidth) - 20 - 54)
    }

    /// As imagens crescem com a interface, e num painel estreito encolhem com ele, para o texto ter onde caber.
    private var pictures: CGFloat {
        CGFloat(model.prefs.uiScale) / 100 * min(1, width / model.panelPoints(Prefs().panelWidth + Self.wider))
    }

    var body: some View {
        let _ = model.guideVersion
        let shown = model.programmes(for: channel).filter { $0.endMs > now - Self.pastShownMs }
        let current = shown.first { $0.endMs > now }
        boxed(
            VStack(alignment: .leading, spacing: 18) {
                header(shown.first { $0.startMs == first } ?? current)
                if shown.isEmpty { empty } else { list(shown, current: current ?? shown.last) }
                Spacer(minLength: 0)
            }
            .padding(.top, 28)
            .padding(.horizontal, 16)
            .frame(width: width, height: bare?.height, alignment: .top)
            .frame(maxHeight: bare == nil ? .infinity : nil, alignment: .top)
            // A última linha à vista acaba na borda do painel.
            .clipShape(RoundedRectangle(cornerRadius: Corners.side.panel, style: .continuous))
        )
        .focusSection()
        // (A lista nova está do outro lado em árabe, e a seta que volta para ela também.)
        .onMoveCommand { if $0 == (bare != nil && direction == .rightToLeft ? .right : .left) { onBack() } }
        .onExitCommand(perform: onBack)
        // Sem guia completo deste canal: pede o EPG curto (Xtream).
        .task(id: channel.key) { if shown.isEmpty { model.requestShortEpg(channel) } }
    }

    /// O canal e, à direita, o dia de [top] (o primeiro programa à vista).
    private func header(_ top: EpgEntry?) -> some View {
        HStack(spacing: 20) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 84, height: 52))
            }
            Text(channel.name).font(Fonts.panelTitle).lineLimit(1)
            Spacer(minLength: 12)
            if let top {
                // O que está a dar é de hoje, mesmo que tenha começado ontem.
                Text(GuideView.dayLabel(model.strings, top.isOn(at: now) ? now : top.startMs, long: true))
                    .font(Fonts.panelSubtitle)
                    .foregroundStyle(Theme.textFaint)
                    .lineLimit(1)
                    .fixedSize()
            }
        }
        .padding(.horizontal, 16)
    }

    @ViewBuilder
    private var empty: some View {
        Text(model.strings.noGuideInfo).font(Fonts.rowSubtitle).foregroundStyle(Theme.textDim).padding(.horizontal, 16)
        // Algo com foco, para as teclas continuarem a funcionar aqui.
        Button(action: onPlay) { RowContent(title: model.strings.r("watch")) }
            .buttonStyle(RowButtonStyle(outline: outline, sliding: true))
            .focused(focus, equals: focusValue(0))
            .slidingHighlight(outline: outline)
    }

    private func list(_ shown: [EpgEntry], current: EpgEntry?) -> some View {
        let scale = pictures
        return ScrollViewReader { proxy in
            ScrollView(.vertical, showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: 6) {
                    ForEach(shown, id: \.startMs) { e in
                        row(e, scale: scale).id(e.startMs)
                    }
                }
                .scrollTargetLayout()
                .slidingHighlight(outline: outline)
                .padding(.bottom, 28)
            }
            .onScrollTargetVisibilityChange(idType: Int64.self, threshold: 0.3) { first = $0.min() }
            // Abre com o que está a dar em cima; ↑ mostra os que já acabaram.
            .task(id: channel.key) {
                guard let start = current?.startMs else { return }
                proxy.scrollTo(start, anchor: .top)
                // Com a app ocupada a abrir tudo, a linha pode ainda não estar pronta para o receber: pede-se até o foco cá estar (nesta ou noutra).
                for _ in 0..<12 {
                    try? await Task.sleep(for: .milliseconds(80))
                    if Task.isCancelled || shown.contains(where: { focusValue($0.startMs) == focus.wrappedValue }) { return }
                    focus.wrappedValue = focusValue(start)
                }
            }
        }
    }

    /// Nos temas com caixa, o vidro ou o preto da lista de canais; no Sombra nada (fica por cima da sombra, ver PlayerScreen).
    @ViewBuilder
    private func boxed(_ content: some View) -> some View {
        if bare == nil, look == Prefs.PanelLook.glass || look == Prefs.PanelLook.solid { content.glass(radius: Corners.side.panel) } else { content }
    }

    private func row(_ e: EpgEntry, scale: CGFloat) -> some View {
        let s = model.strings
        let button = Button { act(e) } label: {
            // O estilo da linha já dá uma parte das folgas.
            GuideProgramme(channel: channel, entry: e, now: now, mark: mark(e), scale: scale,
                           edges: plates ? CGSize(width: 24, height: FillRowStyle.edge) : CGSize(width: 18, height: RowButtonStyle.edge))
        }
        return Group {
            if plates { button.buttonStyle(FillRowStyle()) } else { button.buttonStyle(RowButtonStyle(outline: outline, sliding: true)) }
        }
        .focused(focus, equals: focusValue(e.startMs))
        .accessibilityIdentifier(e.isOn(at: now) ? "programme:now" : "programme:\(e.startMs)")
        .contextMenu {
            if e.endMs > nowMs() {
                switch model.recordMark(channel, e) {
                case .unmarked:
                    Button(s.r("record")) { model.recordProgramme(channel, e) }
                    Button(s.r("record_series")) { model.recordSeries(channel, e) }
                case .one:
                    Button(s.r("record_series")) { model.recordSeries(channel, e) }
                    Button(s.r("cancel_recording"), role: .destructive) { model.cancelRecordMark(channel, e) }
                case .series:
                    Button(s.r("cancel_series"), role: .destructive) { model.cancelRecordMark(channel, e) }
                }
            }
        }
    }

    /// A gravar, com lembrete, ou que se pode ver outra vez.
    private func mark(_ e: EpgEntry) -> GuideProgramme.Mark? {
        guard e.endMs > now else { return model.canCatchup(channel, e) ? .again : nil }
        switch model.recordMark(channel, e) {
        case .series: return .series
        case .one: return .recorded
        case .unmarked: return e.startMs > now && model.hasReminder(channel, e) ? .reminder : nil
        }
    }

    private func act(_ e: EpgEntry) {
        panelActivity(false)
        let t = nowMs()
        if e.isOn(at: t) {
            onPlay()
        } else if e.startMs > t {
            model.toggleReminder(channel, e)
        } else if model.canCatchup(channel, e) {
            onCatchup(e)
        } else {
            model.showToast(model.strings.t("This programme isn't available on catch-up", "Este programa não está disponível em catch-up"))
        }
    }
}

/// Um programa do guia de um canal. O que está a dar é a linha grande: a etiqueta, quanto falta, a linha do progresso e a descrição;
/// os outros têm a hora, o episódio e o género, e o título. Os que já acabaram ficam esbatidos.
private struct GuideProgramme: View {
    enum Mark {
        case recorded, series, reminder, again

        var symbol: String {
            switch self {
            case .recorded: return "record.circle"
            case .series: return "record.circle.fill"
            case .reminder: return "bell.fill"
            case .again: return "clock.arrow.circlepath"
            }
        }

        var isRecording: Bool { self == .recorded || self == .series }
    }

    @Environment(AppModel.self) private var model
    @Environment(\.isFocused) private var focused
    @Environment(\.panelLook) private var look
    @Environment(\.rail) private var rail
    let channel: Channel
    let entry: EpgEntry
    let now: Int64
    let mark: Mark?
    /// O tamanho das imagens (1 = o do desenho).
    let scale: CGFloat
    /// As folgas que o estilo da linha já dá.
    let edges: CGSize

    /// As larguras das imagens (16:9): a do que está a dar, sem descrição, e a dos outros.
    private static let large: CGFloat = 384
    private static let lower: CGFloat = 288
    private static let small: CGFloat = 208

    private var live: Bool { entry.isOn(at: now) }
    /// Na placa branca (o seletor branco e o Modo TV Pro sem a barra de luz) o texto fica escuro.
    private var onPlate: Bool { focused && rail == nil && (look == Prefs.PanelLook.shadowWhite || look == Prefs.PanelLook.solid) }
    private var ink: Color { onPlate ? .black : Theme.text }
    /// A hora e os símbolos: um tom claro do destaque; no Sombra é branca, como o resto.
    private var bright: Color {
        if onPlate { return .black }
        if look == Prefs.PanelLook.shadow || look == Prefs.PanelLook.shadowWhite { return Theme.text }
        return Theme.accentStart(model.prefs.accent).mix(with: .white, by: 0.5)
    }

    var body: some View {
        let live = self.live
        let summary = entry.info?.summary.flatMap { $0.isEmpty ? nil : $0 }
        let width = (!live ? Self.small : summary == nil ? Self.lower : Self.large) * scale
        HStack(alignment: live ? .top : .center, spacing: 30) {
            ProgrammeTile(channel: channel, programme: entry, size: CGSize(width: width, height: width * 9 / 16), head: live ? 36 : 0) { _ in
                if live { tag }
            }
            VStack(alignment: .leading, spacing: 6) {
                if live { big(summary) } else { line }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if !live { symbol }
        }
        .opacity(entry.endMs <= now ? 0.55 : 1)
        .padding(.leading, 28 - edges.width)
        .padding(.trailing, max(0, 24 - edges.width))
        .padding(.vertical, max(0, (live ? 20 : 14) - edges.height))
    }

    private var tag: some View {
        Text(model.strings.r("now"))
            .font(.goat(size: 21 * Fonts.scale, weight: .bold))
            .foregroundStyle(.white)
            .lineLimit(1)
            .padding(.horizontal, 14)
            .padding(.vertical, 4)
            .background(RoundedRectangle(cornerRadius: Corners.side.small, style: .continuous).fill(Theme.live))
            .padding(14)
    }

    @ViewBuilder
    private var symbol: some View {
        if let mark {
            Image(systemName: mark.symbol)
                .font(.system(size: 26))
                .foregroundStyle(mark.isRecording ? Theme.live : bright)
        }
    }

    @ViewBuilder
    private func big(_ summary: String?) -> some View {
        Text(entry.title).font(.goat(size: 32 * Fonts.scale, weight: .semibold)).foregroundStyle(ink).lineLimit(2)
        HStack(alignment: .top, spacing: 14) {
            times.frame(maxWidth: .infinity, alignment: .leading)
            symbol
        }
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(ink.opacity(0.2))
                Capsule().fill(Theme.accent(model.prefs.accent)).frame(width: geo.size.width * entry.progress(now: now))
            }
        }
        .frame(height: 6)
        .padding(.vertical, 8)
        if let summary { Text(summary).font(Fonts.rowSubtitle).foregroundStyle(ink.opacity(0.78)).lineLimit(2) }
    }

    /// "06:00 – 06:30 · faltam 5 min"; o que falta passa para a linha de baixo quando não cabe ao lado (o texto em grande).
    private var times: some View {
        let time = "\(hhmm(entry.start)) – \(hhmm(entry.end))"
        let left = model.strings.r("minutes_left", "\(max(0, (entry.endMs - now + 59_999) / 60_000))")
        return ViewThatFits(in: .horizontal) {
            Text(time + " · " + left).lineLimit(1)
            VStack(alignment: .leading, spacing: 2) {
                Text(time).lineLimit(1)
                Text(left).lineLimit(1)
            }
        }
        .font(Fonts.rowSubtitle.monospacedDigit())
        .foregroundStyle(ink.opacity(0.78))
    }

    @ViewBuilder
    private var line: some View {
        HStack(alignment: .firstTextBaseline, spacing: 18) {
            Text(hhmm(entry.start)).font(.goat(size: 27 * Fonts.scale, weight: .semibold).monospacedDigit()).foregroundStyle(bright).fixedSize()
            if let info = entry.info?.line { Text(info).font(Fonts.rowSubtitle).foregroundStyle(ink.opacity(0.62)) }
        }
        .lineLimit(1)
        Text(entry.title).font(Fonts.rowTitle).foregroundStyle(ink).lineLimit(1)
    }
}
