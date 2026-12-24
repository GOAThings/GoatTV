package androidx.activity.result.contract

import android.content.Intent

/** Ver [androidx.activity.compose.rememberLauncherForActivityResult]. */
object ActivityResultContracts {
    class StartActivityForResult

    class Result(val resultCode: Int, val data: Intent?)
}
