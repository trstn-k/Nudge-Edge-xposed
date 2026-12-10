package com.nudge.edge.extrabutton

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoNotDisturbOff
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nudge.edge.model.EdgeOrientationMapper
import com.nudge.edge.model.EdgePopStyle
import com.nudge.edge.model.EdgeSide
import com.nudge.edge.model.HardwareTrigger
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.plus.PlusIcons
import com.nudge.edge.model.ScreenEdge
import com.nudge.edge.model.customAccentColor
import com.nudge.edge.model.resolvedEdgePopColor
import com.nudge.edge.plus.PrivilegedAccess
import com.nudge.edge.ui.components.buildEdgePopPath
import com.nudge.edge.ui.components.buildFlatTopEdgePopPath
import com.nudge.edge.xposed.BackHookConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.max

/*
 * Personal build only: an edge pop for an extra hardware button (the OnePlus 15 Plus Key).
 *
 * The button is Nudge's existing "custom button" (learned via accessibility or Shizuku getevent), so whatever the
 * ROM maps to it keeps working; Nudge only draws the pop. The icon isn't guessed from the press length: the pop
 * shows what the press actually changed (Do Not Disturb or flashlight), observed through zen_mode, the
 * interruption-filter broadcast and the torch callback. Everything runs on the main thread.
 */

data class ExtraButtonConfig(
    val enabled: Boolean = false,
    val side: EdgeSide = EdgeSide.LEFT,
    val yFraction: Float = 0.25f,
    val widthDp: Float = 14f,
    val heightDp: Float = 72f,
    val showIcons: Boolean = true,
    /** Icon id per press type (see PlusIcons); missing = Default, the icon of what the press changed. */
    val triggerIcons: Map<ExtraButtonTrigger, String> = emptyMap(),
    /**
     * Advanced: separate icons for "turned on" and "turned off". Off (default) = automatic: a picked icon is used for
     * both and shown faded for "off".
     */
    val separateOnOff: Boolean = false,
    /** Icon id per press type for "turned off" changes, used only with [separateOnOff]; missing = Default. */
    val triggerOffIcons: Map<ExtraButtonTrigger, String> = emptyMap()
) {
    /** Icon id to draw for a change made by [trigger]; null = the automatic icon. */
    fun iconIdFor(trigger: ExtraButtonTrigger, off: Boolean): String? =
        if (separateOnOff && off) triggerOffIcons[trigger] else triggerIcons[trigger]

    /** Whether a picked icon is drawn faded: only in automatic mode, for "off" changes. */
    fun fadesOff(off: Boolean): Boolean = !separateOnOff && off

    companion object {
        const val MIN_WIDTH_DP = 6f
        const val MAX_WIDTH_DP = 40f
        const val MIN_HEIGHT_DP = 30f
        const val MAX_HEIGHT_DP = 160f
    }
}

enum class ExtraButtonIcon(val isOff: Boolean) {
    DND_ON(false), DND_OFF(true), TORCH_ON(false), TORCH_OFF(true);

    /** The same thing in the given state (DND on ↔ off, flashlight on ↔ off). */
    fun withOff(off: Boolean): ExtraButtonIcon = when (this) {
        DND_ON, DND_OFF -> if (off) DND_OFF else DND_ON
        TORCH_ON, TORCH_OFF -> if (off) TORCH_OFF else TORCH_ON
    }
}

/** How the button was pressed. Same timings as Nudge's custom-button triggers (450 ms hold, 300 ms double press). */
enum class ExtraButtonTrigger(val label: String, val prefKey: String, val hardwareTrigger: HardwareTrigger) {
    SINGLE("Single press", "plus_icon_single", HardwareTrigger.CUSTOM_BTN_SINGLE),
    DOUBLE("Double press", "plus_icon_double", HardwareTrigger.CUSTOM_BTN_DOUBLE),
    LONG("Long press", "plus_icon_long", HardwareTrigger.CUSTOM_BTN_LONG);

    /** Preference key of the "turned off" icon (separate on/off icons). */
    val offPrefKey: String get() = "${prefKey}_off"
}

data class ExtraButtonPopState(
    val visible: Boolean = false,
    val icon: ExtraButtonIcon? = null,
    val trigger: ExtraButtonTrigger? = null
)

