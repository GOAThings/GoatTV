import GoatCore
import SwiftUI

/// O canal em grande no iPad: por baixo do vídeo o programa, os botões e o que vem a seguir; ao lado (ou, ao alto, por
/// baixo disto tudo) a lista dos canais. O vídeo é do PadMain, que o põe no espaço vazio daqui.
struct PadWatch: View {
    let frame: PadFrame
    @Binding var focus: Int?
    @Binding var epgFor: Channel?
    let onOption: (PlayerOption) -> Void
    let onAdd: () -> Void

    var body: some View {
        let gap = Color.clear.frame(height: frame.video.height)
        if frame.beside {
            HStack(spacing: 0) {
                VStack(spacing: 0) {
                    gap
                    ScrollView { now.padding(.top, 20).padding(.bottom, 24) }
                }
                .frame(width: frame.video.width)
                channels
            }
        } else {
            VStack(spacing: 0) {
                gap
                now.padding(.top, 16).padding(.bottom, 18)
                channels
            }
        }
    }

    private var now: some View {
        PadNow(focus: $focus, epgFor: $epgFor, roomy: frame.beside, onOption: onOption, onAdd: onAdd)
            .padding(.horizontal, 24)
    }

    private var channels: some View {
        PadChannels(focus: $focus, epgFor: $epgFor)
            .background(PadTheme.side.ignoresSafeArea(edges: [.bottom, .trailing]))
            .overlay(alignment: frame.beside ? .leading : .top) {
                Rectangle().fill(PadTheme.line).frame(width: frame.beside ? 1 : nil, height: frame.beside ? nil : 1)
            }
    }
}

/// O que está a dar no canal que se ouve (o principal, ou um dos extra).
private struct PadNow: View {
    @Environment(AppModel.self) private var model
    @Binding var focus: Int?
    @Binding var epgFor: Channel?
    /// Deitado há mais espaço para a descrição.
    let roomy: Bool
    let onOption: (PlayerOption) -> Void
    let onAdd: () -> Void
    /// Com vários canais: o que se ouve na imagem grande, ou todos iguais (ver VideoPane).
    @AppStorage("pad_multi_big") private var multiBig = false
    @State private var changing: Int?

    var body: some View {
        if let slot = focus.flatMap({ e in model.extras.firstIndex { $0.engine == e } }) {
            extra(model.extras[slot], slot)
        } else if let channel = model.current {
            main(channel)
                .task(id: channel.key) { model.requestShortEpg(channel) }
        }
    }

