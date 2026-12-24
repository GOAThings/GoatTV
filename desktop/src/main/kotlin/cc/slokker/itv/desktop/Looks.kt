package cc.slokker.itv.desktop

import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.Prefs.DesktopColors
import cc.slokker.itv.ui.theme.Accent
import org.jetbrains.skiko.SystemTheme
import org.jetbrains.skiko.currentSystemTheme

/** Um conjunto de cores da app (ver [Looks]). */
@Immutable
internal data class Look(
    val background: Color,
    /** Folhas e janelas por cima da página, e os menus em balão. */
    val sheet: Color,
    val balloon: Color,
    /** O menu ao lado das páginas; transparente: o fundo é o mesmo. */
    val side: Color = Color.Transparent,
    val text: Color,
    /** O que está escrito na página do menu em que se está. */
    val selected: Color = text,
    val accent: Accent,
    /** O que está escrito por cima da cor de destaque. */
    val onAccent: Color = Color.White,
    /** O botão principal e a opção escolhida, e o que está escrito neles. */
    val solid: Color = Color.White,
    val onSolid: Color = Color(0xFF0B0C10),
    /** Por trás dos logótipos: escura também no claro, porque muitos são brancos. */
    val plate: Color,
    val card: Color = text.copy(alpha = 0.05f),
    /** Claro, com a escrita escura. */
    val light: Boolean = false,
    /** Por trás de tudo, de cima à esquerda para baixo à direita; null: a cor do fundo. */
    val wash: List<Color>? = null,
) {
    val dim: Color get() = text.copy(alpha = if (light) 0.72f else 0.70f)
    val faint: Color get() = text.copy(alpha = if (light) 0.54f else 0.48f)

    /** Uma camada translúcida da cor da escrita, já por cima do fundo. */
    fun over(alpha: Float): Color = text.copy(alpha = alpha).compositeOver(background)
}

/** O Windows está no modo claro (Definições → Personalização → Cores). */
internal fun isSystemLight(): Boolean = runCatching { currentSystemTheme == SystemTheme.LIGHT }.getOrDefault(false)

/**
 * As cores da app no Windows. Por omissão seguem o modo do Windows (preto no escuro, claro no claro); nas Definições → Aspeto
 * escolhe-se uma das seis (ver Prefs.desktopColors). Os ecrãs partilhados leem-nas pelos nomes de sempre (ItvColors,
 * TabletColors, PhoneColors), que aqui vêm de [now]: mudar de cores redesenha-os.
 */
internal object Looks {
    private const val KEY = "look"

    private val GOAT = Accent(Prefs.Accents.DEFAULT, Color(0xFF46B3F8), Color(0xFF7A93F8))

    val black = Look(background = Color(0xFF0B0C10), sheet = Color(0xFF16171C), balloon = Color(0xFF1C1D24), text = Color(0xFFF5F5F7), accent = GOAT, plate = Color(0xFF24272F))
    private val navy = Look(
        background = Color(0xFF0B1433), sheet = Color(0xFF121C3F), balloon = Color(0xFF18244C), text = Color(0xFFE6ECFF), accent = GOAT, plate = Color(0xFF1D2B58),
        selected = Color(0xFF8FD0FF), wash = listOf(Color(0xFF132352), Color(0xFF0B1433), Color(0xFF070C20)),
    )
    private val graphite = Look(
        background = Color(0xFF212227), sheet = Color(0xFF2A2B31), balloon = Color(0xFF313239), side = Color(0xFF17181C), text = Color(0xFFF5F5F7),
        accent = Accent("graphite", Color.White, Color(0xFFD5D8DF)), onAccent = Color(0xFF15161A), plate = Color(0xFF363841),
    )
    private val light = Look(
        background = Color(0xFFF2F3F6), sheet = Color.White, balloon = Color.White, side = Color.White, text = Color(0xFF14171F),
        selected = Color(0xFF1668D8), accent = Accent("light", Color(0xFF2F86F6), Color(0xFF5B6CF5)), solid = Color(0xFF14161C), onSolid = Color.White, plate = Color(0xFF20232B), card = Color.White, light = true,
    )
    private val warm = Look(
        background = Color(0xFF15110C), sheet = Color(0xFF221C14), balloon = Color(0xFF2A2319), text = Color(0xFFF8F0E4),
        selected = Color(0xFFFFC76B), accent = Accent("warm", Color(0xFFFFB648), Color(0xFFFF8A4C)), onAccent = Color(0xFF1A1206), solid = Color(0xFFFFC056), onSolid = Color(0xFF1A1206), plate = Color(0xFF2F271C),
    )

    /** As que os testes pediram (ver TestOptions); null: as das definições. */
    var asked: String? = null

    private var store: SharedPreferences? = null
    private var systemLight by mutableStateOf(false)

    /** A escolha, uma de [DesktopColors.IDS]. */
    var chosen by mutableStateOf(DesktopColors.SYSTEM)
        private set

    /** As do canal: vêm da imagem dele, e a [picture] fica desfocada por trás de tudo. */
    private var channel by mutableStateOf(black)
    var picture by mutableStateOf<ImageBitmap?>(null)
        private set

    val now: Look get() = of(chosen)

    /** A cor de destaque: a destas cores, se na conta não se escolheu outra. */
    fun accent(id: String): Accent = if (id == Prefs.Accents.DEFAULT) now.accent else Accent.byId(id)

    /** As da última vez, para a primeira imagem da janela: as definições da conta só chegam a seguir. */
    fun load(from: SharedPreferences) {
        store = from
        chosen = asked ?: from.getString(KEY, null)?.takeIf { it in DesktopColors.IDS } ?: DesktopColors.SYSTEM
        systemLight = isSystemLight()
    }

    /** As que estão nas definições. */
    fun use(id: String) {
        if (id == chosen || asked != null) return
        chosen = id
        store?.edit()?.putString(KEY, id)?.apply()
    }

    fun system(light: Boolean) {
        systemLight = light
    }

    /** Outra imagem do canal (ver ChannelLook); null: ainda não há. */
    fun channel(look: Look?, picture: ImageBitmap?) {
        channel = look ?: black
        this.picture = picture
    }

    /** As cores de uma das [DesktopColors.IDS]. */
    fun of(id: String): Look = when (id) {
        DesktopColors.SYSTEM -> if (systemLight) light else black
        DesktopColors.NAVY -> navy
        DesktopColors.GRAPHITE -> graphite
        DesktopColors.CHANNEL -> channel
        DesktopColors.LIGHT -> light
        DesktopColors.WARM -> warm
        else -> black
    }
}
