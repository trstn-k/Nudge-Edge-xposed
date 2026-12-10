package com.nudge.edge.xposed

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.math.max
import kotlin.math.min

/**
 * Status-bar brightness swipe, inside SystemUI (hook version 5).
 *
 * A horizontal swipe along the status bar shows a Nudge pop from the top edge with a brightness pill. Every event
 * goes to the status bar as usual until the drag is clearly horizontal (|dx| > 2·|dy| past the touch slop); then the
 * original handlers get one ACTION_CANCEL (so the shade doesn't half-open) and the rest of the gesture is ours.
 * Vertical drags are never touched. Brightness goes through the same DisplayManager calls SystemUI's own slider ends
 * in (setTemporaryBrightness while dragging, setBrightness on release), so auto-brightness, battery saver and
 * thermal limits behave as with the QS slider, and the QS slider follows.
 *
 * Main-thread only (touch + drawing); DisplayManager binder calls run on a worker thread.
 */
internal object BrightnessSwipe {
    private const val STATUS_BAR_VIEW = "com.android.systemui.statusbar.phone.PhoneStatusBarView"
    private const val TAKEOVER_LOGS = 5

    private enum class Decision { PASS, CONSUME, CANCEL_AND_CONSUME }
    private enum class Phase { IDLE, TRACKING, TAKEN, IGNORED }

    private var phase = Phase.IDLE
    private var downX = 0f
    private var downY = 0f
    private var slop = 0f
    private var displayId = Display.DEFAULT_DISPLAY
    private var slider: BrightnessMath.RelativeSlider? = null
    private var range: BrightnessControl.Info? = null
    private var takeoversLogged = 0
    private var errorsLogged = 0

    // The fallback hook pair (onInterceptTouchEvent + onTouchEvent) can see one event twice.
    private var lastEvent: MotionEvent? = null
    private var lastEventTime = 0L
    private var lastAction = -1
    private var lastDecision = Decision.PASS

    /** Set once the status bar is hooked; a later package-ready call (other class loader) is skipped. */
    @Volatile
    private var installed = false

    fun install(module: XposedModule, classLoader: ClassLoader) {
        if (installed) {
            BackHookRuntime.log("brightness swipe: already active, this load is skipped")
            return
        }
        try {
            installHooks(module, classLoader)
        } catch (t: Throwable) {
            BackHookRuntime.logError("install brightness swipe", t)
            BackHookRuntime.setFeature(
                HookFeatures.BRIGHTNESS,
                HookFeatureStatus(HookFeatureStatus.State.UNSUPPORTED, "install failed: ${t.javaClass.simpleName}")
            )
        }
    }

