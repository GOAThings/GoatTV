import GoatCore
import SwiftUI

/*
 * O que o leitor da TV diz na ilha dos avisos, como no Android (PlayerIsland.kt). Cada coisa é uma vista sem tamanho: o que muda de segundo a
 * segundo (uma contagem, o que falta) não refaz o ecrã do leitor.
 */

/// Uma coisa que dura na ilha enquanto [part] não for nil; [kind] diz a importância dela.
struct Lasting: View {
    @Environment(AppModel.self) private var model
    let key: String
    let kind: IslandKind
    let part: IslandPart?

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: part, initial: true) { _, part in model.island.set(key, kind, part) }
            // (Passou a ser de outro tipo: a linha que se abriu.)
            .onChange(of: kind) { _, kind in if let part { model.island.restart(kind, part) } }
            .onDisappear { model.island.finish(key) }
    }
}

/// A abrir o canal, a tentar outra fonte dele, a voltar a ligar depois de cair, ou sem abrir. Quando abre, o anel fecha-se; quando volta, fica o visto um
/// instante. À procura de outra fonte, a linha alarga-se com o caminho; sem resposta, desce para o meio da imagem com o que se pode fazer ([trouble]).
/// [hidden]: por trás de outro ecrã (o guia).
struct ConnectionNotice: View {
    @Environment(AppModel.self) private var model
    let connecting: Bool
    let hidden: Bool
    let trouble: ChannelTrouble
    /// É a ZapNotice que diz que o canal está a abrir.
    var told = false
    /// O que se dizia da ligação.
    @State private var before: Said?
    @State private var card = FailedCard()
    @State private var route = RouteShow()
    /// O caminho já se vê: primeiro diz-se o que aconteceu.
    @State private var way = false
    /// Este canal já esteve a dar.
    @State private var played = false
    /// A dizer de que fonte ele dá, ainda com o caminho à vista.
    @State private var ending: Task<Void, Never>?

    private static let key = "connection"

    /// O que se diz da ligação, e de que canal.
    private struct Said: Equatable {
        /// [quiet]: outra fonte, sem esta ter falhado (tem um mau historial).
        enum Kind { case tuning, source, quiet, dropped, stuck }
        let channel: Channel
        let kind: Kind
        let part: IslandPart

        var island: IslandKind { kind == .dropped ? .reconnecting : kind == .stuck ? .failed : .tuning }
    }

    private var said: Said? {
        guard !hidden, let channel = model.current else { return nil }
        let s = model.strings, player = model.player
        if model.stuck { return Said(channel: channel, kind: .stuck, part: failed(channel)) }
        guard connecting, player.state != .failed else { return nil }
        if player.wasPlaying {
            var part = IslandPart(key: Self.key, title: s.r("reconnecting").withoutDots, channel: channel, end: .turning(IslandColors.amber))
            part.sub = player.reconnects > 0 ? s.r("reconnect_attempt", channel.name, "\(player.reconnects)") : channel.name
            if let at = player.nextTryAt, player.retryDelay > 0 { part.end = .countdown(until: at, seconds: player.retryDelay, IslandColors.amber) }
            return Said(channel: channel, kind: .dropped, part: part)
        }
        if let source = model.failoverConnecting {
            // (Uma fonte de mau historial que se saltou não é uma falha: sem o caminho.)
            guard model.failoverQuiet else { return Said(channel: channel, kind: .source, part: searching(channel)) }
            let part = IslandPart(key: Self.key, title: s.r("backup_connecting").withoutDots, sub: source, channel: channel, end: .turning(IslandColors.blue))
            return Said(channel: channel, kind: .quiet, part: part)
        }
        if told { return nil }
        return Said(channel: channel, kind: .tuning, part: IslandPart(key: Self.key, title: channel.name, channel: channel, wait: s.r("connecting"), waiting: true))
    }

    /// O que aconteceu, numa linha.
    private func stopped(_ channel: Channel, _ why: String) -> IslandPart {
        IslandPart(key: Self.key, title: channel.name, sub: model.strings.r(why), channel: channel, end: .mark("exclamationmark.triangle.fill", IslandColors.failed))
    }

