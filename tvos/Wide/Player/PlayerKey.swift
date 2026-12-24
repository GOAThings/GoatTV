/// As teclas do leitor, as mesmas do Windows. (Quem as ouve é de cada aparelho, ver PlayerKeys.)
enum PlayerKey: Equatable {
    case pause, back, forward, louder, quieter, mute, previousChannel, nextChannel, lastChannel, record
    case fullScreen, smallWindow, channels, guide, choose, leave
    /// Um algarismo do número de um canal.
    case digit(Int)
}