    private fun installHooks(module: XposedModule, classLoader: ClassLoader) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            unsupported("needs Android 12 or newer")
            return
        }
        val missing = HookReflect.Missing()
        val barClass = missing.need("class PhoneStatusBarView", HookReflect.findClass(classLoader, STATUS_BAR_VIEW))
        missing.required += BrightnessControl.resolve()
        val dispatch = HookReflect.declaredMethod(barClass, arrayOf("dispatchTouchEvent"), MotionEvent::class.java)
        val intercept = if (dispatch == null) {
            HookReflect.declaredMethod(barClass, arrayOf("onInterceptTouchEvent"), MotionEvent::class.java)
        } else null
        val touch = if (dispatch == null) {
            HookReflect.declaredMethod(barClass, arrayOf("onTouchEvent"), MotionEvent::class.java)
        } else null
        if (barClass != null && dispatch == null && (intercept == null || touch == null)) {
            missing.required += "PhoneStatusBarView touch methods"
        }
        if (missing.required.isNotEmpty()) {
            unsupported("missing " + missing.required.joinToString(", "))
            return
        }

        val hooked = ArrayList<String>(2)
        for (method in listOfNotNull(dispatch, intercept, touch)) {
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain -> handle(chain) }
            hooked += method.name
        }
        val status = if (dispatch != null) {
            HookFeatureStatus(HookFeatureStatus.State.ACTIVE)
        } else {
            HookFeatureStatus(HookFeatureStatus.State.PARTIAL, "touch via onInterceptTouchEvent + onTouchEvent")
        }
        installed = true
        BackHookRuntime.setFeature(HookFeatures.BRIGHTNESS, status)
        BackHookRuntime.log("brightness swipe: active (PhoneStatusBarView.${hooked.joinToString("+")})")
    }

    private fun unsupported(detail: String) {
        BackHookRuntime.setFeature(
            HookFeatures.BRIGHTNESS,
            HookFeatureStatus(HookFeatureStatus.State.UNSUPPORTED, detail)
        )
        BackHookRuntime.log("brightness swipe: NOT SUPPORTED on this ROM: $detail")
    }

    private fun handle(chain: XposedInterface.Chain): Any? {
        val view = chain.thisObject as? View
        val event = chain.getArg(0) as? MotionEvent
        if (view == null || event == null) return chain.proceed()
        val decision = try {
            decide(view, event)
        } catch (t: Throwable) {
            reportError(t)
            abandon()
            Decision.PASS
        }
        return when (decision) {
            Decision.PASS -> chain.proceed()
            Decision.CONSUME -> true
            Decision.CANCEL_AND_CONSUME -> {
                // The status bar, the shade and the long-press detector all reset on CANCEL.
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                try {
                    chain.proceed(arrayOf<Any?>(cancel))
                } finally {
                    cancel.recycle()
                }
                true
            }
        }
    }

    private fun decide(view: View, event: MotionEvent): Decision {
        val action = event.actionMasked
        if (event === lastEvent && event.eventTime == lastEventTime && action == lastAction) return lastDecision
        val decision = when (action) {
            MotionEvent.ACTION_DOWN -> onDown(view, event)
            MotionEvent.ACTION_MOVE -> onMove(view, event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onEnd(view)
            else -> if (phase == Phase.TAKEN) Decision.CONSUME else Decision.PASS
        }
        lastEvent = event
        lastEventTime = event.eventTime
        lastAction = action
        lastDecision = decision
        return decision
    }

    private fun onDown(view: View, event: MotionEvent): Decision {
        if (phase == Phase.TAKEN) onEnd(view) // the previous gesture's UP got lost
        phase = Phase.IGNORED
        val config = BackHookRuntime.config.brightness
        if (!config.enabled) return Decision.PASS
        BackHookRuntime.attachContext(view.context, "PhoneStatusBarView")
        val density = view.resources.displayMetrics.density
        val width = (view.rootView ?: view).width.takeIf { it > 0 } ?: view.resources.displayMetrics.widthPixels
        val x = event.rawX
        if (x < config.deadZoneLeftDp * density || x > width - config.deadZoneRightDp * density) return Decision.PASS
        downX = event.rawX
        downY = event.rawY
        slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
        displayId = view.display?.displayId ?: Display.DEFAULT_DISPLAY
        phase = Phase.TRACKING
        BrightnessControl.prefetch(view.context, displayId)
        return Decision.PASS
    }

    private fun onMove(view: View, event: MotionEvent): Decision = when (phase) {
        Phase.TRACKING -> when (BrightnessMath.classify(event.rawX - downX, event.rawY - downY, slop, BackHookRuntime.config.brightness.takeover)) {
            BrightnessMath.Direction.HORIZONTAL -> if (takeOver(view, event)) {
                Decision.CANCEL_AND_CONSUME
            } else {
                phase = Phase.IGNORED
                Decision.PASS
            }
            BrightnessMath.Direction.VERTICAL -> {
                phase = Phase.IGNORED // the shade's gesture: never interfere
                Decision.PASS
            }
            BrightnessMath.Direction.UNDECIDED -> Decision.PASS
        }
        Phase.TAKEN -> {
            update(view, event)
            Decision.CONSUME
        }
        else -> Decision.PASS
    }

    private fun takeOver(view: View, event: MotionEvent): Boolean {
        val config = BackHookRuntime.config.brightness
        if (!config.enabled) return false
        if (!config.onLockScreen && isKeyguardLocked(view.context)) return false
        val info = BrightnessControl.info(view.context, displayId) ?: return false
        val density = view.resources.displayMetrics.density
        val lengthPx = config.lengthDp * density
        val start = BrightnessMath.linearToGamma(info.current, info.min, info.max, BrightnessControl.disableGamma)
        slider = BrightnessMath.RelativeSlider(start, event.rawX, lengthPx / config.sensitivity)
        range = info
        phase = Phase.TAKEN
        BrightnessOverlay.show(view, start / BrightnessMath.GAMMA_SPACE_MAX.toFloat(), config)
        if (takeoversLogged < TAKEOVER_LOGS) {
            takeoversLogged++
            BackHookRuntime.log(
                "brightness: take-over at x=${event.rawX.toInt()} display=$displayId gamma=$start " +
                    "linear=${BackPanelAccess.fmt(info.current * 100f)}% range=${info.min}..${info.max}"
            )
        }
        return true
    }

    private fun update(view: View, event: MotionEvent) {
        val s = slider ?: return
        val info = range ?: return
        if (s.moveTo(event.rawX)) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        BrightnessControl.setTemporary(
            view.context,
            displayId,
            BrightnessMath.gammaToLinear(s.gamma, info.min, info.max, BrightnessControl.disableGamma)
        )
        BrightnessOverlay.update(s.gamma / BrightnessMath.GAMMA_SPACE_MAX.toFloat())
    }

    private fun onEnd(view: View): Decision {
        val wasTaken = phase == Phase.TAKEN
        if (wasTaken) {
            val s = slider
            val info = range
            if (s != null && info != null) {
                BrightnessControl.commit(
                    view.context,
                    displayId,
                    BrightnessMath.gammaToLinear(s.gamma, info.min, info.max, BrightnessControl.disableGamma)
                )
            }
            BrightnessOverlay.release(BackHookRuntime.config.brightness.hideDelayMs.toLong())
        }
        phase = Phase.IDLE
        slider = null
        range = null
        return if (wasTaken) Decision.CONSUME else Decision.PASS
    }

    private fun abandon() {
        phase = Phase.IGNORED
        slider = null
        range = null
        try {
            BrightnessOverlay.release(0L)
        } catch (_: Throwable) {
        }
    }

    private fun isKeyguardLocked(context: Context): Boolean = try {
        context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    } catch (_: Throwable) {
        true // unknown: stay out of the way
    }

    private fun reportError(t: Throwable) {
        if (errorsLogged < 3) {
            errorsLogged++
            BackHookRuntime.logError("brightness swipe", t)
        }
    }
}

