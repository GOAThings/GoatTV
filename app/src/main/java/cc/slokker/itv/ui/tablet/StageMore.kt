package cc.slokker.itv.ui.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.CastIcon
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.PhoneColors
import cc.slokker.itv.ui.mobile.PlayerOption
import cc.slokker.itv.ui.mobile.label
import cc.slokker.itv.ui.mobile.sendPage
import cc.slokker.itv.ui.mobile.shownOptions
import cc.slokker.itv.ui.morph.After
import cc.slokker.itv.ui.morph.ChannelPages
import cc.slokker.itv.ui.morph.LISTS
import cc.slokker.itv.ui.morph.MorphItem
import cc.slokker.itv.ui.morph.MorphPage
import cc.slokker.itv.ui.morph.aspectPage
import cc.slokker.itv.ui.morph.channelAspect
import cc.slokker.itv.ui.morph.favoriteItem
import cc.slokker.itv.ui.morph.favoritePage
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
    /** Juntar um canal (ou, no telemóvel, escolher o segundo: [addTitle]); null: já há um botão para isso ao lado, e para os favoritos e a reserva também. */
    val add: ChannelPages? = null,
    val addTitle: String? = null,
    /** Gravar, onde a barra não tem lugar para isso. */
    val record: Boolean = false,
    /** A qualidade e as fontes abrem-se na barra do leitor, que passa ela a ser as escolhas; null (longe dela): na mesma forma. */
    val onQuality: (() -> Unit)? = null,
    val onSources: (() -> Unit)? = null,
    /** O brilho e as cores, com a imagem ao lado. */
    val onPicture: (() -> Unit)? = null,
    /** Só onde não há outro botão para isso. A dar na TV ([onSent]), o canal sai daqui. */
    val onSent: (() -> Unit)? = null,
    val onGuide: (() -> Unit)? = null,
    val onPip: (() -> Unit)? = null,
    /** Pedir o PIN para abrir este canal (só com um PIN definido). */
    val lock: Boolean = false,
)

/**
 * O "Mais" do leitor: o resto do que se pode fazer com o canal a dar, do mais usado para o menos (a primeira linha é a mais perto do botão).
 * [offLive]: fora do direto muda-se também a velocidade. A estrela e o cadeado são do canal que se diz que está a dar (o de uma gravação).
 */
@Composable
internal fun morePage(vm: AppViewModel, channel: Channel, playback: MobilePlayback, offLive: Boolean, actions: MoreActions, at: String?): MorphPage {
    val s = LocalStrings.current
    val qualities = qualityPage()
    val addIcon = if (actions.addTitle == null) TabletIcons.Tiles else ItvIcons.Split
    if (at != null) actions.add?.page(at, actions.addTitle ?: s.addChannel, addIcon)?.let { return it }
    val said = playback.shown.channel
    when (at) {
        ASPECT -> return aspectPage(vm, channel)
        SLEEP -> return sleepPage(vm)
        QUALITY -> return qualities ?: MorphPage(s.hlsQuality, ItvIcons.Tune, emptyList(), s.noTracks)
        LISTS -> return favoritePage(vm, said)
        SEND -> return sendPage(vm) { actions.onSent?.invoke() }
    }
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val shown = shownOptions(vm, playback)
    val favorite = favoriteItem(vm, said)
    val quality = qualities?.items?.firstOrNull { it.on }
    val aspect = SideActions.aspectName(channelAspect(vm, channel), s)
    val sleep = sleepLeft(vm)
    val ts = playback.timeshift
    val recording = actions.record && vm.activeRecordings.collectAsStateWithLifecycle().value.isNotEmpty() && vm.recordingOf(channel) != null
    val more = LocalDesktop.current?.moreItems(vm, playback).orEmpty()
    val items = buildList {
        actions.onGuide?.let { add(MorphItem("guide", s.tvGuide, ItvIcons.Calendar, act = it)) }
        if (recording) add(MorphItem("record", s.stopRecording, ItvIcons.Stop, tint = PhoneColors.LiveRed) { vm.stopRecording(channel) })
        else if (actions.record && !offLive && ts.available) add(MorphItem("record", s.record, ItvIcons.RecordSeries) { vm.recordNow(channel, ts.feed) })
        actions.add?.let {
            if (said.listed) add(favorite)
            add(MorphItem("add", actions.addTitle ?: s.addChannel, addIcon, into = it.root))
        }
        if (offLive) add(MorphItem("speed", s.playbackSpeed, ItvIcons.Replay, value = PlaybackSpeed.label(playback.speed, s), after = After.STAY) { playback.speed = PlaybackSpeed.next(playback.speed) })
        add(MorphItem("aspect", s.aspect, ItvIcons.Aspect, value = aspect, into = ASPECT))
        if (quality != null) {
            val open = actions.onQuality
            add(MorphItem(QUALITY, s.hlsQuality, ItvIcons.Tune, value = quality.title, into = QUALITY.takeIf { open == null }, after = After.THEN, act = open ?: {}))
        }
        if (!playback.radio) actions.onPicture?.let { add(MorphItem("picture", s.pictureSection, ItvIcons.Palette, after = After.THEN, act = it)) }
        if (PlayerOption.BACKUP in shown && actions.add != null) {
            val sources = actions.onSources
            if (vm.proMode && sources != null) add(MorphItem("sources", s.proSources, ItvIcons.SwapPlaylist, after = After.THEN, act = sources))
            else add(MorphItem("backup", s.backupChannel, ItvIcons.SwapPlaylist) { actions.onOption(PlayerOption.BACKUP) })
        }
        add(MorphItem("sleep", s.sleepTimer, ItvIcons.Sleep, value = sleep, into = SLEEP))
        // Só nesta sessão (até a app fechar); para ficar sempre, nas Definições.
        if (PlayerOption.BACKGROUND in shown) add(
            MorphItem("background", s.backgroundAudio, ItvIcons.Headset, on = playback.backgroundAudio, after = After.STAY) { vm.setBackgroundAudioSession(!playback.backgroundAudio) },
        )
        if (PlayerOption.SEND_TV in shown && actions.onSent != null) add(MorphItem("send", s.sendToTv, CastIcon, into = SEND))
        for (option in listOf(PlayerOption.INFO, PlayerOption.TELETEXT, PlayerOption.TEST)) {
            if (option in shown) add(MorphItem(option.name, option.label(), option.icon) { actions.onOption(option) })
        }
        if (!playback.radio) {
            add(
                MorphItem("save", s.savePicture, ItvIcons.Camera) {
                    // (O menu fecha-se antes de ela estar guardada.)
                    vm.viewModelScope.launch { vm.showToast(if (PictureSaver.save(context, playback.view, playback.player, said.name)) s.pictureSaved else s.pictureSaveFailed) }
                },
            )
        }
        actions.onPip?.let { add(MorphItem("pip", s.pictureInPicture, ItvIcons.Pip, act = it)) }
        addAll(more)
        // Este canal passa a pedir o PIN ao abrir. Tirar o bloqueio pede o PIN.
        if (actions.lock && prefs.pinHash != null && said.listed) {
            val locked = vm.isChannelLockedSetting(said)
            add(MorphItem("pin", s.lockChannel, ItvIcons.Lock, on = locked, after = After.THEN) { if (locked) vm.askToRemoveLock(said) else vm.toggleChannelLock(said) })
        }
    }
    return MorphPage(s.more, ItvIcons.More, items)
}

/** A página de juntar um canal, no "Mais". */
internal const val ADD = "add"
private const val ASPECT = "aspect"
private const val SLEEP = "sleep"
private const val QUALITY = "quality"
private const val SEND = "send"
