package com.nudge.edge.xposed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.ui.plus.AppearanceLinkRow
import com.nudge.edge.ui.plus.DpStepper
import com.nudge.edge.ui.plus.LocalPlusEnv
import com.nudge.edge.ui.plus.PlusPage
import com.nudge.edge.ui.plus.PlusRoutes
import com.nudge.edge.ui.plus.PlusTab
import com.nudge.edge.ui.plus.components.MasterSwitchBanner
import com.nudge.edge.ui.plus.components.PlusCard
import com.nudge.edge.ui.plus.components.PlusNote
import com.nudge.edge.ui.plus.components.PlusSwitchRow
import com.nudge.edge.ui.plus.components.RequirementRow
import com.nudge.edge.ui.plus.components.SectionHeader
import com.nudge.edge.ui.plus.rememberXposedProblem
import com.nudge.edge.ui.settings.InlineStepperSlider
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Keeps System UI's config in step with the app (settings, colors, light/dark), for the whole Nudge+ UI. The old
 * tab layout only did this while one of the back-gesture cards was on screen.
 */
@Composable
fun PlusBackHookSync(settings: NudgeSettings) {
    val context = LocalContext.current
    val state by remember { BackHookStore.state(context) }.collectAsState()
    val granted by BackHookStore.granted.collectAsState()
    BackHookStatusEffect()
    BackHookSyncEffect(settings, state, granted)
}

/** Hook status on a feature page, or what is missing (with a jump to Settings → Xposed module). */
@Composable
private fun HookRequirement(feature: String) {
    val env = LocalPlusEnv.current
    val problem = rememberXposedProblem(feature)
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    val status = heartbeat?.feature(feature)
    if (problem == null && status != null) {
        PlusCard {
            FeatureStatusLine(
                name = if (feature == HookFeatures.BACK) "Back gesture hook" else "Brightness swipe hook",
                status = status
            )
        }
    }
    when {
        problem != null -> RequirementRow(
            text = problem.text,
            buttonLabel = if (problem.fixInSettings) "Set up" else null,
            onClick = if (problem.fixInSettings) ({ env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_XPOSED) }) else null
        )
        feature == HookFeatures.BRIGHTNESS && heartbeat != null &&
            heartbeat!!.hookVersion < BrightnessSwipeContract.OPTIONS_HOOK_VERSION -> RequirementRow(
            text = "Restart System UI once to load the newest options",
            buttonLabel = "Open",
            onClick = { env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_XPOSED) }
        )
    }
}

@Composable
fun BackGesturePage() {
    val env = LocalPlusEnv.current
    val context = LocalContext.current
    val state by remember { BackHookStore.state(context) }.collectAsState()
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    val unsupported = heartbeat?.feature(HookFeatures.BACK)?.state == HookFeatureStatus.State.UNSUPPORTED
    val available = heartbeat != null && !unsupported

    PlusPage {
        MasterSwitchBanner(
            title = "Use back gesture pop",
            checked = state.enabled,
            onCheckedChange = { checked -> BackHookStore.update(context) { it.copy(enabled = checked) } },
            description = "Replaces System UI's floating back arrow with an edge pop that grows out of the screen " +
                "edge while you swipe back. Needs root and the Vector (Xposed) module; everything else in Nudge+ " +
                "works without it.",
            enabled = available || state.enabled
        )
        HookRequirement(HookFeatures.BACK)
        if (!state.enabled) return@PlusPage

        SectionHeader("Shape")
        BackGestureShapeCard(env.settings)
        SectionHeader("Colors")
        AppearanceLinkRow("Back pop, chevron and glow colors are in Appearance")
    }
}