    /// Não abre: a linha e, daí a um instante, o cartão no meio da imagem.
    private func failed(_ channel: Channel) -> IslandPart {
        var part = stopped(channel, "no_answer")
        guard card.open, !trouble.busy else { return part }
        part.panel = IslandPanel(form: "failed", middle: true, keys: card, content: AnyView(FailedPanel(card: card, channel: channel, trouble: trouble)))
        part.spring = IslandSpring(response: 0.56, damping: 0.80)
        return part
    }

    /// À procura de outra fonte: a linha e, daí a um instante, o caminho.
    private func searching(_ channel: Channel) -> IslandPart {
        var part = stopped(channel, played ? "picture_stopped" : "no_answer")
        guard way else { return part }
        part.panel = IslandPanel(form: "route", content: AnyView(RoutePanel(show: route, channel: channel)))
        part.spring = IslandSpring(response: 0.50, damping: 0.76)
        return part
    }

    var body: some View {
        let channel = model.current?.key, searching = model.failoverConnecting != nil
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: channel) { (card, route, way, played) = (FailedCard(), RouteShow(), false, false) }
            .onChange(of: model.player.state == .playing, initial: true) { _, on in if on { played = true } }
            .onChange(of: model.failoverConnecting, initial: true) { _, now in if now != nil { route.follow(model, on: false) } }
            .onChange(of: said, initial: true) { _, now in follow(now) }
            // (Outra falha volta a começar pela linha.)
            .task(id: model.stuck ? channel : nil) {
                card.open = false
                guard model.stuck else { return }
                try? await Task.sleep(for: .milliseconds(model.island.big?.part.key == Self.key ? 400 : 900))
                if !Task.isCancelled { card.open = true }
            }
            .task(id: searching ? channel : nil) {
                guard searching else { return }
                try? await Task.sleep(for: .milliseconds(850))
                if !Task.isCancelled { way = true }
            }
            .onAppear { model.island.tellsSource = true }
            .onDisappear {
                ending?.cancel()
                model.island.finish(Self.key)
            }
    }

    private func follow(_ now: Said?) {
        let island = model.island, was = before
        before = now
        ending?.cancel()
        if let now {
            if was?.channel.key == now.channel.key, was?.kind == now.kind { island.set(Self.key, now.island, now.part) } else { island.restart(now.island, now.part) }
            return
        }
        guard let was, !hidden, model.player.state != .failed, was.channel.key == model.current?.key else { return island.finish(Self.key) }
        let s = model.strings
        switch was.kind {
        case .source where model.player.onBackup: arrived(was.channel)
        case .dropped, .stuck:
            island.finish(Self.key, stay: IslandRule.backMs, last: IslandPart(key: Self.key, title: s.r("back_on"), sub: was.channel.name, channel: was.channel, end: .mark("checkmark", IslandColors.green)))
        case .tuning: island.finish(Self.key)
        default:
            var last = was.part
            if case .turning(let color, _) = last.end { last.end = .turning(color, closed: true) }
            island.finish(Self.key, stay: IslandRule.openedMs, last: last)
        }
    }

    /// Abriu de outra fonte: vê-se qual no caminho, e depois numa linha, que leva à lista delas.
    private func arrived(_ channel: Channel) {
        route.follow(model, on: true)
        let island = model.island, title = model.strings.r("source_on", channel.name), sub = route.label, trouble = self.trouble
        let shown = island.big?.part.panel?.form == "route"
        ending = Task { @MainActor in
            if shown { try? await Task.sleep(for: .milliseconds(800)) }
            guard !Task.isCancelled else { return }
            var last = IslandPart(key: Self.key, title: title, sub: sub, channel: channel, end: .mark("checkmark", IslandColors.green), spring: IslandSpring(response: 0.48, damping: 0.82))
            if trouble.backup { last.tap = IslandTap { trouble.onBackup() } }
            island.finish(Self.key, stay: 4_000, last: last)
        }
    }
}

/// Para que canal se mudou, com uma das listas de canais novas: o número, o nome e o programa, no lugar do cartão de baixo. Se ele demorar a abrir, a segunda
/// linha diz que está a ligar, sem a ilha mudar de tamanho. [token]: cada vez que se diz; [stay]: quanto fica depois de abrir.
struct ZapNotice: View {
    @Environment(AppModel.self) private var model
    let connecting: Bool
    let shown: Bool
    let token: Int
    let stay: Double
    @State private var slow = false
    /// O mesmo que [opening], para quem já está à espera dele.
    @State private var busy = false
    /// O que já se disse até ao fim: fechar o guia, ou escolher outro tema, não o diz outra vez.
    @State private var told: String?

