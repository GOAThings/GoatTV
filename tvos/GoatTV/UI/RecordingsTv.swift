import GoatCore
import SwiftUI

// O painel das gravações no Apple TV, como no Android TV (RecordingsTv.kt). (O que se diz de uma a decorrer ou quase a começar é da ilha.)

/// O vermelho do direto e das gravações (GoatPalette.Live no Android).
let recordingRed = Theme.hex(0xF2777E)

/// Até [width] de largura, mas só o que precisa (o .frame(maxWidth:) estica até ao máximo).
struct UpTo: Layout {
    let width: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        return child.sizeThatFits(ProposedViewSize(width: min(proposal.width ?? width, width), height: nil))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(width: bounds.width, height: bounds.height))
    }
}

/// "12,3 GB", "850 MB".
func recordingSizeLabel(_ bytes: Int64) -> String {
    bytes >= 1_000_000_000 ? String(format: "%.1f GB", Double(bytes) / 1e9) : "\(max(0, bytes / 1_000_000)) MB"
}

/// A linha de baixo de uma gravação: canal, dia e hora, duração e, se for o caso, como acabou.
func recordingLine(_ s: Strings, _ info: RecordingInfo) -> String {
    let start = Date(timeIntervalSince1970: Double(info.fileStartMs) / 1000)
    var parts = [info.channelName, "\(GuideView.dayLabel(s, info.fileStartMs)) \(hhmm(start))", CatchupBar.duration(info.durationMs)]
    if info.recording {
        parts.append(s.r("rec_badge"))
    } else if info.state == RecordingState.failed {
        parts.append(s.r("recording_state_failed"))
    } else if info.state == RecordingState.stopped {
        parts.append(s.r("recording_state_stopped"))
    }
    return parts.joined(separator: " · ")
}

/// A linha de baixo de uma marcada: canal, dia e hora (e "série").
func scheduledLine(_ s: Strings, _ r: ScheduledRecording) -> String {
    let start = Date(timeIntervalSince1970: Double(r.startMs) / 1000)
    let end = Date(timeIntervalSince1970: Double(r.endMs) / 1000)
    var parts = [r.channelName, "\(GuideView.dayLabel(s, r.startMs)) \(hhmm(start)) – \(hhmm(end))"]
    if r.seriesId != nil { parts.append(s.r("record_series")) }
    return parts.joined(separator: " · ")
}

/// As gravações na TV: um painel de vidro à esquerda (como a pesquisa) com as marcadas e as gravadas, e o espaço livre.
/// OK vê uma gravação; manter OK pára, apaga ou desmarca (o menu que abre é a confirmação, em vez do "carrega outra vez"
/// do Android, que no Siri Remote não tem tecla Menu). Por baixo, o que o tvOS não deixa: só grava com a app aberta, e
/// as gravações ficam na cache.
struct RecordingsPanel: View {
    @Environment(\.panelActivity) private var panelActivity
    @Environment(AppModel.self) private var model
    @Environment(RowMenu.self) private var menus
    let onPlay: (RecordingInfo) -> Void
    @FocusState private var focus: String?
    @State private var free: Int64 = 0

    init(onPlay: @escaping (RecordingInfo) -> Void) {
        self.onPlay = onPlay
    }

