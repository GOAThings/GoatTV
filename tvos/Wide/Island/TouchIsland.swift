import GoatCore
import SwiftUI

/*
 * A ilha dos avisos no iPhone, no iPad e no Mac: a mesma da Apple TV (IslandView), com botões para o dedo e o rato. Aqui diz-se o tamanho e
 * o sítio dela em cada aparelho, e o que se lá diz enquanto alguma coisa dura. Os avisos curtos vêm do modelo (AppModel.notify).
 */

/// A ilha por cima de tudo: no Mac na janela da app; no iPhone e no iPad numa janela à parte, por cima das folhas (ver IslandOverlay).
struct TouchIsland: View {
    var body: some View {
        GeometryReader { geo in
            IslandView().environment(\.islandFit, Self.fit(width: geo.size.width + geo.safeAreaInsets.leading + geo.safeAreaInsets.trailing, top: geo.safeAreaInsets.top))
        }
    }

    /// Logo por baixo da barra do sistema. O texto fica do tamanho do dos menus de cada aparelho.
    private static func fit(width: CGFloat, top: CGFloat) -> IslandFit {
        let narrow = width < 600, size: CGFloat = Desktop.on ? 0.52 : (narrow ? 0.46 : 0.5)
        // Num iPhone ao alto, uma linha deixa ver os botões nas pontas do vídeo.
        return IslandFit(size: size, top: (Desktop.on ? 0 : top) + 8, side: 12, line: narrow ? width - 2 * 52 : 1120 * size, card: min(840 * size, width - 24),
                         button: Desktop.touch(34), screen: width - (narrow ? 2 * 40 : 0), touch: true)
    }
}

/// O que se diz na ilha enquanto dura: um canal a abrir ou a voltar, as perguntas das gravações, os lembretes, o temporizador e "ainda estás a
/// ver?". [watching]: o canal está em grande; noutra página a ligação dele não interessa.
struct TouchNotices: View {
    @Environment(AppModel.self) private var model
    let watching: Bool
    let reminder: AppModel.Reminder?
    let onReminder: (Bool) -> Void
    @State private var sleepLeft: Int?
    @State private var stopping = false

    var body: some View {
        let player = model.player, away = !watching || !model.extras.isEmpty, playing = player.state == .playing
        ZStack {
            ConnectionNotice(connecting: (player.state == .opening || player.reconnects > 0) && !player.timeshift.shifted, failed: player.state == .failed, hidden: away)
            SwitchNotice()
            PlannedRecordingNotice()
            SleepNotice(seconds: sleepLeft)
            StillWatchingNotice()
            ReminderNotice(reminder: reminder, onAnswer: onReminder)
            NetHintNotice(shown: stopping && watching, actions: stopActions, onClose: { stopping = false })
            SmallNotices(archive: playing ? model.catchup.map { $0.recording == nil ? "Catch-up" : model.strings.r("recordings_recorded") } : nil,
                         behind: playing && model.catchup == nil && player.timeshift.shifted ? { player.timeshift.behindMs } : nil,
                         paused: player.paused, hidden: !watching)
            #if DEBUG
            // ("-UITestIsland 1": mostra, uma a uma, as coisas que num teste não acontecem.)
            if UserDefaults.standard.bool(forKey: "UITestIsland") { IslandDemo() }
            #endif
        }
        .onChange(of: "\(model.current?.key ?? "")|\(watching)|\(player.paused)") { model.island.stir() }
        // O último minuto do temporizador.
        .task(id: model.sleepAt) {
            sleepLeft = nil
            while let at = model.sleepAt, !Task.isCancelled {
                let ms = Int64(at.timeIntervalSinceNow * 1000)
                guard ms <= 60_000 else {
                    try? await Task.sleep(for: .milliseconds(ms - 60_000))
                    continue
                }
                sleepLeft = max(0, Int((ms + 999) / 1000))
                try? await Task.sleep(for: toNextSecond(ms))
            }
        }
        // "Este canal está sempre a parar": uma vez por canal, durante 30 s.
        .task(id: model.current?.key) {
            model.net.reset()
            while !Task.isCancelled {
                model.net.sample(model.player.netSample())
                try? await Task.sleep(for: .seconds(1))
            }
        }
        .task(id: "\(model.current?.key ?? "")|\(model.prefs.netWarnings)") {
            stopping = false
            guard model.prefs.netWarnings else { return }
            repeat { try? await Task.sleep(for: .seconds(1)) } while !Task.isCancelled && !model.net.state.needsHint
            guard !Task.isCancelled else { return }
            stopping = true
            try? await Task.sleep(for: .seconds(30))
            if !Task.isCancelled { stopping = false }
        }
    }

