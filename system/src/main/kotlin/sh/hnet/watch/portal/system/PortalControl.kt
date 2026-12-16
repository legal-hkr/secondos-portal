package sh.hnet.watch.portal.system

import android.net.CaptivePortal
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Android 11's system API the sign-in app needs (LOGIKA-3 §7), typed against the framework's headers: no reflection. The app holds MAINLINE_NETWORK_STACK (signature, platform key) for these.
 */
object PortalControl {
    /**
     * [network] with private DNS bypassed: a portal answers name lookups itself before sign-in, which a private DNS server (DNS over TLS) can't do yet. AOSP's CaptivePortalLogin binds to this copy too.
     */
    fun privateDnsBypassing(network: Network): Network = network.privateDnsBypassingCopy

    /**
     * Asks the network stack to probe the network again with its own URLs (NetworkMonitor); the answer comes as the network's VALIDATED capability. ConnectivityService ignores the call, without an exception, from an app without MAINLINE_NETWORK_STACK or NETWORK_STACK.
     */
    fun reevaluate(portal: CaptivePortal) {
        portal.reevaluateNetwork()
    }

    /** Tells the network stack to use the network as it is (AOSP's `WANTED_AS_IS`), for a portal whose address the app can't open (MAINLINE_NETWORK_STACK). */
    fun useAsIs(portal: CaptivePortal) {
        portal.useNetwork()
    }

    /**
     * The Wi-Fi network's SSID as Wi-Fi reports it (in quotes when it is UTF-8 text). ConnectivityService leaves it in the capabilities only for holders of NETWORK_SETTINGS or MAINLINE_NETWORK_STACK; null for other transports.
     */
    fun ssid(capabilities: NetworkCapabilities): String? = capabilities.ssid
}
