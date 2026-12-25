import GoatCore
import SwiftUI

/// A IPA do iPhone já descarregada, para a folha de partilha.
struct DownloadedIPA: Identifiable {
    let url: URL
    var id: URL { url }
}

enum PhoneUpdate {
    /// Descarrega a IPA da release, para a passar (pela folha de partilha) à app que a assina e instala. Sem
    /// conseguir, abre a página da release no navegador e devolve nil.
    @MainActor
    static func downloadIPA() async -> DownloadedIPA? {
        do {
            let (file, response) = try await URLSession.shared.download(from: AppUpdate.iPhoneIPA)
            guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
            let target = FileManager.default.temporaryDirectory.appendingPathComponent("GoatTV-iPhone.ipa")
            try? FileManager.default.removeItem(at: target)
            try FileManager.default.moveItem(at: file, to: target)
            return DownloadedIPA(url: target)
        } catch {
            await UIApplication.shared.open(AppUpdate.releasePage)
            return nil
        }
    }
}

/// A folha de partilha do sistema.
struct ShareSheet: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: [url], applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
