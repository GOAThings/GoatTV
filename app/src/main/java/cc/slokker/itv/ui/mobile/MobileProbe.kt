package cc.slokker.itv.ui.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.playback.ListVerdict
import cc.slokker.itv.playback.StreamProbe
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.player.probeListVerdict

/** As linhas de "Testar esta lista": uma lista e um guia, cada um com a resposta, o tempo, o tamanho e a contagem. */
@Composable
internal fun ListTestRows(vm: AppViewModel) {
    val s = LocalStrings.current
    val st by vm.listProbe.state.collectAsStateWithLifecycle()
    if (st.running && st.rows.isEmpty()) Note(s.probeListTesting)
    if (st.portal) Note(s.probeListPortal)
    st.rows.forEach { row ->
        val count = if (row.guide) s.probeListProgrammes(row.count) else s.probeListChannels(row.count)
        MenuRow(
            "${if (row.guide) s.probeListGuide else s.probeListPlaylist} · ${s.probeListVerdict(row)}", row.host.ifEmpty { null },
            icon = if (row.verdict == ListVerdict.OK) ItvIcons.Check else ItvIcons.Warning,
            subtitle = if (row.status >= 0) listOfNotNull(s.probeSeconds(StreamProbe.seconds(row.ms)), StreamProbe.size(row.bytes), count.takeIf { row.verdict != ListVerdict.REFUSED }).joinToString(" · ") else null,
        ) {}
    }
    if (st.noGuide) Note(s.probeListNoGuide)
}
