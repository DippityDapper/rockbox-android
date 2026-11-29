package app.dippd.rockbox.quarry

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class OpenInRockbox : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val candidates = listOf("app.dippd.music", "app.dippd.music.debug")
        val launch = candidates.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
