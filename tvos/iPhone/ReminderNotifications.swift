import Foundation
#if canImport(UIKit)
import UIKit
#endif
import UserNotifications

/// Lembretes com a app fechada, no iPhone (como o ReminderAlarm do Android): uma notificação local por lembrete, 1 min
/// antes de começar (como o cartão na app), que abre o canal pelo mesmo link da Top Shelf (goattv://play…). Com a app à
/// frente não aparece: o cartão do lembrete já está nela.
enum ReminderNotifications {
    private static let prefix = "reminder:"
    /// O iOS guarda no máximo 64 notificações marcadas por app.
    private static let maxPending = 60

    /// Acerta as notificações marcadas com [reminders]: as dos que saíram vão, as dos novos ficam. À primeira vez que
    /// há um lembrete, pede autorização (sem ela fica só o cartão na app).
    /// [watch] é o texto do botão "Ver"; [logos] os logótipos dos canais, pelo id do lembrete (a imagem da notificação).
    static func sync(_ reminders: [AppModel.Reminder], watch: String, logos: [String: URL], body: @escaping (AppModel.Reminder) -> String) {
        let center = UNUserNotificationCenter.current()
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let upcoming = reminders.filter { $0.startMs - AppModel.reminderAheadMs > nowMs }.prefix(maxPending)
        let wanted = Dictionary(upcoming.map { (prefix + $0.id, $0) }, uniquingKeysWith: { a, _ in a })
        center.getPendingNotificationRequests { pending in
            let have = Set(pending.map(\.identifier).filter { $0.hasPrefix(prefix) })
            let gone = have.subtracting(wanted.keys)
            if !gone.isEmpty { center.removePendingNotificationRequests(withIdentifiers: Array(gone)) }
            let missing = wanted.filter { !have.contains($0.key) }
            guard !missing.isEmpty else { return }
            center.getNotificationSettings { settings in
                switch settings.authorizationStatus {
                case .notDetermined:
                    center.requestAuthorization(options: [.alert, .sound]) { granted, _ in
                        if granted { add(missing, watch: watch, logos: logos, body: body, center: center) }
                    }
                case .authorized, .provisional, .ephemeral:
                    add(missing, watch: watch, logos: logos, body: body, center: center)
                default:
                    break
                }
            }
        }
    }

    private static let category = "reminder"

    private static func add(_ reminders: [String: AppModel.Reminder], watch: String, logos: [String: URL], body: (AppModel.Reminder) -> String,
                            center: UNUserNotificationCenter) {
        // O botão "Ver" da notificação: abre a app no canal, como o toque.
        let action = UNNotificationAction(identifier: "watch", title: watch, options: [.foreground])
        center.setNotificationCategories([UNNotificationCategory(identifier: category, actions: [action], intentIdentifiers: [])])
        for (id, r) in reminders {
            let fireAt = Date(timeIntervalSince1970: Double(r.startMs - AppModel.reminderAheadMs) / 1000)
            guard fireAt.timeIntervalSinceNow > 1 else { continue }
            let title = r.title
            let text = body(r)
            var link = URLComponents()
            link.scheme = "goattv"
            link.host = "play"
            link.queryItems = [URLQueryItem(name: "playlist", value: r.playlistId), URLQueryItem(name: "channel", value: r.channelKey)]
            let url = link.url?.absoluteString
            let logo = logos[r.id]
            // O logótipo vai buscar-se primeiro (sem ele, ou se falhar, a notificação marca-se na mesma).
            Task {
                let content = UNMutableNotificationContent()
                content.title = title
                content.body = text
                content.sound = .default
                content.categoryIdentifier = category
                if let url { content.userInfo = ["url": url] }
                if let logo, let file = await logoFile(logo), let attachment = try? UNNotificationAttachment(identifier: "logo", url: file) {
                    content.attachments = [attachment]
                }
                let wait = fireAt.timeIntervalSinceNow
                guard wait > 1 else { return }
                let trigger = UNTimeIntervalNotificationTrigger(timeInterval: wait, repeats: false)
                try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: content, trigger: trigger))
            }
        }
    }

    /// O logótipo num ficheiro temporário (o iOS só aceita imagens em ficheiro, e fica com ele), desenhado numa placa
    /// escura: muitos logótipos são brancos sobre transparente e sumiam no fundo claro das notificações.
    private static func logoFile(_ url: URL) async -> URL? {
        var request = URLRequest(url: url)
        request.timeoutInterval = 6
        guard let (data, _) = try? await URLSession.shared.data(for: request), data.count < 2_000_000,
              let logo = UIImage(data: data), logo.size.width > 0, logo.size.height > 0 else { return nil }
        let side: CGFloat = 256
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let tile = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
            UIColor(red: 0.063, green: 0.075, blue: 0.11, alpha: 1).setFill()
            UIBezierPath(roundedRect: CGRect(x: 0, y: 0, width: side, height: side), cornerRadius: side * 0.18).fill()
            let room = side * 0.72
            let scale = min(room / logo.size.width, room / logo.size.height)
            let width = logo.size.width * scale
            let height = logo.size.height * scale
            logo.draw(in: CGRect(x: (side - width) / 2, y: (side - height) / 2, width: width, height: height))
        }
        guard let png = tile.pngData() else { return nil }
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("reminder-logo-\(UUID().uuidString).png")
        guard (try? png.write(to: file)) != nil else { return nil }
        return file
    }

    /// Tocou-se numa notificação de lembrete: abre o canal (já, ou quando a app estiver pronta).
    @MainActor fileprivate static func open(_ userInfo: [AnyHashable: Any]) {
        guard let text = userInfo["url"] as? String, let url = URL(string: text) else { return }
        PhoneLinks.open(url)
    }
}

/// Os links que chegam de fora da app (o toque numa notificação, a Siri): a app abre-os quando estiver pronta. Se
/// chegarem antes (a app a arrancar por eles), ficam à espera.
@MainActor
enum PhoneLinks {
    /// Quem abre (a app põe-no ao arrancar).
    static var onOpen: (@MainActor (URL) -> Void)? {
        didSet {
            if let onOpen, let url = pending {
                pending = nil
                onOpen(url)
            }
        }
    }

    private static var pending: URL?

    static func open(_ url: URL) {
        if let onOpen { onOpen(url) } else { pending = url }
    }
}

/// O delegado das notificações (posto ao arrancar a app): com a app à frente não mostra o lembrete (o cartão já está lá),
/// e o toque abre o canal.
final class ReminderNotificationDelegate: NSObject, UNUserNotificationCenterDelegate {
    static let shared = ReminderNotificationDelegate()

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let info = response.notification.request.content.userInfo
        let url = info["url"] as? String
        Task { @MainActor in
            ReminderNotifications.open(["url": url as Any])
            completionHandler()
        }
    }
}
