import GoatCore
import SwiftUI

/// Quem abre um canal a partir de uma lista (canais, guia, procura, catch-up): no ecrã inicial, passa ao vídeo.
private struct PlayedKey: EnvironmentKey {
    static let defaultValue: () -> Void = {}
}

extension EnvironmentValues {
    var played: () -> Void {
        get { self[PlayedKey.self] }
        set { self[PlayedKey.self] = newValue }
    }
}

/// O ecrã inicial do telemóvel (a app já não abre a dar o último canal): os canais vistos há pouco em cartões
/// "Continuar" a deslizar, e os grupos numa grelha. Tocar num cartão abre o canal; num grupo, a lista dele.
struct PhoneHome: View {
    @Environment(AppModel.self) private var model
    let onPlay: (Channel) -> Void
    let onGroup: (String) -> Void
    let onLockedGroup: (ChannelGroup) -> Void
    let onSearch: () -> Void
    /// As gravações (com um ponto vermelho enquanto grava).
    let onRecordings: () -> Void
    /// O Sports Hub.
    let onSports: () -> Void
    /// O separador dos favoritos (a lista toda, e onde se muda a ordem).
    let onFavorites: () -> Void
    @State private var page: String?
    @State private var addingPlaylist = false

    var body: some View {
        let s = model.strings
        let recents = homeRecents
        let groups = model.groups.filter { $0.id != SpecialCategory.recent }
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .bottom) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(greeting).font(.goat(size: 30, weight: .heavy)).lineLimit(1)
                        // O nome da lista em uso: tocar mostra as outras.
                        PlaylistMenu(onAdd: { addingPlaylist = true }) { ink in
                            HStack(spacing: 7) {
                                Image(systemName: "list.bullet").font(.system(size: 12, weight: .semibold))
                                Text(model.content?.playlist.name ?? s.r("playlists")).font(.goat(size: 13, weight: .semibold)).lineLimit(1)
                                Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold)).foregroundStyle(ink?.opacity(0.6) ?? Theme.textFaint)
                            }
                            .foregroundStyle(ink ?? Theme.textDim)
                            .padding(.horizontal, 12).frame(height: 32)
                            .background(ink == nil ? tileFill : .clear, in: Capsule())
                            .contentShape(Capsule())
                        }
                    }
                    Spacer()
                    if SportsEngine.enabled {
                        Button(action: onSports) {
                            Image(systemName: "sportscourt").font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.textDim)
                                .frame(width: 38, height: 38).background(tileFill, in: Circle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(s.r("sports_hub"))
                    }
                    Button(action: onRecordings) {
                        Image(systemName: "record.circle").font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.textDim)
                            .frame(width: 38, height: 38).background(tileFill, in: Circle())
                            .overlay(alignment: .topTrailing) {
                                if !model.recordings.active.isEmpty { Circle().fill(Color.red).frame(width: 10, height: 10) }
                            }
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(s.r("recordings"))
                    Button(action: onSearch) {
                        Image(systemName: "magnifyingglass").font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.textDim)
                            .frame(width: 38, height: 38).background(tileFill, in: Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(s.r("search"))
                }
                .padding(.horizontal, 18).padding(.top, 6)

                if !recents.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        LazyHStack(spacing: 12) {
                            // Pelo canal e não pela posição: ao trocar de lista, a pilha ficava com o cartão da outra.
                            ForEach(recents, id: \.key) { channel in
                                ContinueCard(channel: channel, first: channel.key == recents[0].key) { onPlay(channel) }
                                    .containerRelativeFrame(.horizontal) { width, _ in recents.count > 1 ? width - 60 : width - 36 }
                            }
                        }
                        .scrollTargetLayout()
                    }
                    .contentMargins(.horizontal, 18, for: .scrollContent)
                    .scrollTargetBehavior(.viewAligned)
                    .scrollPosition(id: $page)
                    .padding(.top, 14)
                    if recents.count > 1 {
                        let at = recents.firstIndex { $0.key == page } ?? 0
                        HStack(spacing: 6) {
                            ForEach(0..<recents.count, id: \.self) { i in
                                Capsule().fill(at == i ? Theme.text : Theme.textFaint.opacity(0.5))
                                    .frame(width: at == i ? 18 : 6, height: 6)
                            }
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.top, 12)
                        .animation(.easeOut(duration: 0.2), value: page)
                    }
                }

                let onNow = homeOnNow
                if !onNow.isEmpty {
                    HStack {
                        Text(s.r("home_on_now")).font(.goat(size: 19, weight: .bold)).lineLimit(1)
                        Spacer()
                        Button(action: onFavorites) {
                            Text(s.r("favorites")).font(.goat(size: 14, weight: .semibold)).foregroundStyle(Theme.sky).lineLimit(1)
                                .padding(6).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.leading, 18).padding(.trailing, 12).padding(.top, 16).padding(.bottom, 4)
                    ScrollView(.horizontal, showsIndicators: false) {
                        LazyHStack(spacing: 10) {
                            ForEach(onNow) { channel in
                                OnNowCard(channel: channel) { onPlay(channel) }
                            }
                        }
                    }
                    .contentMargins(.horizontal, 18, for: .scrollContent)
                }

                Text(s.r("groups")).font(.goat(size: 19, weight: .bold))
                    .padding(.horizontal, 18).padding(.top, 22).padding(.bottom, 10)
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible())], spacing: 10) {
                    ForEach(groups, id: \.id) { group in
                        GroupTile(group: group) {
                            if model.isGroupLocked(group.id) { onLockedGroup(group) } else { onGroup(group.id) }
                        }
                    }
                }
                .padding(.horizontal, 18)
            }
            .padding(.bottom, 16)
        }
        .shrinksMenu()
        // Outra lista: a página começa de novo, em cima.
        .id(model.content?.playlist.id)
        .sheet(isPresented: $addingPlaylist) { PlaylistFormPage { addingPlaylist = false } }
    }

    /// O último canal primeiro (mesmo que ainda não tenha entrado nos Recentes), depois os outros.
    private var homeRecents: [Channel] {
        var seen = Set<String>()
        return ([model.current].compactMap { $0 } + model.channels(in: SpecialCategory.recent))
            .filter { seen.insert($0.key).inserted && !model.isGroupLocked($0.categoryId) }
            .prefix(6).map { $0 }
    }

    /// Os favoritos com o que está a dar agora. Sem os canais e grupos com PIN: o início está sempre à vista.
    private var homeOnNow: [Channel] {
        model.channels(in: SpecialCategory.favorites)
            .filter { !model.isGroupLocked($0.categoryId) && model.library?.isChannelLocked($0) != true }
            .prefix(12).map { $0 }
    }

    private var greeting: String {
        let s = model.strings
        switch Calendar.current.component(.hour, from: Date()) {
        case 5...11: return s.r("greeting_morning")
        case 12...19: return s.r("greeting_afternoon")
        default: return s.r("greeting_evening")
        }
    }
}

