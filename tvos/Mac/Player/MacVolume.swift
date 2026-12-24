import GoatCore
import SwiftUI

/// O volume da app: vale para todos os canais e fica guardado neste Mac. (O do sistema não se mexe.)
@MainActor @Observable
final class MacVolume {
    static let shared = MacVolume()
    private static let key = "volume"

    private(set) var level: Double
    private(set) var muted = false
    /// Conta as mudanças, para o ecrã o mostrar um instante também com os botões escondidos.
    private(set) var changes = 0

    private init() { level = min(1, max(0, UserDefaults.standard.object(forKey: Self.key) as? Double ?? 1)) }

    func set(_ next: Double) {
        level = min(1, max(0, next))
        muted = false
        changes += 1
        UserDefaults.standard.set(level, forKey: Self.key)
    }

    /// Um passo de 5 %.
    func step(up: Bool) { set((level * 20).rounded() / 20 + (up ? 0.05 : -0.05)) }

    func mute() {
        muted.toggle()
        changes += 1
    }

    /// O ouvido não ouve metade em 0,5: o volume sobe devagar no princípio.
    var gain: Float { muted ? 0 : Float(level * level) }

    /// O que se vê: a zero sem som.
    var shown: Double { muted ? 0 : level }
    var symbol: String { shown == 0 ? "speaker.slash.fill" : (shown < 0.5 ? "speaker.wave.1.fill" : "speaker.wave.2.fill") }
}

extension View {
    /// Põe o volume em todos os leitores. (É o ganho que só a abertura "TV antiga" da Apple TV usa: num Mac não há abertura dessas.)
    func appVolume(_ model: AppModel) -> some View {
        onChange(of: MacVolume.shared.gain, initial: true) { _, gain in
            for player in [model.player] + model.extraPlayers { player.openingGain = gain }
        }
    }
}

/// As teclas do som. Diz se a usou.
@MainActor
func soundKey(_ key: PlayerKey) -> Bool {
    switch key {
    case .louder, .quieter: MacVolume.shared.step(up: key == .louder)
    case .mute: MacVolume.shared.mute()
    default: return false
    }
    return true
}

/// O altifalante e a barra do volume, no fim da barra dos botões.
struct VolumeControl: View {
    let onTouch: () -> Void

    var body: some View {
        let volume = MacVolume.shared
        HStack(spacing: 2) {
            Button { volume.mute(); onTouch() } label: {
                Image(systemName: volume.symbol).font(.system(size: 15, weight: .semibold)).frame(width: 34, height: 40).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            GeometryReader { geo in
                let width = geo.size.width, x = (width - 12) * volume.shown
                ZStack(alignment: .leading) {
                    Capsule().fill(OnPicture.text.opacity(0.28)).frame(height: 4)
                    Capsule().fill(OnPicture.text).frame(width: x + 6, height: 4)
                    Circle().fill(OnPicture.text).frame(width: 12, height: 12).offset(x: x)
                }
                .frame(maxHeight: .infinity)
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 0).onChanged {
                    volume.set(($0.location.x - 6) / (width - 12))
                    onTouch()
                })
            }
            .frame(width: 84, height: 40)
        }
        .foregroundStyle(OnPicture.text)
        // Da esquerda para a direita em todas as línguas.
        .environment(\.layoutDirection, .leftToRight)
    }
}
