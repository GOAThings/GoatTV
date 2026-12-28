package cc.slokker.itv.ui.player.engine

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.ProContent
import cc.slokker.itv.data.kind
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.StreamFormat
import cc.slokker.itv.data.catchupCandidates
import cc.slokker.itv.data.stalker.StalkerSource
import cc.slokker.itv.data.streamCandidates
import cc.slokker.itv.playback.AdaptiveBuffer
import cc.slokker.itv.playback.SourceHistory
import cc.slokker.itv.ui.common.ErrorInfo

/**
 * O que muda de propósito entre os players (o resto do [ChannelPlayback] é igual para todos). Onde a TV e o
 * telemóvel faziam diferente, vale o da TV: erro explicado e 3 tentativas a começar pelo primeiro formato, o
 * catch-up que cai continua onde ia, e o formato que funcionou fica guardado.
 */
internal data class PlaybackPolicy(
    /** Tentativas depois de o canal não arrancar (cada uma a começar pelo primeiro formato). */
    val maxStartRetries: Int,
    /** Espera mínima para voltar a ligar (também com "voltar a ligar" desligado, quando o servidor fecha a ligação). */
    val reconnectFloorMs: Long,
    /** Volta a tentar mesmo com "voltar a ligar" desligado (o segundo canal não tem cartão de erro nem OK). */
    val alwaysRetry: Boolean,
    /** Pausar o direto (o anel do [cc.slokker.itv.ui.player.Timeshift]). */
    val timeshift: Boolean,

    /** O formato que funcionou depois de outro falhar fica na conta (só vale para a lista principal). */
    val learnFormat: Boolean,
    /** Alimenta a medição da ligação (os números do canal, a página Ligação da TV e o aviso de paragens). */
    val diagnostics: Boolean,
    /** Áudio Dolby/DTS em bruto, conforme as definições (o segundo canal é sempre PCM). */
    val passthrough: Boolean,
    /** A faixa surround por defeito, conforme as definições (só a TV tem a opção). */
    val surroundDefault: Boolean,
    /** Liga as legendas na língua preferida (o segundo canal não mostra legendas). */
    val subtitleLanguage: Boolean,
    /** Um canal em direto que não abre passa para os failovers dele, pela ordem (ver [PlaybackHost.backupsFor]). */
    val failover: Boolean,
    /** Os ajustes e o aumento da imagem (Definições → Imagem): só na imagem principal (os canais extra vão como vêm). */
    val picture: Boolean = true,
) {
    companion object {
        val TV = PlaybackPolicy(
            maxStartRetries = 3, reconnectFloorMs = 1_000L, alwaysRetry = false, timeshift = true,
            learnFormat = true, diagnostics = true, passthrough = true,
            surroundDefault = true, subtitleLanguage = true, failover = true,
        )

        /** Como a TV, sem o surround por defeito (é dela). */
        val PHONE = TV.copy(surroundDefault = false)

        /**
         * Os canais extra (imagem na imagem, ecrã dividido): sem pausa, PCM, a tentar sempre de 3 em 3 s,
         * e com os failovers do canal (os da reserva só com uma ligação livre na conta dela).
         * O áudio segue a língua preferida (quando é o que se ouve); legendas não há.
         */
        val SECOND = PlaybackPolicy(
            maxStartRetries = Int.MAX_VALUE, reconnectFloorMs = 3_000L, alwaysRetry = true, timeshift = false,
            learnFormat = false, diagnostics = false, passthrough = false,
            surroundDefault = false, subtitleLanguage = false, failover = true, picture = false,
        )
    }
}

