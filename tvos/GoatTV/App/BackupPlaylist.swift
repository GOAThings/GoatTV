import Foundation
import GoatCore

/// Os canais de uma lista na reserva: a cobertura e a lista "Canais de reserva" (cada canal e o seu estado).
struct BackupReview {
    let main: PlaylistContent
    let backup: PlaylistContent
    let rows: [ChannelMatch.ReviewRow]
    let coverage: ChannelMatch.Coverage
    let manual: Bool
    let overrides: [String: [String]]
}

/// A cobertura da reserva de uma lista: quantos canais ela tem (o subtítulo da linha "Lista de reserva").
enum BackupCoverage {
    case checking
    case ready(backupId: String, review: BackupReview)
    case unavailable
}

/// O painel "Canal de reserva" de um canal: os failovers dele, o automático, os parecidos na reserva e na própria lista,
/// e a escolha à mão.
struct BackupChoices {
    /// A lista principal.
    let mainId: String
    let backup: Playlist
    let content: PlaylistContent
    /// A lista principal (para os failovers dela); nil se não estiver carregada.
    let main: PlaylistContent?
    let auto: ChannelMatch.Result
    let similar: [Channel]
    /// Os parecidos na própria lista (sem o canal).
    let similarMain: [Channel]
    /// Os failovers escolhidos à mão, pela ordem: lista vazia = "nenhum", nil = automático.
    var choice: [String]?
    /// Modo manual: o automático é só uma sugestão (e sem escolha não muda de lista).
    let manual: Bool
    /// As outras versões do canal na própria lista (ChannelMatch.mainPrefix), com "Juntar versões": o automático tenta-as primeiro.
    var variants: [String] = []
    /// O do automático pede o PIN na lista dele (e este canal não): não serve, nem se oferece.
    var autoLocked = false
    /// A ordem automática pela fiabilidade de cada fonte (nil sem historial: a ordem de sempre); ver AppModel.orderFailovers.
    var automaticOrder: (([String]) -> [String])?

    var autoChannel: Channel? { auto.index.flatMap { content.channels.indices.contains($0) ? content.channels[$0] : nil } }

    /// O canal de um failover (da reserva, ou da própria lista com ChannelMatch.mainPrefix).
    func channel(of failover: String) -> Channel? {
        if let key = ChannelMatch.mainKey(of: failover) { return main?.byKey[key] }
        return content.byKey[failover]
    }

    /// A lista de um failover (a própria, ou a reserva).
    func list(of failover: String) -> PlaylistContent? { ChannelMatch.mainKey(of: failover) != nil ? main : content }

    /// O failover de [channel], da reserva ou ([fromMain]) da própria lista.
    func failover(_ channel: Channel, fromMain: Bool) -> String { fromMain ? ChannelMatch.mainFailover(channel.key) : channel.key }

    /// Os failovers que se tentam, pela ordem: os escolhidos que ainda existem, ou o automático. Uma escolha cujos canais
    /// já não existem conta como sem escolha (como na lista "Canais de reserva").
    var failovers: [String] {
        let chosen = choice?.filter { channel(of: $0) != nil } ?? []
        if choice?.isEmpty == true || !chosen.isEmpty { return chosen }
        let auto = variants + (manual || autoLocked ? [] : (autoChannel.map { [$0.key] } ?? []))
        return automaticOrder?(auto) ?? auto
    }

    /// "Nenhum": este canal não muda de lista.
    var none: Bool { failovers.isEmpty }

    /// Os failovers ainda são os do automático (nada escolhido à mão).
    var automatic: Bool { choice == nil }

    /// Junta [failover] no fim (ou tira-o, se já lá estiver).
    func toggled(_ failover: String) -> [String] {
        let list = failovers
        return list.contains(failover) ? list.filter { $0 != failover } : list + [failover]
    }

    /// Os canais sugeridos para juntar: o do automático e os parecidos na reserva, e os parecidos na própria lista.
    var suggested: [BackupHit] {
        var seen = Set<String>()
        let backup = ([autoLocked ? nil : autoChannel].compactMap { $0 } + similar).filter { seen.insert($0.key).inserted }.map { BackupHit(channel: $0, fromMain: false) }
        return Array(backup.prefix(5)) + similarMain.prefix(3).map { BackupHit(channel: $0, fromMain: true) } + backup.dropFirst(5)
    }

    /// Move [failover] [delta] lugares (−1 = para cima); nil se não puder.
    func moved(_ failover: String, by delta: Int) -> [String]? {
        var list = failovers
        guard let from = list.firstIndex(of: failover), list.indices.contains(from + delta) else { return nil }
        list.swapAt(from, from + delta)
        return list
    }
}

