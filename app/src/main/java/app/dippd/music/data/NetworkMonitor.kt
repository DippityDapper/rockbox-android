package app.dippd.music.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NetworkMonitor(context: Context, private val scope: CoroutineScope, private val serverAnswers: suspend () -> Boolean) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val hasNetwork = MutableStateFlow(currentlyConnected())
    private val serverReachable = MutableStateFlow(true)

    val online: StateFlow<Boolean> = combine(hasNetwork, serverReachable) { net, server -> net && server }
        .stateIn(scope, SharingStarted.Eagerly, hasNetwork.value)

    init {
        runCatching {
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    hasNetwork.value = true
                    check()
                }

                override fun onLost(network: Network) {
                    hasNetwork.value = false
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val had = hasNetwork.value
                    hasNetwork.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    if (!had && hasNetwork.value) check()
                }
            })
        }
        scope.launch {
            while (true) {
                delay(if (serverReachable.value) 5 * 60_000L else 30_000L)
                check()
            }
        }
    }

    fun check() {
        scope.launch {
            if (!hasNetwork.value) return@launch
            serverReachable.value = serverAnswers()
        }
    }

    private fun currentlyConnected(): Boolean {
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
