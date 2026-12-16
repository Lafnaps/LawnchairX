package app.lawnchair.x

import android.view.MotionEvent
import app.lawnchair.LawnchairLauncher
import app.lawnchair.gestures.config.GestureHandlerConfig
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.LauncherState
import com.android.launcher3.Utilities
import com.android.launcher3.util.TouchController
import kotlin.math.hypot

class PinchController(private val home: LawnchairLauncher) : TouchController {
    private val prefs = PreferenceManager2.getInstance(home)
    private var startSpan = 0f
    private var startX = 0f
    private var startY = 0f
    private var used = false
    private var allowed = false

    override fun onControllerInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            allowed = ev.edgeFlags and Utilities.EDGE_NAV_BAR == 0 &&
                home.isInState(LauncherState.NORMAL) && AbstractFloatingView.getTopOpenView(home) == null
        }
        if (allowed && ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN && ev.pointerCount == 2 &&
            (prefs.pinchInHandler.firstCached() !is GestureHandlerConfig.NoOp ||
                prefs.pinchOutHandler.firstCached() !is GestureHandlerConfig.NoOp)
        ) {
            startSpan = span(ev)
            startX = (ev.x + ev.getX(1)) / 2f
            startY = (ev.y + ev.getY(1)) / 2f
            used = false
            return true
        }
        return false
    }

    override fun onControllerTouchEvent(ev: MotionEvent): Boolean {
        if (ev.pointerCount > 2 || ev.actionMasked == MotionEvent.ACTION_POINTER_UP) used = true
        if (!used && ev.actionMasked == MotionEvent.ACTION_MOVE && ev.pointerCount == 2) {
            val gesture = Motion.classify(
                startSpan, span(ev) - startSpan, (ev.x + ev.getX(1)) / 2f - startX,
                (ev.y + ev.getY(1)) / 2f - startY, home.dp(32).toFloat(),
            ) ?: return true
            used = true
            val controller = home.gestureController
            when (gesture) {
                Motion.Action.IN -> controller.handle(prefs.pinchInHandler.firstCached())
                Motion.Action.OUT -> controller.handle(prefs.pinchOutHandler.firstCached())
                Motion.Action.UP -> controller.onTwoFingerSwipeUp()
                Motion.Action.DOWN -> controller.onTwoFingerSwipeDown()
            }
        }
        return true
    }

    private fun span(event: MotionEvent) = hypot(event.x - event.getX(1), event.y - event.getY(1))
}
