package cc.slokker.itv.ui.mobile

import androidx.compose.ui.graphics.Color
import cc.slokker.itv.ui.theme.Looks

/**
 * As cores do telemóvel (os brancos translúcidos são por cima do fundo escuro). As páginas dele que também são dos computadores e
 * dos tablets usam lá as que se escolheram (ver [Looks]).
 */
internal object PhoneColors {
    private val ink: Color get() = Looks.now.text
    private val light: Boolean get() = Looks.now.light

    private val SHEET = Color(0xFF14161E)
    private val UPDATE_SHEET = Color(0xFF151821)
    private val REMINDER = Color(0xFF20232E)
    private val MINI_PLAYER = Color(0xFF1A1E2A)
    private val TAB_BAR = Color(0xFF0C0E13)
    private val HERO_TOP = Color(0xFF1D2236)
    private val HERO_BOTTOM = Color(0xFF0E1018)
    private val PLAYLIST_CARD_BOTTOM = Color(0xFF12151D)
    private val GOLD = Color(0xFFF5C04A)
    private val GOLD_ON_LIGHT = Color(0xFFE0A21B)

    /** Folhas que sobem de baixo (guia do canal, áudio/legendas/temporizador) e a janela do PIN. */
    val Sheet: Color get() = if (Looks.on) Looks.now.sheet else SHEET
    /** A folha da versão nova. */
    val UpdateSheet: Color get() = if (Looks.on) Looks.now.sheet else UPDATE_SHEET
    /** O aviso de um lembrete, no topo. */
    val Reminder: Color get() = if (Looks.on) Looks.now.balloon else REMINDER
    /** O mini-leitor por cima dos separadores. */
    val MiniPlayer: Color get() = if (Looks.on) Looks.now.balloon else MINI_PLAYER
    /** A barra dos separadores. */
    val TabBar: Color get() = if (Looks.on) Looks.now.sheet else TAB_BAR
    /** O gradiente dos cartões em destaque: "Continuar" no início e a lista em uso nas Definições. */
    val HeroTop: Color get() = if (Looks.on) Looks.now.over(0.10f) else HERO_TOP
    val HeroBottom: Color get() = if (Looks.on) Looks.now.over(0.04f) else HERO_BOTTOM
    val PlaylistCardBottom: Color get() = if (Looks.on) Looks.now.over(0.05f) else PLAYLIST_CARD_BOTTOM
    val FavoriteGold: Color get() = if (Looks.on && light) GOLD_ON_LIGHT else GOLD
    /** O ponto do "Em direto". */
    val LiveRed = Color(0xFFE53935)

    /** Fundo de cartões, campos e botões em pílula. */
    val Card: Color get() = if (Looks.on) ink.copy(alpha = if (light) 0.06f else 0.08f) else Color.White.copy(alpha = 0.08f)
    /** Fundo dos mosaicos (grupos, favoritos) e do botão de procurar. */
    val Tile: Color get() = if (Looks.on) ink.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.06f)
    /** O cartão de uma secção das Definições. */
    val Section: Color get() = if (!Looks.on) Color.White.copy(alpha = 0.05f) else if (light) Color.White else ink.copy(alpha = 0.05f)
    /** O traço entre as linhas de uma secção. */
    val RowLine: Color get() = if (Looks.on) ink.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.08f)
    /** O fundo de uma barra de progresso fina, e a parte já vista quando o canal não é o que está a dar. */
    val ProgressTrack: Color get() = if (Looks.on) ink.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.08f)
    val ProgressDim: Color get() = if (Looks.on) ink.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.34f)
    /** Os botões redondos por cima do vídeo. */
    val HudButton = Color.White.copy(alpha = 0.14f)
    /** O escuro por trás de uma folha aberta. */
    val Scrim = Color.Black.copy(alpha = 0.5f)
    /** A cor de destaque por trás do canal (ou grupo) que está a dar. */
    const val SELECTED_ALPHA = 0.13f
}
