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
            let edges = geo.safeAreaInsets
            IslandView().environment(\.islandFit, Self.fit(width: geo.size.width + edges.leading + edges.trailing, height: geo.size.height + edges.top + edges.bottom, top: edges.top))
        }
    }

    /// Logo por baixo da barra do sistema. O texto fica do tamanho do dos menus de cada aparelho.
    private static func fit(width: CGFloat, height: CGFloat, top: CGFloat) -> IslandFit {
        let narrow = width < 600, size: CGFloat = Desktop.on ? 0.52 : (narrow ? 0.46 : 0.5), below = (Desktop.on ? 0 : top) + 8
        // Num iPhone com a ilha verdadeira, ao alto, a nossa sai dela, com as medidas das do sistema.
        if let camera = camera(width: width, height: height, top: top) {
            return IslandFit(size: size, top: camera.minY, side: 11, line: width - 2 * 52, card: width - 22, button: 40, screen: width, tall: height, touch: true, camera: camera, below: below)
        }
        // Num iPhone ao alto, uma linha deixa ver os botões nas pontas do vídeo.
        return IslandFit(size: size, top: below, side: 12, line: narrow ? width - 2 * 52 : 1120 * size, card: min(840 * size, width - 24),
                         button: Desktop.touch(34), screen: width - (narrow ? 2 * 40 : 0), tall: height, touch: true)
    }

    /// Onde está a ilha verdadeira. (O sistema não o diz a uma app: conhece-se pela altura da barra das horas, que nesses iPhones é de 59 para cima, e começa
    /// 48 antes do fim dela. Com o ecrã em "zoom" as contas são outras, e fica tudo como nos que não a têm. Deitado, ela está de lado.)
    private static func camera(width: CGFloat, height: CGFloat, top: CGFloat) -> CGRect? {
        #if os(iOS)
        guard UIDevice.current.userInterfaceIdiom == .phone, width < 500, width < height, (59...70).contains(top) else { return nil }
        return CGRect(x: (width - 126) / 2, y: top - 48, width: 126, height: 37)
        #else
        return nil
        #endif
    }
}

/// O que se diz na ilha enquanto dura: um canal a abrir ou a voltar, as perguntas das gravações, os lembretes, o temporizador e "ainda estás a
/// ver?". [watching]: o canal está em grande; noutra página a ligação dele não interessa. [trouble]: o que se pode fazer quando ele não abre.
struct TouchNotices: View {
    @Environment(AppModel.self) private var model
    let watching: Bool
    let trouble: ChannelTrouble
    let reminder: AppModel.Reminder?
    let onReminder: (Bool) -> Void
    @State private var sleepLeft: Int?
    @State private var stopping = false

    var body: some View {
        let player = model.player, away = !watching || !model.extras.isEmpty, playing = player.state == .playing
        ZStack {
            ConnectionNotice(connecting: (player.state == .opening || player.reconnects > 0) && !player.timeshift.shifted, hidden: away, trouble: trouble)
            SwitchNotice()
            AiredNotice(say: !watching)
            PlannedRecordingNotice()
            SleepNotice(seconds: sleepLeft)
            StillWatchingNotice()
            ReminderNotice(reminder: reminder, onAnswer: onReminder)
            NetHintNotice(shown: stopping && watching, actions: stopActions, onClose: { stopping = false })
            SmallNotices(archive: playing ? model.catchup.map { $0.recording == nil ? "CATCH-UP" : model.strings.r("recordings_recorded") } : nil,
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

/// Uma versão nova: primeiro uma linha, que não se mete no caminho; com um toque desce para o meio e diz o que traz. Sem resposta sai ao fim de um bocado
/// (está nas Definições).
struct UpdateNotice: View {
    @Environment(AppModel.self) private var model
    let onUpdate: () -> Void
    @State private var open = false

    var body: some View {
        MiddleNotice(key: "update", kind: open ? .card : .update, line: line, question: question)
            .onChange(of: model.updateNotice) { open = false }
            .task(id: open ? nil : model.updateNotice?.version) {
                guard !open, model.updateNotice != nil else { return }
                try? await Task.sleep(for: .seconds(40))
                if !Task.isCancelled { model.dismissUpdateNotice() }
            }
    }

    private var line: IslandPart? {
        guard !open, let notice = model.updateNotice else { return nil }
        let s = model.strings
        return IslandPart(key: "update", title: s.r("update_new"), sub: s.r("update_whats_new", notice.version), icon: "arrow.down", iconColor: IslandColors.blue,
                          tap: IslandTap { open = true })
    }

    private var question: MiddleQuestion? {
        guard let notice = model.updateNotice else { return nil }
        let s = model.strings, app = model, go = onUpdate
        return MiddleQuestion(title: s.r("update_whats_new", notice.version), icon: "arrow.down", points: Array(notice.highlights.prefix(4)), buttons: [PopButton(label: s.r("update_now")) {
            app.dismissUpdateNotice()
            go()
        }, PopButton(label: s.r("update_later")) { app.dismissUpdateNotice() }], shade: 0.46, onBack: { app.dismissUpdateNotice() })
    }
}

extension IslandHost {
    /// Uma tecla do teclado, se for do que a ilha tem à vista.
    func press(_ key: PlayerKey) -> Bool {
        if key == .leave, let card = big?.part.card {
            card.onBack()
            return true
        }
        guard hasKeys, big?.part.panel != nil else { return false }
        if case .digit(let n) = key { return digit(n) || modal }
        // (É a de apagar.)
        if key == .lastChannel { return erase() || modal }
        switch PopKey(key) {
        case .left: return move(-1, 0)
        case .right: return move(1, 0)
        case .up: return move(0, -1)
        case .down: return move(0, 1)
        case .enter: press()
        case .back:
            guard hasBack else { return modal }
            back()
        case nil: return modal
        }
        return true
    }
}