/// Um canal encontrado na pesquisa do painel: da reserva, ou ([fromMain]) da própria lista.
struct BackupHit: Identifiable {
    let channel: Channel
    let fromMain: Bool
    var id: String { (fromMain ? "m:" : "b:") + channel.key }
}

/// Um failover pronto a abrir: a lista dele, o canal, as tentativas, e se é outro canal da própria lista.
struct FailoverStream {
    let playlist: Playlist
    let channel: Channel
    let candidates: [StreamCandidate]
    let sameList: Bool
    /// A fonte no historial de fiabilidade (SourceHistory.key); "" sem chave.
    var sourceKey: String = ""
    /// O historial da fonte é claramente mau: não se abre primeiro por ela.
    var bad: Bool = false

    /// Como aparece no cartão de erro: "RTP 1 HD (BackupTV)", ou só o canal se for da própria lista.
    var label: String { sameList ? channel.name : "\(channel.name) (\(playlist.name))" }
}

/// A lista de reserva (como no GoatTV Android): quando um canal em direto não abre na lista em uso, dá o mesmo canal de
/// outra lista. A escolha fica no `settings` da conta (`backup_playlist`, `backup_channels`), como o guia extra.
extension AppModel {
    /// A lista de reserva de [playlistId], se ainda existir e não for ela própria.
    func backupOf(_ playlistId: String) -> Playlist? {
        guard let id = prefs.backupPlaylist[playlistId], id != playlistId else { return nil }
        return playlists.first { $0.id == id }
    }

    /// Muda a reserva de [playlistId] (nil = nenhuma). Os canais escolhidos à mão e o modo eram da reserva anterior: saem.
    func setBackupPlaylist(_ playlistId: String, _ backupId: String?) {
        let target = backupId == playlistId ? nil : backupId
        guard prefs.backupPlaylist[playlistId] != target else { return }
        var map = prefs.backupPlaylist
        map[playlistId] = target
        let channels = prefs.backupChannels.filter { !$0.key.hasPrefix("\(playlistId):") }
        var modes = prefs.backupMode
        modes[playlistId] = nil
        setPrefs([
            "backup_playlist": .object(map.mapValues { JSON.string($0) }),
            "backup_channels": .object(channels.mapValues(Prefs.failoverValue)),
            "backup_mode": .object(modes.mapValues { JSON.string($0) }),
        ])
        backupCoverage[playlistId] = nil
    }

    /// Modo manual: só os canais escolhidos à mão passam para a reserva.
    func backupManual(_ playlistId: String) -> Bool { prefs.backupMode[playlistId] == ChannelMatch.modeManual }

    func setBackupManual(_ playlistId: String, _ manual: Bool) {
        var modes = prefs.backupMode
        modes[playlistId] = manual ? ChannelMatch.modeManual : nil
        setPref("backup_mode", .object(modes.mapValues { JSON.string($0) }))
    }

    /// As escolhas à mão de [playlistId] (chave do canal → failovers).
    private func backupOverrides(_ playlistId: String) -> [String: [String]] {
        Dictionary(uniqueKeysWithValues: prefs.backupChannels.compactMap { k, v -> (String, [String])? in
            k.hasPrefix("\(playlistId):") ? (String(k.dropFirst(playlistId.count + 1)), v) : nil
        })
    }

    /// Os failovers escolhidos à mão para [channelKey] de [playlistId], pela ordem (vazia = "nenhum", nil = automático).
    func backupChoice(_ playlistId: String, _ channelKey: String) -> [String]? {
        prefs.backupChannels["\(playlistId):\(channelKey)"]
    }

    /// Grava os failovers escolhidos à mão ([value] nil = volta ao automático; vazia = "nenhum").
    func setBackupChoice(_ playlistId: String, _ channelKey: String, _ value: [String]?) {
        var map = prefs.backupChannels
        var seen = Set<String>()
        map["\(playlistId):\(channelKey)"] = value?.filter { seen.insert($0).inserted }
        setPref("backup_channels", .object(map.mapValues(Prefs.failoverValue)))
    }

    /// Os canais da reserva (a lista em uso, da cache, ou descarregados como os do segundo canal).
    private func backupContent(_ backup: Playlist) async -> PlaylistContent? {
        try? await loadForSecond(backup)
    }

