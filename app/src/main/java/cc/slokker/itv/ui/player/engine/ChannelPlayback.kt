package cc.slokker.itv.ui.player.engine

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import cc.slokker.itv.IPTV_USER_AGENT
import cc.slokker.itv.data.Journal
import cc.slokker.itv.data.OutageRules
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.ProviderOutage
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.StreamDrm
import cc.slokker.itv.playback.AttemptFailure
import cc.slokker.itv.playback.FreezeWatch
import cc.slokker.itv.playback.NextStep
import cc.slokker.itv.playback.PlaybackRules
import cc.slokker.itv.playback.StallCounter
import cc.slokker.itv.playback.TrackMemory
import cc.slokker.itv.ui.player.NetMonitor
import cc.slokker.itv.ui.player.Timeshift
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.SocketTimeoutException

/**
 * A reprodução de um canal, igual na TV, no telemóvel e no segundo canal (as diferenças estão na [PlaybackPolicy]):
 * abrir as tentativas por ordem (ts ⇄ m3u8), pedir o link novo ao Stalker, mostrar o erro e tentar mais umas vezes,
 * voltar a ligar quando cai (sempre a começar pelo primeiro formato), continuar o catch-up onde ia, passar para o
 * ExoPlayer quando o GoatCore não toca o canal, a pausa do direto e a medição da ligação.
 *
 * Uma ligação ao fornecedor de cada vez: cada tentativa é uma geração do [gate], que só abre a stream nova depois
 * de fechar a anterior (também ao mudar de player).
 *
 * Tudo na thread principal: os eventos do player chegam pelos `on…` e o estado é do Compose. [now] e [wait]
 * existem para os testes.
 */
