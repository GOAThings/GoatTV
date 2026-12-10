import Foundation
import GoatShared

/// O diário do player neste aparelho (PlaybackJournal no núcleo partilhado, o mesmo do Android): cada canal aberto, as
/// falhas, as quedas, as mudanças para outra fonte e de formato de imagem, com a hora. O registo do sistema só tem uns
/// minutos; isto fica uns dias (UserDefaults) e vai no relatório. Sem URLs nem credenciais: só nomes de canais e de
/// listas, erros e formatos. Escreve-se de qualquer thread.
enum Journal {
    private static let defaultsKey = "playback_journal"
    private static let lock = NSLock()
    nonisolated(unsafe) private static var journal: PlaybackJournal?

    private static func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    /// Com o lock: o diário (lido do que ficou da última vez, à primeira).
    private static func loaded() -> PlaybackJournal {
        if let journal { return journal }
        let j = AppleBridge.shared.journalDecode(text: UserDefaults.standard.string(forKey: defaultsKey), nowMs: nowMs())
        journal = j
        return j
    }

    static func add(_ text: String) {
        DebugLog.add("Journal: " + text)
        lock.lock()
        let now = nowMs()
        let j = loaded()
        let encoded = j.add(nowMs: now, text: text) ? j.encode(nowMs: now) : nil
        lock.unlock()
        if let encoded { UserDefaults.standard.set(encoded, forKey: defaultsKey) }
    }

    /// As últimas linhas para o relatório, na hora local.
    static var report: String {
        lock.lock()
        defer { lock.unlock() }
        let now = nowMs()
        let offset = Int64(TimeZone.current.secondsFromGMT()) * 1000
        return AppleBridge.shared.journalReport(journal: loaded(), nowMs: now, offsetMs: offset)
    }

    /// Todas as linhas para ler no ecrã (Definições → Conta): a hora local e o texto, da mais recente para a mais antiga.
    static var entries: [(time: String, text: String)] {
        lock.lock()
        let now = nowMs()
        let offset = Int64(TimeZone.current.secondsFromGMT()) * 1000
        let text = AppleBridge.shared.journalLines(journal: loaded(), nowMs: now, offsetMs: offset)
        lock.unlock()
        return text.split(separator: "\n").reversed().map { row in
            guard let gap = row.range(of: "  ") else { return (time: "", text: String(row)) }
            return (time: String(row[..<gap.lowerBound]), text: String(row[gap.upperBound...]))
        }
    }
}
