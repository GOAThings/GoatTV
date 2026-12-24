/// As teclas do leitor, as mesmas do Windows. (Quem as ouve é de cada aparelho, ver PlayerKeys.)
enum PlayerKey: Equatable {
    case pause, back, forward, louder, quieter, mute, previousChannel, nextChannel, lastChannel, record
    case fullScreen, smallWindow, channels, guide, choose, leave
    /// Um algarismo do número de um canal.
    case digit(Int)
}

extension PopKey {
    /// A mesma tecla, para o popup que está aberto. (As setas para cima e para baixo são o volume sem ele.)
    init?(_ key: PlayerKey) {
        switch key {
        case .louder: self = .up
        case .quieter: self = .down
        case .back: self = .left
        case .forward: self = .right
        case .choose, .pause: self = .enter
        case .leave, .lastChannel: self = .back
        default: return nil
        }
    }
}
