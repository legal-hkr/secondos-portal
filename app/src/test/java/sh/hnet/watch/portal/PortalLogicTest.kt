package sh.hnet.watch.portal

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortalLogicTest {
    @Test
    fun portalUrlTakesOnlyWebUrlsWithAHost() {
        assertEquals("http://connectivitycheck.grapheneos.network/generate_204", portalUrl("http://connectivitycheck.grapheneos.network/generate_204"))
        assertEquals("https://portal.example.com/login?ap=1&mac=aa:bb", portalUrl("https://portal.example.com/login?ap=1&mac=aa:bb"))
        // The scheme comes back in lower case, as browsers write it
        assertEquals("http://10.0.0.1:8080/", portalUrl("HTTP://10.0.0.1:8080/"))
        assertEquals("http://portal.example.com/", portalUrl("  http://portal.example.com/ "))
        assertNull(portalUrl(null))
        assertNull(portalUrl(""))
        assertNull(portalUrl("   "))
        assertNull(portalUrl("portal.example.com/login"))
        assertNull(portalUrl("/login"))
        assertNull(portalUrl("ftp://portal.example.com/"))
        assertNull(portalUrl("file:///data/data/sh.hnet.watch.portal/x.html"))
        assertNull(portalUrl("javascript:alert(1)"))
        assertNull(portalUrl("http:///nohost"))
        // As NetworkMonitor accepts them: an underscore in the host, a bar in the query
        assertEquals("http://captive_portal.lan/login?mac=aa|bb", portalUrl("http://captive_portal.lan/login?mac=aa|bb"))
    }

    @Test
    fun onlyHttpAndHttpsAreWebSchemes() {
        assertTrue(isWebScheme("http"))
        assertTrue(isWebScheme("HTTPS"))
        assertFalse(isWebScheme("tel"))
        assertFalse(isWebScheme("intent"))
        assertFalse(isWebScheme("javascript"))
        assertFalse(isWebScheme(null))
    }

    @Test
    fun networkLabelDropsWifiQuotesAndUnknownNames() {
        assertEquals("Hotel_Guest", networkLabel("\"Hotel_Guest\""))
        assertEquals("Kawiarnia „Pod Lipą”", networkLabel("\"Kawiarnia „Pod Lipą”\""))
        // Non-UTF-8 SSIDs come as hex without quotes: shown as they are
        assertEquals("48656c6c6f", networkLabel("48656c6c6f"))
        assertNull(networkLabel("\"\""))
        assertNull(networkLabel("\"  \""))
        assertNull(networkLabel("<unknown ssid>"))
        assertNull(networkLabel(null))
    }

    @Test
    fun backFollowsHistoryThenLeavesWithoutAnswer() {
        assertEquals(BackAction.GO_BACK, backAction(failure = null, pageShown = true, canGoBack = true))
        assertEquals(BackAction.LEAVE, backAction(failure = null, pageShown = true, canGoBack = false))
        assertEquals(BackAction.LEAVE, backAction(failure = null, pageShown = false, canGoBack = false))
        // An error over a page returns to it; an error before any page closes the app
        assertEquals(BackAction.DISMISS_ERROR, backAction(failure = Failure.CERTIFICATE, pageShown = true, canGoBack = false))
        assertEquals(BackAction.DISMISS_ERROR, backAction(failure = Failure.UNREACHABLE, pageShown = true, canGoBack = true))
        assertEquals(BackAction.LEAVE, backAction(failure = Failure.CERTIFICATE, pageShown = false, canGoBack = false))
        assertEquals(BackAction.LEAVE, backAction(failure = Failure.UNREACHABLE, pageShown = false, canGoBack = true))
    }

    @Test
    fun topBandGrowsWithTheFontScale() {
        assertEquals(32f, topBand(1f), 0.001f)
        assertTrue(topBand(1.24f) > topBand(1f))
    }

    @Test
    fun frameFitsTheWatchCircle() {
        // Summit 3: 416 px at 320 dpi = 208 dp, round
        for (scale in listOf(1f, 1.24f, 1.5f)) {
            val top = topBand(scale)
            val insets = frameInsets(208f, round = true, top = top, corner = 20f, minSide = 24f)
            assertEquals(24f, insets.side, 0.001f)
            assertEquals(top, insets.top, 0.001f)
            assertEquals(top, insets.bottom, 0.001f)
            assertCornersInside(208f, insets, 20f)
        }
    }

    @Test
    fun frameSidesGrowWhenTheCornersWouldLeaveTheCircle() {
        // A small round screen: the minimum side would put the corners outside the circle
        val insets = frameInsets(160f, round = true, top = 30f, corner = 20f, minSide = 8f)
        assertTrue(insets.side > 8f)
        assertCornersInside(160f, insets, 20f)
        // Touching the circle, not further in than needed
        val reach = 160f / 2 - 20f
        val dx = 160f / 2 - insets.side - 20f
        val dy = 160f / 2 - insets.top - 20f
        assertEquals(reach, sqrt(dx * dx + dy * dy), 0.01f)
    }

    @Test
    fun squareScreenKeepsTheMinimumSide() {
        assertEquals(FrameInsets(24f, 32f, 32f), frameInsets(200f, round = false, top = 32f, corner = 20f, minSide = 24f))
    }

    /** Every rounded corner's arc lies inside the screen's circle. */
    private fun assertCornersInside(screen: Float, insets: FrameInsets, corner: Float) {
        val half = screen / 2
        for (dy in listOf(half - insets.top - corner, half - insets.bottom - corner)) {
            val dx = half - insets.side - corner
            assertTrue("corner outside the circle", sqrt(dx * dx + dy * dy) + corner <= half + 0.01f)
        }
    }
}
