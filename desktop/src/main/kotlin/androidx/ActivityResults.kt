@file:JvmName("ActivityResultsKt")

package androidx.activity.compose

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

/** No Android, abre um ecrã do sistema e espera pela resposta (o da voz); no Windows não há nenhum. */
class ActivityLauncher internal constructor() {
    fun launch(intent: Intent) {}
}

@Composable
@Suppress("UNUSED_PARAMETER")
fun rememberLauncherForActivityResult(
    contract: ActivityResultContracts.StartActivityForResult,
    onResult: (ActivityResultContracts.Result) -> Unit,
): ActivityLauncher = ActivityLauncher()