/// Um canal visto há pouco: logótipo, o que está a dar, quanto falta e "Ver". O cartão é escuro em todas as cores (as do iPad), e o que está
/// escrito nele claro.
private struct ContinueCard: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let first: Bool
    let action: () -> Void

    var body: some View {
        let s = model.strings
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let current = model.nowNext(for: channel).now
        let continueText = s.r("home_continue")
        let overline: String? = current != nil ? (first ? "\(continueText) · \(channel.name)" : channel.name) : (first ? continueText : nil)
        Button(action: action) {
            VStack(alignment: .leading, spacing: 0) {
                // Sem guia o título já é o nome do canal: o logótipo fica maior e por cima fica só "Continuar" (ou nada).
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: current == nil ? CGSize(width: 78, height: 52) : CGSize(width: 68, height: 44),
                            plate: LogoPlate(current == nil ? 96 : 84, current == nil ? 64 : 56, TouchCorners.rest.own(10)))
                    .frame(width: current == nil ? 96 : 84, height: current == nil ? 64 : 56)
                    .background(Color.black.opacity(0.35), in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(10), style: .continuous))
                Spacer(minLength: 0)
                if let overline {
                    Text(overline.capitals)
                        .font(.goat(size: 12, weight: .semibold)).tracking(0.5).foregroundStyle(OnPicture.phoneDim).lineLimit(1)
                }
                Text(current?.title ?? channel.name).font(.goat(size: 24, weight: .heavy)).lineLimit(1).padding(.top, 2)
                HStack(spacing: 12) {
                    HStack(spacing: 6) {
                        Image(systemName: "play.fill").font(.system(size: 14))
                        Text(s.r("watch")).font(.goat(size: 15, weight: .bold))
                    }
                    .foregroundStyle(.black)
                    .padding(.leading, 12).padding(.trailing, 16).padding(.vertical, 8)
                    .background(.white, in: Capsule())
                    if let current {
                        VStack(alignment: .leading, spacing: 5) {
                            GeometryReader { geo in
                                ZStack(alignment: .leading) {
                                    Capsule().fill(Color.white.opacity(0.12))
                                    Capsule().fill(Theme.accent).frame(width: geo.size.width * CGFloat(min(max(current.progress(now: now), 0), 1)))
                                }
                            }
                            .frame(height: 3)
                            Text("\(hhmm(current.start)) – \(hhmm(current.end)) · \(s.r("minutes_left", "\(max(0, (current.endMs - now + 59_999) / 60_000))"))")
                                .font(.goat(.caption1)).foregroundStyle(OnPicture.phoneDim).lineLimit(1)
                        }
                    }
                }
                .padding(.top, 10)
            }
            .padding(18)
            .frame(maxWidth: .infinity, minHeight: 196, maxHeight: 196, alignment: .topLeading)
            .background {
                ZStack {
                    LinearGradient(colors: [Theme.hex(0x1D2236), Theme.hex(0x0E1018)], startPoint: .topLeading, endPoint: .bottomTrailing)
                    // Um brilho da cor de destaque no canto, para o cartão não ser um bloco liso.
                    RadialGradient(colors: [Theme.sky.opacity(0.28), .clear], center: UnitPoint(x: 0.78, y: 0.2), startRadius: 0, endRadius: 220)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: TouchCorners.rest.own(20), style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: TouchCorners.rest.own(20), style: .continuous))
        }
        .buttonStyle(.plain)
        .foregroundStyle(OnPicture.phoneText)
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }
}

