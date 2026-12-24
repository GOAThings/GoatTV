import SwiftUI

/// As letras GOAT TV. No claro, o branco fica escuro e o azul continua azul (inverte-se, e roda-se a cor meia volta).
struct BrandMark: View {
    var scale: CGFloat = 1

    var body: some View {
        let light = Looks.shared.now.light
        let image = Image("opening_logo").resizable().interpolation(.high).scaledToFit().frame(height: 196 * scale).accessibilityLabel("GOAT TV")
        if light { image.colorInvert().hueRotation(.degrees(180)) } else { image }
    }
}

/// Logótipo de um canal (vem da lista; sem logótipo, as iniciais). Nas cores claras leva por trás uma placa escura: muitos são
/// brancos. [plate]: já está em cima de uma, ou de uma imagem.
struct ChannelLogo: View {
    let url: URL?
    let name: String
    var size = CGSize(width: 96, height: 60)
    /// Por cima do vídeo: uma sombra suave com a forma do logótipo, para se separar da imagem.
    var shadow = false
    var plate = false
    @State private var loaded: Loaded?

    private struct Loaded {
        let url: URL
        let image: CGImage?
    }

    private var image: CGImage? {
        guard let url else { return nil }
        if let loaded, loaded.url == url { return loaded.image }
        return Pictures.shared.ready(url, size)
    }

    /// Não há, ou não veio.
    private var missing: Bool { url == nil || loaded.map { $0.url == url && $0.image == nil } ?? false }

    var body: some View {
        let own = Looks.shared.now.light && !plate && !shadow
        ZStack {
            if let image {
                Image(decorative: image, scale: 1).resizable().interpolation(.high).scaledToFit()
                    .shadow(color: shadow ? .black.opacity(0.7) : .clear, radius: shadow ? 4 : 0, y: shadow ? 1 : 0)
                    .padding(own ? size.height * 0.12 : 0)
            } else if missing {
                Text(String(name.split(separator: " ").prefix(2).compactMap(\.first)).uppercased())
                    .font(.goat(size: size.height * 0.36, weight: .bold))
                    .foregroundStyle(own || plate || shadow ? OnPicture.dim : Theme.textFaint)
            }
        }
        .frame(width: size.width, height: size.height)
        .background { if own { RoundedRectangle(cornerRadius: size.height * 0.2, style: .continuous).fill(Theme.plate) } }
        .task(id: url) {
            guard let url, image == nil else { return }
            let image = await Pictures.shared.load(url, size)
            if !Task.isCancelled { loaded = Loaded(url: url, image: image) }
        }
    }
}