@Composable
fun BrightnessSwipePage() {
    val context = LocalContext.current
    val state by remember { BackHookStore.state(context) }.collectAsState()
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    val unsupported = heartbeat?.feature(HookFeatures.BRIGHTNESS)?.state == HookFeatureStatus.State.UNSUPPORTED
    val available = heartbeat != null && !unsupported
    val config = state.brightness
    fun update(transform: (BrightnessSwipeConfig) -> BrightnessSwipeConfig) =
        BackHookStore.update(context) { it.copy(brightness = transform(it.brightness).sanitized()) }

    PlusPage {
        MasterSwitchBanner(
            title = "Use brightness swipe",
            checked = config.enabled,
            onCheckedChange = { checked -> update { it.copy(enabled = checked) } },
            description = "Swipe sideways along the status bar to change brightness; swiping down still opens the " +
                "shade. Needs root and the Vector (Xposed) module.",
            enabled = available || config.enabled
        )
        HookRequirement(HookFeatures.BRIGHTNESS)
        if (!config.enabled) return@PlusPage

        SectionHeader("Swipe")
        PlusCard {
            val sensRange = BrightnessSwipeConfig.MIN_SENSITIVITY..BrightnessSwipeConfig.MAX_SENSITIVITY
            InlineStepperSlider(
                title = "Sensitivity",
                valueLabel = String.format(Locale.ROOT, "%.1f×", config.sensitivity),
                value = config.sensitivity,
                valueRange = sensRange,
                onValueChange = { v -> update { it.copy(sensitivity = (v * 10f).roundToInt() / 10f) } },
                onStepDown = { update { it.copy(sensitivity = (config.sensitivity - 0.1f).coerceIn(sensRange)) } },
                onStepUp = { update { it.copy(sensitivity = (config.sensitivity + 0.1f).coerceIn(sensRange)) } }
            )
            PlusNote("1× = one slider length covers the whole brightness range.")
            val takeRange = BrightnessSwipeConfig.MIN_TAKEOVER..BrightnessSwipeConfig.MAX_TAKEOVER
            InlineStepperSlider(
                title = "Take-over sensitivity",
                valueLabel = takeoverLabel(config.takeover),
                value = config.takeover,
                valueRange = takeRange,
                onValueChange = { v -> update { it.copy(takeover = (v * 10f).roundToInt() / 10f) } },
                onStepDown = { update { it.copy(takeover = (config.takeover - 0.1f).coerceIn(takeRange)) } },
                onStepUp = { update { it.copy(takeover = (config.takeover + 0.1f).coerceIn(takeRange)) } }
            )
            PlusNote(
                "How soon a sideways drag becomes a brightness swipe. Higher reacts to shorter, more diagonal " +
                    "drags; lower needs a longer, flatter drag and leaves more to the shade."
            )
        }

        SectionHeader("Dead zones")
        PlusCard {
            DpStepper("Left dead zone", config.deadZoneLeftDp, 0f..BrightnessSwipeConfig.MAX_DEAD_ZONE_DP, 4f) { v ->
                update { it.copy(deadZoneLeftDp = v) }
            }
            DpStepper("Right dead zone", config.deadZoneRightDp, 0f..BrightnessSwipeConfig.MAX_DEAD_ZONE_DP, 4f) { v ->
                update { it.copy(deadZoneRightDp = v) }
            }
            PlusNote("Swipes that start this close to a screen corner are left to System UI.")
        }

        SectionHeader("Pop & slider")
        PlusCard {
            BrightnessPositionChooser(
                coverStatusBar = config.coverStatusBar,
                onChange = { cover -> update { it.copy(coverStatusBar = cover) } }
            )
            DpStepper(
                "Pop depth", config.popDepthDp,
                BrightnessSwipeConfig.MIN_POP_DEPTH_DP..BrightnessSwipeConfig.MAX_POP_DEPTH_DP, 2f
            ) { v -> update { it.copy(popDepthDp = v) } }
            DpStepper(
                "Slider length", config.lengthDp,
                BrightnessSwipeConfig.MIN_LENGTH_DP..BrightnessSwipeConfig.MAX_LENGTH_DP, 10f
            ) { v -> update { it.copy(lengthDp = v) } }
            DpStepper(
                "Slider thickness", config.thicknessDp,
                BrightnessSwipeConfig.MIN_THICKNESS_DP..BrightnessSwipeConfig.MAX_THICKNESS_DP, 2f
            ) { v -> update { it.copy(thicknessDp = v) } }
            PlusNote(
                "The pop spans the whole screen width and stays put. Pop depth sets how far it reaches down, also " +
                    "less than the status bar; length and thickness size the brightness bar inside it (a shallow pop " +
                    "makes the bar thinner to fit)."
            )
        }

        SectionHeader("Corner correction")
        PlusCard {
            val view = LocalView.current
            val density = view.resources.displayMetrics.density
            val autoDp = remember(view) {
                (screenCornerRadiusPx(view.display, view.resources) / density).roundToInt().toFloat()
            }
            PlusSwitchRow(
                title = "Match screen corners",
                subtitle = if (autoDp > 0f) {
                    "Automatic: keeps the pop ${autoDp.roundToInt()} dp in from each side, your screen's corner radius"
                } else {
                    "Automatic: this screen reports no rounded corners, so the pop starts at the edges"
                },
                checked = config.cornerAuto,
                onCheckedChange = { auto ->
                    update { if (auto) it.copy(cornerAuto = true) else it.copy(cornerAuto = false, cornerInsetDp = autoDp) }
                }
            )
            if (!config.cornerAuto) {
                DpStepper(
                    "Corner correction", config.cornerInsetDp,
                    BrightnessSwipeConfig.MIN_CORNER_INSET_DP..BrightnessSwipeConfig.MAX_CORNER_INSET_DP, 1f
                ) { v -> update { it.copy(cornerInsetDp = v) } }
            }
            PlusNote(
                "Where the pop's curved sides leave the edge, measured from each screen side. Larger values move " +
                    "the curves further in, clear of the rounded corners; negative values start them off-screen."
            )
        }

        SectionHeader("Behavior")
        PlusCard {
            val hideRange = BrightnessSwipeConfig.MIN_HIDE_DELAY_MS.toFloat()..BrightnessSwipeConfig.MAX_HIDE_DELAY_MS.toFloat()
            InlineStepperSlider(
                title = "Hide delay",
                valueLabel = String.format(Locale.ROOT, "%.1f s", config.hideDelayMs / 1000f),
                value = config.hideDelayMs.toFloat(),
                valueRange = hideRange,
                onValueChange = { v -> update { it.copy(hideDelayMs = ((v / 100f).roundToInt() * 100)) } },
                onStepDown = { update { it.copy(hideDelayMs = config.hideDelayMs - 100) } },
                onStepUp = { update { it.copy(hideDelayMs = config.hideDelayMs + 100) } }
            )
            PlusSwitchRow(
                title = "Allow on lock screen",
                subtitle = "Also when the device is locked; may do nothing if your ROM uses a separate lock-screen status bar",
                checked = config.onLockScreen,
                onCheckedChange = { checked -> update { it.copy(onLockScreen = checked) } }
            )
        }

        SectionHeader("Colors")
        AppearanceLinkRow("Follows the back pop colors in Appearance")
    }
}
