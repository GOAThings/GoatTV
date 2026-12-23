import Foundation

/// As pastas onde a app guarda ficheiros. No iOS e no tvOS são só dela. Num Mac são de todas as apps: a GoatTV fica numa com
/// o nome dela lá dentro (o anel da pausa do direto apaga o que encontra na sua pasta, e não pode apagar o dos outros).
public enum AppFolders {
    /// O que se pode voltar a fazer ou a descarregar (o sistema pode limpá-la).
    public static let caches = own(.cachesDirectory)
    /// O que é da pessoa (as gravações).
    public static let support = own(.applicationSupportDirectory)

    private static func own(_ place: FileManager.SearchPathDirectory) -> URL {
        let base = FileManager.default.urls(for: place, in: .userDomainMask).first ?? URL(fileURLWithPath: NSTemporaryDirectory())
        #if os(macOS)
        let folder = base.appendingPathComponent(Bundle.main.bundleIdentifier ?? "GoatTV", isDirectory: true)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder
        #else
        return base
        #endif
    }
}