    private func matcher(for content: PlaylistContent) async -> ChannelMatcher {
        if let cached = backupMatcher, cached.id == content.playlist.id, cached.fetchedAt == content.fetchedAt { return cached.matcher }
        let entries = content.channels.map { ChannelMatch.Entry($0, in: content) }
        let matcher = await Task.detached(priority: .userInitiated) { ChannelMatcher(entries) }.value
        backupMatcher = (content.playlist.id, content.fetchedAt, matcher)
        return matcher
    }

    /// Os failovers de [channel] de [main], prontos a abrir pela ordem ([chosen]: os do painel, "experimentar agora";
    /// sem eles, os escolhidos à mão ou o automático). Os da reserva ficam de fora sem reserva, quando ela não carrega,
    /// ou quando abri-la passava o limite de ligações dela; os da própria lista, quando ela está em baixo (falhavam
    /// também).
    private func backupStreams(_ main: PlaylistContent, _ channel: Channel, chosen: [String]? = nil, tile: Int = 0) async -> [FailoverStream] {
        // Modo TV Pro: as outras fontes do canal (com [chosen], o painel das fontes: o índice de uma).
        if ProLineup.isPro(main.playlist.id), let pro = proSet {
            return proStreams(pro, channel, start: chosen?.first.flatMap { Int($0) })
        }
        let id = main.playlist.id
        // A mesma conta do fornecedor não ajuda (e contava como outra ligação).
        let backup = backupOf(id).flatMap { sameAccount($0, main.playlist) ? nil : $0 }
        var content: PlaylistContent?
        if let backup {
            content = await backupContent(backup)
            if content == nil { DebugLog.add("Backup: \(backup.name) channels did not load") }
        }
        // A reserva só se abre se a conta dela tiver uma ligação livre (outro canal no ecrã ou uma gravação podem usá-la).
        var busy = false
        if let backup, !connectionFree(backup, limit: content?.account?.maxConnections, except: tile) {
            DebugLog.add("Backup: another channel or a recording already uses its account")
            busy = true
        }
        let m: ChannelMatcher
        if let content { m = await matcher(for: content) } else { m = ChannelMatcher([]) }
        let manual = backupManual(id)
        let picked = chosen ?? backupChoice(id, channel.key)
        let found = ChannelMatch.failovers(ChannelMatch.Entry(channel, in: main), m, chosen: picked, manual: manual,
                                           variants: main.variants[channel.key] ?? []) { main.byKey[$0] != nil }
        // A ordem automática segue a fiabilidade de cada fonte; a que a pessoa escolheu à mão não se mexe.
        let list = picked == nil ? orderFailovers(found, main: main, backup: content) : found
        let mainDown = providerOutage.isDown(id, now: Self.uptimeMs())
        // Uma reserva que pede o PIN na lista dela não se abre por aqui: abria sem o pedir. (A não ser que este canal também o peça: já se deu.)
        let told = prefs.isLocked(id, channel.categoryId) || prefs.isChannelLocked(id, channel.key)
        func closed(_ c: Channel, _ content: PlaylistContent) -> Bool { !told && asksPin(c, in: content) }
        let streams: [FailoverStream] = list.compactMap { f in
            if let key = ChannelMatch.mainKey(of: f) {
                guard !mainDown, let c = main.byKey[key], !closed(c, main) else { return nil }
                let source = SourceHistory.key(main.playlist.id, key)
                return FailoverStream(playlist: main.playlist, channel: c, candidates: candidates(main, c), sameList: true,
                                      sourceKey: source, bad: sourceHistory.isBad(source))
            }
            guard !busy, let content, let c = content.byKey[f], !closed(c, content) else { return nil }
            let source = SourceHistory.key(content.playlist.id, f)
            return FailoverStream(playlist: content.playlist, channel: c, candidates: candidates(content, c), sameList: false,
                                  sourceKey: source, bad: sourceHistory.isBad(source))
        }
        DebugLog.add(streams.isEmpty
            ? "Backup: no failover for \"\(channel.name)\"\(manual ? " (manual)" : "")"
            : "Backup: \"\(channel.name)\" -> " + streams.map { "\"\($0.channel.name)\" (\($0.playlist.name))" }.joined(separator: " | "))
        return streams
    }

    private func candidates(_ content: PlaylistContent, _ channel: Channel) -> [StreamCandidate] {
        streamCandidates(playlist: content.playlist, channel: channel, preferred: prefs.streamFormat, allowedFormats: content.account?.allowedFormats ?? [])
    }

