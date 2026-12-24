package androidx.lifecycle

import android.app.Application

/** Um ViewModel que conhece a app. */
open class AndroidViewModel(private val application: Application) : ViewModel() {
    @Suppress("UNCHECKED_CAST")
    fun <T : Application> getApplication(): T = application as T
}
