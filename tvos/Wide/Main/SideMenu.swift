import GoatCore
import SwiftUI

/// O menu: as páginas, os grupos com quantos canais têm e, em baixo, a lista em uso (um toque mostra as outras). [compact]: só os ícones.
struct SideMenu: View {
    @Environment(AppModel.self) private var model
    @Environment(\.windowButtons) private var windowButtons
    let compact: Bool
    let page: PadPage
    /// O grupo aceso.
    let group: String?
    let onOpen: (PadPage) -> Void
    let onChannels: () -> Void
    let onGroup: (ChannelGroup) -> Void
    let onSearch: () -> Void
    let onSports: () -> Void
    let onAddList: () -> Void
    /// O rato em cima das páginas: com só os ícones, abre o menu inteiro.
    let onHover: (Bool) -> Void
    /// O mesmo, com um botão.
    let onWhole: () -> Void
    /// A procurar um grupo pelo nome.
    @State private var filtering = false
    @State private var filter = ""
    @FocusState private var typing: Bool

    /// Dentro dos canais: um grupo, ou um canal a dar.
    private var inChannels: Bool {
        if case .group = page { return true }
        return page == .watch
    }

    var body: some View {
        let s = model.strings
        VStack(alignment: compact ? .center : .leading, spacing: 0) {
            // Num Mac, por baixo dos três botões da janela.
            BrandMark(scale: compact ? 0.13 : 0.165).padding(.leading, compact ? 0 : 12).padding(.bottom, compact ? 16 : 14)
            VStack(alignment: compact ? .center : .leading, spacing: compact ? 4 : 0) {
                // (Num Mac basta o rato em cima dos ícones.)
                if compact, !Desktop.on { item(s.r("groups"), "sidebar.left", on: false, action: onWhole) }
                item(s.r("home_screen"), "house", on: page == .home) { onOpen(.home) }
                item(s.r("search_channels"), "tv", on: inChannels, action: onChannels)
                item(s.r("tv_guide"), "calendar", on: page == .guide) { onOpen(.guide) }
                item(s.r("favorites"), "star", on: page == .favorites) { onOpen(.favorites) }
                item(s.r("recordings"), "record.circle", on: page == .recordings, dot: model.recordings.active.isEmpty ? nil : .red) { onOpen(.recordings) }
                // (Nas páginas está em cima; a imagem do canal vai até ao cimo.)
                if page == .watch { item(s.r("search"), "magnifyingglass", on: false, action: onSearch) }
                if SportsEngine.enabled { item(s.r("sports_hub"), "sportscourt", on: false, action: onSports) }
                // Há versão nova: as Definições dizem onde a ir buscar.
                item(s.r("settings"), "gearshape", on: page == .settings, dot: model.updateVersion == nil ? nil : Theme.sky) { onOpen(.settings) }
            }
            .onHover(perform: onHover)
            if compact {
                Spacer(minLength: 12)
                Button(action: onWhole) { badge }.buttonStyle(.plain).accessibilityLabel(s.r("playlists"))
            } else {
                header(s)
                groups
                playlist
            }
        }
        .padding(.horizontal, 12)
        .padding(.top, Desktop.on ? (windowButtons == .zero ? 20 : 36) : 10 + windowButtons.height).padding(.bottom, 12)
        // (Numa janela baixa, os ícones não a obrigam a ser mais alta: contam com a altura toda, e não só com a que sobra da faixa da procura.)
        .frame(maxWidth: .infinity, minHeight: 0, maxHeight: .infinity, alignment: compact ? .top : .topLeading)
        .ignoresSafeArea(edges: Desktop.on ? .top : [])
        .background { if let side = Looks.shared.now.side { side.color.ignoresSafeArea() } }
        .foregroundStyle(Theme.text)
    }