    private static let key = "zap"

    /// A abrir pela primeira vez (uma fonte de reserva, ou o canal a voltar, já têm as palavras delas).
    private var opening: Bool { connecting && !model.player.wasPlaying && model.failoverConnecting == nil }

    private var part: IslandPart? {
        guard let channel = model.current else { return nil }
        let programme = Guide.nowNext(model.programmes(for: channel), now: nowMs()).now?.title
        var part = IslandPart(key: Self.key, title: channel.name, sub: programme ?? model.strings.r("no_guide_info"), channel: channel, wait: model.strings.r("connecting"), waiting: slow)
        if model.prefs.showNumbers, channel.num > 0 { part.lead = "\(channel.num)" }
        return part
    }

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: opening, initial: true) { _, now in busy = now }
            .task(id: "\(model.current?.key ?? "")|\(token)|\(opening)") {
                slow = false
                guard opening else { return }
                try? await Task.sleep(for: .milliseconds(900))
                if !Task.isCancelled { slow = true }
            }
            .task(id: "\(model.current?.key ?? "")|\(token)|\(shown)") {
                let island = model.island
                guard shown, let part else { return island.finish(Self.key) }
                let zap = "\(model.current?.key ?? "")|\(token)"
                var says = told != zap
                if says {
                    island.atOnce()
                    island.restart(.tuning, part)
                }
                // (Logo a seguir a mudar, o player ainda não sabe que vai abrir outro.)
                try? await Task.sleep(for: .milliseconds(120))
                while !Task.isCancelled, busy {
                    if !says { island.restart(.tuning, part) }
                    says = true
                    try? await Task.sleep(for: .milliseconds(100))
                }
                guard !Task.isCancelled, says else { return }
                told = zap
                island.finish(Self.key, stay: model.failoverConnecting == nil ? Int64(stay * 1000) : IslandRule.handMs)
            }
            .onChange(of: part) { _, now in if shown, let now { model.island.change(now) } }
            .onDisappear { model.island.finish(Self.key) }
    }
}

/// Mudar de canal a gravar, ou atrás do direto: só com resposta.
struct SwitchNotice: View {
    @Environment(AppModel.self) private var model

    var body: some View { Lasting(key: "switch", kind: .question, part: part) }

    private var part: IslandPart? {
        guard let prompt = model.switchPrompt, let current = model.current else { return nil }
        let s = model.strings, app = model
        func buttons(_ go: String, _ stay: String) -> [IslandButton] {
            [IslandButton(label: go) { app.answerSwitch(stop: true) }, IslandButton(label: stay) { app.answerSwitch(stop: false) }]
        }
        if prompt.live {
            return IslandPart(key: "switch", title: s.r("behind_switch_title"), sub: "\(current.name) · \(behindLabel(model.player.timeshift.behindMs))", channel: current,
                              end: .mark("pause.fill", IslandColors.blue),
                              card: IslandCard(text: s.r("behind_switch_text"), buttons: buttons(s.r("behind_switch_go"), s.r("behind_switch_stay")), modal: true,
                                               onBack: { app.answerSwitch(stop: false) }),
                              hides: IslandSmall.behind, of: prompt.id.uuidString)
        }
        let info = model.recordings.active.first
        return IslandPart(key: "switch", title: info?.title ?? prompt.title, sub: s.r("recording_pill"),
                          channel: info.flatMap { model.channel($0.playlistId, $0.channelKey) } ?? current, end: .mark("record.circle", IslandColors.red),
                          card: IslandCard(text: s.r("recording_switch_text"), buttons: buttons(s.r("recording_stop_and_switch"), s.r("recording_keep")), modal: true,
                                           onBack: { app.answerSwitch(stop: false) }),
                          hides: IslandSmall.recording, of: prompt.id.uuidString)
    }
}

/// Gravar um programa que já deu com a única ligação ocupada pelo que se vê: já (o canal pára) ou quando ninguém estiver a ver. Voltar desiste.
/// [say]: já, noutra página: diz-se que está a gravar (com o canal à vista, vê-se no lugar dele).
struct AiredNotice: View {
    @Environment(AppModel.self) private var model
    var say = false

    var body: some View { Lasting(key: "aired", kind: .question, part: part) }

