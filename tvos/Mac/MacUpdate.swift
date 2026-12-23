import AppKit
import GoatCore
import SwiftUI

/// Versão nova: no iPhone descarrega-se uma IPA e passa-se à app que a instala; no Mac abre-se a página da versão no
/// navegador (ver PhoneUpdateSheet e as Definições, que pedem isto pelo mesmo nome).
struct DownloadedIPA: Identifiable {
    let url: URL
    var id: URL { url }
}

enum PhoneUpdate {
    @MainActor
    static func downloadIPA() async -> DownloadedIPA? {
        NSWorkspace.shared.open(AppUpdate.releasePage)
        return nil
    }
}

/// (Nunca se mostra: aqui não há IPA para partilhar.)
struct ShareSheet: View {
    let url: URL
    var body: some View { EmptyView() }
}
