package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

// O desenho do telemóvel tem cores e formas próprias, separadas das da TV (ItvColors/ItvShapes, que a Apple TV
// espelha): mudar uma não mexe na outra. Os valores são os que os ecrãs já usavam, agora com nome.

/** As formas do telemóvel. */
internal object PhoneShapes {
    /** Cartões grandes: escolhas do início, o aviso de lembrete, o PIN, o botão Gravar. */
    val Card = RoundedCornerShape(18.dp)
    /** Linhas de lista, pílulas de grupos e o "A seguir". */
    val List = RoundedCornerShape(12.dp)
    val Section = RoundedCornerShape(16.dp)
    val Field = RoundedCornerShape(14.dp)
    val Tile = RoundedCornerShape(16.dp)
    val Hero = RoundedCornerShape(20.dp)
    val MiniPlayer = RoundedCornerShape(16.dp)
    /** O topo das folhas que sobem de baixo. */
    val Sheet = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
}