/**
 * DisplayManager brightness calls (hidden API, allowed inside SystemUI), resolved once. Binder calls run on a
 * worker thread; while dragging only the newest temporary value is sent.
 */
internal object BrightnessControl {
    class Info(val current: Float, val min: Float, val max: Float, val displayId: Int, val readAt: Long)

    private const val INFO_MAX_AGE_MS = 1500L

    private var setTemporaryBrightness: Method? = null
    private var setBrightness: Method? = null
    private var getBrightnessInfo: Method? = null
    private var infoBrightness: Field? = null
    private var infoMin: Field? = null
    private var infoMax: Field? = null

    @Volatile
    private var cached: Info? = null

    @Volatile
    private var pendingTemporary = Float.NaN
    private var pendingDisplay = Display.DEFAULT_DISPLAY
    private var temporaryPosted = false
    private val lock = Any()

    /** SystemUI's own switch for a linear slider (`sys.brightness.disable_gamma_conversion`). */
    val disableGamma: Boolean by lazy {
        try {
            Class.forName("android.os.SystemProperties")
                .getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
                .invoke(null, "sys.brightness.disable_gamma_conversion", false) as Boolean
        } catch (_: Throwable) {
            false
        }
    }

    private val worker: Handler by lazy {
        Handler(HandlerThread("NudgeBrightness").apply { start() }.looper)
    }

