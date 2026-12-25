import GoatCore
import SwiftUI

private var cardFill: Color { Theme.ink.opacity(0.06) }
private var pillFill: Color { Theme.ink.opacity(0.08) }

private func nowMillis() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

/// "1 canal" / "N canais".
func channelCount(_ s: Strings, _ n: Int) -> String {
    n == 1 ? s.r("group_channels_one") : s.r("group_channels", "\(n)")
}

/// "Hoje", "Amanhã" ou o dia da semana e o dia (ex.: "Dom 8").
func phoneDayLabel(_ s: Strings, _ ms: Int64) -> String {
    let date = Date(timeIntervalSince1970: Double(ms) / 1000)
    let cal = Calendar.current
    if cal.isDateInToday(date) { return s.r("today") }
    if cal.isDateInTomorrow(date) { return s.r("tomorrow") }
    if cal.isDateInYesterday(date) { return s.r("yesterday") }
    return date.formatted(.dateTime.weekday(.abbreviated).day())
}

/// Uma barra de progresso fina.
struct ProgressBarLine: View {
    let value: Double
    let tint: AnyShapeStyle
    var height: CGFloat = 2

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.ink.opacity(0.1))
                Capsule().fill(tint).frame(width: geo.size.width * min(max(value, 0), 1))
            }
        }
        .frame(height: height)
    }
}

extension View {
    /// Os ecrãs de escolher e de escrever não se esticam no iPad: ficam numa coluna ao centro. No iPhone não muda nada.
    func padColumn(_ width: CGFloat = 560) -> some View {
        let pad = UIDevice.current.userInterfaceIdiom == .pad
        return frame(maxWidth: pad ? width : nil).frame(maxWidth: pad ? .infinity : nil)
    }
}

// MARK: Trocar de lista

/// As listas, sem ir às Definições: crescem do nome da que está em uso (que tem o visto); tocar noutra passa a usá-la e, no fim, junta-se uma.
struct PlaylistMenu<Name: View>: View {
    @Environment(AppModel.self) private var model
    let onAdd: () -> Void
    /// (Na forma preta, numa cor.)
    @ViewBuilder let label: (Color?) -> Name

    var body: some View {
        NamePicker(title: model.strings.r("playlists"), items: { items }, label: label).accessibilityLabel(model.strings.r("playlists"))
    }

    private var items: [PopItem] {
        let current = model.content?.playlist, model = model
        // Modo TV Pro: a que está em uso é a lista única, feita com todas (escolher outra sai dele).
        let pro = current.flatMap { ProLineup.isPro($0.id) ? PopItem(id: $0.id, title: $0.name, icon: "list.bullet", on: true) : nil }
        let lists = model.playlists.map { p in
            PopItem(id: p.id, title: p.name, icon: "list.bullet", value: p.type.label, on: p.id == current?.id, after: .then) { if p.id != current?.id { model.switchPlaylist(p, leavePro: true) } }
        }
        return [pro].compactMap { $0 } + lists + [PopItem(id: "add", title: model.strings.addPlaylist, icon: "plus", after: .then, act: onAdd)]
    }
}

// MARK: Mini-leitor

/// O canal a dar fora do ecrã do canal: uma barra por cima dos separadores com o vídeo pequeno, o programa, pausa e
/// fechar. Tocar nela volta ao canal em grande.
struct MiniPlayer: View {
    @Environment(AppModel.self) private var model
    static let height: CGFloat = 62, edge: CGFloat = 8
    /// O lugar da imagem: ela é a mesma do leitor grande, e vem pousar aqui (ver PhonePull).
    static let picture = CGSize(width: 84, height: 47)
    let onOpen: () -> Void
    let onClose: () -> Void

    var body: some View {
        // O programa, os minutos que faltam e a barra andam com as horas.
        TimelineView(.periodic(from: .now, by: 30)) { _ in bar }
    }