/** Settings, in their own SharedPreferences so the upstream settings model stays untouched. */
object ExtraButtonStore {
    private const val PREFS = "nudge_extra_button"
    private const val PREVIEW_MS = 1500L

    private val _config = MutableStateFlow(ExtraButtonConfig())
    val config: StateFlow<ExtraButtonConfig> = _config.asStateFlow()

    /** True while Nudge has the ROM's own popup turned off (see [RomButtonPopup]). */
    private val _popupHidden = MutableStateFlow(false)
    val popupHidden: StateFlow<Boolean> = _popupHidden.asStateFlow()

    /** Uptime until which the settings screen wants the pop shown as a preview. */
    private val _previewUntil = MutableStateFlow(0L)
    val previewUntil: StateFlow<Long> = _previewUntil.asStateFlow()

    /** What each press type changed last time (DND or flashlight): shown as its Default icon. */
    private val _seenIcons = MutableStateFlow<Map<ExtraButtonTrigger, ExtraButtonIcon>>(emptyMap())
    val seenIcons: StateFlow<Map<ExtraButtonTrigger, ExtraButtonIcon>> = _seenIcons.asStateFlow()

    /** Which press type the preview shows (its icon). */
    private val _previewTrigger = MutableStateFlow(ExtraButtonTrigger.SINGLE)
    val previewTrigger: StateFlow<ExtraButtonTrigger> = _previewTrigger.asStateFlow()

    /** Whether the preview shows the "turned off" state. */
    private val _previewOff = MutableStateFlow(false)
    val previewOff: StateFlow<Boolean> = _previewOff.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): StateFlow<ExtraButtonConfig> {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    _config.value = read(context.applicationContext)
                    _popupHidden.value = prefs(context).getBoolean("popup_hidden", false)
                    _seenIcons.value = ExtraButtonTrigger.entries.mapNotNull { t ->
                        val name = prefs(context).getString("plus_seen_${t.name.lowercase()}", null)
                        runCatching { ExtraButtonIcon.valueOf(name ?: "") }.getOrNull()?.let { t to it }
                    }.toMap()
                    loaded = true
                }
            }
        }
        return config
    }

    fun update(context: Context, transform: (ExtraButtonConfig) -> ExtraButtonConfig) {
        load(context)
        val next = sanitize(transform(_config.value))
        if (next == _config.value) return
        _config.value = next
        val editor = prefs(context).edit()
            .putBoolean("enabled", next.enabled)
            .putString("side", next.side.name)
            .putFloat("y", next.yFraction)
            .putFloat("width", next.widthDp)
            .putFloat("height", next.heightDp)
            .putBoolean("icons", next.showIcons)
            .putBoolean("plus_icon_separate_on_off", next.separateOnOff)
        for (trigger in ExtraButtonTrigger.entries) {
            val id = next.triggerIcons[trigger]
            if (id == null) editor.remove(trigger.prefKey) else editor.putString(trigger.prefKey, id)
            val offId = next.triggerOffIcons[trigger]
            if (offId == null) editor.remove(trigger.offPrefKey) else editor.putString(trigger.offPrefKey, offId)
        }
        editor.apply()
    }

    fun recordSeen(context: Context, trigger: ExtraButtonTrigger, icon: ExtraButtonIcon) {
        if (_seenIcons.value[trigger] == icon) return
        _seenIcons.value = _seenIcons.value + (trigger to icon)
        prefs(context).edit().putString("plus_seen_${trigger.name.lowercase()}", icon.name).apply()
    }

    fun setPopupHidden(context: Context, hidden: Boolean) {
        _popupHidden.value = hidden
        prefs(context).edit().putBoolean("popup_hidden", hidden).apply()
    }

    internal fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun preview(trigger: ExtraButtonTrigger? = null, off: Boolean = false) {
        if (trigger != null) _previewTrigger.value = trigger
        _previewOff.value = off
        _previewUntil.value = SystemClock.uptimeMillis() + PREVIEW_MS
    }

    private fun read(context: Context): ExtraButtonConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val defaults = ExtraButtonConfig()
        return sanitize(
            ExtraButtonConfig(
                enabled = prefs.getBoolean("enabled", defaults.enabled),
                side = runCatching { EdgeSide.valueOf(prefs.getString("side", null) ?: "") }.getOrDefault(defaults.side),
                yFraction = prefs.getFloat("y", defaults.yFraction),
                widthDp = prefs.getFloat("width", defaults.widthDp),
                heightDp = prefs.getFloat("height", defaults.heightDp),
                showIcons = prefs.getBoolean("icons", defaults.showIcons),
                triggerIcons = ExtraButtonTrigger.entries.mapNotNull { t ->
                    prefs.getString(t.prefKey, null)?.let { t to it }
                }.toMap(),
                separateOnOff = prefs.getBoolean("plus_icon_separate_on_off", defaults.separateOnOff),
                triggerOffIcons = ExtraButtonTrigger.entries.mapNotNull { t ->
                    prefs.getString(t.offPrefKey, null)?.let { t to it }
                }.toMap()
            )
        )
    }

    private fun sanitize(c: ExtraButtonConfig) = c.copy(
        yFraction = c.yFraction.coerceIn(0f, 1f),
        widthDp = c.widthDp.coerceIn(ExtraButtonConfig.MIN_WIDTH_DP, ExtraButtonConfig.MAX_WIDTH_DP),
        heightDp = c.heightDp.coerceIn(ExtraButtonConfig.MIN_HEIGHT_DP, ExtraButtonConfig.MAX_HEIGHT_DP),
        // Unknown ids (e.g. from a newer version) fall back to Default.
        triggerIcons = c.triggerIcons.filterValues { PlusIcons.isKnown(it) },
        triggerOffIcons = c.triggerOffIcons.filterValues { PlusIcons.isKnown(it) }
    )
}

