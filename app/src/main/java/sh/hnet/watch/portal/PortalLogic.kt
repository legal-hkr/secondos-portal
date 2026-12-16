package sh.hnet.watch.portal

import java.net.MalformedURLException
import java.net.URL
import kotlin.math.max
import kotlin.math.sqrt

/** The schemes the sign-in page may use; anything else (tel:, intent:, file:, javascript:) would leave the page or reach outside the network. */
private val webSchemes = setOf("http", "https")

/** True for a scheme the WebView may navigate its page to. */
fun isWebScheme(scheme: String?): Boolean = scheme != null && scheme.lowercase() in webSchemes

/**
 * The sign-in page to open from the network stack's `EXTRA_CAPTIVE_PORTAL_URL`: an http(s) URL with a host, parsed as leniently as NetworkMonitor parses the access point's redirect (`java.net.URL`: real portals send `_` in host names, `|` in queries – review), else null. AOSP's fallback to Google's probe URL is not copied (D27).
 */
fun portalUrl(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val url = try {
        URL(raw.trim())
    } catch (_: MalformedURLException) {
        return null
    }
    if (!isWebScheme(url.protocol) || url.host.isNullOrBlank()) return null
    return url.toString()
}

/** The name Wi-Fi reports when it doesn't know the SSID (`WifiManager.UNKNOWN_SSID`). */
private const val UNKNOWN_SSID = "<unknown ssid>"

/**
 * The network's name to show from Wi-Fi's SSID: UTF-8 names come in quotes, which go; an unknown or empty one gives null (the app's name is shown instead).
 */
fun networkLabel(ssid: String?): String? {
    if (ssid == null || ssid == UNKNOWN_SSID) return null
    val name = if (ssid.length >= 2 && ssid.startsWith('"') && ssid.endsWith('"')) ssid.substring(1, ssid.length - 1) else ssid
    return name.takeIf { it.isNotBlank() }
}

/** Why the sign-in page isn't shown. */
enum class Failure {
    /** The main page's certificate was refused (not proceeded, as AOSP). */
    CERTIFICATE,

    /** The main page didn't load (name lookup, connection, timeout). */
    UNREACHABLE,
}

/** What Back (the swipe or the back key) does. */
enum class BackAction {
    /** Back from the error to the page shown before it. */
    DISMISS_ERROR,

    /** Back in the page's history. */
    GO_BACK,

    /** Close without an answer to the network stack (owner's D26 A, as AOSP): the network keeps waiting for sign-in. */
    LEAVE,
}

/**
 * Back as AOSP's CaptivePortalLogin (D26 A): the page's history first, then the app closes with no answer. An error over a page that was shown returns to that page; an error before any page closes the app.
 */
fun backAction(failure: Failure?, pageShown: Boolean, canGoBack: Boolean): BackAction = when {
    failure != null && pageShown -> BackAction.DISMISS_ERROR
    failure != null -> BackAction.LEAVE
    canGoBack -> BackAction.GO_BACK
    else -> BackAction.LEAVE
}

/** The page's frame on the screen (dp): its distance from the screen's left/right, top and bottom edges. */
data class FrameInsets(val side: Float, val top: Float, val bottom: Float)

/**
 * The band at the top kept for the time and the network's name (dp): the arc's text grows with the font scale (owner's tests at 1.0 and 1.24).
 */
fun topBand(fontScale: Float): Float = 10f + 22f * fontScale

/**
 * The page's frame with [corner]-rounded corners (dp; SPEC §3.2.4: a 20 dp rounded frame inside the circle). Below the [top] band, as far from the bottom edge as from the top; at least [minSide] from the sides, which stay free for the swipe that closes the app. On a round screen of [screen] dp the sides grow until the frame's rounded corners lie inside the circle.
 */
fun frameInsets(screen: Float, round: Boolean, top: Float, corner: Float, minSide: Float): FrameInsets {
    if (!round) return FrameInsets(minSide, top, top)
    val reach = screen / 2 - corner
    val dy = screen / 2 - top - corner
    val dx = sqrt((reach * reach - dy * dy).coerceAtLeast(0f))
    val side = max(minSide, screen / 2 - corner - dx)
    return FrameInsets(side, top, top)
}
