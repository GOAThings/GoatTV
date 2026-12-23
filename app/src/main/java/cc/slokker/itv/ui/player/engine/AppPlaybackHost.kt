package cc.slokker.itv.ui.player.engine

import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Languages
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.ProviderOutage
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.ErrorInfo
import cc.slokker.itv.ui.common.explainPlaybackError
import cc.slokker.itv.ui.common.isAccountBusy
import cc.slokker.itv.ui.i18n.I18n
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.data.at

/** O canal principal (TV e telemóvel): as definições, o catch-up e o formato da conta são os do [vm]. */
internal class AppPlaybackHost(
    private val vm: AppViewModel,
    private val latestPrefs: () -> Prefs,
    private val latestData: () -> PlaylistContent,
) : PlaybackHost {
    override val prefs: Prefs get() = latestPrefs()
    override val streamsDisabled: Boolean get() = vm.streamsDisabled
    override fun onFormatWorked(format: String) = vm.onFormatWorked(format)
    override fun exitCatchup() = vm.exitCatchup()
    override fun seekCatchup(positionMs: Long) = vm.seekCatchup(positionMs)
    override val appLanguage: String? get() = Languages.code(I18n.s.locale.language)
    override fun programmeStartAt(channel: Channel, wallMs: Long): Long? = vm.guideEntries(channel).at(wallMs)?.startMs
    override fun recordingUrl(channel: Channel): String? = vm.recordingRingUrl(channel)
    override suspend fun backupsFor(request: PlaybackRequest): List<BackupStream> = vm.backupStreams(latestData(), request.channel)
    override fun onBackupPlaying(origin: BackupOrigin) {
        if (origin.quiet) return
        // No Modo TV Pro, o aviso diz a fonte que falhou e a que está a dar (as duas podem ser da mesma lista).
        val proFailed = vm.proBackupPlaying()
        vm.showSourceNotice(
            when {
                proFailed != null -> I18n.s.proSourceFailed(proFailed, origin.label)
                origin.sameList -> I18n.s.backupPlayingChannel(origin.main.channel.name, origin.backupName)
                else -> I18n.s.backupPlaying(origin.mainName, origin.backupName)
            },
        )
    }
    override fun providerDown(request: PlaybackRequest): Boolean = vm.providerOutage.isDown(latestData().playlist.id)
    override fun onMainFailed(request: PlaybackRequest, error: PlaybackException) {
        if (!ProviderOutage.providerWide(OpenRetry.httpCode(error))) return
        // No Modo TV Pro, a lista em baixo é a da fonte que dava (a lista única não tem fornecedor).
        val data = latestData()
        val member = data.pro?.resolve(request.shownKey)?.firstOrNull()?.first
        vm.providerOutage.markDown(member?.playlist?.id ?: data.playlist.id)
    }
    override fun onMainPlaying(request: PlaybackRequest) = vm.providerOutage.clear(latestData().playlist.id)

    // A fiabilidade de cada fonte (ver SourceHistory): o que aconteceu a cada uma, só neste aparelho.
    override fun sourceUnreliable(request: PlaybackRequest): Boolean = vm.sourceUnreliable(latestData(), request)
    override fun onSourceOpened(request: PlaybackRequest, ok: Boolean) = vm.sourceHistory.recordOpen(request.source, ok)
    override fun onSourceDrop(request: PlaybackRequest) = vm.sourceHistory.recordDrop(request.source)
    override fun onSourceWatched(request: PlaybackRequest, seconds: Long) = vm.sourceHistory.recordWatched(request.source, seconds)
    override fun onRecordingPosition(recording: String, positionMs: Long) = vm.rememberRecordingPosition(recording, positionMs)

    // A memória do canal: pela lista aberta e pelo canal que o ecrã mostra (no Modo TV Pro, o da lista única, seja
    // qual for a fonte a dar; com um failover, o da lista principal).
    override fun rememberedTrack(request: PlaybackRequest, type: Int): String = vm.channelMemory.memory.let { m ->
        val list = latestData().playlist.id
        if (type == C.TRACK_TYPE_AUDIO) m.audio(list, request.shownKey) else m.text(list, request.shownKey)
    }

    override fun rememberTrack(request: PlaybackRequest, type: Int, memo: String) {
        val store = vm.channelMemory
        val list = latestData().playlist.id
        store.saveIf(if (type == C.TRACK_TYPE_AUDIO) store.memory.setAudio(list, request.shownKey, memo) else store.memory.setText(list, request.shownKey, memo))
    }

    override fun onChannelOpened(request: PlaybackRequest) {
        val store = vm.channelMemory
        store.saveIf(store.memory.touch(latestData().playlist.id, request.shownKey))
    }

    override suspend fun explain(error: PlaybackException, request: PlaybackRequest, format: String?): ErrorInfo {
        val data = latestData()
        // Pergunta ao servidor se a conta está mesmo ocupada antes de o dizer.
        val connections = if (error.errorCode in 2000..2999) vm.xtreamConnections() else null
        return if (!request.live && !isAccountBusy(data, connections)) {
            I18n.s.errCatchup.copy(detail = I18n.s.technical(error.errorCodeName))
        } else {
            explainPlaybackError(I18n.s, error, data, connections, latestPrefs(), format)
        }
    }
}

/**
 * O segundo canal: outra lista, sem catch-up nem cartão de erro (a etiqueta diz "sem sinal"). Não toca no formato
 * da conta principal; as definições lêem-se a cada tentativa (o User-Agent novo vale já na seguinte).
 */
internal class SecondPlaybackHost(private val vm: AppViewModel, private val slot: () -> Int, private val latestPrefs: () -> Prefs) : PlaybackHost {
    override val prefs: Prefs get() = latestPrefs()

    /** Os failovers do canal deste lugar: os da lista dele, e os da reserva se a conta dela tiver uma ligação livre. */
    override suspend fun backupsFor(request: PlaybackRequest): List<BackupStream> {
        val at = slot()
        val view = vm.extras.value.getOrNull(at)?.takeIf { it.channel.uid == request.channel.uid } ?: return emptyList()
        return vm.backupStreams(view.content, request.channel, tile = at + 1)
    }
    override val streamsDisabled: Boolean get() = vm.streamsDisabled
    override fun onFormatWorked(format: String) = Unit
    override fun exitCatchup() = Unit
    override fun seekCatchup(positionMs: Long) = Unit
    override val appLanguage: String? get() = Languages.code(I18n.s.locale.language)
    override fun programmeStartAt(channel: Channel, wallMs: Long): Long? = null
    override suspend fun explain(error: PlaybackException, request: PlaybackRequest, format: String?): ErrorInfo? = null
}

/**
 * O título do cartão de erro: a explicação, ou "não foi possível abrir" enquanto se analisa. Se a reserva também
 * falhou, a causa diz as duas listas.
 */
internal fun PlaybackFailure.titleCard(s: Strings): ErrorInfo {
    val info = explained ?: ErrorInfo(s.cantOpenChannel.removeSuffix("."))
    val backup = backupFailed ?: return info
    return info.copy(cause = listOfNotNull(info.cause, s.backupAlsoFailed(backup)).joinToString("\n"))
}

/** A linha de estado do cartão de erro: a analisar, a próxima tentativa, ou nada (OK tenta outra vez). */
internal fun PlaybackFailure.status(s: Strings): String? = when {
    analysing -> s.analysingError
    retry > 0 -> s.retryIn(retry, maxRetries, retrySeconds)
    else -> null
}
