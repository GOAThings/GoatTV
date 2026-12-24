import SwiftUI

/// As letras GOAT TV: as de sempre nas cores escuras, e no claro as feitas para fundos claros.
struct BrandMark: View {
    @Environment(\.displayScale) private var pixels
    var scale: CGFloat = 1

    var body: some View {
        if let picture = Self.picture(light: Looks.shared.now.light, height: Int((196 * scale * pixels).rounded())) {
            Image(picture, scale: pixels, label: Text(verbatim: "GOAT TV"))
        }
    }

    @MainActor private static var made: [String: CGImage] = [:]

    /// Já com o tamanho em que se vê ([height] píxeis), a metade de cada vez: encolhida só ao mostrar, as letras de GOAT ficavam aos dentes.
    @MainActor private static func picture(light: Bool, height: Int) -> CGImage? {
        let key = "\(light)|\(height)"
        if let known = made[key] { return known }
        let full: CGImage? = UIImage(named: light ? "opening_logo_light" : "opening_logo")?.cgImage
        guard var picture = full else { return nil }
        let shape = Double(picture.width) / Double(picture.height)
        while picture.height > height {
            let next = max(height, picture.height / 2), width = Int((Double(next) * shape).rounded())
            guard let context = CGContext(data: nil, width: width, height: next, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB(),
                                          bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
            context.interpolationQuality = .high
            context.draw(picture, in: CGRect(x: 0, y: 0, width: width, height: next))
            guard let smaller = context.makeImage() else { return nil }
            picture = smaller
        }
        made[key] = picture
        return picture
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
        .background { if own { RoundedRectangle(cornerRadius: TouchCorners.rest.plate(size.height), style: .continuous).fill(Theme.plate) } }
        .task(id: url) {
            guard let url, Pictures.shared.ready(url, size) == nil else { return }
            let picture = await Pictures.shared.load(url, size)
            if !Task.isCancelled { loaded = Loaded(url: url, picture: picture) }
        }
    }
}
