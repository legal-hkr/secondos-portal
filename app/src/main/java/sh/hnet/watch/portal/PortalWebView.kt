package sh.hnet.watch.portal

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.webkit.WebView

/**
 * The sign-in page's WebView. A gesture that starts on the page belongs to the page (scrolling, panning a zoomed page, pinching): at its start the parents are asked not to take it (`requestDisallowInterceptTouchEvent`, Android's way for a child that handles its own gestures), so the swipe that closes the app starts outside the page's frame, as Wear's edge swipe over content that scrolls both ways. Chromium asks the same, but only once the page has taken a scroll, which races the swipe.
 */
class PortalWebView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : WebView(context, attrs) {
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }
}
