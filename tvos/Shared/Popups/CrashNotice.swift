import SwiftUI

/// A app fechou-se sozinha da última vez: mandar o relatório? (Já: pode voltar a fechar-se antes de alguém chegar às Definições.)
struct CrashNotice: View {
    @Environment(AppModel.self) private var model
    @State private var asked = false

    var body: some View {
        MiddleNotice(key: "crash", kind: .card, question: question)
            .onChange(of: model.report) { _, state in
                guard asked else { return }
                switch state {
                case .sent(let id): model.showToast(model.strings.r("report_sent", id), .done)
                case .failed(let why): model.showToast(why, .warning)
                default: return
                }
                asked = false
            }
    }

    private var question: MiddleQuestion? {
        guard model.crashPrompt else { return nil }
        let s = model.strings, app = model
        let send = PopButton(label: s.r("send_report")) {
            asked = true
            app.crashPrompt = false
            app.sendReport("App closed unexpectedly (sent from the prompt at launch)")
        }
        return MiddleQuestion(title: s.r("closed_unexpectedly"), icon: "exclamationmark.bubble.fill", text: [s.r("closed_unexpectedly_sub")],
                              buttons: [send, PopButton(label: s.r("not_now")) { app.crashPrompt = false }], onBack: { app.crashPrompt = false })
    }
}