    private func item(_ title: String, _ icon: String, on: Bool, dot: Color? = nil, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: on && icon != "calendar" ? icon + ".fill" : icon)
                    .font(.system(size: compact ? 18 : 16, weight: .medium))
                    .frame(width: 24)
                    .overlay(alignment: .topTrailing) {
                        if let dot { Circle().fill(dot).frame(width: 7, height: 7).offset(x: 2, y: -2) }
                    }
                if !compact {
                    Text(title).font(.goat(size: 15, weight: on ? .semibold : .medium)).lineLimit(1).minimumScaleFactor(0.8)
                    Spacer(minLength: 0)
                }
            }
            .foregroundStyle(on ? Theme.selected : Theme.textDim)
            .padding(.horizontal, compact ? 0 : 10)
            .frame(width: compact ? 46 : nil, height: compact ? 46 : Desktop.touch(40))
            .modifier(MenuRowFill(on: on, radius: compact ? TouchCorners.rest.button(46) : TouchCorners.rest.row))
        }
        .buttonStyle(.plain)
        .help(compact ? title : "")
        .accessibilityLabel(title)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    // MARK: Os grupos

    private func header(_ s: Strings) -> some View {
        HStack(spacing: 6) {
            if filtering {
                TextField(s.r("search"), text: $filter).font(.goat(size: 13.5)).focused($typing)
                    .onEscape { (filtering, filter) = (false, "") }
            } else {
                Text(s.r("groups")).font(.goat(size: 13.5, weight: .medium)).foregroundStyle(Theme.textFaint)
            }
            Spacer(minLength: 0)
            Button {
                (filtering, filter) = (!filtering, "")
                typing = filtering
            } label: {
                Image(systemName: filtering ? "xmark" : "magnifyingglass").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.textFaint)
                    .frame(width: Desktop.touch(26), height: Desktop.touch(26)).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help(s.r("search"))
            .accessibilityLabel(s.r("search"))
        }
        .padding(.leading, 12).padding(.trailing, Desktop.on ? 6 : 0).padding(.top, Desktop.on ? 14 : 6).padding(.bottom, Desktop.on ? 2 : 0)
    }

    /// Os grupos da lista (os Favoritos já estão em cima).
    private var groups: some View {
        let text = filter.trimmingCharacters(in: .whitespaces)
        let shown = model.groups.filter { $0.id != SpecialCategory.favorites && (text.isEmpty || $0.name.localizedCaseInsensitiveContains(text)) }
        return ScrollView(showsIndicators: false) {
            LazyVStack(spacing: 0) {
                ForEach(shown, id: \.id) { g in
                    let locked = model.isGroupLocked(g.id), on = group == g.id
                    Button { onGroup(g) } label: {
                        HStack(spacing: 8) {
                            Text(g.name).font(.goat(size: 14, weight: on ? .semibold : .medium)).lineLimit(1).foregroundStyle(on ? Theme.selected : Theme.textDim)
                            Spacer(minLength: 0)
                            if locked {
                                Image(systemName: "lock.fill").font(.system(size: 11)).foregroundStyle(Theme.textFaint)
                            } else {
                                Text(verbatim: "\(model.channels(in: g.id).count)").font(.goat(size: 12.5)).monospacedDigit().foregroundStyle(Theme.textFaint)
                            }
                        }
                        .padding(.horizontal, 12).frame(height: Desktop.touch(34))
                        .modifier(MenuRowFill(on: on, radius: TouchCorners.rest.row))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.bottom, 8)
        }
    }

    // MARK: A lista em uso

    private var playlist: some View {
        PlaylistMenu(onAdd: onAddList) { ink in
            HStack(spacing: 10) {
                badge
                VStack(alignment: .leading, spacing: 1) {
                    Text(model.content?.playlist.name ?? model.strings.r("playlists")).font(.goat(size: 14, weight: .semibold)).lineLimit(1).foregroundStyle(ink ?? Theme.text)
                    if let count = model.content?.channels.count {
                        Text(channelCount(model.strings, count)).font(.goat(size: 12)).lineLimit(1).foregroundStyle(ink?.opacity(0.6) ?? Theme.textFaint)
                    }
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.up.chevron.down").font(.system(size: 11, weight: .semibold)).foregroundStyle(ink?.opacity(0.6) ?? Theme.textFaint)
            }
            .padding(.horizontal, 9).frame(height: 50)
            .background(ink == nil ? Theme.ink.opacity(0.06) : .clear, in: RoundedRectangle(cornerRadius: TouchCorners.rest.box, style: .continuous))
            .contentShape(Rectangle())
        }
    }

    /// A primeira letra da lista em uso.
    private var badge: some View {
        Text((model.content?.playlist.name.first.map(String.init) ?? "–").uppercased())
            .font(.goat(size: 15, weight: .bold)).foregroundStyle(Theme.onAccent(model.prefs.accent))
            .frame(width: 32, height: 32)
            .background(Theme.accent(model.prefs.accent), in: RoundedRectangle(cornerRadius: TouchCorners.rest.button(32), style: .continuous))
            .contentShape(Rectangle())
    }
}

/// O fundo de uma linha do menu: a escolhida, ou a que tem o rato em cima.
struct MenuRowFill: ViewModifier {
    let on: Bool
    let radius: CGFloat
    @State private var over = false

    func body(content: Content) -> some View {
        content
            .background(Theme.ink.opacity(on ? 0.1 : (over ? 0.05 : 0)), in: RoundedRectangle(cornerRadius: radius, style: .continuous))
            .contentShape(Rectangle())
            .onHover { over = $0 }
    }
}
