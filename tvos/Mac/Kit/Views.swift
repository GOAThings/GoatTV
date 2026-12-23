import AppKit
import AVFoundation
import SwiftUI
import VideoToolbox

/*
 * Os nomes do UIKit que os ficheiros partilhados com o iPhone, o iPad e a Apple TV usam, feitos com o AppKit: só o que
 * eles usam, e a fazer o mesmo. Assim esses ficheiros são os mesmos em todos os aparelhos, sem "#if" pelos ecrãs fora (é
 * o que o desktop/ faz com os nomes do Android, no Windows).
 */

/// Uma vista a contar de cima para baixo e sempre com camada, como as do UIKit.
class UIView: NSView {
    var backgroundColor: NSColor? {
        didSet { layer.backgroundColor = backgroundColor?.cgColor }
    }

    var isUserInteractionEnabled = true

    override init(frame: NSRect) {
        super.init(frame: frame)
        wantsLayer = true
    }

    required init?(coder: NSCoder) { fatalError() }

    override var isFlipped: Bool { true }

    /// (Com camada desde o princípio: nunca é nil.)
    override var layer: CALayer! {
        get { super.layer }
        set { super.layer = newValue }
    }

    override func hitTest(_ point: NSPoint) -> NSView? {
        isUserInteractionEnabled ? super.hitTest(point) : nil
    }

    // MARK: Medidas

    func setNeedsLayout() { needsLayout = true }

    func layoutSubviews() {}

    override func layout() {
        super.layout()
        layoutSubviews()
    }

    override func setFrameSize(_ newSize: NSSize) {
        super.setFrameSize(newSize)
        needsLayout = true
    }

    // MARK: Árvore

    func didMoveToWindow() {}

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        didMoveToWindow()
    }

    func insertSubview(_ view: NSView, at index: Int) {
        if index < subviews.count {
            addSubview(view, positioned: .below, relativeTo: subviews[index])
        } else {
            addSubview(view)
        }
    }

    /// Uma cópia do que se vê: a última imagem do canal, que fica no ecrã até o seguinte começar (ver PlayerEngine). O
    /// macOS dá a imagem que a camada do vídeo está a mostrar; antes do 14.4 não, e fica preto entre os canais.
    func snapshotView(afterScreenUpdates: Bool) -> UIView? {
        guard #available(macOS 14.4, *), let video = layer.sublayers?.lazy.compactMap({ $0 as? AVSampleBufferDisplayLayer }).first,
              let buffer = video.sampleBufferRenderer.displayedPixelBuffer() else { return nil }
        var picture: CGImage?
        VTCreateCGImageFromCVPixelBuffer(buffer, options: nil, imageOut: &picture)
        guard let picture else { return nil }
        let copy = UIImageView(image: NSImage(cgImage: picture))
        copy.backgroundColor = .black
        copy.gravity = video.videoGravity == .resize ? .resize : (video.videoGravity == .resizeAspectFill ? .resizeAspectFill : .resizeAspect)
        copy.clipsToBounds = true
        copy.frame = bounds
        return copy
    }
}

extension NSView.AutoresizingMask {
    static let flexibleWidth = NSView.AutoresizingMask.width
    static let flexibleHeight = NSView.AutoresizingMask.height
}

/// Uma imagem a encher a vista (esticada, salvo se [gravity] disser outra coisa).
final class UIImageView: UIView {
    private let picture = CALayer()
    private var mark = 0

    var gravity = CALayerContentsGravity.resize {
        didSet { picture.contentsGravity = gravity }
    }

    override var tag: Int {
        get { mark }
        set { mark = newValue }
    }

    init(image: NSImage) {
        super.init(frame: CGRect(origin: .zero, size: image.size))
        picture.contents = image.cgImage(forProposedRect: nil, context: nil, hints: nil)
        layer.addSublayer(picture)
    }

    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        picture.frame = bounds
        CATransaction.commit()
    }
}

/// Um texto nas linhas que precisar, ao meio da altura (as legendas).
final class UILabel: UIView {
    var text: String? { didSet { needsDisplay = true } }
    var font = NSFont.systemFont(ofSize: 17) { didSet { needsDisplay = true } }
    var textColor: NSColor = .white { didSet { needsDisplay = true } }
    var textAlignment = NSTextAlignment.natural { didSet { needsDisplay = true } }
    /// (Aqui são sempre as que forem precisas, o 0 do UIKit.)
    var numberOfLines = 0

    override init(frame: NSRect) {
        super.init(frame: frame)
        // Sem uma sombra da vista, o AppKit apaga a da camada (a que as legendas sem fundo usam).
        shadow = NSShadow()
        layer.shadowOpacity = 0
    }

    required init?(coder: NSCoder) { fatalError() }

    private static let drawing: NSString.DrawingOptions = [.usesLineFragmentOrigin, .usesFontLeading]

    private var styled: NSAttributedString {
        let paragraph = NSMutableParagraphStyle()
        paragraph.alignment = textAlignment
        return NSAttributedString(string: text ?? "", attributes: [.font: font, .foregroundColor: textColor, .paragraphStyle: paragraph])
    }

    func sizeThatFits(_ size: CGSize) -> CGSize {
        let r = styled.boundingRect(with: CGSize(width: size.width, height: .greatestFiniteMagnitude), options: Self.drawing)
        return CGSize(width: r.width.rounded(.up), height: r.height.rounded(.up))
    }

    override func setFrameSize(_ newSize: NSSize) {
        super.setFrameSize(newSize)
        needsDisplay = true
    }

    override func draw(_ dirtyRect: NSRect) {
        let height = sizeThatFits(bounds.size).height
        styled.draw(with: CGRect(x: 0, y: (bounds.height - height) / 2, width: bounds.width, height: height), options: Self.drawing)
    }
}

typealias UIScrollView = NSScrollView

extension NSScrollView {
    /// Uma direção de cada vez.
    var isDirectionalLockEnabled: Bool {
        get { usesPredominantAxisScrolling }
        set { usesPredominantAxisScrolling = newValue }
    }
}

/// Uma vista do AppKit dentro do SwiftUI, escrita como no UIKit.
protocol UIViewRepresentable: NSViewRepresentable where NSViewType == UIViewType {
    associatedtype UIViewType: NSView
    @MainActor func makeUIView(context: Context) -> UIViewType
    @MainActor func updateUIView(_ uiView: UIViewType, context: Context)
}

extension UIViewRepresentable {
    @MainActor func makeNSView(context: Context) -> UIViewType { makeUIView(context: context) }
    @MainActor func updateNSView(_ nsView: UIViewType, context: Context) { updateUIView(nsView, context: context) }
}