    /** Resolves the hidden APIs; returns what's missing (empty = all good). Never throws. */
    fun resolve(): List<String> {
        val missing = ArrayList<String>()
        val f = Float::class.javaPrimitiveType!!
        val i = Int::class.javaPrimitiveType!!
        setTemporaryBrightness = runCatching { DisplayManager::class.java.getMethod("setTemporaryBrightness", i, f) }
            .getOrNull()
        if (setTemporaryBrightness == null) missing += "DisplayManager.setTemporaryBrightness"
        setBrightness = runCatching { DisplayManager::class.java.getMethod("setBrightness", i, f) }.getOrNull()
        if (setBrightness == null) missing += "DisplayManager.setBrightness"
        getBrightnessInfo = runCatching { Display::class.java.getMethod("getBrightnessInfo") }.getOrNull()
        if (getBrightnessInfo == null) missing += "Display.getBrightnessInfo"
        val infoClass = runCatching { Class.forName("android.hardware.display.BrightnessInfo") }.getOrNull()
        infoBrightness = HookReflect.field(infoClass, "brightness")
        infoMin = HookReflect.field(infoClass, "brightnessMinimum")
        infoMax = HookReflect.field(infoClass, "brightnessMaximum")
        if (infoBrightness == null || infoMin == null || infoMax == null) missing += "BrightnessInfo fields"
        return missing
    }

    /** Reads the current brightness on the worker thread, so the take-over doesn't wait for binder calls. */
    fun prefetch(context: Context, displayId: Int) {
        val app = context.applicationContext ?: context
        worker.post {
            try {
                cached = read(app, displayId)
            } catch (_: Throwable) {
            }
        }
    }

    /** Fresh prefetched info, or a direct read as a fallback. */
    fun info(context: Context, displayId: Int): Info? {
        val c = cached
        if (c != null && c.displayId == displayId && SystemClock.uptimeMillis() - c.readAt < INFO_MAX_AGE_MS) return c
        return try {
            read(context, displayId)?.also { cached = it }
        } catch (_: Throwable) {
            null
        }
    }

    private fun read(context: Context, displayId: Int): Info? {
        val dm = context.getSystemService(DisplayManager::class.java) ?: return null
        val display = dm.getDisplay(displayId) ?: return null
        val info = getBrightnessInfo?.invoke(display) ?: return null
        val min = infoMin?.getFloat(info) ?: return null
        val max = infoMax?.getFloat(info) ?: return null
        val current = infoBrightness?.getFloat(info) ?: return null
        if (max <= min) return null
        return Info(current.coerceIn(min, max), min, max, displayId, SystemClock.uptimeMillis())
    }

    fun setTemporary(context: Context, displayId: Int, linear: Float) {
        val app = context.applicationContext ?: context
        synchronized(lock) {
            pendingTemporary = linear
            pendingDisplay = displayId
            if (temporaryPosted) return
            temporaryPosted = true
        }
        worker.post {
            val value: Float
            val display: Int
            synchronized(lock) {
                temporaryPosted = false
                value = pendingTemporary
                display = pendingDisplay
            }
            if (!value.isNaN()) invoke(app, setTemporaryBrightness, display, value)
        }
    }

    /** Final value, after any temporary one still queued. */
    fun commit(context: Context, displayId: Int, linear: Float) {
        val app = context.applicationContext ?: context
        worker.post {
            invoke(app, setBrightness, displayId, linear)
            cached = null
        }
    }

    private fun invoke(context: Context, method: Method?, displayId: Int, value: Float) {
        try {
            val dm = context.getSystemService(DisplayManager::class.java) ?: return
            method?.invoke(dm, displayId, value)
        } catch (t: Throwable) {
            BackHookRuntime.logError("brightness ${method?.name}", t)
        }
    }
}

/**
 * The brightness pop: a non-touchable SystemUI window (same type as the back panel) across the top of the display.
 * The view is GONE while idle, so the window has no surface then.
 */
