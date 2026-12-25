import GoatCore
import SwiftUI

/// Os botões laterais da coluna dos grupos (Definições → Aspeto → Botões laterais), como no Android: o ícone, o nome
/// e as secções da escolha. O que cada um faz está no player (PlayerScreen.runSideButton). Os ids são os do Android
/// (ficam na conta, valem nas duas apps). No ator principal: os nomes leem o modelo.
@MainActor
enum SideActions {
    static let refreshGuide = "refresh_guide", reloadChannels = "reload_channels", reconnect = "reconnect"
    static let aspect = "aspect", audioLevel = "audio_level", deinterlace = "deinterlace"
    static let nextTheme = "next_theme", lockAgain = "lock_again"
    static let playlistPrefix = "playlist:"
    static let hlsQuality = "hls_quality"
    /// "group:<lista>|<grupo>": abre esse grupo (muda de lista antes, se for de outra).
    static let groupPrefix = "group:"

    /// As secções da escolha, pela ordem do Android (sem "Ligação" e "Guardar imagem", que aqui não há).
    static func sections(_ s: Strings) -> [(id: String, title: String, actions: [String])] {
        [
            ("fix", s.r("side_section_fix"), [refreshGuide, reloadChannels, reconnect]),
            ("picture", s.r("side_section_picture"), ["audio", "subtitles", aspect, audioLevel, deinterlace, hlsQuality]),
            ("watching", s.r("side_section_watching"),
             ["previous", "favorite", "guide", "search", "recordings", "record", "sleep"] + (SportsEngine.enabled ? ["sports"] : [])),
            ("switches", s.r("side_section_switches"), [nextTheme, lockAgain]),
        ]
    }

    static func playlistId(_ action: String) -> String? {
        guard action.hasPrefix(playlistPrefix) else { return nil }
        let id = String(action.dropFirst(playlistPrefix.count))
        return id.isEmpty ? nil : id
    }

    /// A lista e o grupo de "group:<lista>|<grupo>", ou nil.
    static func groupOf(_ action: String) -> (playlist: String, group: String)? {
        guard action.hasPrefix(groupPrefix) else { return nil }
        let rest = action.dropFirst(groupPrefix.count)
        guard let bar = rest.firstIndex(of: "|"), bar != rest.startIndex, rest.index(after: bar) != rest.endIndex else { return nil }
        return (String(rest[..<bar]), String(rest[rest.index(after: bar)...]))
    }

    static func group(_ playlist: String, _ group: String) -> String { groupPrefix + playlist + "|" + group }

    static func symbol(_ action: String) -> String {
        switch action {
        case refreshGuide: return "arrow.clockwise"
        case reloadChannels: return "arrow.triangle.2.circlepath"
        case reconnect: return "arrow.counterclockwise"
        case aspect: return "aspectratio"
        case audioLevel: return "waveform"
        case deinterlace: return "slider.horizontal.3"
        case hlsQuality: return "dial.medium"
        case nextTheme: return "paintpalette"
        case lockAgain: return "lock.fill"
        case "connection": return "wifi"
        case "audio": return "speaker.wave.2.fill"
        case "subtitles": return "captions.bubble.fill"
        case "previous": return "clock.arrow.circlepath"
        case "favorite": return "star.fill"
        case "guide": return "calendar"
        case "search": return "magnifyingglass"
        case "recordings": return "film.stack"
        case "record": return "record.circle"
        case "sleep": return "moon.zzz.fill"
        case "sports": return "sportscourt"
        default: return groupOf(action) != nil ? "list.bullet.rectangle" : "list.bullet"
        }
    }

    static func label(_ action: String, _ model: AppModel) -> String {
        let s = model.strings
        switch action {
        case refreshGuide: return s.r("refresh_epg")
        case reloadChannels: return s.r("reload_channels")
        case reconnect: return s.r("side_reconnect")
        case aspect: return s.r("aspect")
        case audioLevel: return s.r("audio_level")
        case deinterlace: return s.r("deinterlace")
        case hlsQuality: return s.r("hls_quality")
        case nextTheme: return s.r("side_next_theme")
        case lockAgain: return s.r("side_lock_again")
        case "connection": return s.r("connection")
        case "save_picture": return s.r("save_picture")
        case "audio": return s.r("audio")
        case "subtitles": return s.r("subtitles")
        case "previous": return s.r("key_action_last")
        case "favorite": return s.r("favorite")
        case "guide": return s.r("guide")
        case "search": return s.r("search")
        case "recordings": return s.r("recordings")
        case "record": return s.r("record")
        case "sleep": return s.r("sleep_timer")
        case "sports": return s.r("sports_hub")
        default:
            if let g = groupOf(action) {
                if model.content?.playlist.id == g.playlist, let name = model.groups.first(where: { $0.id == g.group })?.name { return name }
                let list = model.playlists.first { $0.id == g.playlist }?.name
                return list.map { $0 + ": " + s.r("side_open_group") } ?? s.r("side_open_group")
            }
            guard let id = playlistId(action) else { return action }
            return model.playlists.first { $0.id == id }?.name ?? s.r("side_open_playlist")
        }
    }

    static let aspects = [Prefs.Aspect.fit, Prefs.Aspect.zoom, Prefs.Aspect.fill]
    static let audioLevels = ["off", "level", "night"]
    static let deinterlaces = ["yadif2x", "yadif", "off"]
    static let themes = Prefs.Themes.all

    static func next(_ order: [String], after current: String) -> String {
        let i = order.firstIndex(of: current) ?? -1
        return order[(i + 1) % order.count]
    }

    static func valueName(_ action: String, _ value: String, _ s: Strings) -> String {
        switch (action, value) {
        case (aspect, Prefs.Aspect.zoom): return s.r("aspect_zoom")
        case (aspect, Prefs.Aspect.fill): return s.r("aspect_fill")
        case (aspect, _): return s.r("aspect_fit")
        case (audioLevel, "level"): return s.r("audio_level_level")
        case (audioLevel, "night"): return s.r("audio_level_night")
        case (deinterlace, "yadif2x"): return s.r("deinterlace_smooth")
        case (deinterlace, "yadif"): return s.r("deinterlace_normal")
        case (nextTheme, _): return themeName(value, s)
        default: return s.r("off")
        }
    }

    static func themeName(_ theme: String, _ s: Strings) -> String { s.r(themeText(theme)) }

    /// Uma linha a dizer como é, para a página Tema.
    static func themeSub(_ theme: String, _ s: Strings) -> String { s.r(themeText(theme) + "_sub") }

    private static func themeText(_ theme: String) -> String {
        switch theme {
        case Prefs.PanelLook.shadow, Prefs.PanelLook.solid: return "panel_style_" + theme
        case Prefs.ListStyle.island, Prefs.ListStyle.beside, Prefs.ListStyle.top: return "list_style_" + theme
        default: return "panel_style_glass"
        }
    }

    /// Na escolha: os valores por onde a ação vai passando.
    static func cycleHint(_ action: String, _ s: Strings) -> String? {
        let order: [String]
        switch action {
        case aspect: order = aspects
        case audioLevel: order = audioLevels
        case deinterlace: order = deinterlaces
        case nextTheme: order = themes
        default: return nil
        }
        return order.map { valueName(action, $0, s) }.joined(separator: " → ")
    }
}
