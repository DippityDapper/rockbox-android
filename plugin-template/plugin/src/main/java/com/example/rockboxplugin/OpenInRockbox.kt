package com.example.rockboxplugin

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class OpenInRockbox : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launch = listOf("app.dippd.music", "app.dippd.music.debug")
            .firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