internal object BrightnessOverlay {
    /** WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL (hidden): the back panel's window type. */
    private const val TYPE_NAVIGATION_BAR_PANEL = 2024
    private const val IN_MS = 220L
    private const val OUT_MS = 260L

    private var view: BrightnessPopView? = null
    private var windowManager: WindowManager? = null
    private var params: WindowManager.LayoutParams? = null
    private var windowDisplay = -1
    private val handler = Handler(Looper.getMainLooper())
    private var animator: ValueAnimator? = null

    private val hideRunnable = Runnable { animateTo(0f, OUT_MS, AccelerateInterpolator()) }

    fun show(anchor: View, level: Float, config: BrightnessSwipeConfig) {
        val v = ensureWindow(anchor) ?: return
        handler.removeCallbacks(hideRunnable)
        val density = anchor.resources.displayMetrics.density
        val systemIsLight = (anchor.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) !=
            Configuration.UI_MODE_NIGHT_YES
        val colors = BackHookRuntime.config.colorsFor(systemIsLight)
        v.configure(
            barHeight = anchor.height.toFloat(),
            lengthPx = config.lengthDp * density,
            thicknessPx = config.thicknessDp * density,
            density = density,
            coverStatusBar = config.coverStatusBar,
            popDepthPx = config.popDepthDp * density,
            cornerInsetPx = if (config.cornerAuto) {
                screenCornerRadiusPx(anchor.display, anchor.resources).toFloat()
            } else {
                config.cornerInsetDp * density
            },
            popColor = colors.bulge,
            fillColor = colors.chevron ?: BackHookConfig.autoChevronColor(colors.bulge)
        )
        resizeWindow(v)
        v.visibility = View.VISIBLE
        update(level)
        animateTo(1f, IN_MS, DecelerateInterpolator(1.6f))
    }

    /** The pop stays put (full width, bar centered); only the brightness level moves. */
    fun update(level: Float) {
        val v = view ?: return
        v.level = level.coerceIn(0f, 1f)
        v.invalidate()
    }

    fun release(hideDelayMs: Long) {
        handler.removeCallbacks(hideRunnable)
        if (hideDelayMs <= 0L) hideRunnable.run() else handler.postDelayed(hideRunnable, hideDelayMs)
    }

    private fun animateTo(target: Float, duration: Long, interpolator: android.animation.TimeInterpolator) {
        val v = view ?: return
        animator?.cancel()
        animator = ValueAnimator.ofFloat(v.progress, target).apply {
            this.duration = duration
            this.interpolator = interpolator
            addUpdateListener {
                v.progress = it.animatedValue as Float
                v.invalidate()
            }
            if (target <= 0f) {
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }

                    override fun onAnimationEnd(animation: Animator) {
                        if (!cancelled) v.visibility = View.GONE
                    }
                })
            }
            start()
        }
    }

    private fun ensureWindow(anchor: View): BrightnessPopView? {
        val displayId = anchor.display?.displayId ?: Display.DEFAULT_DISPLAY
        // addView sets the ViewRootImpl parent right away (attachment itself follows on the next traversal).
        view?.let { if (windowDisplay == displayId && it.parent != null) return it }
        removeWindow()
        val context = anchor.context
        val wm = context.getSystemService(WindowManager::class.java) ?: return null
        val v = BrightnessPopView(context).apply { visibility = View.GONE }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            1,
            TYPE_NAVIGATION_BAR_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "NudgeBrightness"
            windowAnimations = 0
            // The feature needs Android 12 (checked at install); the guard keeps older APIs out of reach.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            }
        }
        // Like the back panel's window (docs/systemui-notes.md): shown for all users, trusted overlay. Hidden APIs,
        // so best effort.
        try {
            val cls = WindowManager.LayoutParams::class.java
            val showForAll = cls.getField("SYSTEM_FLAG_SHOW_FOR_ALL_USERS").getInt(null)
            val privateFlags = cls.getField("privateFlags")
            privateFlags.setInt(lp, privateFlags.getInt(lp) or showForAll)
        } catch (_: Throwable) {
        }
        try {
            WindowManager.LayoutParams::class.java.getMethod("setTrustedOverlay").invoke(lp)
        } catch (_: Throwable) {
        }
        wm.addView(v, lp)
        view = v
        windowManager = wm
        params = lp
        windowDisplay = displayId
        return v
    }

    private fun resizeWindow(v: BrightnessPopView) {
        val lp = params ?: return
        val height = v.requiredHeight()
        if (lp.height == height) return
        lp.height = height
        try {
            windowManager?.updateViewLayout(v, lp)
        } catch (t: Throwable) {
            BackHookRuntime.logError("brightness window resize", t)
        }
    }

    private fun removeWindow() {
        val v = view ?: return
        animator?.cancel()
        try {
            windowManager?.removeViewImmediate(v)
        } catch (_: Throwable) {
        }
        view = null
        params = null
        windowDisplay = -1
    }
}

