package cc.slokker.itv.data

import android.os.SystemClock

/**
 * Uma lista que ainda está a chegar. Há fornecedores que demoram vinte segundos a dar dezenas de milhares de canais, e os
 * primeiros chegam ao fim de um: quem a pediu pode abri-la logo com esses ([open], uma vez só) e trocá-la pela lista toda
 * quando ela chegar. [wanted]: o canal que já tem de lá estar (o último que se viu); null = qualquer um serve. [progress]:
 * quantos já chegaram, enquanto não se abre.
 */
class EarlyList(
    private val wanted: String?,
    private val progress: (Int) -> Unit = {},
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val open: (PlaylistContent) -> Unit,
) {
    private val started = now()
    private var found = wanted == null
    private var looked = 0
    private var opened = false

    /**
     * Chegaram mais: [channels] são todos até agora, e [build] monta a lista com uma cópia deles, que a leitura continua a
     * juntar canais aos mesmos (null: ainda falta saber dos grupos ou da conta).
     */
    fun arrived(channels: List<Channel>, build: () -> PlaylistContent?) {
        if (opened) return
        progress(channels.size)
        while (!found && looked < channels.size) if (channels[looked++].key == wanted) found = true
        // Uma lista que chega depressa abre-se de uma vez, já inteira.
        if (!found || channels.size < ENOUGH || now() - started < PATIENCE_MS) return
        val list = build() ?: return
        opened = true
        open(list)
    }

    private companion object {
        const val ENOUGH = 300
        const val PATIENCE_MS = 1_200L
    }
}