/**
 * Press state machine + DND/torch observers. Started and stopped by the accessibility service.
 *  - Small-pop mode (showIcons off): a plain pop while the button is held, like the volume pops; the ROM's own
 *    popup stays.
 *  - Icon mode: nothing on the press itself. The pop comes out once, straight with the icon, as soon as the press
 *    changed DND or the flashlight, and the ROM's popup is hidden ([RomButtonPopup]).
 */
object ExtraButtonPop {
    /** A DND/torch change this long after the release still counts as caused by the button. */
    private const val ATTRIBUTION_WINDOW_MS = 1200L
    /** How long the icon stays up. */
    private const val ICON_HOLD_MS = 1100L
    private const val MIN_ICON_AFTER_RELEASE_MS = 500L
    /** A key-up can be lost (cancelled key events); never treat the button as held longer than this. */
    private const val STUCK_PRESS_MS = 10_000L
    private const val LONG_PRESS_MS = 450L
    private const val DOUBLE_PRESS_MS = 300L

    private val _state = MutableStateFlow(ExtraButtonPopState())
    val state: StateFlow<ExtraButtonPopState> = _state.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var scope: CoroutineScope? = null
    private var notificationManager: NotificationManager? = null
    private var cameraManager: CameraManager? = null

    private var pressed = false
    private var pressDownMs = 0L
    private var secondOfDouble = false
    private var lastTrigger = ExtraButtonTrigger.SINGLE
    private var lastReleaseMs = 0L
    private var iconShownMs = 0L
    private var autoHideMs = 200L
    private var hideJob: Job? = null
    private var stuckJob: Job? = null
    private var dndOn: Boolean? = null
    private val torchCameras = HashSet<String>()

