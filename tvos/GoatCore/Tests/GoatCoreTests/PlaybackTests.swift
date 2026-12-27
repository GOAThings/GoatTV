import Foundation
@testable import GoatCore

/// As regras do leitor: os mesmos casos do GoatTV Android (OpenRetryTest, ChannelPlaybackTest, ZapPacerTest, AfrTest e
/// PrefsTest).
extension CoreTests {
    private static func ladder(_ code: Int?) -> [Int] {
        var out: [Int] = []
        var retry = 1
        while let d = OpenRetry.delayMs(httpCode: code, retry: retry) {
            out.append(d)
            retry += 1
        }
        return out
    }

    /// As regras das tentativas vêm do núcleo partilhado (os casos todos estão lá, PlaybackRulesTest): aqui confere-se a ponte.
    static func playbackRulesFromTheSharedCore() throws {
        func step(started: Bool = false, wasPlaying: Bool = false, onBackup: Bool = false, hasNextFormat: Bool = false,
                  failoverAllowed: Bool = false, noAnswer: Bool = false, retriedMain: Bool = false) -> NextStep {
            PlaybackRules.nextStep(AttemptFailure(live: true, started: started, wasPlaying: wasPlaying, onBackup: onBackup, hasNextFormat: hasNextFormat,
                                                  failoverAllowed: failoverAllowed, reconnect: true, noAnswer: noAnswer, retriedMain: retriedMain))
        }
        try expect(step(hasNextFormat: true, failoverAllowed: true, noAnswer: true), .retryMain)
        try expect(step(hasNextFormat: true, failoverAllowed: true, noAnswer: true, retriedMain: true), .failover)
        try expect(PlaybackRules.retryMainSeconds, 3)
        try expect(step(hasNextFormat: true), .nextFormat)
        try expect(step(onBackup: true), .nextFailover)
        try expect(step(started: true, wasPlaying: true), .reconnect)
        try expect(step(), .giveUp)
        try expect(PlaybackRules.openTimeout(largeBuffer: false), 8)
        try expect(PlaybackRules.openTimeout(largeBuffer: true), 10)
        try expect(PlaybackRules.stallSeconds, 12)
        let stalls = StallCounter()
        try expect(stalls.stalled(nowMs: 0, failoverAllowed: true), false)
        try expect(stalls.stalled(nowMs: 60_000, failoverAllowed: true), true)
        try expect(stalls.count, 0)
        try expect(ZapPacer.settleMs, 350)
        try expect(OpenRetry.busyCodes, [403, 406, 458, 503, 509])
    }

    /// A lista ao lado da imagem é do Kotlin (ListDriverTest): aqui confere-se que o que se pinta e as teclas chegam ao Swift.
    static func channelListsFromTheSharedCore() throws {
        try expect(SceneSprite.allKnown, true)
        try expect(ListDriver.Action.allKnown, true)
        let list = ListDriver()
        list.fit(wide: 1280, high: 720, still: false)
        list.channels(count: 21, playing: 4, keep: 4)
        list.words(rows: 6, chosen: 2, now: 0)
        list.shortcuts(count: 5, own: 3, home: 2)
        list.open(now: 1)
        let scene = list.scene(now: 4)
        try expect(scene.sprites.contains { $0.kind == .tile && $0.index == 4 }, true)
        try expect(scene.picture?.x, BesideSize.left)
        try expect(scene.around, 1)
        try expect(scene.under, 1)
        try expect(list.press(0, 1, run: false, now: 4), .step)
        list.step(run: false, now: 4)
        try expect(list.chosen, 5)
        // Os grupos, e a seguir os atalhos, já em cima das Definições.
        try expect(list.press(-1, 0, run: false, now: 5), .groups)
        list.turn(to: .groups, now: 5)
        try expect(list.level, .groups)
        try expect(list.press(-1, 0, run: false, now: 6), .moved)
        try expect(list.inShortcuts, true)
        try expect(list.pick, 2)
        try expect(list.scene(now: 9).sprites.filter { $0.kind == .shortcut }.count, 5)
        try expect(list.select(), .shortcut)
        try expect(list.press(1, 0, run: false, now: 9), .moved)
        try expect(list.press(1, 0, run: false, now: 10), .pick)
        list.turn(to: .channels, now: 10)
        list.guide(true, now: 11)
        try expect(list.scene(now: 13).guideAlpha, 1)
        try expect(list.scene(now: 13).under, 0)
        list.guide(false, now: 13)
        try expect(list.select(), .play)
        list.choose(now: 15)
        try expect(list.seen(now: 18), false)
        // Com as definições abertas a imagem fica ao lado, sem a lista.
        list.keep(true, now: 20)
        try expect(list.scene(now: 23).picture?.x, BesideSize.left)
        try expect(list.scene(now: 23).sprites.isEmpty, true)
        let time = SteadyTime(now: 0)
        try expect(time.frame(16_666_666) > 0.016, true)
    }

