import GoatCore
import SwiftUI

/// Uma linha de uma página ao lado da imagem: a da roda, o que se diz dela e o que faz.
struct BesideItem: Identifiable {
    var row: WheelRow
    /// O que se diz dela, por baixo da imagem; e as escolhas que tem, com a que está a valer.
    var about: String?
    var chips: [Chip] = []
    var chosen = -1
    /// Escolheu-se uma; nil: as escolhas só se veem.
    var pick: ((Int) -> Void)?
    /// OK faz logo o que a linha faz; às escolhas vai-se com →.
    var direct = false
    /// → também a abre (é uma página).
    var opens = false
    /// É a que está marcada.
    var checked = false
    /// OK.
    var act: () -> Void = {}

    var id: String { row.id }

    /// As escolhas cabem por baixo da imagem, com o que se diz da linha; senão são uma página.
    @MainActor func fits(_ look: BesideLook) -> Bool { !chips.isEmpty && Chip.fit(chips, about, look) }
}

/// As linhas de uma página das Definições como a lista de canais do mesmo tema: a escolhida a meio, com o símbolo dela, e por baixo da imagem o que é e as
/// escolhas que tem. → ou OK entram nas escolhas; ← ou Voltar saem delas, e da página.
struct BesideItems: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.displayScale) private var pixels

    let items: [BesideItem]
    /// A linha em que se começa.
    var start: String?
    /// Não há página antes desta: ← não faz nada.
    var root = false
    /// No lugar das palavras, por baixo da imagem.
    var below: AnyView?
    /// Uma linha está "na mão": ↑ e ↓ levam-na.
    var hand: ((Int) -> Void)?
    /// O que se pode fazer a uma linha mantendo OK.
    var hold: ((String) -> PopPage?)?
    /// Chegou-se a uma linha.
    var onAt: (String) -> Void = { _ in }
    let onBack: () -> Void

    @State private var wheel = WheelController()
    @State private var look = BesideLook()

    // (Aqui não se lê a linha em que se está: numa página com milhares, refazê-la a cada passo custava frames.)
    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                StageSurface(stage: wheel.stage).allowsHitTesting(false).accessibilityHidden(true)
                if look.size.width > 0 {
                    UnderPicture(look: look, top: look.picture.wordsTop) {
                        if let below { below } else { BesideWords(items: items, wheel: wheel, look: look) }
                    }
                }
                BesideKeys(items: items, wheel: wheel, look: look, root: root, hand: hand, hold: hold, onAt: onAt, onBack: onBack)
            }
            .onChange(of: BesideLook(model.prefs, size: geo.size, pixels: pixels, rtl: direction == .rightToLeft, still: still), initial: true) { _, new in
                look = new
                wheel.fit(new)
            }
        }
        .ignoresSafeArea()
        .onChange(of: items.map(\.row), initial: true) { was, rows in
            let from = items.firstIndex { $0.id == start } ?? items.firstIndex(where: \.checked) ?? 0
            // (Uma página que carrega da rede recomeça quando chega.)
            wheel.set(rows, start: from, again: was != rows && was.contains { $0.id == "loading" })
            if let id = wheel.id { onAt(id) }
        }
        .onDisappear { wheel.stop() }
    }
}

/// O que se diz da linha em que se está, quando se pára nela. (Lê-se a linha de agora: uma escolha feita vê-se logo.)
private struct BesideWords: View {
    let items: [BesideItem]
    let wheel: WheelController
    let look: BesideLook

    var body: some View {
        AtRest(value: wheel.at, rest: .milliseconds(60)) { at in
            if items.indices.contains(at) {
                let item = items[at], fits = item.fits(look)
                // (Escolhas a mais para aqui: diz-se a que está a valer, e OK abre-as todas.)
                UnderWords(look: look, title: item.row.name, text: item.about ?? (item.pick != nil && !fits ? item.row.more : nil)) {
                    if fits { Chips(chips: item.chips, chosen: item.chosen, at: at == wheel.at ? wheel.chip : -1, look: look) }
                }
            }
        }
    }
}

