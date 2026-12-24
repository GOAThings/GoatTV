import Foundation
import GoatCore

/// De que é um aviso curto: daqui vem o símbolo dele na ilha da TV.
enum NoticeMark {
    case info, done, warning, star, unstar, record, bell, off, sleep, aspect, sound, picture, theme, quality, source
}

/// Um aviso curto da app (como o AppNotice do Android). [text] é a frase inteira, a que o iPhone mostra. Na TV a ilha mostra, quando há,
/// [title] e [sub] em duas linhas, com o logótipo de [channel] ou o símbolo de [mark].
struct AppNotice {
    let text: String
    let mark: NoticeMark
    let channel: Channel?
    let title: String?
    let sub: String?
    /// O mesmo assunto outra vez muda o aviso no sítio, em vez de esperar por este.
    let key: String

    init(_ text: String, _ mark: NoticeMark = .info, channel: Channel? = nil, title: String? = nil, sub: String? = nil, key: String? = nil) {
        self.text = text
        self.mark = mark
        self.channel = channel
        self.title = title
        self.sub = sub
        self.key = key ?? text
    }

    /// "Gravação guardada: Telejornal": o que aconteceu e, por baixo, a quê ([name]) e mais alguma coisa ([more]).
    static func of(_ text: String, _ name: String, _ mark: NoticeMark, channel: Channel? = nil, more: String? = nil, key: String) -> AppNotice {
        AppNotice(text, mark, channel: channel, title: IslandRule.title(text, name: name), sub: [name, more].compactMap { $0 }.joined(separator: " · "), key: key)
    }

    /// Uma definição que mudou: o nome dela e o valor.
    static func value(_ name: String, _ value: String, _ mark: NoticeMark) -> AppNotice {
        AppNotice("\(name): \(value)", mark, title: name, sub: value, key: name)
    }
}
