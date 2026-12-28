import Foundation
@testable import GoatCore

/// Os testes do núcleo, como funções simples: correm no Xcode (XCTest, ver XCTestRunner.swift) e em Linux sem XCTest.
enum CoreTests {
    struct Failure: Error, CustomStringConvertible {
        let description: String
    }

    static func expect<T: Equatable>(_ actual: T, _ expected: T, _ what: String = "", line: Int = #line) throws {
        if actual != expected { throw Failure(description: "linha \(line) \(what): esperava \(expected), veio \(actual)") }
    }

    static let all: [(String, () throws -> Void)] = [
        ("hashes", hashes),
        ("configWaitSteps", configWaitSteps),
        ("accentsInLight", accentsInLight),
        ("popupMenu", popupMenu),
        ("popupMini", popupMini),
        ("popupPull", popupPull),
        ("popupCornerPull", popupCornerPull),
        ("popupCorner", popupCorner),
        ("popupLift", popupLift),
        ("goatCoreH264Aac", goatCoreH264Aac),
        ("goatCoreHevcAc3", goatCoreHevcAc3),
        ("goatCoreEac3", goatCoreEac3),
        ("goatCoreLevelsDecodedAudio", goatCoreLevelsDecodedAudio),
        ("goatCoreMpeg2IsReported", goatCoreMpeg2IsReported),
        ("goatCoreFarDecodeTimes", goatCoreFarDecodeTimes),
        ("goatCoreMpeg2GoesToSoftware", goatCoreMpeg2GoesToSoftware),
        ("goatCoreJoinsMidStream", goatCoreJoinsMidStream),
        ("goatCoreChannelChange", goatCoreChannelChange),
        ("tsSeekLandsNearThePoint", tsSeekLandsNearThePoint),
        ("tsSeekFromTheStartNeedsOneRead", tsSeekFromTheStartNeedsOneRead),
        ("channelMatchNormalize", channelMatchNormalize),
        ("channelMatchFind", channelMatchFind),
        ("channelMatchCoverage", channelMatchCoverage),
        ("channelMatchRanked", channelMatchRanked),
        ("channelMatchReview", channelMatchReview),
        ("channelMatchFailovers", channelMatchFailovers),
        ("channelNames", channelNames),
        ("channelVariants", channelVariants),
        ("channelIndex", channelIndex),
        ("bugReport", bugReport),
        ("stalker", stalker),
        ("appUpdate", appUpdate),
        ("m3u", m3u),
        ("m3uKeys", m3uKeys),
        ("m3uNumbers", m3uNumbers),
        ("xtream", xtream),
        ("xtreamUrls", xtreamUrls),
        ("xmltv", xmltv),
        ("xmltvOddities", xmltvOddities),
        ("xmltvTime", xmltvTime),
        ("normalizeName", normalizeName),
        ("savedPlaylist", savedPlaylist),
        ("savedGuides", savedGuides),
        ("oneSchedule", oneSchedule),
        ("oneScheduleAlways", oneScheduleAlways),
        ("brokenFiles", brokenFiles),
        ("largeBodies", largeBodies),
        ("streams", streams),
        ("settingsMerge", settingsMerge),
        ("prefs", prefs),
        ("library", library),
        ("config", config),
        ("json", json),
        ("catchup", catchup),
        ("epgCatalog", epgCatalog),
        ("playlistForm", playlistForm),
        ("providerNumbers", providerNumbers),
        ("archiveDays", archiveDays),
        ("duplicateGroups", duplicateGroups),
        ("m3uLongLine", m3uLongLine),
        ("controlCharacters", controlCharacters),
        ("udpAddresses", udpAddresses),
        ("rtpPayloads", rtpPayloads),
        ("udpChannel", udpChannel),
        ("playlistAfterStop", playlistAfterStop),
        ("pinAttempts", pinAttempts),
        ("providerOutage", providerOutage),
        ("epgFailure", epgFailure),
        ("favoriteLists", favoriteLists),
        ("lanRequestAccepts", lanRequestAccepts),
        ("lanRequestBody", lanRequestBody),
        ("tvSend", tvSend),
        ("lanRequestRefuses", lanRequestRefuses),
        ("lanRequestHosts", lanRequestHosts),
        ("lanRequestLimit", lanRequestLimit),
        ("lanRequestMalformed", lanRequestMalformed),
        ("lanPeer", lanPeer),
        ("phoneListLeavesOutHiddenAndLocked", phoneListLeavesOutHiddenAndLocked),
        ("phoneListLockedEvenWithoutPin", phoneListLockedEvenWithoutPin),
        ("phoneListNoCurrent", phoneListNoCurrent),
        ("phoneListLogos", phoneListLogos),
        ("phoneListCap", phoneListCap),
        ("phoneKeys", phoneKeys),
        ("phoneNow", phoneNow),
        ("tsScannerFindsPcrsAcrossChunksAndResyncs", tsScannerFindsPcrsAcrossChunksAndResyncs),
        ("tsScannerRejectsNonTs", tsScannerRejectsNonTs),
        ("tsScannerUndecidedWithFewBytes", tsScannerUndecidedWithFewBytes),
        ("ringReadsBackWhatWasWritten", ringReadsBackWhatWasWritten),
        ("ringWaitsAtTheLiveEdgeAndWakesUpWithNewData", ringWaitsAtTheLiveEdgeAndWakesUpWithNewData),
        ("ringWrapsAroundAndReportsOverrun", ringWrapsAroundAndReportsOverrun),
        ("ringIndexFollowsThePcrClock", ringIndexFollowsThePcrClock),
        ("ringPcrJumpContinuesTheClock", ringPcrJumpContinuesTheClock),
        ("ringBurstsWithoutPcrAtTheStartAreNotCountedTwice", ringBurstsWithoutPcrAtTheStartAreNotCountedTwice),
        ("ringLiveEdgeMovesWithTheClockBetweenBursts", ringLiveEdgeMovesWithTheClockBetweenBursts),
        ("ringSegmentsDoNotMixAndReportBoundary", ringSegmentsDoNotMixAndReportBoundary),
        ("ringFlakyProviderSavesOnlyTheRecordedTime", ringFlakyProviderSavesOnlyTheRecordedTime),
        ("ringLiveEdgeStopsWhileDisconnected", ringLiveEdgeStopsWhileDisconnected),
        ("ringFinishedStreamEndsOrThrowsAfterTheData", ringFinishedStreamEndsOrThrowsAfterTheData),
        ("ringFailureBeforeAnyDataIsThrownRightAway", ringFailureBeforeAnyDataIsThrownRightAway),
        ("ringKeepsAtMostMaxAge", ringKeepsAtMostMaxAge),
        ("ringDropsThePreviousProgramme", ringDropsThePreviousProgramme),
        ("ringShorterMaxAgeTrimsRightAway", ringShorterMaxAgeTrimsRightAway),
        ("ringShrinksToTheChannelBitrateAfterAMinute", ringShrinksToTheChannelBitrateAfterAMinute),
        ("ringCloseWakesReadersAndDeletesTheFile", ringCloseWakesReadersAndDeletesTheFile),
        ("ringServerServesFromAnOffsetAndWaitsAtTheLiveEdge", ringServerServesFromAnOffsetAndWaitsAtTheLiveEdge),
        ("ringServerEndsAtTheSegmentBoundary", ringServerEndsAtTheSegmentBoundary),
        ("ringServerRefusesOtherPaths", ringServerRefusesOtherPaths),
        ("ringServerAnswers502WhenTheStreamNeverCame", ringServerAnswers502WhenTheStreamNeverCame),
        ("ringServerStopCutsAWaitingResponse", ringServerStopCutsAWaitingResponse),
        ("openRetryBusyTriesFourTimesInThreeSeconds", openRetryBusyTriesFourTimesInThreeSeconds),
        ("playbackRulesFromTheSharedCore", playbackRulesFromTheSharedCore),
        ("hudRulesFromTheSharedCore", hudRulesFromTheSharedCore),
        ("sleepAndDayJumpFromTheSharedCore", sleepAndDayJumpFromTheSharedCore),
        ("islandFromTheSharedCore", islandFromTheSharedCore),
        ("channelListsFromTheSharedCore", channelListsFromTheSharedCore),
        ("besideWheelFromTheSharedCore", besideWheelFromTheSharedCore),
        ("logoTilesFromTheSharedCore", logoTilesFromTheSharedCore),
        ("recordingsOfPinChannels", recordingsOfPinChannels),
        ("lockedChannels", lockedChannels),
        ("copiesAreLockedTogether", copiesAreLockedTogether),
        ("programmePicturesFromTheSharedCore", programmePicturesFromTheSharedCore),
        ("m3uKeysMatchTheBackendFixture", m3uKeysMatchTheBackendFixture),
        ("openRetryTooManyRequestsWaitsForReal", openRetryTooManyRequestsWaitsForReal),
        ("openRetryNotFoundOnceMore", openRetryNotFoundOnceMore),
        ("openRetryOtherErrorsShorter", openRetryOtherErrorsShorter),
        ("formatFallbackRefusalFallsBackWithoutLearning", formatFallbackRefusalFallsBackWithoutLearning),
        ("formatFallbackOtherFailureLearns", formatFallbackOtherFailureLearns),
        ("formatFallbackRefusedEverywhereShowsTheError", formatFallbackRefusedEverywhereShowsTheError),
        ("zapPacerOnePressOpensAtOnce", zapPacerOnePressOpensAtOnce),
        ("zapPacerFlippingOpensWhereYouStop", zapPacerFlippingOpensWhereYouStop),
        ("zapPacerOffAndFixed", zapPacerOffAndFixed),
        ("frameRateSnap", frameRateSnap),
        ("afrSessionModes", afrSessionModes),
        ("prefsAfrModeKeepsTheOldKey", prefsAfrModeKeepsTheOldKey),
        ("prefsNewKeysAcceptOnlyTheirOptions", prefsNewKeysAcceptOnlyTheirOptions),
        ("languagesIsoCodes", languagesIsoCodes),
        ("languagesNames", languagesNames),
        ("languagesLabels", languagesLabels),
        ("languagesEveryChoiceHasAName", languagesEveryChoiceHasAName),
        ("trackPickPreferredLanguage", trackPickPreferredLanguage),
        ("trackPickSurround", trackPickSurround),
        ("trackPickSurroundWaitsForTheChannels", trackPickSurroundWaitsForTheChannels),
        ("trackPickSubtitles", trackPickSubtitles),
        ("trackChoiceKeepsAManualPick", trackChoiceKeepsAManualPick),
        ("m3uCatchupAttributes", m3uCatchupAttributes),
        ("m3uCatchupAliasesAndRefusals", m3uCatchupAliasesAndRefusals),
        ("m3uCatchupUrls", m3uCatchupUrls),
        ("m3uCatchupFormats", m3uCatchupFormats),
        ("m3uCatchupRequest", m3uCatchupRequest),
        ("stalkerArchiveDays", stalkerArchiveDays),
        ("stalkerArchivePicksThePortalProgrammeWhenTimesDrift", stalkerArchivePicksThePortalProgrammeWhenTimesDrift),
        ("recordingFilesReadAndWriteTheAndroidFormat", recordingFilesReadAndWriteTheAndroidFormat),
        ("recordingCut", recordingCut),
        ("recordingPlanDecisions", recordingPlanDecisions),
        ("providerConnections", providerConnections),
        ("recordingConnectionWait", recordingConnectionWait),
        ("recoveryNeedsPictureAndSound", recoveryNeedsPictureAndSound),
        ("recordingPlanConflictsWakeSeriesAndPrune", recordingPlanConflictsWakeSeriesAndPrune),
        ("recordingWriterCopiesTheProgrammeCutAtIndexPoints", recordingWriterCopiesTheProgrammeCutAtIndexPoints),
        ("recordingWriterFollowsLiveUntilTheEnd", recordingWriterFollowsLiveUntilTheEnd),
        ("recordingWriterStopsAndKeepsWhatItHas", recordingWriterStopsAndKeepsWhatItHas),
        ("recordingWriterSegmentsSpaceAndNothing", recordingWriterSegmentsSpaceAndNothing),
        ("airedWriterContinuesWhereItStopped", airedWriterContinuesWhereItStopped),
        ("airedRecordingRules", airedRecordingRules),
        ("oldRecordingsGoAfterTheChosenDays", oldRecordingsGoAfterTheChosenDays),
        ("groupRulesOnlyChangeWhatIsShown", groupRulesOnlyChangeWhatIsShown),
    ]

