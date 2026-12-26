import Foundation
import GoatCore

/// Os textos da app. Por agora em inglês e português (o idioma das definições da conta, ou o do Apple TV).
struct Strings {
    /// As línguas do GoatTV Android (os mesmos códigos na conta).
    static let languages: [(code: String, name: String)] = [
        ("en", "English"), ("es", "Español"), ("pt-PT", "Português (PT)"), ("pt-BR", "Português (BR)"),
        ("fr", "Français"), ("de", "Deutsch"), ("it", "Italiano"), ("ru", "Русский"), ("tr", "Türkçe"),
        ("id", "Indonesia"), ("hi", "हिन्दी"), ("ar", "العربية"), ("zh-CN", "简体中文"), ("ja", "日本語"), ("ko", "한국어"),
        ("pl", "Polski"), ("nl", "Nederlands"), ("ro", "Română"), ("uk", "Українська"), ("el", "Ελληνικά"), ("sv", "Svenska"),
    ]

    /// O código em uso (um de [languages]).
    let lang: String
    /// Português (os textos em português estão escritos ao lado dos ingleses, no código).
    var pt: Bool { lang == "pt-PT" }

    init(language: String) {
        lang = Strings.resolve(language)
    }

    /// "auto" segue o Apple TV; o antigo "pt" é pt-PT; uma língua que não há fica em inglês.
    static func resolve(_ language: String) -> String {
        if language == "pt" { return "pt-PT" }
        if languages.contains(where: { $0.code == language }) { return language }
        for preferred in Locale.preferredLanguages {
            let l = preferred.lowercased()
            if l.hasPrefix("pt") { return l.contains("br") ? "pt-BR" : "pt-PT" }
            if l.hasPrefix("zh") { return "zh-CN" }
            if let match = languages.first(where: { l.hasPrefix($0.code.lowercased()) }) { return match.code }
        }
        return "en"
    }

    /// O texto na língua em uso: o português e o inglês estão no código; as outras línguas vêm da tabela
    /// (Translations.swift, com as traduções do GoatTV Android). [args] substituem `%@` (ou `%1$@`, `%2$@`…).
    func t(_ en: String, _ pt: String, _ args: String...) -> String {
        let text: String
        switch lang {
        case "en": text = en
        case "pt-PT": text = pt
        default:
            if let key = AndroidStrings.keyForEnglish[en], let translated = AndroidStrings.table[lang]?[key] {
                text = translated
            } else {
                text = Translations.table[lang]?[en] ?? (lang == "pt-BR" ? pt : en)
            }
        }
        return Strings.fill(text, args)
    }

    /// Um texto do GoatTV Android pelo nome do recurso (`err_playlist_bad_login_2`), na língua em uso.
    func r(_ key: String, _ args: String...) -> String {
        let text = AndroidStrings.table[lang]?[key] ?? AndroidStrings.table["en"]?[key] ?? key
        return Strings.fill(text, args)
    }

    /// O mesmo com os argumentos já numa lista (para quem os recebe de outra função).
    func r(_ key: String, list args: [String]) -> String {
        let text = AndroidStrings.table[lang]?[key] ?? AndroidStrings.table["en"]?[key] ?? key
        return Strings.fill(text, args)
    }

    /// Um plural do Android (`streams_limit`), com a forma da língua (as regras do Android/CLDR para o russo, o ucraniano,
    /// o polaco, o romeno e o árabe; nas outras, "one" com 1, senão "other"). Uma forma que a língua não tenha cai no "other".
    func plural(_ key: String, _ n: Int) -> String {
        let table = AndroidStrings.table[lang] ?? AndroidStrings.table["en"] ?? [:]
        let text = table[key + "_" + Strings.pluralCategory(lang, n)] ?? table[key + "_other"] ?? table[key + "_one"] ?? key
        return Strings.fill(text, ["\(n)"])
    }

    static func pluralCategory(_ lang: String, _ n: Int) -> String {
        let n10 = n % 10, n100 = n % 100
        switch lang {
        case "ru", "uk":
            if n10 == 1 && n100 != 11 { return "one" }
            if (2...4).contains(n10) && !(12...14).contains(n100) { return "few" }
            return "many"
        case "pl":
            if n == 1 { return "one" }
            if (2...4).contains(n10) && !(12...14).contains(n100) { return "few" }
            return "many"
        case "ro":
            if n == 1 { return "one" }
            return n == 0 || (1...19).contains(n100) ? "few" : "other"
        case "ar":
            if n == 0 { return "zero" }
            if n == 1 { return "one" }
            if n == 2 { return "two" }
            if (3...10).contains(n100) { return "few" }
            if (11...99).contains(n100) { return "many" }
            return "other"
        default:
            return n == 1 ? "one" : "other"
        }
    }