    /// Abre o primeiro de [streams]; os outros ficam na fila para se, também ele, não abrir (ver [failoverFailed]). [byHand]: escolhidos no painel, sem a
    /// fonte do canal ter falhado.
    private func openFailovers(_ streams: [FailoverStream], byHand: Bool = false) {
        guard let first = streams.first else { return }
        failoverQueue = Array(streams.dropFirst())
        failoversFailed = []
        (failoversTried, failoverByHand) = ([], byHand)
        openBackupStream(first)
    }

    private func openBackupStream(_ stream: FailoverStream) {
        let stalker = loader.stalker
        let playlist = stream.playlist
        let channel = stream.channel
        failoverNow = stream
        player.journalName = "\"\(channel.name)\"" + (stream.sameList ? " (other version)" : " (from \(playlist.name))")
        Journal.add("Switch to " + player.journalName + (failoverQuiet ? ": main source has a bad record" : ""))
        player.playBackup(stream.candidates, userAgent: channel.userAgent ?? prefs.userAgent, referrer: channel.referrer,
                          sourceKey: stream.sourceKey.isEmpty ? nil : stream.sourceKey,
                          linkResolver: playlist.type == .stalker ? { await stalker.candidates(playlist, channel: channel) } : nil)
    }

    /// O failover a abrir também não abriu: passa ao seguinte (o leitor espera). Sem mais nenhum, o cartão diz os que
    /// falharam e as tentativas voltam à lista principal.
    func failoverFailed() -> Bool {
        if let now = failoverNow {
            failoversFailed.append(now.label)
            failoversTried.append(now)
        }
        failoverNow = nil
        guard !failoverQueue.isEmpty, let key = current?.key else { return false }
        let next = failoverQueue.removeFirst()
        Task { @MainActor [weak self] in
            guard let self, self.current?.key == key, self.catchup == nil else { return }
            self.openBackupStream(next)
        }
        return true
    }

    /// O canal a dar tem failovers onde os procurar (a mesma conta de [startFailover]): só então vale a pena tentar a
    /// principal outra vez antes deles (ver NextStep.retryMain).
    func hasFailovers() -> Bool {
        guard catchup == nil, let content, let channel = current else { return false }
        return proMode || backupOf(content.playlist.id) != nil || content.variants[channel.key] != nil
    }

    /// O mesmo para o canal extra do leitor [engine].
    func extraHasFailovers(engine: Int) -> Bool {
        guard let v = extras.first(where: { $0.engine == engine }) else { return false }
        return backupOf(v.content.playlist.id) != nil || v.content.variants[v.channel.key] != nil
    }

    /// O direto da lista principal não abriu: procura os failovers dele (o leitor espera pela resposta). Uma recusa da
    /// conta ou do servidor ([status]) marca a lista como em baixo (ver [skipToBackup]).
    func startFailover(status: Int?) -> Bool {
        failoverQuiet = false
        // Sem lista de reserva, as outras versões do canal (com "Juntar versões") também são failovers.
        guard catchup == nil, let content, let channel = current,
              proMode || backupOf(content.playlist.id) != nil || content.variants[channel.key] != nil else { return false }
        if ProviderOutage.providerWide(status) {
            // No Modo TV Pro, a lista em baixo é a da fonte que dava.
            let down = proMode ? (proSet?.resolve(channel.key).first?.member.playlist.id ?? content.playlist.id) : content.playlist.id
            providerOutage.markDown(down, now: Self.uptimeMs())
        }
        Task { [weak self] in
            guard let self else { return }
            let streams = await self.backupStreams(content, channel)
            guard self.current?.key == channel.key, self.catchup == nil else { return }
            if streams.isEmpty { self.player.backupUnavailable() } else { self.openFailovers(streams) }
        }
        return true
    }

    /// O direto de um canal extra (o do leitor [engine]) não abriu: os failovers dele, como os do principal (a
    /// reserva só se a conta dela tiver uma ligação livre).
    func extraStartFailover(engine: Int, status: Int?) -> Bool {
        guard let slot = extras.firstIndex(where: { $0.engine == engine }) else { return false }
        let v = extras[slot]
        guard backupOf(v.content.playlist.id) != nil || v.content.variants[v.channel.key] != nil else { return false }
        if ProviderOutage.providerWide(status) { providerOutage.markDown(v.content.playlist.id, now: Self.uptimeMs()) }
        Task { [weak self] in
            guard let self else { return }
            let streams = await self.backupStreams(v.content, v.channel, tile: slot + 1)
            guard let now = self.extras.first(where: { $0.engine == engine }), now.channel.key == v.channel.key else { return }
            let player = self.extraPlayers[engine]
            guard let first = streams.first else {
                player.backupUnavailable()
                return
            }
            self.extraFailovers[engine] = Array(streams.dropFirst())
            self.openExtraBackup(first, engine: engine)
        }
        return true
    }

