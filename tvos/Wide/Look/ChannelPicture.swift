import GoatCore
import SwiftUI

/// A imagem de um canal, deitada: a que o guia traz do programa que está a dar; sem ela, a última que se viu do canal; senão, o
/// logótipo numa placa escura. Nunca se abre um canal só para lhe tirar uma imagem (os fornecedores só deixam uma ligação).
struct ChannelPicture: View {
    @Environment(AppModel.self) private var model
    @Environment(\.touchCorners) private var corners
    let channel: Channel
    let entry: EpgEntry?
    /// O tamanho em que aparece: a imagem lê-se já assim.
    let size: CGSize
    /// O logótipo no canto, por cima da imagem.
    var chip: CGSize? = CGSize(width: 52, height: 34)
    @State private var shown: Shown?

    private struct Shown {
        let key: String
        let image: CGImage?
        /// Um cartaz (ao alto): fica inteiro ao meio.
        var tall = false
        /// Uma cena que veio apertada: volta à forma dela.
        var ratio: Double = 16 / 9
    }

    /// O que decide a imagem: outro programa, outro canal, ou uma imagem nova dele.
    private var key: String { "\(channel.key)|\(entry?.info?.image ?? "\(LastPictures.shared.version)")" }

    var body: some View {
        // (A do guia já lida aparece logo, sem um instante de placa vazia.)
        let now = shown?.key == key ? shown : ready
        ZStack {
            Theme.plate
            if let now, let image = now.image {
                if now.tall {
                    Image(decorative: image, scale: 1).resizable().scaledToFill().frame(width: size.width, height: size.height)
                        .blur(radius: 18, opaque: true).overlay(Color.black.opacity(0.45))
                    Image(decorative: image, scale: 1).resizable().frame(width: size.height * now.ratio, height: size.height)
                } else {
                    Image(decorative: image, scale: 1).resizable().interpolation(.high)
                        .frame(width: max(size.width, size.height * now.ratio), height: max(size.height, size.width / now.ratio))
                }
            } else if now != nil {
                ChannelLogo(url: model.prefs.showLogos ? model.logo(for: channel) : nil, name: channel.name,
                            size: CGSize(width: size.width * 0.46, height: size.height * 0.42), plate: LogoPlate(size.width * 0.58, size.height * 0.58, 12))
            }
        }
        .frame(width: size.width, height: size.height)
        .clipped()
        .overlay(alignment: .topLeading) {
            if let chip, now?.image != nil, model.prefs.showLogos, let url = model.logo(for: channel) {
                ChannelLogo(url: url, name: channel.name, size: CGSize(width: chip.width - 12, height: chip.height - 10), plate: LogoPlate(chip.width, chip.height, corners.plate(chip.height)))
                    .frame(width: chip.width, height: chip.height)
                    .background(Look.black.background.color.opacity(0.72), in: RoundedRectangle(cornerRadius: corners.plate(chip.height), style: .continuous))
                    .padding(8)
            }
        }
        .task(id: key) { await load() }
    }

    private var guide: URL? { entry?.info?.image.flatMap { URL(string: $0) } }

    private var ready: Shown? { guide.flatMap { Pictures.shared.ready($0, size) }.map { shape($0.image) } }

    private func shape(_ image: CGImage) -> Shown {
        let ratio = entry?.pictureRatio(width: image.width, height: image.height) ?? Double(image.width) / Double(max(1, image.height))
        return Shown(key: key, image: image, tall: ratio < 1, ratio: ratio)
    }

    private func load() async {
        if shown?.key == key { return }
        let key = self.key
        if let guide, let image = await Pictures.shared.load(guide, size)?.image {
            if !Task.isCancelled { shown = shape(image) }
            return
        }
        // (A última que se viu é a imagem do ecrã: já tem a forma certa.)
        let last = await LastPictures.shared.image(model.content?.playlist.id, channel)?.cgImage
        if !Task.isCancelled { shown = Shown(key: key, image: last, ratio: last.map { Double($0.width) / Double(max(1, $0.height)) } ?? 16 / 9) }
    }
}

extension ChannelPicture {
    /// Sem a desenhar: a que o guia traz do programa ou, sem ela, a última que se viu do canal.
    static func find(_ channel: Channel, _ programme: EpgEntry?, _ model: AppModel) async -> CGImage? {
        if let url = programme?.info?.image.flatMap({ URL(string: $0) }), let image = await Pictures.shared.load(url, CGSize(width: 320, height: 180))?.image { return image }
        return await LastPictures.shared.image(model.content?.playlist.id, channel)?.cgImage
    }
}
