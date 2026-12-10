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
    private val backgroundAlpha: Field,
    private val animatedPos: Field,
    private val isLeftPanel: Field,
    // Optional: older/newer BackPanels may lack these; stock-like defaults are used instead.
    private val scale: Field?,
    private val scalePivotX: Field?,
    private val arrowAlpha: Field?,
    private val arrowLength: Field?,
    private val arrowHeight: Field?,
    private val arrowsPointLeft: Field?,
    private val triggerLongSwipe: Field?,
    private val arrowPaint: Field?,
    private val trackingLatency: Field?,
    private val latencyTracker: Field?
) {
    private var latencyEnd: Method? = null
    private var latencyEndResolved = false

    fun backgroundWidth(v: View) = pos(v, backgroundWidth)
    fun horizontalTranslation(v: View) = pos(v, horizontalTranslation)
    fun verticalTranslation(v: View) = pos(v, verticalTranslation)
    fun backgroundAlpha(v: View) = pos(v, backgroundAlpha)
    fun isLeftPanel(v: View) = isLeftPanel.getBoolean(v)
    fun scale(v: View) = scale?.let { pos(v, it) } ?: 1f
    fun scalePivotX(v: View) = scalePivotX?.let { pos(v, it) } ?: 0f
    fun arrowAlpha(v: View) = arrowAlpha?.let { pos(v, it) } ?: backgroundAlpha(v)
    fun arrowLength(v: View) = arrowLength?.let { pos(v, it) } ?: (DEFAULT_ARROW_LENGTH_DP * density(v))
    fun arrowHeight(v: View) = arrowHeight?.let { pos(v, it) } ?: (DEFAULT_ARROW_HEIGHT_DP * density(v))

    /** Stock: arrows point left when the layout is RTL. */
    fun arrowsPointLeft(v: View) = arrowsPointLeft?.getBoolean(v) ?: (v.layoutDirection == View.LAYOUT_DIRECTION_RTL)
    fun triggerLongSwipe(v: View) = triggerLongSwipe?.getBoolean(v) ?: false
    fun arrowPaint(v: View): Paint? = arrowPaint?.get(v) as? Paint

    private fun density(v: View) = v.resources.displayMetrics.density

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

    /** [access] is null when a required field is missing ([missing].required says which). */
    class Bound(val access: BackPanelAccess?, val missing: HookReflect.Missing)

    companion object {
        private const val LATENCY_ACTION_BACK_ARROW = 15
        /** Stock active-arrow size (docs/systemui-notes.md), used only if the panel has no arrow fields. */
        private const val DEFAULT_ARROW_LENGTH_DP = 6.4f
        private const val DEFAULT_ARROW_HEIGHT_DP = 7.2f

        /** Never throws. Field names are AOSP's BackPanel (Android 13+); Kotlin keeps property names as field names. */
        fun bind(panelClass: Class<*>): Bound {
            val missing = HookReflect.Missing()
            // AnimatedFloat is a nested class of BackPanel; its current value is the float field "pos".
            val animatedClass = HookReflect.field(panelClass, "backgroundWidth")?.type
                ?: HookReflect.findClass(panelClass.classLoader ?: BackPanelAccess::class.java.classLoader!!,
                    panelClass.name + "\$AnimatedFloat")
            val pos = missing.need("AnimatedFloat.pos", animatedClass?.let { HookReflect.field(it, "pos", "position", "value") }
                ?.takeIf { it.type == Float::class.javaPrimitiveType })

            fun animated(name: String, required: Boolean): Field? {
                val f = animatedClass?.let { HookReflect.typedField(panelClass, it, name) }
                return if (required) missing.need("BackPanel.$name", f) else missing.want("BackPanel.$name", f)
            }
            fun flag(name: String, required: Boolean): Field? {
                val f = HookReflect.field(panelClass, name)?.takeIf { it.type == Boolean::class.javaPrimitiveType }
                return if (required) missing.need("BackPanel.$name", f) else missing.want("BackPanel.$name", f)
            }

            val backgroundWidth = animated("backgroundWidth", true)
            val horizontalTranslation = animated("horizontalTranslation", true)
            val verticalTranslation = animated("verticalTranslation", true)
            val backgroundAlpha = animated("backgroundAlpha", true)
            val isLeftPanel = flag("isLeftPanel", true)
            val scale = animated("scale", false)
            val scalePivotX = animated("scalePivotX", false)
            val arrowAlpha = animated("arrowAlpha", false)
            val arrowLength = animated("arrowLength", false)
            val arrowHeight = animated("arrowHeight", false)
            val arrowsPointLeft = flag("arrowsPointLeft", false)
            val triggerLongSwipe = flag("triggerLongSwipe", false)
            val arrowPaint = missing.want("BackPanel.arrowPaint", HookReflect.typedField(panelClass, Paint::class.java, "arrowPaint"))

            if (backgroundWidth == null || horizontalTranslation == null || verticalTranslation == null ||
                backgroundAlpha == null || isLeftPanel == null || pos == null
            ) return Bound(null, missing)

            return Bound(
                BackPanelAccess(
                    backgroundWidth = backgroundWidth,
                    horizontalTranslation = horizontalTranslation,
                    verticalTranslation = verticalTranslation,
                    backgroundAlpha = backgroundAlpha,
                    animatedPos = pos,
                    isLeftPanel = isLeftPanel,
                    scale = scale,
                    scalePivotX = scalePivotX,
                    arrowAlpha = arrowAlpha,
                    arrowLength = arrowLength,
                    arrowHeight = arrowHeight,
                    arrowsPointLeft = arrowsPointLeft,
                    triggerLongSwipe = triggerLongSwipe,
                    arrowPaint = arrowPaint,
                    // Latency tracking is optional bookkeeping: not reported as missing.
                    trackingLatency = HookReflect.field(panelClass, "trackingBackArrowLatency")
                        ?.takeIf { it.type == Boolean::class.javaPrimitiveType },
                    latencyTracker = HookReflect.field(panelClass, "latencyTracker")
                ),
                missing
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
        /**
         * Never throws; null when the panel view can't be found. `mView` comes from SystemUI's ViewController base;
         * the fallback is any field holding the panel ([panelClass]).
         */
        fun bind(controllerClass: Class<*>, panelClass: Class<*>?, missing: HookReflect.Missing): BackControllerAccess? {
            val view = missing.need(
                "BackPanelController.mView",
                HookReflect.typedField(controllerClass, View::class.java, "mView")
                    ?: panelClass?.let { HookReflect.fieldOfType(controllerClass, it) }
            ) ?: return null
            val layoutParams = missing.want(
                "BackPanelController.layoutParams",
                HookReflect.typedField(controllerClass, WindowManager.LayoutParams::class.java, "layoutParams")
                    ?: HookReflect.fieldOfType(controllerClass, WindowManager.LayoutParams::class.java)
            )
            val currentState = HookReflect.field(controllerClass, "currentState")?.takeIf { it.type.isEnum }
            return BackControllerAccess(view, layoutParams, currentState)
        }
    }
}
