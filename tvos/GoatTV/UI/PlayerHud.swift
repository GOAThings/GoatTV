import GoatCore
import SwiftUI
import UIKit

/// O que muda o nome, o ícone ou o valor dos botões do HUD (como o HudLook do Android).
@MainActor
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
/// ↓ abre por baixo a fila dos últimos canais vistos ([lately]), e o resto sobe para lhe dar lugar.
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
    /// Os canais da fila; vazia fechada.
    let lately: [Channel]
    /// O balão do "Mais" está aberto: o botão dele fica branco, e as teclas são do balão.
    let more: Bool
    /// Quanto ele ocupa a partir da margem direita.
    let moreWidth: CGFloat
    let focus: FocusState<Focus?>.Binding
    let action: (HudButton) -> Void
    /// ↓ nos botões.
    let onDown: () -> Void
    let onPick: (Channel) -> Void
    /// ↑ na fila.
    let onUp: () -> Void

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
                    // O balão do "Mais" abre por cima destas linhas, e o vidro deixava-as ver por trás das dele: acabam onde ele começa.
                    .clipShape(BesideMore(covered: more ? moreWidth : 0))
                bar(on.progress)
                    .padding(.top, 26)
                    .padding(.bottom, 18)
                HudBar(buttons: buttons, look: look, more: more, focus: focus, action: action, onDown: onDown)
                    // Com a fila aberta, a barra apaga-se um pouco e o foco não pára nela.
                    .opacity(lately.isEmpty ? 1 : 0.62)
                    .disabled(!lately.isEmpty || more)
            }
            .padding(.horizontal, 96)
            if !lately.isEmpty {
                HudChannels(channels: lately, now: now, focus: focus, onPick: onPick, onUp: onUp)
                    .padding(.top, 28)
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
            // Só o que precisa: o resto é do título do programa. (Podem ser mais largas do que o balão do "Mais": apagam-se todas.)
            UpTo(width: 520) { aside(shown.next, s) }.opacity(more ? 0 : 1)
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
                .disabled(!lately.isEmpty || more)
        } else {
            WideProgress(value: value)
        }
    }
}


/// A barra dos botões do HUD, da largura toda: cabem sempre. Os nomes que não couberem ficam só com o ícone, e mostram-se
/// enquanto o botão tem o foco (HudRules.fit).
private struct HudBar: View {
    @Environment(AppModel.self) private var model
    let buttons: [HudButton]
    let look: HudLook
    let more: Bool
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    let action: (HudButton) -> Void
    let onDown: () -> Void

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
                .buttonStyle(HudChipStyle(leading: fit.tight ? 16 : 24, trailing: fit.tight ? 18 : 28, held: more && button == .more))
                .anchorPreference(key: HudMoreButton.self, value: .bounds) { button == .more ? $0 : nil }
                .focused(focus, equals: .hud(button))
                .accessibilityIdentifier("hud:\(button.rawValue.lowercased())")
            }
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(Color.white.opacity(0.14)))
        .focusSection()
        .onMoveCommand { if $0 == .down { onDown() } }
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

/// "Vistos há pouco", por baixo da barra do HUD: os últimos canais vistos, cada um com a imagem do programa que está a dar (a do
/// guia: nunca se abre um canal só para o espreitar) ou, sem ela, com o logótipo. Abre no primeiro, que é o canal de antes; ← →
/// andam, OK muda de canal e a fila fica (o que se deixou passa para o princípio, e é ele o escolhido: OK, OK vai e volta), ↑ volta
/// aos botões.
private struct HudChannels: View {
    @Environment(AppModel.self) private var model
    let channels: [Channel]
    let now: Int64
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    let onPick: (Channel) -> Void
    let onUp: () -> Void

    private static let gap: CGFloat = 24

    /// O cartão com o foco (o lugar dele na fila).
    private var chosen: Int? {
        if case .hudCard(let i)? = focus.wrappedValue { return i }
        return nil
    }

    var body: some View {
        let guide = model.guideVersion
        VStack(alignment: .leading, spacing: 18) {
            Text(model.strings.r("watched_lately"))
                .font(.goat(size: 24, weight: .semibold))
                .foregroundStyle(Theme.textDim)
                .hudShadow()
                .padding(.leading, 96)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Self.gap) {
                    ForEach(Array(channels.enumerated()), id: \.element.uid) { i, channel in
                        HudCard(channel: channel, now: now, guideVersion: guide, chosen: i == chosen).equatable()
                    }
                }
                .overlay { places }
                .padding(.horizontal, 96)
            }
            // O contorno do escolhido sai um pouco para fora da fila.
            .scrollClipDisabled()
            .frame(height: HudCard.size.height)
        }
        .focusSection()
        .onMoveCommand { if $0 == .up { onUp() } }
    }

    /// O foco anda numa camada à parte, de lugares fixos: ao mudar de canal os cartões trocam de lugar, e ele não se perde.
    private var places: some View {
        HStack(spacing: Self.gap) {
            ForEach(Array(channels.enumerated()), id: \.offset) { i, channel in
                Button { onPick(channel) } label: { Color.clear.frame(width: HudCard.size.width, height: HudCard.size.height) }
                    .buttonStyle(InvisibleButtonStyle())
                    .focused(focus, equals: .hudCard(i))
                    .accessibilityLabel(channel.name)
                    .accessibilityIdentifier("hudcard:\(channel.key)")
            }
        }
    }
}