    private var part: IslandPart? {
        guard let p = model.airedAsk else { return nil }
        let s = model.strings, app = model, say = say
        return IslandPart(key: "aired", title: p.title, sub: "\(p.channelName) · \(model.dayTime(p.startMs))",
                          channel: model.channel(p.playlistId, p.channelKey), end: .mark("record.circle", IslandColors.red),
                          card: IslandCard(text: s.r("recording_aired_ask"),
                                           buttons: [IslandButton(label: s.r("recording_aired_now")) { app.answerAired(now: true, say: say) }, IslandButton(label: s.r("recording_aired_later")) { app.answerAired(now: false) }],
                                           modal: true, onBack: { app.cancelAired(p.id) }), of: p.id)
    }
}

/// Uma gravação marcada noutro canal quase a começar: sem resposta, muda-se sozinho. O anel e o texto contam até lá.
struct PlannedRecordingNotice: View {
    @Environment(AppModel.self) private var model
    @State private var left = 0

    private var from: Int64? {
        let schedule = model.recordings.schedule
        return model.recordings.prompt.map { RecordingPlan.window($0, schedule.paddingBeforeMin, schedule.paddingAfterMin).fromMs }
    }

    var body: some View {
        Lasting(key: "planned", kind: .question, part: part)
            .task(id: model.recordings.prompt?.id) {
                while let from, !Task.isCancelled {
                    let ms = from - nowMs()
                    left = max(0, Int((ms + 999) / 1000))
                    try? await Task.sleep(for: toNextSecond(ms))
                }
            }
    }

    private var part: IslandPart? {
        guard let recording = model.recordings.prompt, let from else { return nil }
        let s = model.strings, app = model, id = recording.id
        let text = s.r("recording_switching_in", "\(max(left, 0))")
        let buttons = [IslandButton(label: s.r("recording_switch_to", recording.channelName)) { app.answerRecordingPrompt(id, switchChannel: true) },
                       IslandButton(label: s.r("recording_skip")) { app.answerRecordingPrompt(id, switchChannel: false) }]
        return IslandPart(key: "planned", title: recording.title, sub: s.r("recording_soon", recording.channelName),
                          channel: model.channel(recording.playlistId, recording.channelKey), icon: "record.circle", iconColor: IslandColors.red,
                          end: .countdown(until: Date(timeIntervalSince1970: Double(from) / 1000), seconds: Double(RecordingPlan.promptLeadMs) / 1000, IslandColors.red),
                          card: IslandCard(text: text, buttons: buttons, onBack: { app.answerRecordingPrompt(id, switchChannel: false) }), of: id)
    }
}

/// O temporizador quase no fim ([seconds]): qualquer tecla desliga-o, ou o botão.
struct SleepNotice: View {
    @Environment(AppModel.self) private var model
    let seconds: Int?

    var body: some View { Lasting(key: "sleepSoon", kind: .question, part: part) }

    private var part: IslandPart? {
        guard let seconds, let at = model.sleepAt else { return nil }
        let s = model.strings
        let keep = s.t("Keep watching", "Continuar a ver"), app = model
        #if os(tvOS)
        let sub: String? = "OK · " + keep, card: IslandCard? = nil
        #else
        let sub: String? = nil, card: IslandCard? = IslandCard(buttons: [IslandButton(label: keep) { app.setSleepTimer(nil) }])
        #endif
        return IslandPart(key: "sleepSoon", title: s.t("Turning off in %@ s", "Vai desligar daqui a %@ s", "\(seconds)"),
                          sub: sub, icon: "moon.fill", iconColor: IslandColors.violet,
                          end: .countdown(until: at, seconds: 60, IslandColors.violet), card: card, hides: IslandSmall.sleep)
    }
}

/// "Ainda estás a ver?": qualquer tecla responde (ver AppModel.noteInput).
struct StillWatchingNotice: View {
    @Environment(AppModel.self) private var model

    var body: some View { MiddleNotice(key: "idle", question: question) }

    private var question: MiddleQuestion? {
        guard model.idlePhase == .prompt else { return nil }
        let s = model.strings, app = model
        return MiddleQuestion(title: s.r("idle_prompt_title"), icon: "tv", text: [s.r("idle_prompt_sub", "\(model.idleSecondsLeft)")],
                              buttons: [PopButton(label: s.r("idle_keep")) { app.noteInput() }], shade: 0.4, onBack: { app.noteInput() })
    }
}

