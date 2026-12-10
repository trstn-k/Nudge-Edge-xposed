package com.nudge.edge.ui.plus

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.nudge.edge.extrabutton.ExtraButtonStore
import com.nudge.edge.model.EdgeSide
import com.nudge.edge.model.HardwareTrigger
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.ui.plus.components.RowGroup
import com.nudge.edge.ui.plus.components.SettingsRow
import com.nudge.edge.xposed.BackHookStore
import com.nudge.edge.xposed.HookFeatures

/** Features tab: one row per feature, in the order of the plan; each opens the feature's page. */
@Composable
fun FeaturesScreen() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val context = LocalContext.current
    val extra by remember { ExtraButtonStore.load(context) }.collectAsState()
    val back by remember { BackHookStore.state(context) }.collectAsState()
    val dndReady = rememberDndReady(s)
    val backProblem = rememberXposedProblem(HookFeatures.BACK)
    val brightProblem = rememberXposedProblem(HookFeatures.BRIGHTNESS)

    PlusPage {
        RowGroup {
            SettingsRow(
                icon = Icons.Rounded.RadioButtonChecked,
                title = "Edge Pops",
                summary = edgePopsSummary(s, extra.enabled),
                onClick = { env.nav.open(PlusRoutes.EDGE_POPS) }
            )
            SettingsRow(
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                title = "Volume Slider",
                summary = if (s.enableVolumeSliderHud) {
                    "On · ${sideName(s.effectiveHudEdgeSide)} edge · ${if (s.floatingMode) "Floating" else "Attached"}"
                } else {
                    "Off"
                },
                onClick = { env.nav.open(PlusRoutes.VOLUME_SLIDER) }
            )
            SettingsRow(
                icon = Icons.Rounded.Tune,
                title = "Audio Mixer",
                summary = when {
                    !s.enableVolumeSliderHud -> "Needs the volume slider"
                    s.isAudioMixerAttachedToSlider -> "Attached to slider"
                    else -> "Floating"
                },
                dimmed = !s.enableVolumeSliderHud,
                onClick = { env.nav.open(PlusRoutes.AUDIO_MIXER) }
            )
            SettingsRow(
                icon = Icons.Rounded.DoNotDisturbOn,
                title = "DND / Silent Panel",
                summary = when {
                    !s.enableDndToggle -> "Off"
                    !dndReady -> "Needs Do Not Disturb access"
                    else -> "On · Trigger: ${triggerName(s.dndTrigger)}"
                },
                dimmed = s.enableDndToggle && !dndReady,
                onClick = { env.nav.open(PlusRoutes.DND) }
            )
            SettingsRow(
                icon = Icons.Rounded.Apps,
                title = "Actions Panel",
                summary = if (s.enableActionsPanel) {
                    "On · Trigger: ${triggerName(s.modesTrigger)}"
                } else {
                    "Off"
                },
                onClick = { env.nav.open(PlusRoutes.ACTIONS) }
            )
            SettingsRow(
                icon = Icons.Rounded.Swipe,
                title = "Persistent Nudges",
                summary = if (s.enablePersistentNudges) {
                    val n = s.persistentNudges.count { it.enabled }
                    "On · $n ${if (n == 1) "nudge" else "nudges"}"
                } else {
                    "Off"
                },
                onClick = { env.nav.open(PlusRoutes.NUDGES) }
            )
            SettingsRow(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                title = "Back Gesture",
                summary = backProblem?.text ?: if (back.enabled) "On · Vector module active" else "Off",
                dimmed = backProblem != null,
                badge = "Xposed",
                onClick = { env.nav.open(PlusRoutes.BACK_GESTURE) }
            )
            SettingsRow(
                icon = Icons.Rounded.BrightnessMedium,
                title = "Brightness Swipe",
                summary = brightProblem?.text ?: if (back.brightness.enabled) "On · status bar" else "Off",
                dimmed = brightProblem != null,
                badge = "Xposed",
                onClick = { env.nav.open(PlusRoutes.BRIGHTNESS) }
            )
        }
    }
}

internal fun sideName(side: EdgeSide) = if (side == EdgeSide.RIGHT) "Right" else "Left"

internal fun triggerName(trigger: HardwareTrigger) =
    if (trigger == HardwareTrigger.NONE) "none" else trigger.displayName

private fun edgePopsSummary(s: NudgeSettings, extraButton: Boolean): String {
    if (!s.isEdgePopMasterEnabled) return "Off"
    val parts = buildList {
        add("Volume")
        if (s.enablePowerButtonPop) add("Power")
        if (extraButton) add("Extra button")
    }
    return "On · " + parts.joinToString(", ")
}
