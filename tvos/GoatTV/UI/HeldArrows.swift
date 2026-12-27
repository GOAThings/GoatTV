import SwiftUI
import UIKit
import UIKit.UIGestureRecognizerSubclass

/// ← e → do comando enquanto estão carregados: [down] logo ao carregar, [held] de pouco em pouco enquanto não se largam (true: para a frente), e [up] ao
/// largar. Só vê: a tecla segue para quem é, e um deslize no comando não conta.
struct HeldArrows: UIViewRepresentable {
    let first: Double
    let every: Double
    let down: () -> Void
    let held: (Bool) -> Void
    let up: () -> Void

    func makeUIView(context: Context) -> Catcher { Catcher() }

    func updateUIView(_ view: Catcher, context: Context) {
        view.keys.first = first
        view.keys.every = every
        view.keys.down = down
        view.keys.held = held
        view.keys.up = up
    }

    final class Catcher: UIView {
        let keys = Keys(target: nil, action: nil)

        override func didMoveToWindow() {
            super.didMoveToWindow()
            keys.view?.removeGestureRecognizer(keys)
            keys.stop()
            keys.cancelsTouchesInView = false
            keys.delaysTouchesBegan = false
            keys.delaysTouchesEnded = false
            keys.delegate = keys
            window?.addGestureRecognizer(keys)
        }
    }

    final class Keys: UIGestureRecognizer, UIGestureRecognizerDelegate {
        var first = 0.4, every = 0.8
        var down: () -> Void = {}
        var held: (Bool) -> Void = { _ in }
        var up: () -> Void = {}
        private var task: Task<Void, Never>?

        func stop() {
            guard let task else { return }
            task.cancel()
            self.task = nil
            up()
        }

        override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent) {
            stop()
            guard let key = presses.first(where: { $0.type == .leftArrow || $0.type == .rightArrow }) else {
                state = .failed
                return
            }
            let forward = key.type == .rightArrow
            down()
            task = Task { [weak self] in
                try? await Task.sleep(for: .seconds(self?.first ?? 0))
                while !Task.isCancelled {
                    self?.held(forward)
                    try? await Task.sleep(for: .seconds(self?.every ?? 1))
                }
            }
        }

        override func pressesEnded(_ presses: Set<UIPress>, with event: UIPressesEvent) {
            stop()
            state = .failed
        }

        override func pressesCancelled(_ presses: Set<UIPress>, with event: UIPressesEvent) {
            stop()
            state = .failed
        }

        override func reset() {
            super.reset()
            stop()
        }

        func gestureRecognizer(_ recognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
    }
}