/// Um programa com lembrete vai começar; com "os lembretes mudam de canal", conta até mudar sozinho. Sem resposta, sai ao fim de 45 s (como no Android).
struct ReminderNotice: View {
    @Environment(AppModel.self) private var model
    let reminder: AppModel.Reminder?
    /// true: ver o programa.
    let onAnswer: (Bool) -> Void
    @State private var left: Int?

    var body: some View {
        Lasting(key: "due", kind: .reminder, part: part)
            .task(id: reminder?.id) {
                left = nil
                guard reminder != nil else { return }
                if model.prefs.reminderSwitch {
                    for s in stride(from: AppModel.reminderSwitchSeconds, through: 1, by: -1) {
                        left = s
                        try? await Task.sleep(for: .seconds(1))
                        if Task.isCancelled { return }
                    }
                    left = nil
                    onAnswer(true)
                } else {
                    try? await Task.sleep(for: .seconds(45))
                    if !Task.isCancelled { onAnswer(false) }
                }
            }
    }

    private var part: IslandPart? {
        guard let reminder else { return nil }
        let s = model.strings, answer = onAnswer
        let channel = model.channel(reminder.playlistId, reminder.channelKey)
        let buttons = [IslandButton(label: s.t("Watch", "Ver")) { answer(true) }, IslandButton(label: s.t("Dismiss", "Ignorar")) { answer(false) }]
        return IslandPart(key: "due", title: reminder.title,
                          sub: "\(s.t("Starting now", "Vai começar")) · \(reminder.channelName) · \(AppModel.time(reminder.startMs))", channel: channel, icon: "bell.fill",
                          end: channel == nil ? nil : .mark("bell.fill", IslandColors.blue),
                          card: IslandCard(text: left.map { s.r("recording_switching_in", "\($0)") }, buttons: buttons, onBack: { answer(false) }), of: reminder.id)
    }
}

/// "Este canal está sempre a parar": a causa, com os números, e o que experimentar.
struct NetHintNotice: View {
    @Environment(AppModel.self) private var model
    let shown: Bool
    let actions: [IslandButton]
    let onClose: () -> Void

    var body: some View { Lasting(key: "netHint", kind: .card, part: part) }

    private var part: IslandPart? {
        guard shown else { return nil }
        let s = model.strings, st = model.net.state
        var text = s.r("net_hint_gaps", "\(st.stops)")
        if st.verdict == .slow, let getting = st.gettingKbps, let needs = st.needsKbps { text = s.r("net_hint_slow", "\(st.stops)", mbps(getting), mbps(needs)) }
        return IslandPart(key: "netHint", title: s.r("net_hint_title"), icon: "exclamationmark.triangle.fill", iconColor: IslandColors.amber,
                          card: IslandCard(text: text, buttons: actions, onBack: onClose))
    }
}

/// Há uma versão nova: até três novidades e onde se instala (nas Definições); sai sozinho ([hidesIn] segundos), sem tirar as teclas a ninguém.
struct UpdateReadyNotice: View {
    @Environment(AppModel.self) private var model
    let shown: Bool
    let hidesIn: Int

    var body: some View { Lasting(key: "update", kind: .update, part: part) }

    private var part: IslandPart? {
        guard shown, let notice = model.updateNotice else { return nil }
        let s = model.strings
        return IslandPart(key: "update", title: s.r("update_whats_new", notice.version), sub: "\(s.r("update_ready_label")) · \(s.r("update_hides_in", "\(hidesIn)"))",
                          icon: "arrow.down", iconColor: IslandColors.blue, card: IslandCard(text: s.r("update_install_settings"), points: Array(notice.highlights.prefix(3))))
    }
}

