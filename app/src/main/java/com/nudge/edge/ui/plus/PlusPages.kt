package com.nudge.edge.ui.plus

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.SmartButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.nudge.edge.extrabutton.EXTRA_BUTTON_DESCRIPTION
import com.nudge.edge.extrabutton.ExtraButtonButtonRow
import com.nudge.edge.extrabutton.ExtraButtonIconControls
import com.nudge.edge.extrabutton.ExtraButtonPositionControls
import com.nudge.edge.extrabutton.ExtraButtonPreviewButton
import com.nudge.edge.extrabutton.ExtraButtonSizeControls
import com.nudge.edge.extrabutton.ExtraButtonStore
import com.nudge.edge.extrabutton.customButtonDisplayLabel
import com.nudge.edge.model.EdgePopStyle
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.model.PreviewTarget
import com.nudge.edge.plus.PrivilegedAccess
import com.nudge.edge.ui.plus.components.AdvancedSection
import com.nudge.edge.ui.plus.components.MasterSwitchBanner
import com.nudge.edge.ui.plus.components.PlusCard
import com.nudge.edge.ui.plus.components.PlusNote
import com.nudge.edge.ui.plus.components.PlusSwitchRow
import com.nudge.edge.ui.plus.components.RequirementRow
import com.nudge.edge.ui.plus.components.RowGroup
import com.nudge.edge.ui.plus.components.SectionHeader
import com.nudge.edge.ui.plus.components.SettingsRow
import com.nudge.edge.ui.settings.InlineStepperSlider
import com.nudge.edge.ui.settings.PopSetupTab
import com.nudge.edge.ui.settings.SliderHudTab
import kotlin.math.roundToInt

