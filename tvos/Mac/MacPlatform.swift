import AppKit
import GoatCore
import SwiftUI

/*
 * O que os ecrãs de Wide/ pedem a cada aparelho, no Mac. (No iPad são os mesmos nomes, em iPhone/PadPlatform.swift.)
 */

// MARK: O rato e os menus

enum Pointer {
    /// Em ecrã inteiro, o rato sai de cima da imagem com os botões, até se mexer.
    @MainActor static func hide() { if MacWindow.shared.full { NSCursor.setHiddenUntilMouseMoves(true) } }

    /// O clique que está a ser tratado é o segundo de dois seguidos. (Conta-os o sistema: esperar por um segundo clique atrasava o primeiro.)
    @MainActor static var secondClick: Bool { NSApp.currentEvent?.clickCount == 2 }
}

/// Há um menu do sistema aberto (um dos nossos botões, o botão direito do rato): o que ele mostra não se pode fechar por baixo dele.
@MainActor
final class OpenMenus {
    static let shared = OpenMenus()
    private(set) var open = false

    private init() {
        for (name, on) in [(NSMenu.didBeginTrackingNotification, true), (NSMenu.didEndTrackingNotification, false)] {
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { _ in
                MainActor.assumeIsolated { OpenMenus.shared.open = on }
            }
        }
    }
}

extension View {
    /// (Quem tem um menu aberto diz-o o sistema, ver OpenMenus.)
    func marksOpening() -> some View { self }

    /// (O fundo de uma página, também num balão, é o do NavigationStack daqui: ver Look/Pages.swift.)
    func pageGround(_ on: Bool = true) -> some View { self }
    func balloonGround() -> some View { self }
}

