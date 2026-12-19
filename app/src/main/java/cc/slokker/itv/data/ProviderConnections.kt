package cc.slokker.itv.data

/** Uma abertura prevista ou já em uso. Só se identifica o anel quando há partilha. */
internal data class ProviderConnection(val playlist: Playlist, val limit: Int?, val ringUrl: String? = null)

internal fun Playlist.hasProviderRoom(limit: Int?, open: List<ProviderConnection>): Boolean {
    val sameAccount = open.filter { it.playlist.sharesConnectionsWith(this) }
    val knownLimit = if (type.kind.singleConnection) 1 else {
        (sequenceOf(limit) + sameAccount.asSequence().map { it.limit })
            .filterNotNull().filter { it > 0 }.minOrNull()
    }
    if (knownLimit == null) return true
    val rings = sameAccount.mapNotNull { it.ringUrl }.toSet()
    return sameAccount.count { it.ringUrl == null } + rings.size < knownLimit
}
