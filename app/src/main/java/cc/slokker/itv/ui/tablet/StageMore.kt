package cc.slokker.itv.ui.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.mobile.label
import cc.slokker.itv.ui.mobile.rememberRowState
import cc.slokker.itv.ui.mobile.shownOptions
import cc.slokker.itv.ui.morph.After
import cc.slokker.itv.ui.morph.MorphItem
import cc.slokker.itv.ui.morph.MorphPage
import cc.slokker.itv.ui.morph.aspectPage
import cc.slokker.itv.ui.morph.channelAspect
import cc.slokker.itv.ui.morph.qualityPage
import cc.slokker.itv.ui.morph.sleepLeft
import cc.slokker.itv.ui.morph.sleepPage
import cc.slokker.itv.ui.player.PictureSaver
import cc.slokker.itv.ui.player.PlaybackSpeed
import cc.slokker.itv.ui.player.SideActions
import kotlinx.coroutines.launch

/** O que as linhas do "Mais" abrem fora dele. */
internal class MoreActions(
    val onOption: (PlayerOption) -> Unit,
    /** Juntar um canal (ou, no telemóvel, escolher o segundo); null: já há um botão para isso ao lado, e para os favoritos e a reserva também. */
    val onAddChannel: (() -> Unit)? = null,
    /** A qualidade e as fontes abrem-se na barra do leitor, que passa ela a ser as escolhas; null (longe dela): na mesma forma. */
    val onQuality: (() -> Unit)? = null,
    val onSources: (() -> Unit)? = null,
    /** O brilho e as cores, com a imagem ao lado. */
    val onPicture: (() -> Unit)? = null,
    /** Só onde não há outro botão para isso. */
    val onGuide: (() -> Unit)? = null,
    val onPip: (() -> Unit)? = null,
    /** Pedir o PIN para abrir este canal (só com um PIN definido). */
    val lock: Boolean = false,
)

/**
 * O "Mais" do leitor: o resto do que se pode fazer com o canal a dar, do mais usado para o menos (a primeira linha é a mais perto do botão).
 * [offLive]: fora do direto muda-se também a velocidade.
 */
@Composable
internal fun morePage(vm: AppViewModel, channel: Channel, playback: MobilePlayback, offLive: Boolean, actions: MoreActions, at: String?): MorphPage {
    val s = LocalStrings.current
    val qualities = qualityPage()
    when (at) {
        ASPECT -> return aspectPage(vm, channel)
        SLEEP -> return sleepPage(vm)
        QUALITY -> return qualities ?: MorphPage(s.hlsQuality, ItvIcons.Tune, emptyList(), s.noTracks)
    }
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val shown = shownOptions(vm, playback)
    val favorite = rememberRowState(vm).isFavorite(channel)
    val quality = qualities?.items?.firstOrNull { it.on }
    val aspect = SideActions.aspectName(channelAspect(vm, channel), s)
    val sleep = sleepLeft(vm)
    val more = LocalDesktop.current?.moreItems(vm, playback).orEmpty()
    val items = buildList {
        actions.onGuide?.let { add(MorphItem("guide", s.tvGuide, ItvIcons.Calendar, act = it)) }
        actions.onAddChannel?.let {
            add(
                MorphItem("favorite", if (favorite) s.removeFavorite else s.addFavorite, if (favorite) ItvIcons.Star else ItvIcons.StarOutline, tint = if (favorite) PhoneColors.FavoriteGold else Color.White) {
                    vm.toggleFavorite(channel)
                },
            )
            add(MorphItem("add", s.addChannel, TabletIcons.Tiles, act = it))
        }
        if (offLive) add(MorphItem("speed", s.playbackSpeed, ItvIcons.Replay, value = PlaybackSpeed.label(playback.speed, s), after = After.STAY) { playback.speed = PlaybackSpeed.next(playback.speed) })
        add(MorphItem("aspect", s.aspect, ItvIcons.Aspect, value = aspect, into = ASPECT))
        if (quality != null) {
            val open = actions.onQuality
            add(MorphItem(QUALITY, s.hlsQuality, ItvIcons.Tune, value = quality.title, into = QUALITY.takeIf { open == null }, after = After.THEN, act = open ?: {}))
        }
        if (!playback.radio) actions.onPicture?.let { add(MorphItem("picture", s.pictureSection, ItvIcons.Palette, after = After.THEN, act = it)) }
        if (PlayerOption.BACKUP in shown && actions.onAddChannel != null) {
            val sources = actions.onSources
            if (vm.proMode && sources != null) add(MorphItem("sources", s.proSources, ItvIcons.SwapPlaylist, after = After.THEN, act = sources))
            else add(MorphItem("backup", s.backupChannel, ItvIcons.SwapPlaylist) { actions.onOption(PlayerOption.BACKUP) })
        }
        add(MorphItem("sleep", s.sleepTimer, ItvIcons.Sleep, value = sleep, into = SLEEP))
        // Só nesta sessão (até a app fechar); para ficar sempre, nas Definições.
        if (PlayerOption.BACKGROUND in shown) add(
            MorphItem("background", s.backgroundAudio, ItvIcons.Headset, on = playback.backgroundAudio, after = After.STAY) { vm.setBackgroundAudioSession(!playback.backgroundAudio) },
        )
        for (option in listOf(PlayerOption.SEND_TV, PlayerOption.INFO, PlayerOption.TELETEXT, PlayerOption.TEST)) {
            if (option in shown) add(MorphItem(option.name, option.label(), option.icon) { actions.onOption(option) })
        }
        if (!playback.radio) {
            add(
                MorphItem("save", s.savePicture, ItvIcons.Camera) {
                    // (O menu fecha-se antes de ela estar guardada.)
                    vm.viewModelScope.launch { vm.showToast(if (PictureSaver.save(context, playback.view, playback.player, channel.name)) s.pictureSaved else s.pictureSaveFailed) }
                },
            )
        }
        actions.onPip?.let { add(MorphItem("pip", s.pictureInPicture, ItvIcons.Pip, act = it)) }
        addAll(more)
        // Este canal passa a pedir o PIN ao abrir. Tirar o bloqueio pede o PIN.
        if (actions.lock && prefs.pinHash != null) {
            val locked = vm.isChannelLockedSetting(channel)
            add(MorphItem("pin", s.lockChannel, ItvIcons.Lock, on = locked) { if (locked) vm.askToRemoveLock(channel) else vm.toggleChannelLock(channel) })
        }
    }
    return MorphPage(s.more, ItvIcons.More, items)
}

private const val ASPECT = "aspect"
private const val SLEEP = "sleep"
private const val QUALITY = "quality"