    /// As linhas do guia de um canal e das definições: a escolhida a meio, em grande, e as outras a apagar-se para as pontas.
    static func besideWheelFromTheSharedCore() throws {
        let wheel = BesideWheel()
        wheel.fit(wide: 1280, high: 720, still: false)
        wheel.jump(3)
        let scene = wheel.scene(rows: 9, now: 0, tile: { $0 != 4 }, faint: { $0 == 2 })
        let names = scene.sprites.filter { $0.kind == .name || $0.kind == .rowName }
        try expect(names.first { $0.index == 3 }?.scale, 1)
        try expect(names.first { $0.index == 4 }?.kind, .rowName)
        try expect((names.first { $0.index == 2 }?.alpha ?? 1) < (names.first { $0.index == 4 }?.alpha ?? 0), true)
        try expect(scene.sprites.filter { $0.kind == .more }.map(\.index), [3])
        wheel.to(4, run: false, now: 1)
        try expect(wheel.rests(now: 1.05), false)
        try expect(wheel.rests(now: 4), true)
        try expect(wheel.scene(rows: 9, now: 4, tile: { _ in true }, faint: { _ in false }).sprites.first { $0.kind == .name && $0.scale > 0.99 }?.index, 4)
        try expect(BesideGlow.of(0x808080), 0x2A3446)
    }

    /// Um logótipo vermelho de uma cor só fica branco num mosaico vermelho; sem nada à vista, não há mosaico.
    static func logoTilesFromTheSharedCore() throws {
        var pixels = [UInt32](repeating: 0, count: 32 * 32)
        for y in 8..<24 { for x in 4..<28 where (x + y) % 3 != 0 { pixels[y * 32 + x] = 0xFFE3_0613 } }
        let tile = LogoTile.of(pixels, width: 32, height: 32)
        try expect(tile?.ink, .white)
        try expect((tile?.color ?? 0) >> 16 > 150, true)
        try expect(LogoTile.of([UInt32](repeating: 0, count: 1024), width: 32, height: 32), nil)
        try expect(LogoTile.initials("RTP 1"), "RTP1")
    }

    /// A ilha dos avisos é a regra do Kotlin (IslandTest): aqui confere-se que cada tipo e cada hora chegam ao Swift.
    static func islandFromTheSharedCore() throws {
        let island = IslandRule()
        for (i, kind) in IslandKind.allCases.reversed().enumerated() where kind != .notice {
            island.put(kind.rawValue, kind, now: 0)
            try expect(island.look(now: 1_000 + Int64(i)).big, kind.rawValue)
        }
        for kind in IslandKind.allCases { island.finish(kind.rawValue, now: 2_000) }
        try expect(island.look(now: 9_000).big, nil)
        island.say("favorite", chars: 10, now: 20_000)
        try expect(island.look(now: 20_000), IslandLook(big: "favorite", small: true, next: 21_200))
        try expect(island.look(now: 23_100), IslandLook(big: nil, small: true, next: 33_100))
        try expect(island.look(now: 33_100), IslandLook(big: nil, small: false, next: nil))
        try expect(IslandRule.title("Recording saved: News", name: "News"), "Recording saved")
        try expect(IslandRule.title("News added", name: "News"), nil)
        try expect(IslandRule.neck(from: .zero, radius: 28, to: CGPoint(x: 45, y: 0), radius: 15, stick: 1).count, 8)
        try expect(IslandRule.neck(from: .zero, radius: 28, to: CGPoint(x: 90, y: 0), radius: 15, stick: 1).isEmpty, true)
        try expect(IslandRule.backMs, 1_400)
        // Dois botões lado a lado e um por baixo.
        let spots = [CGPoint(x: 60, y: 0), CGPoint(x: 190, y: 0), CGPoint(x: 70, y: 41)]
        try expect(IslandRule.button(spots, from: 0, dx: 1, dy: 0), 1)
        try expect(IslandRule.button(spots, from: 1, dx: 0, dy: 1), 2)
        try expect(IslandRule.button(spots, from: 0, dx: -1, dy: 0), nil)
    }