    private var bar: some View {
        let s = model.strings
        let now = nowMillis()
        // (De uma gravação: o título dela, e quanto já se viu.)
        let current = model.catchup == nil ? model.current.flatMap { model.nowNext(for: $0).now } : nil
        let seen = model.catchup.map { min(1, max(0, Double(model.catchupPosition) / Double(max(1, $0.durationMs)))) }
        return HStack(spacing: 12) {
            Color.black
                .frame(width: Self.picture.width, height: Self.picture.height)
                .clipShape(RoundedRectangle(cornerRadius: TouchCorners.player.miniPicture, style: .continuous))
            VStack(alignment: .leading, spacing: 1) {
                Text(model.channelShown?.name ?? "").font(.goat(size: 15, weight: .bold)).lineLimit(1)
                if let current {
                    Text("\(current.title) · \(s.r("minutes_left", "\(max(0, (current.endMs - now + 59_999) / 60_000))"))")
                        .font(.goat(.caption1)).foregroundStyle(Theme.textDim).lineLimit(1)
                } else if let title = model.currentProgramme {
                    Text(title).font(.goat(.caption1)).foregroundStyle(Theme.textDim).lineLimit(1)
                }
            }
            Spacer(minLength: 0)
            Button { model.pauseOrResume() } label: {
                Image(systemName: model.halted ? "play.fill" : "pause.fill").font(.system(size: 20)).frame(width: 40, height: 44)
            }
            .buttonStyle(.plain)
            Button(action: onClose) {
                Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.textDim).frame(width: 36, height: 44)
            }
            .buttonStyle(.plain)
        }
        .foregroundStyle(Theme.text)
        .padding(.leading, Self.edge).padding(.trailing, 6)
        .frame(height: Self.height)
        .background(Theme.mini)
        .overlay(alignment: .bottom) {
            if let part = seen ?? current.map({ Double($0.progress(now: now)) }) { ProgressBarLine(value: part, tint: AnyShapeStyle(Theme.accent(model.prefs.accent))) }
        }
        .clipShape(RoundedRectangle(cornerRadius: TouchCorners.player.miniBar, style: .continuous))
        .shadow(color: .black.opacity(0.5), radius: 14, y: 6)
        .contentShape(Rectangle())
        .onTapGesture(perform: onOpen)
    }
}

// MARK: Guia

/// O guia do telemóvel: o que dá em cada canal à hora escolhida (Agora, ou de meia em meia hora para trás, para o
/// catch-up, e para a frente), com quanto falta e o que vem a seguir.
struct PhoneGuideList: View {
    @Environment(AppModel.self) private var model
    let channels: [Channel]
    let group: String
    @Binding var epgFor: Channel?
    @State private var slot: Int64?

    var body: some View {
        let s = model.strings
        let now = nowMillis()
        let halfHour: Int64 = 1_800_000
        let first = now - now % halfHour + halfHour
        VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 2) {
                        // Para trás, para o catch-up; "Agora" começa ao centro.
                        ForEach(-36..<0, id: \.self) { i in
                            let time = first + Int64(i) * halfHour
                            slotButton(hhmm(Date(timeIntervalSince1970: Double(time) / 1000)), on: slot == time) { slot = time }
                        }
                        slotButton(s.r("guide_now"), on: slot == nil) { slot = nil }.id("now")
                        ForEach(0..<12, id: \.self) { i in
                            let time = first + Int64(i) * halfHour
                            slotButton(hhmm(Date(timeIntervalSince1970: Double(time) / 1000)), on: slot == time) { slot = time }
                        }
                    }
                    .padding(.horizontal, 6).padding(.bottom, 6)
                }
                .onAppear { proxy.scrollTo("now", anchor: .center) }
            }
            Rectangle().fill(Theme.ink.opacity(0.08)).frame(height: 0.5)
            if channels.isEmpty {
                Text(s.r("no_channels_in_group")).foregroundStyle(Theme.textFaint)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(channels) { channel in
                            PhoneGuideRow(channel: channel, group: group, slot: slot, now: now, epgFor: $epgFor)
                        }
                    }
                    .padding(.horizontal, 6).padding(.vertical, 6)
                }
                .shrinksMenu()
            }
        }
    }

    private func slotButton(_ title: String, on: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.subheadline.weight(on ? .bold : .regular)).foregroundStyle(on ? Theme.onSolid : Theme.textFaint)
                .padding(.horizontal, 12).padding(.vertical, 6)
                .background(on ? Theme.solid : .clear, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(12), style: .continuous))
        }
        .buttonStyle(.plain)
    }
}