    /** zen_mode is written as soon as DND changes, usually well before the broadcast below arrives. */
    private val zenObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean) = onDndMaybeChanged()
    }

    private val dndReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = onDndMaybeChanged()
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            val before = torchCameras.isNotEmpty()
            if (enabled) torchCameras.add(cameraId) else torchCameras.remove(cameraId)
            val after = torchCameras.isNotEmpty()
            if (before != after) onStateChanged(if (after) ExtraButtonIcon.TORCH_ON else ExtraButtonIcon.TORCH_OFF)
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            torchCameras.remove(cameraId)
        }
    }

    fun start(context: Context, serviceScope: CoroutineScope) {
        stop()
        val app = context.applicationContext
        appContext = app
        scope = serviceScope
        ExtraButtonStore.load(app)
        notificationManager = app.getSystemService(NotificationManager::class.java)
        cameraManager = app.getSystemService(CameraManager::class.java)
        dndOn = readDnd()
        runCatching {
            app.contentResolver.registerContentObserver(Settings.Global.getUriFor("zen_mode"), false, zenObserver)
        }
        runCatching {
            val filter = IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                app.registerReceiver(dndReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                app.registerReceiver(dndReceiver, filter)
            }
        }
        runCatching { cameraManager?.registerTorchCallback(torchCallback, mainHandler) }
    }

    fun stop() {
        val app = appContext ?: return
        runCatching { app.contentResolver.unregisterContentObserver(zenObserver) }
        runCatching { app.unregisterReceiver(dndReceiver) }
        runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
        hideJob?.cancel()
        hideJob = null
        stuckJob?.cancel()
        stuckJob = null
        torchCameras.clear()
        pressed = false
        _state.value = ExtraButtonPopState()
        appContext = null
        scope = null
    }

    /** Every down/up of the configured custom button, on the main thread. Repeated downs/ups are ignored. */
    fun onButton(isDown: Boolean, popAutoHideMs: Long) {
        val config = ExtraButtonStore.config.value
        if (!config.enabled || scope == null) return
        autoHideMs = popAutoHideMs
        if (isDown) {
            if (pressed) return
            pressed = true
            val now = SystemClock.uptimeMillis()
            secondOfDouble = lastTrigger == ExtraButtonTrigger.SINGLE && now - lastReleaseMs <= DOUBLE_PRESS_MS
            pressDownMs = now
            stuckJob?.cancel()
            stuckJob = scope?.launch {
                delay(STUCK_PRESS_MS)
                onButton(isDown = false, popAutoHideMs = autoHideMs)
            }
            if (!config.showIcons) {
                hideJob?.cancel()
                _state.value = ExtraButtonPopState(visible = true, icon = null)
            }
        } else {
            if (!pressed) return
            pressed = false
            stuckJob?.cancel()
            stuckJob = null
            lastReleaseMs = SystemClock.uptimeMillis()
            lastTrigger = triggerAt(lastReleaseMs)
            if (!config.showIcons || _state.value.visible) scheduleHide()
        }
    }

    private fun onDndMaybeChanged() {
        val on = readDnd() ?: return
        val before = dndOn
        dndOn = on
        if (before != null && before != on) onStateChanged(if (on) ExtraButtonIcon.DND_ON else ExtraButtonIcon.DND_OFF)
    }

    private fun onStateChanged(icon: ExtraButtonIcon) {
        val config = ExtraButtonStore.config.value
        if (!config.enabled || !config.showIcons || scope == null) return
        val now = SystemClock.uptimeMillis()
        if (!pressed && now - lastReleaseMs > ATTRIBUTION_WINDOW_MS) return
        iconShownMs = now
        val trigger = if (pressed) triggerAt(now) else lastTrigger
        appContext?.let { ExtraButtonStore.recordSeen(it, trigger, icon) }
        _state.value = ExtraButtonPopState(visible = true, icon = icon, trigger = trigger)
        if (pressed) hideJob?.cancel() else scheduleHide()
    }

    /** Press type of the current press (while held) or the one just released, at time [now]. */
    private fun triggerAt(now: Long): ExtraButtonTrigger = when {
        now - pressDownMs >= LONG_PRESS_MS -> ExtraButtonTrigger.LONG
        secondOfDouble -> ExtraButtonTrigger.DOUBLE
        else -> ExtraButtonTrigger.SINGLE
    }

    private fun scheduleHide() {
        val scope = scope ?: return
        hideJob?.cancel()
        val now = SystemClock.uptimeMillis()
        val hideAt = if (_state.value.icon != null) {
            max(now + MIN_ICON_AFTER_RELEASE_MS, iconShownMs + ICON_HOLD_MS)
        } else {
            now + autoHideMs
        }
        hideJob = scope.launch {
            delay(hideAt - now)
            // Keep the icon so it shrinks away with the pop; the next pop replaces it.
            _state.value = _state.value.copy(visible = false)
        }
    }

    private fun readDnd(): Boolean? = runCatching {
        val filter = notificationManager?.currentInterruptionFilter ?: return@runCatching null
        if (filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) null
        else filter != NotificationManager.INTERRUPTION_FILTER_ALL
    }.getOrNull()
}

