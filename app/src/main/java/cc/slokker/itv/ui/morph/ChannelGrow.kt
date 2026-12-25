package cc.slokker.itv.ui.morph

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.FavoriteLists
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.tablet.LocalDesktop
import kotlinx.coroutines.delay

/*
 * O que sai de um canal (filme 87): da linha dele, do nome dele num cartão ou da estrela dele, cresce uma forma preta com o que se pode fazer,
 * ou com as listas de favoritos.
 */

/** Um canal numa lista: onde está o que dele fica no cimo do menu, e como lá está escrito ([face]). */
@Stable
internal class ChannelSpot(val channel: Channel) {
    /** (Até [until], se for mais do que um pedaço da linha.) */
    var at: LayoutCoordinates? = null
    var until: LayoutCoordinates? = null
    var group: () -> String = { channel.categoryId }
    var face by mutableStateOf<@Composable () -> Unit>({})
}

/** Um menu só para todos os canais de uma lista: prepara-se para aquele em que se está, e sai de lá (ver [ChannelSpot]). [round]: os cantos do sítio. */
@Stable
internal abstract class SpotMenu(private val host: MorphHost, sizes: GrowSizes, round: Dp = 16.dp) {
    private var spot by mutableStateOf<ChannelSpot?>(null)
    private val anchor = MorphAnchor(round)
    private val menu = GrowMenu(anchor, sizes, { spot?.face?.invoke() }, GrowKind.ROW) { at -> spot?.let { page(it, at) } ?: MorphPage("", null, emptyList()) }

    /** As linhas do canal que está em [spot]; [at]: ver [GrowMenu.page]. */
    @Composable
    protected abstract fun page(spot: ChannelSpot, at: String?): MorphPage

    /** Está-se em [to]: o menu fica pronto a sair de lá. */
    fun near(to: ChannelSpot) {
        if (menu.alive || to.at == null) return
        anchor.at = to.at
        anchor.until = to.until
        spot = to
        host.keep(menu)
    }

    /** [from] já não está no ecrã. */
    fun leave(from: ChannelSpot) {
        if (spot === from) host.drop(menu)
    }

    fun open(from: ChannelSpot) {
        // (O de outro canal ainda a recolher-se sai da frente.)
        if (menu.alive && spot !== from) host.gone(menu)
        near(from)
        host.open(menu)
    }
}

/** O sítio de um canal, para o menu dele: fica pronto a sair daqui mal o rato, o foco ou o dedo cá chegam ([source]). */
@Composable
internal fun rememberChannelSpot(channel: Channel, menu: SpotMenu, source: InteractionSource, group: () -> String, face: @Composable () -> Unit): ChannelSpot {
    val spot = remember(channel) { ChannelSpot(channel) }
    spot.group = group
    spot.face = face
    val over by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    if (over || pressed || focused) LaunchedEffect(spot) {
        // (Passar por cima não conta.)
        delay(NEAR_MS)
        menu.near(spot)
    }
    DisposableEffect(spot) { onDispose { menu.leave(spot) } }
    return spot
}

/** Em que listas de favoritos está [channel]: cada toque põe-no numa ou tira-o dela, sem fechar. */
@Composable
internal fun favoritePage(vm: AppViewModel, channel: Channel): MorphPage {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val lists = remember(prefs) { vm.favoriteLists() }
    val main = remember(favorites, channel) { vm.isFavorite(channel) }
    return MorphPage(
        s.favoriteLists, ItvIcons.Star,
        listOf(MorphItem("main", s.favorites, on = main, after = After.STAY) { vm.toggleFavorite(channel, quiet = true) }) +
            lists.map { list -> MorphItem(list.id, list.name, on = channel.key in list.keys, after = After.STAY) { vm.toggleInFavoriteList(channel, list.id, quiet = true) } } +
            listOfNotNull(if (lists.size >= FavoriteLists.MAX_LISTS) null else MorphItem("new", s.favoriteListNew, ItvIcons.Add, after = After.STAY) { vm.addFavoriteList(channel, quiet = true) }),
    )
}

/** A página das listas de favoritos, dentro de outro menu. */
internal const val LISTS = "lists"

/** A linha dos favoritos num menu de [channel]: sem listas muda-os já; com elas, abre-as ([LISTS]). */
@Composable
internal fun favoriteItem(vm: AppViewModel, channel: Channel): MorphItem {
    val s = LocalStrings.current
    val lists = vm.prefs.collectAsStateWithLifecycle().value.favoriteListsOn
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val on = remember(favorites, channel) { vm.isFavorite(channel) }
    return MorphItem(
        "favorite", if (on && !lists) s.removeFavorite else s.addFavorite, if (on) ItvIcons.Star else ItvIcons.StarOutline, tint = if (on) PhoneColors.FavoriteGold else Color.White,
        into = LISTS.takeIf { lists },
    ) { vm.toggleFavorite(channel) }
}

/** A estrela de um canal: sem listas de favoritos muda-se já; com elas, saem dela. [button]: como ela é aqui; [face]: o que se vê dela na forma. */
@Composable
internal fun StarMenu(vm: AppViewModel, channel: Channel, sizes: GrowSizes = GrowSizes(), face: @Composable () -> Unit, button: @Composable (Modifier, onClick: () -> Unit) -> Unit) {
    if (!vm.prefs.collectAsStateWithLifecycle().value.favoriteListsOn) return button(Modifier) { vm.toggleFavorite(channel) }
    val morph = LocalMorph.current
    val anchor = remember { MorphAnchor() }
    val menu = rememberGrowMenu(anchor, sizes, GrowKind.ICON, face) { favoritePage(vm, channel) }
    button(Modifier.onPlaced { anchor.at = it }.focusRequester(anchor.focus)) { morph?.open(menu) }
}

/** Enquanto se mantém o dedo (ou o OK) num canal, uma linha [ink] corre à volta do logótipo dele; chegada ao fim, abre-se o menu. (Com um rato, não.) */
@Composable
internal fun Modifier.holdRing(source: InteractionSource, round: Dp, ink: Color = Color.White): Modifier {
    if (LocalDesktop.current != null) return this
    val pressed by source.collectIsPressedAsState()
    val whole = LocalViewConfiguration.current.longPressTimeoutMillis
    val run = remember { Animatable(0f) }
    val seen = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (!pressed) {
            if (seen.value > 0f) seen.animateTo(0f, tween(180))
            return@LaunchedEffect
        }
        run.snapTo(0f)
        delay(HOLD_AFTER)
        seen.snapTo(1f)
        run.animateTo(1f, tween((whole - HOLD_AFTER).toInt().coerceAtLeast(100), easing = LinearEasing))
    }
    val line = remember { Path() }
    val part = remember { Path() }
    val measure = remember { PathMeasure() }
    return drawWithContent {
        drawContent()
        if (seen.value <= 0f) return@drawWithContent
        val thick = 2.6.dp.toPx()
        val out = 2.dp.toPx()
        line.rewind()
        line.addRoundRect(RoundRect(-out, -out, size.width + out, size.height + out, CornerRadius(round.toPx() + out)))
        measure.setPath(line, forceClosed = true)
        part.rewind()
        measure.getSegment(0f, measure.length * run.value, part, startWithMoveTo = true)
        drawPath(part, ink, alpha = seen.value, style = Stroke(thick, cap = StrokeCap.Round))
    }
}

/** Quanto tempo se está num canal até o menu dele se preparar. */
private const val NEAR_MS = 60L

/** Um toque não chega a mostrar a linha. */
private const val HOLD_AFTER = 110L