/// Um canal no guia: o programa à hora escolhida (com quanto falta, se está a dar) e o seguinte, com o sino do
/// lembrete. Agora, tocar abre o canal; no passado, o catch-up; a outra hora, o guia dele.
private struct PhoneGuideRow: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    let channel: Channel
    let group: String
    let slot: Int64?
    let now: Int64
    @Binding var epgFor: Channel?

    var body: some View {
        let s = model.strings
        let entries = model.programmes(for: channel)
        let at = slot ?? now
        let entry = entries.first { $0.startMs <= at && $0.endMs > at }
        let next = entries.first { $0.startMs >= (entry?.endMs ?? at) }
        let live = entry.map { $0.startMs <= now && $0.endMs > now } == true
        let playing = slot == nil && model.current?.key == channel.key
        let catchup = slot != nil && entry.map { $0.endMs <= now && model.canCatchup(channel, $0) } == true
        // O episódio e o género vão no fim, se o guia os disser (como no Android).
        let line = entry.map { e in
            let left = live ? " · " + s.r("minutes_left", "\(max(0, (e.endMs - now + 59_999) / 60_000))") : "", kind = e.info?.line.map { " · " + $0 } ?? ""
            return hhmm(e.start) + " – " + hhmm(e.end) + left + kind
        }
        HStack(spacing: 14) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 56, height: 38))
            }
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 8) {
                    Text(entry?.title ?? channel.name).font(.body.weight(.semibold)).foregroundStyle(playing ? Theme.sky : Theme.text).lineLimit(1)
                    // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                    if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.footnote).foregroundStyle(Theme.textFaint) }
                }
                Text(line ?? s.r("no_guide"))
                    .font(.goat(.footnote)).foregroundStyle(Theme.textFaint).lineLimit(1)
                if live, let entry {
                    ProgressBarLine(value: Double(entry.progress(now: now)), tint: playing ? AnyShapeStyle(Theme.accent(model.prefs.accent)) : AnyShapeStyle(Theme.ink.opacity(0.34)))
                        .padding(.top, 5)
                }
                if let next {
                    let reminded = model.hasReminder(channel, next)
                    HStack(spacing: 7) {
                        Text(s.r("next", hhmm(next.start))).foregroundStyle(Theme.textFaint)
                        Text(next.title).foregroundStyle(Theme.textDim).lineLimit(1)
                        Spacer(minLength: 0)
                        // O lembrete do programa seguinte, sem abrir nada.
                        Button { model.toggleReminder(channel, next) } label: {
                            Image(systemName: reminded ? "bell.fill" : "bell").font(.footnote)
                                .foregroundStyle(reminded ? Theme.sky : Theme.textFaint.opacity(0.6))
                                .frame(width: 30, height: 26)
                        }
                        .buttonStyle(.plain)
                    }
                    .font(.goat(.caption1))
                    .padding(.top, 2)
                }
            }
            Spacer(minLength: 0)
            if catchup { Image(systemName: "gobackward").foregroundStyle(Theme.textFaint) }
        }
        .padding(.horizontal, 10).padding(.vertical, 11)
        .background(playing ? Theme.sky.opacity(0.13) : .clear, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(12), style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: TouchCorners.rest.own(12), style: .continuous))
        .onTapGesture {
            if slot == nil {
                model.play(channel, from: group)
                played()
            } else if catchup, let entry {
                model.playCatchup(channel, entry)
                played()
            } else {
                epgFor = channel
            }
        }
        .onLongPressGesture { epgFor = channel }
        .task { model.requestShortEpg(channel) }
    }
}