    /// Os limites do guia da conta trazem a frase do servidor; os outros erros ficam como estavam.
    static func epgFailure() throws {
        func failure(_ status: Int, _ body: String?) throws -> Error {
            Backend.epgFailure(status, try body.map { try JSON.parse(Data($0.utf8)) })
        }
        try expect(try failure(400, #"{"status":400,"code":"mapping_limit","message":"Too many.","data":{}}"#) as? Backend.Rejected,
                   Backend.Rejected(status: 400, code: "mapping_limit", message: "Too many."))
        try expect(try failure(429, #"{"data":{"code":"new_country_limit"},"message":"  "}"#) as? Backend.Rejected,
                   Backend.Rejected(status: 429, code: "new_country_limit", message: nil))
        try expect(try failure(500, #"{"code":"other","message":"Something went wrong."}"#) as? Backend.Failure, Backend.Failure.http(500))
        try expect(try failure(429, nil) as? Backend.Failure, Backend.Failure.http(429))
    }

    static func pinAttempts() throws {
        var a = PinAttempts()
        var now: Int64 = 1_000_000
        for _ in 0..<2 {
            try expect(a.check(now: now, correct: false), false)
            try expect(a.waitMs(now: now), 0)
        }
        try expect(a.check(now: now, correct: false), false)
        try expect(a.waitMs(now: now), 30_000)
        try expect(a.check(now: now + 1_000, correct: true), false, "o PIN certo também espera")
        now += 30_000
        try expect(a.check(now: now, correct: false), false)
        try expect(a.waitMs(now: now), 60_000)
        // Reabrir a app: continua a contar.
        var reopened = PinAttempts(failures: a.failures, lastFailureAt: a.lastFailureAt)
        try expect(reopened.waitMs(now: now + 10_000), 50_000)
        now += 60_000
        try expect(a.check(now: now, correct: true), true)
        try expect(a.failures, 0)
        try expect(PinAttempts.delay(failures: 2), 0)
        try expect(PinAttempts.delay(failures: Int.max), 3_600_000)
        // O relógio andou para trás: não fica preso para sempre.
        var back = PinAttempts(failures: 3, lastFailureAt: 10_000_000)
        try expect(back.waitMs(now: 1_000), 30_000)
        try expect(back.check(now: 31_000, correct: true), true)
    }

    /// Uma lista em baixo: 5 minutos, ou até um canal dela dar; só os erros da conta ou do servidor (como no Android).
    static func providerOutage() throws {
        var o = ProviderOutage()
        var now: Int64 = 1_000
        o.markDown("a", now: now)
        try expect(o.isDown("a", now: now), true)
        try expect(o.isDown("b", now: now), false)
        now += ProviderOutage.windowMs - 1
        try expect(o.isDown("a", now: now), true)
        now += 1
        try expect(o.isDown("a", now: now), false)
        o.markDown("a", now: now)
        o.clear("a")
        try expect(o.isDown("a", now: now), false)
        for code in [401, 429, 456, 458, 500, 502, 503, 513] { try expect(ProviderOutage.providerWide(code), true, "\(code)") }
        for code in [nil, 200, 302, 403, 404, 410] as [Int?] { try expect(ProviderOutage.providerWide(code), false, "\(String(describing: code))") }
    }

    /// Números do fornecedor fora do que faz sentido: nunca terminam a app, ficam com o valor por omissão.
    static func providerNumbers() throws {
        for num in ["\"1e300\"", "\"nan\"", "\"inf\"", "1e300", "\"9223372036854775807\""] {
            let streams = try Xtream.parseStreams(Data(#"[{"stream_id":"1","num":\#(num)}]"#.utf8))
            try expect(streams.first?.num, 1, num)
        }
        let huge = try Xtream.parseStreams(Data(#"[{"stream_id":"1","tv_archive_duration":"1e19"}]"#.utf8))
        try expect(huge.first?.archiveDays, 0)
        let censored = Stalker.parseChannels(try JSON.parse(Data(#"[{"id":"1","cmd":"x","number":"1e300"}]"#.utf8)).array ?? [], endpoint: "", channelName: { $0 })
        try expect(censored.first?.num, 1)
        try expect(Xtream.parseShortEpg(Data(#"{"epg_listings":[{"start_timestamp":"9223372036854775807","stop_timestamp":"1"}]}"#.utf8)).count, 0)
        try expect(Xtream.parseShortEpg(Data(#"{"epg_listings":[{"start_timestamp":"10","stop_timestamp":"20","title":""}]}"#.utf8)).first?.endMs, 20_000)
        try expect(SafeInput.product(9_223_372_036_854_775_807, 2), nil)
        try expect(SafeInput.product(3, 4), 12)
        try expect(JSON.number(1e300).int, nil)
        try expect(JSON.number(-3).int, -3)
    }

    /// Um valor enorme de dias de catch-up, ao ler a lista ou já numa cópia em cache.
    static func archiveDays() throws {
        let p = Playlist(id: "x", type: .xtream, name: "X", server: "http://s", username: "u", password: "p")
        let streams = try Xtream.parseStreams(Data(#"[{"stream_id":"1","tv_archive":"1","tv_archive_duration":"106751991168"}]"#.utf8))
        try expect(streams.first?.archiveDays, SafeInput.maxArchiveDays)
        let now: Int64 = 1_800_000_000_000
        let entry = EpgEntry(title: "T", startMs: now - 3_600_000, endMs: now)
        for days in [106_751_991_167, 106_751_991_168, Int.max] {
            let ch = Channel(uid: 0, key: "1", num: 1, name: "A", logo: nil, categoryId: "c", streamId: "1", archiveDays: days)
            try expect(Catchup.available(playlist: p, channel: ch, entry: entry, now: now), true, "\(days)")
        }
    }

    /// Ids de grupo repetidos ou iguais aos dos grupos especiais não chegam às listas, nem de uma cópia em cache.
    static func duplicateGroups() throws {
        let playlist = Playlist(id: "p", type: .m3u, name: "P", url: "http://l")
        let channel = Channel(uid: 0, key: "1", num: 1, name: "A", logo: nil, categoryId: "1")
        let cats = [Category(id: "1", name: "A"), Category(id: "1", name: "B"), Category(id: SpecialCategory.all, name: "All")]
        let content = PlaylistContent.build(playlist: playlist, categories: cats, channels: [channel], guideUrl: nil)
        try expect(content.categories.map(\.id), ["1"])
        let cached = try JSONDecoder().decode(PlaylistContent.self, from: Data(#"""
        {"playlist":{"id":"p","type":"m3u","name":"P"},"categories":[{"id":"1","name":"A"},{"id":"1","name":"B"},{"id":"__fav__","name":"F"}],
         "channels":[],"fetchedAt":0}
        """#.utf8))
        try expect(cached.categories.map(\.id), ["1"])
    }

    static func m3uLongLine() throws {
        let long = String(repeating: "x", count: SafeInput.maxM3ULine + 1)
        let r = M3UParser.parse(Data("#EXTM3U\n#EXTINF:-1,\(long)\n#EXTINF:-1,A\nhttp://h/a.ts\n".utf8))
        try expect(r.channels.map(\.name), ["A"])
    }

    static func controlCharacters() throws {
        try expect(SafeInput.stripControl("probe\r\n :sout=\u{85}x\u{2028}\u{2029}\u{0}"), "probe :sout=x")
        try expect(SafeInput.stripControl("VLC/3.0 é"), "VLC/3.0 é")
    }

    static func playlistForm() throws {
        var f = PlaylistForm(type: .xtream)
        f.server = " srv.tv:8080/ "
        f.username = "u "
        try expect(f.problem, .password)
        f.password = "p"
        let p = f.playlist(id: "x")
        try expect(p.server, "http://srv.tv:8080")
        try expect(p.name, "srv.tv")
        try expect(p.username, "u")
        try expect(p.url, nil)
        var m = PlaylistForm(type: .m3u)
        m.url = "lista.com/a.m3u"
        m.name = "Minha"
        try expect(m.playlist(id: "m").url, "http://lista.com/a.m3u")
        try expect(m.playlist(id: "m").name, "Minha")
        try expect(Backend.playlistBody(p)["url"], "")
    }

    static func epgCatalog() throws {
        let json = try JSON.parse(Data(#"[{"country":"pt","country_name":"Portugal","channels":[{"id":"RTP1.pt","name":"RTP 1","icon":"http://i/rtp1.png","now":"Telejornal"},{"id":"sic.pt","name":"SIC &amp; Co","icon":""}]}]"#.utf8))
        let results = json.array!.map(EpgCountryResult.init(json:))
        try expect(results[0].channels.count, 2)
        try expect(results[0].channels[1].name, "SIC & Co")
        try expect(results[0].channels[1].icon, nil)
        let channels = [
            Channel(uid: 0, key: "a", num: 1, name: "PT: RTP 1 HD", logo: nil, categoryId: "c"),
            Channel(uid: 1, key: "b", num: 2, name: "Outro", logo: nil, categoryId: "c", epgId: "rtp1.PT"),
            Channel(uid: 2, key: "c", num: 3, name: "Nada", logo: nil, categoryId: "c"),
        ]
        let pairs = Guide.match(channels, results[0].channels)
        try expect(pairs.map(\.0.key), ["a", "b"])
        try expect(pairs.map { $0.1.id ?? "" }, ["RTP1.pt", "RTP1.pt"])
    }

    static func catchup() throws {
        let p = Playlist(id: "x", type: .xtream, name: "X", server: "http://s:80", username: "u", password: "p")
        var ch = Channel(uid: 0, key: "9", num: 1, name: "A", logo: nil, categoryId: "c", streamId: "9", archiveDays: 2)
        let start = XMLTVParser.parseTime("20261024120000 +0000")!
        let cu = Catchup(channel: ch, title: "T", startMs: start, endMs: start + 3_600_000, positionMs: 90_000)
        let c = catchupCandidates(playlist: p, catchup: cu, timezone: "Europe/Lisbon")!
        try expect(c.startMs, start + 60_000)
        try expect(c.candidates.map(\.url), [
            "http://s:80/timeshift/u/p/59/2026-10-24:13-01/9.ts",
            "http://s:80/streaming/timeshift.php?username=u&password=p&stream=9&start=2026-10-24:13-01&duration=59",
        ])
        let entry = EpgEntry(title: "T", startMs: start, endMs: start + 3_600_000)
        try expect(Catchup.available(playlist: p, channel: ch, entry: entry, now: start + 3_600_000), true)
        ch.archiveDays = 0
        try expect(Catchup.available(playlist: p, channel: ch, entry: entry, now: start + 3_600_000), false)
    }

    static func hashes() throws {
        try expect(SHA.hex(SHA.sha1(Array("abc".utf8))), "a9993e364706816aba3e25717850c26c9cd0d89d")
        try expect(SHA.hex(SHA.sha256([])), "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
        // Calculados à parte (Python hashlib), iguais aos do Android.
        try expect(M3UParser.urlKey("http://example.com/live/1.ts"), "u1f19d54b353a")
        try expect(M3UParser.urlKey("http://a.b/c?x=1"), "udf750051f35d")
        try expect(Prefs.hashPin("1234"), "a7a4dce97baf5e19db8d7891cb4347178fcb468e0b21d5fb6ed4d9b9e911cf0a")
    }

    static func m3u() throws {
        let text = """
        \u{FEFF}#EXTM3U x-tvg-url="http://guide/a.xml.gz,http://guide/b.xml"
        #EXTINF:-1 tvg-id="rtp1.pt" tvg-name="RTP 1" tvg-logo="http://logo/rtp1.png" group-title="Portugal, Generalistas",RTP 1 HD
        http://srv/live/1.ts
        #EXTINF:-1 tvg-id="" group-title="",Canal Sem Grupo
        #EXTGRP:Desporto
        #EXTVLCOPT:http-user-agent=Mozilla/5.0
        #EXTVLCOPT:http-referrer=http://ref/
        http://srv/live/2.m3u8\r
        #EXTINF:-1,Filme
        http://srv/movie/u/p/9.mp4
        #EXTINF:-1 tvg-name="Só Nome"
        http://srv/live/3.ts
        """
        let r = M3UParser.parse(Data(text.utf8))
        try expect(r.epgUrl, "http://guide/a.xml.gz")
        try expect(r.channels.count, 3)
        try expect(r.channels[0].name, "RTP 1 HD")
        try expect(r.channels[0].key, "rtp1.pt")
        try expect(r.channels[0].epgId, "rtp1.pt")
        try expect(r.channels[0].categoryId, "Portugal, Generalistas")
        try expect(r.channels[0].logo, "http://logo/rtp1.png")
        try expect(r.channels[1].categoryId, "Desporto")
        try expect(r.channels[1].userAgent, "Mozilla/5.0")
        try expect(r.channels[1].referrer, "http://ref/")
        try expect(r.channels[1].url, "http://srv/live/2.m3u8")
        try expect(r.channels[1].key, M3UParser.urlKey("http://srv/live/2.m3u8"))
        try expect(r.channels[2].name, "Só Nome")
        try expect(r.channels[2].num, 3)
        try expect(r.categories.map(\.id), ["Portugal, Generalistas", "Desporto", PlaylistContent.others])
    }

    static func m3uKeys() throws {
        // tvg-id repetido: o segundo usa o hash do URL.
        let text = """
        #EXTM3U
        #EXTINF:-1 tvg-id="a",A
        http://x/1
        #EXTINF:-1 tvg-id="a",A2
        http://x/2
        """
        let r = M3UParser.parse(Data(text.utf8))
        try expect(r.channels.map(\.key), ["a", M3UParser.urlKey("http://x/2")])
        try expect(M3UParser.attributes("a=\"1\" B-c = \"2\" a=\"3\" bad=x"), ["a": "3", "b-c": "2"])
    }

    static func xtream() throws {
        let streams = """
        [{"num":1,"name":"RTP 1","stream_id":101,"stream_icon":"http://i/1.png","category_id":"5","epg_channel_id":"rtp1.pt","tv_archive":1,"tv_archive_duration":"3"},
         {"num":"2","name":"","stream_id":"102","stream_icon":"","category_id":7,"epg_channel_id":null,"tv_archive":0},
         {"num":3,"name":"Sem id"}]
        """
        let ch = try Xtream.parseStreams(Data(streams.utf8))
        try expect(ch.count, 2)
        try expect(ch[0].key, "101")
        try expect(ch[0].archiveDays, 3)
        try expect(ch[0].logo, "http://i/1.png")
        try expect(ch[1].name, "Channel 102")
        try expect(ch[1].categoryId, "7")
        try expect(ch[1].logo, nil)
        try expect(ch[1].num, 2)
        let cats = try Xtream.parseCategories(Data(#"[{"category_id":"5","category_name":" PT "},{"category_id":7,"category_name":""}]"#.utf8))
        try expect(cats, [Category(id: "5", name: "PT"), Category(id: "7", name: "7")])
        try expect(try Xtream.parseCategories(Data("{}".utf8)), [])
        let login = Xtream.parseLogin(Data(#"{"user_info":{"auth":1,"status":"Active","active_cons":"0","max_connections":"2","allowed_output_formats":["m3u8","ts"]},"server_info":{"timezone":"Europe/Lisbon"}}"#.utf8))
        try expect(login?.auth, "1")
        try expect(login?.maxConnections, 2)
        try expect(login?.allowedFormats, ["m3u8", "ts"])
        try expect(login?.timezone, "Europe/Lisbon")
        let epg = Xtream.parseShortEpg(Data(#"{"epg_listings":[{"title":"Tm90w61jaWFz","start_timestamp":"1700000000","stop_timestamp":"1700003600"}]}"#.utf8))
        try expect(epg, [EpgEntry(title: "Notícias", startMs: 1_700_000_000_000, endMs: 1_700_003_600_000)])
    }

    static func xtreamUrls() throws {
        let p = Playlist(id: "x", type: .xtream, name: "X", server: "srv.tv:8080/", username: "us er", password: "p&ss/1")
        try expect(Xtream.streamURL(p, streamId: "101", ext: "ts"), "http://srv.tv:8080/live/us%20er/p&ss%2F1/101.ts")
        try expect(Xtream.xmltvURL(p), "http://srv.tv:8080/xmltv.php?username=us%20er&password=p%26ss/1")
        let api = try Xtream.apiURL(p, action: "get_live_streams").absoluteString
        try expect(api, "http://srv.tv:8080/player_api.php?username=us%20er&password=p%26ss/1&action=get_live_streams")
    }

    static func xmltv() throws {
        let xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv>
          <channel id="RTP1.pt"><display-name lang="pt">RTP 1</display-name><display-name>RTP1 HD</display-name></channel>
          <channel id="sic.pt"><display-name>SIC</display-name></channel>
          <!-- comentário <programme> -->
          <programme start="20261024120000 +0100" stop="20261024130000 +0100" channel="rtp1.pt">
            <title lang="pt">Jornal da Tarde &amp; mais</title><title lang="en">News</title>
            <desc>  Notícias
              do dia </desc><category>Notícias</category><episode-num system="xmltv_ns">0.11.</episode-num>
            <icon src="https://img.example.com/jt.jpg"/>
          </programme>
          <programme start="20261024130000 +0100" stop="20261024140000 +0100" channel="sic.pt"><title><![CDATA[A & B]]></title></programme>
          <programme start="20261024140000 +0100" stop="20261024150000 +0100" channel="outro"><title>Fora</title></programme>
        </tv>
        """
        let channels = [
            Channel(uid: 0, key: "a", num: 1, name: "RTP 1", logo: nil, categoryId: "c", epgId: "RTP1.PT"),
            Channel(uid: 1, key: "b", num: 2, name: "PT: SIC HD", logo: nil, categoryId: "c"),
        ]
        let now = XMLTVParser.parseTime("20261024123000 +0100")!
        let guide = XMLTVGuide.build(url: "u", data: Data(xml.utf8), channels: channels, now: now)
        try expect(guide.entries(for: channels[0]).map(\.title), ["Jornal da Tarde & mais"])
        try expect(guide.entries(for: channels[1]).map(\.title), ["A & B"])
        try expect(guide.entries(for: channels[0]).first?.info,
                   EpgInfo(summary: "Notícias do dia", category: "Notícias", episode: "S1 E12", image: "https://img.example.com/jt.jpg"))
        try expect(guide.entries(for: channels[1]).first?.info, nil)
        try expect(guide.programmes["outro"] == nil, true)
        let account = AccountGuide.parse(playlistId: "p", etag: nil, data: Data(xml.utf8), now: now)
        try expect(account.programmes["outro"]?.first?.title, "Fora")
        // Com 7 dias para a frente, guarda-se o que a janela de 36 h deixava de fora (e vice-versa).
        try expect(GuideWindow(Prefs(settings: .object(["epg_future_hours": 168]))).afterMs, 168 * 3_600_000)
        try expect(Prefs(settings: .object(["epg_past_hours": 5])).epgPastHours, 24)
    }

    static func xmltvTime() throws {
        try expect(XMLTVParser.parseTime("20261024120000 +0100"), 1_792_839_600_000)
        try expect(XMLTVParser.parseTime("20261024110000"), 1_792_839_600_000)
        try expect(XMLTVParser.parseTime("20261024110000 -0030"), 1_792_841_400_000)
        try expect(XMLTVParser.parseTime("2026"), nil)
        try expect(XMLTVParser.decode("a &lt;b&gt; &#233; &#x41; &unknown; &"), "a <b> é A &unknown; &")
    }

    static func normalizeName() throws {
        try expect(XMLTVGuide.normalizeName("PT: RTP 1 HD"), "rtp1")
        try expect(XMLTVGuide.normalizeName("TVI Ficção FHD"), "tvificcao")
        try expect(XMLTVGuide.normalizeName("UK | BBC One 1080p"), "bbcone")
        // Só duas ou três letras são um país, e só no início; a qualidade só sai quando é a palavra toda.
        try expect(XMLTVGuide.normalizeName("  uk|Sky News 4K"), "skynews")
        try expect(XMLTVGuide.normalizeName("NEWS: One"), "newsone")
        try expect(XMLTVGuide.normalizeName("HDTV 720p H265"), "hdtv")
        try expect(XMLTVGuide.normalizeName("Canal_HD-HD"), "canalhd")
        try expect(XMLTVGuide.normalizeName("ARD ᴴᴰ • Köln"), "ardkoln")
        try expect(XMLTVGuide.normalizeName("Первый канал"), "")
        try expect(XMLTVGuide.normalizeName(""), "")
    }

    /// O que os guias trazem de estranho: o que não interessa salta-se inteiro, sem se perder o que vem a seguir.
    static func xmltvOddities() throws {
        let day = "20261024"
        func programme(_ from: Int, _ channel: String, _ body: String) -> String {
            "<programme start=\"\(day)\(from)0000 +0000\" stop=\"\(day)\(from + 1)0000 +0000\" channel=\"\(channel)\">\(body)</programme>"
        }
        let xml = """
        <?xml version="1.0"?><!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="a > b">
        <channel id='um'><display-name>Canal Um</display-name></channel>
        <channel id="nenhum"/>
        \(programme(10, "fora", "<title>Não</title><desc><![CDATA[</programme> <programme> </p>]]></desc><!-- <programme -->"))
        \(programme(11, "um", "<title>  A &lt;b&gt; &#233;  </title><title>Outro</title>"))
        \(programme(12, "um", "<title><![CDATA[C & D]]></title><sub-title>x</sub-title>"))
        \(programme(13, "um", "<title></title>"))
        \(programme(14, "um", "<desc>Sem título</desc>"))
        <programme start="\(day)150000" stop="\(day)140000" channel="um"><title>Ao contrário</title></programme>
        <programme start="\(day)150000" stop="\(day)160000" channel="um"/>
        <programme stop="\(day)170000 +0100" channel="um" start="\(day)160000 +0100"><title lang="pt">E</title>
          <category>Um</category><category>Dois</category><desc>linha
            seguinte</desc><icon src="http://x/a&amp;b.png"/><episode-num system="onscreen">S1 E2</episode-num></programme>
        \(programme(10, "um", "<title>Antes</title>"))
        <programme start="\(day)170000" stop="\(day)180000" channel="um"><title>Cortado
        """
        let channels = [Channel(uid: 0, key: "a", num: 1, name: "canal um", logo: nil, categoryId: "c")]
        let guide = XMLTVGuide.build(url: "u", data: Data(xml.utf8), channels: channels, now: XMLTVParser.parseTime("\(day)120000")!)
        let list = guide.entries(for: channels[0])
        try expect(list.map(\.title), ["Antes", "A <b> é", "C & D", "E"])
        try expect(list.last?.info, EpgInfo(summary: "linha seguinte", category: "Um", episode: "S1 E2", image: "http://x/a&b.png"))
        try expect(guide.programmes.count, 1)
        // Os detalhes já limpos ficam como vêm; os outros passam pelas regras (EpgInfoRules).
        try expect(["Um texto normal, com acentuação.", "dois  espaços", " à frente", "linha\nseguinte", "Le « guide »", ""].map { XMLTVParser.clean($0, limit: 600) },
                   [true, false, false, false, false, false])
        try expect(XMLTVParser.clean("comprido", limit: 7), false)
    }

    /// Os mesmos casos do Android (OneScheduleTest.kt): "20:00-21:00 Título", um por linha, pela ordem do guia; depois da
    /// meia-noite as horas continuam (25:00).
    static func oneSchedule() throws {
        func guide(_ text: String) -> [EpgEntry] {
            text.split(separator: "\n").map { line in
                let parts = line.split(separator: " ", maxSplits: 1)
                let times = parts[0].split(separator: "-").map { t -> Int64 in
                    let n = t.split(separator: ":").map { Int64($0)! }
                    return (n[0] * 60 + n[1]) * 60_000
                }
                return EpgEntry(title: String(parts[1]), startMs: times[0], endMs: times[1])
            }
        }
        func check(_ from: String, _ to: String, _ what: String) throws { try expect(OneSchedule.of(guide(from)), guide(to), what) }

        let clean = "20:00-21:00 News\n21:00-23:00 Film\n23:30-24:00 Late news"
        try check(clean, clean, "clean")
        try check("", "", "empty")
        try check("""
        02:11-02:33 Sunny Day
        02:33-02:55 Sunny Day
        02:55-03:17 Marsupilami
        02:11-02:33 Sunny Day (double)
        02:33-02:55 Sunny Day (double)
        02:55-03:17 Marsupilami (double)
        02:09-02:31 Best and Bester
        02:31-02:53 Best and Bester
        03:16-03:38 Bob
        03:38-04:00 Bob
        01:40-02:09 Turtles
        """, """
        01:40-02:09 Turtles
        02:11-02:33 Sunny Day
        02:33-02:55 Sunny Day
        02:55-03:16 Marsupilami
        03:16-03:38 Bob
        03:38-04:00 Bob
        """, "the first wins")
        try check("""
        24:00-25:00 Tomorrow
        25:00-26:00 Tomorrow night
        22:00-23:00 Today
        23:00-24:00 Tonight
        """, """
        22:00-23:00 Today
        23:00-24:00 Tonight
        24:00-25:00 Tomorrow
        25:00-26:00 Tomorrow night
        """, "out of order")
        try check("""
        20:43-21:27 A
        21:27-22:14 B
        22:05-22:52 C
        22:52-23:17 D
        """, """
        20:43-21:27 A
        21:27-22:05 B
        22:05-22:52 C
        22:52-23:17 D
        """, "an end too late")
        try check("""
        02:23-04:06 The Damned
        02:47-04:28 The Damned
        04:06-05:41 The Den
        04:28-05:57 The Den
        05:41-07:20 Hellbender
        05:57-07:30 Hell
        07:20-09:26 Mercy
        07:30-09:28 Mercy
        """, """
        02:23-04:06 The Damned
        04:06-05:41 The Den
        05:41-07:20 Hellbender
        07:20-09:26 Mercy
        """, "two mixed by time")
        try check("""
        10:00-10:30 A
        10:02-10:32 B
        10:30-11:00 C
        10:32-11:02 D
        11:00-11:30 E
        """, """
        10:00-10:30 A
        10:30-11:00 C
        11:00-11:30 E
        """, "two a few minutes apart")
        try check("""
        10:00-10:03 A
        10:01-10:04 B
        10:03-10:06 C
        10:04-10:07 D
        10:06-10:09 E
        """, """
        10:00-10:03 A
        10:03-10:06 C
        10:06-10:09 E
        """, "cartoons of three minutes")
        try check("""
        20:00-21:15 Railways
        21:15-23:59 Programme
        21:15-22:15 Walks
        22:15-23:25 Fishing
        23:25-24:20 Below zero
        """, """
        20:00-21:15 Railways
        21:15-22:15 Walks
        22:15-23:25 Fishing
        23:25-24:20 Below zero
        """, "the details")
        try check("22:00-22:05 Weather\n22:00-24:00 Film\n24:00-25:00 News", "22:00-24:00 Film\n24:00-25:00 News", "a short one alone")
        try check("06:00-08:30 Breakfast\n07:00-07:05 Traffic\n08:30-09:00 News", "06:00-08:30 Breakfast\n08:30-09:00 News", "in the middle")
        try check("""
        17:00-18:00 Match
        18:00-22:00 Off air
        22:00-23:00 News
        18:30-19:30 Goals
        19:30-20:30 Talk
        20:30-22:00 Replay
        """, """
        17:00-18:00 Match
        18:00-18:30 Off air
        18:30-19:30 Goals
        19:30-20:30 Talk
        20:30-22:00 Replay
        22:00-23:00 News
        """, "a long filler")
        try check("06:00-10:00 Morning\n10:00-11:00 News\n06:30-07:00 Cartoons", "06:00-10:00 Morning\n10:00-11:00 News", "a long programme")

        // No guia gravado, só os textos dos que ficaram.
        var builder = PackedProgrammes.Builder()
        let channel = builder.channel("um")
        for e in guide("20:00-21:00 News\n21:00-22:00 Film\n20:00-21:00 Newsreel\n21:01-22:01 Movie\n22:00-23:00 Late") {
            builder.add(channel, title: e.title, start: e.startMs, end: e.endMs, info: EpgInfo(summary: "About \(e.title)", category: "All"))
        }
        let packed = builder.finish()
        try expect(packed["um"]?.map(\.title), ["News", "Film", "Late"])
        try expect(packed["um"]?.map { $0.info?.summary }, ["About News", "About Film", "About Late"])
        try expect(packed["um"]?.map { $0.info?.category }, ["All", "All", "All"])
        var file = PackedWriter()
        packed.pack(&file)
        let text = String(decoding: file.bytes, as: UTF8.self)
        try expect(text.contains("About Late"), true)
        try expect(text.contains("Newsreel") || text.contains("Movie"), false)
    }

    /// Venha o que vier, nada se pisa, nada começa à mesma hora, e nada se inventa.
    static func oneScheduleAlways() throws {
        var random = SystemRandomNumberGenerator()
        for _ in 0..<3000 {
            var list = (0..<Int.random(in: 0..<40, using: &random)).map { i -> EpgEntry in
                let start = Int64.random(in: 0..<48 * 12, using: &random) * 5 + Int64.random(in: -1...1, using: &random)
                return EpgEntry(title: "P\(i % 7)", startMs: start * 60_000, endMs: (start + Int64.random(in: -2..<300, using: &random)) * 60_000)
            }
            if list.count % 2 == 0 { list.sort { $0.startMs < $1.startMs } }
            let out = OneSchedule.of(list)
            for (a, b) in zip(out, out.dropFirst()) where b.startMs <= a.startMs || b.startMs < a.endMs {
                try expect("\(list)", "", "overlap in \(out)")
            }
            try expect(OneSchedule.of(out), out)
            try expect(out.allSatisfy { p in list.contains { $0.title == p.title && $0.startMs == p.startMs && $0.endMs >= p.endMs } }, true)
        }
    }

    private static func emptyCache() -> DiskCache {
        DiskCache(directory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true))
    }

    static func savedPlaylist() throws {
        let cache = emptyCache()
        defer { try? FileManager.default.removeItem(at: cache.directory) }
        let playlist = Playlist(id: "p", type: .m3u, name: "Lista", url: "http://x/l.m3u", epgUrl: "http://x/g.xml")
        var full = Channel(uid: 1, key: "b", num: -2, name: "Sé", logo: "http://x/l.png", categoryId: "g", streamId: "7", url: "http://x/7",
                           userAgent: "VLC", referrer: "http://x", epgId: "se.pt", archiveDays: 7, catchupType: "append", catchupSource: "?utc=1",
                           radio: true, headers: ["Cookie": "a=b", "X": ""])
        full.drm = StreamDrm(system: "clearkey", keys: ["00": "11"], licenseUrl: "http://x/lic", licenseHeaders: ["A": "B"])
        let channels = [Channel(uid: 0, key: "a", num: 1, name: "RTP 1", logo: nil, categoryId: "g"), full,
                        Channel(uid: 2, key: "c", num: 3, name: "Rádio", logo: nil, categoryId: "h", userAgent: "VLC", radio: false)]
        let account = XtreamAccount(maxConnections: 2, status: "Active", allowedFormats: ["ts", "m3u8"], timezone: "Europe/Lisbon", expiresAtMs: 5, trial: false)
        let then = Date(timeIntervalSince1970: 1_790_000_000)
        let list = PlaylistContent(playlist: playlist, categories: [Category(id: "g", name: "Geral"), Category(id: "h", name: "Outra")], channels: channels,
                                   account: account, guideUrl: "http://x/g.xml", fetchedAt: then)
        // Uma cópia em JSON, como a deixou uma versão anterior: lê-se, e passa para o formato novo.
        try JSONEncoder().encode(list).write(to: cache.directory.appendingPathComponent("content-p.json"))
        for _ in 0..<2 {
            guard let read = cache.load(PlaylistContent.self, key: "content-p") else { throw Failure(description: "não se leu") }
            try expect(read.isSame(as: list), true)
            try expect(read.channels, channels)
            try expect(read.fetchedAt, then)
        }
        try expect(try FileManager.default.contentsOfDirectory(atPath: cache.directory.path), ["content-p.gtv"])
        // Nada mudou no fornecedor: só a hora.
        let now = Date(timeIntervalSince1970: 1_790_009_000)
        cache.touch("content-p", at: now)
        try expect(cache.load(PlaylistContent.self, key: "content-p")?.fetchedAt, now)
        try expect(cache.load(PlaylistContent.self, key: "content-p")?.channels, channels)
        // Igual ou não: a hora não conta, nem uma conta que desta vez não respondeu.
        func with(_ c: [Channel], _ a: XtreamAccount?) -> PlaylistContent {
            PlaylistContent(playlist: playlist, categories: list.categories, channels: c, account: a, guideUrl: list.guideUrl)
        }
        try expect([with(channels, account), with(channels, nil), with(Array(channels.dropLast()), account)].map { $0.isSame(as: list) }, [true, true, false])
        var renamed = channels
        renamed[2].name = "Rádio 2"
        try expect(with(renamed, account).isSame(as: list), false)
        cache.remove("content-p")
        try expect(cache.exists("content-p"), false)
    }

    static func savedGuides() throws {
        let cache = emptyCache()
        defer { try? FileManager.default.removeItem(at: cache.directory) }
        let now: Int64 = 1_792_839_600_000
        let shared = "Uma descrição que se repete"
        var entries: [EpgEntry] = []
        for i in 0..<200 {
            let start = now + Int64(i) * 1_800_000
            var info: EpgInfo?
            if i % 2 == 1 {
                let summary: String? = i % 5 == 0 ? nil : shared
                let episode: String? = i % 4 == 1 ? "S1 E\(i)" : nil
                let image: String? = i % 4 == 3 ? "http://x/\(i).png" : nil
                info = EpgInfo(summary: summary, category: "Geral", episode: episode, image: image)
            }
            let title = i % 3 == 0 ? "Notícias" : "Programa \(i)"
            entries.append(EpgEntry(title: title, startMs: start, endMs: start + 1_800_000 - Int64(i % 7), info: info))
        }
        // Os canais chegam às vezes misturados e fora de ordem: ficam por ordem, e o de sem programas não conta.
        var builder = PackedProgrammes.Builder()
        let one = builder.channel("um")
        let two = builder.channel("dois")
        _ = builder.channel("vazio")
        for e in entries.reversed() {
            builder.add(one, title: e.title, start: e.startMs, end: e.endMs, info: e.info)
            builder.add(two, title: e.title, start: e.startMs + 1, end: e.endMs, info: nil)
        }
        try expect(builder.summaryBytes, shared.utf8.count)
        let guide = XMLTVGuide(url: "u", fetchedAt: Date(timeIntervalSince1970: 1_790_000_000), programmes: builder.finish(), names: ["rtp1": "dois"])
        try expect(cache.save(guide, as: "guide-main-p"), true)
        guard let read = cache.load(XMLTVGuide.self, key: "guide-main-p") else { throw Failure(description: "não se leu") }
        for g in [guide, read] {
            try expect(g.programmes["um"], entries)
            try expect(g.programmes["dois"]?.count, 200)
            try expect(g.programmes["vazio"], nil)
            try expect(g.programmes.count, 2)
            try expect(g.entries(for: Channel(uid: 0, key: "k", num: 1, name: "PT: RTP 1 HD", logo: nil, categoryId: "c")).first?.startMs, now + 1)
            try expect(g.fetchedAt, guide.fetchedAt)
            try expect(g.url, "u")
        }
        let account = AccountGuide(playlistId: "p", etag: "e", fetchedAt: guide.fetchedAt, programmes: .of(["k": entries]))
        try expect(cache.save(account, as: "guide-account-p"), true)
        let saved = cache.load(AccountGuide.self, key: "guide-account-p")
        try expect(saved?.programmes["k"], entries)
        try expect(saved?.etag, "e")
        // Os guias de uma versão anterior, em JSON.
        let old = """
        {"url":"u","fetchedAt":100,"names":{"n":"um"},"programmes":{"um":[{"title":"T","startMs":1,"endMs":2,"info":{"category":"C"}},{"title":"U","startMs":2,"endMs":3}]}}
        """
        try Data(old.utf8).write(to: cache.directory.appendingPathComponent("guide-extra-p.json"))
        for _ in 0..<2 {
            let read = cache.load(XMLTVGuide.self, key: "guide-extra-p")
            try expect(read?.programmes["um"], [EpgEntry(title: "T", startMs: 1, endMs: 2, info: EpgInfo(category: "C")), EpgEntry(title: "U", startMs: 2, endMs: 3)])
            try expect(read?.fetchedAt, Date(timeIntervalSinceReferenceDate: 100))
        }
    }

    /// Um ficheiro estragado ou cortado é como não haver: nunca fecha a app.
    static func brokenFiles() throws {
        let cache = emptyCache()
        defer { try? FileManager.default.removeItem(at: cache.directory) }
        let list = PlaylistContent(playlist: Playlist(id: "p", type: .m3u, name: "L"), categories: [Category(id: "g", name: "G")],
                                   channels: (0..<20).map { Channel(uid: $0, key: "k\($0)", num: $0, name: "Canal \($0)", logo: nil, categoryId: "g") })
        let guide = XMLTVGuide(url: "u", fetchedAt: Date(), programmes: .of(["um": [EpgEntry(title: "T", startMs: 1, endMs: 2)]]), names: [:])
        try expect(cache.save(list, as: "l") && cache.save(guide, as: "g"), true)
        for key in ["l", "g"] {
            let file = cache.directory.appendingPathComponent(key + ".gtv")
            let whole = [UInt8](try Data(contentsOf: file))
            func read() {
                if key == "l" { _ = cache.load(PlaylistContent.self, key: key) } else { _ = cache.load(XMLTVGuide.self, key: key)?.programmes["um"] }
            }
            for cut in 0..<whole.count {
                try Data(whole.prefix(cut)).write(to: file)
                read()
            }
            for at in PackedFormat.header..<whole.count {
                for value: UInt8 in [0, 0x7F, 0xFF] {
                    var bytes = whole
                    bytes[at] = value
                    try Data(bytes).write(to: file)
                    read()
                }
            }
            try Data("{}".utf8).write(to: file)
            read()
            try expect(key == "l" ? cache.load(PlaylistContent.self, key: key) == nil : cache.load(XMLTVGuide.self, key: key) == nil, true)
        }
    }

    static func largeBodies() throws {
        let spool = Spool()
        var whole = Data()
        for i in 0..<50 {
            let part = Data(repeating: UInt8(i), count: 10_000 + i)
            spool.append(part)
            whole.append(part)
        }
        try expect(spool.count, whole.count)
        try expect(spool.finish(), whole)
        try expect(Spool().finish(), Data())
        // Os últimos valores pedidos não se refazem; os mais antigos saem.
        let recent = RecentValues<Int, Int>(limit: 2)
        var made: [Int] = []
        for key in [1, 1, 2, 3, 1, 4, 5, 6, 1] { _ = recent.value(key) { made.append(key); return key } }
        try expect(made, [1, 2, 3, 4, 5, 6, 1])
    }

    static func streams() throws {
        let x = Playlist(id: "x", type: .xtream, name: "X", server: "http://s", username: "u", password: "p")
        let ch = Channel(uid: 0, key: "1", num: 1, name: "A", logo: nil, categoryId: "c", streamId: "1")
        try expect(streamCandidates(playlist: x, channel: ch, preferred: nil).map(\.url), ["http://s/live/u/p/1.ts", "http://s/live/u/p/1.m3u8"])
        try expect(streamCandidates(playlist: x, channel: ch, preferred: nil, allowedFormats: ["m3u8"]).map(\.format), ["m3u8"])
        let m = Playlist(id: "m", type: .m3u, name: "M", url: "http://l")
        var c2 = ch
        c2.url = "http://s/a/b.m3u8?t=1"
        try expect(streamCandidates(playlist: m, channel: c2, preferred: nil).map(\.url), ["http://s/a/b.m3u8?t=1", "http://s/a/b.ts?t=1"])
        c2.url = "http://s/a/b"
        try expect(streamCandidates(playlist: m, channel: c2, preferred: StreamFormat.ts).map(\.format), ["ts", "m3u8"])
    }

    static func settingsMerge() throws {
        let base: [String: JSON] = ["a": 1, "o": .object(["x": 1, "y": 2]), "h": .strings(["p:1", "p:2"]), "gone": true]
        let local: [String: JSON] = ["a": 2, "o": .object(["x": 1, "y": 3]), "h": .strings(["p:1", "p:3"])]
        let patch = SettingsMerge.diff(base, local)
        try expect(patch, ["a": 2, "o": .object(["y": 3]), "h": .strings(["p:1", "p:3"]), "gone": .null])
        try expect(SettingsMerge.apply(base, patch), local)
        try expect(SettingsMerge.hasTopLevelArray(patch), true)
        // O servidor juntou p:9 entretanto: fica, e aqui tirou-se p:2 e juntou-se p:3.
        let server: [String: JSON] = ["a": 1, "o": .object(["x": 1, "y": 2]), "h": .strings(["p:1", "p:2", "p:9"]), "gone": true, "new": "s"]
        let rebased = SettingsMerge.rebase(server: server, base: base, local: local)
        try expect(rebased["h"], .strings(["p:1", "p:9", "p:3"]))
        try expect(rebased["new"], "s")
        try expect(rebased["gone"], nil)
    }

    static func prefs() throws {
        let s: JSON = .object([
            "show_numbers": false, "sort": "name", "info_seconds": 99, "logo_source": "pt", "stream_format": "m3u8", "hud_recents": false, "list_style": "beside", "beside_color": true,
            "hidden_groups": .strings(["p:g"]), "channel_order": .object(["p:g": .strings(["b", "a"])]),
            "parental_pin_sha256": .string(String(repeating: "a", count: 64)), "epg_refresh_hours": 7,
            "merge_variants": .object(["p": true, "q": false]),
            "name_rules": .object(["p": .array([.object(["find": "PT: ", "replace": ""]), .object(["replace": "x"])])]),
            "channel_names": .object(["p:101": " RTP 1 ", "p:102": ""]),
        ])
        let p = Prefs(settings: s)
        try expect(p.mergeVariants, ["p"])
        try expect(p.nameRules["p"], [NameRule(find: "PT: ", replace: "")])
        try expect(p.channelNames, ["p:101": "RTP 1"])
        try expect(p.showNumbers, false)
        try expect(p.sort, "name")
        try expect(p.infoSeconds, 30)
        try expect(p.hudRecents, false)
        try expect(Prefs(settings: .object([:])).hudRecents, true)
        try expect(p.listStyle, Prefs.ListStyle.beside)
        try expect(p.besideColor, true)
        try expect(Prefs().besideColor, false)
        // As duas listas que já não há: fica a que ficou.
        try expect(Prefs(settings: .object(["list_style": .string("island")])).theme, Prefs.ListStyle.beside)
        try expect(Prefs.Themes.all, ["glass", "shadow", "solid", "beside"])
        try expect(Prefs.Themes.saves("solid").map { "\($0.key)=\($0.value)" }, ["list_style=classic", "panel_style=solid"])
        try expect(Prefs.Themes.saves("beside").map { "\($0.key)=\($0.value)" }, ["list_style=beside"])
        try expect(Prefs(settings: .object(["list_style": .string("nope")])).listStyle, Prefs.ListStyle.classic)
        try expect(p.logoSource, "pt")
        try expect(p.streamFormat, "m3u8")
        try expect(p.isHidden("p", "g"), true)
        try expect(p.channelOrder["p:g"], ["b", "a"])
        try expect(p.epgRefreshHours, 12)
        try expect(p.pinHash?.count, 64)
        // Pausar o direto: ligado por defeito, como no Android.
        try expect(p.timeshift, true)
        try expect(Prefs(settings: .object(["timeshift": false])).timeshift, false)
        try expect(Prefs().protectPaused, true)
        try expect(Prefs(settings: .object(["protect_paused": false])).protectPaused, false)
        try expect(Prefs(settings: .object(["audio_delay_ms": 150])).audioDelayMs, 150)
        try expect(Prefs(settings: .object(["audio_delay_ms": 9_000])).audioDelayMs, 1_000)
        // O aspeto das legendas: o de sempre por defeito, as chaves do Android.
        try expect(Prefs().subtitleStyle, Prefs.SubtitleStyle.whiteBox)
        let look = Prefs(settings: .object(["subtitle_size": "extra_large", "subtitle_style": "yellow_shadow", "subtitle_position": "raised"]))
        try expect(look.subtitleSize, Prefs.SubtitleSize.extraLarge)
        try expect(look.subtitleStyle, Prefs.SubtitleStyle.yellowShadow)
        try expect(look.subtitlePosition, Prefs.SubtitlePosition.raised)
        try expect(Prefs.SubtitleSize.scale(Prefs.SubtitleSize.normal), 1)
        try expect(Prefs.SubtitleStyle.boxed(Prefs.SubtitleStyle.whiteBox), true)
        try expect(Prefs.SubtitleStyle.textColor(Prefs.SubtitleStyle.yellowBox), 0xFFFF_FF00)
        try expect(Prefs().audioLevel, "off")
        try expect(Prefs(settings: .object(["audio_level": "night"])).audioLevel, "night")
        try expect(Prefs(settings: .object(["audio_level": "loud"])).audioLevel, "off")
        try expect(Prefs().autoCrop, false)
        try expect(Prefs(settings: .object(["auto_crop": true])).autoCrop, true)
        try expect(Prefs().audioVoices, "off")
        try expect(Prefs(settings: .object(["audio_voices": "on"])).audioVoices, "on")
        try expect(Prefs(settings: .object(["audio_voices": "loud"])).audioVoices, "off")
        // Os ajustes da imagem: no 0 por defeito, presos aos limites, as contas do núcleo partilhado.
        try expect(PictureAdjust(Prefs()).neutral, true)
        let picture = Prefs(settings: .object(["picture_brightness": 2, "picture_contrast": -9, "picture_sharpness": 3]))
        try expect(picture.pictureBrightness, 2)
        try expect(picture.pictureContrast, -5)
        try expect(picture.pictureSharpness, 3)
        try expect(PictureAdjust(picture).neutral, false)
        try expect(PictureAdjust(contrast: 5).chromaGain > 1.29, true)
        try expect(PictureAdjust(sharpness: 4).sharpen > 0.59, true)
        // Aumentar a imagem: desligado por defeito, os valores do Android.
        try expect(Prefs().upscale, "off")
        try expect(Prefs(settings: .object(["upscale": "ai"])).upscale, "ai")
        try expect(Prefs(settings: .object(["upscale": "sharp"])).upscale, "sharp")
        try expect(Prefs(settings: .object(["upscale": "max"])).upscale, "off")
        // As decisões do núcleo partilhado: 576p num 4K vale a pena, 1080p num 1080p não; desligado nunca. Uma falha
        // desliga essa resolução para o resto da sessão.
        let up = VideoUpscale(setting: "ai")
        try expect(up.wanted(width: 1024, height: 576, screenWidth: 3840, screenHeight: 2160), true)
        try expect(up.wanted(width: 1920, height: 1080, screenWidth: 1920, screenHeight: 1080), false)
        try expect(VideoUpscale(setting: "off").wanted(width: 1024, height: 576, screenWidth: 3840, screenHeight: 2160), false)
        try expect(up.start(width: 1024, height: 576, screenWidth: 3840, screenHeight: 2160, supported: true), true)
        try expect(up.target(screenWidth: 3840, screenHeight: 2160).width, 3840)
        up.fail()
        try expect(up.active, false)
        try expect(up.wanted(width: 1024, height: 576, screenWidth: 3840, screenHeight: 2160), false)
        try expect(Prefs().idleStop, "off")
        try expect(Prefs(settings: .object(["idle_stop": "4h"])).idleStop, "4h")
        try expect(Prefs(settings: .object(["idle_stop": "3h"])).idleStop, "off")
        try expect(Prefs().backgroundAudio, false)
        try expect(Prefs(settings: .object(["background_audio": true])).backgroundAudio, true)
        try expect(Prefs().mobileDataQuality, "auto")
        try expect(Prefs(settings: .object(["mobile_data_quality": "same"])).mobileDataQuality, "same")
        try expect(Prefs(settings: .object(["mobile_data_quality": "x"])).mobileDataQuality, "auto")
        try expect(HlsQualityControl.effective("best", mobileData: "auto", expensive: true), "data_saver")
        try expect(HlsQualityControl.effective("best", mobileData: "same", expensive: true), "best")
        try expect(HlsQualityControl.effective("best", mobileData: "auto", expensive: false), "best")
        try expect(IdleWatch.limitMs("2h"), 7_200_000)
        let idle = IdleWatch()
        idle.tick(1, limitMs: 7_200_000, active: true)
        idle.tick(1 + 7_200_000, limitMs: 7_200_000, active: true)
        try expect(idle.phase == .prompt, true)
        idle.tick(1 + 7_200_000 + 60_000, limitMs: 7_200_000, active: true)
        try expect(idle.phase == .stopped, true)
        // O canal congelado (as regras do núcleo partilhado): a imagem pára aos 15 s com o som a dar, congela 6 s depois.
        let freeze = FreezeWatch()
        var frozenAt = 0
        var frozen = FreezeWatch.Kind.none
        for s in 1...30 {
            let t = Int64(s) * 1000
            let kind = freeze.tick(nowMs: t, videoFrames: -1, videoPtsMs: s <= 15 ? t : 15_000, audioFrames: t, bytes: t * 100, samples: t,
                                   hasVideo: true, hasAudio: true, hold: false, buffering: false, playlistStuckMs: -1, playlistTargetMs: 6_000)
            if kind != .none, frozen == .none {
                frozen = kind
                frozenAt = s
            }
        }
        try expect(frozen == .video, true)
        try expect(frozenAt, 21)
        try expect(AudioNames.labels([AudioNameInput(language: "Português", role: 0, channels: 6, codec: "AC-3")],
                                     words: AudioNameWords(original: "Original", audioDescription: "Audio description", hearingImpaired: "HI",
                                                           cleanEffects: "FX", mono: "Mono", stereo: "Stereo", audioN: "Audio %d")),
                  ["Português · 5.1"])
        try expect(Prefs().reminderSwitch, false)
        try expect(Prefs(settings: .object(["reminder_switch": true])).reminderSwitch, true)
        // A lista de reserva (as mesmas chaves do Android): nunca a própria lista; "off" vale como escolha à mão.
        let backup = Prefs(settings: .object([
            "backup_playlist": .object(["p1": "p1", "p2": "", "p3": "p1"]),
            "backup_channels": .object(["p1:1": "", "p1:2": "off"]),
        ]))
        try expect(backup.backupPlaylist, ["p3": "p1"])
        try expect(backup.backupChannels, ["p1:2": []])
        // Vários failovers: um array (os vazios e os repetidos saem); um só grava-se como era.
        let lists = Prefs(settings: .object(["backup_channels": .object(["p1:3": .array(["b1", "main:4", "", "b1"]), "p1:4": .array([]), "p1:5": .number(7)])]))
        try expect(lists.backupChannels, ["p1:3": ["b1", "main:4"], "p1:4": [], "p1:5": ["7"]])
        try expect(Prefs.failoverValue([]), .string("off"))
        try expect(Prefs.failoverValue(["b9"]), .string("b9"))
        try expect(Prefs.failoverValue(["b1", "main:4"]), .array(["b1", "main:4"]))
        try expect(Prefs(settings: .object(["backup_mode": .object(["p1": "manual", "p2": "auto"])])).backupMode, ["p1": "manual"])
    }

    static func library() throws {
        let pl = Playlist(id: "p", type: .m3u, name: "P", url: "u")
        func ch(_ i: Int, _ key: String, _ name: String, _ cat: String) -> Channel {
            Channel(uid: i, key: key, num: i + 1, name: name, logo: nil, categoryId: cat)
        }
        let content = PlaylistContent.build(
            playlist: pl,
            categories: [Category(id: "news", name: "News"), Category(id: "kids", name: "Kids"), Category(id: "adult", name: "Adult")],
            channels: [ch(0, "n1", "Zeta", "news"), ch(1, "n2", "Alpha", "news"), ch(2, "k1", "Kid", "kids"), ch(3, "a1", "X", "adult"), ch(4, "o1", "Other", "nope")],
            guideUrl: nil
        )
        var settings: [String: JSON] = [
            "group_order": .object(["p": .strings(["kids"])]),
            "parental_pin_sha256": .string(Prefs.hashPin("0000")),
            "locked_groups": .strings(["p:adult"]),
            "hidden_channels": .strings(["p:n2"]),
        ]
        var lib = Library(content: content, prefs: Prefs(settings: .object(settings)), favorites: ["a1", "k1"], recents: ["n1"])
        try expect(lib.groups(favoritesName: "F", recentName: "R", allName: "A", othersName: "O").map(\.id),
                   [SpecialCategory.favorites, SpecialCategory.recent, SpecialCategory.all, "kids", "news", PlaylistContent.others])
        try expect(lib.channels(in: SpecialCategory.all).map(\.key), ["n1", "k1", "o1"])
        try expect(lib.channels(in: SpecialCategory.favorites).map(\.key), ["k1"])
        try expect(lib.channels(in: "news").map(\.key), ["n1"])
        settings["channel_order"] = .object(["p:news": .strings(["n2", "n1"])])
        settings["hidden_channels"] = nil
        settings["sort"] = "name"
        lib = Library(content: content, prefs: Prefs(settings: .object(settings)), favorites: [], recents: [], unlocked: ["p:adult"])
        try expect(lib.channels(in: "news").map(\.key), ["n2", "n1"])
        try expect(lib.channels(in: SpecialCategory.all).map(\.key), ["n2", "k1", "o1", "a1", "n1"])
        try expect(lib.isGroupLocked("adult"), false)
        settings["show_all_group"] = false
        settings["show_favorites_group"] = false
        settings["show_recent_group"] = false
        lib = Library(content: content, prefs: Prefs(settings: .object(settings)), favorites: [], recents: ["n1"])
        try expect(lib.groups(favoritesName: "F", recentName: "R", allName: "A", othersName: "O").first?.id, "kids")
        try expect(lib.groups(favoritesName: "F", recentName: "R", allName: "A", othersName: "O", forGuide: true).first?.id, SpecialCategory.all)
        // Os vistos há pouco (por baixo da barra do player): sem o que está a dar, sem o grupo com PIN, e primeiro o de onde se veio.
        lib = Library(content: content, prefs: Prefs(settings: .object(settings)), favorites: [], recents: ["n1", "a1", "gone", "k1", "o1"])
        try expect(lib.watchedLately(playing: "n1", before: nil).map(\.key), ["k1", "o1"])
        try expect(lib.watchedLately(playing: "k1", before: "n2").map(\.key), ["n2", "n1", "o1"])
        try expect(lib.watchedLately(playing: "n1", before: "a1").map(\.key), ["k1", "o1"])
    }

    /// Várias listas de favoritos: desligadas não aparecem; ligadas são grupos a seguir aos Favoritos, pela ordem delas.
    static func favoriteLists() throws {
        let pl = Playlist(id: "p", type: .m3u, name: "P", url: "u")
        let content = PlaylistContent.build(
            playlist: pl,
            categories: [Category(id: "news", name: "News")],
            channels: [Channel(uid: 0, key: "n1", num: 1, name: "B", logo: nil, categoryId: "news"),
                       Channel(uid: 1, key: "n2", num: 2, name: "A", logo: nil, categoryId: "news")],
            guideUrl: nil
        )
        let lists: [String: [FavoriteList]] = ["p": [FavoriteList(id: "x", name: "Sport", keys: ["n2", "gone", "n1"])]]
        var settings: [String: JSON] = ["favorite_lists": FavoriteLists.json(lists)!]
        var lib = Library(content: content, prefs: Prefs(settings: .object(settings)), favorites: [], recents: [])
        try expect(lib.favoriteLists.isEmpty, true)
        try expect(lib.groups(favoritesName: "F", recentName: "R", allName: "A", othersName: "O").map(\.id), [SpecialCategory.favorites, SpecialCategory.all, "news"])
        settings["favorite_lists_on"] = true
        lib = Library(content: content, prefs: Prefs(settings: .object(settings)), favorites: [], recents: [])
        try expect(lib.prefs.favoriteLists, lists)
        try expect(lib.groups(favoritesName: "F", recentName: "R", allName: "A", othersName: "O").map(\.id),
                   [SpecialCategory.favorites, FavoriteLists.groupId("x"), SpecialCategory.all, "news"])
        try expect(lib.channels(in: FavoriteLists.groupId("x")).map(\.key), ["n2", "n1"])
        // As regras (as mesmas do Android).
        var l = FavoriteLists.add([], id: "a", name: "  List 1 ")
        l = FavoriteLists.add(l, id: "b", name: FavoriteLists.nextName(l, base: "List"))
        try expect(l.map(\.name), ["List 1", "List 2"])
        let (toggled, added) = FavoriteLists.toggle(l, id: "a", key: "k")
        try expect(added, true)
        try expect(FavoriteLists.toggle(toggled, id: "a", key: "k").added, false)
        try expect(FavoriteLists.rename(l, id: "b", name: "").map(\.name), ["List 1", "List 2"])
        try expect(FavoriteLists.remove(l, id: "a").map(\.id), ["b"])
        try expect(FavoriteLists.json(["p": []]) == nil, true)
    }

    static func config() throws {
        let raw = """
        {"user":{"id":"u1","email":"a@b.c"},"device":{"id":"d1","name":"Sala"},
         "playlists":[{"id":"p1","type":"xtream","name":"","server":"s","username":"u","password":"p","url":"","epg_url":""},
                      {"id":"p2","type":"other"}],
         "favorites":{"p1":["1","2","1"]},"settings":{"last_channel":"2"},"settings_rev":7}
        """
        let c = Backend.parseConfig(try JSON.parse(Data(raw.utf8)))
        try expect(c.playlists.count, 1)
        try expect(c.playlists[0].name, "Xtream")
        try expect(c.playlists[0].url, nil)
        try expect(c.favorites["p1"], ["1", "2"])
        try expect(c.settings["last_channel"], "2")
        try expect(c.settingsRev, 7)
        try expect(c.deviceName, "Sala")
    }

    static func json() throws {
        let j = try JSON.parse(Data(#"{"a":[1,2.5,"x",true,null],"b":{"c":-3}}"#.utf8))
        try expect(j["a"]?.array?.count, 5)
        try expect(j["b"]?["c"]?.int, -3)
        try expect(j["a"]?.array?[1].text, "2.5")
        let round = try JSON.parse(j.encoded())
        try expect(round, j)
        try expect(String(decoding: JSON.object(["n": 5]).encoded(), as: UTF8.self), #"{"n":5}"#)
    }

    static func appUpdate() throws {
        try expect(AppUpdate.isNewer("0.8.7", than: "0.8.6"), true)
        try expect(AppUpdate.isNewer("0.10.0", than: "0.9.9"), true)
        try expect(AppUpdate.isNewer("v0.8.6", than: "0.8.6"), false)
        try expect(AppUpdate.isNewer("0.8", than: "0.8.1"), false)
        let withIpa = try JSON.parse(Data(#"{"tag_name":"v0.8.7","assets":[{"name":"goattv.apk"},{"name":"GoatTV.ipa"}]}"#.utf8))
        try expect(AppUpdate.version(fromLatest: withIpa), "0.8.7")
        let apkOnly = try JSON.parse(Data(#"{"tag_name":"v0.8.7","assets":[{"name":"goattv.apk"}]}"#.utf8))
        try expect(AppUpdate.version(fromLatest: apkOnly), nil)
        try expect(AppUpdate.notes(fromLatest: apkOnly), "")
        // As novidades do cartão de versão nova (as mesmas do ReleaseHighlightsTest do Android).
        let notes = "Android TV:\n- New **Connection** page.\n- Fixed-width digits.\n\nHome screen:\n- Schedule.\n- Fourth."
        try expect(AppUpdate.highlights(notes), ["New Connection page.", "Fixed-width digits.", "Schedule."])
        try expect(AppUpdate.highlights("Version 0.9.21"), ["Version 0.9.21"])
        try expect(AppUpdate.highlights("  \n"), [])
        try expect(AppUpdate.highlights("Apple TV:\r\n* One\r\n* Two"), ["One", "Two"])
        let withNotes = try JSON.parse(Data(#"{"tag_name":"v0.9.21","body":"- A\n- B"}"#.utf8))
        try expect(AppUpdate.highlights(AppUpdate.notes(fromLatest: withNotes)), ["A", "B"])
    }

    /// O hash do índice de canais é o mesmo do Android (ChannelIndexTest) para a mesma lista.
    /// Como o BugReportTest do Android: as credenciais saem do registo e ficam as linhas mais recentes.
    static func stalker() throws {
        let mac = "00:1A:79:00:00:01"
        try expect(SHA.hex(SHA.md5(Array("abc".utf8))), "900150983cd24fb0d6963f7d28e17f72")
        try expect(Stalker.normalizeMac("00-1a-79-00-00-01"), mac)
        try expect(Stalker.normalizeMac("00:1A"), nil)
        try expect(Stalker.endpoints("http://p/stalker_portal/c/"), ["http://p/stalker_portal/server/load.php"])
        try expect(Stalker.endpoints("http://p:8080/c/").first, "http://p:8080/portal.php")
        try expect(Stalker.commandURL("ffmpeg http://localhost/ch/1_", portal: "http://p:88/portal.php"), "http://p:88/ch/1_")
        try expect(Stalker.commandURL("/play/live.php?a=1", portal: "http://p/portal.php"), "http://p/play/live.php?a=1")
        try expect(Stalker.commandURL("auto http://cdn/x.m3u8?t=1", portal: "http://p"), "http://cdn/x.m3u8?t=1")
        try expect(Stalker.candidate("http://cdn/x.m3u8?t=1").format, StreamFormat.hls)
        try expect(Stalker.cookie(mac: mac, token: "T", stalkerPortal: true, action: "get_profile", timezone: "UTC"), "mac=00%3A1A%3A79%3A00%3A00%3A01; stb_lang=en; timezone=UTC")
        try expect(Stalker.cookie(mac: mac, token: "T", stalkerPortal: false, action: "get_profile", timezone: "UTC"), "mac=\(mac); stb_lang=en; timezone=UTC; token=T")
        let id = Stalker.Identity(Playlist(id: "s", type: .stalker, name: "S", server: "http://p", username: mac))
        try expect(id.serial.count, 13)
        try expect(id.deviceId, id.deviceId2)
        try expect(BugReport.redact("a \(mac) b", secrets: []), "a *** b")
    }

    static func bugReport() throws {
        let log = """
            Opening http://iptv.example:8080/live/joao/s3cr3t/123.ts
            GET http://iptv.example/player_api.php?username=joao&password=s3cr3t&action=get_live_streams
            M3U https://lists.example/get.php?token=abcdef123&type=m3u
            Proxy http://bob:hunter2@proxy.example/x
            Authorization: tok_live_999 sent
            Portal https://thegoat.systems/api/goattv/stalker/abc/gwsecret9/play/s1.ts
            Error with tok_live_999 and myplaylistpass
            """
        let out = BugReport.redact(log, secrets: ["tok_live_999", "myplaylistpass", "ab"])
        for secret in ["joao", "s3cr3t", "abcdef123", "hunter2", "tok_live_999", "myplaylistpass", "bob:", "gwsecret9"] {
            try expect(out.contains(secret), false, secret)
        }
        try expect(out.contains("Opening http://***"), true, "url")
        try expect(BugReport.redact("/live/joao/s3cr3t/1.ts", secrets: []), "/live/***/***/1.ts")
        try expect(BugReport.redact("Failed URL=http://10457072.host.example:80/MAGABC/DEF/1474191 (403)", secrets: []), "Failed URL=http://*** (403)")
        try expect(out.contains("Opening"), true, "curto")
        let lines = (1...100).map { "line \($0)" }.joined(separator: "\n")
        let trimmed = BugReport.trim(head: "HEAD\n", log: lines, max: 60)
        try expect(trimmed.hasPrefix("HEAD\n"), true, "head")
        try expect(trimmed.hasSuffix("line 100"), true, "tail")
        try expect(trimmed.utf8.count <= 60, true, "max")
        let hosts = BugReport.redact("""
            java.net.ConnectException: failed to connect to subscriber-id.host.example/192.0.2.1 (port 80)
            pretending to be “subscriber-id.host.example”
            Unable to resolve host "iptv.provider.com": No address
            at GoatCore.Stalker.load(Stalker.swift:24)
            com.apple.network failed in NSURLErrorDomain.Foo
            GoatTV 0.9.8 is fine
            """, secrets: [])
        for host in ["subscriber-id", "host.example", "192.0.2.1", "iptv.provider.com"] { try expect(hosts.contains(host), false, host) }
        for kept in ["java.net.ConnectException", "GoatCore.Stalker.load(Stalker.swift:24)", "com.apple.network", "GoatTV 0.9.8"] { try expect(hosts.contains(kept), true, kept) }
        try expect(BugReport.host(of: "http://subscriber-id.host.example:80/c/"), "subscriber-id.host.example")
        try expect(BugReport.host(of: " srv.tv:8080/ "), "srv.tv")
        try expect(BugReport.host(of: "https://u:p@h.tv/x?y=1"), "h.tv")
    }

    static func channelIndex() throws {
        let playlist = Playlist(id: "p1", type: .m3u, name: "Demo", url: "https://example.com/list.m3u")
        let content = PlaylistContent(
            playlist: playlist,
            categories: [Category(id: "1", name: "News"), Category(id: "Outros", name: "Outros")],
            channels: [
                Channel(uid: 0, key: "101", num: 1, name: "RTP 1", logo: "https://x/rtp1.png", categoryId: "1", epgId: "rtp1.pt"),
                Channel(uid: 1, key: "u0a1b2c", num: 2, name: "Canal ç", logo: "logo.png", categoryId: "Outros", epgId: " "),
            ]
        )
        guard let index = ChannelIndex(content) else { throw Failure(description: "sem índice") }
        // O mesmo hash do Android (ChannelIndexTest), agora com o id do guia no texto.
        try expect(index.hash, "e208f7063796947eba103d5ae4d842c8ab8397b7")
        let body = try JSON.parse(index.body())
        try expect(body["channels"]?.array?.count, 2)
        try expect(body["channels"]?.array?[1]["logo"] == nil, true)
        try expect(body["channels"]?.array?[0]["epg"]?.string, "rtp1.pt")
        try expect(body["channels"]?.array?[1]["epg"] == nil, true)
        // Só mudou um nome (um canal de eventos): não se volta a mandar logo, mas também não fica por mandar para sempre.
        var channels = content.channels
        channels[0].name = "RTP 1: Benfica"
        guard let renamed = ChannelIndex(PlaylistContent(playlist: playlist, categories: content.categories, channels: channels)) else { throw Failure(description: "sem índice") }
        try expect(renamed.hash == index.hash, false)
        try expect(renamed.shape, index.shape)
        let now = Date()
        try expect(renamed.worthSending(accountHash: index.hash, sentShape: index.shape, sentAt: now.addingTimeInterval(-3600), now: now), false)
        try expect(renamed.worthSending(accountHash: index.hash, sentShape: index.shape, sentAt: now.addingTimeInterval(-13 * 3600), now: now), true)
        try expect(renamed.worthSending(accountHash: index.hash, sentShape: nil, sentAt: nil, now: now), true)
        try expect(renamed.worthSending(accountHash: nil, sentShape: renamed.shape, sentAt: now, now: now), true)
        try expect(renamed.worthSending(accountHash: renamed.hash, sentShape: nil, sentAt: nil, now: now), false)
    }

    /// Os números do tvg-chno (iguais aos do Android, ver M3uParserTest).
    static func m3uNumbers() throws {
        let text = "#EXTM3U\n#EXTINF:-1 tvg-chno=\"101\",A\nhttp://h/a.ts\n#EXTINF:-1,B\nhttp://h/b.ts\n" +
            "#EXTINF:-1 channel-number=\" 7 \",C\nhttp://h/c.ts\n#EXTINF:-1 tvg-chno=\"abc\",D\nhttp://h/d.ts\n" +
            "#EXTINF:-1 tvg-chno=\"0\",E\nhttp://h/e.ts\n"
        try expect(M3UParser.parse(Data(text.utf8)).channels.map(\.num), [101, 102, 7, 8, 9])
        let plain = "#EXTM3U\n#EXTINF:-1,A\nhttp://h/a.ts\n#EXTINF:-1,B\nhttp://h/b.ts\n"
        try expect(M3UParser.parse(Data(plain.utf8)).channels.map(\.num), [1, 2])
    }

    static func configWaitSteps() throws {
        try expect(ConfigWaitStep(status: 200), .changed)
        try expect(ConfigWaitStep(status: 204), .again)
        for code in [401, 403, 404] { try expect(ConfigWaitStep(status: code), .stop, "\(code)") }
        for code in [-1, 0, 500, 502] { try expect(ConfigWaitStep(status: code), .retry, "\(code)") }
        let first = ConfigWaitStep.retryDelayMs(failures: 1)
        try expect(first >= 4_000 && first <= 6_000, true, "1st retry \(first)")
        let late = ConfigWaitStep.retryDelayMs(failures: 5)
        try expect(late >= 96_000 && late <= 144_000, true, "5th retry \(late)")
        try expect(ConfigWaitStep.readTimeout, 70)
    }
}
