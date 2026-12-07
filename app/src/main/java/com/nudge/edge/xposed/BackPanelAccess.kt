package com.nudge.edge.xposed

import android.graphics.Paint
import android.view.View
import android.view.WindowManager
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Cached reflection access to SystemUI's BackPanel / BackPanelController fields
 * (names checked against the user's SystemUI, see docs/systemui-notes.md).
 * Everything is resolved once at hook time; per-frame reads are plain Field.getFloat calls (no allocation).
 */
internal class BackPanelAccess private constructor(
    private val backgroundWidth: Field,
    private val horizontalTranslation: Field,
    private val verticalTranslation: Field,
    private val scale: Field,
    private val scalePivotX: Field,
    private val backgroundAlpha: Field,
    private val arrowAlpha: Field,
    private val arrowLength: Field,
    private val arrowHeight: Field,
    private val animatedPos: Field,
    private val isLeftPanel: Field,
    private val arrowsPointLeft: Field,
    private val triggerLongSwipe: Field,
    private val arrowPaint: Field,
    private val trackingLatency: Field?,
    private val latencyTracker: Field?
) {
    private var latencyEnd: Method? = null
    private var latencyEndResolved = false

    fun backgroundWidth(v: View) = pos(v, backgroundWidth)
    fun horizontalTranslation(v: View) = pos(v, horizontalTranslation)
    fun verticalTranslation(v: View) = pos(v, verticalTranslation)
    fun scale(v: View) = pos(v, scale)
    fun scalePivotX(v: View) = pos(v, scalePivotX)
    fun backgroundAlpha(v: View) = pos(v, backgroundAlpha)
    fun arrowAlpha(v: View) = pos(v, arrowAlpha)
    fun arrowLength(v: View) = pos(v, arrowLength)
    fun arrowHeight(v: View) = pos(v, arrowHeight)
    fun isLeftPanel(v: View) = isLeftPanel.getBoolean(v)
    fun arrowsPointLeft(v: View) = arrowsPointLeft.getBoolean(v)
    fun triggerLongSwipe(v: View) = triggerLongSwipe.getBoolean(v)
    fun arrowPaint(v: View): Paint? = arrowPaint.get(v) as? Paint

    private fun pos(v: View, animatedFloatField: Field): Float {
        val animated = animatedFloatField.get(v) ?: return 0f
        return animatedPos.getFloat(animated)
    }

    /** Stock onDraw ends a LatencyTracker action; do the same when we replace it. */
    fun finishLatencyTracking(v: View) {
        val flag = trackingLatency ?: return
        if (!flag.getBoolean(v)) return
        flag.setBoolean(v, false)
        val tracker = latencyTracker?.get(v) ?: return
        if (!latencyEndResolved) {
            latencyEndResolved = true
            latencyEnd = runCatching {
                tracker.javaClass.getMethod("onActionEnd", Int::class.javaPrimitiveType)
            }.getOrNull()
        }
        latencyEnd?.invoke(tracker, LATENCY_ACTION_BACK_ARROW)
    }

    fun describe(v: View): String =
        "isLeft=${isLeftPanel(v)} bgW=${fmt(backgroundWidth(v))} hT=${fmt(horizontalTranslation(v))} " +
            "vT=${fmt(verticalTranslation(v))} scale=${fmt(scale(v))} pivot=${fmt(scalePivotX(v))} " +
            "bgA=${fmt(backgroundAlpha(v))} arrowA=${fmt(arrowAlpha(v))} arrowL=${fmt(arrowLength(v))} " +
            "arrowH=${fmt(arrowHeight(v))} stroke=${arrowPaint(v)?.strokeWidth}"

    companion object {
        private const val LATENCY_ACTION_BACK_ARROW = 15

        fun bind(panelClass: Class<*>): BackPanelAccess {
            fun f(name: String): Field = findField(panelClass, name)
                ?: throw NoSuchFieldException("BackPanel.$name")
            val animatedClass = f("backgroundWidth").type
            val pos = findField(animatedClass, "pos") ?: throw NoSuchFieldException("AnimatedFloat.pos")
            return BackPanelAccess(
                backgroundWidth = f("backgroundWidth"),
                horizontalTranslation = f("horizontalTranslation"),
                verticalTranslation = f("verticalTranslation"),
                scale = f("scale"),
                scalePivotX = f("scalePivotX"),
                backgroundAlpha = f("backgroundAlpha"),
                arrowAlpha = f("arrowAlpha"),
                arrowLength = f("arrowLength"),
                arrowHeight = f("arrowHeight"),
                animatedPos = pos,
                isLeftPanel = f("isLeftPanel"),
                arrowsPointLeft = f("arrowsPointLeft"),
                triggerLongSwipe = f("triggerLongSwipe"),
                arrowPaint = f("arrowPaint"),
                trackingLatency = findField(panelClass, "trackingBackArrowLatency"),
                latencyTracker = findField(panelClass, "latencyTracker")
            )
        }

        fun fmt(value: Float): String = String.format(java.util.Locale.ROOT, "%.1f", value)
    }
}

/** Reflection access to the BackPanelController instance handed to onMotionEvent. */
internal class BackControllerAccess private constructor(
    private val view: Field,
    private val layoutParams: Field?,
    private val currentState: Field?
) {
    fun panel(controller: Any): View? = view.get(controller) as? View
    fun layoutParams(controller: Any): WindowManager.LayoutParams? =
        layoutParams?.get(controller) as? WindowManager.LayoutParams

    fun stateName(controller: Any): String = (currentState?.get(controller) as? Enum<*>)?.name ?: "?"

    companion object {
        fun bind(controllerClass: Class<*>): BackControllerAccess = BackControllerAccess(
            view = findField(controllerClass, "mView") ?: throw NoSuchFieldException("ViewController.mView"),
            layoutParams = findField(controllerClass, "layoutParams"),
            currentState = findField(controllerClass, "currentState")
        )
    }
}

internal fun findField(start: Class<*>, name: String): Field? {
    var c: Class<*>? = start
    while (c != null) {
        try {
            return c.getDeclaredField(name).apply { isAccessible = true }
        } catch (_: NoSuchFieldException) {
        }
        c = c.superclass
    }
    return null
}
