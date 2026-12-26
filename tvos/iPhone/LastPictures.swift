import CryptoKit
import GoatCore
import SwiftUI

/// A última imagem que se viu em cada canal, para o cartão "Continuar" (não é em direto: não gasta a ligação da lista).
/// Fica só neste iPad, na pasta que o sistema pode limpar. Os canais e os grupos com PIN nunca se guardam.
@MainActor @Observable
final class LastPictures {
    static let shared = LastPictures()
    private static let limit = 12
    private(set) var version = 0
    @ObservationIgnored private let folder = AppFolders.caches.appendingPathComponent("last-pictures")

    /// O nome do ficheiro não diz a lista nem o canal.
    private func file(_ playlist: String, _ channel: Channel) -> URL {
        let hash = SHA256.hash(data: Data("\(playlist)|\(channel.key)".utf8)).prefix(12).map { String(format: "%02x", $0) }.joined()
        return folder.appendingPathComponent(hash + ".jpg")
    }

    /// Guarda a imagem do canal a dar, se houver uma para guardar.
    func keep(_ model: AppModel) {
        guard let playlist = model.content?.playlist.id, let channel = model.current, model.catchup == nil, !model.isRadio,
              model.player.state == .playing, model.player.hasPicture,
              !model.prefs.isLocked(playlist, channel.categoryId), !model.isChannelLockedSetting(channel) else { return }
        let target = file(playlist, channel), folder = self.folder, limit = Self.limit
        #if DEBUG
        let began = Date()
        DebugLog.add("Pull: keeping the last picture")
        #endif
        model.player.snapshot { image in
            #if DEBUG
            DebugLog.add("Pull: the last picture took \(Int(Date().timeIntervalSince(began) * 1000)) ms")
            #endif
            // Fora da thread principal (ver VideoSnapshot).
            guard let image, !Self.plain(image) else { return }
            let scale = min(1, 1280 / CGFloat(max(image.width, 1)))
            let size = CGSize(width: CGFloat(image.width) * scale, height: CGFloat(image.height) * scale)
            guard let data = UIImage(cgImage: image).preparingThumbnail(of: size)?.jpegData(compressionQuality: 0.8) else { return }
            let files = FileManager.default
            try? files.createDirectory(at: folder, withIntermediateDirectories: true)
            guard (try? data.write(to: target, options: .atomic)) != nil else { return }
            // Só as dos últimos canais.
            let saved = (try? files.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
            func date(_ url: URL) -> Date { (try? url.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate) ?? .distantPast }
            for old in saved.sorted(by: { date($0) > date($1) }).dropFirst(limit) { try? files.removeItem(at: old) }
            Task { @MainActor in LastPictures.shared.version += 1 }
        }
    }

    /// Toda da mesma cor: um canal a preto, ou uma imagem que veio vazia. Não vale a pena guardar (sem ela vê-se a do programa).
    private nonisolated static func plain(_ image: CGImage) -> Bool {
        let side = 8
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        let drawn = pixels.withUnsafeMutableBytes { bytes in
            guard let small = CGContext(data: bytes.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4, space: CGColorSpaceCreateDeviceRGB(),
                                        bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            small.interpolationQuality = .medium
            small.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard drawn else { return false }
        return (0..<3).allSatisfy { colour in
            let all = stride(from: colour, to: pixels.count, by: 4).map { pixels[$0] }
            return (all.max() ?? 0) - (all.min() ?? 0) <= 4
        }
    }

    /// Apaga todas.
    func clear() {
        try? FileManager.default.removeItem(at: folder)
        version += 1
    }

    func image(_ playlist: String?, _ channel: Channel) async -> UIImage? {
        guard let playlist else { return nil }
        let path = file(playlist, channel).path
        return await Task.detached(priority: .userInitiated) { UIImage(contentsOfFile: path)?.preparingForDisplay() }.value
    }
}