/// Um canal da fila: a imagem do que está a dar com o logótipo no canto (ou só o logótipo), e o número e o nome por baixo.
/// Compara-se só o que decide o que se vê: a cada passo do foco o ecrã refaz-se, e os cartões que não mudaram não.
private struct HudCard: View, Equatable {
    @Environment(AppModel.self) private var model
    let channel: Channel
    let now: Int64
    let guideVersion: Int
    /// O cartão com o foco: contorno branco.
    let chosen: Bool
    /// A imagem que não se conseguiu ir buscar.
    @State private var missing: URL?

    /// Sete entre as margens do ecrã: a imagem (16:9), e o número e o nome por baixo.
    static let size = CGSize(width: 226, height: 174)
    private static let picture = CGSize(width: 226, height: 127)
    private static let corner: CGFloat = 16
    private static let ring: CGFloat = 6

    nonisolated static func == (a: HudCard, b: HudCard) -> Bool {
        a.channel == b.channel && a.now == b.now && a.guideVersion == b.guideVersion && a.chosen == b.chosen
    }

    var body: some View {
        let live = Guide.nowNext(model.programmes(for: channel), now: now).now
        let image = live?.info?.image.flatMap(URL.init(string:))
        let logo = model.prefs.showLogos ? model.logo(for: channel) : nil
        VStack(alignment: .leading, spacing: 14) {
            ZStack(alignment: .topLeading) {
                Theme.hex(0x1B1D23)
                if let live, let image, image != missing {
                    ProgrammePicture(url: image, film: ProgrammeImage.isFilm(live), size: Self.picture) { missing = image }
                    if let logo {
                        ChannelLogo(url: logo, name: channel.name, size: CGSize(width: 56, height: 30))
                            .frame(width: 76, height: 42)
                            .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(Theme.hex(0x0B0C10).opacity(0.8)))
                            .padding(8)
                    }
                } else {
                    // Com os logótipos desligados, as iniciais.
                    ChannelLogo(url: logo, name: channel.name, size: CGSize(width: 136, height: 64))
                        .frame(width: Self.picture.width, height: Self.picture.height)
                }
            }
            .frame(width: Self.picture.width, height: Self.picture.height)
            .clipShape(RoundedRectangle(cornerRadius: Self.corner, style: .continuous))
            // O contorno do escolhido, por fora da imagem.
            .overlay {
                RoundedRectangle(cornerRadius: Self.corner + Self.ring, style: .continuous)
                    .strokeBorder(Color.white, lineWidth: chosen ? Self.ring : 0)
                    .padding(-Self.ring)
            }
            HStack(alignment: .firstTextBaseline, spacing: 12) {
/// O que fica ao lado do balão do "Mais", que ocupa [covered] à direita. Para os outros lados não corta nada (as sombras saem um pouco).
private struct BesideMore: Shape {
    var covered: CGFloat

    var animatableData: CGFloat {
        get { covered }
        set { covered = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let out: CGFloat = 200
        return Path(CGRect(x: rect.minX - out, y: rect.minY - out, width: rect.width + out + (covered > 0 ? -covered : out), height: rect.height + 2 * out))
    }
}

                if model.prefs.showNumbers {
                    Text(verbatim: "\(channel.num)").font(.goat(size: 24, weight: .medium).monospacedDigit()).foregroundStyle(Color.white.opacity(0.6))
                }
                Text(channel.name).font(.goat(size: 24, weight: .semibold))
            }
            .lineLimit(1)
            .padding(.horizontal, 4)
            .opacity(chosen ? 1 : 0.8)
            .hudShadow()
        }
        .frame(width: Self.size.width, height: Self.size.height, alignment: .topLeading)
    }
}

/// Onde está o botão "Mais" da barra: é daí que sai o balão dele ([HudMore]).
struct HudMoreButton: PreferenceKey {
    static let defaultValue: Anchor<CGRect>? = nil

    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) { value = value ?? nextValue() }
}

/// O "Mais" do HUD: um balão que sai do botão dele, por cima da barra, com o que lá não cabe; o HUD continua à vista por trás. Se as
/// linhas não couberem em altura, andam. Voltar, ou a seta de volta para a barra, fecha-o.
struct HudMore: View {
    @Environment(AppModel.self) private var model
    let rows: [HudButton]
    let look: HudLook
    /// O botão e o ecrã, nas mesmas coordenadas.
    let button: CGRect
    let screen: CGSize
    let focus: FocusState<PlayerScreen.Focus?>.Binding
    let action: (HudButton) -> Void
    let onClose: () -> Void