/// As pequenas: a gravar (há quanto tempo), o temporizador (quanto falta), e onde se está quando não se está em direto ([archive]: a ver um
/// programa que já deu ou uma gravação; [behind]: quanto se está atrás do direto). [hidden]: no guia de ecrã inteiro ficavam em cima dos grupos.
struct SmallNotices: View {
    @Environment(AppModel.self) private var model
    let archive: String?
    let behind: (() -> Int64)?
    let paused: Bool
    let hidden: Bool

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onChange(of: small, initial: true) { _, small in model.island.set(small: small) }
            .onDisappear { model.island.set(small: []) }
    }

    private var small: [IslandSmall] {
        guard !hidden else { return [] }
        var list: [IslandSmall] = []
        let app = model, icon = paused ? "pause.fill" : "clock.arrow.circlepath"
        if let archive {
            list.append(IslandSmall(key: IslandSmall.behind, icon: icon, color: .white, of: archive) { archive })
        } else if let behind {
            list.append(IslandSmall(key: IslandSmall.behind, icon: icon, color: .white) { behindLabel(behind()) })
        }
        if let info = model.recordings.active.first {
            let start = info.fileStartMs
            list.append(IslandSmall(key: IslandSmall.recording, color: Theme.hex(0xFF453A), of: info.id) { clock(nowMs() - start) })
        }
        if let at = model.sleepAt {
            list.append(IslandSmall(key: IslandSmall.sleep, icon: "moon.fill", color: IslandColors.violet, of: "\(at.timeIntervalSince1970)") {
                app.strings.r("minutes", "\(max(0, Int((at.timeIntervalSinceNow / 60).rounded(.up))))")
            })
        }
        return list
    }
}

/// Há quanto tempo grava: "0:42", "1:02:05".
private func clock(_ ms: Int64) -> String {
    let total = max(0, ms / 1000), h = total / 3600, m = total % 3600 / 60, sec = total % 60
    return h > 0 ? String(format: "%d:%02d:%02d", h, m, sec) : String(format: "%d:%02d", m, sec)
}

/// Faltam [ms]: daqui a quanto o número de segundos muda. (Um texto que esperasse sempre 1 s ia ficando para trás do anel ao lado.)
func toNextSecond(_ ms: Int64) -> Duration { .milliseconds(ms <= 0 ? 1_000 : (ms - 1) % 1_000 + 1) }

extension String {
    /// "A sintonizar" sem as reticências: a ilha tem o anel.
    var withoutDots: String {
        var text = self
        while let last = text.last, last == "…" || last == "." { text.removeLast() }
        return text
    }
}