    var body: some View {
        let s = model.strings
        let recordings = model.recordings
        let scheduled = recordings.schedule.recordings, aired = recordings.schedule.aired
        let recorded = recordings.list
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .lastTextBaseline) {
                Text(s.r("recordings")).font(Fonts.panelTitle)
                Spacer()
                Text(s.r("recordings_free", recordingSizeLabel(free))).font(Fonts.rowSubtitle).foregroundStyle(Theme.textDim)
            }
            .padding(.horizontal, 16)
            Text(AppModel.openAppWarning(s) + " " + AppModel.cacheWarning(s))
                .font(.goat(size: 20)).foregroundStyle(Theme.textFaint)
                .padding(.horizontal, 16)
                .fixedSize(horizontal: false, vertical: true)
            ScrollView(.vertical, showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: 4) {
                    if scheduled.isEmpty && aired.isEmpty && recorded.isEmpty {
                        Text(s.r("recordings_empty")).font(Fonts.rowSubtitle).foregroundStyle(Theme.textDim)
                            .padding(.horizontal, 16).padding(.bottom, 8)
                        // Algo com foco, para o Voltar continuar a funcionar aqui.
                        Button {} label: { RowContent(title: s.r("recordings")) { EmptyView() } }
                            .buttonStyle(FillRowStyle())
                            .focused($focus, equals: "empty")
                    }
                    if !scheduled.isEmpty || !aired.isEmpty {
                        header(s.r("recordings_scheduled"))
                        ForEach(aired, id: \.id) { p in airedRow(p) }
                        ForEach(scheduled, id: \.id) { r in scheduledRow(r) }
                    }
                    if !recorded.isEmpty {
                        header(s.r("recordings_recorded"))
                        ForEach(recorded, id: \.id) { info in recordedRow(info) }
                    }
                }
                .padding(.vertical, 6)
                .padding(.horizontal, 6)
            }
            HStack(spacing: 30) {
                KeyHint(key: "OK", label: s.t("Watch", "Ver"))
                KeyHint(key: s.t("Hold OK", "Manter OK"), label: holdLabel)
            }
            .padding(.horizontal, 16)
        }
        .padding(.vertical, 28)
        .padding(.horizontal, 16)
        .frame(width: model.panelPoints(model.prefs.panelWidth + 60))
        .frame(maxHeight: .infinity, alignment: .top)
        .glass()
        .focusSection()
        .accessibilityIdentifier("recordings-panel")
        .onChange(of: focus) { _, _ in panelActivity(false) }
        .task(id: recorded.count) { free = recordings.freeBytes() }
        .task {
            try? await Task.sleep(for: .milliseconds(80))
            focus = rows.first ?? "empty"
        }
    }

    /// As linhas, pela ordem: as que já deram e faltam gravar, as marcadas e as gravadas.
    private var rows: [String] {
        let schedule = model.recordings.schedule
        var ids: [String] = schedule.aired.map { "a:" + $0.id }
        ids += schedule.recordings.map { "s:" + $0.id }
        ids += model.recordings.list.map { "r:" + $0.id }
        return ids
    }

    /// O que manter OK faz na linha com foco: desmarcar, parar ou apagar.
    private var holdLabel: String {
        let s = model.strings
        guard let f = focus else { return s.r("recording_delete") }
        if f.hasPrefix("a:") { return s.r("cancel_recording") }
        if f.hasPrefix("s:") {
            let id = String(f.dropFirst(2))
            return model.recordings.schedule.recordings.first { $0.id == id }?.seriesId != nil ? s.r("cancel_series") : s.r("cancel_recording")
        }
        if f.hasPrefix("r:"), model.recordings.isRunning(String(f.dropFirst(2))) { return s.r("stop_recording") }
        return s.r("recording_delete")
    }

    private func header(_ text: String) -> some View {
        Text(text.uppercased(with: model.strings.locale))
            .font(.goat(size: 20, weight: .bold)).tracking(0.6)
            .foregroundStyle(Theme.textFaint)
            .padding(.horizontal, 16).padding(.top, 10)
    }

    private func scheduledRow(_ r: ScheduledRecording) -> some View {
        let s = model.strings
        let cancel = r.seriesId != nil ? s.r("cancel_series") : s.r("cancel_recording")
        let row = HStack(spacing: 16) {
            Image(systemName: r.seriesId != nil ? "record.circle.fill" : "record.circle").font(.system(size: 26)).foregroundStyle(.red)
            RowContent(title: r.title, subtitle: scheduledLine(s, r)) { EmptyView() }
        }
        return Button {} label: { row }
        .buttonStyle(FillRowStyle())
        .focused($focus, equals: "s:" + r.id)
        .accessibilityIdentifier("scheduled:\(r.id)")
        .rowMenu(round: Corners.side.row, page: { [model] _ in
            PopPage(title: r.title, items: [PopItem(id: "cancel", title: cancel, icon: "xmark", after: .then) {
                if let series = r.seriesId { model.cancelSeries(series) } else { model.cancelScheduled(r.id) }
            }])
        }, back: { back("s:" + r.id) }) { _ in row.padding(.horizontal, 24) }
    }

    /// Um programa que já deu, por gravar (ou a gravar-se agora).
    private func airedRow(_ p: AiredProgramme) -> some View {
        let s = model.strings
        let row = HStack(spacing: 16) {
            Image(systemName: "record.circle").font(.system(size: 26)).foregroundStyle(.red)
            RowContent(title: p.title, subtitle: model.airedLine(p)) { EmptyView() }
        }
        return Button {} label: { row }
        .buttonStyle(FillRowStyle())
        .focused($focus, equals: "a:" + p.id)
        .accessibilityIdentifier("aired:\(p.id)")
        .rowMenu(round: Corners.side.row, page: { [model] _ in
            PopPage(title: p.title, items: [PopItem(id: "cancel", title: s.r("cancel_recording"), icon: "xmark", after: .then) { model.cancelAired(p.id) }])
        }, back: { back("a:" + p.id) }) { _ in row.padding(.horizontal, 24) }
    }

    /// O menu fechou-se: o foco volta à linha ou, se ela já não está cá, à primeira.
    private func back(_ id: String) {
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(120))
            let rows = self.rows
            focus = rows.contains(id) ? id : rows.first ?? "empty"
        }
    }

    private func recordedRow(_ info: RecordingInfo) -> some View {
        let s = model.strings
        let running = model.recordings.isRunning(info.id)
        let line: String = [recordingLine(s, info), model.deletesLine(info)].compactMap { $0 }.joined(separator: " · ")
        let row = HStack(spacing: 16) {
            if running { Circle().fill(Color.red).frame(width: 14, height: 14) }
            RowContent(title: info.title, subtitle: line) {
                // De um canal com PIN: o cadeado, como na lista de canais.
                if model.recordingLocked(info) { Image(systemName: "lock.fill").font(.caption).opacity(0.6) }
                // Na cor da linha (escura com foco), um pouco esbatido, como no Android.
                Text(running ? s.r("stop_recording") : recordingSizeLabel(info.bytes)).font(Fonts.rowSubtitle).opacity(0.6)
            }
        }
        return Button { menus.tap { if info.state != RecordingState.failed { onPlay(info) } } } label: { row }
        .buttonStyle(FillRowStyle())
        .focused($focus, equals: "r:" + info.id)
        .accessibilityIdentifier("recording:\(info.id)")
        .rowMenu(round: Corners.side.row, page: { [model] _ in
            let running = model.recordings.isRunning(info.id)
            return PopPage(title: info.title, items: [PopItem(id: "end", title: s.r(running ? "stop_recording" : "recording_delete"), icon: running ? "stop.circle" : "trash", after: .then) {
                if running { model.stopRecording(id: info.id) } else { model.deleteRecording(info.id) }
            }])
        }, back: { back("r:" + info.id) }) { _ in row.padding(.horizontal, 24) }
    }
}
