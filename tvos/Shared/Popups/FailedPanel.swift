import CoreImage
import GoatCore
import SwiftUI

/// O que o ecrã sabe fazer quando o canal não abre: cada um diz aqui o que tem (o que não se pode, ou já está à vista, não).
@MainActor @Observable
final class ChannelTrouble {
    private(set) var backup = false
    private(set) var others = false
    /// Já está aberta outra coisa que o resolve, ou que o tapa: a ilha volta a ser só uma linha.
    private(set) var busy = false
    @ObservationIgnored var onBackup: () -> Void = {}
    @ObservationIgnored var onOthers: () -> Void = {}

    func set(backup: Bool? = nil, others: Bool? = nil, busy: Bool? = nil) {
        if let backup, self.backup != backup { self.backup = backup }
        if let others, self.others != others { self.others = others }
        if let busy, self.busy != busy { self.busy = busy }
    }
}

extension AppModel {
    /// O canal não abre: falhou, ou está a tentar outra vez sozinho depois de falhar.
    var stuck: Bool { playbackError != nil && (player.state == .failed || player.state == .opening && playbackRetry > 0) }
}

/// Um canal que não abre: o botão em que se está, e o que já se sabe.
@MainActor @Observable
final class FailedCard: IslandKeys {
    @ObservationIgnored let choice = PopChoice()
    /// Primeiro vê-se só a linha; daí a um instante a ilha desce com o resto.
    var open = false
    var explaining = false

    func move(_ dx: Int, _ dy: Int) -> Bool { choice.move(dx, dy) }
    func ok() { choice.pick() }
}

/// O cartão que desce para o meio da imagem: quanto falta para a próxima tentativa, o que se passa, e o que se pode fazer.
struct FailedPanel: View {
    @Environment(AppModel.self) private var model
    let card: FailedCard
    let channel: Channel
    let trouble: ChannelTrouble
    /// A última falha: enquanto a ilha se fecha já não há nenhuma, e o cartão ainda se vê.
    @State private var last: ErrorInfo?

    var body: some View {
        let s = model.strings, info = model.playbackError ?? last, analysing = model.playbackStatus == s.r("analysing_error")
        MiddleCard(title: s.r("channel_not_opening", channel.name), choice: card.choice, buttons: buttons(info)) { Waiting(size: $0) } info: {
            CardText(text: analysing ? s.r("analysing_error") : info.map(sentence) ?? "", first: true)
            if model.playbackRetry > 0 { CardText(text: s.r("tries_by_itself")) }
            if card.explaining { ForEach(Array((info?.fixes ?? []).enumerated()), id: \.offset) { CardPoint(text: $1) } }
        }
        .onChange(of: model.playbackError, initial: true) { _, now in if let now { last = now } }
    }

    private func sentence(_ info: ErrorInfo) -> String {
        [info.title, info.cause].compactMap { $0?.trimmingCharacters(in: CharacterSet(charactersIn: ". ")) }.joined(separator: ". ") + "."
    }

    private func buttons(_ info: ErrorInfo?) -> [PopButton] {
        let s = model.strings, app = model, card = self.card, trouble = self.trouble
        var all = [PopButton(label: s.r("retry")) { app.retryPlayback() }]
        if trouble.backup { all.append(PopButton(label: s.r("backup_channel")) { trouble.onBackup() }) }
        if trouble.others { all.append(PopButton(label: s.r("other_channels")) { trouble.onOthers() }) }
        if info?.fixes.isEmpty == false, !card.explaining { all.append(PopButton(label: s.r("how_to_fix")) { card.explaining = true }) }
        return all
    }

    /// Um anel com os segundos que faltam para tentar outra vez; a tentar, às voltas; sem mais tentativas, o sinal de que falhou.
    private struct Waiting: View {
        @Environment(AppModel.self) private var model
        let size: CGFloat

        var body: some View {
            let player = model.player
            if player.state == .opening {
                SpinningRing(color: IslandColors.amber, size: size, thick: 0.06)
            } else if model.playbackRetry > 0, let at = player.nextTryAt, player.retryDelay > 0 {
                TimelineView(.animation) { timeline in
                    let left = max(0, at.timeIntervalSince(timeline.date))
                    ZStack {
                        PopRing(color: IslandColors.amber, part: CGFloat(left / player.retryDelay), size: size, thick: 0.06)
                        Text("\(Int(left.rounded(.up)))").font(.goat(size: size * 0.355, weight: .bold).monospacedDigit()).foregroundStyle(.white)
                    }
                }
            } else {
                CardMark(icon: "exclamationmark.triangle.fill", color: IslandColors.failed, size: size)
            }
        }
    }
}

/// Por trás de um canal que não abre: a imagem do programa (sem ela, a última que se viu nele), desfocada e escura, ou só preto. Quando ele abre desfaz-se.
struct BehindFailure: View {
    @Environment(AppModel.self) private var model
    /// Vai buscar a imagem do canal; nil: não há nenhuma.
    let picture: @MainActor (Channel, EpgEntry?) async -> CGImage?
    @State private var soft: CGImage?
    /// O canal dela.
    @State private var of: String?

    var body: some View {
        let stuck = model.stuck, channel = model.current
        ZStack {
            if stuck {
                ZStack {
                    Color.black
                    if let soft, of == channel?.key {
                        GeometryReader { geo in
                            Image(decorative: soft, scale: 1).resizable().scaledToFill().frame(width: geo.size.width, height: geo.size.height).clipped()
                        }
                        .overlay(Color.black.opacity(0.68))
                        .transition(.opacity)
                    }
                }
                .transition(.opacity)
            }
        }
        .animation(.easeOut(duration: stuck ? 0.35 : 0.45), value: stuck)
        .animation(.easeOut(duration: 0.35), value: of)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .task(id: stuck ? channel?.key : nil) {
            guard stuck, let channel, of != channel.key else { return }
            guard let found = await picture(channel, Guide.nowNext(model.programmes(for: channel), now: nowMs()).now) else { return }
            let made = await Task.detached(priority: .userInitiated) { Self.blurred(found) }.value
            if !Task.isCancelled { (soft, of) = (made, channel.key) }
        }
    }

    /// Desfoca-se uma vez, numa cópia pequena: esticada, custa o mesmo que qualquer imagem.
    nonisolated private static func blurred(_ image: CGImage) -> CGImage? {
        let scale = 320 / CGFloat(max(1, image.width))
        let small = CIImage(cgImage: image).transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        return CIContext().createCGImage(small.clampedToExtent().applyingGaussianBlur(sigma: 9), from: small.extent)
    }
}