    /// A margem de cima do ecrã, o espaço entre o balão e a barra (que tem [barEdge] à volta dos botões) e o bico, que fica nele.
    private static let top: CGFloat = 54
    private static let gap: CGFloat = 20
    private static let barEdge: CGFloat = 10
    private static let point = CGSize(width: 32, height: 16)
    private static let side: CGFloat = 96
    private static let edge: CGFloat = 12

    /// O balão está à direita, ou à esquerda nas línguas da direita para a esquerda (com o botão).
    private var atLeft: Bool { button.midX < screen.width / 2 }
    /// Onde acaba o bico.
    private var bottom: CGFloat { button.minY - Self.barEdge - Self.gap + Self.point.height }

    var body: some View {
        let s = model.strings
        VStack(alignment: atLeft ? .leading : .trailing, spacing: 0) {
            ViewThatFits(in: .vertical) {
                list(s)
                ScrollView(showsIndicators: false) { list(s) }
            }
            .frame(width: Self.width(rows, look, s) - 2 * Self.edge)
            .padding(Self.edge)
            // Está por cima da barra, e não só do vídeo: menos transparente, como os avisos.
            .glass(notice: true)
            HudPoint()
                .frame(width: Self.point.width, height: Self.point.height)
                .padding(atLeft ? .leading : .trailing, (atLeft ? button.midX - Self.side : screen.width - Self.side - button.midX) - Self.point.width / 2)
        }
        .frame(width: screen.width - 2 * Self.side, height: max(0, bottom - Self.top), alignment: atLeft ? .bottomLeading : .bottomTrailing)
        .padding(.horizontal, Self.side)
        .padding(.top, Self.top)
        .focusSection()
        .onAppear { focusFirst() }
        // Fechar o último canal extra tira a linha que tinha o foco: volta à primeira.
        .onChange(of: rows) { _, now in
            if case .hudMore(let row)? = focus.wrappedValue, now.contains(row) { return }
            focusFirst()
        }
        .onExitCommand(perform: onClose)
        .onMoveCommand { direction in
            let back: MoveCommandDirection = atLeft ? .right : .left
            if direction == back { onClose() }
        }
    }

    private func list(_ s: Strings) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            ForEach(rows, id: \.self) { row in
                Button { action(row) } label: {
                    HStack(spacing: 24) {
                        Image(systemName: look.icon(row)).font(.system(size: 28, weight: .semibold)).frame(width: 44)
                        Text(look.label(row, s)).font(Fonts.rowTitle).lineLimit(1)
                        Spacer(minLength: 12)
                        if let value = look.value(row, s) { Text(value).font(Fonts.rowValue).opacity(0.75).lineLimit(1).fixedSize() }
                    }
                }
                .buttonStyle(FillRowStyle())
                .focused(focus, equals: .hudMore(row))
                .accessibilityIdentifier("more:\(row.rawValue.lowercased())")
            }
        }
    }

    /// Da largura do que lá está escrito (há línguas com nomes bem maiores), entre a do desenho e um pouco mais.
    static func width(_ rows: [HudButton], _ look: HudLook, _ s: Strings) -> CGFloat {
        let widest = rows.map { row in
            GoatFont.width(look.label(row, s), size: 29 * Fonts.scale, weight: .semibold)
                + (look.value(row, s).map { 24 + GoatFont.width($0, size: 25 * Fonts.scale, weight: .regular) } ?? 0)
        }.max() ?? 0
        // As margens da linha, o ícone e os espaços.
        return min(max(widest.rounded(.up) + 2 * 24 + 44 + 24 + 12, 472), 640) + 2 * edge
    }

    private func focusFirst() {
        guard let first = rows.first else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.08) { focus.wrappedValue = .hudMore(first) }
    }
}

/// O bico do balão, a apontar para baixo, com a cor do fundo dele em cada tema e o mesmo contorno fino dos dois lados.
private struct HudPoint: View {
    @Environment(AppModel.self) private var model
    @Environment(\.panelLook) private var look

    var body: some View {
        Triangle().fill(fill).overlay(Triangle().stroke(Color.white.opacity(0.2), lineWidth: 1))
    }

    private var fill: Color {
        switch look {
        case Prefs.PanelLook.solid: return Theme.solidFrameBottom
        case Prefs.PanelLook.glass: return Theme.hex(0x0A0D16).opacity(max(Double(model.prefs.glassOpacity), Glass.noticeMinOpacity) / 100)
        default: return Theme.shadowCard
        }
    }

    /// Aberto em cima, onde continua o balão.
    private struct Triangle: Shape {
        func path(in rect: CGRect) -> Path {
            Path { path in
                path.move(to: CGPoint(x: rect.minX, y: rect.minY))
                path.addLine(to: CGPoint(x: rect.midX, y: rect.maxY))
                path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
            }
        }
    }
}