/// Um favorito no início: o logótipo, o que está a dar (sem guia, o nome do canal), quanto falta e a barra do programa.
private struct OnNowCard: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let action: () -> Void

    var body: some View {
        let s = model.strings
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let current = model.nowNext(for: channel).now
        Button(action: action) {
            VStack(alignment: .leading, spacing: 0) {
                // Com os logos desligados, só as iniciais (como nos cartões dos grupos).
                ChannelLogo(url: model.prefs.showLogos ? model.logo(for: channel) : nil, name: channel.name, size: CGSize(width: 64, height: 34))
                    .frame(height: 36, alignment: .leading)
                Text(current?.title ?? channel.name).font(.goat(size: 14, weight: .bold)).lineLimit(1).padding(.top, 8)
                HStack(spacing: 0) {
                    // O nome encolhe primeiro: o tempo que falta fica sempre inteiro.
                    Text(current != nil ? channel.name : s.r("no_guide_info")).lineLimit(1)
                    if let current {
                        Text(" · " + s.r("minutes_left", "\(max(0, (current.endMs - now + 59_999) / 60_000))"))
                            .lineLimit(1).fixedSize().layoutPriority(1)
                    }
                }
                .font(.goat(.caption1)).foregroundStyle(Theme.textFaint)
                // Sem guia não há barra (vazia parecia um programa no início), mas o cartão fica da mesma altura.
                GeometryReader { geo in
                    if let current {
                        ZStack(alignment: .leading) {
                            Capsule().fill(Theme.ink.opacity(0.12))
                            Capsule().fill(Theme.accent).frame(width: geo.size.width * CGFloat(min(max(current.progress(now: now), 0), 1)))
                        }
                    }
                }
                .frame(height: 3)
                .padding(.top, 9)
            }
            .padding(12)
            .frame(width: 164, alignment: .leading)
            .background(tileFill, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(16), style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: TouchCorners.rest.own(16), style: .continuous))
        }
        .buttonStyle(.plain)
        .foregroundStyle(Theme.text)
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }
}

/// Um grupo: até três logótipos dos canais dele, o nome e quantos canais tem. Os bloqueados pedem o PIN.
private struct GroupTile: View {
    @Environment(AppModel.self) private var model
    let group: ChannelGroup
    let action: () -> Void

    var body: some View {
        let locked = model.isGroupLocked(group.id)
        let channels = locked ? [] : model.channels(in: group.id)
        Button(action: action) {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 4) {
                    ForEach(channels.prefix(3)) { channel in
                        // Com os logos desligados, só as iniciais (um buraco ficava mal no cartão).
                        ChannelLogo(url: model.prefs.showLogos ? model.logo(for: channel) : nil, name: channel.name, size: CGSize(width: 28, height: 18), plate: LogoPlate(34, 24, TouchCorners.rest.own(6)))
                            .frame(width: 34, height: 24)
                            .background(tileFill, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(6), style: .continuous))
                    }
                }
                .frame(height: 24)
                Text(locked ? "🔒 \(group.name)" : group.name).font(.goat(size: 16, weight: .bold))
                    .foregroundStyle(locked ? Theme.textFaint : Theme.text).lineLimit(1).padding(.top, 12)
                Text(locked ? " " : channelCount(model.strings, channels.count)).font(.goat(.footnote)).foregroundStyle(Theme.textFaint).lineLimit(1)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(tileFill, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(16), style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: TouchCorners.rest.own(16), style: .continuous))
        }
        .buttonStyle(.plain)
    }
}

private var tileFill: Color { Theme.ink.opacity(0.06) }