/**
 * Draws the pop: the Nudge edge-pop flare at the top edge running into a rounded body that holds the pill. Paths and
 * paints are allocated once; onDraw only rebuilds the preallocated path.
 */
private class BrightnessPopView(context: Context) : View(context) {
    var progress = 0f
    var level = 0f

    private var barHeight = 0f
    private var lengthPx = 0f
    private var thicknessPx = 0f
    private var pad = 0f
    private var shoulder = 0f
    private var density = 1f
    private var coverStatusBar = false
    private var cornerInset = 0f
    private var popDepth = 0f

    private val popPath = Path()
    private val pill = RectF()
    private val fillRect = RectF()
    private val popPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var popColor = 0
    private var fillColor = 0

    fun configure(
        barHeight: Float,
        lengthPx: Float,
        thicknessPx: Float,
        density: Float,
        coverStatusBar: Boolean,
        popDepthPx: Float,
        cornerInsetPx: Float,
        popColor: Int,
        fillColor: Int
    ) {
        this.cornerInset = cornerInsetPx
        this.popDepth = popDepthPx
        this.barHeight = max(barHeight, 24f * density)
        this.coverStatusBar = coverStatusBar
        this.lengthPx = lengthPx
        this.thicknessPx = thicknessPx
        this.density = density
        this.pad = 7f * density
        this.shoulder = 14f * density
        this.popColor = popColor
        this.fillColor = fillColor
        popPaint.color = popColor
        fillPaint.color = fillColor
        trackPaint.color = blend(popColor, fillColor, 0.22f)
        iconPaint.strokeWidth = 1.6f * density
    }

    /**
     * Where the pop grows from. Below the bar (default): the bottom of the status bar, so the pop hangs under it and
     * the finger on the bar doesn't cover the slider. Over the bar: the top of the screen, covering the status bar.
     */
    private fun edgeY() = if (coverStatusBar) 0f else barHeight

    /** Depth of the pop from [edgeY]: the "Pop depth" setting as is (it may be shallower than the status bar). */
    private fun fullDepth(): Float = max(popDepth, 12f * density)

    /** The bar's thickness: the setting, made thinner when the pop is too shallow for it (3 dp margin each side). */
    private fun barThickness(): Float = min(thicknessPx, fullDepth() - 6f * density).coerceAtLeast(6f * density)

    fun requiredHeight(): Int = (edgeY() + fullDepth() + 2f * density).toInt() + 1

    override fun onDraw(canvas: Canvas) {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.002f || lengthPx <= 0f || width <= 0) return
        // The pop spans the screen width and doesn't follow the finger. Its sides are the classic edge-pop S-curve,
        // starting [cornerInset] from each screen side (corner correction, may be negative = outside the screen);
        // "Slider length" only sets the bar, which sits centered in the pop.
        val y0 = edgeY()
        val depth = fullDepth() * p
        val curve = curveLength()
        val th = barThickness()
        val start = min(cornerInset, width / 2f - curve - 2f * th)
        buildPop(popPath, start, width - start, y0, depth, curve)
        canvas.drawPath(popPath, popPaint)
        val cx = width / 2f
        val barLength = min(lengthPx, width - 2f * (max(0f, start) + curve * 0.85f))
        if (barLength <= th) return