    static func fill(_ text: String, _ args: [String]) -> String {
        guard !args.isEmpty else { return text }
        var out = text
        for (i, a) in args.enumerated() { out = out.replacingOccurrences(of: "%\(i + 1)$@", with: a) }
        var next = 0
        while let r = out.range(of: "%@"), next < args.count {
            out.replaceSubrange(r, with: args[next])
            next += 1
        }
        return out
    }

    var locale: Locale { Locale(identifier: lang.replacingOccurrences(of: "-", with: "_")) }

    /// Uma data por extenso curto na língua da app ("12 mar. 2027").
    func date(ms: Int64) -> String {
        let f = DateFormatter()
        f.locale = locale
        f.dateStyle = .medium
        f.timeStyle = .none
        return f.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }

    /// "Até …" da assinatura da conta Xtream, ou nil se o fornecedor não diz quando acaba.
    func subscription(of account: XtreamAccount?) -> String? {
        guard let account, let ms = account.expiresAtMs else { return nil }
        return r(account.trial == true ? "subscription_trial_until" : "subscription_until", date(ms: ms))
    }

    // Ativação
    var activateOffline: String { t("No internet connection. Trying again…", "Sem ligação à internet. A tentar de novo…") }
    func activateServerError(_ code: Int) -> String { t("The server answered %@. Trying again…", "O servidor respondeu %@. A tentar de novo…", "\(code)") }

    // Carregar e erros
    func loading(_ name: String) -> String { t("Loading %@…", "A carregar %@…", "\(name)") }
    var noPlaylistsTitle: String { t("No playlists yet", "Ainda não há listas") }
    var noPlaylistsBody: String { t("Add a playlist at thegoat.systems and it will show up here.", "Junta uma lista em thegoat.systems e ela aparece aqui.") }
    var retry: String { t("Try again", "Tentar de novo") }
    var signOut: String { t("Sign out", "Terminar sessão") }
    var sessionEnded: String { t("You were signed out of your account.", "A sessão na tua conta terminou.") }
    var cancel: String { t("Cancel", "Cancelar") }

    func sourceError(_ e: Error) -> String {
        explainPlaylistError("", e).title
    }

    // Grupos e canais
    var favorites: String { t("★ Favourites", "★ Favoritos") }
    var recents: String { t("Recent", "Recentes") }
    /// A fila da Top Shelf com os últimos canais vistos. Em inglês e português escrito aqui; nas outras línguas, o
    /// "continuar a ver" do ecrã inicial do GoatTV Android.
    var continueWatching: String {
        switch lang {
        case "en": return "Continue watching"
        case "pt-PT": return "Continuar a ver"
        default: return r("home_continue")
        }
    }
    var all: String { t("All", "Todos") }
    var others: String { t("Others", "Outros") }
    var groups: String { t("Groups", "Grupos") }
    var playlists: String { t("Playlists", "Listas") }
    func channelCount(_ n: Int) -> String { n == 1 ? t("1 channel", "1 canal") : t("%@ channels", "%@ canais", "\(n)") }
    func channelName(_ n: String) -> String { t("Channel %@", "Canal %@", "\(n)") }
    var noGuideInfo: String { t("No information", "Sem informação") }
    var watchingNow: String { t("Watching now", "A ver agora") }
    var next: String { t("Next", "A seguir") }
    var now: String { t("Now", "Agora") }
    var addFavorite: String { t("Add to favourites", "Juntar aos favoritos") }
    var removeFavorite: String { t("Remove from favourites", "Tirar dos favoritos") }
    func favoriteAdded(_ name: String) -> String { t("%@ added to favourites", "%@ juntado aos favoritos", "\(name)") }
    func favoriteRemoved(_ name: String) -> String { t("%@ removed from favourites", "%@ tirado dos favoritos", "\(name)") }
    /// O que se diz de um grupo sem canais.
    func nothing(in group: String) -> String {
        group == SpecialCategory.favorites ? t("No favourites yet.\nHold OK on a channel to add it.", "Ainda não tens favoritos.\nMantém OK num canal para o juntar.") : noChannels
    }
    var noChannels: String { t("No channels in this group", "Não há canais neste grupo") }
    var account: String { t("Account", "Conta") }

    // Player
    var streamFailed: String { t("This channel isn't working right now. Trying again…", "Este canal não está a dar agora. A tentar de novo…") }
    var saveOffline: String { t("No internet: the change wasn't saved to the account.", "Sem internet: a alteração não ficou gravada na conta.") }
    func saveFailed(_ code: Int) -> String { t("Couldn't save to the account (%@).", "Não foi possível gravar na conta (%@).", "\(code)") }
}

