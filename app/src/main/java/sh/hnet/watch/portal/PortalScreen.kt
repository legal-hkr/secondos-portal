package sh.hnet.watch.portal

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.isInvisible
import androidx.wear.compose.foundation.SwipeToDismissValue
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.CircularProgressIndicatorDefaults
import androidx.wear.compose.material3.ConfirmationDialog
import androidx.wear.compose.material3.ConfirmationDialogDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SwipeToDismissBox
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import androidx.wear.compose.material3.curvedText
import androidx.wear.compose.material3.timeTextCurvedText
import androidx.wear.compose.material3.timeTextSeparator
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The frame's corners (SPEC §3.2.4: the page in a 20 dp rounded frame). */
private const val FRAME_CORNER = 20f

/** The least room beside the frame: a swipe that starts there closes the app (on the page the page takes every gesture, PortalWebView). */
private const val FRAME_MIN_SIDE = 24f

/** The arc at the top: the network's name, then the time; the name gets what the time leaves, with an ellipsis (SecondOS: every arc text has a maximum sweep). */
private const val TIME_TEXT_SWEEP = 90f
private const val NAME_SWEEP = 60f

/** The loading ring leaves the top free for the arc (angles clockwise from 3 o'clock; the top is 270°). */
private const val RING_START = 320f
private const val RING_END = 220f

/**
 * The sign-in page: the network's name and the time on the arc at the top, the page in a rounded frame inside the circle, the loading ring around the edge; an error in place of the page. Back (a swipe outside the page or the back key): the page's history, then out without an answer (D26 A). Validated: "Connected", then the app closes.
 */
@Composable
fun PortalScreen(state: PortalState, webView: WebView, onBack: () -> Unit, onRetry: () -> Unit, onClose: () -> Unit) {
    val swipe = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    BackHandler { onBack() }
    // AOSP 11 has no system swipe to dismiss (Settings, 15 Dec 2026): the app has its own. A swipe that went back in the page's history brings the page back in.
    SwipeToDismissBox(
        onDismissed = {
            onBack()
            if (!state.closing) scope.launch { swipe.snapTo(SwipeToDismissValue.Default) }
        },
        state = swipe,
    ) { isBackground ->
        // Behind the page while it's swiped away: the app below, through the translucent window
        if (!isBackground) Portal(state, webView, onRetry)
    }
    SuccessPopup(visible = state.connected, text = stringResource(R.string.label_connected), onDismiss = onClose)
    FailurePopup(visible = state.cantOpen, text = stringResource(R.string.msg_cant_open)) { state.cantOpen = false }
}

@Composable
private fun Portal(state: PortalState, webView: WebView, onRetry: () -> Unit) {
    val configuration = LocalConfiguration.current
    val insets = frameInsets(configuration.screenWidthDp.toFloat(), configuration.isScreenRound, topBand(LocalDensity.current.fontScale), FRAME_CORNER, FRAME_MIN_SIDE)
    val failure = state.failure
    val pageVisible = state.pageShown && failure == null
    val focus = remember { FocusRequester() }
    // The crown scrolls the page (SPEC §3.2.4) with Wear's rotary behavior: Chromium 83 doesn't take rotary events itself
    val pageScroll = rememberScrollableState { delta -> scrollPage(webView, delta) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (!state.pageShown && failure == null) {
            Text(
                stringResource(R.string.label_loading),
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        // Always in the window (loading goes on while it's hidden); hidden, it takes no touch, so a swipe anywhere closes the app
        AndroidView(
            factory = { webView },
            modifier = Modifier
                .padding(start = insets.side.dp, top = insets.top.dp, end = insets.side.dp, bottom = insets.bottom.dp)
                .fillMaxSize()
                .clip(RoundedCornerShape(FRAME_CORNER.dp))
                .rotaryScrollable(RotaryScrollableDefaults.behavior(pageScroll), focus),
            onRelease = { it.destroy() },
            update = { it.isInvisible = !pageVisible },
        )
        if (failure != null) FailureContent(failure, onRetry)
        PortalTimeText(state.title ?: stringResource(R.string.app_name))
        if (state.loading && failure == null) {
            CircularProgressIndicator(
                progress = { state.progress },
                modifier = Modifier.fillMaxSize().padding(CircularProgressIndicatorDefaults.FullScreenPadding),
                startAngle = RING_START,
                endAngle = RING_END,
            )
        }
    }
    LaunchedEffect(pageVisible) { if (pageVisible) focus.requestFocus() }
}

/** Scrolls the page by [delta] px (down when positive); nothing is taken at its end, so Wear's rotary behavior stops there. */
private fun scrollPage(view: WebView, delta: Float): Float {
    if (delta == 0f || !view.canScrollVertically(if (delta > 0) 1 else -1)) return 0f
    view.scrollBy(0, delta.roundToInt())
    return delta
}

/** The network's name and the time (TimeText's own pattern for a status before the time); the name in onSurfaceVariant (SPEC §3.2.4). */
@Composable
private fun PortalTimeText(title: String) {
    val nameStyle = TimeTextDefaults.timeTextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)
    TimeText(maxSweepAngle = TIME_TEXT_SWEEP) { time ->
        curvedText(title, maxSweepAngle = NAME_SWEEP, overflow = TextOverflow.Ellipsis, style = nameStyle)
        timeTextSeparator()
        timeTextCurvedText(time)
    }
}

/** The page couldn't be shown: what happened, in lines in the middle, and "Retry" at the edge. */
@Composable
private fun BoxScope.FailureContent(failure: Failure, onRetry: () -> Unit) {
    val (icon, text) = when (failure) {
        Failure.CERTIFICATE -> R.drawable.ic_no_encryption to R.string.msg_certificate
        Failure.UNREACHABLE -> R.drawable.ic_public_off to R.string.msg_unreachable
    }
    Column(
        modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(text),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
    EdgeButton(onClick = onRetry, modifier = Modifier.align(Alignment.BottomCenter)) {
        Text(stringResource(R.string.button_retry))
    }
}

/** A success ("Połączono"): Wear M3's success pop-up – colors, icon, Confirm haptic – with the text in lines (as Settings' SuccessPopup). */
@Composable
private fun SuccessPopup(visible: Boolean, text: String, onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(visible) { if (visible) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    ConfirmationDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        text = { Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        colors = ConfirmationDialogDefaults.successColors(),
    ) {
        ConfirmationDialogDefaults.SuccessIcon()
    }
}

/** A momentary failure ("Nie można otworzyć"): Wear M3's failure pop-up – colors, icon, Reject haptic – with the text in lines (as Settings' FailurePopup). */
@Composable
private fun FailurePopup(visible: Boolean, text: String, onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(visible) { if (visible) haptics.performHapticFeedback(HapticFeedbackType.Reject) }
    ConfirmationDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        text = { Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        colors = ConfirmationDialogDefaults.failureColors(),
    ) {
        ConfirmationDialogDefaults.GenericFailureIcon()
    }
}
