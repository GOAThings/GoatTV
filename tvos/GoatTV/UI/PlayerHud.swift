import GoatCore
import SwiftUI
import UIKit

/// O que muda o nome, o ícone ou o valor dos botões do HUD (como o HudLook do Android).
struct HudLook {
    let paused: Bool
    /// Este canal está a gravar: o botão pára.
    let recording: Bool
    let favorite: Bool
    /// A proporção deste canal (Prefs.Aspect).
    let aspect: String
    let split: Bool
    /// Modo TV Pro: em vez do canal de reserva, as fontes.
    let pro: Bool
    /// Quando o temporizador desliga, ou nil.
    let sleepAt: Date?

    func label(_ button: HudButton, _ s: Strings) -> String {
        switch button {
        case .pause: return paused ? HudLook.sentence(s.r("resume"), s) : s.r("pause_live")
        case .startOver: return s.r("start_over")
        case .goLive: return s.r("player_go_live")
        case .channels: return s.r("search_channels")
        case .guide: return s.r("tv_guide")
        case .record: return recording ? s.r("stop_recording") : s.r("record")
        case .audio: return s.r("audio")
        case .subtitles: return s.r("subtitles")
        case .more: return s.r("more")
        case .favorite: return favorite ? s.removeFavorite : s.addFavorite
        case .search: return s.r("search")
        case .recordings: return s.r("recordings")
        case .secondChannel: return s.r("second_channel")
        case .swap: return s.r("swap_channels")
        case .layout: return split ? s.r("picture_in_picture") : s.r("split_screen")
        case .addChannel: return s.r("add_channel")
        case .changeChannel: return s.r("change_this_channel")
        case .closeChannel: return s.r("close_this_channel")
        case .pictureFit: return s.r("aspect")
        case .backup: return pro ? s.r("pro_sources") : s.r("backup_channel")
        case .guideChannel: return s.r("epg_guide_channel")
        case .sleep: return s.r("sleep_timer")
        case .savePicture: return s.r("save_picture")
        case .settings: return s.r("settings")
        }
    }

    /// "continuar" → "Continuar".
    private static func sentence(_ text: String, _ s: Strings) -> String {
        text.prefix(1).uppercased(with: s.locale) + text.dropFirst()
    }

    /// O que está escolhido, à direita da linha no "Mais".
    func value(_ button: HudButton, _ s: Strings) -> String? {
        switch button {
        case .pictureFit: return SideActions.valueName(SideActions.aspect, aspect, s)
        case .sleep: return sleepAt.map { s.r("minutes", "\(Int($0.timeIntervalSinceNow / 60) + 1)") }
        default: return nil
        }
    }

    func icon(_ button: HudButton) -> String {
        switch button {
        case .pause: return paused ? "play.fill" : "pause.fill"
        case .startOver: return "arrow.counterclockwise"
        case .goLive: return "forward.end.fill"
        case .channels: return "list.bullet"
        case .guide: return "calendar"
        case .record: return recording ? "stop.fill" : "record.circle"
        case .audio: return "music.note"
        case .subtitles: return "captions.bubble"
        case .more: return "ellipsis"
        case .favorite: return favorite ? "star.fill" : "star"
        case .search: return "magnifyingglass"
        case .recordings: return "film.stack"
        case .secondChannel: return "rectangle.inset.topright.filled"
        case .swap: return "arrow.left.arrow.right"
        case .layout: return split ? "rectangle.inset.topright.filled" : "rectangle.split.2x2"
        case .addChannel: return "plus.rectangle.on.rectangle"
        case .changeChannel: return "rectangle.2.swap"
        case .closeChannel: return "xmark"
        case .pictureFit: return "aspectratio"
        case .backup: return "arrow.left.arrow.right.circle"
        case .guideChannel: return "list.bullet.rectangle.portrait"
        case .sleep: return "moon.zzz.fill"
        case .savePicture: return "camera"
        case .settings: return "gearshape.fill"
        }
    }
}

/// O HUD (OK no vídeo), igual ao do Android: o vídeo escurece em baixo e, por cima, ficam o canal (logótipo, número e nome), o
/// programa, os dados da stream e o que vem a seguir, a linha do programa e uma só barra de botões que cabe sempre (HudRules).
/// ↓ abre por baixo a fila dos canais do grupo ([cards]), e o resto sobe para lhe dar lugar.
struct PlayerHud: View {
    typealias Focus = PlayerScreen.Focus