/**
 * The ROM's own popup for the button is SystemUI's alert-slider dialog (TriStateUiControllerImpl). Its broadcast
 * receiver returns right away while Settings.System `alert_slider_notifications` is 0. Only shell/system may write
 * that key, so this goes through Shizuku or root; the value found before the first change is put back afterwards.
 */
object RomButtonPopup {
    private const val KEY = "alert_slider_notifications"
    private const val PREF_ORIGINAL = "popup_original"

    /** Blocking Shizuku / root shell calls: call off the main thread. True when the setting now matches [hide]. */
    fun apply(context: Context, hide: Boolean): Boolean {
        if (!PrivilegedAccess.isAvailable) return false
        val prefs = ExtraButtonStore.prefs(context)
        return if (hide) {
            if (!prefs.contains(PREF_ORIGINAL)) {
                val current = read() ?: return false
                prefs.edit().putString(PREF_ORIGINAL, current).commit()
            }
            PrivilegedAccess.run("settings put system $KEY 0")
            read() == "0"
        } else {
            val original = prefs.getString(PREF_ORIGINAL, null)?.toIntOrNull()
            if (original == null) {
                PrivilegedAccess.run("settings delete system $KEY")
            } else {
                PrivilegedAccess.run("settings put system $KEY $original")
            }
            val now = read() ?: return false
            val ok = if (original == null) now == "null" else now == original.toString()
            if (ok) prefs.edit().remove(PREF_ORIGINAL).commit()
            ok
        }
    }

    /** "null" when unset, null when Shizuku / root didn't answer. */
    private fun read(): String? = PrivilegedAccess.run("settings get system $KEY").trim().takeIf { it.isNotEmpty() }
}

private const val ICON_BUBBLE_DEPTH_DP = 32f
private const val ICON_BUBBLE_SPREAD_DP = 100f
private const val ICON_SIZE_DP = 20f

/**
 * Drawn inside the service's full-screen edge-pop window. [allowed] = edge pops on and allowed in this orientation.
 */
