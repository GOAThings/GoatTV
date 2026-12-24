import GoatCore
import SwiftUI

/*
 * O que os botões da barra abrem, num cartão por cima deles: o "Mais", o áudio, as legendas e os grupos da fila dos canais. São nossos, e não
 * os do sistema, para terem a mesma forma em todos os computadores e tablets (ver TouchCorners).
 */

enum HudPage: Hashable { case more, audio, subtitles, groups }

/// Onde estão os botões que os abrem.
private struct HudPlaces: PreferenceKey {
    static var defaultValue: [HudPage: Anchor<CGRect>] { [:] }
    static func reduce(value: inout [HudPage: Anchor<CGRect>], nextValue: () -> [HudPage: Anchor<CGRect>]) { value.merge(nextValue()) { $1 } }
}

extension View {
    /// O botão que abre [page].
    func opens(_ page: HudPage) -> some View { anchorPreference(key: HudPlaces.self, value: .bounds) { [page: $0] } }

    /// Os cartões da barra, por cima de tudo o que aqui está.
    func hudCards(_ hud: HudModel, _ tiles: Tiles, _ actions: PlayerActions) -> some View {
        overlayPreferenceValue(HudPlaces.self) { places in
            GeometryReader { geo in
                if let page = hud.open, let place = places[page] {
                    let button = geo[place]
                    HudCard(hud: hud, tiles: tiles, actions: actions, page: page, button: button, room: geo.size)
                        // (Sai do botão que o abre.)
                        .transition(.scale(scale: 0.94, anchor: UnitPoint(x: button.midX / max(1, geo.size.width), y: button.minY / max(1, geo.size.height))).combined(with: .opacity))
                }
            }
            .animation(.easeOut(duration: 0.16), value: hud.open)
        }
    }
}

private struct HudCard: View {
    @Environment(AppModel.self) private var model
    @Environment(\.layoutDirection) private var direction
    let hud: HudModel
    let tiles: Tiles
    let actions: PlayerActions
    let page: HudPage
    /// Onde está o botão, e o espaço todo.
    let button: CGRect
    let room: CGSize
    @AppStorage("pad_multi_big") private var big = false
    /// A linha do "Mais" que se abriu.
    @State private var inside: String?

    private static let width: CGFloat = 296

    var body: some View {
        let width = page == .groups ? 270 : Self.width, left = min(max(12, button.midX - width / 2), max(12, room.width - width - 12))
        // Por cima do botão (numa janela baixa, desce o que lhe faltar). Se lá não couber e houver mais espaço por baixo dele, como num iPad
        // ao alto, por baixo.
        let over = button.minY - 10, top = button.maxY + 10, under = wanted > over - 12 && room.height - top > over
        let bottom = min(room.height - 12, max(over, 340)), tall = under ? room.height - top - 12 : bottom - 12
        ZStack(alignment: under ? .topLeading : .bottomLeading) {
            // Um toque fora fecha-o.
            Color.clear.contentShape(Rectangle()).onTapGesture { hud.open = nil }.ignoresSafeArea()
            card(tall: tall)
                .environment(\.layoutDirection, direction)
                .frame(width: width)
                .frame(maxHeight: tall, alignment: under ? .top : .bottom)
                .padding(.leading, left)
                .padding(under ? .top : .bottom, under ? top : max(0, room.height - bottom))
        }
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityAction(.escape) { hud.open = nil }
        // (As contas são a partir da esquerda, em todas as línguas.)
        .environment(\.layoutDirection, .leftToRight)
        .environment(\.touchCorners, .player)
    }

    /// A altura que a lista quer, mais ou menos.
    private var wanted: CGFloat {
        guard page != .groups else { return 0 }
        let groups = list
        return CGFloat(groups.joined().count) * Desktop.touch(35) + CGFloat(groups.count - 1) * 13 + 2 * TouchCorners.player.menuInset + (page == .more ? 0 : 45)
    }

    private func card(tall: CGFloat) -> some View {
        let shape = RoundedRectangle(cornerRadius: TouchCorners.player.menu, style: .continuous)
        return content(tall)
            .foregroundStyle(Theme.text)
            .background(Theme.balloon)
            .clipShape(shape)
            .overlay { shape.strokeBorder(Theme.ink.opacity(0.1), lineWidth: 1).allowsHitTesting(false) }
            .shadow(color: .black.opacity(Looks.shared.now.light ? 0.28 : 0.55), radius: 26, y: 12)
    }

