package com.nudge.edge.ui.plus

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nudge.edge.extrabutton.customButtonDisplayLabel
import com.nudge.edge.model.CustomMode
import com.nudge.edge.model.HardwareTrigger
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.model.PersistentNudge
import com.nudge.edge.model.PersistentNudgeAction
import com.nudge.edge.model.ScreenEdge
import com.nudge.edge.ui.plus.components.AdvancedSection
import com.nudge.edge.ui.plus.components.MasterSwitchBanner
import com.nudge.edge.ui.plus.components.PlusNote
import com.nudge.edge.ui.plus.components.RequirementRow
import com.nudge.edge.ui.plus.components.RowGroup
import com.nudge.edge.ui.plus.components.SectionHeader
import com.nudge.edge.ui.plus.components.SettingsRow
import com.nudge.edge.ui.settings.ActionsPanelCard
import com.nudge.edge.ui.settings.DndPanelCard
import com.nudge.edge.ui.settings.EditCustomModeDialog
import com.nudge.edge.ui.settings.NudgeConfigItemCard
import com.nudge.edge.ui.settings.PersistentNudgesCard

private val CUSTOM_TRIGGERS = setOf(
    HardwareTrigger.CUSTOM_BTN_SINGLE,
    HardwareTrigger.CUSTOM_BTN_DOUBLE,
    HardwareTrigger.CUSTOM_BTN_LONG
)

private fun customButtonSet(s: NudgeSettings) =
    customButtonDisplayLabel(s.customButtonSource, s.customButtonKeyCode, s.customButtonScanCode, s.customButtonLabel) != null

/**
 * Notes under a trigger picker: custom-button triggers link to the one place where the button is detected, and the
 * simultaneous-press timeout (shared by DND and Actions) now lives in Settings → Hardware buttons.
 */