/** O canal (ou o programa em catch-up) a abrir, e as formas de o abrir por ordem (fallback ts ⇄ m3u8). */
internal class PlaybackRequest(
    val channel: Channel,
    /** O programa em catch-up; null em direto. */
    val catchup: Catchup?,
    /** Catch-up: o instante real em que o servidor começa o vídeo (ao minuto no Xtream, ao segundo no M3U); 0 em direto. */
    val archiveStartMs: Long,
    val candidates: List<StreamCandidate>,
    /**
     * Stalker: os links caducam; cada tentativa desde o início pede um novo ao portal (no catch-up, o da gravação do
     * programa, que pode começar noutro instante e pedir um salto: ver [FreshLinks]).
     */
    val freshLinks: (suspend () -> FreshLinks)? = null,
    /** Este é o canal da lista de reserva, a dar no lugar do da lista principal (ver [BackupOrigin]). */
    val backup: BackupOrigin? = null,
) {
    val live: Boolean get() = catchup == null

    /**
     * A fonte que este pedido abre, para o historial de fiabilidade (SourceHistory.key: a lista e o canal nela; no Modo
     * TV Pro, a fonte e não o canal da lista única); "" nos pedidos sem fonte (gravações).
     */
    var source: String = ""
        internal set

    /** A chave do canal que o ecrã mostra (o da lista principal, também quando dá o da reserva). */
    val shownKey: String get() = backup?.main?.channel?.key ?: channel.key

    /** O mesmo pedido, a dar no lugar de [origin]. */
    fun asBackup(origin: BackupOrigin) = PlaybackRequest(channel, catchup, archiveStartMs, candidates, freshLinks, origin).also { it.source = source }

    companion object {
        /**
         * O pedido para [channel] de [content]: o catch-up (Xtream e M3U com o URL feito aqui, Stalker com o link pedido
         * ao portal), o Stalker em direto (link pedido a cada tentativa) ou as tentativas pela ordem do formato
         * preferido. [correctionMin]: a correção da hora do catch-up (Definições → Guia).
         */
        fun of(
            content: PlaylistContent,
            channel: Channel,
            catchup: Catchup?,
            streamFormat: String?,
            stalker: StalkerLinks?,
            correctionMin: Int = 0,
        ): PlaybackRequest {
            // Modo TV Pro: a fonte é a que dá (a de `resolve`), não o canal da lista única.
            content.pro?.let { pro ->
                val (member, source) = pro.resolve(channel.key).firstOrNull() ?: return PlaybackRequest(channel, null, 0L, emptyList())
                android.util.Log.i("GoatTV", "Pro: ${channel.name} da lista ${member.playlist.name} (${source.name})")
                val shown = ProContent.asShown(source, channel)
                return build(member, shown, catchup?.let { if (it.channel.key == channel.key) it.copy(channel = shown) else it }, streamFormat, stalker, correctionMin)
                    .also { it.source = SourceHistory.key(member.playlist.id, source.key) }
            }
            return build(content, channel, catchup, streamFormat, stalker, correctionMin).also { it.source = SourceHistory.key(content.playlist.id, channel.key) }
        }

        private fun build(
            content: PlaylistContent,
            channel: Channel,
            catchup: Catchup?,
            streamFormat: String?,
            stalker: StalkerLinks?,
            correctionMin: Int,
        ): PlaybackRequest {
            val playlist = content.playlist
            // Uma gravação no disco: o ficheiro, a começar no ponto pedido (o ExoPlayer salta dentro dele).
            catchup?.recording?.let { file ->
                return PlaybackRequest(catchup.channel, catchup, catchup.startMs, emptyList(), freshLinks = {
                    FreshLinks(listOf(StreamCandidate(file, StreamFormat.TS)), archiveStartMs = catchup.startMs, seekMs = catchup.positionMs)
                })
            }
            if (catchup != null) {
                if (playlist.type.kind.linkAtPlayTime && stalker != null) {
                    // A gravação começa no início do programa do portal: até a resposta chegar, conta-se do pedido.
                    return PlaybackRequest(channel, catchup, catchup.startMs + catchup.positionMs, emptyList(), freshLinks = { stalker.archive(playlist, channel, catchup) })
                }
                val archive = catchupCandidates(playlist, catchup, content.account?.timezone, correctionMin)
                if (archive != null) return PlaybackRequest(channel, catchup, archive.startMs, archive.candidates)
            }
            if (playlist.type.kind.linkAtPlayTime && stalker != null) {
                return PlaybackRequest(channel, null, 0L, emptyList(), freshLinks = { FreshLinks(stalker.live(playlist, channel)) })
            }
            return PlaybackRequest(channel, null, 0L, streamCandidates(playlist, channel, streamFormat, content.account?.allowedFormats.orEmpty()))
        }
    }
}

/**
 * Um failover: o pedido para ele e o nome das duas listas (para o aviso). [sameList]: é outro canal da própria lista
 * principal (e [backupName] é então o nome dele).
 */
internal class BackupStream(
    val request: PlaybackRequest,
    val mainName: String,
    val backupName: String,
    val sameList: Boolean = false,
    /** A fonte tem um historial claramente mau (SourceHistory): não se abre primeiro por ela. */
    val bad: Boolean = false,
) {
    /** Como aparece no cartão de erro: "RTP 1 HD (BackupTV)", ou só o canal se for da própria lista. */
    val label: String get() = if (sameList) backupName else "${request.channel.name} ($backupName)"
}

