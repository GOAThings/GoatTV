import SwiftUI
import UIKit

/// ← e → do comando enquanto estão carregados: [down] logo ao carregar, [held] de pouco em pouco enquanto não se largam (true: para a frente), e [up] ao
/// largar. Só vê: a tecla segue para quem é, e um deslize no comando não conta.
struct HeldArrows: UIViewRepresentable {
    let first: Double
    let every: Double
    let down: () -> Void
    let held: (Bool) -> Void
    let up: () -> Void

    func makeUIView(context: Context) -> Catcher { Catcher() }
    func updateUIView(_ view: Catcher, context: Context) { view.keys = self }

    final class Catcher: UIView, UIGestureRecognizerDelegate {
        var keys: HeldArrows?
        private var presses: [UILongPressGestureRecognizer] = []
        private var task: Task<Void, Never>?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            stop()
            for press in presses { press.view?.removeGestureRecognizer(press) }
            presses = []
            guard let window else { return }
            // (Um por tecla: um só para as duas não diz qual foi.)
            for type in [UIPress.PressType.leftArrow, .rightArrow] {
                let press = UILongPressGestureRecognizer(target: self, action: #selector(pressed))
                press.minimumPressDuration = 0
                press.allowedPressTypes = [NSNumber(value: type.rawValue)]
                press.cancelsTouchesInView = false
                press.delegate = self
                window.addGestureRecognizer(press)
                presses.append(press)
            }
        }

        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

        @objc private func pressed(_ press: UILongPressGestureRecognizer) {
            switch press.state {
            case .began: start(forward: press === presses.last)
            case .ended, .cancelled, .failed: stop()
            default: break
            }
        }

        private func start(forward: Bool) {
            stop()
            keys?.down()
            task = Task { [weak self] in
                try? await Task.sleep(for: .seconds(self?.keys?.first ?? 0))
                while !Task.isCancelled, let keys = self?.keys {
                    keys.held(forward)
                    try? await Task.sleep(for: .seconds(keys.every))
                }
            }
        }

        private func stop() {
            guard let task else { return }
            task.cancel()
            self.task = nil
            keys?.up()
        }
    }
}