    /// O temporizador até ao fim do programa e o salto de dia do guia (SleepRulesTest e DayJumpTest têm o resto).
    static func sleepAndDayJumpFromTheSharedCore() throws {
        let end = SleepRules.live("k1", title: "News", startMs: 0, endMs: 6_000_000, behindMs: 600_000)
        try expect(end.atMs, 6_600_000)
        try expect(SleepRules.offers(end, nowMs: 1_000_000), true)
        try expect(SleepRules.offers(nil, nowMs: 1_000_000), false)
        try expect(SleepRules.follow(6_000_000, id: end.id, end: end, nowMs: 1_000_000), 6_600_000)
        try expect(SleepRules.follow(6_000_000, id: "other", end: end, nowMs: 1_000_000), 6_000_000)
        try expect(SleepRules.archive("k1", title: "Film", startMs: 0, endMs: 6_000_000, positionMs: 1_000_000, speed: 2, nowMs: 0).atMs, 2_500_000)
        try expect(SleepRules.checkSeconds, 5)
        let days = DayJump(), day: Int64 = 86_400_000
        days.press(10 * day, at: 1_000)
        try expect(days.held(forward: true, at: 1_100, min: 0, max: 20 * day), nil)
        try expect(days.held(forward: true, at: 1_000 + Int64(DayJump.firstSeconds * 1000), min: 0, max: 20 * day), 11 * day)
        try expect(days.held(forward: false, at: 9_000, min: 0, max: 20 * day), 10 * day)
    }

    /// As regras do HUD também vêm de lá (HudRulesTest): aqui confere-se que cada botão chega ao Swift.
    static func hudRulesFromTheSharedCore() throws {
        var state = HudState()
        state.canPause = true
        state.canStartOver = true
        state.canRecord = true
        let bar = HudRules.bar(state)
        try expect(bar, [.pause, .startOver, .channels, .guide, .record, .audio, .subtitles, .more])
        try expect(HudRules.first(bar), .pause)
        try expect(HudRules.first([.startOver, .channels, .guide]), .channels)
        var opening = state
        opening.canPause = false
        opening.canRecord = false
        opening.opening = true
        try expect(HudRules.bar(opening), bar)
        try expect(bar.filter { !HudRules.ready($0, opening) }, [.pause, .record])
        try expect(bar.allSatisfy { HudRules.ready($0, state) }, true)
        state.offLive = true
        try expect(HudRules.bar(state)[1], .goLive)
        state.settings = true
        state.backup = true
        try expect(HudRules.more(state), [.favorite, .search, .recordings, .secondChannel, .pictureFit, .backup, .guideChannel, .sleep, .settings])
        state.extras = 3
        state.canAddChannel = false
        state.canSavePicture = true
        try expect(HudRules.more(state), [.favorite, .search, .recordings, .swap, .layout, .changeChannel, .closeChannel, .pictureFit, .backup,
                                          .guideChannel, .sleep, .savePicture, .settings])
        state.canAddChannel = true
        try expect(HudRules.more(state)[5], .addChannel)
        let names = [Double](repeating: 50, count: 8)
        let all = HudRules.fit(bar, names: names, icon: 10, width: 640, roomy: 20, tight: 10)
        try expect(all.tight, false)
        try expect(all.named, [Bool](repeating: true, count: 8))
        try expect(HudRules.fit(bar, names: names, icon: 10, width: 500, roomy: 20, tight: 10).named, [true, true, true, true, true, false, false, false])
        try expect(HudRules.watchedLately(["a", "b", "c"], playing: "a", before: nil), ["b", "c"])
        try expect(HudRules.watchedLately(["a", "b", "c"], playing: "c", before: "a"), ["a", "b"])
        try expect(HudRules.firstCard(current: -1, count: 2), 0)
        try expect(HudRules.firstCard(current: 2, count: 10), 3)
        try expect(ListDividers.isDivider("##### 4K #####"), true)
        try expect(ListDividers.isDivider("Canal+"), false)
        try expect(HudRules.streamLine(height: 1080, fps: 50, sound: "5.1", hdr: nil), "1080p · 50 fps · 5.1")
    }

    static func programmePicturesFromTheSharedCore() throws {
        func entry(_ minutes: Int64, _ episode: String?) -> EpgEntry {
            EpgEntry(title: "x", startMs: 0, endMs: minutes * 60_000, info: EpgInfo(episode: episode))
        }
        try expect(ProgrammeImage.isFilm(entry(95, nil)), true)
        try expect(ProgrammeImage.isFilm(entry(95, "S1 E3")), false)
        try expect(ProgrammeImage.isFilm(entry(30, nil)), false)
        func hundredths(_ width: Int, _ height: Int, _ film: Bool) -> Int { Int((ProgrammeImage.ratio(width: width, height: height, film: film) * 100).rounded()) }
        try expect(hundredths(840, 1040, false), 178)
        try expect(hundredths(840, 1040, true), 67)
        try expect(hundredths(1280, 960, false), 133)
    }