/**
 * De onde veio um pedido da reserva: o da lista principal ([main], ao qual se volta), o erro com que ele falhou (null
 * quando se escolheu à mão, "experimentar agora") e o formato que estava a tentar.
 */
internal class BackupOrigin(
    val main: PlaybackRequest,
    val mainError: PlaybackException?,
    val mainFormat: String?,
    /** O que se está a dar. */
    val stream: BackupStream,
    /** Os failovers a tentar a seguir, se este também não abrir. */
    val rest: List<BackupStream> = emptyList(),
    /** Os que já falharam antes deste. */
    val tried: List<BackupStream> = emptyList(),
    /** Passou-se à outra versão sem a principal ter falhado (o historial dela era mau): sem aviso. */
    val quiet: Boolean = false,
) {
    val mainName: String get() = stream.mainName
    val backupName: String get() = stream.backupName

    /** Este failover é outro canal da própria lista (ver [BackupStream.sameList]). */
    val sameList: Boolean get() = stream.sameList

    /** Este, e os que já falharam, como aparecem no cartão de erro ([BackupStream.label]). */
    val label: String get() = stream.label
    val failed: List<String> get() = tried.map { it.label }

    /** Este é o [position].º dos [total] failovers (a cápsula "A tentar um failover"). */
    val position: Int get() = tried.size + 1
    val total: Int get() = tried.size + 1 + rest.size
}

/**
 * Os links pedidos ao abrir. No catch-up do Stalker, a gravação é a do programa inteiro: [archiveStartMs] é onde ela
 * começa e [seekMs] o salto até ao ponto pedido. Sem [candidates], o portal não tem gravação (erro de catch-up).
 */
internal class FreshLinks(val candidates: List<StreamCandidate>, val archiveStartMs: Long? = null, val seekMs: Long = 0L)

/** O que o player pede ao portal Stalker (os links caducam: pedem-se ao abrir). */
internal interface StalkerLinks {
    suspend fun live(playlist: Playlist, channel: Channel): List<StreamCandidate>

    /** A gravação de [catchup] no arquivo do portal. */
    suspend fun archive(playlist: Playlist, channel: Channel, catchup: Catchup): FreshLinks
}

/** Os do portal, pedidos por [stalker]. */
internal class PortalLinks(private val stalker: StalkerSource) : StalkerLinks {
    override suspend fun live(playlist: Playlist, channel: Channel) = stalker.candidates(playlist, channel)

    override suspend fun archive(playlist: Playlist, channel: Channel, catchup: Catchup): FreshLinks {
        val wanted = catchup.startMs + catchup.positionMs
        val recording = stalker.archive(playlist, channel, wanted, catchup.startMs, catchup.endMs) ?: return FreshLinks(emptyList())
        return FreshLinks(listOf(recording.candidate), archiveStartMs = recording.startMs, seekMs = (wanted - recording.startMs).coerceAtLeast(0))
    }
}

/** Não arrancou: o erro (explicado quando se percebe porquê) e se ainda vai tentar outra vez. */
internal data class PlaybackFailure(
    val error: PlaybackException,
    /** null enquanto se analisa (ou sempre, no segundo canal, que não explica). */
    val explained: ErrorInfo? = null,
    val analysing: Boolean = true,
    /** A tentativa que vem a seguir (1…[maxRetries]); 0 = não volta a tentar sozinho (OK tenta). */
    val retry: Int,
    val maxRetries: Int,
    val retrySeconds: Int,
    /** Quando é que a tentativa seguinte começa (no relógio do [ChannelPlayback]); 0 enquanto se analisa, ou se não há outra. */
    val retryAt: Long = 0L,
    /** Os failovers também não abriram este canal (os nomes, para o cartão os dizer). */
    val backupFailed: String? = null,
)

/** O que o [ChannelPlayback] pede à app. */
internal interface PlaybackHost {
    /** As definições atuais (lidas a cada tentativa: um User-Agent novo vale já na seguinte). */
    val prefs: Prefs
    val streamsDisabled: Boolean
    fun onFormatWorked(format: String)
    fun exitCatchup()
    fun seekCatchup(positionMs: Long)

    /** A língua da app (ISO 639-1): a do áudio em "Automático". */
    val appLanguage: String?

