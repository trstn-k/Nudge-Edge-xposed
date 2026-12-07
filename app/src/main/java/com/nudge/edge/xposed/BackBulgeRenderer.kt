package com.nudge.edge.xposed

import android.content.res.Configuration
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Draws the Nudge-style edge bulge in place of SystemUI's floating back arrow.
 *
 * Runs on SystemUI's main thread inside BackPanel.onDraw: no allocation (paths/paints are reused),
 * no I/O, no locks. Geometry is explained in docs/systemui-notes.md ("Mapping used by the Nudge bulge").
 */
internal object BackBulgeRenderer {
    private const val MAX_PROGRESS = 1.4f
    private const val FALLBACK_ACTIVE_FAR_DP = 62f   // active margin 14 dp + active background width 48 dp
    private const val GLOW_ALPHA = 0.22f

    private val bulgePath = Path()
    private val glowPath = Path()
    private val chevronPath = Path()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }
    private var glowDensity = 0f

    private var metricsResolved = false
    private var activeFarPx = 0f
    private val location = IntArray(2)

    // Per-gesture diagnostics (read by BackHookModule when the gesture ends).
    var gestureMaxProgress = 0f
        private set
    var gestureFrames = 0
        private set
    var gestureWindowX = 0
        private set
    var gestureWindowY = 0
        private set
    var gestureSystemLight = false
        private set
    private var firstDrawLogged = false

    fun resetGestureStats() {
        gestureMaxProgress = 0f
        gestureFrames = 0
    }

    /**
     * @return true when the bulge was drawn and the stock onDraw must be skipped,
     *         false to let SystemUI draw its own arrow.
     */
    fun draw(access: BackPanelAccess, view: View, canvas: Canvas): Boolean {
        if (!firstDrawLogged) {
            firstDrawLogged = true
            view.getLocationOnScreen(location)
            BackHookRuntime.log(
                "first BackPanel.onDraw: view=${view.width}x${view.height} at ${location[0]},${location[1]} " +
                    "density=${view.resources.displayMetrics.density} ${access.describe(view)}"
            )
        }
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return false
        val density = view.resources.displayMetrics.density
        ensureMetrics(view, density)

        val bgWidth = access.backgroundWidth(view)
        val hTranslation = access.horizontalTranslation(view)
        val scale = access.scale(view)
        val pivot = access.scalePivotX(view)

        // Far edge of the stock pill, measured from the screen edge, normalised to the "active" pose.
        val farEdge = hTranslation + pivot + (bgWidth - pivot) * scale
        val progress = (farEdge / activeFarPx).coerceIn(0f, MAX_PROGRESS)

        // Diagnostics are collected with the bulge on or off, so the first test (stock arrow) still logs geometry.
        gestureFrames++
        if (progress > gestureMaxProgress) gestureMaxProgress = progress
        if (gestureFrames == 1) {
            view.getLocationOnScreen(location)
            gestureWindowX = location[0]
            gestureWindowY = location[1]
        }

        val config = BackHookRuntime.config
        if (!config.enabled) return false
        // Same night-mode test SystemUI uses for its own arrow colors (BackPanelController).
        val systemIsLight = (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) !=
            Configuration.UI_MODE_NIGHT_YES
        gestureSystemLight = systemIsLight
        val colors = config.colorsFor(systemIsLight)

        val isLeft = access.isLeftPanel(view)
        val vTranslation = access.verticalTranslation(view)
        val bgAlpha = access.backgroundAlpha(view).coerceIn(0f, 1f)
        val maxProtrusion = (config.protrusionDp * density).coerceAtMost(width - 2f)
        val protrusion = maxProtrusion * progress * bgAlpha

        if (protrusion >= 0.5f) {
            val bulgeHeight = (config.heightDp * density * (0.8f + 0.2f * progress.coerceAtMost(1f)))
                .coerceAtMost(height.toFloat())
            val half = bulgeHeight * 0.5f
            val centerY = (height * 0.5f + vTranslation).coerceIn(half, height - half)

            val saveCount = canvas.save()
            try {
                // Same mirroring as stock: afterwards x = 0 is the screen edge for both panels.
                if (!isLeft) canvas.scale(-1f, 1f, width / 2f, 0f)

                buildBulge(bulgePath, centerY - half, bulgeHeight, protrusion, close = true)
                if (config.glow) {
                    ensureGlowPaint(density)
                    buildBulge(glowPath, centerY - half, bulgeHeight, protrusion, close = false)
                    glowPaint.color = colors.glow
                    glowPaint.alpha = (GLOW_ALPHA * Color.alpha(colors.glow) * bgAlpha).toInt().coerceIn(0, 255)
                    canvas.drawPath(glowPath, glowPaint)
                }
                fillPaint.color = colors.bulge
                fillPaint.alpha = (Color.alpha(colors.bulge) * bgAlpha).toInt().coerceIn(0, 255)
                canvas.drawPath(bulgePath, fillPaint)

                if (config.chevron) {
                    drawChevron(access, view, canvas, isLeft, centerY, protrusion, bgAlpha, colors.bulge, colors.chevron)
                }
            } finally {
                canvas.restoreToCount(saveCount)
            }
        }
        access.finishLatencyTracking(view)
        return true
    }

    /**
     * Plain android.graphics.Path copy of EdgePopCanvas.buildEdgePopPath (LEFT edge variant), so the bulge
     * has exactly the Nudge edge-pop silhouette. x = 0 is the screen edge; the edge line sits at x = -1 so
     * anti-aliasing never leaves a hairline gap at the display border.
     */
    private fun buildBulge(path: Path, top: Float, height: Float, protrusion: Float, close: Boolean) {
        val k1 = 0.24f
        val k2 = 0.17f
        val edgeX = -1f
        val apexX = protrusion
        path.reset()
        path.moveTo(edgeX, top)
        path.cubicTo(edgeX, top + height * k1, apexX, top + height * (0.5f - k2), apexX, top + height * 0.5f)
        path.cubicTo(apexX, top + height * (0.5f + k2), edgeX, top + height * (1f - k1), edgeX, top + height)
        if (close) path.close()
    }

    /** Chevron with the stock arrow's size, alpha and flip logic, centred inside the bulge. */
    private fun drawChevron(
        access: BackPanelAccess,
        view: View,
        canvas: Canvas,
        isLeft: Boolean,
        centerY: Float,
        protrusion: Float,
        bgAlpha: Float,
        bulgeColor: Int,
        chevronColor: Int?
    ) {
        val length = access.arrowLength(view)
        val arrowHalfHeight = access.arrowHeight(view)
        val stroke = access.arrowPaint(view)?.strokeWidth ?: (4f * view.resources.displayMetrics.density)
        if (length <= 0f) return
        val needed = length + stroke * 2f
        val fitFactor = ((protrusion - needed * 0.8f) / (needed * 0.6f)).coerceIn(0f, 1f)
        val alpha = minOf(access.arrowAlpha(view), bgAlpha) * fitFactor
        if (alpha <= 0.01f) return

        val centerX = protrusion * 0.48f
        val saveCount = canvas.save()
        try {
            canvas.translate(centerX - length / 2f, centerY)
            if (!(access.arrowsPointLeft(view) xor isLeft)) {
                canvas.scale(-1f, 1f, 0f, 0f)
                canvas.translate(-length, 0f)
            }
            chevronPath.reset()
            chevronPath.moveTo(length, -arrowHalfHeight)
            chevronPath.lineTo(0f, 0f)
            chevronPath.lineTo(length, arrowHalfHeight)
            if (access.triggerLongSwipe(view)) {
                chevronPath.moveTo(length, -arrowHalfHeight)
                chevronPath.addPath(chevronPath, -stroke * 2f, 0f)
            }
            chevronPaint.strokeWidth = stroke
            val color = chevronColor ?: BackHookConfig.autoChevronColor(bulgeColor)
            chevronPaint.color = color
            chevronPaint.alpha = (alpha * Color.alpha(color)).toInt().coerceIn(0, 255)
            if (isLeft) canvas.scale(-1f, 1f, length / 2f, arrowHalfHeight / 2f)
            canvas.drawPath(chevronPath, chevronPaint)
        } finally {
            canvas.restoreToCount(saveCount)
        }
    }

    private fun ensureMetrics(view: View, density: Float) {
        if (metricsResolved) return
        metricsResolved = true
        var far = 0f
        try {
            val res = view.resources
            val margin = res.getIdentifier("navigation_edge_active_margin", "dimen", BackHookContract.SYSTEMUI_PACKAGE)
            val bgWidth = res.getIdentifier("navigation_edge_active_background_width", "dimen", BackHookContract.SYSTEMUI_PACKAGE)
            if (margin != 0 && bgWidth != 0) {
                far = res.getDimension(margin) + res.getDimension(bgWidth)
            }
        } catch (_: Throwable) {
        }
        activeFarPx = if (far > 1f) far else FALLBACK_ACTIVE_FAR_DP * density
        BackHookRuntime.log("activeFarEdge=${BackPanelAccess.fmt(activeFarPx / density)}dp (${if (far > 1f) "resources" else "fallback"})")
    }

    private fun ensureGlowPaint(density: Float) {
        if (glowDensity == density) return
        glowDensity = density
        glowPaint.strokeWidth = 2.8f * density
        glowPaint.maskFilter = BlurMaskFilter(2.2f * density, BlurMaskFilter.Blur.NORMAL)
    }
}
