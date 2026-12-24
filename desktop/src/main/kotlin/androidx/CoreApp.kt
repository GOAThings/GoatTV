package androidx.core.content

import android.content.Context
import android.content.pm.PackageManager

/** As autorizações do Android: no Windows a app tem as de quem a abriu. */
object ContextCompat {
    @JvmStatic
    fun checkSelfPermission(context: Context, permission: String): Int = PackageManager.PERMISSION_GRANTED
}