    @ViewBuilder private func content(_ tall: CGFloat) -> some View {
        if page == .groups {
            let groups = HudGroups(model: model, hud: hud)
            GroupPicker(selected: groups.shown, tallest: tall, groups: groups.all) { group in
                hud.group = group.id
                hud.open = nil
            }
            .overlay(alignment: .bottom) { if CGFloat(groups.all.count) * Desktop.touch(37) > tall { fade } }
        } else {
            let all = list, opened = all.joined().first { $0.title == inside && !$0.items.isEmpty }
            VStack(alignment: .leading, spacing: 0) {
                if let opened { title(opened.title, back: true) } else if page != .more { title(model.strings.r(page == .audio ? "audio" : "subtitles"), back: false) }
                let rows = HudRows(groups: opened.map { [$0.items] } ?? all, onPick: pick)
                ViewThatFits(in: .vertical) {
                    rows
                    ScrollView { rows }
                        .overlay(alignment: .bottom) { fade }
                }
            }
        }
    }

    /// O que desliza desvanece-se antes dos cantos de baixo.
    private var fade: some View {
        LinearGradient(colors: [Theme.balloon.opacity(0), Theme.balloon], startPoint: .top, endPoint: .bottom).frame(height: 18).allowsHitTesting(false)
    }

    private var list: [[PlayerItem]] {
        let items = PlayerItems(model: model, tiles: tiles, actions: actions, big: $big)
        return switch page {
        case .audio: items.audio(tiles.player)
        case .subtitles: items.subtitles(tiles.player)
        default: items.more
        }
    }

    private func pick(_ item: PlayerItem) {
        if !item.items.isEmpty {
            inside = item.title
        } else {
            if !item.stays { hud.open = nil }
            item.action()
        }
        hud.touch()
    }

    private func title(_ text: String, back: Bool) -> some View {
        Button { inside = nil } label: {
            HStack(spacing: 8) {
                if back { Image(systemName: "chevron.backward").font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.textDim) }
                Text(text).font(.goat(size: 15, weight: .bold)).lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 18).frame(height: Desktop.touch(40)).padding(.top, 5)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!back)
        .accessibilityAddTraits(.isHeader)
    }
}

/// As linhas de um cartão, com um traço entre os grupos.
private struct HudRows: View {
    @Environment(AppModel.self) private var model
    let groups: [[PlayerItem]]
    let onPick: (PlayerItem) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(groups.enumerated()), id: \.offset) { at, items in
                if at > 0 { Theme.line.frame(height: 1).padding(.horizontal, 12).padding(.vertical, 6) }
                if items.isEmpty { Text(model.strings.r("no_tracks")).font(.goat(size: 14)).foregroundStyle(Theme.textFaint).padding(.horizontal, 12).padding(.vertical, 8) }
                ForEach(Array(items.enumerated()), id: \.offset) { _, item in HudRow(item: item) { onPick(item) } }
            }
        }
        .padding(TouchCorners.player.menuInset)
        .fixedSize(horizontal: false, vertical: true)
    }
}

private struct HudRow: View {
    let item: PlayerItem
    let action: () -> Void
    @State private var over = false

    var body: some View {
        Button(action: action) {
            HStack(spacing: 11) {
                if !item.symbol.isEmpty { Image(systemName: item.symbol).font(.system(size: 14, weight: .medium)).foregroundStyle(Theme.textDim).frame(width: 22) }
                Text(item.title).font(.goat(size: 14.5, weight: .medium)).foregroundStyle(Theme.text)
                Spacer(minLength: 10)
                if let value = item.value { Text(value).font(.goat(size: 14)).monospacedDigit().foregroundStyle(Theme.textFaint) }
                if item.checked { Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.sky) }
                if !item.items.isEmpty { Image(systemName: "chevron.forward").font(.system(size: 11, weight: .bold)).foregroundStyle(Theme.textFaint) }
            }
            .lineLimit(1)
            .padding(.horizontal, 12).frame(height: Desktop.touch(35))
            .background(Theme.ink.opacity(over ? 0.1 : 0), in: RoundedRectangle(cornerRadius: TouchCorners.player.menuRow, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { over = $0 }
        .accessibilityAddTraits(item.checked ? .isSelected : [])
    }
}