    /** Explica porque não arrancou (pode perguntar ao servidor); null = sem explicação. */
    suspend fun explain(error: PlaybackException, request: PlaybackRequest, format: String?): ErrorInfo?

    /** Quando começou o programa de [channel] que dá às [wallMs] (o anel da pausa guarda só esse). */
    fun programmeStartAt(channel: Channel, wallMs: Long): Long?

    /**
     * O endereço de [channel] cuja ligação é (ou vai ser já) de uma gravação: o player abre esse pelo anel (mesmo sem
     * a pausa do direto) e lê da gravação. null sem gravação nesse canal.
     */
    fun recordingUrl(channel: Channel): String? = null

    /**
     * Os failovers do canal de [request] (direto, da lista principal), pela ordem, com o pedido para abrir cada um;
     * vazia sem nenhum (sem reserva, sem o canal lá ou na dúvida, ou se a reserva não carregar). Pode descarregar a
     * lista da reserva.
     */
    suspend fun backupsFor(request: PlaybackRequest): List<BackupStream> = emptyList()

    /** Um failover começou a dar (o aviso "<lista> não responde. A dar da <reserva>.", ou o canal da própria lista). */
    fun onBackupPlaying(origin: BackupOrigin) = Unit

    /** A lista de [request] esteve em baixo há pouco (ver ProviderOutage): o canal vai logo à reserva. */
    fun providerDown(request: PlaybackRequest): Boolean = false

    /** [request] (direto, da lista principal) não abriu por [error]: se for da conta ou do servidor, a lista fica em baixo. */
    fun onMainFailed(request: PlaybackRequest, error: PlaybackException) = Unit

    /** Um canal em direto da lista principal deu: ela já não está em baixo. */
    fun onMainPlaying(request: PlaybackRequest) = Unit

    /**
     * A fonte de [request] (direto) tem um historial claramente mau (SourceHistory) e há outra versão do canal na
     * própria lista a dar no lugar dela: abre-se essa primeiro (a má fica para o fim, não de fora).
     */
    fun sourceUnreliable(request: PlaybackRequest): Boolean = false

    /** A fonte de [request] (direto) abriu ([ok]) ou não abriu. */
    fun onSourceOpened(request: PlaybackRequest, ok: Boolean) = Unit

    /** A ligação da fonte de [request] caiu depois de dar (ou o direto ficou preso). */
    fun onSourceDrop(request: PlaybackRequest) = Unit

    /** A pessoa viu [seconds] s da fonte de [request]. */
    fun onSourceWatched(request: PlaybackRequest, seconds: Long) = Unit

    /** Numa gravação ([recording] = o URI do ficheiro), ia em [positionMs]: para continuar daí da próxima vez. */
    fun onRecordingPosition(recording: String, positionMs: Long) = Unit

    /**
     * A faixa de [type] (C.TRACK_TYPE_AUDIO/TEXT) escolhida à mão no canal de [request] noutra vez, como o TrackMemory
     * a guarda ("" = nada; ver ChannelMemory). Ganha às línguas das definições.
     */
    fun rememberedTrack(request: PlaybackRequest, type: Int): String = ""

    /** A pessoa escolheu a faixa de [type] à mão: [memo] fica na memória do canal ("" limpa-a). */
    fun rememberTrack(request: PlaybackRequest, type: Int, memo: String) = Unit

    /** O canal de [request] abriu-se (a memória dele passa a ser a usada há menos tempo). */
    fun onChannelOpened(request: PlaybackRequest) = Unit
}

/** Como abrir uma tentativa (ver [loadStream]). */
internal data class OpenOptions(
    val nearLive: Boolean,
    val userAgent: String,
    /** Pelo anel da pausa do direto. */
    val ring: Boolean,
    val reconnectMs: Long,
    /** Onde começar dentro da stream (a gravação do Stalker no catch-up); 0 = o início. */
    val startMs: Long = 0L,
    /** O buffer automático (Prefs.Buffer.AUTO) num direto: aprende com a ligação (ver AdaptiveBuffer). */
    val adaptiveBuffer: Boolean = false,
    /** Sem ele, o nível fixo: quanto juntar depois de uma paragem antes de voltar a dar. */
    val bufferLevel: Int = AdaptiveBuffer.NORMAL,
)

/**
 * O player visto pelo [ChannelPlayback]: o GoatCore ([PlayerEngine]) ou, nos testes, um falso.
 * Os eventos dele chegam ao controlador pelos `on…` com o próprio motor (os de um motor antigo ignoram-se).
 */
