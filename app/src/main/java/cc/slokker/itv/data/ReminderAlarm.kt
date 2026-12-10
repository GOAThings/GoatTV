package cc.slokker.itv.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import cc.slokker.itv.ItvApp
import cc.slokker.itv.MainActivity
import cc.slokker.itv.R
import cc.slokker.itv.recording.RecordingAlarm
import cc.slokker.itv.ui.i18n.I18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap

/**
 * Lembretes com a app fechada, no telemóvel: um alarme para o próximo (1 min antes, como o cartão na app) e, à hora,
 * uma notificação que abre o canal. Na TV não: lá o lembrete aparece com a app aberta. Com a app à frente também não:
 * o cartão do lembrete já aparece nela.
 */
object ReminderAlarm {
    private const val TAG = "Reminders"
    private const val CHANNEL = "reminders"
    private const val STORE = "reminders"
    private const val NOTIFIED = "notified"
    private const val LOGO_PX = 256
    private const val TILE_COLOR = 0xFF10131C.toInt()
    private const val LOGO_WAIT_MS = 4_000L

    /** A app está à frente (o MainActivity diz): o cartão na app chega, sem notificação. */
    @Volatile
    var appVisible = false

    private fun applies(context: Context) = !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    /** O alarme para o próximo lembrete de [reminders], ou nenhum. Chama-se sempre que a lista muda. */
    fun arm(context: Context, reminders: List<Reminder>, now: Long = System.currentTimeMillis()) {
        if (!applies(context)) return
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context, 1, Intent(context, ReminderAlarmReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val at = ReminderTimes.nextAlarm(reminders, now)
        if (at == null) {
            am.cancel(intent)
            return
        }
        try {
            if (RecordingAlarm.canBeExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Alarme exato recusado", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    /** Lê os lembretes guardados e põe o alarme (ao arrancar o aparelho, ou depois de uma atualização). */
    fun rearm(context: Context) {
        if (!applies(context)) return
        val app = context.applicationContext as? ItvApp ?: return
        CoroutineScope(Dispatchers.IO).launch { runCatching { arm(app, app.container.cache.loadReminders()) } }
    }

    /** O alarme tocou: avisa dos lembretes à hora (cada um uma vez) e põe o alarme do seguinte. */
    suspend fun fire(context: Context, reminders: List<Reminder>, now: Long = System.currentTimeMillis()) {
        val store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        val notified = store.getStringSet(NOTIFIED, emptySet()).orEmpty()
        val due = ReminderTimes.dueNow(reminders, now).filter { ReminderTimes.id(it) !in notified }
        if (!appVisible) due.forEach { notify(context, it) }
        // Só ficam os que ainda podem tocar: os outros já passaram.
        val keep = reminders.map(ReminderTimes::id).toSet()
        store.edit().putStringSet(NOTIFIED, (notified intersect keep) + due.map(ReminderTimes::id)).apply()
        arm(context, reminders, now)
    }

    /** O logótipo numa placa escura: muitos são brancos sobre transparente e sumiam no fundo claro das notificações. */
    private fun logoTile(logo: Bitmap): Bitmap {
        val side = LOGO_PX.toFloat()
        val tile = Bitmap.createBitmap(LOGO_PX, LOGO_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tile)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = TILE_COLOR
        canvas.drawRoundRect(0f, 0f, side, side, side * 0.18f, side * 0.18f, paint)
        val room = side * 0.72f
        val scale = minOf(room / logo.width, room / logo.height)
        val w = logo.width * scale
        val h = logo.height * scale
        canvas.drawBitmap(logo, null, RectF((side - w) / 2, (side - h) / 2, (side + w) / 2, (side + h) / 2), paint)
        return tile
    }

    private suspend fun notify(context: Context, reminder: Reminder) {
        val s = I18n.s
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, s.tvGuide, NotificationManager.IMPORTANCE_HIGH))
        }
        // O mesmo link das entradas do ecrã inicial: abre a app nesse canal.
        val link = Uri.Builder().scheme(HomeScreen.SCHEME).authority("play")
            .appendQueryParameter("playlist", reminder.playlistId)
            .appendQueryParameter("channel", reminder.channelKey)
            .build()
        val id = ReminderTimes.id(reminder).hashCode()
        val open = PendingIntent.getActivity(
            context, id, Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // O logótipo do canal ao lado do texto (sem ele, ou se demorar, a notificação sai na mesma).
        val logo = reminder.logo?.let { url ->
            withTimeoutOrNull(LOGO_WAIT_MS) {
                runCatching {
                    val request = ImageRequest.Builder(context).data(url).size(LOGO_PX).allowHardware(false).build()
                    (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
                }.getOrNull()
            }
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setLargeIcon(logo?.let { runCatching { logoTile(it) }.getOrNull() })
            .addAction(0, s.watch, open)
            .setContentTitle(reminder.title)
            .setContentText("${s.startingNow} · ${reminder.channelName}")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            // Passado o programa, já não serve.
            .setTimeoutAfter(ReminderTimes.GRACE_MS)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(CHANNEL, id, notification)
        } catch (e: SecurityException) {
            // Sem autorização das notificações (Android 13+): fica o cartão quando se abrir a app.
            Log.i(TAG, "Sem autorização para notificar")
        }
    }
}

/** As horas dos lembretes (sem Android, para os testes). */
object ReminderTimes {
    /** O cartão na app aparece 1 min antes; a notificação também. */
    const val AHEAD_MS = 60_000L
    const val GRACE_MS = 10 * 60_000L

    fun id(reminder: Reminder) = "${reminder.playlistId}:${reminder.channelKey}:${reminder.startMs}"

    /** Quando tocar a seguir: 1 min antes do primeiro lembrete que ainda está para vir. null se não há. */
    fun nextAlarm(reminders: List<Reminder>, now: Long): Long? =
        reminders.asSequence().map { it.startMs - AHEAD_MS }.filter { it > now }.minOrNull()

    /** Os que estão à hora agora: começam dentro de 1 min (com folga para o alarme chegar um pouco cedo) ou há pouco. */
    fun dueNow(reminders: List<Reminder>, now: Long): List<Reminder> =
        reminders.filter { it.startMs - AHEAD_MS <= now + 5_000L && it.startMs > now - GRACE_MS }
}

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? ItvApp ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                ReminderAlarm.fire(app, app.container.cache.loadReminders())
            } finally {
                pending.finish()
            }
        }
    }
}
