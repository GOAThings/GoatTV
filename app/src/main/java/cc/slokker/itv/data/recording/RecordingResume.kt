package cc.slokker.itv.data.recording

import android.content.Context

/** Onde se ficou em cada gravação (o URI do ficheiro → ms desde o início dela). Só neste aparelho. */
class RecordingResume(context: Context) {
    private val prefs = context.getSharedPreferences("recording_resume", Context.MODE_PRIVATE)

    fun get(file: String): Long = prefs.getLong(file, 0L)

    fun set(file: String, positionMs: Long) = prefs.edit().putLong(file, positionMs).apply()

    fun clear(file: String) = prefs.edit().remove(file).apply()
}