internal interface StreamEngine {
    /** O player do Media3 (para a imagem, as faixas e as definições); null nos testes. */
    val player: Player?

    /** Pode abrir pelo anel da pausa do direto. */
    val supportsRing: Boolean
    val idle: Boolean
    val positionMs: Long

    /** Fecha a stream anterior e abre [candidate] (uma ligação de cada vez, ver [StreamGate]). */
    fun open(candidate: StreamCandidate, channel: Channel, options: OpenOptions)

    /** Atrás da janela do direto: volta ao ponto em direto. */
    fun restartAtLive()
    fun stop()

    /** Pára a stream (e larga a ligação) a meio de uma passagem de canais (ver [ChannelPlayback.tune]). */
    fun holdForZap() = stop()
    fun release()

    /** A leitura do anel acabou: true se continuou sozinho (fim de uma ligação, ou o ponto saiu do anel). */
    fun ringContinues(): Boolean

    /**
     * As faixas chegaram: escolhe as de [wish] (ver [TrackPick]). Devolve os tipos (C.TRACK_TYPE_AUDIO/TEXT) já
     * decididos.
     */
    fun chooseTracks(wish: TrackWish): Set<Int>

    /** De meio em meio segundo: o estado da pausa do direto. */
    fun tick(programmeStart: (Long) -> Long?)

    /** De segundo a segundo: a medição da ligação. */
    fun sampleNet()

    /** O motor dá os contadores para o [cc.slokker.itv.playback.FreezeWatch] (só o GoatCore). */
    val watchesFreeze: Boolean get() = false

    /** Os contadores agora (ver [FreezeSample]); null sem motor a dar. */
    fun freezeSample(): FreezeSample? = null
}

/** Os contadores do motor de um segundo, para o [cc.slokker.itv.playback.FreezeWatch.tick] (o mesmo nome em cada um). */
internal class FreezeSample(
    val videoFrames: Long,
    val videoPtsMs: Long,
    val audioFrames: Long,
    val bytes: Long,
    val samples: Long,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    /** A esconder uma falha de dados (ErrorConcealment): a imagem parada é de propósito. */
    val concealing: Boolean,
    /** Em pausa (o player não está para dar). */
    val paused: Boolean,
    val playlistStuckMs: Long,
    val playlistTargetMs: Long,
)

/** O que obriga a criar um player novo (o resto das definições lê-se a cada tentativa). */
internal data class PlayerBuild(
    val buffer: String,
    val decoder: String,
    val audioDecoder: String,
    val audioPassthrough: Boolean,
    val hdr: String,
    val deinterlace: String,
    val audioDelayMs: Int,
    val audioLevel: String,
    val audioDelayAuto: Boolean,
    val audioVoices: String,
    /**
     * Há ajustes da imagem (Definições → Imagem) fora do 0: o vídeo passa pela GPU, o que se decide ao abrir o canal.
     * Os valores em si mudam sem recriar o player (ver GoatCoreMediaPlayer.picture).
     */
    val picture: Boolean = false,
    /** Aumentar a imagem (Prefs.Upscale): só na imagem principal ("off" nas outras), decide-se ao criar o player. */
    val upscale: String = Prefs.Upscale.OFF,
    /** Cortar as barras pretas (Prefs.autoCrop): só na imagem principal, decide-se ao criar o player. */
    val autoCrop: Boolean = false,
) {
    /** As definições com que se cria o player ([buildPlayer] lê só estas). */
    fun applyTo(prefs: Prefs): Prefs = prefs.copy(
        buffer = buffer, decoder = decoder, audioDecoder = audioDecoder, audioPassthrough = audioPassthrough, hdr = hdr,
        deinterlace = deinterlace, audioDelayMs = audioDelayMs, audioLevel = audioLevel,
        audioDelayAuto = audioDelayAuto, audioVoices = audioVoices, upscale = upscale, autoCrop = autoCrop,
    )

    companion object {
        fun of(prefs: Prefs, passthrough: Boolean, picture: Boolean = false, upscale: String = Prefs.Upscale.OFF, autoCrop: Boolean = false) = PlayerBuild(
            prefs.buffer, prefs.decoder, prefs.audioDecoder, prefs.audioPassthrough && passthrough, prefs.hdr, prefs.deinterlace, prefs.audioDelayMs,
            prefs.audioLevel, prefs.audioDelayAuto, prefs.audioVoices, picture, upscale, autoCrop,
        )
    }
}