#if DEBUG
/// Testes (-UITestIsland 1, ver testIsland): mostra, uma de cada vez e durante 6 s (ou -UITestIslandEvery), as coisas que a ilha diz e que num
/// teste não acontecem.
struct IslandDemo: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Color.clear.frame(width: 0, height: 0).task(id: model.current?.key) {
            guard let channel = model.current else { return }
            // O canal primeiro, para a ilha não ter mais nada que dizer.
            try? await Task.sleep(for: .seconds(12))
            let island = model.island, s = model.strings, start = nowMs()
            let every = max(6, UserDefaults.standard.integer(forKey: "UITestIslandEvery"))
            let parts = Self.parts(channel, s)
            // ("-UITestIslandOnly '2 4'": só essas, com um intervalo entre elas, outra vez e outra vez, para um filme.)
            let only = UserDefaults.standard.string(forKey: "UITestIslandOnly").map { $0.split(separator: " ").compactMap { Int($0) } }
            repeat {
            for (i, part) in parts.enumerated() where only?.contains(i) != false {
                // As pequenas ao lado de algumas: uma, e as duas.
                if i == 3 { island.set(small: Self.small(start, 1)) }
                if i == 7 { island.set(small: Self.small(start, 2)) }
                island.restart(.question, part)
                try? await Task.sleep(for: .seconds(every))
                island.finish(part.key)
                if only != nil { try? await Task.sleep(for: .seconds(Double(every) * 0.6)) }
            }
            } while only != nil && !Task.isCancelled
            island.set(small: [])
        }
    }

    private static func small(_ start: Int64, _ count: Int) -> [IslandSmall] {
        let all = [IslandSmall(key: IslandSmall.recording, color: Theme.hex(0xFF453A)) { clock(nowMs() - start) },
                   IslandSmall(key: IslandSmall.sleep, icon: "moon.fill", color: IslandColors.violet) { "28 min" }]
        return Array(all.prefix(count))
    }

    private static func parts(_ channel: Channel, _ s: Strings) -> [IslandPart] {
        func button(_ key: String, _ args: String...) -> IslandButton { IslandButton(label: s.r(key, list: args)) {} }
        let soon = Date().addingTimeInterval(9), title = "Three Friends"
        let record = IslandEnd.mark("record.circle", IslandColors.red)
        var list: [IslandPart] = []
        func add(_ title: String, _ sub: String?, _ end: IslandEnd?, logo: Bool = true, icon: String? = nil, color: Color = IslandColors.blue, card: IslandCard? = nil) {
            list.append(IslandPart(key: "d\(list.count)", title: title, sub: sub, channel: logo ? channel : nil, icon: icon, iconColor: color, end: end, card: card))
        }
        add(s.r("reconnecting").withoutDots, s.r("reconnect_attempt", channel.name, "2"), .countdown(until: soon, seconds: 9, IslandColors.amber))
        add(s.r("back_on"), channel.name, .mark("checkmark", IslandColors.green))
        add(s.r("backup_connecting").withoutDots, s.r("backup_connecting_to", "Lumen HD (Backup TV)", "1", "2"), .turning(IslandColors.blue))
        add(s.r("recording_scheduled").components(separatedBy: ":")[0], "\(title) · 21:00", record)
        let stop = [button("recording_stop_and_switch"), button("recording_keep")]
        add(title, s.r("recording_pill"), record, card: IslandCard(text: s.r("recording_switch_text"), buttons: stop, modal: true))
        let go = [button("recording_switch_to", channel.name), button("recording_skip")]
        add(title, s.r("recording_soon", channel.name), .countdown(until: soon.addingTimeInterval(60), seconds: 90, IslandColors.red),
            card: IslandCard(text: s.r("recording_switching_in", "28"), buttons: go))
        let watch = [IslandButton(label: s.t("Watch", "Ver")) {}, IslandButton(label: s.t("Dismiss", "Ignorar")) {}]
        add(title, "\(s.t("Starting now", "Vai começar")) · \(channel.name) · 21:00", .mark("bell.fill", IslandColors.blue), card: IslandCard(buttons: watch))
        #if os(tvOS)
        let help = [button("net_bigger_buffer"), button("net_try_format", "HLS"), button("net_details"), button("net_dont_show")]
        #else
        let help = [button("net_bigger_buffer"), button("net_try_format", "HLS"), button("net_dont_show")]
        #endif
        add(s.r("net_hint_title"), nil, nil, logo: false, icon: "exclamationmark.triangle.fill", color: IslandColors.amber,
            card: IslandCard(text: s.r("net_hint_slow", "4", "2.4", "7.9"), buttons: help))
        let points = ["Every notice in one place", "The guide of a channel with pictures", "Rounder corners in the player"]
        #if os(tvOS)
        add(s.r("update_whats_new", "9.9.9"), "\(s.r("update_ready_label")) · \(s.r("update_hides_in", "12"))", nil, logo: false, icon: "arrow.down",
            card: IslandCard(text: s.r("update_install_settings"), points: points))
        add(s.r("idle_prompt_title"), nil, nil, logo: false, icon: "tv", card: IslandCard(text: s.r("idle_prompt_sub", "42"), buttons: [button("idle_keep")]))
        add(s.t("Turning off in %@ s", "Vai desligar daqui a %@ s", "42"), "OK · " + s.t("Keep watching", "Continuar a ver"),
            .countdown(until: soon.addingTimeInterval(120), seconds: 180, IslandColors.violet), logo: false, icon: "moon.fill", color: IslandColors.violet)
        #else
        // Com o dedo e o rato têm botões (ver TouchIsland).
        add(s.r("update_whats_new", "9.9.9"), s.r("update_ready_label"), nil, logo: false, icon: "arrow.down",
            card: IslandCard(points: points, buttons: [button("update_now"), button("update_later")]))
        add(s.r("idle_prompt_title"), nil, nil, logo: false, icon: "tv", card: IslandCard(text: s.r("idle_prompt_sub", "42"), buttons: [button("idle_keep")], modal: true))
        add(s.t("Turning off in %@ s", "Vai desligar daqui a %@ s", "42"), nil, .countdown(until: soon.addingTimeInterval(120), seconds: 180, IslandColors.violet),
            logo: false, icon: "moon.fill", color: IslandColors.violet, card: IslandCard(buttons: [IslandButton(label: s.t("Keep watching", "Continuar a ver")) {}]))
        add(s.r("closed_unexpectedly"), nil, nil, logo: false, icon: "exclamationmark.bubble.fill",
            card: IslandCard(text: s.r("closed_unexpectedly_sub"),
                             buttons: [button("send_report"), button("not_now")]))
        #endif
        add(s.r("recording_overlap", "Two Friends on a Bridge"), nil, nil, logo: false, icon: "exclamationmark.triangle.fill", color: IslandColors.amber)
        return list
    }
}
#endif