    /// Um failover de um canal extra também não abriu: o seguinte, se houver.
    func extraFailoverFailed(engine: Int) -> Bool {
        guard var queue = extraFailovers[engine], !queue.isEmpty,
              let key = extras.first(where: { $0.engine == engine })?.channel.key else { return false }
        let next = queue.removeFirst()
        extraFailovers[engine] = queue
        Task { @MainActor [weak self] in
            guard let self, self.extras.first(where: { $0.engine == engine })?.channel.key == key else { return }
            self.openExtraBackup(next, engine: engine)
        }
        return true
    }

    private func openExtraBackup(_ stream: FailoverStream, engine: Int) {
        let stalker = loader.stalker
        let playlist = stream.playlist
        let channel = stream.channel
        DebugLog.add("Backup: extra channel -> \"\(channel.name)\" (\(playlist.name))")
        extraPlayers[engine].playBackup(stream.candidates, userAgent: channel.userAgent ?? prefs.userAgent, referrer: channel.referrer,
                                        linkResolver: playlist.type == .stalker ? { await stalker.candidates(playlist, channel: channel) } : nil)
    }

    /// A lista principal esteve em baixo há pouco: o canal novo vai logo aos failovers, sem esperar pelas tentativas de
    /// sempre (sem nenhum — os da própria lista não contam —, tenta-se a principal).
    ///
    /// Também quando a fonte do canal tem um historial claramente mau e falhou há pouco (SourceHistory.skipFirst: passado
    /// o castigo volta a tentar-se primeiro, para mostrar que já dá) e a própria lista tem outra versão
    /// dele ("Juntar versões"): essa dá primeiro, sem aviso, se também não for má; a má fica para o fim (se as outras
    /// falharem, volta-se a ela).
    func skipToBackup() -> Bool {
        guard catchup == nil, let content, let channel = current else { return false }
        let outage = backupOf(content.playlist.id) != nil && providerOutage.isDown(content.playlist.id, now: Self.uptimeMs())
        let unreliable = !outage && !proMode && !(content.variants[channel.key] ?? []).isEmpty
            && sourceHistory.skipFirst(SourceHistory.key(content.playlist.id, channel.key))
        guard outage || unreliable else { return false }
        Journal.add("Skip main source \"\(channel.name)\": " + (outage ? "provider down a moment ago" : "bad record"))
        Task { [weak self] in
            guard let self else { return }
            let streams = await self.backupStreams(content, channel)
            guard self.current?.key == channel.key, self.catchup == nil else { return }
            if unreliable {
                guard let first = streams.first, first.sameList, !first.bad else { self.player.openMain(); return }
                self.failoverQuiet = true
            }
            if streams.isEmpty { self.player.openMain() } else { self.openFailovers(streams) }
        }
        return true
    }

    /// A chave no historial da fonte que dá (ou vai dar) o canal [channel] da lista aberta: no Modo TV Pro, a melhor
    /// fonte (a lista dela e o canal dela); fora dele, a própria lista e o canal.
    func mainSourceKey(_ channel: Channel) -> String? {
        guard let content else { return nil }
        if proMode, let pro = proSet {
            return pro.resolve(channel.key).first.map { pro.sourceKey($0.member, $0.channel) }
        }
        return SourceHistory.key(content.playlist.id, channel.key)
    }

    /// A linha da fiabilidade da fonte [key] esta semana ("3 quedas em 2 h esta semana"); nil sem nada para dizer.
    func sourceLine(_ key: String) -> String? {
        sourceHistory.line(key) { resource, args in strings.r(resource, list: args) }
    }

    /// A linha da fiabilidade do failover [f] de [choices].
    func failoverHistory(_ choices: BackupChoices, _ f: String) -> String? {
        guard let key = failoverSourceKey(f, main: choices.main, backup: choices.content) else { return nil }
        return sourceLine(key)
    }

    /// A chave no historial do failover [f] (da lista principal, com ChannelMatch.mainPrefix, ou da reserva).
    func failoverSourceKey(_ f: String, main: PlaylistContent?, backup: PlaylistContent?) -> String? {
        if let key = ChannelMatch.mainKey(of: f) { return main.map { SourceHistory.key($0.playlist.id, key) } }
        return backup.map { SourceHistory.key($0.playlist.id, f) }
    }

