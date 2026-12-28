import GoatCore
import SwiftUI

/// O que está nos popups do leitor, uma vez para todos os aparelhos: as faixas, o atraso do som, as legendas e a imagem. Cada um só diz onde os abre.
@MainActor
enum PopPages {
    /// As faixas de som de [player] e, numa página delas, o atraso do som.
    static func audio(_ model: AppModel, _ player: PlayerEngine, _ at: String?) -> PopPage {
        let s = model.strings, now = model.prefs.audioDelayMs
        // (O nome da definição tem a explicação entre parêntesis: aqui não cabe.)
        let title = s.r("audio_delay").prefix { $0 != "(" && $0 != "（" }.trimmingCharacters(in: .whitespaces)
        func label(_ ms: Int) -> String { ms == 0 ? s.r("off") : String(format: "%+d ms", ms) }
        guard at == nil else {
            return PopPage(title: title, icon: "music.note", items: Prefs.audioDelayOptions.map { ms in
                PopItem(id: "delay\(ms)", title: label(ms), on: ms == now, after: .show) { model.setPref("audio_delay_ms", .number(Double(ms))) }
            })
        }
        let tracks = player.audioTracks.map { track in PopItem(id: "track\(track.id)", title: track.name, on: track.id == player.currentAudio, after: .show) { player.selectAudio(track.id) } }
        let delay = PopItem(id: "delay", title: title, value: now == 0 ? nil : label(now), into: "delay")
        return PopPage(title: s.r("audio"), icon: "music.note", items: tracks + [delay])
    }

    static let sleepTimes: [Int] = [15, 30, 45, 60, 90, 120]

    /// O temporizador: desligado, no fim do que está a dar (com a hora), ou daqui a quanto tempo.
    static func sleep(_ model: AppModel) -> PopPage {
        let s = model.strings
        var items = [PopItem(id: "off", title: s.r("off"), on: model.sleepAt == nil, after: .show) { model.setSleepTimer(nil) }]
        if let end = model.sleepEnd {
            items.append(PopItem(id: "programme", title: s.r("sleep_programme"), value: AppModel.time(end.atMs), on: model.sleepUntil == end.id) { model.sleepAfter(end) })
        }
        items += Self.sleepTimes.map { minutes in PopItem(id: "\(minutes)", title: s.r("minutes", "\(minutes)")) { model.setSleepTimer(minutes) } }
        return PopPage(title: s.r("sleep_timer"), icon: "moon.fill", items: items)
    }

    /// As legendas de [player], e o aspeto delas: ao lado da imagem, que mostra logo o que se escolhe.
    static func subtitles(_ model: AppModel, _ player: PlayerEngine) -> RoomPage {
        let s = model.strings, prefs = model.prefs
        // (Só com o "Desligadas" não há nada para escolher.)
        let tracks = player.subtitleTracks.count > 1 ? player.subtitleTracks : []
        var rows = tracks.map { track in
            let on = track.id == player.currentSubtitle
            return RoomRow(id: "track\(track.id)", title: track.id < 0 ? s.r("subtitles_off") : track.name, kind: .pick(on: on) { player.selectSubtitle(track.id) })
        }
        let looks: [(key: String, now: String, look: (String) -> RoomMark.Look)] = [
            ("subtitle_size", prefs.subtitleSize, { .size($0) }), ("subtitle_style", prefs.subtitleStyle, { .style($0) }), ("subtitle_position", prefs.subtitlePosition, { .position($0) }),
        ]
        for (i, one) in looks.enumerated() {
            let options = s.subtitleLookOptions(one.key), key = one.key
            rows.append(RoomRow(id: key, title: s.r(key.replacingOccurrences(of: "subtitle_", with: "subtitle_look_")), apart: i == 0, kind: .marks(options.map { RoomMark(label: $0.label, look: one.look($0.value)) },
                                                                                     chosen: options.firstIndex { $0.value == one.now } ?? 0) { model.setPref(key, .string(options[$0].value)) }))
        }
        return RoomPage(title: s.r("subtitles"), icon: "captions.bubble", rows: rows, note: tracks.isEmpty ? s.r("no_tracks") : nil, sample: s.r("subtitles"))
    }

    /// O brilho, o contraste, as cores e a nitidez, também ao lado da imagem.
    static func picture(_ model: AppModel) -> RoomPage {
        let s = model.strings, prefs = model.prefs
        let values = [("picture_brightness", prefs.pictureBrightness), ("picture_contrast", prefs.pictureContrast), ("picture_saturation", prefs.pictureSaturation),
                      ("picture_sharpness", prefs.pictureSharpness)]
        var rows = values.map { key, value in
            let options = s.pictureOptions(key), first = options.first?.value ?? 0, last = options.last?.value ?? 0
            return RoomRow(id: key, title: s.r(key), kind: .scale(first...max(first, last), value: value, label: { v in options.first { $0.value == v }?.label ?? "\(v)" }) {
                model.setPref(key, .number(Double($0)))
            })
        }
        rows.append(RoomRow(id: "reset", title: s.r("picture_reset"), apart: true, kind: .run(enabled: values.contains { $0.1 != 0 }) { model.setPrefs(Prefs.pictureReset) }))
        return RoomPage(title: s.r("picture_section"), icon: "slider.horizontal.3", rows: rows)
    }
}