    @Environment(AppModel.self) private var model
    let channel: Channel
    let now: Int64
    /// Onde vai o catch-up (nil em direto).
    let catchupPosition: Int64?
    /// Quanto se está atrás do direto.
    let behindMs: Int64
    let buttons: [HudButton]
    let look: HudLook
    /// Os canais da fila; nil fechada.
    let cards: [Channel]?
    let focus: FocusState<Focus?>.Binding
    let action: (HudButton) -> Void
    let onPick: (Channel) -> Void
    let onCardsUp: () -> Void

    /// O programa que se está a ver: o do catch-up, ou o do guia à hora do que está no ecrã (atrás do direto é mais cedo).
    private struct Shown {
        var title: String?
        /// "01:30 – 03:30 · 69 min"; sem programa, que não há guia (ou que não diz nada a esta hora).
        var times = ""
        var progress: Double?
        var next: EpgEntry?
    }

    private func shown(_ s: Strings) -> Shown {
        if let catchup = model.catchup {
            let position = catchupPosition ?? 0
            let part = Double(position) / Double(max(1, catchup.durationMs))
            return Shown(title: catchup.title, times: times(catchup.startMs, catchup.endMs, left: catchup.durationMs - position, s),
                         progress: min(1, max(0, part)))
        }
        let programmes = model.programmes(for: channel)
        let seen = now - behindMs
        let next = { (after: Int64) in programmes.first { $0.startMs >= after } }
        guard let live = Guide.nowNext(programmes, now: seen).now ?? Guide.nowNext(programmes, now: now).now else {
            return Shown(times: s.r(programmes.isEmpty ? "no_guide" : "no_guide_info"), next: next(now))
        }
        let at = max(seen, live.startMs)
        return Shown(title: live.title, times: times(live.startMs, live.endMs, left: live.endMs - at, s), progress: live.progress(now: at),
                     next: next(live.endMs))
    }

    private func times(_ start: Int64, _ end: Int64, left: Int64, _ s: Strings) -> String {
        func time(_ ms: Int64) -> String { hhmm(Date(timeIntervalSince1970: Double(ms) / 1000)) }
        return "\(time(start)) – \(time(end)) · " + s.r("minutes_left", "\(max(0, (left + 59_999) / 60_000))")
    }

    var body: some View {
        let _ = model.guideVersion
        let s = model.strings
        let on = shown(s)
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                head(model.catchup?.channel ?? channel, on, s)
                bar(on.progress)
                    .padding(.top, 26)
                    .padding(.bottom, 18)
                HudBar(buttons: buttons, look: look, focus: focus, action: action)
                    // Com a fila aberta, a barra apaga-se um pouco e o foco não pára nela.
                    .opacity(cards == nil ? 1 : 0.62)
                    .disabled(cards != nil)
            }
            .padding(.horizontal, 96)
            if let cards {
                HudChannels(channels: cards, playing: channel, now: now, focus: focus, onPick: onPick, onUp: onCardsUp)
                    .padding(.top, 34)
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
            }
        }
        .padding(.top, 300)
        .padding(.bottom, 54)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            // Começa devagar, para não se ver onde acaba.
            LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black.opacity(0.08), location: 0.15),
                                   .init(color: .black.opacity(0.38), location: 0.35), .init(color: .black.opacity(0.66), location: 0.55),
                                   .init(color: .black.opacity(0.82), location: 0.75), .init(color: .black.opacity(0.9), location: 1)],
                           startPoint: .top, endPoint: .bottom)
        )
    }

    /// O canal em grande, com o programa por baixo; à direita, três linhas curtas: a stream, a hora do seguinte e o nome dele.
    private func head(_ channel: Channel, _ shown: Shown, _ s: Strings) -> some View {
        HStack(alignment: .bottom, spacing: 48) {
            if model.prefs.showLogos {
                ChannelLogo(url: model.logo(for: channel), name: channel.name, size: CGSize(width: 224, height: 124), shadow: true)
            }
            VStack(alignment: .leading, spacing: 10) {
                name(channel)
                HStack(alignment: .firstTextBaseline, spacing: 28) {
                    if let title = shown.title { Text(title).font(.goat(size: 32, weight: .semibold)).lineLimit(1) }
                    Text(shown.times)
                        .font(.goat(size: 26).monospacedDigit())
                        .foregroundStyle(Theme.textDim)
                        .lineLimit(1)
                        .fixedSize()
                }
            }
            .hudShadow()
            Spacer(minLength: 0)
            // Só o que precisa: o resto é do título do programa.
            UpTo(width: 520) { aside(shown.next, s) }
        }
    }

    private func aside(_ next: EpgEntry?, _ s: Strings) -> some View {
        let stream = streamLine(s)
        return VStack(alignment: .trailing, spacing: 4) {
            if !stream.isEmpty { Text(stream).foregroundStyle(Theme.textFaint) }
            if let next {
                Text(s.r("next_at", hhmm(next.start))).foregroundStyle(Theme.textDim).padding(.top, 8)
                Text(next.title).font(.goat(size: 28, weight: .semibold)).foregroundStyle(Theme.text)
            }
        }
        .font(.goat(size: 24).monospacedDigit())
        .lineLimit(1)
        .hudShadow()
    }

    /// O número (apagado) e o nome do canal, em grande, com ★ se for favorito.
    private func name(_ channel: Channel) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 20) {
            // Uma gravação de um canal que já não existe não tem número.
            if model.prefs.showNumbers, channel.num > 0 {
                Text(verbatim: "\(channel.num)").font(.goat(size: 56, weight: .medium).monospacedDigit()).foregroundStyle(Color.white.opacity(0.55))
            }
            Text(model.isFavorite(channel) ? "\(channel.name)  ★" : channel.name).font(.goat(size: 56, weight: .bold))
        }
        .lineLimit(1)
    }

    private func streamLine(_ s: Strings) -> String {
        let h = model.player.hudStream
        let sound: String?
        switch h.audioChannels {
        case ...0: sound = nil
        case 1: sound = s.r("audio_label_mono")
        case 2: sound = s.r("stereo")
        case 6: sound = "5.1"
        case 8: sound = "7.1"
        default: sound = s.r("channels_audio", "\(h.audioChannels)")
        }
        return HudRules.streamLine(height: h.height, fps: h.fps, sound: sound, hdr: h.hdr)
    }

    /// A linha do programa: com que pausar recebe o foco (↑ dos botões) e OK pausa.
    @ViewBuilder
    private func bar(_ value: Double?) -> some View {
        if buttons.contains(.pause) {
            Button { action(.pause) } label: { EmptyView() }
                .buttonStyle(ProgressButtonStyle(value: value))
                .focused(focus, equals: .hudLine)
                .accessibilityIdentifier("hud:bar")
                .disabled(cards != nil)
        } else {
            WideProgress(value: value)
        }
    }
}