    private func main(_ channel: Channel) -> some View {
        let s = model.strings
        return TimelineView(.periodic(from: .now, by: 30)) { context in
            let now = Int64(context.date.timeIntervalSince1970 * 1000)
            let list = model.programmes(for: channel)
            let live = list.first { $0.isOn(at: now) }
            let shown = model.catchup.map { c in
                list.first { $0.startMs == c.startMs } ?? EpgEntry(title: c.title, startMs: c.startMs, endMs: c.endMs)
            } ?? live
            let later = model.catchup == nil ? Array(list.filter { $0.startMs >= (live?.endMs ?? now) }.prefix(3)) : []
            VStack(alignment: .leading, spacing: 0) {
                heading(channel, shown, now: now, behind: model.catchup != nil)
                if let text = shown?.info?.summary {
                    Text(text).font(.goat(size: 15)).foregroundStyle(Theme.textDim).lineSpacing(2).lineLimit(roomy ? 3 : 2).padding(.top, 12)
                }
                buttons(channel).padding(.top, 16)
                if !later.isEmpty {
                    Text(s.r("search_later").capitals).font(.goat(size: 12, weight: .bold)).tracking(0.8).foregroundStyle(Theme.textFaint)
                        .padding(.top, 20).padding(.bottom, 9)
                    HStack(spacing: 10) {
                        ForEach(later, id: \.startMs) { e in laterCard(channel, e) }
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    /// Um canal extra: só o guia da lista aberta se conhece.
    private func extra(_ view: AppModel.SecondView, _ slot: Int) -> some View {
        let s = model.strings
        let known = view.content.playlist.id == model.content?.playlist.id
        return TimelineView(.periodic(from: .now, by: 30)) { context in
            let now = Int64(context.date.timeIntervalSince1970 * 1000)
            let live = known ? model.programmes(for: view.channel).first { $0.isOn(at: now) } : nil
            VStack(alignment: .leading, spacing: 0) {
                heading(view.channel, live, now: now, behind: false)
                if let text = live?.info?.summary {
                    Text(text).font(.goat(size: 15)).foregroundStyle(Theme.textDim).lineSpacing(2).lineLimit(roomy ? 3 : 2).padding(.top, 12)
                }
                FlowLayout(spacing: 8) {
                    if known {
                        let favorite = model.isFavorite(view.channel)
                        pill(favorite ? "star.fill" : "star", s.r("favorite"), tint: favorite ? Theme.hex(0xF5C04A) : nil) { model.toggleFavorite(view.channel) }
                    }
                    pill("music.note", s.r("audio")) { onOption(.audio) }
                    pill("captions.bubble", s.r("subtitles")) { onOption(.subtitles) }
                    if model.extras.count < AppModel.maxExtras { pill("plus", s.r("add_channel"), action: onAdd) }
                    layoutPill
                    pill("xmark", s.r("close_this_channel")) { model.closeExtra(slot) }
                    // A lista ao lado muda-o por um da mesma lista; aqui também por um de outra.
                    Menu {
                        Button { changing = slot } label: { Label(s.r("change_this_channel"), systemImage: "rectangle.2.swap") }
                    } label: { moreLabel }
                        .buttonStyle(.plain)
                }
                .padding(.top, 16)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .sheet(isPresented: Binding(get: { changing != nil }, set: { if !$0 { changing = nil } })) {
            PhoneSecondPicker(slot: changing) { content, channel, group in
                model.openExtra(content, channel, groupId: group, slot: changing)
                changing = nil
            } onClose: { changing = nil }
        }
    }

    private var layoutPill: some View {
        Button { multiBig.toggle() } label: {
            Image(systemName: multiBig ? "rectangle.split.2x2" : "rectangle.bottomthird.inset.filled").font(.system(size: 16, weight: .semibold))
                .frame(width: 46, height: 40)
                .background(PadTheme.pill, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(model.strings.r("split_screen"))
    }

    private var moreLabel: some View {
        Image(systemName: "ellipsis").font(.system(size: 16, weight: .bold)).foregroundStyle(Theme.text)
            .frame(width: 46, height: 40)
            .background(PadTheme.pill, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .contentShape(Rectangle())
    }

    private func heading(_ channel: Channel, _ entry: EpgEntry?, now: Int64, behind: Bool) -> some View {
        let s = model.strings
        let number = model.prefs.showNumbers ? "\(channel.num)  " : ""
        var line = entry == nil ? s.r("no_guide_info") : number + channel.name
        if let entry {
            line += " · \(hhmm(entry.start)) – \(hhmm(entry.end))"
            if !behind { line += " · " + s.r("minutes_left", "\(max(0, (entry.endMs - now + 59_999) / 60_000))") }
            if let info = entry.info?.line { line += " · " + info }
        }
        return HStack(spacing: 16) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 80, height: 54))
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(entry?.title ?? channel.name).font(.goat(size: 25, weight: .heavy)).lineLimit(1).minimumScaleFactor(0.75)
                Text(line).font(.goat(size: 14.5)).foregroundStyle(Theme.textDim).lineLimit(1)
            }
        }
    }

    /// Os mais usados à vista; os outros no botão dos três pontos.
    private func buttons(_ channel: Channel) -> some View {
        let s = model.strings
        let ts = model.player.timeshift
        let live = model.catchup == nil && !ts.shifted
        let favorite = model.isFavorite(channel)
        let shown = PlayerOption.shown(model)
        return FlowLayout(spacing: 8) {
            if !live {
                pill("forward.end.fill", s.r("player_go_live") + (model.catchup == nil ? "  \(behindLabel(ts.behindMs))" : "")) {
                    if model.catchup != nil { model.exitCatchup() } else { model.player.timeshiftGoLive() }
                }
                pill("gauge.with.dots.needle.67percent", "\(s.r("playback_speed")) \(speedLabel(model.player.speed))") {
                    model.player.speed = PlaybackSpeed.next(model.player.speed)
                }
            }
            pill(favorite ? "star.fill" : "star", s.r("favorite"), tint: favorite ? Theme.hex(0xF5C04A) : nil) { model.toggleFavorite(channel) }
            // Gravar o programa a dar (do anel da pausa do direto), ou parar a gravação deste canal.
            if model.catchup == nil {
                if model.recordingOf(channel) != nil {
                    pill("stop.circle.fill", s.r("stop_recording"), tint: .red) { model.stopRecording(channel) }
                } else {
                    pill("record.circle", s.r("record")) { model.recordNow(channel) }
                }
            }
            pill("music.note", s.r("audio")) { onOption(.audio) }
            pill("captions.bubble", s.r("subtitles")) { onOption(.subtitles) }
            if model.extras.count < AppModel.maxExtras { pill(model.extras.isEmpty ? "rectangle.split.2x2" : "plus", s.r("add_channel"), action: onAdd) }
            if !model.extras.isEmpty { layoutPill }
            // Com o temporizador ligado, o botão diz quanto falta; desligado, está nos três pontos.
            if let at = model.sleepAt {
                pill("moon.fill", "\(Int(at.timeIntervalSinceNow / 60) + 1) min", tint: Theme.sky) { onOption(.sleep) }
            }
            Menu {
                Button { epgFor = channel } label: { Label(s.t("TV guide", "Guia TV"), systemImage: "calendar") }
                ForEach(shown.filter { $0 != .audio && $0 != .subtitles }) { o in
                    Button { onOption(o) } label: { Label(o.title(model), systemImage: o.symbol) }
                }
                if !model.isRadio {
                    Button { PhonePicture.save(model, channel: channel) } label: { Label(s.r("save_picture"), systemImage: "camera") }
                }
                if let pip = model.player.pictureInPicture {
                    Button { pip.startPictureInPicture() } label: { Label(s.r("picture_in_picture"), systemImage: "pip.enter") }
                }
                // Com um PIN definido: este canal passa a pedi-lo ao abrir. Tirar o bloqueio pede o PIN.
                if model.prefs.pinHash != nil {
                    let locked = model.isChannelLockedSetting(channel)
                    Button {
                        if locked { model.askToRemoveLock(channel) } else { model.toggleChannelLock(channel) }
                    } label: { Label(s.r("lock_channel"), systemImage: locked ? "lock.fill" : "lock") }
                }
            } label: { moreLabel }
                .buttonStyle(.plain)
        }
    }

    private func laterCard(_ channel: Channel, _ e: EpgEntry) -> some View {
        let reminded = model.hasReminder(channel, e)
        return Button { model.toggleReminder(channel, e) } label: {
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(hhmm(e.start)).font(.goat(size: 12.5, weight: .semibold)).foregroundStyle(Theme.textFaint)
                    Text(e.title).font(.goat(size: 15, weight: .semibold)).lineLimit(1)
                }
                Spacer(minLength: 0)
                Image(systemName: reminded ? "bell.fill" : "bell").font(.system(size: 15)).foregroundStyle(reminded ? Theme.sky : Theme.textFaint)
            }
            .padding(.horizontal, 14).frame(height: 60).frame(maxWidth: .infinity)
            .background(PadTheme.card, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(hhmm(e.start)) \(e.title), \(model.strings.r("set_reminder"))")
    }

    private func pill(_ symbol: String, _ title: String, tint: Color? = nil, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Image(systemName: symbol).font(.system(size: 14, weight: .semibold)).foregroundStyle(tint ?? Theme.text)
                Text(title).font(.goat(size: 14.5, weight: .semibold)).lineLimit(1)
            }
            .padding(.horizontal, 14).frame(height: 40)
            .background(PadTheme.pill, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

// MARK: A lista ao lado

/// Os canais de um grupo ao lado do vídeo. Tocar muda o canal que se ouve (com vários no ecrã, o que tem a moldura).
private struct PadChannels: View {
    @Environment(AppModel.self) private var model
    @Environment(\.played) private var played
    @Binding var focus: Int?
    @Binding var epgFor: Channel?
    @State private var group: String?
    @State private var pickingGroup = false
    @State private var searching = false
    @State private var query = ""
    @State private var found: [Channel]?
    @State private var pinFor: ChannelGroup?
    @State private var pin = ""
    @FocusState private var typing: Bool

    /// O grupo pode não estar à vista (ex.: "Todos" escondido): fica o do canal a dar, ou o primeiro.
    private var shown: String {
        let groups = model.groups
        let wanted = group ?? model.groupId
        if groups.contains(where: { $0.id == wanted }) { return wanted }
        return groups.first { $0.id == model.current?.categoryId }?.id ?? groups.first { !model.isGroupLocked($0.id) }?.id ?? wanted
    }

    private var focused: AppModel.SecondView? { focus.flatMap { e in model.extras.first { $0.engine == e } } }

    private func pick(_ channel: Channel) {
        let from = found == nil ? shown : model.groupFor(channel)
        if let focus, let slot = model.extras.firstIndex(where: { $0.engine == focus }), let content = model.content {
            model.openExtra(content, channel, groupId: from, slot: slot)
        } else {
            model.play(channel, from: from)
        }
        typing = false
    }

    var body: some View {
        let s = model.strings
        let id = shown
        let channels = found ?? model.channels(in: id)
        let playing = focused?.channel.key ?? model.current?.key
        VStack(spacing: 0) {
            header(id)
            if channels.isEmpty {
                Text(s.r(found == nil ? "no_channels_in_group" : "search_no_results")).font(.goat(size: 15)).foregroundStyle(Theme.textFaint)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(spacing: 2) {
                            ForEach(channels) { channel in
                                PadChannelRow(channel: channel, group: id, on: channel.key == playing, epgFor: $epgFor) { pick(channel) }
                            }
                        }
                        .padding(.horizontal, 10).padding(.bottom, 16)
                    }
                    .scrollDismissesKeyboard(.immediately)
                    // O canal a dar fica à vista ao abrir e ao mudar de grupo.
                    .onAppear { show(playing, in: channels, proxy) }
                    .onChange(of: id) { show(playing, in: model.channels(in: id), proxy) }
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .task(id: query) {
            let text = query.trimmingCharacters(in: .whitespaces)
            guard text.count >= 2 else { return found = nil }
            // Fora da thread principal: numa lista grande são dezenas de milhares de canais.
            let all = model.channels(in: SpecialCategory.all)
            let hits = await Task.detached(priority: .userInitiated) {
                Array(all.lazy.filter { $0.name.localizedCaseInsensitiveContains(text) }.prefix(200))
            }.value
            if !Task.isCancelled { found = hits }
        }
        .alert(s.r("enter_pin"), isPresented: Binding(get: { pinFor != nil }, set: { if !$0 { pinFor = nil } })) {
            SecureField("PIN", text: $pin).keyboardType(.numberPad)
            Button("OK") {
                if let g = pinFor {
                    if model.unlockGroup(g.id, pin: pin) { group = g.id } else { model.showToast(model.pinRejected()) }
                }
                pin = ""
            }
            Button(s.r("cancel"), role: .cancel) { pin = "" }
        }
    }

    private func show(_ key: String?, in channels: [Channel], _ proxy: ScrollViewProxy) {
        guard let channel = channels.first(where: { $0.key == key }) else { return }
        proxy.scrollTo(channel.id, anchor: .center)
    }

    private func header(_ id: String) -> some View {
        let s = model.strings
        return HStack(spacing: 10) {
            if searching {
                Image(systemName: "magnifyingglass").font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.textFaint)
                TextField(s.r("search_channels"), text: $query)
                    .font(.goat(size: 16)).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .focused($typing)
                    .submitLabel(.done)
                    .onAppear { typing = true }
                Button {
                    (searching, query, found) = (false, "", nil)
                } label: { Image(systemName: "xmark").font(.system(size: 15, weight: .semibold)).frame(width: 40, height: 40).contentShape(Rectangle()) }
                    .buttonStyle(.plain)
                    .accessibilityLabel(s.r("close"))
            } else {
                Button { pickingGroup = true } label: {
                    HStack(spacing: 7) {
                        Text(model.groups.first { $0.id == id }?.name ?? "").font(.goat(size: 19, weight: .bold)).lineLimit(1)
                        Image(systemName: "chevron.down").font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.textFaint)
                    }
                    .frame(height: 40).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .popover(isPresented: $pickingGroup) {
                    PadGroupPicker(selected: id) { g in
                        pickingGroup = false
                        if model.isGroupLocked(g.id) { pinFor = g } else { group = g.id }
                    }
                }
                Spacer(minLength: 0)
                Button { searching = true } label: {
                    Image(systemName: "magnifyingglass").font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.textDim)
                        .frame(width: 40, height: 40).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(s.r("search"))
            }
        }
        .padding(.leading, 20).padding(.trailing, 10).padding(.top, 10).padding(.bottom, 6)
    }
}

struct PadChannelRow: View {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let group: String
    let on: Bool
    @Binding var epgFor: Channel?
    let action: () -> Void

    var body: some View {
        let now = nowMs()
        let entry = model.prefs.epgInList ? model.nowNext(for: channel).now : nil
        Button(action: action) {
            HStack(spacing: 14) {
                if model.prefs.showLogos {
                    ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 58, height: 40))
                }
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(channel.name).font(.goat(size: 16, weight: .semibold)).lineLimit(1)
                        Spacer(minLength: 0)
                        // Canal com PIN: o cadeado diz que vai pedir o PIN antes de abrir.
                        if model.hasPadlock(channel) { Image(systemName: "lock.fill").font(.system(size: 11)).foregroundStyle(Theme.textFaint) }
                        if model.prefs.showNumbers {
                            Text(verbatim: "\(channel.num)").font(.goat(size: 12.5)).monospacedDigit().foregroundStyle(Theme.textFaint.opacity(0.7))
                        }
                    }
                    if let entry {
                        Text(entry.title).font(.goat(size: 13.5)).foregroundStyle(Theme.textFaint).lineLimit(1)
                        ProgressBarLine(value: Double(entry.progress(now: now)),
                                        tint: on ? AnyShapeStyle(Theme.accent(model.prefs.accent)) : AnyShapeStyle(Color.white.opacity(0.55)), height: 3)
                            .padding(.top, 5)
                    }
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 8)
            .frame(minHeight: 58)
            .background(on ? PadTheme.raised : .clear, in: RoundedRectangle(cornerRadius: 13, style: .continuous))
            // O fundo da lista: a linha levanta-se com ele ao manter o dedo.
            .background(PadTheme.side, in: RoundedRectangle(cornerRadius: 13, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contentShape(.contextMenuPreview, RoundedRectangle(cornerRadius: 13, style: .continuous))
        .contextMenu { PadChannelMenu(channel: channel, group: group, epgFor: $epgFor) }
        .task(id: channel.key) { model.requestShortEpg(channel) }
    }
}

/// Os grupos num balão, com procura quando são muitos.
struct PadGroupPicker: View {
    @Environment(AppModel.self) private var model
    let selected: String
    let onPick: (ChannelGroup) -> Void
    @State private var query = ""

    var body: some View {
        let s = model.strings
        let all = model.groups
        let text = query.trimmingCharacters(in: .whitespaces)
        let groups = text.isEmpty ? all : all.filter { $0.name.localizedCaseInsensitiveContains(text) }
        VStack(spacing: 0) {
            if all.count > 12 {
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Theme.textFaint)
                    TextField(s.r("search"), text: $query).textInputAutocapitalization(.never).autocorrectionDisabled()
                }
                .font(.goat(size: 16))
                .padding(.horizontal, 12).frame(height: 42)
                .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .padding(.horizontal, 12).padding(.top, 14).padding(.bottom, 6)
            }
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 1) {
                        ForEach(groups, id: \.id) { g in
                            Button { onPick(g) } label: {
                                HStack(spacing: 10) {
                                    Text(g.name).font(.goat(size: 16, weight: .semibold)).lineLimit(1)
                                    Spacer(minLength: 0)
                                    if model.isGroupLocked(g.id) { Image(systemName: "lock.fill").font(.footnote).foregroundStyle(Theme.textFaint) }
                                    if g.id == selected { Image(systemName: "checkmark").font(.footnote.weight(.bold)).foregroundStyle(Theme.sky) }
                                }
                                .foregroundStyle(g.id == selected ? Theme.sky : Theme.text)
                                .padding(.horizontal, 14).frame(height: 44)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .id(g.id)
                        }
                    }
                    .padding(8)
                }
                .onAppear { proxy.scrollTo(selected, anchor: .center) }
            }
        }
        .frame(width: 320, height: min(540, CGFloat(all.count) * 45 + (all.count > 12 ? 78 : 16)))
        .presentationCompactAdaptation(.popover)
    }
}