@Composable
private fun TriggerLinks(trigger: HardwareTrigger) {
    val env = LocalPlusEnv.current
    val s = env.settings
    if (trigger in CUSTOM_TRIGGERS) {
        if (customButtonSet(s)) {
            RowGroup {
                SettingsRow(
                    icon = Icons.Rounded.Swipe,
                    title = "Custom button",
                    summary = customButtonDisplayLabel(s.customButtonSource, s.customButtonKeyCode, s.customButtonScanCode, s.customButtonLabel),
                    onClick = { env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_BUTTONS) }
                )
            }
        } else {
            RequirementRow(
                text = "No custom button set",
                buttonLabel = "Set up",
                onClick = { env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_BUTTONS) }
            )
        }
    }
    if (trigger == HardwareTrigger.BOTH_VOLUME_SHORT) {
        RowGroup {
            SettingsRow(
                icon = Icons.Rounded.Swipe,
                title = "Simultaneous press timeout",
                summary = "${s.simultaneousPressTimeoutMs} ms · in Settings → Hardware buttons",
                onClick = { env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_BUTTONS) }
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// DND / Silent panel

@Composable
private fun DndParts(vararg parts: PlusPart) {
    val env = LocalPlusEnv.current
    DndPanelCard(settings = env.settings, repository = env.repository, plusParts = parts.toSet())
}

@Composable
internal fun DndPage() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    val ready = rememberDndReady(s)
    PlusPage {
        MasterSwitchBanner(
            title = "Use DND / Silent panel",
            checked = s.enableDndToggle,
            onCheckedChange = r::setEnableDndToggle,
            description = "A small panel at the screen edge to switch between Sound, Vibrate and Silent, or turn " +
                "Do Not Disturb on and off, opened with a hardware button shortcut."
        )
        if (!s.enableDndToggle) return@PlusPage
        if (!ready) {
            RequirementRow(
                text = "Needs Do Not Disturb access (or Shizuku/root for DND)",
                buttonLabel = "Fix",
                onClick = { env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_PERMISSIONS) }
            )
        }
        SectionHeader("Mode")
        DndParts(PlusPart.DND_MODE)
        SectionHeader("Trigger")
        DndParts(PlusPart.DND_TRIGGER)
        TriggerLinks(s.dndTrigger)
        SectionHeader("Position")
        DndParts(PlusPart.DND_POSITION)
        SectionHeader("Landscape")
        DndParts(PlusPart.DND_LANDSCAPE)
        SectionHeader("Size")
        DndParts(PlusPart.DND_SIZE, PlusPart.DND_LABELS)
        SectionHeader("Behavior")
        DndParts(PlusPart.DND_TIMEOUT)
        SectionHeader("Haptics")
        HapticsCard(Triple("DND / Silent panel haptics", s.dndPanelHapticsEnabled, r::setDndPanelHapticsEnabled))
        AdvancedSection(subtitle = "Icon size, fluidity") {
            DpStepper("Icon size", s.dndIconSizeDp, NudgeSettings.MIN_ICON_SIZE_DP..NudgeSettings.MAX_ICON_SIZE_DP) {
                r.setDndIconSizeDp(it)
            }
            FluidityStepper(s.dndPanelFluidityPercent, r::setDndPanelFluidityPercent)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Actions panel

@Composable
internal fun ActionsPage() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    var editingMode by remember { mutableStateOf<CustomMode?>(null) }
    var addingMode by remember { mutableStateOf(false) }

    @Composable
    fun Parts(vararg parts: PlusPart) {
        ActionsPanelCard(
            settings = s,
            repository = r,
            onAddMode = { addingMode = true },
            onEditMode = { editingMode = it },
            onDeleteMode = { r.deleteCustomMode(it.id) },
            onMoveUp = { index -> r.reorderCustomMode(index, index - 1) },
            onMoveDown = { index -> r.reorderCustomMode(index, index + 1) },
            plusParts = parts.toSet()
        )
    }

    PlusPage {
        MasterSwitchBanner(
            title = "Use Actions panel",
            checked = s.enableActionsPanel,
            onCheckedChange = r::setEnableActionsPanel,
            description = "A wheel of actions at the screen edge, opened with a hardware button shortcut. Picking an " +
                "action tells your automation app (Modes & Routines, Tasker, MacroDroid, …) what to run."
        )
        if (!s.enableActionsPanel) {
            Parts(PlusPart.ACTIONS_HOWTO)
            return@PlusPage
        }
        Parts(PlusPart.ACTIONS_HOWTO)
        SectionHeader("Trigger")
        Parts(PlusPart.ACTIONS_TRIGGER)
        TriggerLinks(s.modesTrigger)
        SectionHeader("Actions")
        Parts(PlusPart.ACTIONS_MODES)
        SectionHeader("Position")
        Parts(PlusPart.ACTIONS_POSITION)
        SectionHeader("Landscape")
        Parts(PlusPart.ACTIONS_LANDSCAPE)
        SectionHeader("Size")
        Parts(PlusPart.ACTIONS_SIZE, PlusPart.ACTIONS_LABELS)
        SectionHeader("Behavior")
        Parts(PlusPart.ACTIONS_TIMEOUT)
        SectionHeader("Haptics")
        HapticsCard(Triple("Actions panel haptics", s.actionsPanelHapticsEnabled, r::setActionsPanelHapticsEnabled))
        AdvancedSection(subtitle = "Icon size, icon spacing, fluidity") {
            DpStepper("Icon size", s.actionsIconSizeDp, NudgeSettings.MIN_ICON_SIZE_DP..NudgeSettings.MAX_ICON_SIZE_DP) {
                r.setActionsIconSizeDp(it)
            }
            DpStepper(
                "Icon spacing", s.actionsIconSpacingDp,
                NudgeSettings.MIN_ACTIONS_ICON_SPACING_DP..NudgeSettings.MAX_ACTIONS_ICON_SPACING_DP
            ) { r.setActionsIconSpacingDp(it) }
            FluidityStepper(s.actionsPanelFluidityPercent, r::setActionsPanelFluidityPercent)
        }
    }

    if (addingMode) {
        EditCustomModeDialog(
            mode = null,
            onDismiss = { addingMode = false },
            onSave = { newMode ->
                r.addCustomMode(newMode)
                addingMode = false
            }
        )
    }
    editingMode?.let { mode ->
        EditCustomModeDialog(
            mode = mode,
            onDismiss = { editingMode = null },
            onSave = { updated ->
                r.updateCustomMode(updated)
                editingMode = null
            }
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Persistent nudges

@Composable
internal fun PersistentNudgesPage() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    PlusPage {
        MasterSwitchBanner(
            title = "Use persistent nudges",
            checked = s.enablePersistentNudges,
            onCheckedChange = r::setEnablePersistentNudges,
            description = "Persistent flat-top edge triggers. Swiping from a nudge runs a selected action."
        )
        if (!s.enablePersistentNudges) return@PlusPage

        SectionHeader("Nudges")
        RowGroup {
            s.persistentNudges.forEachIndexed { index, nudge ->
                SettingsRow(
                    icon = Icons.Rounded.Swipe,
                    title = "Nudge ${index + 1}",
                    summary = (if (nudge.enabled) "" else "Off · ") + nudge.action.displayName + " · " +
                        edgeName(nudge.edge) + " · " + percent(nudge.yFraction),
                    dimmed = !nudge.enabled,
                    onClick = { env.nav.open(PlusRoutes.nudge(nudge.id)) }
                )
            }
        }
        if (s.persistentNudges.size < 10) {
            OutlinedButton(
                onClick = {
                    // Same new nudge as upstream's "Add Nudge" button.
                    val count = s.persistentNudges.size
                    r.addPersistentNudge(
                        PersistentNudge(
                            id = "nudge_${System.currentTimeMillis()}",
                            enabled = true,
                            edge = if (count % 2 == 1) ScreenEdge.LEFT else ScreenEdge.RIGHT,
                            yFraction = (0.25f + (count * 0.20f)).coerceIn(0.1f, 0.9f),
                            displayOnLandscape = false,
                            action = PersistentNudgeAction.VOLUME_SLIDER_HUD
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(imageVector = Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Add Nudge (${s.persistentNudges.size}/10)", fontWeight = FontWeight.SemiBold)
            }
        }

        SectionHeader("Size & look")
        PersistentNudgesCard(settings = s, repository = r, plusParts = setOf(PlusPart.PN_SIZE))
        SectionHeader("Haptics")
        HapticsCard(Triple("Nudge haptics", s.nudgeHapticsEnabled, r::setNudgeHapticsEnabled))
    }
}

private fun edgeName(edge: ScreenEdge) = when (edge) {
    ScreenEdge.LEFT -> "Left"
    ScreenEdge.RIGHT -> "Right"
    ScreenEdge.TOP -> "Top"
    ScreenEdge.BOTTOM -> "Bottom"
}

/** One nudge: upstream's nudge card (edge, landscape, action, apps, Open Apps menu sizing) on its own page. */
@Composable
internal fun PersistentNudgeItemPage(id: String) {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    val index = s.persistentNudges.indexOfFirst { it.id == id }
    PlusPage {
        if (index < 0) {
            PlusNote("This nudge was deleted.")
            return@PlusPage
        }
        val nudge = s.persistentNudges[index]
        NudgeConfigItemCard(
            index = index,
            nudge = nudge,
            settings = s,
            repository = r,
            canDelete = s.persistentNudges.size > 1,
            onUpdate = { updated -> r.updatePersistentNudge(updated) },
            onDelete = {
                env.nav.back()
                r.deletePersistentNudge(nudge.id)
            }
        )
    }
}