/** Which page a route opens. */
@Composable
fun PlusPageFor(route: String) {
    when (route) {
        PlusRoutes.EDGE_POPS -> EdgePopsPage()
        PlusRoutes.POP_VOLUME -> VolumePopsPage()
        PlusRoutes.POP_POWER -> PowerPopPage()
        PlusRoutes.POP_EXTRA -> ExtraButtonPage()
        PlusRoutes.VOLUME_SLIDER -> VolumeSliderPage()
        PlusRoutes.AUDIO_MIXER -> AudioMixerPage()
        PlusRoutes.DND -> DndPage()
        PlusRoutes.ACTIONS -> ActionsPage()
        PlusRoutes.NUDGES -> PersistentNudgesPage()
        PlusRoutes.BACK_GESTURE -> com.nudge.edge.xposed.BackGesturePage()
        PlusRoutes.BRIGHTNESS -> com.nudge.edge.xposed.BrightnessSwipePage()
        PlusRoutes.S_ACCESS -> AccessPage()
        PlusRoutes.S_PERMISSIONS -> PermissionsPage()
        PlusRoutes.S_BUTTONS -> HardwareButtonsPage()
        PlusRoutes.S_XPOSED -> XposedModulePage()
        PlusRoutes.S_HAPTICS -> HapticsPage()
        PlusRoutes.S_CLOAKED -> CloakedAppsPage()
        PlusRoutes.S_UPDATES -> UpdatesPage()
        PlusRoutes.S_ABOUT -> AboutPage()
        else -> {
            val id = PlusRoutes.nudgeId(route)
            if (id != null) PersistentNudgeItemPage(id) else PlusPage { Text("This page doesn't exist anymore.") }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Shared bits

/** Draws parts of the upstream Edge Pop tab. */
@Composable
internal fun PopParts(vararg parts: PlusPart) {
    val env = LocalPlusEnv.current
    PopSetupTab(
        settings = env.settings,
        portraitAxisDp = env.portraitAxisDp,
        repository = env.repository,
        plusParts = parts.toSet()
    )
}

/** Draws parts of the upstream Slider HUD tab. */
@Composable
internal fun HudParts(vararg parts: PlusPart) {
    val env = LocalPlusEnv.current
    SliderHudTab(
        settings = env.settings,
        portraitAxisDp = env.portraitAxisDp,
        landscapeAxisDp = env.landscapeAxisDp,
        musicMaxVolume = env.musicMaxVolume,
        repository = env.repository,
        plusParts = parts.toSet()
    )
}

/** One haptics switch per feature page; greyed out while haptics are off in Settings → Haptics. */
@Composable
internal fun HapticsCard(vararg rows: Triple<String, Boolean, (Boolean) -> Unit>) {
    val env = LocalPlusEnv.current
    val master = env.settings.hapticsEnabled
    PlusCard {
        for ((title, checked, onChange) in rows) {
            PlusSwitchRow(title = title, subtitle = null, checked = checked, onCheckedChange = onChange, enabled = master)
        }
        if (!master) {
            Text(
                text = "Haptics are off for all of Nudge: Settings → Haptics",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 0–100 % stepper for the hidden "fluidity" settings (how soft the shape morphs). */
@Composable
internal fun FluidityStepper(value: Int, onChange: (Int) -> Unit) {
    InlineStepperSlider(
        title = "Fluidity",
        valueLabel = "$value%",
        value = value.toFloat(),
        valueRange = 0f..100f,
        onValueChange = { onChange(it.roundToInt()) },
        onStepDown = { onChange((value - 5).coerceIn(0, 100)) },
        onStepUp = { onChange((value + 5).coerceIn(0, 100)) }
    )
}

/** A dp stepper with a fixed step, for the Advanced sections. */
@Composable
internal fun DpStepper(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float = 1f,
    onChange: (Float) -> Unit
) {
    InlineStepperSlider(
        title = title,
        valueLabel = "${value.roundToInt()} dp",
        value = value.coerceIn(range),
        valueRange = range,
        onValueChange = { onChange(((it / step).roundToInt() * step).coerceIn(range)) },
        onStepDown = { onChange((value - step).coerceIn(range)) },
        onStepUp = { onChange((value + step).coerceIn(range)) }
    )
}

/** Row that jumps to the Appearance tab (colors and edge-pop style live there). */
@Composable
internal fun AppearanceLinkRow(summary: String) {
    val env = LocalPlusEnv.current
    RowGroup {
        SettingsRow(
            icon = Icons.Rounded.Palette,
            title = "Colors & style",
            summary = summary,
            onClick = { env.nav.openOn(PlusTab.APPEARANCE, null) }
        )
    }
}

internal fun percent(fraction: Float) = "${(fraction * 100f).roundToInt()}%"

// ---------------------------------------------------------------------------------------------------------------
// Edge Pops

@Composable
private fun EdgePopsPage() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    val context = LocalContext.current
    val extra by remember { ExtraButtonStore.load(context) }.collectAsState()
    val extraButtonSet = customButtonDisplayLabel(s.customButtonSource, s.customButtonKeyCode, s.customButtonScanCode, s.customButtonLabel) != null

    PlusPage(preview = PreviewTarget.POP_BOTH) {
        MasterSwitchBanner(
            title = "Use Edge Pops",
            checked = s.isEdgePopMasterEnabled,
            onCheckedChange = r::setIsEdgePopMasterEnabled,
            description = "Edge pops are small bumps that grow out of the screen edge next to the button you press: " +
                "volume, power and an extra button."
        )
        if (!s.isEdgePopMasterEnabled) return@PlusPage

        SectionHeader("General")
        PopParts(PlusPart.POP_EDGE_SIDE, PlusPart.POP_TIMEOUT, PlusPart.POP_LANDSCAPE)

        SectionHeader("Pops")
        RowGroup {
            SettingsRow(
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                title = "Volume buttons",
                summary = "Up ${percent(s.volumeUpYFraction)} · Down ${percent(s.volumeDownYFraction)} · " +
                    "${s.popWidthDp.roundToInt()} × ${s.popHeightDp.roundToInt()} dp",
                onClick = { env.nav.open(PlusRoutes.POP_VOLUME) }
            )
            SettingsRow(
                icon = Icons.Rounded.PowerSettingsNew,
                title = "Power button",
                summary = if (s.enablePowerButtonPop) "On · ${percent(s.powerButtonYFraction)}" else "Off",
                onClick = { env.nav.open(PlusRoutes.POP_POWER) }
            )
            SettingsRow(
                icon = Icons.Rounded.SmartButton,
                title = "Extra button",
                summary = when {
                    !extra.enabled -> "Off"
                    !extraButtonSet -> "No button set"
                    else -> "On · ${sideName(extra.side)} edge · ${percent(extra.yFraction)}"
                },
                dimmed = extra.enabled && !extraButtonSet,
                onClick = { env.nav.open(PlusRoutes.POP_EXTRA) }
            )
        }

        SectionHeader("Style")
        AppearanceLinkRow(
            if (s.edgePopStyle == EdgePopStyle.FLAT_TOP) "Flat top · colors in Appearance" else "Rounded · colors in Appearance"
        )

        SectionHeader("Haptics")
        HapticsCard(Triple("Edge pop haptics", s.edgePopHapticsEnabled, r::setEdgePopHapticsEnabled))

        AdvancedSection(subtitle = "Fluidity") {
            FluidityStepper(s.edgePopFluidityPercent, r::setEdgePopFluidityPercent)
            PlusNote("How softly the pops morph in and out.")
        }
    }
}

@Composable
private fun VolumePopsPage() {
    PlusPage(preview = PreviewTarget.POP_BOTH) {
        SectionHeader("Position & size")
        PopParts(PlusPart.POP_VOLUME)
    }
}

@Composable
private fun PowerPopPage() {
    PlusPage(preview = PreviewTarget.POP_POWER) {
        PopParts(PlusPart.POP_POWER)
    }
}

@Composable
private fun ExtraButtonPage() {
    val env = LocalPlusEnv.current
    val context = LocalContext.current
    val config by remember { ExtraButtonStore.load(context) }.collectAsState()
    PlusPage {
        MasterSwitchBanner(
            title = "Use extra button pop",
            checked = config.enabled,
            onCheckedChange = { checked -> ExtraButtonStore.update(context) { it.copy(enabled = checked) } },
            description = "$EXTRA_BUTTON_DESCRIPTION. It shows what the press did, for example Do Not Disturb or " +
                "the flashlight."
        )
        if (!config.enabled) return@PlusPage

        SectionHeader("Button")
        PlusCard {
            ExtraButtonButtonRow(
                settings = env.settings,
                repository = env.repository,
                onOpenHardwareButtons = { env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_BUTTONS) }
            )
        }
        SectionHeader("Position")
        PlusCard { ExtraButtonPositionControls() }
        SectionHeader("Size")
        PlusCard { ExtraButtonSizeControls() }
        SectionHeader("Icons")
        PlusCard {
            ExtraButtonIconControls(
                settings = env.settings,
                advancedSection = { content ->
                    AdvancedSection(subtitle = "Separate on/off icons") { content() }
                }
            )
        }
        ExtraButtonPreviewButton()
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Volume Slider

@Composable
private fun VolumeSliderPage() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    val privileged by PrivilegedAccess.mode.collectAsState()
    PlusPage(preview = PreviewTarget.HUD) {
        MasterSwitchBanner(
            title = "Use custom volume slider",
            checked = s.enableVolumeSliderHud,
            onCheckedChange = r::setEnableVolumeSliderHud,
            description = "Nudge's own volume slider at the screen edge, instead of the system volume panel."
        )
        if (!s.enableVolumeSliderHud) {
            HudParts(PlusPart.HUD_WHEN_OFF)
            return@PlusPage
        }

        SectionHeader("Trigger")
        HudParts(PlusPart.HUD_TRIGGER_MODE)
        HudParts(PlusPart.HUD_SHOW_DELAY)

        SectionHeader("Position")
        HudParts(PlusPart.HUD_EDGE_SIDE, PlusPart.HUD_STYLE)
        PlusCard {
            PlusSwitchRow(
                title = "Same side as edge pops",
                subtitle = "Picking a side above turns this off",
                checked = s.hudSideSynced,
                onCheckedChange = r::setHudSideSynced
            )
        }
        HudParts(PlusPart.HUD_POSITION)

        SectionHeader("Size & look")
        HudParts(PlusPart.HUD_SIZE)
        AppearanceLinkRow("Slider colors are in Appearance")

        SectionHeader("Behavior")
        HudParts(PlusPart.HUD_AUTO_HIDE)
        HudParts(PlusPart.HUD_COUNTER)

        SectionHeader("Thin HUD")
        HudParts(PlusPart.HUD_THIN)

        SectionHeader("Per-app volume")
        if (privileged == PrivilegedAccess.Mode.NONE) {
            RequirementRow(
                text = "Needs Shizuku or root",
                buttonLabel = "Set up",
                onClick = { env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_ACCESS) }
            )
        }
        HudParts(PlusPart.HUD_PER_APP)

        SectionHeader("Landscape")
        HudParts(PlusPart.HUD_LANDSCAPE)

        SectionHeader("Haptics")
        HapticsCard(
            Triple("Slider haptics", s.volumeSliderHapticsEnabled, r::setVolumeSliderHapticsEnabled),
            Triple("Switch modes via sound icon", s.soundIconModeSwitchHapticsEnabled, r::setSoundIconModeSwitchHapticsEnabled)
        )

        AdvancedSection(subtitle = "Fluidity, pill blur") {
            FluidityStepper(s.volumeSliderFluidityPercent, r::setVolumeSliderFluidityPercent)
            DpStepper("Pill blur", s.volumeSliderPillBlurDp, 0f..30f) { r.setVolumeSliderPillBlurDp(it) }
            PlusNote("Pill blur blurs what's behind the slider pill itself (separate from the window blur above).")
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Audio Mixer

@Composable
private fun AudioMixerPage() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    PlusPage {
        PlusCard {
            Text(
                text = "The audio mixer shows a slider per sound channel (media, ring, notifications, alarm, call). " +
                    "Open it by tapping the speaker icon at the end of the volume slider, or with a persistent nudge " +
                    "set to \"Show Audio Mixer\".",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!s.enableVolumeSliderHud) {
            RequirementRow(
                text = "The mixer belongs to the volume slider, which is off",
                buttonLabel = "Open",
                onClick = { env.nav.open(PlusRoutes.VOLUME_SLIDER) }
            )
            return@PlusPage
        }

        SectionHeader("Layout")
        HudParts(PlusPart.MIXER_LAYOUT)

        SectionHeader("Behavior")
        HudParts(PlusPart.MIXER_CALL)

        AdvancedSection(subtitle = "Manual size") {
            PlusSwitchRow(
                title = "Manual size",
                subtitle = "Off: the mixer sizes itself from the volume slider and the scale above",
                checked = s.isAudioMixerManuallySized,
                onCheckedChange = r::setIsAudioMixerManuallySized
            )
            if (s.isAudioMixerManuallySized) {
                Column {
                    DpStepper(
                        "Popup width", s.audioMixerPopupWidthDp,
                        NudgeSettings.MIN_AUDIO_MIXER_POPUP_WIDTH_DP..NudgeSettings.MAX_AUDIO_MIXER_POPUP_WIDTH_DP, 2f
                    ) { r.setAudioMixerPopupWidthDp(it) }
                    DpStepper(
                        "Popup height", s.audioMixerPopupHeightDp,
                        NudgeSettings.MIN_AUDIO_MIXER_POPUP_HEIGHT_DP..NudgeSettings.MAX_AUDIO_MIXER_POPUP_HEIGHT_DP, 2f
                    ) { r.setAudioMixerPopupHeightDp(it) }
                    DpStepper(
                        "Pill width", s.audioMixerPillWidthDp,
                        NudgeSettings.MIN_AUDIO_MIXER_PILL_WIDTH_DP..NudgeSettings.MAX_AUDIO_MIXER_PILL_WIDTH_DP
                    ) { r.setAudioMixerPillWidthDp(it) }
                    DpStepper(
                        "Pill height", s.audioMixerPillHeightDp,
                        NudgeSettings.MIN_AUDIO_MIXER_PILL_HEIGHT_DP..NudgeSettings.MAX_AUDIO_MIXER_PILL_HEIGHT_DP, 2f
                    ) { r.setAudioMixerPillHeightDp(it) }
                    DpStepper(
                        "Pill spacing", s.audioMixerPillSpacingDp,
                        NudgeSettings.MIN_AUDIO_MIXER_PILL_SPACING_DP..NudgeSettings.MAX_AUDIO_MIXER_PILL_SPACING_DP
                    ) { r.setAudioMixerPillSpacingDp(it) }
                }
            }
        }
    }
}
