package app.dippd.music

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.ui.AppRoot
import app.dippd.music.ui.theme.AppTheme
import app.dippd.music.ui.theme.Motion
import app.dippd.rockbox.sdk.ui.LocalAnimationsEnabled

class MainActivity : ComponentActivity() {
    private val container get() = (application as MusicApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleShare(intent)
        container.player.connect()
        askForNotifications()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.updates.confirmPrompts.collect { prompt -> runCatching { startActivity(prompt) } }
            }
        }
        val recomposer = window.decorView.createLifecycleAwareWindowRecomposer(Motion, lifecycle)
        setContent(parent = recomposer) {
            val prefs by container.prefs.prefs.collectAsStateWithLifecycle()
            val animations = prefs.animations && systemAnimations
            SideEffect { Motion.enabled = animations }
            CompositionLocalProvider(LocalAnimationsEnabled provides animations) {
                AppTheme(prefs) {
                    AppRoot(container)
                }
            }
        }
    }

    private var systemAnimations by mutableStateOf(true)

    override fun onResume() {
        super.onResume()
        systemAnimations = Motion.systemAllows(this)
        container.updates.onAppResumed()
    }

    override fun onStart() {
        super.onStart()
        container.inForeground = true
        container.network.check()
    }

    override fun onStop() {
        container.inForeground = false
        super.onStop()
    }

    private val notificationPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}

    private fun askForNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val prefs = getSharedPreferences("once", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return
        prefs.edit().putBoolean("asked_notifications", true).apply()
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        container.updates.onReopened()
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        intent?.getStringExtra(app.dippd.music.updates.SelfUpdatedReceiver.EXTRA_UPDATED)?.let { version ->
            intent.removeExtra(app.dippd.music.updates.SelfUpdatedReceiver.EXTRA_UPDATED)
            container.plugins.emit(app.dippd.music.plugins.HostEvent.Message("${BuildConfig.APP_NAME} was updated to $version"))
        }
        if (intent?.getBooleanExtra(app.dippd.music.data.Notifications.EXTRA_OPEN_UPDATES, false) == true) {
            container.openUpdates.value = true
            return
        }
        if (intent?.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            container.player.playFromSearch(intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty())
            return
        }
        if (intent?.action != Intent.ACTION_SEND || intent.type?.startsWith("text/") != true) return

        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        container.sharedText.value = text
    }
}