/// A barra dos botões do HUD, da largura toda: cabem sempre. Os nomes que não couberem ficam só com o ícone, e mostram-se
/// enquanto o botão tem o foco (HudRules.fit). ↓ abre a fila dos canais.
private struct HudBar: View {
    @Environment(AppModel.self) private var model
    let buttons: [HudButton]
    let look: HudLook
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    let action: (HudButton) -> Void

    /// Entre as margens do ecrã, sem a folga da barra.
    private static let width: Double = 1920 - 2 * 96 - 2 * 10

    var body: some View {
        let labels = buttons.map { look.label($0, model.strings) }
        let fit = HudRules.fit(buttons, names: labels.map { HudChip.nameWidth($0) }, icon: Double(HudChip.iconWidth), width: Self.width,
                               roomy: 54, tight: 34)
        HStack(spacing: 0) {
            ForEach(Array(buttons.enumerated()), id: \.element) { i, button in
                if i > 0 { Spacer(minLength: 0) }
                Button { action(button) } label: {
                    HudChip(icon: look.icon(button), name: labels[i], named: i < fit.named.count ? fit.named[i] : true)
                }
                .buttonStyle(fit.tight ? HudChipStyle(leading: 16, trailing: 18) : HudChipStyle(leading: 24, trailing: 28))
                .focused(focus, equals: .hud(button))
                .accessibilityIdentifier("hud:\(button.rawValue.lowercased())")
            }
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Color.white.opacity(0.14)))
        .focusSection()
        .onMoveCommand { if $0 == .down { action(.channels) } }
    }
}

/// O ícone e o nome de um botão da barra; sem lugar para o nome, só o ícone, menos enquanto tem o foco.
private struct HudChip: View {
    @Environment(\.isFocused) private var focused
    let icon: String
    let name: String
    let named: Bool

    static let iconWidth: CGFloat = 34
    private static let gap: CGFloat = 14
    private static let size: CGFloat = 26
    @MainActor private static var measured: [String: Double] = [:]

    /// Quanto o nome acrescenta à largura do botão.
    @MainActor static func nameWidth(_ name: String) -> Double {
        if let known = measured[name] { return known }
        let width = Double((GoatFont.width(name, size: size, weight: .semibold) + gap).rounded(.up))
        measured[name] = width
        return width
    }