extension String {
    /// Maiúsculas para títulos: como `uppercased()`, mas em grego sem os acentos ("Ήχος" → "ΗΧΟΣ"), como se escreve.
    var capitals: String {
        let upper = uppercased()
        guard upper.unicodeScalars.contains(where: { (0x370...0x3FF).contains($0.value) }) else { return upper }
        let plain: [Character: Character] = ["Ά": "Α", "Έ": "Ε", "Ή": "Η", "Ί": "Ι", "Ό": "Ο", "Ύ": "Υ", "Ώ": "Ω"]
        return String(upper.map { plain[$0] ?? $0 })
    }
}

/// Os textos do GoatTV Android (Resources/android_strings.json, gerado por scripts/import-android-strings.py).
enum AndroidStrings {
    static let table: [String: [String: String]] = {
        guard let url = Bundle.main.url(forResource: "android_strings", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let json = try? JSONDecoder().decode([String: [String: String]].self, from: data) else { return [:] }
        // Os ecrãs largos (iPad e Mac) têm textos a mais, e num Mac alguns são outros: contam por cima. (Cada app só traz os ficheiros dela.)
        return ["wide_strings", "mac_strings"].reduce(json) { all, name in
            guard let url = Bundle.main.url(forResource: name, withExtension: "json"), let data = try? Data(contentsOf: url),
                  let texts = try? JSONDecoder().decode([String: [String: String]].self, from: data) else { return all }
            return all.merging(texts) { $0.merging($1) { _, mine in mine } }
        }
    }()

    /// Texto inglês (com %@ no lugar dos valores) → nome do recurso: os textos iguais aos do Android usam as
    /// traduções dele.
    static let keyForEnglish: [String: String] = {
        var map: [String: String] = [:]
        for (key, value) in table["en"] ?? [:] {
            let normalized = value.replacingOccurrences(of: #"%\d\$@"#, with: "%@", options: .regularExpression)
            if map[normalized] == nil { map[normalized] = key }
        }
        return map
    }()
}


extension Strings {
    /// As opções do aspeto das legendas ("subtitle_size", "subtitle_style" ou "subtitle_position"), com os textos:
    /// as mesmas do Android (SettingsCatalog), nas Definições e no atalho do painel das legendas.
    func subtitleLookOptions(_ key: String) -> [(value: String, label: String)] {
        switch key {
        case "subtitle_size":
            return [(Prefs.SubtitleSize.small, r("size_small")), (Prefs.SubtitleSize.normal, r("size_normal")),
                    (Prefs.SubtitleSize.large, r("size_large")), (Prefs.SubtitleSize.extraLarge, r("size_extra_large"))]
        case "subtitle_style":
            return [(Prefs.SubtitleStyle.whiteShadow, r("subtitle_style_white_shadow")), (Prefs.SubtitleStyle.whiteBox, r("subtitle_style_white_box")),
                    (Prefs.SubtitleStyle.yellowShadow, r("subtitle_style_yellow_shadow")), (Prefs.SubtitleStyle.yellowBox, r("subtitle_style_yellow_box"))]
        default:
            return [(Prefs.SubtitlePosition.normal, r("subtitle_position_normal")), (Prefs.SubtitlePosition.raised, r("subtitle_position_raised"))]
        }
    }

    /// As opções de um ajuste da imagem ("picture_brightness", "picture_contrast", "picture_saturation": −5 a +5;
    /// "picture_sharpness": 0 a 5), com os textos do Android (SettingsCatalog.pictureLabel): "+2", "−3", e o 0 "Desligado".
    func pictureOptions(_ key: String) -> [(value: Int, label: String)] {
        let range = key == "picture_sharpness" ? PictureAdjust.sharpnessRange : PictureAdjust.range
        return range.map { v in (v, v == 0 ? r("off") : v > 0 ? "+\(v)" : "−\(abs(v))") }
    }
}

extension Prefs {
    /// O valor de um ajuste da imagem, pela chave das definições.
    func pictureValue(_ key: String) -> Int {
        switch key {
        case "picture_brightness": return pictureBrightness
        case "picture_contrast": return pictureContrast
        case "picture_saturation": return pictureSaturation
        default: return pictureSharpness
        }
    }

    /// "Repor a imagem": os quatro ajustes no 0, para gravar de uma vez (AppModel.setPrefs).
    static var pictureReset: [String: JSON?] {
        var values: [String: JSON?] = [:]
        for key in pictureKeys { values[key] = JSON.number(0) }
        return values
    }
}
