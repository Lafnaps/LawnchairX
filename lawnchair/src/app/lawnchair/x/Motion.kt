package app.lawnchair.x

import kotlin.math.abs
import kotlin.math.max

/** Discriminate a pinch from translation by measuring the centre as well as span. */
object Motion {
    enum class Action { IN, OUT, UP, DOWN }

    fun classify(span: Float, change: Float, dx: Float, dy: Float, threshold: Float): Action? {
        val travel = max(abs(dx), abs(dy))
        if (span > 0 && abs(change) >= max(span * 0.22f, threshold) && abs(change) > travel * 1.6f) {
            return if (change < 0) Action.IN else Action.OUT
        }
        if (abs(dy) > threshold && abs(dy) > abs(dx) * 1.4f && abs(dy) > abs(change)) {
            return if (dy < 0) Action.UP else Action.DOWN
        }
        return null
    }
}
