package sh.hnet.watch.portal

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.CaptivePortal
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import java.util.concurrent.ConcurrentHashMap
import sh.hnet.watch.portal.system.PortalControl
import sh.hnet.watch.portal.ui.PortalTheme

/**
 * The network sign-in page (LOGIKA-3 §7, SPEC §3.2.4), opened by the network stack with `android.net.conn.CAPTIVE_PORTAL` for a network behind a captive portal, in place of AOSP's CaptivePortalLogin. The process is bound to that network, the portal's page is shown, and after each page the network stack probes again; once the network is validated the app reports the portal dismissed and closes. Back leaves without an answer (owner's D26 A, as AOSP).
 */
class PortalActivity : ComponentActivity() {
    private lateinit var connectivity: ConnectivityManager
    private lateinit var portal: CaptivePortal
    private lateinit var network: Network
    private lateinit var startUrl: String
    private lateinit var webView: PortalWebView
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var bound = false

    // The network stack gets one answer at most (main thread only)
    private var answered = false

    private val state = PortalState()

    // The URLs loaded as the main page (redirects included), so a certificate error is told apart from a subresource's (as AOSP); written on WebView's network thread too
    private val mainFrames: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        connectivity = getSystemService(ConnectivityManager::class.java)
        val portal = IntentCompat.getParcelableExtra(intent, ConnectivityManager.EXTRA_CAPTIVE_PORTAL, CaptivePortal::class.java)
        val network = IntentCompat.getParcelableExtra(intent, ConnectivityManager.EXTRA_NETWORK, Network::class.java)
        // EXTRA_CAPTIVE_PORTAL_USER_AGENT is not read: AOSP uses it only for its own fallback probe and downloads, neither of which this app has; the page keeps WebView's own (mobile) user agent
        val url = portalUrl(intent.getStringExtra(ConnectivityManager.EXTRA_CAPTIVE_PORTAL_URL))
        val capabilities = network?.let(connectivity::getNetworkCapabilities)
        // Nothing to sign in to (the network is gone, or its portal's address is none a browser opens): close without an answer. AOSP's CaptivePortalLogin then takes the network as it is; nobody chose that here, and it may have no Internet (review)
        if (portal == null || network == null || capabilities == null || url == null) {
            finishAndRemoveTask()
            return
        }
        this.portal = portal
        this.network = network
        startUrl = url
        // Before the WebView exists: its network stack runs in this process, so its connections and name lookups go through the portal's network, past private DNS
        if (!connectivity.bindProcessToNetwork(PortalControl.privateDnsBypassing(network))) {
            finishAndRemoveTask()
            return
        }
        bound = true
        state.title = networkLabel(PortalControl.ssid(capabilities))
        followNetwork()
        webView = createWebView()
        webView.loadUrl(startUrl)
        setContent {
            PortalTheme {
                PortalScreen(state = state, webView = webView, onBack = ::back, onRetry = ::retry, onClose = ::close)
            }
        }
    }

    override fun onDestroy() {
        callback?.let(connectivity::unregisterNetworkCallback)
        // The WebView itself is destroyed by the screen when it leaves the window (PortalScreen)
        if (bound && isFinishing) connectivity.bindProcessToNetwork(null)
        super.onDestroy()
    }

    /** Validated: the portal is passed; lost: nothing left to sign in to. Every network's changes come on the main thread; only this one's count. */
    private fun followNetwork() {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(changed: Network, capabilities: NetworkCapabilities) {
                if (changed != network) return
                networkLabel(PortalControl.ssid(capabilities))?.let { state.title = it }
                if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) signedIn()
            }

            override fun onLost(lost: Network) {
                if (lost == network) close()
            }
        }
        connectivity.registerNetworkCallback(NetworkRequest.Builder().build(), callback, Handler(mainLooper))
        this.callback = callback
    }

    // JavaScript: portals' sign-in forms need it (as AOSP); no JavaScript interface is added, so a page reaches nothing of the app
    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): PortalWebView = PortalWebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // Portals mix http and https (an http page posting to https and back)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        // Pages made for wide screens open fitted to the frame, and zoom with two fingers (no buttons on the page)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        // A stale copy of a portal's page would hide its current state
        clearCache(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = PortalClient()
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                state.progress = newProgress / 100f
            }
        }
        // No downloads (nowhere to keep or open them on the watch): said at once rather than ignored
        setDownloadListener { _, _, _, _, _ -> state.cantOpen = true }
    }

    private inner class PortalClient : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            state.loading = true
            state.progress = 0f
            reevaluate()
        }

        override fun onPageFinished(view: WebView, url: String) {
            state.loading = false
            if (state.failure == null) state.pageShown = true
            reevaluate()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            // tel:, intent: and the like: no app on the watch should take a page of this network (AOSP shows an error page for them)
            if (!isWebScheme(request.url.scheme)) {
                state.cantOpen = true
                return true
            }
            mainFrames.add(request.url.toString())
            return false
        }

        // The first request of a page (redirects come to shouldOverrideUrlLoading); WebView's network thread
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame) mainFrames.add(request.url.toString())
            return null
        }

        // Never proceeds (as AOSP); a subresource's error just leaves that resource out
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (error.url in mainFrames) fail(Failure.CERTIFICATE, error.url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) fail(Failure.UNREACHABLE, request.url.toString())
        }

        // The page's own process ended (its fault, or the watch ran short of memory): left alone, Android would end the app too (review). The network keeps waiting for sign-in
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            close()
            return true
        }
    }

    private fun fail(failure: Failure, url: String) {
        state.failure = failure
        state.failedUrl = url
    }

    /** The network stack probes the network again with its own URLs; a sign-in shows up as VALIDATED (followNetwork). */
    private fun reevaluate() {
        if (!answered) PortalControl.reevaluate(portal)
    }

    private fun signedIn() {
        if (answered) return
        answered = true
        portal.reportCaptivePortalDismissed()
        state.connected = true
    }

    /** Back (the swipe or the back key). */
    private fun back() {
        when (backAction(state.failure, state.pageShown, webView.canGoBack())) {
            BackAction.DISMISS_ERROR -> {
                // The failed load stays in the page's history as Chromium's own error page: back past it to the page before (review)
                state.failure = null
                if (webView.canGoBack()) webView.goBack()
            }
            BackAction.GO_BACK -> webView.goBack()
            BackAction.LEAVE -> close()
        }
    }

    private fun retry() {
        state.failure = null
        webView.loadUrl(state.failedUrl ?: startUrl)
    }

    private fun close() {
        if (state.closing) return
        state.closing = true
        finishAndRemoveTask()
    }
}

/** What the screen shows; written on the main thread. */
class PortalState {
    /** The network's name (its SSID), null when unknown. */
    var title by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var progress by mutableFloatStateOf(0f)

    /** A page has loaded: from then on the WebView is on screen (before that, "Loading…"). */
    var pageShown by mutableStateOf(false)
    var failure by mutableStateOf<Failure?>(null)
    var failedUrl: String? = null
    var connected by mutableStateOf(false)

    /** A link or a download the app doesn't open (a momentary "Can't open"). */
    var cantOpen by mutableStateOf(false)

    /** The app is closing: a swipe that closed it doesn't bring the page back. */
    var closing by mutableStateOf(false)
}