/// As teclas da página: um botão só, que não se vê.
private struct BesideKeys: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var menus
    @Environment(\.panelActivity) private var activity
    let items: [BesideItem]
    let wheel: WheelController
    let look: BesideLook
    let root: Bool
    let hand: ((Int) -> Void)?
    let hold: ((String) -> PopPage?)?
    let onAt: (String) -> Void
    let onBack: () -> Void
    @State private var spot = RowSpot()
    @FocusState private var focused: Bool

    private var item: BesideItem? { items.indices.contains(wheel.at) ? items[wheel.at] : nil }

    var body: some View {
        let item = self.item, chip = wheel.chip
        Button {
            menus.tap {
                activity(false)
                act(ok: true)
            }
        } label: {
            Color.black.opacity(0.001).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(InvisibleButtonStyle())
        .focused($focused)
        .accessibilityIdentifier(item?.id ?? "")
        .accessibilityLabel([item?.row.number, item?.row.name, item?.row.more, item?.about].compactMap { $0 }.joined(separator: ", "))
        .accessibilityValue(item.flatMap { $0.chips.indices.contains(chip) ? $0.chips[chip].label : nil } ?? "")
        .onMoveCommand(perform: move)
        .onExitCommand(perform: leave)
        .modifier(Holding(spot: spot, name: model.strings.r("more"), open: hold == nil ? nil : openMenu))
        .task {
            // (O foco só se lhe pode dar quando ele já cá está.)
            for _ in 0..<12 {
                try? await Task.sleep(for: .milliseconds(40))
                if Task.isCancelled || focused { return }
                focused = true
            }
        }
    }

    private struct Holding: ViewModifier {
        let spot: RowSpot
        let name: String
        let open: (() -> Void)?
        func body(content: Content) -> some View { if let open { content.holds(spot, name, open: open) } else { content } }
    }

    private func move(_ direction: MoveCommandDirection) {
        activity(false)
        guard let step = ListController.step(direction, rtl: look.rtl) else { return }
        if step.dy != 0 {
            if let hand { return hand(step.dy) }
            wheel.chip = -1
            if wheel.step(step.dy, direction), let id = wheel.id { onAt(id) }
        } else if hand != nil {
            return
        } else if wheel.chip >= 0 {
            wheel.chip = min(wheel.chip + step.dx, (item?.chips.count ?? 0) - 1)
        } else if step.dx > 0 {
            act(ok: false)
        } else if !root {
            onBack()
        }
    }

    private func act(ok: Bool) {
        guard let item else { return }
        if wheel.chip >= 0 {
            if item.chips.indices.contains(wheel.chip) { item.pick?(wheel.chip) }
        } else if item.pick != nil, !(ok && item.direct), item.fits(look) {
            wheel.chip = max(0, item.chosen)
        } else if ok || item.opens {
            item.act()
        }
    }

    private func leave() {
        activity(false)
        if hand != nil { item?.act() } else if wheel.chip >= 0 { wheel.chip = -1 } else { onBack() }
    }

    private func openMenu() {
        activity(false)
        guard let id = item?.id, let page = hold?(id), let piece = wheel.piece(picture: true) else { return }
        menus.open(from: piece.box, round: piece.round, page: { _ in page }, back: { focused = true }) { _ in
            if let image = piece.image { Image(uiImage: image).resizable() }
        }
    }
}

extension View {
    /// Os painéis dos outros temas aqui: sem blocos (já se está no preto), e a linha escolhida a branco, como as escolhas por baixo da imagem.
    fileprivate func besideLooks() -> some View { environment(\.panelLook, Prefs.PanelLook.shadowWhite).environment(\.rail, nil) }
}

/// Uma página que não é só linhas (escrever um texto, um PIN…), no sítio delas.
struct BesideOther<Content: View>: View {
    @Environment(AppModel.self) private var model
    @ViewBuilder let content: Content

    var body: some View {
        let u = 1.5 * CGFloat(model.prefs.uiScale) / 100
        content
            .frame(maxHeight: .infinity, alignment: .top)
            .padding(.leading, 44 * u)
            .padding(.top, 44 * u)
            .padding(.bottom, 36 * u)
            .frame(width: (CGFloat(BesideSize.left) - 18) * u)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .ignoresSafeArea()
            .focusSection()
            .besideLooks()
    }
}

/// O mesmo para um painel dos outros temas que vem com o seu título (a procura): recebe a largura que tem.
struct BesidePlain<Content: View>: View {
    @Environment(AppModel.self) private var model
    @ViewBuilder let content: (CGFloat) -> Content

    var body: some View {
        content((CGFloat(BesideSize.left) - 18) * 1.5 * CGFloat(model.prefs.uiScale) / 100 - 40)
            .padding(.leading, 40)
            .padding(.vertical, 40)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .ignoresSafeArea()
            .besideLooks()
    }
}