        val alpha = (p * p * 255f).toInt().coerceIn(0, 255)
        val top = y0 + (depth - th) / 2f
        val bottom = top + th
        if (top < y0) return
        val radius = th / 2f
        pill.set(cx - barLength / 2f, top, cx + barLength / 2f, bottom)
        trackPaint.alpha = alpha
        canvas.drawRoundRect(pill, radius, radius, trackPaint)
        val fillRight = pill.left + max(th, barLength * level)
        fillRect.set(pill.left, top, min(fillRight, pill.right), bottom)
        fillPaint.alpha = alpha
        canvas.drawRoundRect(fillRect, radius, radius, fillPaint)

        // Small sun at the start of the pill: pop color on the fill, fill color on the track.
        val iconCx = pill.left + radius
        val iconCy = (top + bottom) / 2f
        iconPaint.color = if (fillRect.right >= iconCx + radius * 0.6f) popColor else fillColor
        iconPaint.alpha = alpha
        drawSun(canvas, iconCx, iconCy, min(radius * 0.62f, 9f * density))
    }

    private fun drawSun(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        iconPaint.style = Paint.Style.STROKE
        canvas.drawCircle(cx, cy, r * 0.42f, iconPaint)
        for (i in 0 until 8) {
            val a = (i * Math.PI / 4.0)
            val c = Math.cos(a).toFloat()
            val s = Math.sin(a).toFloat()
            canvas.drawLine(cx + c * r * 0.7f, cy + s * r * 0.7f, cx + c * r, cy + s * r, iconPaint)
        }
    }

    /** Length along the edge of each side curve: the pop's full depth, the proportions of Nudge's edge pops. */
    private fun curveLength(): Float = max(shoulder, fullDepth())

    /**
     * Top-edge pop with the side profile of Nudge's edge pops (buildEdgePopPath): an S-curve that leaves the edge at
     * [left] / [right] (on the line [y0]) tangentially and reaches [depth] after [curve], flat in between. Growing [depth] keeps the
     * same footprint, so the pop swells in place.
     */
    private fun buildPop(path: Path, left: Float, right: Float, y0: Float, depth: Float, curve: Float) {
        // Same control points as buildEdgePopPath (k1 = 0.24, k2 = 0.17 of the pop length = 0.48 / 0.34 of a curve).
        val bottom = y0 + depth
        path.reset()
        path.moveTo(left - 1f, y0 - 1f)
        path.lineTo(left, y0)
        path.cubicTo(left + curve * 0.48f, y0, left + curve * 0.66f, bottom, left + curve, bottom)
        path.lineTo(right - curve, bottom)
        path.cubicTo(right - curve * 0.66f, bottom, right - curve * 0.48f, y0, right, y0)
        path.lineTo(right + 1f, y0 - 1f)
        path.close()
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1f - t) + ((b shr shift) and 0xFF) * t).toInt() and 0xFF
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

/**
 * Radius of the screen's top corners in px: the display's own value (Android 12+), else the framework's
 * `rounded_corner_radius_top` / `rounded_corner_radius` resource, else 0. Never throws.
 */
internal fun screenCornerRadiusPx(display: Display?, resources: android.content.res.Resources): Int {
    try {
        if (display != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val left = display.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
            val right = display.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_RIGHT)?.radius ?: 0
            if (max(left, right) > 0) return max(left, right)
        }
    } catch (_: Throwable) {
    }
    for (name in arrayOf("rounded_corner_radius_top", "rounded_corner_radius")) {
        try {
            val id = resources.getIdentifier(name, "dimen", "android")
            if (id != 0) {
                val px = resources.getDimensionPixelSize(id)
                if (px > 0) return px
            }
        } catch (_: Throwable) {
        }
    }
    return 0
}