    static func openRetryBusyTriesFourTimesInThreeSeconds() throws {
        for code in [403, 406, 458, 503, 509] {
            try expect(ladder(code), [250, 500, 1_000, 1_500], "\(code)")
            try expect(OpenRetry.isBusy(code), true, "\(code)")
            try expect(OpenRetry.isRefusal(code), true, "\(code)")
        }
    }

    static func openRetryTooManyRequestsWaitsForReal() throws {
        try expect(ladder(429), [2_000, 4_000])
        try expect(OpenRetry.isBusy(429), false)
        try expect(OpenRetry.isRefusal(429), true)
    }

    static func openRetryNotFoundOnceMore() throws {
        try expect(ladder(404), [250])
        try expect(ladder(410), [250])
        try expect(OpenRetry.isBusy(404), false)
    }

    static func openRetryOtherErrorsShorter() throws {
        try expect(ladder(nil), [0, 500, 1_000])
        try expect(ladder(500), [0, 500, 1_000])
        try expect(OpenRetry.isBusy(nil), false)
    }

    // As tentativas de um canal em direto: o .ts (0) e o m3u8 (1).

    static func formatFallbackRefusalFallsBackWithoutLearning() throws {
        var f = FormatFallback()
        f.restart()
        // O .ts foi recusado (403) durante as tentativas rápidas: há canais que o fornecedor só dá em m3u8.
        try expect(f.next(after: 403, count: 2), 1)
        // Deu em m3u8, mas não se aprende para a conta: noutro canal, o .ts pode dar.
        try expect(f.learns(candidateIndex: 1, live: true), false)
        // Um 429 também não se aprende.
        var g = FormatFallback()
        try expect(g.next(after: 429, count: 2), 1)
        try expect(g.learns(candidateIndex: 1, live: true), false)
    }

    static func formatFallbackOtherFailureLearns() throws {
        // O .ts não existe (404) ou não respondeu: o m3u8 que deu fica a ser o preferido (só no direto).
        for code: Int? in [404, nil, 500] {
            var f = FormatFallback()
            try expect(f.next(after: code, count: 2), 1, "\(code.map(String.init) ?? "nil")")
            try expect(f.learns(candidateIndex: 1, live: true), true, "\(code.map(String.init) ?? "nil")")
            try expect(f.learns(candidateIndex: 1, live: false), false, "\(code.map(String.init) ?? "nil")")
        }
        // O primeiro formato não se aprende: já é o preferido.
        try expect(FormatFallback().learns(candidateIndex: 0, live: true), false)
    }

    static func formatFallbackRefusedEverywhereShowsTheError() throws {
        var f = FormatFallback()
        try expect(f.next(after: 403, count: 2), 1)
        // Os dois recusados: o erro explicado e, mais tarde, outra volta desde o .ts.
        try expect(f.next(after: 403, count: 2), nil)
        f.restart()
        try expect(f.index, 0)
        try expect(f.fellBackOnRefusal, false)
        // Nesta volta o .ts não existe e o m3u8 dá: já se aprende (a recusa era da volta anterior).
        try expect(f.next(after: 404, count: 2), 1)
        try expect(f.learns(candidateIndex: 1, live: true), true)
    }

    static func zapPacerOnePressOpensAtOnce() throws {
        var p = ZapPacer()
        try expect(p.delayFor(nowMs: 10_000, setting: Prefs.ZapDelay.auto), 0)
        try expect(p.delayFor(nowMs: 12_000, setting: Prefs.ZapDelay.auto), 0)
    }

    static func zapPacerFlippingOpensWhereYouStop() throws {
        var p = ZapPacer()
        let auto = Prefs.ZapDelay.auto
        try expect(p.delayFor(nowMs: 0, setting: auto), 0)
        try expect(p.delayFor(nowMs: 200, setting: auto), ZapPacer.settleMs)
        try expect(p.delayFor(nowMs: 450, setting: auto), ZapPacer.settleMs)
        try expect(p.delayFor(nowMs: 900, setting: auto), ZapPacer.settleMs)
        try expect(p.delayFor(nowMs: 900 + ZapPacer.flipWindowMs, setting: auto), 0)
    }

    static func zapPacerOffAndFixed() throws {
        var p = ZapPacer()
        for t: Int64 in [0, 50, 100] { try expect(p.delayFor(nowMs: t, setting: Prefs.ZapDelay.off), 0) }
        var q = ZapPacer()
        try expect(q.delayFor(nowMs: 0, setting: 1_000), 1_000)
        try expect(q.delayFor(nowMs: 60_000, setting: 2_000), 2_000)
    }