@Stable
internal class ChannelPlayback(
    private val policy: PlaybackPolicy,
    private val scope: CoroutineScope,
    private val host: PlaybackHost,
    /** A pausa do direto (com [PlaybackPolicy.timeshift]); fica a mesma ao recriar o player. */
    val timeshift: Timeshift? = null,
    /** A medição da ligação (com [PlaybackPolicy.diagnostics]). */
    private val net: NetMonitor? = null,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val wait: suspend (Long) -> Unit = { delay(it) },
    /** As ligações deste player (o da lista principal é partilhado com as gravações, ver [StreamGate.MAIN]). */
    val gate: StreamGate = StreamGate(),
) {
    private var engine: StreamEngine? = null

    /** O player atual (muda quando se recria: definições, ou o ExoPlayer para este canal). */
    var player: Player? by mutableStateOf(null)
        private set

    var ready by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set

    /** Não arrancou (o cartão de erro); null a tentar ou a dar. */
    var failure by mutableStateOf<PlaybackFailure?>(null)
        private set

    /** Caiu depois de estar a dar: a tentativa de voltar a ligar (1, 2…; 0 = não caiu). */
    var reconnects by mutableIntStateOf(0)
        private set

    /**
     * As ligações que caíram e voltaram a abrir desde que se abriu o canal (não volta a 0 quando dá, como [reconnects]):
     * "Informação do stream". Os failovers do mesmo canal continuam a conta.
     */
    var sessionReconnects = 0
        private set

    /** Quando é a próxima tentativa (elapsedRealtime; 0 = a tentar agora) e quanto se esperou por ela. */
    var nextTryAt by mutableLongStateOf(0L)
        private set
    var retryDelayMs = 0L
        private set

    /** Última imagem do canal anterior, até o novo mostrar o primeiro frame (sem ecrã preto). */
    var freeze by mutableStateOf<ImageBitmap?>(null)

    /** Tira a imagem para [freeze] (null = definição desligada ou sem imagem). */
    var freezeCapture: (suspend () -> ImageBitmap?)? = null

    /**
     * Canal que toca com o ExoPlayer (só nesse; ao mudar de canal volta o GoatCore): com Widevine/PlayReady (a lista
     * diz), ou que o GoatCore não toca (o formato, RTSP/RTMP, um vídeo que nem o FFmpeg dele descodifica).
     */
    var exoFor by mutableStateOf<String?>(null)
        private set

    var request: PlaybackRequest? = null
        private set
    var candidates: List<StreamCandidate> = emptyList()
        private set
    var attempt = 0
        private set

    /** Chegou a este formato porque o anterior foi recusado (403…) neste canal: dá, mas não se aprende para a conta. */
    private var fellBackOnRefusal = false

    /** Já tocou neste canal: uma falha agora é uma quebra, não um canal em baixo. */
    var wasPlaying = false
        private set

    /** Catch-up: o instante real em que o vídeo aberto começa (o do pedido, ou o da gravação que o Stalker deu). */
    var archiveStartMs = 0L
        private set

    /** Catch-up do Stalker: o salto dentro da gravação até ao ponto pedido. */
    private var seekMs = 0L

    /** As faixas a escolher no canal aberto (língua preferida, surround); as escolhidas à mão ficam (ver [TrackChoice]). */
    private val tracks = TrackChoice()

    private var retries = 0
    private var linkFresh = false
    private val pacer = ZapPacer()

    /** O canal novo já mostrou a primeira imagem: a do anterior, se só chegar agora, já não serve. */
    private var firstFrameSeen = false

    /** Parado por [holdForZap] (a passar canais), à espera do canal onde se parar. */
    private var held = false
    private var retryJob: Job? = null
    private var linkJob: Job? = null

    /** À procura do canal na lista de reserva (ver [failOver]). */
    private var backupJob: Job? = null

    /** Quando (elapsedRealtime) o direto atual começou a dar, para o tempo visto da fonte (ver [flushWatched]); 0 = parado. */
    private var watchStartedAt = 0L

    /** O pedido que já contou como abertura falhada (uma só vez por pedido, não a cada formato). */
    private var failedOpenCounted: PlaybackRequest? = null

    /** O pedido cuja fonte principal já teve a segunda tentativa (ver [NextStep.RETRY_MAIN]). */
    private var mainRetried: PlaybackRequest? = null

    /** O direto parado a carregar: ao fim de [PlaybackRules.STALL_MS] sem voltar, liga-se outra vez (ver [onStall]). */
    private var stallJob: Job? = null

    /** A tentativa de abrir um direto: sem começar a dar em [openTimeoutMs], o servidor não respondeu (ver [onNoAnswer]). */
    private var openJob: Job? = null

    /** As vezes que o direto deste canal ficou preso (à segunda em pouco tempo, vai-se aos failovers). */
    private val stalls = StallCounter()

    /** O canal "congelado" (a imagem ou o som parados com a ligação a dar; ver [FreezeWatch] e [checkFreeze]). */
    private val freezeWatch = FreezeWatch()
    private var verifying: PlaybackRequest? = null
    private var verificationSince = -1L

    /** As vezes que congelou (à segunda em pouco tempo, como as paragens, vai-se aos failovers). */
    private val freezes = StallCounter()
    private var freezeJob: Job? = null

    /** A dar o canal da lista de reserva no lugar do da principal (o aviso e o painel "canal de reserva"); null na principal. */
    var onBackup by mutableStateOf<BackupOrigin?>(null)
        private set
    private var tickJob: Job? = null

    /** Numa gravação, guarda de vez em quando onde vai (ver [noteRecordingPosition]). */
    private var resumeJob: Job? = null

    init {
        // O gravador da pausa do direto volta a ligar sozinho quando a ligação cai: a cápsula conta as tentativas.
        timeshift?.onReconnect = { n, at, waitMs, dropped, code ->
            if (n == 1) sessionReconnects++
            reconnects = n
            retryDelayMs = waitMs
            nextTryAt = at
            // Só conta uma ligação que deu vídeo e caiu: uma recusa ao voltar a ligar (403, conta ocupada noutro
            // aparelho) não diz nada desta fonte.
            if (dropped) onDrop() else settleDrop(code)
        }
        timeshift?.onConnected = {
            reconnects = 0
            nextTryAt = 0L
            // Voltou a dar: a queda foi mesmo da fonte.
            countPendingDrop()
        }
    }

    val currentCandidate: StreamCandidate? get() = candidates.getOrNull(attempt)

    /** O motor para [prefsEngine] no canal [channelKey]: o ExoPlayer num canal que passou para ele. */
    fun engineFor(channelKey: String?, prefsEngine: String): String = when {
        channelKey != null && exoFor == channelKey -> Prefs.Engine.EXO
        else -> prefsEngine
    }

    /** Catch-up: onde vai o vídeo, em ms desde o início do programa; null em direto. */
    fun programmePositionMs(): Long? {
        val r = request ?: return null
        return r.catchup?.positionAt(archiveStartMs, engine?.positionMs ?: 0L)
    }

    // ---- Player ---------------------------------------------------------------------------------

    /** Passa a usar [engine] (o anterior larga-se com [detach]; o canal volta a abrir com [tune]). */
    fun attach(engine: StreamEngine) {
        this.engine = engine
        player = engine.player
        tickJob?.cancel()
        tickJob = null
        freezeJob?.cancel()
        freezeJob = null
        if (engine.watchesFreeze) {
            freezeJob = scope.launch {
                while (true) {
                    wait(FREEZE_TICK_MS)
                    checkFreeze(engine)
                }
            }
        }
        if (timeshift == null && net == null) return
        tickJob = scope.launch {
            var ticks = 0
            while (true) {
                engine.tick { wall -> request?.channel?.let { host.programmeStartAt(it, wall) } }
                if (net != null && ++ticks % 2 == 0) engine.sampleNet()
                wait(TICK_MS)
            }
        }
    }

    /** Larga [engine] e liberta o player dele (as tentativas pendentes ficam sem efeito). */
    fun detach(engine: StreamEngine) {
        retryJob?.cancel()
        openJob?.cancel()
        linkJob?.cancel()
        engine.release()
        timeshift?.clear()
        if (this.engine === engine) {
            this.engine = null
            player = null
            tickJob?.cancel()
            tickJob = null
            freezeJob?.cancel()
            freezeJob = null
        }
    }

    /** O ecrã saiu: nada fica a correr. */
    fun release() {
        flushWatched()
        countPendingDrop()
        resumeJob?.cancel()
        backupJob?.cancel()
        retryJob?.cancel()
        stallJob?.cancel()
        openJob?.cancel()
        linkJob?.cancel()
        tickJob?.cancel()
        freezeJob?.cancel()
        engine?.let { detach(it) }
        timeshift?.onReconnect = null
        timeshift?.onConnected = null
        timeshift?.clear()
    }

    // ---- O que a app pede ---------------------------------------------------------------------

    /**
     * Novo canal (ou outro ponto do catch-up, ou um player novo): guarda a última imagem e recomeça pelas
     * tentativas na ordem do formato preferido. A imagem tira-se ao mesmo tempo que o canal novo abre: o
     * descodificador é esvaziado, não libertado, e a última imagem fica no ecrã até à primeira do canal novo.
     *
     * Outro canal em direto passa pelo atraso ao mudar de canal ([ZapPacer]): a passar canais depressa, o canal que
     * estava a dar pára (fica a última imagem) e larga a ligação, para o fornecedor a libertar enquanto se escolhe;
     * espera-se aqui, e uma mudança nova pelo meio cancela o efeito, e com ele esta espera. Voltar ao canal que
     * ainda está a dar não abre nada.
     */
    suspend fun tune(request: PlaybackRequest) {
        drops.clear()
        val previous = this.request
        // A dar da reserva, conta o canal do ecrã (o da lista principal).
        val same = previous?.shownKey == request.channel.key
        // Parado a meio de uma passagem de canais ([held]), voltar ao mesmo canal também é mais uma tecla.
        val zap = request.live && previous != null && (!same || held)
        val back = !zap && request.live && previous?.live == true && same &&
            previous.candidates == request.candidates && failure == null && engine?.idle == false
        if (zap || back) {
            val pause = pacer.delayFor(now(), host.prefs.zapDelayMs)
            if (back) return
            if (pause > 0) {
                ZapTrace.mark("W", "${pause}ms")
                holdForZap()
                wait(pause)
            }
        }
        ZapTrace.tune(request.channel.name)
        val capture = freezeCapture.takeIf { ready }
        coroutineScope {
            // O pedido da imagem sai já (antes de abrir); a resposta espera-se depois.
            val shot = capture?.let { async(start = CoroutineStart.UNDISPATCHED) { it() } }
            firstFrameSeen = false
            open(request)
            shot?.await()?.let { if (!firstFrameSeen) freeze = it }
            ZapTrace.mark("F")
        }
    }

    private fun open(request: PlaybackRequest) {
        // Widevine/PlayReady: só o ExoPlayer (o DRM do sistema). O player recria-se e o canal volta a abrir com ele.
        if (systemDrm(request.channel.drm) && engine?.isExo != true && exoFor != request.shownKey && policy.exoFallback) {
            exoFor = request.shownKey
            return
        }
        flushWatched()
        countPendingDrop()
        held = false
        this.request = request
        verifying = null
        journal("Open", request)
        resumeJob?.cancel()
        resumeJob = if (request.catchup?.recording == null) null else scope.launch {
            while (true) {
                wait(RESUME_SAVE_MS)
                noteRecordingPosition()
            }
        }
        candidates = request.candidates
        archiveStartMs = request.archiveStartMs
        seekMs = 0L
        net?.reset()
        retries = 0
        wasPlaying = false
        tracks.onOpen(request.channel.key)
        host.onChannelOpened(request)
        retryJob?.cancel()
        backupJob?.cancel()
        stallJob?.cancel()
        openJob?.cancel()
        stalls.clear()
        freezes.clear()
        // Outro canal (ou o mesmo outra vez) começa sempre pela lista principal.
        onBackup = null
        reconnects = 0
        sessionReconnects = 0
        nextTryAt = 0L
        // A lista principal esteve em baixo há pouco (ver ProviderOutage): vai-se logo aos failovers, sem esperar pelas
        // tentativas de sempre. Sem nenhum (os da própria lista não contam: falhavam também), tenta-se a principal.
        val providerDown = policy.failover && request.live && request.backup == null && host.providerDown(request)
        // A fonte tem um historial claramente mau (SourceHistory): a outra versão do canal na própria lista dá primeiro,
        // se também não for má; a má fica para o fim (se as outras falharem, volta-se a ela).
        val unreliable = !providerDown && policy.failover && request.live && request.backup == null && host.sourceUnreliable(request)
        if (providerDown || unreliable) {
            journal("Skip main source", request, if (providerDown) "provider down a moment ago" else "bad record")
            backupJob = scope.launch {
                val backups = runCatching { host.backupsFor(request) }.getOrDefault(emptyList())
                if (this@ChannelPlayback.request !== request) return@launch
                val usable = if (unreliable) backups.firstOrNull()?.let { it.sameList && !it.bad } == true else backups.isNotEmpty()
                if (usable) openBackup(backups, null, quiet = unreliable) else start(0)
            }
            return
        }
        start(0)
    }

    /**
     * Passa a dar o primeiro de [backups] (os failovers, pela ordem) no lugar do pedido da lista principal, que falhou
     * com [error] (null: escolhido à mão); se também não abrir, passa ao seguinte. A ligação anterior fecha antes de
     * abrir a nova: é outra geração do [gate], que fecha as anteriores antes de ligar. O ecrã continua na lista
     * principal; o próximo canal volta a ela. [failed]: os que já falharam; [mainFormat]: o formato da principal.
     */
    private fun openBackup(
        backups: List<BackupStream>,
        error: PlaybackException?,
        failed: List<String> = emptyList(),
        mainFormat: String? = currentCandidate?.format,
        quiet: Boolean = false,
    ) {
        val main = request?.let { it.backup?.main ?: it } ?: return
        val backup = backups.firstOrNull() ?: return
        flushWatched()
        countPendingDrop()
        val origin = BackupOrigin(main, error, mainFormat, backup.mainName, backup.backupName, backup.sameList, backups.drop(1), failed, backup.label, quiet)
        val req = backup.request.asBackup(origin)
        verifying = null
        held = false
        request = req
        candidates = req.candidates
        archiveStartMs = 0L
        seekMs = 0L
        linkFresh = false
        wasPlaying = false
        failure = null
        retryJob?.cancel()
        reconnects = 0
        nextTryAt = 0L
        onBackup = origin
        journal("Switch to", req, if (quiet) "main source has a bad record" else error?.let(::describe))
        start(0)
    }

    /**
     * "Experimentar agora" (painel do canal de reserva): dá já os failovers [backups] (pela ordem) no lugar do canal
     * da lista principal, com o mesmo aviso; o próximo canal volta à principal.
     */
    fun playBackup(backups: List<BackupStream>) {
        if (request == null || backups.isEmpty()) return
        backupJob?.cancel()
        openBackup(backups, null)
    }

    /** A passar canais: pára o canal que está a dar e larga a ligação, com a última imagem no ecrã. */
    private suspend fun holdForZap() {
        val e = engine ?: return
        if (e.idle) return
        if (ready) freezeCapture?.invoke()?.let { freeze = it }
        retryJob?.cancel()
        stallJob?.cancel()
        openJob?.cancel()
        linkJob?.cancel()
        nextTryAt = 0L
        e.holdForZap()
        timeshift?.clear()
        ready = false
        held = true
    }

    /** OK no cartão de erro: tenta outra vez desde o primeiro formato. */
    fun retry() {
        retries = 0
        backupJob?.cancel()
        start(0)
    }

    /** Abre a tentativa [index] (o aviso de paragens: "experimentar o outro formato"). */
    fun switchTo(index: Int) = start(index)

    /** App outra vez à vista: o canal parado recomeça. */
    fun onStart() {
        if (engine?.idle != true) return
        val req = request ?: return
        // A dar da reserva: ao voltar, tenta-se outra vez a lista principal primeiro.
        val main = req.backup?.main
        if (main != null) open(main) else start(attempt)
    }

    /** Box em segundo plano, ecrã desligado ou (telemóvel) nas Definições: pára e liberta a ligação. */
    fun stop() {
        flushWatched()
        countPendingDrop()
        // Uma reabertura pendente abria o stream com a app em segundo plano: ao voltar, recomeça em [onStart].
        backupJob?.cancel()
        retryJob?.cancel()
        stallJob?.cancel()
        openJob?.cancel()
        linkJob?.cancel()
        nextTryAt = 0L
        engine?.stop()
        // O anel apaga-se: ao voltar, o canal recomeça no direto.
        timeshift?.clear()
    }

    // ---- Tentativas -----------------------------------------------------------------------------

    private fun start(index: Int) {
        if (host.streamsDisabled) return
        val req = request ?: return
        val engine = engine ?: return
        linkJob?.cancel()
        openJob?.cancel()
        // Stalker: cada tentativa desde o início pede um link novo ao portal (os antigos caducam).
        val fresh = req.freshLinks
        if (fresh != null && index == 0 && !linkFresh) {
            ready = false
            linkJob = scope.launch {
                val links = fresh()
                candidates = links.candidates
                links.archiveStartMs?.let { archiveStartMs = it }
                seekMs = links.seekMs
                linkFresh = true
                start(0)
            }
            return
        }
        linkFresh = false
        // Uma gravação deste canal: abre-se o endereço que ela grava (é a mesma ligação).
        val recordingUrl = if (req.live) host.recordingUrl(req.channel) else null
        if (index == 0 && recordingUrl != null) {
            val i = candidates.indexOfFirst { it.url == recordingUrl }
            if (i > 0) return start(i)
        }
        val candidate = candidates.getOrNull(index)
        if (candidate == null) {
            // Catch-up do Stalker sem gravação deste programa: diz-se, em vez de ficar a sintonizar.
            if (index == 0 && !req.live) showFailure(PlaybackException("Sem gravação", null, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND), req, null, null, null)
            return
        }
        if (index == 0) fellBackOnRefusal = false
        attempt = index
        failure = null
        ready = false
        val prefs = host.prefs
        // Pausar o direto: pelo anel (só no ExoPlayer, em direto). Sem ele, o anel (e a ligação dele) fecha antes;
        // uma gravação deste canal também abre pelo anel, para o player ler a ligação dela.
        val ring = policy.timeshift && timeshift != null && (prefs.timeshift || candidate.url == recordingUrl) && req.live && engine.supportsRing
        when {
            ring -> Unit
            // Uma gravação no disco não liga ao fornecedor: a gravação que esteja a decorrer continua.
            candidate.isLocal -> timeshift?.clear()
            else -> timeshift?.yieldConnection()
        }
        ZapTrace.mark("O", "${candidate.format} #$index${if (ring) " ring" else ""}")
        // Uma ligação nova: o FreezeWatch recomeça (com o tempo de arranque).
        freezeWatch.reset()
        verificationSince = -1L
        if (!engine.watchesFreeze) verifying = null
        engine.open(
            candidate, req.channel,
            OpenOptions(
                nearLive = prefs.buffer == Prefs.Buffer.LIVE && req.live,
                userAgent = prefs.userAgent.ifBlank { IPTV_USER_AGENT },
                ring = ring,
                reconnectMs = prefs.reconnectSeconds * 1_000L,
                startMs = seekMs,
                adaptiveBuffer = prefs.buffer == Prefs.Buffer.AUTO && req.live,
            ),
        )
        // Um direto que não começa a dar no tempo do buffer (e mais um pouco): o servidor não está a responder.
        if (req.live) {
            openJob = scope.launch {
                wait(openTimeoutMs(prefs))
                if (request === req && attempt == index && !ready && this@ChannelPlayback.engine === engine) {
                    onNoAnswer(PlaybackException("Sem resposta", SocketTimeoutException(), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT), req)
                }
            }
        }
    }

    /** Quanto um direto tem para começar a dar: 8 s (10 s com o buffer grande, que espera 4 s de vídeo para arrancar). */
    private fun openTimeoutMs(prefs: Prefs): Long = PlaybackRules.openTimeoutMs(largeBuffer = prefs.buffer == Prefs.Buffer.LARGE)

    /** O servidor não respondeu a tempo (uma recusa ou uma ligação recusada são rápidas: o outro formato tenta-se). */
    private fun isNoAnswer(error: PlaybackException): Boolean =
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.errorCode == PlaybackException.ERROR_CODE_TIMEOUT

    /**
     * Uma linha no diário do player ([Journal], vai no relatório): [what], o canal de [req] e, num failover, de onde vem
     * ("other version" na própria lista, ou o nome da outra lista). Sem URLs.
     */
    private fun journal(what: String, req: PlaybackRequest? = request, detail: String? = null) {
        val r = req ?: return
        val via = r.backup?.let { if (it.sameList) " (other version)" else " (from ${it.backupName})" }.orEmpty()
        val kind = if (r.live) "" else if (r.catchup?.recording != null) " [recording]" else " [catch-up]"
        Journal.add("$what \"${r.channel.name}\"$via$kind" + detail?.let { ": $it" }.orEmpty())
    }

    /** O erro em poucas palavras para o diário ("HTTP 403", "io network connection timeout"): cabe numa linha da TV. */
    private fun describe(error: PlaybackException): String =
        OpenRetry.httpCode(error)?.let { "HTTP $it" }
            ?: error.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')

    /** Um direto que não respondeu antes de dar (ver [PlaybackRules.nextStep]). */
    private fun onNoAnswer(error: PlaybackException, req: PlaybackRequest) {
        openJob?.cancel()
        afterFailure(error, req, noAnswer = true)
    }

    /** Os failovers deste pedido ainda se podem procurar: ligados, um direto da lista principal, sem procura a decorrer. */
    private fun canFailOver(req: PlaybackRequest): Boolean = policy.failover && req.live && req.backup == null && backupJob?.isActive != true

    /**
     * A tentativa atual falhou com [error]: o passo seguinte é o das regras partilhadas com a Apple
     * ([PlaybackRules.nextStep]). Sem failovers quando se procuram, pergunta-se outra vez sem eles.
     */
    private fun afterFailure(error: PlaybackException, req: PlaybackRequest, noAnswer: Boolean, failoverAllowed: Boolean = canFailOver(req)) {
        // Logo depois de uma queda: a resposta diz se a queda foi da fonte (ver [recordDrop]).
        settleDrop(OpenRetry.httpCode(error))
        val reconnect = retryDelay(host.prefs, ended = false)
        val step = PlaybackRules.nextStep(
            AttemptFailure(
                live = req.live,
                started = ready,
                wasPlaying = wasPlaying,
                onBackup = req.backup != null,
                hasNextFormat = attempt + 1 < candidates.size,
                failoverAllowed = failoverAllowed,
                reconnect = reconnect != null,
                noAnswer = noAnswer,
                retriedMain = mainRetried === req,
            ),
        )
        // Um direto que nunca chegou a dar: conta uma abertura falhada desta fonte (uma vez por pedido). As recusas da
        // conta toda (ocupada, servidor em baixo) não são desta fonte, e a primeira vez que a principal não responde
        // também não (volta a tentar-se, ver [NextStep.RETRY_MAIN]).
        if (step != NextStep.RETRY_MAIN && req.live && !wasPlaying && failedOpenCounted !== req && !ProviderOutage.providerWide(OpenRetry.httpCode(error))) {
            failedOpenCounted = req
            host.onSourceOpened(req, false)
        }
        journal("Failed", req, describe(error) + " → " + step.name.lowercase().replace('_', ' '))
        when (step) {
            NextStep.RETRY_MAIN -> {
                mainRetried = req
                // Só vale a pena com failovers à espera: sem eles, segue como sempre (o outro formato ou o erro).
                backupJob = scope.launch {
                    val backups = runCatching { host.backupsFor(req) }.getOrDefault(emptyList())
                    if (request !== req) return@launch
                    if (backups.isEmpty()) {
                        afterFailure(error, req, noAnswer, failoverAllowed = false)
                        return@launch
                    }
                    retryLater {
                        wait(PlaybackRules.RETRY_MAIN_MS)
                        if (request === req) start(0)
                    }
                }
            }
            NextStep.NEXT_FORMAT -> {
                // Uma recusa de "ocupado" (403, 503…) já foi tentada uns 3 s (ver OpenRetry): é este formato que o
                // fornecedor recusa neste canal. Passa-se ao outro, mas sem o aprender para a conta.
                fellBackOnRefusal = fellBackOnRefusal || OpenRetry.isBusy(error) || OpenRetry.httpCode(error) == 429
                start(attempt + 1)
            }
            NextStep.FAILOVER -> {
                host.onMainFailed(req, error)
                backupJob = scope.launch {
                    val backups = runCatching { host.backupsFor(req) }.getOrDefault(emptyList())
                    if (request !== req) return@launch
                    if (backups.isNotEmpty()) openBackup(backups, error) else afterFailure(error, req, noAnswer, failoverAllowed = false)
                }
            }
            NextStep.NEXT_FAILOVER -> nextFailover(error, req, reconnect)
            NextStep.RECONNECT -> reconnectIn(reconnect ?: policy.reconnectFloorMs)
            NextStep.GIVE_UP -> showFailure(error, req, reconnect, null, currentCandidate?.format)
        }
    }

    /** A língua do áudio: a das Definições ou, em "Automático", a da app. */
    private fun audioLanguage(prefs: Prefs): String? = prefs.audioLanguage.ifEmpty { host.appLanguage.orEmpty() }.ifEmpty { null }

    /** A língua das legendas (vazio nas Definições = sem legendas, além das que o stream marca). */
    private fun textLanguage(prefs: Prefs): String? = prefs.subtitleLanguage.ifEmpty { null }.takeIf { policy.subtitleLanguage }

    /**
     * O direto parou a carregar: se não voltar em [PlaybackRules.STALL_MS], o fornecedor deixou de mandar sem fechar a
     * ligação (sem erro nem fim, o player esperava para sempre, com a imagem parada). Liga-se outra vez; se voltar a
     * prender pouco depois, passa-se aos failovers do canal (se houver; ver [StallCounter]).
     */
    private fun watchStall(source: StreamEngine) {
        stallJob?.cancel()
        val req = request ?: return
        stallJob = scope.launch {
            var previous = if (source.watchesFreeze) source.freezeSample() else null
            wait(PlaybackRules.STALL_MS)
            // Deixa o detetor distinguir uma recuperação parcial de uma paragem da rede.
            // Mesmo com cortes sucessivos, nunca prolongar indefinidamente o mesmo alarme.
            val deadline = now() + FreezeWatch.AUDIO_MISSING_MS + FreezeWatch.RECENT_MS
            while (source === engine && request === req && buffering && source.watchesFreeze && now() < deadline) {
                // Durante a ocultação de erros o FreezeWatch recomeça as contas. Confirmar
                // diretamente se continuam a entrar dados e a sair blocos de som.
                val current = source.freezeSample()
                val before = previous
                val audioProgress = current != null && before != null && current.hasVideo && current.hasAudio &&
                    !current.paused && current.bytes > before.bytes && current.audioFrames > before.audioFrames
                if (!audioProgress && !freezeWatch.recovering(now())) break
                previous = current
                wait(FREEZE_TICK_MS)
            }
            if (source !== engine || request !== req || !buffering) return@launch
            onStall(req)
        }
    }

    /** Quando a ligação do canal caiu (ms), no último minuto: cada queda que volta a dar um segundo não conta como falha. */
    private val drops = ArrayDeque<Long>()

    /**
     * A ligação caiu e o gravador vai voltar a ligar. Um canal que dá um segundo e cai, sempre, nunca chega a falhar
     * (cada religação dá vídeo): à terceira queda num minuto vai-se aos failovers, como num direto preso.
     */
    private fun onDrop() {
        val req = request ?: return
        journal("Dropped", req)
        recordDrop()
        val at = now()
        drops.addLast(at)
        while (drops.isNotEmpty() && at - drops.first() > DROP_WINDOW_MS) drops.removeFirst()
        if (drops.size < DROPS_TO_FAIL_OVER || !canFailOver(req)) return
        drops.clear()
        Log.w(TAG, "A ligação caiu $DROPS_TO_FAIL_OVER vezes em ${DROP_WINDOW_MS / 1000} s: failovers")
        backupJob = scope.launch {
            val backups = runCatching { host.backupsFor(req) }.getOrDefault(emptyList())
            if (request !== req) return@launch
            if (backups.isNotEmpty()) openBackup(backups, null)
        }
    }

    /**
     * A ligação caiu depois de dar: conta para a fiabilidade da fonte (e o tempo visto até aqui fica registado), mas só
     * depois da resposta ao voltar a ligar ([settleDrop]): se a conta estiver ocupada, outro aparelho ficou com a
     * ligação e a fonte não teve culpa. Sem resposta em [OutageRules.dropGraceMs], conta.
     */
    private fun recordDrop() {
        val req = request ?: return
        if (!req.live || !wasPlaying) return
        flushWatched()
        countPendingDrop()
        pendingDrop = req
        pendingDropJob = scope.launch {
            wait(OutageRules.dropGraceMs(retryDelayMs))
            countPendingDrop()
        }
    }

    /** A queda à espera de [settleDrop] (ver [recordDrop]). */
    private var pendingDrop: PlaybackRequest? = null
    private var pendingDropJob: Job? = null

    /** A queda à espera conta já contra a fonte (voltou a dar, falhou por outra razão, ou mudou de canal). */
    private fun countPendingDrop() {
        pendingDropJob?.cancel()
        pendingDropJob = null
        val req = pendingDrop ?: return
        pendingDrop = null
        host.onSourceDrop(req)
    }

    /**
     * A resposta [code] ao voltar a ligar depois de uma queda: a conta ocupada (ou o fornecedor todo em baixo) apaga a
     * queda à espera; outra resposta conta-a.
     */
    private fun settleDrop(code: Int?) {
        val req = pendingDrop ?: return
        if (!OutageRules.dropNotTheSource(code)) return countPendingDrop()
        pendingDropJob?.cancel()
        pendingDropJob = null
        pendingDrop = null
        journal("Drop not counted", req, "account busy or provider down ($code)")
    }

    /** Regista o tempo que o direto atual deu desde [watchStartedAt] (a fonte vê-se de novo quando voltar a dar). */
    /** Numa gravação a dar, diz onde vai (para a próxima vez continuar daí). A abrir ainda não se sabe: não diz nada. */
    private fun noteRecordingPosition() {
        val file = request?.catchup?.recording ?: return
        if (!ready) return
        programmePositionMs()?.let { host.onRecordingPosition(file, it) }
    }

    private fun flushWatched() {
        noteRecordingPosition()
        val started = watchStartedAt
        watchStartedAt = 0L
        val req = request ?: return
        if (started == 0L || !req.live) return
        host.onSourceWatched(req, (now() - started) / 1_000L)
    }

    private fun onStall(req: PlaybackRequest) {
        recordDrop()
        val failover = stalls.stalled(now(), canFailOver(req))
        Log.w(TAG, "Direto preso a carregar há ${PlaybackRules.STALL_MS / 1000} s: ${if (failover) "failovers" else "volta a ligar"}")
        journal("Stalled", req, if (failover) "trying other sources" else "reconnecting")
        recover(req, failover)
    }

    /**
     * De segundo a segundo, com o GoatCore: os contadores dele para o [FreezeWatch]. Só no direto a dar, no direto do
     * anel e sem pausa; nunca à espera de voltar a ligar, à procura dos failovers, nem a esconder uma falha de dados.
     */
    private fun checkFreeze(source: StreamEngine) {
        val req = request ?: return
        if (source !== engine || !req.live) return
        val sample = source.freezeSample() ?: return
        val hold = !ready || held || failure != null || nextTryAt != 0L || backupJob?.isActive == true ||
            sample.paused || timeshift?.atLive == false || timeshift?.seeking == true || sample.concealing
        val kind = freezeWatch.tick(
            now(), sample.videoFrames, sample.videoPtsMs, sample.audioFrames, sample.bytes, sample.samples,
            sample.hasVideo, sample.hasAudio, hold, buffering,
            // A playlist só conta num HLS (a do leitor do canal principal, a ler diretamente ou pelo anel).
            if (currentCandidate?.isHls == true) sample.playlistStuckMs else -1L, sample.playlistTargetMs,
        )
        if (kind != FreezeWatch.NONE) {
            onFreeze(req, kind)
        } else if (verifying === req) {
            val t = now()
            when {
                hold || !sample.hasVideo -> verificationSince = -1L
                freezeWatch.stablePair() -> {
                    verifying = null
                    host.onMainPlaying(req)
                    journal("Playback recovered", req)
                }
                verificationSince < 0 -> verificationSince = t
                t - verificationSince >= PlaybackRules.STALL_MS -> {
                    stallJob?.cancel()
                    recoveryIncomplete(req)
                }
            }
        }
    }

    /**
     * Voltou a ligar e a imagem e o som não andam juntos: dá o primeiro failover. Sem nenhum, fica como está (voltar a
     * ligar outra vez cortava, em ciclo, um canal que ainda tem imagem, ou som); se tudo parar, a paragem trata disso.
     */
    private fun recoveryIncomplete(req: PlaybackRequest) {
        journal("Recovery incomplete", req)
        if (!canFailOver(req)) {
            verifying = null
            host.onMainPlaying(req)
            return
        }
        backupJob = scope.launch {
            val backups = runCatching { host.backupsFor(req) }.getOrDefault(emptyList())
            if (request !== req) return@launch
            verifying = null
            if (backups.isEmpty()) {
                host.onMainPlaying(req)
                return@launch
            }
            recordDrop()
            openBackup(backups, null)
        }
    }

    /**
     * O canal congelou com a ligação a dar ([FreezeWatch]): volta a ligar à mesma fonte, como numa paragem; se voltar a
     * congelar pouco depois, os failovers. Conta como uma queda da fonte (SourceHistory).
     */
    private fun onFreeze(req: PlaybackRequest, kind: Int) {
        // A paragem que esteja a contar (no GoatCore, a imagem parada também é "a carregar") não volta a ligar outra vez.
        stallJob?.cancel()
        recordDrop()
        val failover = freezes.stalled(now(), canFailOver(req))
        Log.w(FREEZE_TAG, "${FreezeWatch.label(kind)}: ${if (failover) "failovers" else "reconnecting"}")
        journal(FreezeWatch.label(kind), req, if (failover) "trying other sources" else "reconnecting")
        recover(req, failover)
    }

    /** Preso ou congelado: volta a ligar, ou ([failover]) dá o primeiro failover (sem nenhum, volta a ligar). */
    private fun recover(req: PlaybackRequest, failover: Boolean) {
        if (failover || (verifying === req && canFailOver(req))) {
            backupJob = scope.launch {
                val backups = runCatching { host.backupsFor(req) }.getOrDefault(emptyList())
                if (request !== req) return@launch
                if (backups.isNotEmpty()) openBackup(backups, null) else reconnectIn(policy.reconnectFloorMs)
            }
            return
        }
        reconnectIn(policy.reconnectFloorMs)
    }

    /** Uma só espera de cada vez: dois erros seguidos não deixam duas reaberturas pendentes. */
    private fun retryLater(block: suspend () -> Unit) {
        retryJob?.cancel()
        retryJob = scope.launch { block() }
    }

    /**
     * Quanto esperar para voltar a tentar, ou null para não tentar ("voltar a ligar" desligado). [ended]: o servidor
     * fechou a ligação (um direto não acaba), que volta sempre a ligar.
     */
    private fun retryDelay(prefs: Prefs, ended: Boolean): Long? {
        val chosen = prefs.reconnectSeconds * 1_000L
        return if (chosen > 0 || ended || policy.alwaysRetry) maxOf(policy.reconnectFloorMs, chosen) else null
    }

    /** Caiu a meio: volta a ligar daqui a [delayMs], outra vez pelo primeiro formato (a cápsula conta as tentativas). */
    private fun reconnectIn(delayMs: Long) {
        val req = request
        if (req != null && req.live && req.backup == null && engine?.watchesFreeze == true && freezeWatch.hadBothTracks()) {
            verifying = req
        }
        reconnects++
        sessionReconnects++
        retryDelayMs = delayMs
        nextTryAt = now() + delayMs
        retryLater {
            wait(delayMs)
            nextTryAt = 0L
            start(0)
        }
    }

    /** O GoatCore não toca este canal: o ExoPlayer talvez sim (o player recria-se, e o canal volta a abrir). */
    private fun useExo(engine: StreamEngine) {
        // A chave do ecrã: o player recria-se com o ExoPlayer para o canal da lista principal (e volta a passar à reserva).
        val key = request?.shownKey ?: return
        if (!policy.exoFallback || engine.isExo || exoFor == key) return
        exoFor = key
    }

    // ---- Eventos do player ----------------------------------------------------------------------

    fun onState(source: StreamEngine, state: Int) {
        if (source !== engine) return
        buffering = state == Player.STATE_BUFFERING
        val live = request?.live == true
        // Parou para carregar depois de já estar a dar (a página Ligação e o aviso contam estas paragens).
        // (Não conta a espera depois de saltar na pausa do direto.)
        if (state == Player.STATE_BUFFERING && ready && live && timeshift?.seeking != true) {
            net?.onStop()
            watchStall(source)
        } else if (state != Player.STATE_BUFFERING) {
            stallJob?.cancel()
        }
        if (state == Player.STATE_READY) timeshift?.seeking = false
        if (state == Player.STATE_ENDED) {
            when {
                // O programa em catch-up acabou: volta ao direto.
                !live -> host.exitCatchup()
                // Pausa do direto: acabou uma ligação (há outra a seguir) ou o ponto saiu do anel; continua.
                source.ringContinues() -> Unit
                // Um canal em direto não acaba: "acabou" quer dizer que o servidor fechou a ligação (comum em streams
                // .ts). Sem isto o vídeo parava em silêncio e a TV entrava em proteção de ecrã. Antes de alguma vez
                // dar, fica a cápsula "a sintonizar" (como sempre na TV).
                wasPlaying -> retryDelay(host.prefs, ended = true)?.let { journal("Server closed", detail = "reconnecting"); recordDrop(); reconnectIn(it) }
            }
        }
        if (state == Player.STATE_READY) openJob?.cancel()
        if (state == Player.STATE_READY && !ready) {
            ready = true
            val firstOpen = !wasPlaying
            wasPlaying = true
            watchStartedAt = now()
            if (firstOpen && live) request?.let { host.onSourceOpened(it, true) }
            // Voltou a dar: uma queda à espera foi mesmo da fonte.
            countPendingDrop()
            if (firstOpen) journal("Playing", detail = currentCandidate?.format)
            retries = 0
            reconnects = 0
            nextTryAt = 0L
            // O fallback encontrou um formato que funciona (no direto; as tentativas do catch-up não são formatos).
            val candidate = currentCandidate
            // O formato da reserva é de outra conta: não se aprende.
            val backup = request?.backup
            if (policy.learnFormat && attempt > 0 && candidate != null && live && !fellBackOnRefusal && backup == null) host.onFormatWorked(candidate.format)
            if (backup != null) host.onBackupPlaying(backup)
            else if (live && verifying == null) request?.let(host::onMainPlaying)
        }
    }

    fun onPlayingChanged(source: StreamEngine, isPlaying: Boolean) {
        if (source === engine) playing = isPlaying
    }

    fun onFirstFrame(source: StreamEngine) {
        if (source !== engine) return
        firstFrameSeen = true
        freeze = null
    }

    /**
     * As faixas chegaram (ou mudaram): escolhe as que faltam neste canal, uma vez por abertura (a língua preferida e,
     * na TV, o surround). As escolhidas à mão no menu ([onManualTrack]) ficam até mudar de canal, e as que estão na
     * memória do canal (escolhidas à mão noutra vez, ver ChannelMemory) põem-se a cada abertura e ganham às línguas.
     */
    fun onTracksChanged(source: StreamEngine) {
        val req = request
        if (source !== engine || req == null) return
        val audioMemo = host.rememberedTrack(req, C.TRACK_TYPE_AUDIO)
        val textMemo = if (policy.subtitleLanguage) host.rememberedTrack(req, C.TRACK_TYPE_TEXT) else ""
        val audio = tracks.pending(C.TRACK_TYPE_AUDIO) || (audioMemo.isNotEmpty() && tracks.undecided(C.TRACK_TYPE_AUDIO))
        val text = policy.subtitleLanguage && (tracks.pending(C.TRACK_TYPE_TEXT) || (textMemo.isNotEmpty() && tracks.undecided(C.TRACK_TYPE_TEXT)))
        if (!audio && !text) return
        val prefs = host.prefs
        val wish = TrackWish(
            audioLanguage = audioLanguage(prefs),
            textLanguage = textLanguage(prefs),
            surround = policy.surroundDefault && prefs.surroundDefault,
            audio = audio,
            text = text,
            audioMemo = audioMemo,
            textMemo = textMemo,
        )
        source.chooseTracks(wish).forEach(tracks::done)
    }

    /**
     * O menu das faixas: escolheu-se a faixa [index] de [options] (as de [type], C.TRACK_TYPE_AUDIO/TEXT; -1 = legendas
     * desligadas). Ganha às Definições e fica na memória do canal, para ele voltar assim; escolher outra vez a que as
     * regras de sempre davam limpa a memória (e deixa de ser uma escolha à mão).
     */
    fun onManualTrack(type: Int, options: List<TrackInfo>, index: Int) {
        val prefs = host.prefs
        val memo = if (type == C.TRACK_TYPE_AUDIO) {
            TrackMemory.audioChoice(options, index, audioLanguage(prefs), policy.surroundDefault && prefs.surroundDefault)
        } else {
            TrackMemory.textChoice(options, index, textLanguage(prefs).takeIf { policy.subtitleLanguage })
        }
        if (memo.isEmpty()) tracks.onAuto(type) else tracks.onManual(type)
        request?.let { host.rememberTrack(it, type, memo) }
    }

        fun onError(source: StreamEngine, error: PlaybackException) {
        if (source !== engine) return
        val req = request ?: return
        val prefs = host.prefs
        if (wasPlaying && req.live) net?.onStop()
        when {
            // Muito comum em live: voltar ao ponto em direto.
            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> source.restartAtLive()
            // O GoatCore não toca o canal (nem com o FFmpeg dele): o ExoPlayer talvez sim (outros formatos, RTSP/RTMP).
            policy.exoFallback && !source.isExo && isDecoderError(error.errorCode) -> useExo(source)
            // Catch-up caiu a meio (e não há outro formato por tentar): pede de novo a partir de onde ia.
            wasPlaying && !req.live && (ready || attempt + 1 >= candidates.size) -> {
                val position = programmePositionMs() ?: 0L
                val delayMs = retryDelay(prefs, ended = true) ?: policy.reconnectFloorMs
                retryLater {
                    wait(delayMs)
                    host.seekCatchup(position)
                }
            }
            // O resto é igual na Apple (ver afterFailure): o outro formato, os failovers, voltar a ligar ou o erro.
            else -> afterFailure(error, req, noAnswer = !ready && req.live && isNoAnswer(error))
        }
    }

    /**
     * Um failover também não abriu: o seguinte, pela ordem. Se todos falharam, volta-se ao pedido da principal (as
     * tentativas seguintes começam por ela) e o cartão diz os que falharam.
     */
    private fun nextFailover(error: PlaybackException, req: PlaybackRequest, delayMs: Long?) {
        val origin = req.backup ?: return showFailure(error, req, delayMs, null, currentCandidate?.format)
        val failed = origin.failed + origin.label
        if (origin.rest.isNotEmpty()) {
            openBackup(origin.rest, origin.mainError, failed, origin.mainFormat, origin.quiet)
            return
        }
        request = origin.main
        candidates = origin.main.candidates
        attempt = 0
        onBackup = null
        showFailure(origin.mainError ?: error, origin.main, delayMs, failed.joinToString(", "), origin.mainFormat)
    }

    /** Não arrancou: mostra o erro (primeiro "a analisar") e tenta mais umas vezes, sem martelar o servidor. */
    private fun showFailure(error: PlaybackException, req: PlaybackRequest, delayMs: Long?, backupFailed: String?, format: String?) {
        freeze = null
        val retry = delayMs != null && retries < policy.maxStartRetries
        if (retry) retries++
        val shown = PlaybackFailure(
            error,
            retry = if (retry) retries else 0,
            maxRetries = policy.maxStartRetries,
            retrySeconds = ((delayMs ?: 0L) / 1_000).toInt(),
            backupFailed = backupFailed,
        )
        failure = shown
        retryLater {
            // Pergunta ao servidor se a conta está mesmo ocupada antes de o dizer.
            val explained = host.explain(error, req, format)
            if (failure === shown) failure = shown.copy(explained = explained, analysing = false)
            if (retry && delayMs != null) {
                wait(delayMs)
                start(0)
            }
        }
    }

    private companion object {
        /** O estado da pausa do direto atualiza-se a este ritmo (a medição da ligação, ao dobro). */
        const val TICK_MS = 500L

        /** De quanto em quanto se guarda onde se vai numa gravação (além de ao sair dela). */
        const val RESUME_SAVE_MS = 10_000L

        const val TAG = "GoatTV.Playback"

        /** O registo do [FreezeWatch]. */
        const val FREEZE_TAG = "GoatFreeze"

        /** O [FreezeWatch] lê os contadores a este ritmo. */
        const val FREEZE_TICK_MS = 1_000L

        /** Ver [onDrop]. */
        const val DROP_WINDOW_MS = 60_000L
        const val DROPS_TO_FAIL_OVER = 3
    }
}

/** O DRM do sistema (Widevine, PlayReady): o GoatCore não o decifra, só o ExoPlayer com o MediaDrm. */
internal fun systemDrm(drm: StreamDrm?): Boolean = drm?.system == StreamDrm.WIDEVINE || drm?.system == StreamDrm.PLAYREADY
