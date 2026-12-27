import GoatCore
import SwiftUI

/// O guia de um canal no lugar da lista (→ num canal): um programa por linha, com a imagem dele, e por baixo da imagem do canal o que ele é. Faz o mesmo que o
/// painel dos outros temas (ChannelGuidePanel): OK vê o que está a dar, marca um lembrete ou vê outra vez o que já deu; manter OK grava.
struct BesideGuide: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var menus
    let channel: Channel
    /// A lista a que ele dá o lugar: os movimentos são dela.
    let list: ListController
    let look: BesideLook
    let now: Int64
    /// Está aberto (e não a fechar-se).
    let open: Bool
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    let touch: () -> Void
    let onPlay: () -> Void
    let onCatchup: (EpgEntry) -> Void
    let onBack: () -> Void

    @State private var wheel = WheelController()
    @State private var spot = RowSpot()

    /// Quanto do que já passou se mostra (para o catch-up).
    private static let pastShownMs: Int64 = 6 * 3_600_000
    private static let place = PlayerScreen.Focus.programme(0)

    var body: some View {
        let _ = model.guideVersion
        let shown = model.programmes(for: channel).filter { $0.endMs > now - Self.pastShownMs }, rows = self.rows(shown)
        ZStack(alignment: .topLeading) {
            StageSurface(stage: wheel.stage).allowsHitTesting(false).accessibilityHidden(true)
            UnderPicture(look: look, top: look.picture.wordsTop) {
                AtRest(value: shown.indices.contains(wheel.at) ? shown[wheel.at] : nil, rest: .milliseconds(60)) { UnderWords(look: look, title: $0.title, text: about($0), lines: 4) }
            }
            if open { keys(shown, rows) }
        }
        .modifier(Beside(list: list, look: look))
        .onChange(of: look, initial: true) { _, look in wheel.fit(look) }
        // Abre no que está a dar; ↑ mostra os que já acabaram.
        .onChange(of: rows, initial: true) { was, rows in wheel.set(rows, start: shown.firstIndex { $0.endMs > nowMs() } ?? 0, again: was.first?.id == Self.none) }
        // Sem guia completo deste canal: pede o EPG curto (Xtream).
        .task(id: channel.key) { if shown.isEmpty { model.requestShortEpg(channel) } }
        .onDisappear { wheel.stop() }
    }

    /// Chega do lado, com a lista a sair. (Só isto muda em cada frame.)
    private struct Beside: ViewModifier {
        let list: ListController
        let look: BesideLook

        func body(content: Content) -> some View {
            // (A 0 não recebia o foco.)
            content.opacity(max(0.02, list.guideAlpha)).offset(x: CGFloat(list.guideX) * look.unit * (look.rtl ? -1 : 1))
        }
    }

    private static let none = "none"

    private func rows(_ shown: [EpgEntry]) -> [WheelRow] {
        let s = model.strings
        // Só com imagens (de algum deles) é que cada linha tem uma.
        let pictures = shown.contains { $0.info?.image != nil }, logo = model.logo(for: channel)
        let rows = shown.map { e -> WheelRow in
            let on = e.isOn(at: now)
            var row = WheelRow(id: "\(e.startMs)", name: e.title, number: hhmm(e.start))
            if on { (row.left, row.done) = (s.minutesLeft(e, now), e.progress(now: now)) } else { row.more = e.info?.line ?? s.r("minutes", "\((e.endMs - e.startMs) / 60_000)") }
            if pictures { row.tile = e.info?.image.flatMap(URL.init(string:)).map { WheelTile.picture($0, logo: logo, name: channel.name) } ?? WheelTile.logo(logo, name: channel.name) }
            row.signs = sign(e).map { [$0] } ?? []
            row.faint = e.endMs <= now
            return row
        }
        return rows.isEmpty ? [WheelRow(id: Self.none, name: s.r("watch"), more: s.noGuideInfo)] : rows
    }

    /// A gravar, com lembrete, ou que se pode ver outra vez.
    private func sign(_ e: EpgEntry) -> String? {
        switch model.recordMark(channel, e) {
        case .series: return "record.circle.fill"
        case .one: return "record.circle"
        case .unmarked where e.endMs <= now: return model.canCatchup(channel, e) ? "clock.arrow.circlepath" : nil
        case .unmarked: return e.startMs > now && model.hasReminder(channel, e) ? "bell.fill" : nil
        }
    }

    /// As horas (com o dia, se não é hoje) e a descrição.
    private func about(_ e: EpgEntry) -> String {
        let s = model.strings, hours = "\(hhmm(e.start)) – \(hhmm(e.end))", today = GuideView.dayLabel(s, now), day = e.isOn(at: now) ? today : GuideView.dayLabel(s, e.startMs)
        return [day == today ? hours : "\(day), \(hours)", e.info?.summary ?? ""].filter { !$0.isEmpty }.joined(separator: "  ·  ")
    }

    private func keys(_ shown: [EpgEntry], _ rows: [WheelRow]) -> some View {
        let here = shown.indices.contains(wheel.at) ? shown[wheel.at] : nil, row = rows.indices.contains(wheel.at) ? rows[wheel.at] : nil
        return Button {
            menus.tap {
                touch()
                if let here { act(here) } else { onPlay() }
            }
        } label: {
            Color.black.opacity(0.001).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(InvisibleButtonStyle())
        .focused(focus, equals: Self.place)
        .accessibilityIdentifier(here.map { $0.isOn(at: now) ? "programme:now" : "programme:\($0.startMs)" } ?? "programme:none")
        .accessibilityLabel([row?.number, row?.name, row?.more, row?.left].compactMap { $0 }.joined(separator: ", "))
        .onMoveCommand { direction in
            touch()
            guard let step = ListController.step(direction, rtl: look.rtl) else { return }
            if step.dx < 0 { onBack() } else if step.dy != 0 { wheel.step(step.dy, direction) }
        }
        .onExitCommand(perform: onBack)
        .holds(spot, model.strings.r("more")) { if let here { hold(here) } }
        .task {
            // (O foco só se lhe pode dar quando ele já cá está.)
            for _ in 0..<12 {
                try? await Task.sleep(for: .milliseconds(40))
                if Task.isCancelled || focus.wrappedValue == Self.place { return }
                focus.wrappedValue = Self.place
            }
        }
    }

    private func act(_ e: EpgEntry) {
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

    /// Manter OK num programa que não acabou, ou que o servidor ainda tem: gravar, gravar a série ou desmarcar.
    private func hold(_ e: EpgEntry) {
        touch()
        guard model.canRecord(channel, e), let piece = wheel.piece(picture: true) else { return }
        let model = self.model, channel = self.channel, focus = self.focus
        menus.open(from: piece.box, round: piece.round, page: { _ in ChannelRows.programme(channel, e, model) }, back: { focus.wrappedValue = Self.place }) { _ in
            if let image = piece.image { Image(uiImage: image).resizable() }
        }
    }
}