    static func frameRateSnap() throws {
        try expect(FrameRate.snap(15), 15)
        try expect(FrameRate.snap(25.1), 25)
        try expect(FrameRate.snap(29.971), 29.97)
        try expect(FrameRate.snap(59.95), 59.94)
        try expect(FrameRate.snap(23.98), 23.976)
    }

    static func afrSessionModes() throws {
        var off = AfrSession()
        try expect(off.onFps(mode: Prefs.AfrMode.off, fps: 25), nil)

        var start = AfrSession()
        try expect(start.onFps(mode: Prefs.AfrMode.start, fps: 25), 25)
        try expect(start.onFps(mode: Prefs.AfrMode.start, fps: 25), nil)
        start.newChannel()
        try expect(start.onFps(mode: Prefs.AfrMode.start, fps: 29.97), nil)
        start.reset()
        try expect(start.onFps(mode: Prefs.AfrMode.start, fps: 29.97), 29.97)

        var always = AfrSession()
        try expect(always.onFps(mode: Prefs.AfrMode.always, fps: 25), 25)
        try expect(always.onFps(mode: Prefs.AfrMode.always, fps: 25), nil)
        always.newChannel()
        try expect(always.onFps(mode: Prefs.AfrMode.always, fps: 59.94), 59.94)
    }

    static func prefsAfrModeKeepsTheOldKey() throws {
        func mode(_ s: [String: JSON]) -> String { Prefs(settings: .object(s)).afrMode }
        try expect(mode(["afr": true]), Prefs.AfrMode.always)
        try expect(mode(["afr": false]), Prefs.AfrMode.off)
        try expect(mode([:]), Prefs.AfrMode.off)
        try expect(mode(["afr": false, "afr_mode": "start"]), Prefs.AfrMode.off)
        try expect(mode(["afr": true, "afr_mode": "start"]), Prefs.AfrMode.start)
        try expect(mode(["afr": true, "afr_mode": "x"]), Prefs.AfrMode.always)
        // Escrever um modo escreve as duas chaves (desligado apaga o modo).
        for m in Prefs.AfrMode.all {
            var settings: [String: JSON] = ["afr": true, "afr_mode": "always"]
            for (k, v) in Prefs.afrModeValues(m) {
                if let v { settings[k] = v } else { settings.removeValue(forKey: k) }
            }
            let p = Prefs(settings: .object(settings))
            try expect(p.afrMode, m)
            try expect(p.afr, m != Prefs.AfrMode.off)
            if m == Prefs.AfrMode.off { try expect(settings, ["afr": false]) }
        }
    }

    static func prefsNewKeysAcceptOnlyTheirOptions() throws {
        func p(_ s: [String: JSON]) -> Prefs { Prefs(settings: .object(s)) }
        try expect(p([:]).zapDelayMs, Prefs.ZapDelay.auto)
        try expect(p(["zap_delay_ms": 2_000]).zapDelayMs, 2_000)
        try expect(p(["zap_delay_ms": 0]).zapDelayMs, Prefs.ZapDelay.off)
        try expect(p(["zap_delay_ms": 700]).zapDelayMs, Prefs.ZapDelay.auto)
        try expect(p(["engine": "aether"]).engine, "aether")
        try expect(p(["engine": "mpv"]).engine, "exo")
        try expect(p(["afr_fallback": "50"]).afrFallback, Prefs.AfrFallback.hz50)
        try expect(p(["afr_fallback": "48"]).afrFallback, Prefs.AfrFallback.none)
        try expect(Prefs.AfrFallback.fps(Prefs.AfrFallback.hz5994), 59.94)
        try expect(p(["audio_language": " PT "]).audioLanguage, "pt")
        try expect(p(["audio_language": "português"]).audioLanguage, "")
        try expect(p(["subtitle_language": "eng"]).subtitleLanguage, "eng")
        try expect(p(["catchup_offset_min": -900]).catchupOffsetMin, -720)
        try expect(p(["catchup_offset_min": 60]).catchupOffsetMin, 60)
        try expect(p([:]).recordPaddingBeforeMin, 1)
        try expect(p([:]).recordPaddingAfterMin, 2)
        try expect(p(["record_padding_before_min": 5, "record_padding_after_min": 3]).recordPaddingBeforeMin, 5)
        try expect(p(["record_padding_after_min": 3]).recordPaddingAfterMin, 2)
    }
}
