package app.glint

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure touch gesture state machine for one glow strip. Kept free of Android types so tap,
 * double-tap, swipe, hold-drag and cancellation behaviour can be unit-tested.
 *
 * Coordinates are raw screen pixels; thresholds are passed in pixels so the caller owns dp
 * conversion. [edge] is 0 left, 1 right, 2 top, 3 bottom.
 */
class GlowGesture(
    private val tapSlopPx: Float,
    private val swipeStartPx: Float,
    private val swipeOpenPx: Float,
    private val doubleTapMs: Long
) {
    enum class Mode { IDLE, TAP, HOLD, SWIPE, OPENED, OTHER }

    /** What a lift did, so the caller can run the matching side effect. */
    enum class Up { NONE, TAP_OPEN_INSTANT, TAP_OPEN_DELAYED, DOUBLE_TAP_CLEAR, DRAG_END, HOLD_MENU }

    var mode = Mode.IDLE
        private set
    /** Position of the strip along its edge when the gesture began. */
    var startAt = 0f
        private set
    /** Latest movement along the edge, relative to [startAt]. */
    var along = 0f
        private set

    /** The finger left the spot while holding: a drag, not a request for the menu. */
    private var dragged = false
    private var x0 = 0f
    private var y0 = 0f
    private var edge = 1
    private var lastTapAt = 0L

    fun down(x: Float, y: Float, edge: Int, startAt: Float) {
        x0 = x; y0 = y; this.edge = edge; this.startAt = startAt
        along = 0f
        dragged = false
        mode = Mode.TAP
    }

    /** Called when the long-press timeout fires. Returns true when the gesture just became a hold. */
    fun hold(): Boolean {
        if (mode != Mode.TAP) return false
        mode = Mode.HOLD
        return true
    }

    /**
     * Processes a move. Returns true when this move crossed the swipe-open distance for the
     * first time; the gesture then stays opened and will not fire again until the next down.
     */
    fun move(x: Float, y: Float): Boolean {
        if (mode == Mode.IDLE) return false
        val dx = x - x0
        val dy = y - y0
        val vertical = edge < 2
        val inward = if (vertical) dx * (if (edge == 0) 1f else -1f) else dy * (if (edge == 2) 1f else -1f)
        along = if (vertical) dy else dx
        if (mode == Mode.HOLD && hypot(dx, dy) > tapSlopPx) dragged = true
        if (mode == Mode.TAP) {
            val moved = hypot(dx, dy)
            when {
                moved <= tapSlopPx -> {}
                inward > swipeStartPx && inward > abs(along) -> mode = Mode.SWIPE
                else -> mode = Mode.OTHER
            }
        }
        if (mode == Mode.SWIPE && inward > swipeOpenPx) {
            mode = Mode.OPENED
            return true
        }
        return false
    }

    /**
     * Finishes the gesture. [doubleTap] is the "Double-tap to clear" setting, [tapToOpen] the
     * "Tap" opening mode, and [now] a monotonic time in milliseconds.
     */
    fun up(now: Long, doubleTap: Boolean, tapToOpen: Boolean): Up {
        val finished = mode
        mode = Mode.IDLE
        return when (finished) {
            Mode.TAP -> {
                val isDouble = doubleTap && lastTapAt > 0L && now - lastTapAt < doubleTapMs
                if (isDouble) {
                    lastTapAt = 0L
                    Up.DOUBLE_TAP_CLEAR
                } else {
                    lastTapAt = now
                    when {
                        !tapToOpen -> Up.NONE
                        doubleTap -> Up.TAP_OPEN_DELAYED
                        else -> Up.TAP_OPEN_INSTANT
                    }
                }
            }
            Mode.HOLD -> if (dragged) Up.DRAG_END else Up.HOLD_MENU
            else -> Up.NONE
        }
    }

    /** Aborts without running any lift side effect. */
    fun cancel() {
        mode = Mode.IDLE
    }
}
