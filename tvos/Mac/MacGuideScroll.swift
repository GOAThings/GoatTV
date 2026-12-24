import AppKit
import SwiftUI

/// Onde a grelha do guia está, e para onde se manda: com o NSScrollView que está por baixo do ScrollView, porque o ScrollPosition do
/// SwiftUI só há desde o macOS 15.
struct GuideScroll {
    fileprivate final class Link {
        weak var scroll: NSScrollView?
        /// Pedido antes de a grelha estar no ecrã.
        var waiting: CGPoint?
    }

    fileprivate let link = Link()

    /// Já, sem deslizar (a arrastar a linha do dia, ou a rodar o rato em cima dos canais).
    @MainActor func move(to point: CGPoint) { Self.go(link, point) }

    /// A roda do rato num sítio que não desliza mas que anda com a grelha.
    @MainActor func wheel(_ event: NSEvent) { link.scroll?.scrollWheel(with: event) }

    /// Para o lado (outra hora) vai a deslizar; para outro grupo, já.
    @MainActor func scrollTo(point: CGPoint) {
        guard let scroll = link.scroll, let page = scroll.documentView else {
            link.waiting = point
            return
        }
        let clip = scroll.contentView
        let target = CGPoint(x: min(max(0, point.x), max(0, page.frame.width - clip.bounds.width)),
                             y: min(max(0, point.y), max(0, page.frame.height - clip.bounds.height)))
        guard abs(clip.bounds.minY - target.y) < 1 else {
            clip.setBoundsOrigin(target)
            scroll.reflectScrolledClipView(clip)
            return
        }
        NSAnimationContext.runAnimationGroup { context in
            context.duration = 0.35
            context.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            clip.animator().setBoundsOrigin(target)
        } completionHandler: {
            MainActor.assumeIsolated { scroll.reflectScrolledClipView(clip) }
        }
    }
}

extension View {
    func guideScroll<T: Equatable>(_ position: Binding<GuideScroll>, shown: @escaping (CGRect) -> T, onShown: @escaping (T) -> Void,
                                   onMove: @escaping (CGPoint) -> Void) -> some View {
        background(ScrollWatch(link: position.wrappedValue.link, shown: shown, onShown: onShown, onMove: onMove))
    }
}

/// Por trás do ScrollView, do tamanho dele: encontra o NSScrollView e segue-o.
private struct ScrollWatch<T: Equatable>: NSViewRepresentable {
    let link: GuideScroll.Link
    let shown: (CGRect) -> T
    let onShown: (T) -> Void
    let onMove: (CGPoint) -> Void

    final class Watcher: NSView {
        var parent: ScrollWatch
        private var last: T?
        private var observers: [NSObjectProtocol] = []

        init(_ parent: ScrollWatch) {
            self.parent = parent
            super.init(frame: .zero)
        }

        required init?(coder: NSCoder) { fatalError() }

        deinit { for o in observers { NotificationCenter.default.removeObserver(o) } }

        override func hitTest(_ point: NSPoint) -> NSView? { nil }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if window != nil { look(tries: 40) }
        }

        /// O NSScrollView só tem sítio umas voltas depois de aparecer.
        private func look(tries: Int) {
            guard window != nil, observers.isEmpty else { return }
            if let scroll = neighbour() { return follow(scroll) }
            guard tries > 0 else { return }
            Task { @MainActor [weak self] in
                try? await Task.sleep(for: .milliseconds(20))
                self?.look(tries: tries - 1)
            }
        }

        /// O que está exatamente por cima desta vista.
        private func neighbour() -> NSScrollView? {
            let mine = convert(bounds, to: nil)
            guard mine.width > 1, mine.height > 1 else { return nil }
            var above = superview
            for _ in 0..<6 {
                guard let v = above else { return nil }
                if let hit = Self.scrolls(in: v, depth: 8).first(where: { s in
                    let r = s.convert(s.bounds, to: nil)
                    return abs(r.minX - mine.minX) < 2 && abs(r.minY - mine.minY) < 2 && abs(r.width - mine.width) < 2 && abs(r.height - mine.height) < 2
                }) { return hit }
                above = v.superview
            }
            return nil
        }

        private static func scrolls(in view: NSView, depth: Int) -> [NSScrollView] {
            if let s = view as? NSScrollView { return [s] }
            return depth == 0 ? [] : view.subviews.flatMap { scrolls(in: $0, depth: depth - 1) }
        }

        private func follow(_ scroll: NSScrollView) {
            parent.link.scroll = scroll
            let clip = scroll.contentView
            clip.postsBoundsChangedNotifications = true
            clip.postsFrameChangedNotifications = true
            for name in [NSView.boundsDidChangeNotification, NSView.frameDidChangeNotification] {
                observers.append(NotificationCenter.default.addObserver(forName: name, object: clip, queue: .main) { [weak self] _ in
                    MainActor.assumeIsolated { self?.moved() }
                })
            }
            if let point = parent.link.waiting {
                parent.link.waiting = nil
                GuideScroll.go(parent.link, point)
            }
            moved()
        }

        private func moved() {
            guard let clip = parent.link.scroll?.contentView else { return }
            let rect = clip.bounds
            parent.onMove(rect.origin)
            let now = parent.shown(rect)
            guard now != last else { return }
            last = now
            parent.onShown(now)
        }
    }

    func makeNSView(context: Context) -> Watcher { Watcher(self) }
    func updateNSView(_ nsView: Watcher, context: Context) { nsView.parent = self }
}

private extension GuideScroll {
    /// O que se pediu antes de haver grelha: sem animação.
    @MainActor static func go(_ link: Link, _ point: CGPoint) {
        guard let scroll = link.scroll, let page = scroll.documentView else { return }
        let clip = scroll.contentView
        clip.setBoundsOrigin(CGPoint(x: min(max(0, point.x), max(0, page.frame.width - clip.bounds.width)),
                                     y: min(max(0, point.y), max(0, page.frame.height - clip.bounds.height))))
        scroll.reflectScrolledClipView(clip)
    }
}