    /// O que se pode tentar num canal que está sempre a parar (como na Apple TV); cada um fecha o aviso.
    private var stopActions: [IslandButton] {
        guard stopping else { return [] }
        let s = model.strings, app = model
        func button(_ title: String, _ act: @escaping () -> Void) -> IslandButton {
            IslandButton(label: title) {
                stopping = false
                act()
            }
        }
        var list: [IslandButton] = []
        let sizes = [Prefs.Buffer.live, Prefs.Buffer.small, Prefs.Buffer.normal, Prefs.Buffer.large]
        if let at = sizes.firstIndex(of: model.prefs.buffer), at + 1 < sizes.count {
            list.append(button(s.r("net_bigger_buffer")) { app.setPref("buffer", .string(sizes[at + 1])) })
        }
        if let other = model.player.otherFormat, model.catchup == nil {
            list.append(button(s.r("net_try_format", other == StreamFormat.hls ? "HLS" : "TS")) {
                app.setPref("stream_format", .string(other))
                if let channel = app.current { app.play(channel, force: true) }
            })
        }
        list.append(button(s.r("net_dont_show")) { app.setPref("net_warnings", .bool(false)) })
        return list
    }
}

/// Uma versão nova: instalar já ou depois. Sem resposta sai ao fim de um bocado (está nas Definições).
struct UpdateNotice: View {
    @Environment(AppModel.self) private var model
    let onUpdate: () -> Void

    var body: some View {
        Lasting(key: "update", kind: .update, part: part)
            .task(id: model.updateNotice) {
                guard model.updateNotice != nil else { return }
                try? await Task.sleep(for: .seconds(40))
                if !Task.isCancelled { model.dismissUpdateNotice() }
            }
    }

    private var part: IslandPart? {
        guard let notice = model.updateNotice else { return nil }
        let s = model.strings, app = model, go = onUpdate
        let buttons = [IslandButton(label: s.r("update_now")) {
            app.dismissUpdateNotice()
            go()
        }, IslandButton(label: s.r("update_later")) { app.dismissUpdateNotice() }]
        return IslandPart(key: "update", title: s.r("update_whats_new", notice.version), sub: s.r("update_ready_label"), icon: "arrow.down", iconColor: IslandColors.blue,
                          card: IslandCard(points: Array(notice.highlights.prefix(3)), buttons: buttons, onBack: { app.dismissUpdateNotice() }))
    }
}

/// A app fechou-se sozinha da última vez: mandar o relatório?
struct CrashNotice: View {
    @Environment(AppModel.self) private var model
    @State private var asked = false

    var body: some View {
        Lasting(key: "crash", kind: .card, part: part)
            .onChange(of: model.report) { _, state in
                guard asked else { return }
                switch state {
                case .sent(let id): model.showToast(model.strings.t("Report %@ sent", "Relatório %@ enviado", id), .done)
                case .failed(let why): model.showToast(why, .warning)
                default: return
                }
                asked = false
            }
    }

    private var part: IslandPart? {
        guard model.crashPrompt else { return nil }
        let s = model.strings, app = model
        let buttons = [IslandButton(label: s.t("Send report", "Enviar relatório")) {
            asked = true
            app.crashPrompt = false
            app.sendReport("App closed unexpectedly (sent from the prompt at launch)")
        }, IslandButton(label: s.t("Not now", "Agora não")) { app.crashPrompt = false }]
        return IslandPart(key: "crash", title: s.t("GoatTV closed unexpectedly", "O GoatTV fechou inesperadamente"), icon: "exclamationmark.bubble.fill", iconColor: IslandColors.blue,
                          card: IslandCard(text: s.t("Send a report so it can be fixed?", "Enviar um relatório para se poder corrigir?"), buttons: buttons,
                                           onBack: { app.crashPrompt = false }))
    }
}
