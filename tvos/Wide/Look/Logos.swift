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

/// Logótipo de um canal (vem da lista; sem logótipo, as iniciais). No iPhone é o de sempre (PhoneLogo, o da Apple TV).
struct ChannelLogo: View {
    let url: URL?
    let name: String
    var size = CGSize(width: 96, height: 60)
    /// Por cima do vídeo: uma sombra suave com a forma do logótipo, para se separar da imagem.
    var shadow = false
    /// Já está em cima de uma placa escura, ou de uma imagem.
    var plate = false

    var body: some View {
        if Looks.phone { PhoneLogo(url: url, name: name, size: size, shadow: shadow) } else { WideLogo(url: url, name: name, size: size, shadow: shadow, plate: plate) }
    }
}

/// O do iPad e do Mac. Nas cores claras leva por trás uma placa escura (muitos logótipos são brancos); e um logótipo escuro leva um brilho à
/// volta, para se ver em cima do que é escuro.
private struct WideLogo: View {
    let url: URL?
    let name: String
    let size: CGSize
    let shadow: Bool
    let plate: Bool
    @State private var loaded: Loaded?

    private struct Loaded {
        let url: URL
        let picture: Pictures.Picture?
    }

    private var picture: Pictures.Picture? {
        guard let url else { return nil }
        if let loaded, loaded.url == url { return loaded.picture }
        return Pictures.shared.ready(url, size) ?? Pictures.shared.near(url)
    }

    /// Não há, ou não veio.
    private var missing: Bool { url == nil || loaded.map { $0.url == url && $0.picture == nil } ?? false }

    var body: some View {
        let own = Looks.shared.now.light && !plate && !shadow
        ZStack {
            if let picture {
                let logo = Image(decorative: picture.image, scale: 1).resizable().interpolation(.high).scaledToFit()
                Group {
                    if picture.dark {
                        logo.shadow(color: .white.opacity(0.55), radius: min(10, size.height * 0.2)).shadow(color: .white.opacity(0.45), radius: min(4, size.height * 0.08))
                    } else {
                        logo.shadow(color: shadow ? .black.opacity(0.7) : .clear, radius: shadow ? 4 : 0, y: shadow ? 1 : 0)
                    }
                }
                .padding(own ? size.height * 0.12 : 0)
            } else if missing {
                Text(String(name.split(separator: " ").prefix(2).compactMap(\.first)).uppercased())
                    .font(.goat(size: size.height * 0.36, weight: .bold))
                    .foregroundStyle(own || plate || shadow ? OnPicture.dim : Theme.textFaint)
            }
        }
        .frame(width: size.width, height: size.height)
        .background { if own { RoundedRectangle(cornerRadius: Corners.rest.plate(size.height), style: .continuous).fill(Theme.plate) } }
        .task(id: url) {
            guard let url, Pictures.shared.ready(url, size) == nil else { return }
            let picture = await Pictures.shared.load(url, size)
            if !Task.isCancelled { loaded = Loaded(url: url, picture: picture) }
        }
    }
}
