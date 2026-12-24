import GoatCore
import SwiftUI

/// O número de um canal a escrever-se no teclado: a ilha mostra-o com o canal dele, que abre ao fim de um instante ou com o Enter.
@MainActor @Observable
final class NumberEntry {
    @ObservationIgnored private var digits = ""
    @ObservationIgnored private var task: Task<Void, Never>?

    private static let key = "number"

    var typing: Bool { !digits.isEmpty }

    /// [open]: abre o canal.
    func type(_ digit: Int, _ model: AppModel, open: @escaping (Channel) -> Void) {
        guard digits.count < 5, typing || digit != 0 else { return }
        digits += "\(digit)"
        let number = Int(digits) ?? 0, all = model.channels(in: SpecialCategory.all), channel = all.first { $0.num == number }
        model.island.restart(.number, IslandPart(key: Self.key, title: channel?.name ?? "—", sub: channel.flatMap { model.onNow($0).now?.title }, channel: channel, digits: digits))
        // Sem nenhum canal com mais algarismos não se espera por eles.
        let more = all.contains { $0.num >= number * 10 }
        task?.cancel()
        task = Task {
            if more { try? await Task.sleep(for: .seconds(1.6)) }
            if !Task.isCancelled { enter(model, open: open) }
        }
    }

    /// Já não se espera por mais.
    func enter(_ model: AppModel, open: (Channel) -> Void) {
        guard let number = Int(digits) else { return }
        let channel = model.channels(in: SpecialCategory.all).first { $0.num == number }
        // (Fica até o canal começar a abrir: a ilha passa de um para o outro sem fechar.)
        clear(model, stay: channel == nil ? 0 : 900)
        if let channel { open(channel) } else { model.showToast(model.strings.r("no_channel_number", "\(number)"), .warning) }
    }

    func clear(_ model: AppModel, stay: Int64 = 0) {
        task?.cancel()
        digits = ""
        model.island.finish(Self.key, stay: stay)
    }
}
