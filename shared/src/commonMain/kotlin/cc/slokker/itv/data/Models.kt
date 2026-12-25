package cc.slokker.itv.data

// Os modelos que o núcleo partilhado lê e devolve (as listas M3U, o catch-up): os mesmos campos na Apple (GoatCore
// Models.swift), que os converte nos seus.

/** O grupo dos canais sem grupo (como o site). */
const val OTHERS_GROUP = "Outros"

data class Category(val id: String, val name: String)

/**
 * Um canal dentro de uma lista.
 *
 * [uid] é a posição na lista (única, usada como chave nas listas da UI); -1 num que não está nela ([listed]).
 * [key] é o `channelKey` sincronizado com a conta (favoritos, último canal).
 */
data class Channel(
    val uid: Int,
    val key: String,
    val num: Int,
    val name: String,
    val logo: String?,
    val categoryId: String,
    val streamId: String? = null,
    val url: String? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
    /** Id do canal no guia XMLTV (`tvg-id` / `epg_channel_id`). */
    val epgId: String? = null,
    /** Dias de catch-up que o servidor guarda deste canal (0 = sem catch-up). */
    val archiveDays: Int = 0,
    /**
     * M3U: como se pede o catch-up (ver M3uCatchup: default, append, shift, flussonic, flussonic-ts, xc); null nos
     * outros tipos, que têm a sua forma. Fica null nas listas guardadas antes desta versão (até se atualizarem).
     */
    val catchupType: String? = null,
    /** M3U: o modelo do URL do catch-up (`catchup-source`, do canal ou do `#EXTM3U`), nos tipos default e append. */
    val catchupSource: String? = null,
    /**
     * A lista diz que é rádio (M3U `radio="true"`, Xtream `radio_streams`; ver RadioRules): o ecrã da rádio aparece
     * logo, antes de o stream dizer as faixas. true ou null (null não vai para o ficheiro da lista guardada, que fica
     * igual nos canais de TV; e nas listas guardadas antes desta versão).
     */
    val radio: Boolean? = null,
    /**
     * M3U: cabeçalhos HTTP a mais que a lista pede para este canal (`#EXTHTTP`, `|Cookie=…` no fim do URL,
     * `inputstream.adaptive.stream_headers`), além do [userAgent] e do [referrer]. null = nenhum.
     */
    val headers: Map<String, String>? = null,
    /** M3U: o DRM do canal (`#KODIPROP:inputstream.adaptive.license_type`…), ou null se a lista não disser nada. */
    val drm: StreamDrm? = null,
) {
    /** Está na lista aberta: tem número, guia e favoritos. O de uma gravação de outra lista, ou de um canal que já não existe, não. */
    val listed: Boolean get() = uid >= 0
}

/**
 * O DRM de um canal, como a lista o diz (ver M3uStreamProps). [system]: [CLEARKEY], [WIDEVINE] ou [PLAYREADY].
 * [keys]: no ClearKey, as chaves dadas na lista (KID → chave, 32 hexadecimais em minúsculas cada); [licenseUrl]: o
 * servidor das licenças (ClearKey ou Widevine), com os [licenseHeaders] que a lista pede.
 */
data class StreamDrm(
    val system: String,
    val keys: Map<String, String>? = null,
    val licenseUrl: String? = null,
    val licenseHeaders: Map<String, String>? = null,
) {
    val isClearKey: Boolean get() = system == CLEARKEY

    companion object {
        const val CLEARKEY = "clearkey"
        const val WIDEVINE = "widevine"
        const val PLAYREADY = "playready"
    }
}

/** Uma forma de abrir um canal. O player tenta-as por ordem (fallback ts ⇄ m3u8). */
data class StreamCandidate(val url: String, val format: String) {
    /** Um stream aos segmentos (HLS ou DASH), lido pelo leitor de playlists em vez de numa ligação só. */
    val isHls: Boolean get() = format == StreamFormat.HLS || format == StreamFormat.DASH

    /** Uma gravação no disco (`file://`): não é uma ligação ao fornecedor. */
    val isLocal: Boolean get() = url.startsWith("file:")
}

/**
 * O que o guia diz de um programa além do título (XMLTV `desc`, `category`, `episode-num`, `icon`), tudo opcional.
 * Só os programas perto de agora o têm (ver EpgInfoRules): com centenas de canais, as descrições pesam.
 */
data class EpgInfo(
    /** A descrição (`desc`). Não se chama description: no Swift esse nome é do NSObject. */
    val summary: String? = null,
    val category: String? = null,
    /** Já escrito para mostrar: "S2 E5" (ou como o fornecedor o escreve). */
    val episode: String? = null,
    val image: String? = null,
)

data class EpgEntry(val title: String, val startMs: Long, val endMs: Long, val info: EpgInfo? = null) {
    fun progress(now: Long): Float =
        if (endMs <= startMs) 0f else ((now - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
}

/** Um ponto do índice do anel da pausa do direto: o tempo do vídeo (pelos PCR) e o byte onde começa. */
data class RingEntry(val mediaMs: Long, val offset: Long) {
    companion object {
        /** O índice tem um ponto a cada este tanto de vídeo. */
        const val STEP_MS = 500L
    }
}

object StreamFormat {
    const val TS = "ts"
    const val HLS = "m3u8"
    /** MPEG-DASH (.mpd): lido pelo mesmo leitor do HLS (ver DashManifest). */
    const val DASH = "mpd"
}
