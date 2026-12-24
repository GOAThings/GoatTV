import AppKit
import GoatCore
import SwiftUI

/// O canal numa janela pequena por cima das outras apps, em todas as secretárias e também por cima de uma em ecrã inteiro. Arrasta-se
/// por qualquer sítio e muda-se de tamanho pelas pontas; fica onde se deixou. (O Picture in Picture do sistema cortava a imagem.)
@MainActor @Observable
final class SmallWindow {
    static let shared = SmallWindow()

    private(set) var open = false
    @ObservationIgnored private var panel: NSPanel?

    /// [onBack]: voltar à app, com o canal em grande; [onClose]: fechar o canal.
    func show(_ model: AppModel, onBack: @escaping () -> Void, onClose: @escaping () -> Void) {
        close()
        open = true
        // (O vídeo é uma vista só: primeiro sai da janela principal, e só depois entra nesta.)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.1) { [weak self] in
            guard let self, self.open, self.panel == nil else { return }
            self.put(model, onBack: onBack, onClose: onClose)
        }
    }

    private func put(_ model: AppModel, onBack: @escaping () -> Void, onClose: @escaping () -> Void) {
        let screen = NSApp.mainWindow?.screen?.visibleFrame ?? NSScreen.main?.visibleFrame ?? .zero
        let size = CGSize(width: 432, height: 243)
        let panel = NSPanel(contentRect: CGRect(x: screen.maxX - size.width - 24, y: screen.minY + 24, width: size.width, height: size.height),
                            styleMask: [.titled, .fullSizeContentView, .resizable, .nonactivatingPanel], backing: .buffered, defer: false)
        panel.titlebarAppearsTransparent = true
        panel.titleVisibility = .hidden
        for button in [NSWindow.ButtonType.closeButton, .miniaturizeButton, .zoomButton] { panel.standardWindowButton(button)?.isHidden = true }
        panel.level = .floating
        panel.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
        panel.hidesOnDeactivate = false
        panel.isReleasedWhenClosed = false
        panel.backgroundColor = .black
        panel.contentAspectRatio = CGSize(width: 16, height: 9)
        panel.contentMinSize = CGSize(width: 256, height: 144)
        panel.appearance = NSAppearance(named: .darkAqua)
        panel.title = "GoatTV"
        let view = SmallWindowView(onBack: { [weak self] in self?.close(); onBack() }, onClose: { [weak self] in self?.close(); onClose() })
        // (O tamanho é o da janela, e não o do que ela tem dentro.)
        let host = NSHostingView(rootView: view.environment(model))
        host.sizingOptions = []
        panel.contentView = host
        if panel.setFrameUsingName("small-window") { panel.setContentSize(CGSize(width: panel.frame.width, height: (panel.frame.width * 9 / 16).rounded())) }
        panel.setFrameAutosaveName("small-window")
        panel.orderFrontRegardless()
        self.panel = panel
    }

    func close() {
        open = false
        guard let panel else { return }
        self.panel = nil
        panel.orderOut(nil)
        panel.contentView = nil
        panel.close()
    }
}

/// A imagem, e os botões ao pousar o rato: fechar o canal, voltar à app e a pausa.
private struct SmallWindowView: View {
    @Environment(AppModel.self) private var model
    let onBack: () -> Void
    let onClose: () -> Void
    @State private var over = false

    var body: some View {
        let s = model.strings, player = model.player, halted = player.paused || model.remoteStopped
        ZStack {
            Color.black
            // (Por trás da imagem, que não recebe o rato: arrastar leva a janela, dois cliques voltam à app.)
            WindowDrag(onDouble: onBack)
            VideoSurface(view: player.view).allowsHitTesting(false)
            if player.state == .opening || (player.state == .playing && !player.hasPicture && !model.isRadio) { ProgressView() }
            if player.state == .failed { Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 22)).foregroundStyle(.yellow) }
            if over {
                LinearGradient(stops: [.init(color: .black.opacity(0.5), location: 0), .init(color: .clear, location: 0.4), .init(color: .clear, location: 0.55),
                                       .init(color: .black.opacity(0.7), location: 1)], startPoint: .top, endPoint: .bottom).allowsHitTesting(false)
                VStack {
                    HStack {
                        button("xmark", 13, s.r("close"), onClose)
                        Spacer()
                        button("pip.exit", 14, s.r("back_to", "GoatTV"), onBack)
                    }
                    Spacer()
                    HStack(alignment: .bottom) {
                        VStack(alignment: .leading, spacing: 1) {
                            Text(model.current?.name ?? "").font(.goat(size: 14, weight: .bold))
                            if let title = model.currentProgramme { Text(title).font(.goat(size: 12)).foregroundStyle(OnPicture.dim) }
                        }
                        .lineLimit(1).padding(.leading, 8).padding(.bottom, 8)
                        Spacer(minLength: 8)
                        button(halted ? "play.fill" : "pause.fill", 15, s.r(halted ? "resume" : "pause_live")) {
                            if model.remoteStopped { model.remotePlay() } else { player.togglePause() }
                        }
                    }
                }
                .padding(4)
            }
        }
        .foregroundStyle(OnPicture.text)
        .environment(\.onPicture, true)
        .macLook()
        .ignoresSafeArea()
        .onHover { over = $0 }
        .animation(.easeOut(duration: 0.15), value: over)
    }

    private func button(_ symbol: String, _ size: CGFloat, _ title: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.system(size: size, weight: .bold)).frame(width: 32, height: 32)
                .background(Color.black.opacity(0.55), in: Circle()).padding(6).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .help(title)
        .accessibilityLabel(title)
    }
}