    /// Os failovers automáticos [list] pela fiabilidade: entre os da mesma qualidade, o mais fiável primeiro; os de
    /// historial claramente mau no fim (nunca de fora). Sem historial, a mesma ordem. [main] é a lista principal (os
    /// failovers dela têm ChannelMatch.mainPrefix) e [backup] a reserva.
    func orderFailovers(_ list: [String], main: PlaylistContent?, backup: PlaylistContent?) -> [String] {
        let keys = list.map { failoverSourceKey($0, main: main, backup: backup) ?? "" }
        let tiers = list.map { f -> Int in
            guard let key = ChannelMatch.mainKey(of: f), let name = main?.byKey[key]?.name else { return -1 }
            return ChannelMatch.parse(name).quality
        }
        return sourceHistory.order(keys: keys, tiers: tiers).map { list[$0] }
    }

    /// Um canal em direto da lista principal deu: ela já não está em baixo.
    func mainPlaying() {
        guard catchup == nil, !player.onBackup, let content else { return }
        providerOutage.clear(content.playlist.id)
    }

    static func uptimeMs() -> Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1000) }

    /// A abrir um failover (o canal não abriu): "RTP 1 HD (BackupTV) · 1 de 2", para a ilha;
    /// nil fora disso (e depois de ele dar e cair, que é "a voltar a ligar").
    var failoverConnecting: String? {
        guard player.onBackup, player.state == .opening, !player.wasPlaying, player.reconnects == 0, let now = failoverNow else { return nil }
        let position = failoversFailed.count + 1
        return strings.r("backup_connecting_to", now.label, "\(position)", "\(position + failoverQueue.count)")
    }


    /// O aviso de que um failover está a dar, com o canal.
    func showSourceNotice(_ message: String) { notify(AppNotice(message, .source, channel: current, key: "source")) }

    /// Um failover começou a dar: o aviso ("<lista> não responde. A dar da <reserva>.", ou o canal da própria lista).
    func backupPlaying() {
        guard let content, let stream = failoverNow else { return }
        // No Modo TV Pro, o aviso diz a fonte que falhou e a que está a dar (as duas podem ser da mesma lista).
        if failoverQuiet {
            failoverQuiet = false
        } else if let failed = proBackupPlaying() {
            showSourceNotice(strings.r("pro_source_failed", failed, stream.label))
        } else if stream.sameList {
            showSourceNotice(strings.r("backup_playing_channel", current?.name ?? "", stream.channel.name))
        } else {
            showSourceNotice(strings.r("backup_playing", (proMode ? proFailedFrom : nil) ?? content.playlist.name, stream.playlist.name))
        }
    }

    /// "Experimentar agora": dá já os failovers [failovers] (pela ordem) no lugar do canal a ver; o próximo canal volta
    /// à principal.
    func tryBackup(_ failovers: [String]) {
        failoverQuiet = false
        guard let content, let channel = current, !failovers.isEmpty else { return }
        Task { [weak self] in
            guard let self else { return }
            let streams = await self.backupStreams(content, channel, chosen: failovers)
            guard self.current?.key == channel.key else { return }
            self.openFailovers(streams, byHand: true)
        }
    }

    /// As escolhas de [channel] da lista [mainId] (a em uso, com nil): o painel do player e a lista "Canais de reserva".
    func backupChoices(_ channel: Channel, mainId: String? = nil) async -> BackupChoices? {
        guard let id = mainId ?? content?.playlist.id, let backup = backupOf(id), let backupContent = await backupContent(backup) else { return nil }
        let mainContent: PlaylistContent?
        if content?.playlist.id == id {
            mainContent = content
        } else if case .ready(_, let review) = backupCoverage[id] {
            mainContent = review.main
        } else {
            mainContent = nil
        }
        let m = await matcher(for: backupContent)
        let entry = ChannelMatch.Entry(channel, in: mainContent)
        let (auto, ranked) = await Task.detached(priority: .userInitiated) {
            (m.find(entry.name, epgId: entry.epgId, group: entry.group), m.ranked(entry.name, epgId: entry.epgId))
        }.value
        // (Os que pedem o PIN não se oferecem: abriam por aqui sem ele.)
        let similar = ranked.compactMap { backupContent.channels.indices.contains($0) ? backupContent.channels[$0] : nil }.filter { !asksPin($0, in: backupContent) }
        // Na própria lista: os parecidos sem o canal (o mesmo canal noutra qualidade, ou noutro grupo).
        var similarMain: [Channel] = []
        if let mainContent {
            let mainEntries = mainContent.channels.map { ChannelMatch.Entry($0, in: mainContent) }
            let rankedMain = await Task.detached(priority: .userInitiated) { ChannelMatcher(mainEntries).ranked(entry.name, epgId: entry.epgId) }.value
            similarMain = rankedMain.compactMap { mainContent.channels.indices.contains($0) ? mainContent.channels[$0] : nil }
                .filter { $0.key != channel.key && !asksPin($0, in: mainContent) }
        }
        let told = prefs.isLocked(id, channel.categoryId) || prefs.isChannelLocked(id, channel.key)
        let found = auto.index.flatMap { backupContent.channels.indices.contains($0) ? backupContent.channels[$0] : nil }
        return BackupChoices(mainId: id, backup: backup, content: backupContent, main: mainContent, auto: auto, similar: similar,
                             similarMain: similarMain, choice: backupChoice(id, channel.key), manual: backupManual(id),
                             variants: (mainContent?.variants[channel.key] ?? []).map(ChannelMatch.mainFailover),
                             autoLocked: !told && found.map { asksPin($0, in: backupContent) } == true,
                             automaticOrder: { [weak self] list in self?.orderFailovers(list, main: mainContent, backup: backupContent) ?? list })
    }

    /// O canal [c] de [content] pede agora o PIN.
    private func asksPin(_ c: Channel, in content: PlaylistContent) -> Bool {
        RecordingLock.asksPin(prefs, unlocked: unlocked, playlist: content.playlist.id, channel: c.key, group: c.categoryId)
    }

    /// Pesquisa nos canais da reserva e da própria lista (pelo nome, sem acentos nem maiúsculas): os da reserva primeiro,
    /// cada um com true nos da própria lista (sem o canal [except]). Os que pedem o PIN ficam de fora.
    func searchBackup(_ choices: BackupChoices, _ query: String, except: String) -> [BackupHit] {
        let q = query.trimmingCharacters(in: .whitespaces).folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)
        guard q.count >= 2 else { return [] }
        // (Param nos primeiros quarenta: numa lista grande, duas letras davam milhares.)
        func hits(_ c: PlaylistContent?, but key: String? = nil) -> [Channel] {
            guard let c else { return [] }
            return Array(c.channels.lazy.filter { ch in
                ch.name.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil).contains(q) && ch.key != key && !self.asksPin(ch, in: c)
            }.prefix(40))
        }
        let backup = hits(choices.content).map { BackupHit(channel: $0, fromMain: false) }
        let main = hits(choices.main, but: except).map { BackupHit(channel: $0, fromMain: true) }
        return Array((backup + main).prefix(40))
    }

    /// A etiqueta de um failover: "Esta lista" ou o nome da reserva.
    func failoverSource(_ choices: BackupChoices, _ failover: String) -> String {
        ChannelMatch.mainKey(of: failover) != nil ? strings.r("backup_this_playlist") : choices.backup.name
    }

    /// "Automático: SIC HD", "Sem correspondência" ou "Em dúvida…".
    func backupAutoLabel(_ choices: BackupChoices) -> String {
        switch choices.auto {
        case .match: return strings.r("backup_channel_auto_is", choices.autoChannel?.name ?? "")
        case .unsure: return strings.r("backup_channel_unsure")
        case .missing: return strings.r("backup_channel_no_match")
        }
    }

    /// Conta, por trás, como fica cada canal de [playlistId] na reserva (uma vez por reserva, escolhas e modo; depois de
    /// uma escolha, a anterior fica à vista até a nova estar pronta). Os nomes dos que faltam ou ficam em dúvida vão
    /// para o registo da app (só os nomes), que segue no relatório.
    func checkBackupCoverage(_ playlistId: String) {
        guard let backup = backupOf(playlistId), let main = playlists.first(where: { $0.id == playlistId }) else { return }
        let overrides = backupOverrides(playlistId)
        let manual = backupManual(playlistId)
        var previous: BackupReview?
        switch backupCoverage[playlistId] {
        case .checking: return
        case .ready(let id, let review) where id == backup.id:
            if review.overrides == overrides && review.manual == manual { return }
            previous = review
        default: break
        }
        if previous == nil { backupCoverage[playlistId] = .checking }
        let hadPrevious = previous != nil
        Task { [weak self] in
            guard let self else { return }
            let mainContent: PlaylistContent? = self.content?.playlist.id == playlistId ? self.content : await self.backupContent(main)
            guard let mainContent, let backupContent = await self.backupContent(backup) else {
                self.backupCoverage[playlistId] = .unavailable
                return
            }
            let m = await self.matcher(for: backupContent)
            let entries = mainContent.channels.map { ChannelMatch.Entry($0, in: mainContent) }
            let (rows, cov) = await Task.detached(priority: .utility) { () -> ([ChannelMatch.ReviewRow], ChannelMatch.Coverage) in
                let rows = ChannelMatch.review(entries, m, overrides: overrides, manual: manual)
                return (rows, ChannelMatch.coverage(entries, m, overrides: overrides, manual: manual, rows: rows))
            }.value
            if !hadPrevious {
                DebugLog.add("Backup coverage \(main.name) -> \(backup.name): \(cov.matched)/\(cov.total), \(cov.unsure) unsure, \(cov.missing) missing")
                // Só os nomes dos canais (nunca endereços), para estudar o que falha.
                for (label, names) in [("Unsure", cov.unsureNames), ("Missing", cov.missingNames)] where !names.isEmpty {
                    DebugLog.add("Backup \(label): " + names.prefix(400).joined(separator: " | "))
                }
            }
            let review = BackupReview(main: mainContent, backup: backupContent, rows: rows, coverage: cov, manual: manual, overrides: overrides)
            self.backupCoverage[playlistId] = .ready(backupId: backup.id, review: review)
        }
    }

    /// A lista "Canais de reserva" de [playlistId], já feita (nil enquanto se conta).
    func backupReview(_ playlistId: String) -> BackupReview? {
        if case .ready(let id, let review) = backupCoverage[playlistId], id == backupOf(playlistId)?.id { return review }
        return nil
    }

    /// Uma linha da lista: "RTP 1 → RTP 1 FHD" (com "+2" se houver mais failovers) e o estado (no manual sem escolha, a
    /// sugestão).
    func backupRowText(_ review: BackupReview, _ row: ChannelMatch.ReviewRow) -> (title: String, subtitle: String) {
        let main = review.main.channels[row.main].name
        let chosen = row.failovers.compactMap { f in
            (ChannelMatch.mainKey(of: f).map { review.main.byKey[$0] } ?? review.backup.byKey[f])?.name
        }
        let first = chosen.first ?? row.backup.flatMap { review.backup.channels.indices.contains($0) ? review.backup.channels[$0].name : nil }
        let backup = first.map { chosen.count > 1 ? "\($0) +\(chosen.count - 1)" : $0 }
        let suggestion = row.suggestion.flatMap { review.backup.channels.indices.contains($0) ? strings.r("backup_suggestion", review.backup.channels[$0].name) : nil }
        let state: String
        switch row.state {
        case .auto: state = strings.r("backup_channel_auto")
        case .chosen: state = strings.r("backup_state_chosen")
        case .off: state = strings.r("backup_state_none")
        case .unsure: state = strings.r("backup_state_unsure")
        case .missing: state = strings.r("backup_state_missing")
        case .notSet: state = strings.r("backup_state_not_set")
        }
        return (backup.map { "\(main) → \($0)" } ?? main, [state, suggestion].compactMap { $0 }.joined(separator: " · "))
    }

    func backupFilterLabel(_ filter: ChannelMatch.Filter) -> String {
        switch filter {
        case .all: return strings.all
        case .matched: return strings.r("backup_filter_matched")
        case .unsure: return strings.r("backup_state_unsure")
        case .missing: return strings.r("backup_channel_no_match")
        case .chosen: return strings.r("backup_state_chosen")
        }
    }

    /// Os canais da lista a mostrar com [filter] e a pesquisa [query] (pelo nome do canal principal).
    func backupRows(_ review: BackupReview, _ filter: ChannelMatch.Filter, _ query: String) -> [ChannelMatch.ReviewRow] {
        let q = query.trimmingCharacters(in: .whitespaces).folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil)
        return review.rows.filter { row in
            row.passes(filter) && (q.isEmpty || review.main.channels[row.main].name.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: nil).contains(q))
        }
    }

    /// O subtítulo da linha "Lista de reserva": o que faz (sem reserva), "a verificar…", ou quantos canais a reserva tem.
    func backupSubtitle(_ playlistId: String) -> String {
        guard let backup = backupOf(playlistId) else { return strings.r("backup_playlist_sub") }
        switch backupCoverage[playlistId] {
        case .ready(let id, let review) where id == backup.id:
            let cov = review.coverage
            if review.manual { return strings.r("backup_chosen", backup.name, "\(cov.matched)") }
            return strings.r("backup_coverage", backup.name, "\(cov.matched)", "\(cov.total)", "\(cov.unsure)")
        case .unavailable: return strings.r("backup_unavailable", backup.name)
        default: return strings.r("backup_checking")
        }
    }
}
