package app.dippd.music.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.MotionDurationScale

object Motion : MotionDurationScale {
    @Volatile
    var enabled: Boolean = true

    override val scaleFactor: Float get() = if (enabled) 1f else 0f

    fun systemAllows(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
}