@Composable
fun ExtraButtonPopOverlay(settings: NudgeSettings, rotation: Int, allowed: Boolean) {
    val context = LocalContext.current
    val config by remember { ExtraButtonStore.load(context) }.collectAsState()
    val popState by ExtraButtonPop.state.collectAsState()
    val previewUntil by ExtraButtonStore.previewUntil.collectAsState()
    val previewTrigger by ExtraButtonStore.previewTrigger.collectAsState()
    val previewOff by ExtraButtonStore.previewOff.collectAsState()
    var previewing by remember { mutableStateOf(false) }

    LaunchedEffect(previewUntil) {
        val remaining = previewUntil - SystemClock.uptimeMillis()
        if (remaining > 0) {
            previewing = true
            delay(remaining)
        }
        previewing = false
    }

    val seenIcons by ExtraButtonStore.seenIcons.collectAsState()
    val showingPreview = popState.icon == null && previewing && config.showIcons
    val icon = popState.icon ?: if (showingPreview) {
        (seenIcons[previewTrigger] ?: ExtraButtonIcon.DND_ON).withOff(previewOff)
    } else {
        null
    }
    val trigger = if (showingPreview) previewTrigger else popState.trigger
    val customIcon = trigger?.let { PlusIcons.vector(config.iconIdFor(it, off = icon?.isOff == true)) }
    val customPainter = customIcon?.let { rememberVectorPainter(it) }
    val visible = config.enabled && allowed && (popState.visible || previewing)
    val progress = remember { Animatable(0f) }
    val iconProgress = remember { Animatable(0f) }

    LaunchedEffect(visible) {
        if (visible) {
            // Coming out from nothing: start directly at the final shape (bubble with icon, or small pop).
            if (progress.value < 0.05f) iconProgress.snapTo(if (icon != null) 1f else 0f)
            progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 950f))
        } else {
            progress.animateTo(0f, spring(dampingRatio = 0.92f, stiffness = 440f))
        }
    }
    LaunchedEffect(icon != null) {
        iconProgress.animateTo(
            if (icon != null) 1f else 0f,
            spring(dampingRatio = 0.68f, stiffness = 700f)
        )
    }

    val painters = mapOf(
        ExtraButtonIcon.DND_ON to rememberVectorPainter(Icons.Rounded.DoNotDisturbOn),
        ExtraButtonIcon.DND_OFF to rememberVectorPainter(Icons.Rounded.DoNotDisturbOff),
        ExtraButtonIcon.TORCH_ON to rememberVectorPainter(Icons.Rounded.FlashlightOn),
        ExtraButtonIcon.TORCH_OFF to rememberVectorPainter(Icons.Rounded.FlashlightOff)
    )
    val path = remember { Path() }
    val popColor = Color(settings.resolvedEdgePopColor)
    val iconColor = Color(settings.customAccentColor() ?: BackHookConfig.autoChevronColor(settings.resolvedEdgePopColor))
    val flatTop = settings.edgePopStyle == EdgePopStyle.FLAT_TOP

    Canvas(modifier = Modifier.fillMaxSize()) {
        val p = progress.value
        if (p <= 0.004f) return@Canvas
        val ip = iconProgress.value.coerceAtLeast(0f)
        val edge = EdgeOrientationMapper.resolvePhysicalEdge(config.side, rotation)
        val vertical = edge == ScreenEdge.LEFT || edge == ScreenEdge.RIGHT
        val axisLen = if (vertical) size.height else size.width

        val baseDepth = config.widthDp.dp.toPx()
        val baseSpread = config.heightDp.dp.toPx()
        val bubbleDepth = max(baseDepth, ICON_BUBBLE_DEPTH_DP.dp.toPx())
        val bubbleSpread = max(baseSpread, ICON_BUBBLE_SPREAD_DP.dp.toPx())
        val depth = (baseDepth + (bubbleDepth - baseDepth) * ip) * p
        val spread = (baseSpread + (bubbleSpread - baseSpread) * ip.coerceAtMost(1f)).coerceAtMost(axisLen)
        val rawCenter = EdgeOrientationMapper.computeElementCenterPx(config.yFraction, rotation, axisLen)
        val center = rawCenter.coerceIn(spread * 0.5f, axisLen - spread * 0.5f)
        val start = center - spread * 0.5f
        if (depth <= 0.25f) return@Canvas

        if (flatTop) {
            buildFlatTopEdgePopPath(path, size.width, size.height, start, start + spread, depth, edge)
            drawPath(path, popColor)
        } else if (vertical) {
            translate(left = 0f, top = start) {
                buildEdgePopPath(path, size.width, spread, depth, edge)
                drawPath(path, popColor)
            }
        } else {
            translate(left = start, top = 0f) {
                buildEdgePopPath(path, spread, size.height, depth, edge)
                drawPath(path, popColor)
            }
        }

        // A picked icon replaces the automatic one; in automatic on/off mode "off" changes show it faded.
        val painter = (customPainter ?: icon?.let { painters[it] }) ?: return@Canvas
        val offFade = if (customPainter != null && config.fadesOff(icon?.isOff == true)) 0.5f else 1f
        if (ip <= 0.01f) return@Canvas
        val iconPx = ICON_SIZE_DP.dp.toPx() * (0.6f + 0.4f * ip.coerceAtMost(1f))
        val inward = depth * 0.47f
        val cx = when (edge) {
            ScreenEdge.LEFT -> inward
            ScreenEdge.RIGHT -> size.width - inward
            else -> center
        }
        val cy = when (edge) {
            ScreenEdge.TOP -> inward
            ScreenEdge.BOTTOM -> size.height - inward
            else -> center
        }
        translate(left = cx - iconPx / 2f, top = cy - iconPx / 2f) {
            with(painter) {
                draw(
                    size = Size(iconPx, iconPx),
                    alpha = (ip * p * offFade).coerceIn(0f, 1f),
                    colorFilter = ColorFilter.tint(iconColor)
                )
            }
        }
    }
}