    var body: some View {
        HStack(spacing: Self.gap) {
            Image(systemName: icon).frame(width: Self.iconWidth)
            if named || focused { Text(name).lineLimit(1).fixedSize() }
        }
        .font(.goat(size: Self.size, weight: .semibold))
        // Só com o ícone fica com a altura dos outros.
        .frame(minHeight: 32)
        .accessibilityLabel(name)
    }
}

/// A fila dos canais do HUD, por baixo da barra: os do grupo aberto, pela ordem da lista, cada um com a imagem do programa que
/// está a dar (a do guia: nunca se abre um canal só para o espreitar) ou, sem ela, com o logótipo. Abre no canal a seguir ao que
/// está a dar; ← → andam, OK muda de canal e a fila fica, ↑ volta aos botões.
private struct HudChannels: View {
    @Environment(AppModel.self) private var model
    let channels: [Channel]
    let playing: Channel
    let now: Int64
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    let onPick: (Channel) -> Void
    let onUp: () -> Void
    /// O último cartão com o foco: a fila fica montada à volta dele enquanto o foco vai e vem.
    @State private var last: Int?

    /// O cartão com o foco (a posição na fila), se está nela.
    private var focused: Int? {
        if case .hudCard(let i)? = focus.wrappedValue, channels.indices.contains(i) { return i }
        return nil
    }

    var body: some View {
        let guide = model.guideVersion
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                LongRow(items: channels, centre: focused ?? last ?? HudChannels.start(channels, playing), size: HudCard.size, spacing: 24) { i, channel in
                    HudCard(channel: channel, now: now, guideVersion: guide, playing: channel.uid == playing.uid, locked: model.hasPadlock(channel)) { onPick(channel) }
                        .equatable()
                        .focused(focus, equals: .hudCard(i))
                        .accessibilityIdentifier("hudcard:\(channel.key)")
                        .id(i)
                }
                .padding(.horizontal, 96)
            }
            // O contorno do escolhido sai um pouco para fora da fila.
            .scrollClipDisabled()
            .onAppear { proxy.scrollTo(HudChannels.start(channels, playing), anchor: .center) }
            .task { proxy.scrollTo(HudChannels.start(channels, playing), anchor: .center) }
            // O escolhido fica ao meio, enquanto houver canais dos dois lados.
            .onChange(of: focused) { _, now in
                guard let now else { return }
                last = now
                withAnimation(.easeOut(duration: 0.25)) { proxy.scrollTo(now, anchor: .center) }
            }
        }
        .frame(height: HudCard.size.height)
        .focusSection()
        .onMoveCommand { if $0 == .up { onUp() } }
    }

    /// Onde a fila abre: no canal a seguir ao que está a dar.
    static func start(_ channels: [Channel], _ playing: Channel) -> Int {
        HudRules.firstCard(current: channels.firstIndex { $0.uid == playing.uid } ?? -1, count: channels.count)
    }
}

extension PlayerHud {
    /// O cartão que recebe o foco quando a fila abre.
    static func firstCard(_ channels: [Channel], playing: Channel) -> Focus { .hudCard(HudChannels.start(channels, playing)) }
}

/// Um canal da fila: a imagem do que está a dar com o logótipo no canto (ou só o logótipo), e o número e o nome por baixo.
/// Compara-se só o que decide o que se vê: a cada passo do foco o ecrã refaz-se, e os cartões que não mudaram não.
private struct HudCard: View, Equatable {
    let channel: Channel
    let now: Int64
    let guideVersion: Int
    let playing: Bool
    let locked: Bool
    let action: () -> Void

    /// Sete entre as margens do ecrã: a imagem (16:9), e o número e o nome por baixo.
    static let size = CGSize(width: 226, height: 174)
    static let picture = CGSize(width: 226, height: 127)

    static func == (a: HudCard, b: HudCard) -> Bool {
        a.channel == b.channel && a.now == b.now && a.guideVersion == b.guideVersion && a.playing == b.playing && a.locked == b.locked
    }

    var body: some View {
        Button(action: action) { HudCardFace(channel: channel, now: now, playing: playing, locked: locked) }
            .buttonStyle(InvisibleButtonStyle())
    }
}

private struct HudCardFace: View {
    @Environment(AppModel.self) private var model
    @Environment(\.isFocused) private var focused
    let channel: Channel
    let now: Int64
    let playing: Bool
    let locked: Bool
    /// A imagem que não se conseguiu ir buscar.
    @State private var missing: URL?

    private static let corner: CGFloat = 16
    private static let ring: CGFloat = 6

