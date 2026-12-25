package io.github.manuelrtsch.sidetrack.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.ignoreFailure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks whether the device currently has a usable network. Playback and catalog failures are
 * mapped to [ServiceFailure.Network] when this says there is no connection, so an abrupt signal
 * loss is not reported as an expired session.
 */
class NetworkMonitor(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(isCurrentlyOnline())
    val online: StateFlow<Boolean> = _online.asStateFlow()

    val isOnline: Boolean get() = _online.value

    init {
        ignoreFailure {
            connectivity?.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) = update()

                    override fun onLost(network: Network) = update()

                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities
                    ) = update()

                    override fun onUnavailable() {
                        _online.value = false
                        SidetrackDebug.log("network online=false")
                    }
                }
            )
        }
    }

    /**
     * A connectivity change is invisible in every other line: a stall right after "no PCM" reads as
     * the player's fault until the log says the network went away.
     */
    private fun update() {
        val online = isCurrentlyOnline()
        if (online == _online.value) return
        _online.value = online
        SidetrackDebug.log("network online=$online")
    }

    private fun isCurrentlyOnline(): Boolean {
        val manager = connectivity ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        // INTERNET only says the network offers a path; VALIDATED says Android actually reached
        // the internet through it. A Wi-Fi network that kept its link but lost DNS still reports
        // INTERNET, which made offline catalog failures read as "service isn't connected".
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
