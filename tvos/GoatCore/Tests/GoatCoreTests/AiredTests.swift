import Foundation
@testable import GoatCore

/// Gravar um programa que já deu, apagar as gravações antigas e as regras dos nomes dos grupos (os mesmos casos do Android).
extension CoreTests {
    /// [seconds] de vídeo a partir da imagem [fromMs], a 25 por segundo: a hora de cada uma e, no relógio do emissor, o dobro do tempo.
    private static func airedStream(_ fromMs: Int64, _ seconds: Int) -> [UInt8] {
        var out: [UInt8] = []
        for i in 0..<Int64(seconds * 25) {
            let ms = fromMs + i * 40, t = ms * 90, clock = (fromMs + i * 80) * 90
            var p = [UInt8](repeating: 0x22, count: 188)
            (p[0], p[1], p[2], p[3], p[4], p[5]) = (0x47, 0x41, 0x00, 0x30, 7, 0x10)
            p[6] = UInt8(truncatingIfNeeded: clock >> 25)
            p[7] = UInt8(truncatingIfNeeded: clock >> 17)
            p[8] = UInt8(truncatingIfNeeded: clock >> 9)
            p[9] = UInt8(truncatingIfNeeded: clock >> 1)
            p[10] = 0x7E
            p[11] = 0
            (p[12], p[13], p[14], p[15], p[18], p[19], p[20]) = (0, 0, 1, 0xE0, 0x80, 0x80, 5)
            p[21] = 0x21 | UInt8(truncatingIfNeeded: (t >> 29) & 0x0E)
            p[22] = UInt8(truncatingIfNeeded: t >> 22)
            p[23] = UInt8(truncatingIfNeeded: (t >> 14) & 0xFE) | 1
            p[24] = UInt8(truncatingIfNeeded: t >> 7)
            p[25] = UInt8(truncatingIfNeeded: (t << 1) & 0xFE) | 1
            out += p
            // O resto da imagem, com o número dela.
            var q = [UInt8](repeating: UInt8(truncatingIfNeeded: ms / 40), count: 188)
            (q[0], q[1], q[2], q[3]) = (0x47, 0x01, 0x00, 0x10)
            out += q
        }
        return out
    }

    private static func airedFeed(_ writer: AiredWriter, _ data: [UInt8]) throws -> AiredWriter.Step {
        for at in stride(from: 0, to: data.count, by: 7_000) {
            let step = try writer.feed(Data(data[at..<min(at + 7_000, data.count)]))
            if step != .more { return step }
        }
        return .more
    }

    private static func airedProgramme(_ wantedMs: Int64) -> AiredProgramme {
        AiredProgramme(id: "a", playlistId: "p", channelKey: "101", channelName: "RTP 1", logo: nil, title: "Telejornal", startMs: 60_000, endMs: wantedMs, fromMs: 0, toMs: wantedMs)
    }

    static func airedWriterContinuesWhereItStopped() throws {
        let out = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent("aired-\(UUID().uuidString)/a.ts")
        defer { try? FileManager.default.removeItem(at: out.deletingLastPathComponent()) }
        var p = airedProgramme(120_000)
        let whole = airedStream(0, 200)
        // A ligação cai aos 50 s.
        var writer = try AiredWriter(out, programme: p)
        try writer.begin(skipMs: 0)
        try expect(try airedFeed(writer, Array(whole[0..<(50 * 25 * 376)])), .more)
        writer.finish()
        try expect(writer.savedMs, 49_960)
        // A app acabou a meio, com mais no ficheiro do que se tomou nota: continua-se da nota.
        (p.savedMs, p.bytes) = (writer.savedMs, writer.bytes)
        _ = try writer.feed(Data(whole[(50 * 25 * 376)..<(51 * 25 * 376)]))
        writer.close()
        writer = try AiredWriter(out, programme: p)
        try expect(writer.bytes, Int64(50 * 25 * 376))
        // O servidor trabalha ao minuto: volta a dar tudo desde o início, e salta-se o que já cá está.
        try writer.begin(skipMs: 49_960)
        try expect(try airedFeed(writer, whole), .ended)
        writer.close()
        try expect(writer.savedMs, 120_000)
        // Os dois minutos, sem um buraco nem nada a dobrar (na emenda, a última imagem repete-se).
        let data = [UInt8](try Data(contentsOf: out))
        let pictures = stride(from: 0, to: data.count, by: 188).filter { data[$0 + 1] & 0x40 == 0 }.map { Int(data[$0 + 4]) }
        try expect(pictures.count, 3_001)
        try expect(zip(pictures, pictures.dropFirst()).filter { ($0.0 + 1) % 256 != $0.1 }.count, 1)

        // Uma resposta vazia, a meio, não acaba nada.
        (p.savedMs, p.bytes) = (60_000, Int64(data.count))
        writer = try AiredWriter(out, programme: p)
        try writer.begin(skipMs: 0)
        writer.finish()
        try expect(writer.savedMs, 60_000)
        writer.close()
        // Um portal começa no programa, e não na margem antes dele: o que falta à frente não se volta a pedir.
        (p.savedMs, p.bytes) = (0, 0)
        writer = try AiredWriter(out, programme: p)
        try writer.begin(skipMs: -60_000)
        try expect(writer.savedMs, 0)
        try expect(try airedFeed(writer, Array(whole[0..<(10 * 25 * 376)])), .more)
        try expect(writer.savedMs, 69_960)
        writer.close()

        // Não é vídeo.
        writer = try AiredWriter(out, programme: airedProgramme(120_000))
        try writer.begin(skipMs: 0)
        try expect(try airedFeed(writer, [UInt8](String(repeating: "<html>not found</html>", count: 1_000).utf8)), .notTs)
        writer.close()
    }

