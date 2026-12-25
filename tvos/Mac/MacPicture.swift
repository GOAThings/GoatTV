import AppKit
import GoatCore

/// "Guardar imagem" no Mac: a imagem do canal que está no ecrã, sem os botões nem as legendas da app, num JPEG com o nome
/// do canal e a hora (o mesmo nome dos outros aparelhos, ver SavedPictureName), em Imagens/GoatTV. No fim, um aviso curto.
@MainActor
enum PhonePicture {
    private static let quality: CGFloat = 0.92

    static func save(_ model: AppModel, channel: Channel) {
        let saved = model.strings.r("picture_saved")
        let failed = model.strings.r("picture_save_failed")
        let name = SavedPictureName.of(channel: channel.name) + ".jpg"
        let quality = Self.quality
        // A imagem refaz-se fora da thread principal (ver VideoSnapshot); o aviso volta a ela.
        model.player.snapshot { image in
            let done = image.flatMap { NSImage(cgImage: $0).jpegData(compressionQuality: quality) }.map { write($0, name) } ?? false
            Task { @MainActor in model.showToast(done ? saved : failed) }
        }
    }

    nonisolated private static func write(_ data: Data, _ name: String) -> Bool {
        guard let pictures = FileManager.default.urls(for: .picturesDirectory, in: .userDomainMask).first else { return false }
        let folder = pictures.appendingPathComponent("GoatTV", isDirectory: true)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return (try? data.write(to: folder.appendingPathComponent(name), options: .atomic)) != nil
    }
}