// MARK: Procurar

/// Procurar: antes de escrever, as pesquisas recentes, o que está a dar nos canais vistos há pouco e os grupos;
/// com texto, os resultados separados em canais, a dar agora (Ver), mais tarde (lembrete) e já passou (catch-up).
struct PhoneSearch: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    @Binding var epgFor: Channel?
    /// Num computador escreve-se na faixa de cima da janela (ver PadMain), e não aqui.
    var typed: Binding<String>?
    let onGroup: (String) -> Void
    @State private var query = ""
    @State private var filter = 0
    /// Os resultados, e o texto de que são (procura-se por trás: numa lista grande demora um bocadinho).
    @State private var hits: [AppModel.SearchHit] = []
    @State private var searched = ""
    @State private var recent: [String] = UserDefaults.standard.stringArray(forKey: PhoneSearch.recentKey) ?? []

    private static let recentKey = "phone_recent_searches"

    var body: some View {
        let s = model.strings
        let written = query.trimmingCharacters(in: .whitespaces).count >= 2
        let now = nowMillis()
        VStack(alignment: .leading, spacing: 0) {
            Text(s.r("search")).font(.goat(size: 30, weight: .heavy)).padding(.horizontal, 18).padding(.top, 6).padding(.bottom, 10)
            if typed == nil {
                TextField(s.r("search_hint"), text: $query)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    .padding(14).background(pillFill, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(14), style: .continuous))
                    .padding(.horizontal, 12)
            }
            if written {
                HStack(spacing: 8) {
                    pill(s.r("all"), on: filter == 0) { filter = 0 }
                    pill(s.r("search_channels"), on: filter == 1) { filter = 1 }
                    pill(s.r("search_programmes"), on: filter == 2) { filter = 2 }
                }
                .padding(.horizontal, 18).padding(.top, 12)
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if !written {
                        if !recent.isEmpty {
                            caption(s.r("search_recent"))
                            FlowChips(items: recent) { q in
                                HStack(spacing: 6) {
                                    Image(systemName: "clock").font(.caption).foregroundStyle(Theme.textFaint)
                                    Text(q).font(.subheadline)
                                }
                                .padding(.horizontal, 12).padding(.vertical, 8).background(pillFill, in: Capsule())
                                .onTapGesture { query = q; typed?.wrappedValue = q }
                            }
                            .padding(.horizontal, 12)
                        }
                        let recents = Array(model.channels(in: SpecialCategory.recent).prefix(3))
                        if !recents.isEmpty {
                            caption(s.r("search_now"))
                            ForEach(recents) { ch in ChannelCard(channel: ch, group: model.groupFor(ch), epgFor: $epgFor) }
                                .padding(.horizontal, 6)
                        }
                        caption(s.r("groups"))
                        let groups = model.groups.filter { $0.id != SpecialCategory.recent && !model.isGroupLocked($0.id) }
                        let names = Dictionary(groups.map { ($0.id, $0.name) }, uniquingKeysWith: { first, _ in first })
                        FlowChips(items: groups.map(\.id)) { id in
                            Text(names[id] ?? "").font(.subheadline.weight(.semibold))
                                .padding(.horizontal, 14).padding(.vertical, 9)
                                .background(pillFill, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(12), style: .continuous))
                                .onTapGesture { onGroup(id) }
                        }
                        .padding(.horizontal, 12)
                    } else if hits.isEmpty {
                        if searched == query { Text(s.r("search_no_results")).foregroundStyle(Theme.textFaint).padding(16) }
                    } else {
                        let channels = hits.filter { $0.programme == nil }
                        let live = hits.filter { h in h.programme.map { $0.startMs <= now && $0.endMs > now } == true }
                        let later = hits.filter { h in h.programme.map { $0.startMs > now } == true }
                        let past = hits.filter { h in h.programme.map { $0.endMs <= now } == true }
                        if filter != 2, !channels.isEmpty {
                            caption(s.r("search_channels"))
                            ForEach(channels) { h in ChannelCard(channel: h.channel, group: model.groupFor(h.channel), epgFor: $epgFor) }
                                .padding(.horizontal, 6)
                                .simultaneousGesture(TapGesture().onEnded { remember() })
                        }
                        if filter != 1 {
                            if !live.isEmpty {
                                caption(s.r("search_now"))
                                ForEach(live) { h in
                                    let e = h.programme!
                                    result(h.channel, e.title, "\(h.channel.name) · \(hhmm(e.start)) – \(hhmm(e.end))", progress: Double(e.progress(now: now)), action: s.r("watch")) {
                                        remember()
                                        model.play(h.channel, from: model.groupFor(h.channel))
                                        played()
                                    }
                                }
                            }
                            if !later.isEmpty {
                                caption(s.r("search_later"))
                                ForEach(later) { h in
                                    let e = h.programme!
                                    result(h.channel, e.title, "\(phoneDayLabel(s, e.startMs)) \(hhmm(e.start)) · \(h.channel.name)", bell: model.hasReminder(h.channel, e)) {
                                        remember()
                                        model.toggleReminder(h.channel, e)
                                    }
                                }
                            }
                            if !past.isEmpty {
                                caption(s.r("search_past"))
                                ForEach(past) { h in
                                    let e = h.programme!
                                    result(h.channel, e.title, "\(phoneDayLabel(s, e.startMs)) \(hhmm(e.start)) · \(h.channel.name)", action: s.r("watch_again")) {
                                        remember()
                                        model.playCatchup(h.channel, e)
                                        played()
                                    }
                                }
                            }
                        }
                    }
                }
                .padding(.bottom, 12)
            }
            .shrinksMenu()
        }
        .foregroundStyle(Theme.text)
        .onChange(of: typed?.wrappedValue, initial: true) { _, text in if let text { query = text } }
        .task(id: "\(model.content?.playlist.id ?? "")|\(model.guideVersion)|\(query)") {
            let text = query
            let found = await model.search(text, withPast: true)
            guard !Task.isCancelled else { return }
            hits = found
            searched = text
        }
    }

    private func remember() {
        let q = query.trimmingCharacters(in: .whitespaces)
        guard q.count >= 2 else { return }
        recent = Array(([q] + recent.filter { $0.caseInsensitiveCompare(q) != .orderedSame }).prefix(6))
        UserDefaults.standard.set(recent, forKey: Self.recentKey)
    }

    private func caption(_ text: String) -> some View {
        Text(text.capitals).font(.caption.weight(.bold)).tracking(0.6).foregroundStyle(Theme.textFaint)
            .padding(.horizontal, 18).padding(.top, 18).padding(.bottom, 8)
    }

    private func pill(_ title: String, on: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(on ? Theme.onSolid : Theme.text)
                .padding(.horizontal, 14).padding(.vertical, 7)
                .background(on ? Theme.solid : pillFill, in: Capsule())
        }
        .buttonStyle(.plain)
    }

    private func result(_ channel: Channel, _ title: String, _ sub: String, progress: Double? = nil, action: String? = nil, bell: Bool? = nil, tap: @escaping () -> Void) -> some View {
        Button(action: tap) {
            HStack(spacing: 14) {
                if model.prefs.showLogos {
                    ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 56, height: 38))
                }
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.body.weight(.semibold)).lineLimit(1)
                    Text(sub).font(.goat(.footnote)).foregroundStyle(Theme.textFaint).lineLimit(1)
                    if let progress { ProgressBarLine(value: progress, tint: AnyShapeStyle(Theme.ink.opacity(0.34))).padding(.top, 5) }
                }
                Spacer(minLength: 0)
                if let action { Text(action).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.sky) }
                if let bell { Image(systemName: bell ? "bell.fill" : "bell").foregroundStyle(bell ? Theme.sky : Theme.textFaint) }
            }
            .padding(.horizontal, 16).padding(.vertical, 11)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .simultaneousGesture(LongPressGesture().onEnded { _ in epgFor = channel })
    }
}

