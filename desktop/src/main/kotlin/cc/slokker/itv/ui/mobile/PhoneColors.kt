package cc.slokker.itv.ui.mobile

import androidx.compose.ui.graphics.Color
import cc.slokker.itv.desktop.Looks

/** As cores das páginas que também são do telemóvel, as que se escolheram (ver [Looks]). No Android são sempre as mesmas. */
internal object PhoneColors {
    private val ink: Color get() = Looks.now.text
    val Sheet: Color get() = Looks.now.sheet
    val UpdateSheet: Color get() = Looks.now.sheet
    val Reminder: Color get() = Looks.now.balloon
    val MiniPlayer: Color get() = Looks.now.balloon
    val TabBar: Color get() = Looks.now.side
    val HeroTop: Color get() = Looks.now.over(0.10f)
    val HeroBottom: Color get() = Looks.now.over(0.04f)
    val PlaylistCardBottom: Color get() = Looks.now.over(0.05f)
    val FavoriteGold: Color get() = if (Looks.now.light) Color(0xFFE0A21B) else Color(0xFFF5C04A)
    val LiveRed = Color(0xFFE53935)
    val Card: Color get() = if (Looks.now.light) ink.copy(alpha = 0.06f) else ink.copy(alpha = 0.08f)
    val Tile: Color get() = ink.copy(alpha = 0.06f)
    val Section: Color get() = if (Looks.now.light) Color.White else ink.copy(alpha = 0.05f)
    val RowLine: Color get() = ink.copy(alpha = 0.08f)
    val ProgressTrack: Color get() = ink.copy(alpha = 0.10f)
    val ProgressDim: Color get() = ink.copy(alpha = 0.38f)
    /** Os botões redondos por cima do vídeo: brancos em todas. */
    val HudButton = Color.White.copy(alpha = 0.14f)
    val Scrim = Color.Black.copy(alpha = 0.5f)
    const val SELECTED_ALPHA = 0.13f
}