/// Tudo o que está escrito no campo onde se está fica escolhido.
@MainActor func selectAllText() { NSApp.sendAction(#selector(NSText.selectAll(_:)), to: nil, from: nil) }

// MARK: Por cima do vídeo

/// A roda do rato muda o volume, que se mostra um instante quando os botões estão escondidos.
struct StageExtras: View {
    let hud: HudState
    let full: Bool

    var body: some View {
        WheelVolume().allowsHitTesting(false)
        VolumeNotice(hidden: hud.shown).padding(.top, full ? 40 : 18).frame(maxHeight: .infinity, alignment: .top)
    }
}

/// O cimo da imagem em ecrã inteiro: num Mac está tudo na barra de baixo.
struct StageTop: View {
    let tiles: Tiles
    let actions: PlayerActions
    let hud: HudState

    var body: some View { EmptyView() }
}

/// O fim da barra dos botões: o volume (com a barra dele, se couber), a janela pequena e o ecrã inteiro.
struct HudEnds: View {
    @Environment(AppModel.self) private var model
    let full: Bool
    let size: HudSize
    let fit: HudFit
    let hud: HudState
    let actions: PlayerActions

    /// Com a barra do volume; sem ela, só o altifalante.
    static let sizes = [true, false]
    static func width(_ size: HudSize, _ edge: CGFloat, full: Bool, whole: Bool) -> CGFloat { 17 + 34 + (whole ? 88 : 0) + 2 * (size.glyph + 2 * edge + HudSize.gap) }

    var body: some View {
        let s = model.strings, edge = min(fit.edge, size.tight)
        Rectangle().fill(OnPicture.text.opacity(0.18)).frame(width: 1, height: size.bar * 0.46).padding(.horizontal, 8)
        if fit.whole {
            VolumeControl { hud.touch() }.padding(.trailing, 4)
        } else {
            button(MacVolume.shared.symbol, s.r("mute"), edge) { MacVolume.shared.mute() }
        }
        button("pip.enter", s.r("picture_in_picture"), edge, actions.smallWindow)
        button(full ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right", s.r(full ? "leave_full_screen" : "full_screen"), edge, actions.fullScreen)
    }

    private func button(_ symbol: String, _ title: String, _ edge: CGFloat, _ action: @escaping () -> Void) -> some View {
        HudBarButton(symbol: symbol, title: title, size: size, edge: edge, named: false) {
            action()
            hud.touch()
        }
    }
}

/// O volume a mudar com a roda do rato ou o teclado, quando os botões estão escondidos.
private struct VolumeNotice: View {
    let hidden: Bool
    @State private var visible = false

    var body: some View {
        let volume = MacVolume.shared
        HStack(spacing: 9) {
            Image(systemName: volume.symbol).font(.system(size: 15, weight: .semibold))
            Text(verbatim: "\(Int((volume.shown * 100).rounded())) %").font(.goat(size: 16, weight: .bold)).monospacedDigit()
        }
        .padding(.horizontal, 16).padding(.vertical, 8)
        .pictureGlass(12)
        .opacity(visible && !hidden ? 1 : 0)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .task(id: volume.changes) {
            guard volume.changes > 0 else { return }
            visible = true
            try? await Task.sleep(for: .seconds(1.1))
            if !Task.isCancelled { withAnimation(.easeOut(duration: 0.2)) { visible = false } }
        }
    }
}

/// A roda do rato (ou dois dedos) em cima do vídeo muda o volume.
private struct WheelVolume: NSViewRepresentable {
    func makeNSView(context: Context) -> Catcher { Catcher() }
    func updateNSView(_ nsView: Catcher, context: Context) {}

    final class Catcher: NSView {
        /// (Só ouve a roda: os cliques são de quem está por baixo.)
        override func hitTest(_ point: NSPoint) -> NSView? { nil }

        private var monitor: Any?
        private var travelled: CGFloat = 0

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if let monitor { NSEvent.removeMonitor(monitor) }
            monitor = nil
            guard window != nil else { return }
            monitor = NSEvent.addLocalMonitorForEvents(matching: .scrollWheel) { [weak self] event in
                MainActor.assumeIsolated { self?.turned(event) ?? false } ? nil : event
            }
        }

        /// (Só com o rato no vídeo, e não por cima de uma fila que desliza: essa fica com ela.)
        private func turned(_ event: NSEvent) -> Bool {
            guard let window, event.window === window, bounds.contains(convert(event.locationInWindow, from: nil)),
                  abs(event.scrollingDeltaY) > abs(event.scrollingDeltaX), !overScroller(window, event.locationInWindow) else { return false }
            // Uma roda anda aos saltos; dois dedos, ponto a ponto.
            let step: CGFloat = event.hasPreciseScrollingDeltas ? 14 : 1
            travelled += event.scrollingDeltaY * (event.isDirectionInvertedFromDevice ? -1 : 1)
            while abs(travelled) >= step {
                MacVolume.shared.step(up: travelled > 0)
                travelled -= travelled > 0 ? step : -step
            }
            return true
        }

        private func overScroller(_ window: NSWindow, _ point: NSPoint) -> Bool {
            var view = window.contentView?.hitTest(window.contentView?.superview?.convert(point, from: nil) ?? point)
            while let v = view {
                if v is NSScrollView { return true }
                view = v.superview
            }
            return false
        }
    }
}

extension View {
    /// Um sítio preso ao lado da grelha do guia: a roda do rato em cima dele anda com ela.
    @ViewBuilder func guideHandle(_ scroll: GuideScroll, _ axis: Axis) -> some View { if axis == .vertical { background(WheelTo(scroll: scroll)) } else { self } }

    /// (Uma direção de cada vez já é o que o AppKit faz.)
    func oneWay() -> some View { self }
}

private struct WheelTo: NSViewRepresentable {
    let scroll: GuideScroll

    func makeNSView(context: Context) -> Catcher { Catcher(scroll) }
    func updateNSView(_ nsView: Catcher, context: Context) {}

    final class Catcher: NSView {
        /// (Só ouve a roda: os cliques são de quem está por baixo.)
        override func hitTest(_ point: NSPoint) -> NSView? { nil }

        private let scroll: GuideScroll
        private var monitor: Any?

        init(_ scroll: GuideScroll) {
            self.scroll = scroll
            super.init(frame: .zero)
        }

        required init?(coder: NSCoder) { fatalError() }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            if let monitor { NSEvent.removeMonitor(monitor) }
            monitor = nil
            guard window != nil else { return }
            monitor = NSEvent.addLocalMonitorForEvents(matching: .scrollWheel) { [weak self] event in
                MainActor.assumeIsolated { self?.turned(event) ?? false } ? nil : event
            }
        }

        private func turned(_ event: NSEvent) -> Bool {
            guard let window, event.window === window, bounds.contains(convert(event.locationInWindow, from: nil)) else { return false }
            scroll.wheel(event)
            return true
        }
    }
}

// MARK: O modo do sistema

extension Looks {
    /// (Pergunta-se ao sistema e não à janela: a janela tem o modo das cores escolhidas.)
    static func systemIsLight() -> Bool { UserDefaults.standard.string(forKey: "AppleInterfaceStyle") != "Dark" }

    /// Segue o modo do sistema enquanto a app está aberta.
    func followSystem() {
        let changed = Notification.Name("AppleInterfaceThemeChangedNotification")
        DistributedNotificationCenter.default().addObserver(forName: changed, object: nil, queue: .main) { [weak self] _ in
            // (O valor novo só se lê um instante depois do aviso.)
            for wait in [0.05, 0.5] {
                DispatchQueue.main.asyncAfter(deadline: .now() + wait) {
                    let light = Looks.systemIsLight()
                    if let self, self.systemLight != light { self.systemLight = light }
                }
            }
        }
    }
}