    static func airedRecordingRules() throws {
        let minute: Int64 = 60_000
        try expect(AiredRecording.window(10 * minute, 40 * minute, 2, 5, now: 1_000 * minute), RecordingPlan.Window(fromMs: 8 * minute, toMs: 45 * minute))
        try expect(AiredRecording.complete(savedMs: 60 * minute, wantedMs: 60 * minute), true)
        try expect(AiredRecording.complete(savedMs: 30 * minute, wantedMs: 60 * minute), false)
        try expect(AiredRecording.retryMs(0), 1_000)
        try expect(AiredRecording.retryMs(4), nil)
        try expect(AiredRecording.room(watching: false, others: 0, limit: nil), .alone)
        try expect(AiredRecording.room(watching: true, others: 0, limit: nil), AiredRecording.Room.full)
        try expect(AiredRecording.room(watching: true, others: 0, limit: 2), .beside)
        try expect(airedProgramme(10_000).percent, 0)
        // Uma linha sem nada para pedir não se lê.
        try expect(AiredProgramme(json: .object(["id": "a", "fromMs": 5, "toMs": 5])), nil)
    }

    static func oldRecordingsGoAfterTheChosenDays() throws {
        let day: Int64 = 86_400_000
        var info = try JSON.parse(Data(recordingFixture.utf8)).object ?? [:]
        info["fileEndMs"] = .number(Double(10 * day))
        let old = RecordingInfo(json: .object(info))!
        var s = Schedule()
        try expect(RecordingKeep.deletesAt(old, s), nil)
        // Ao ligar a definição, os dias contam desde aí.
        RecordingKeep.set(&s, days: 7, now: 100 * day)
        try expect(RecordingKeep.deletesAt(old, s), 107 * day)
        RecordingKeep.set(&s, days: 7, now: 103 * day)
        try expect(s.keepSinceMs, 100 * day)
        try expect(RecordingKeep.soon(107 * day, now: 104 * day), true)
        try expect(RecordingKeep.soon(107 * day, now: 103 * day), false)
        // Nunca sem a lista o ter dito durante três dias: um disco que volta depois de semanas.
        try expect(RecordingKeep.due(old, s, now: 200 * day), 203 * day)
        RecordingKeep.tell(&s, [old], now: 200 * day)
        try expect(RecordingKeep.due(old, s, now: 202 * day), 203 * day)
        RecordingKeep.tell(&s, [old], now: 202 * day)
        try expect(s.told[old.id], 200 * day)
        info["state"] = .string(RecordingState.recording)
        try expect(RecordingKeep.deletesAt(RecordingInfo(json: .object(info))!, s), nil)
    }

    static func groupRulesOnlyChangeWhatIsShown() throws {
        let playlist = Playlist(id: "p", type: .m3u, name: "Lista", url: "http://example.com/l.m3u")
        func channel(_ i: Int, _ group: String) -> Channel { Channel(uid: i, key: "c\(i)", num: i, name: "Canal \(i)", logo: nil, categoryId: group) }
        let raw = PlaylistContent(playlist: playlist, categories: [Category(id: "a", name: "PT | Desporto"), Category(id: PlaylistContent.others, name: PlaylistContent.others)],
                                  channels: [channel(1, "a"), channel(2, PlaylistContent.others)])
        let prefs = Prefs(settings: .object(["group_rules": .object(["p": .array([.object(["find": "PT | ", "replace": ""]), .object(["find": "Outros", "replace": "x"])])]),
                                             "name_rules": .object(["p": .array([.object(["find": "HD", "replace": ""])])]), "record_keep_days": 30]))
        try expect(prefs.ruleCount("p"), 3)
        try expect(prefs.recordKeepDays, 30)
        try expect(Prefs(settings: .object(["record_keep_days": 5])).recordKeepDays, 0)
        let shown = ContentView.apply(raw, ContentView.options(prefs, playlistId: "p"))
        try expect(shown.categoryName("a"), "Desporto")
        try expect(shown.listedName("a"), "PT | Desporto")
        try expect(shown.categoryName(PlaylistContent.others), PlaylistContent.others)
        try expect(shown.categories.map(\.id), raw.categories.map(\.id))
        // O país de um grupo vem do nome do fornecedor.
        var one = prefs
        one.groupCountries = ["p": ["pt"]]
        try expect(Library(content: shown, prefs: one, favorites: [], recents: []).isGroupHidden("a"), false)
    }
}