    var body: some View {
        let live = Guide.nowNext(model.programmes(for: channel), now: now).now
        let image = live?.info?.image.flatMap(URL.init(string:))
        let logo = model.logo(for: channel)
        VStack(alignment: .leading, spacing: 14) {
            ZStack(alignment: .topLeading) {
                Theme.hex(0x1B1D23)
                if let live, let image, image != missing {
                    ProgrammePicture(url: image, film: ProgrammeImage.isFilm(live), size: HudCard.picture) { missing = image }
                    if model.prefs.showLogos, let logo {
                        ChannelLogo(url: logo, name: channel.name, size: CGSize(width: 56, height: 30))
                            .frame(width: 76, height: 42)
                            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.hex(0x0B0C10).opacity(0.8)))
                            .padding(8)
                    }
                } else {
                    // Com os logótipos desligados, as iniciais.
                    ChannelLogo(url: model.prefs.showLogos ? logo : nil, name: channel.name, size: CGSize(width: 136, height: 64))
                        .frame(width: HudCard.picture.width, height: HudCard.picture.height)
                }
            }
            .frame(width: HudCard.picture.width, height: HudCard.picture.height)
            .clipShape(RoundedRectangle(cornerRadius: Self.corner, style: .continuous))
            // O que está a dar: o ponto da lista de canais, no outro canto.
            .overlay(alignment: .topTrailing) {
                if playing {
                    Circle().fill(Theme.sky).frame(width: 12, height: 12).padding(4)
                        .background(Circle().fill(Theme.hex(0x0B0C10).opacity(0.8)))
                        .padding(14)
                }
            }
            // O contorno branco do escolhido, por fora da imagem.
            .overlay {
                RoundedRectangle(cornerRadius: Self.corner + Self.ring, style: .continuous)
                    .strokeBorder(Color.white, lineWidth: focused ? Self.ring : 0)
                    .padding(-Self.ring)
            }
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                if model.prefs.showNumbers {
                    Text(verbatim: "\(channel.num)").font(.goat(size: 24, weight: .medium).monospacedDigit()).foregroundStyle(Color.white.opacity(0.6))
                }
                Text(channel.name).font(.goat(size: 24, weight: .semibold))
                // Canal com PIN: o cadeado diz que o vai pedir antes de abrir.
                if locked { Image(systemName: "lock.fill").font(.system(size: 18)).foregroundStyle(Color.white.opacity(0.75)) }
            }
            .lineLimit(1)
            .padding(.horizontal, 4)
            .opacity(focused ? 1 : 0.8)
            .hudShadow()
        }
        .frame(width: HudCard.size.width, height: HudCard.size.height, alignment: .topLeading)
    }
}

/// O "Mais" do HUD: o que não está na barra, num painel como o do áudio e o das legendas. Voltar regressa ao HUD.
struct HudMorePanel: View {
    @Environment(AppModel.self) private var model
    let rows: [HudButton]
    let look: HudLook
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    let action: (HudButton) -> Void
    let onClose: () -> Void

    var body: some View {
        let s = model.strings
        VStack(alignment: .leading, spacing: 2) {
            Text(s.r("more")).font(.goat(size: 40, weight: .semibold)).padding(.leading, 24).padding(.bottom, 12)
            ForEach(rows, id: \.self) { row in
                Button { action(row) } label: {
                    HStack(spacing: 24) {
                        Image(systemName: look.icon(row)).font(.system(size: 28, weight: .semibold)).frame(width: 44)
                        Text(look.label(row, s)).font(Fonts.rowTitle).lineLimit(1)
                        Spacer(minLength: 12)
                        if let value = look.value(row, s) { Text(value).font(Fonts.rowValue).opacity(0.75).lineLimit(1) }
                    }
                }
                .buttonStyle(FillRowStyle())
                .focused(focus, equals: .hudMore(row))
                .accessibilityIdentifier("more:\(row.rawValue.lowercased())")
            }
        }
        .padding(.horizontal, 24)
        .padding(.vertical, 24)
        .frame(width: 840)
        .glass(radius: 36)
        .focusSection()
        .onAppear { focusFirst() }
        // Fechar o último canal extra tira a linha que tinha o foco: volta à primeira.
        .onChange(of: rows) { _, now in
            if case .hudMore(let row)? = focus.wrappedValue, now.contains(row) { return }
            focusFirst()
        }
        .onExitCommand(perform: onClose)
    }

    private func focusFirst() {
        guard let first = rows.first else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { focus.wrappedValue = .hudMore(first) }
    }
}