/// Pastilhas que passam para a linha seguinte quando não cabem.
struct FlowChips<Content: View>: View {
    let items: [String]
    @ViewBuilder let content: (String) -> Content

    var body: some View {
        FlowLayout(spacing: 8) {
            ForEach(items, id: \.self) { content($0) }
        }
    }
}

struct FlowLayout: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(proposal.width ?? .infinity, subviews)
        return CGSize(width: proposal.width ?? rows.width, height: rows.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, line: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > bounds.minX, x + size.width > bounds.maxX {
                x = bounds.minX
                y += line + spacing
                line = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: .unspecified)
            x += size.width + spacing
            line = max(line, size.height)
        }
    }

    private func arrange(_ width: CGFloat, _ subviews: Subviews) -> (width: CGFloat, height: CGFloat) {
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, widest: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > 0, x + size.width > width {
                x = 0
                y += line + spacing
                line = 0
            }
            x += size.width + spacing
            widest = max(widest, x - spacing)
            line = max(line, size.height)
        }
        return (widest, y + line)
    }
}

// MARK: Favoritos

/// Favoritos em cartões (logótipo, o que está a dar e quanto já passou), com "Ordenar" para mudar a ordem com ↑ ↓.
struct PhoneFavorites: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    @Binding var epgFor: Channel?
    @State private var reordering = false

    var body: some View {
        let s = model.strings
        let channels = model.channels(in: SpecialCategory.favorites)
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .bottom) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(s.r("favorites")).font(.goat(size: 30, weight: .heavy))
                    Text(channelCount(s, channels.count)).font(.goat(.footnote)).foregroundStyle(Theme.textFaint)
                }
                Spacer()
                if channels.count > 1 {
                    Button(reordering ? s.r("done") : s.r("favorites_reorder")) { reordering.toggle() }
                        .font(.body.weight(.semibold)).foregroundStyle(Theme.sky)
                }
            }
            .padding(.horizontal, 18).padding(.top, 6)
            ScrollView {
                if reordering {
                    LazyVStack(spacing: 0) {
                        ForEach(channels) { ch in
                            HStack(spacing: 14) {
                                if model.prefs.showLogos {
                                    ChannelLogo(url: model.logo(for: ch), name: ch.name, size: CGSize(width: 56, height: 38))
                                }
                                Text(ch.name).font(.body.weight(.semibold)).lineLimit(1)
                                Spacer(minLength: 0)
                                Button { model.moveFavorite(ch, by: -1) } label: { Image(systemName: "chevron.up").frame(width: 40, height: 40) }
                                Button { model.moveFavorite(ch, by: 1) } label: { Image(systemName: "chevron.down").frame(width: 40, height: 40) }
                            }
                            .foregroundStyle(Theme.textDim)
                            .padding(.horizontal, 16).padding(.vertical, 6)
                        }
                    }
                    .padding(.top, 12)
                } else {
                    // No iPad cabem mais do que dois por linha.
                    LazyVGrid(columns: UIDevice.current.userInterfaceIdiom == .pad ? [GridItem(.adaptive(minimum: 190), spacing: 12)]
                                  : [GridItem(.flexible(), spacing: 10), GridItem(.flexible())], spacing: 10) {
                        ForEach(channels) { ch in card(ch) }
                    }
                    .padding(.horizontal, 18).padding(.top, 14)
                    HStack(spacing: 12) {
                        Image(systemName: "star").foregroundStyle(Theme.textDim)
                        Text(s.r("favorites_hint")).font(.subheadline).foregroundStyle(Theme.textFaint)
                        Spacer(minLength: 0)
                    }
                    .padding(14)
                    .overlay(RoundedRectangle(cornerRadius: TouchCorners.rest.own(14), style: .continuous).strokeBorder(Theme.ink.opacity(0.12)))
                    .padding(.horizontal, 18).padding(.top, 18)
                }
            }
            .shrinksMenu()
        }
        .foregroundStyle(Theme.text)
    }

    private func card(_ channel: Channel) -> some View {
        FavoriteCard(channel: channel, epgFor: $epgFor)
    }
}

/// Um favorito na página deles: o logótipo e, por baixo, o canal e o que está a dar.
private struct FavoriteCard: View {
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var rows
    @Environment(\.played) private var played
    let channel: Channel
    @Binding var epgFor: Channel?
    @State private var spot = RowSpot()

    var body: some View {
        let entry = model.nowNext(for: channel).now
        let playing = model.current?.key == channel.key
        Button {
            rows.tap {
                model.play(channel, from: SpecialCategory.favorites)
                played()
            }
        } label: {
            VStack(alignment: .leading, spacing: 0) {
                ZStack(alignment: .topTrailing) {
                    RadialGradient(colors: [Theme.sky.opacity(playing ? 0.35 : 0.16), .clear], center: .topLeading, startRadius: 0, endRadius: 160)
                    // Com os logos desligados, só as iniciais (um buraco ficava mal no cartão).
                    ChannelLogo(url: model.prefs.showLogos ? model.logo(for: channel) : nil, name: channel.name, size: CGSize(width: 58, height: 38), plate: LogoPlate(72, 48, TouchCorners.rest.own(10)))
                        .frame(width: 72, height: 48)
                        .background(Theme.logoTile, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(10), style: .continuous))
                        .holdRing(spot, round: TouchCorners.rest.own(10), color: Theme.text)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    Image(systemName: "star.fill").font(.caption).foregroundStyle(Theme.hex(0xF5C04A)).padding(10)
                }
                .frame(height: 92)
                words(entry, playing: playing, ink: nil).rowSpot(spot, round: TouchCorners.rest.own(16))
            }
            .background(cardFill, in: RoundedRectangle(cornerRadius: TouchCorners.rest.own(16), style: .continuous))
            .clipShape(RoundedRectangle(cornerRadius: TouchCorners.rest.own(16), style: .continuous))
        }
        .buttonStyle(.plain)
        .channelMenu(channel, SpecialCategory.favorites, from: spot, epgFor: $epgFor) { words(entry, playing: false, ink: $0) }
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }

    /// O canal e o programa: é daqui que sai o menu, e ficam no cimo dele. [ink]: lá, numa cor.
    private func words(_ entry: EpgEntry?, playing: Bool, ink: Color?) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(channel.name).font(.goat(size: 15, weight: .bold)).foregroundStyle(ink ?? (playing ? Theme.sky : Theme.text)).lineLimit(1)
            Text(entry?.title ?? " ").font(.goat(.footnote)).foregroundStyle(ink?.opacity(0.62) ?? Theme.textFaint).lineLimit(1)
            ProgressBarLine(value: entry.map { Double($0.progress(now: nowMillis())) } ?? 0, tint: AnyShapeStyle(Theme.accent(model.prefs.accent))).padding(.top, 6)
        }
        .padding(.horizontal, 12).padding(.top, 10).padding(.bottom, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension Strings {
    /// "Juntar lista" sem o "+" com que o texto do Android começa (aqui há um ícone ao lado).
    var addPlaylist: String { r("add_playlist").trimmingCharacters(in: CharacterSet(charactersIn: "+ ")) }
}
