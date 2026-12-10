package com.nudge.edge.extrabutton

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DoNotDisturbOff
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import com.nudge.edge.plus.PlusIconPickerSheet
import com.nudge.edge.plus.PlusIcons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nudge.edge.data.SettingsRepository
import com.nudge.edge.model.EdgeSide
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.model.TriggerSource
import com.nudge.edge.plus.PrivilegedAccess
import com.nudge.edge.ui.settings.CustomButtonScannerDialog
import com.nudge.edge.ui.settings.InlineStepperSlider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Edge Pop tab: pop for the extra hardware button (personal build). The Nudge+ UI uses the sections one by one. */
@Composable
fun ExtraButtonPopCard(settings: NudgeSettings, repository: SettingsRepository) {
    val context = LocalContext.current
    val config by remember { ExtraButtonStore.load(context) }.collectAsState()
    ExtraButtonPopupEffect()

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Extra Button Pop",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = EXTRA_BUTTON_DESCRIPTION,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { checked -> ExtraButtonStore.update(context) { it.copy(enabled = checked) } }
                )
            }

            AnimatedVisibility(visible = config.enabled) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExtraButtonButtonRow(settings = settings, repository = repository, onOpenHardwareButtons = null)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ExtraButtonPositionControls()
                    ExtraButtonSizeControls()
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ExtraButtonIconControls(settings = settings)
                    ExtraButtonPreviewButton(modifier = Modifier.align(Alignment.End))
                }
            }
        }
    }
}

internal const val EXTRA_BUTTON_DESCRIPTION = "Edge pop for an extra hardware button, like the OnePlus Plus Key"

/**
 * Icon Pop replaces the ROM's own popup; everything else keeps it. Re-tried whenever Shizuku or root comes up.
 * Call it once on every screen that shows extra-button settings.
 */
@Composable
fun ExtraButtonPopupEffect() {
    val context = LocalContext.current
    val config by remember { ExtraButtonStore.load(context) }.collectAsState()
    val privileged by PrivilegedAccess.mode.collectAsState()
    val popupHidden by ExtraButtonStore.popupHidden.collectAsState()
    val wantPopupHidden = config.enabled && config.showIcons
    LaunchedEffect(wantPopupHidden, popupHidden, privileged) {
        if (wantPopupHidden != popupHidden && privileged != PrivilegedAccess.Mode.NONE) {
            val ok = withContext(Dispatchers.IO) { RomButtonPopup.apply(context, hide = wantPopupHidden) }
            if (ok) ExtraButtonStore.setPopupHidden(context, wantPopupHidden)
        }
    }
}

/**
 * Which button is used. With [onOpenHardwareButtons] (Nudge+ UI) it links to the one place where the button is
 * detected; without it, it has its own Detect / Clear buttons.
 */
@Composable
fun ExtraButtonButtonRow(
    settings: NudgeSettings,
    repository: SettingsRepository,
    onOpenHardwareButtons: (() -> Unit)?
) {
    val privileged by PrivilegedAccess.mode.collectAsState()
    var scanning by remember { mutableStateOf(false) }
    val buttonLabel = customButtonDisplayLabel(
        source = settings.customButtonSource,
        keyCode = settings.customButtonKeyCode,
        scanCode = settings.customButtonScanCode,
        label = settings.customButtonLabel
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (buttonLabel != null) "Button: $buttonLabel" else "No button set",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (buttonLabel != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                )
                Text(
                    text = if (onOpenHardwareButtons != null) {
                        "The custom button from Settings → Hardware buttons"
                    } else {
                        "Same button as the Custom Button triggers in the Actions tab"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (onOpenHardwareButtons != null) {
                OutlinedButton(onClick = onOpenHardwareButtons) { Text(if (buttonLabel != null) "Change" else "Set up") }
            } else {
                if (buttonLabel != null) {
                    TextButton(onClick = { repository.setCustomButton(keyCode = 0, scanCode = 0, label = "") }) {
                        Text("Clear")
                    }
                }
                OutlinedButton(onClick = { scanning = true }) { Text("Detect") }
            }
        }
        if (privileged == PrivilegedAccess.Mode.NONE) {
            Text(
                text = "Neither Shizuku nor root is available. If your ROM handles the button itself, it can only be seen through Shizuku or root.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
    if (scanning) {
        CustomButtonScannerDialog(
            currentButtonLabel = settings.customButtonLabel,
            onDismiss = { scanning = false },
            onButtonDetected = { trigger ->
                repository.setCustomHardwareButton(trigger)
                scanning = false
            }
        )
    }
}

private fun updateAndPreview(context: android.content.Context, transform: (ExtraButtonConfig) -> ExtraButtonConfig) {
    ExtraButtonStore.update(context, transform)
    ExtraButtonStore.preview()
}

/** Edge and position of the pop (portrait), with a live preview. */
@Composable
fun ExtraButtonPositionControls() {
    val context = LocalContext.current
    val config by remember { ExtraButtonStore.load(context) }.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Edge",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = config.side == EdgeSide.LEFT,
                onClick = { updateAndPreview(context) { it.copy(side = EdgeSide.LEFT) } },
                label = { Text("Left") }
            )
            FilterChip(
                selected = config.side == EdgeSide.RIGHT,
                onClick = { updateAndPreview(context) { it.copy(side = EdgeSide.RIGHT) } },
                label = { Text("Right") }
            )
        }
        val percent = (config.yFraction * 100f).roundToInt()
        InlineStepperSlider(
            title = "Position",
            valueLabel = "$percent% from top",
            value = config.yFraction * 100f,
            valueRange = 0f..100f,
            onValueChange = { v -> updateAndPreview(context) { it.copy(yFraction = v.roundToInt() / 100f) } },
            onStepDown = { updateAndPreview(context) { it.copy(yFraction = (percent - 1).coerceAtLeast(0) / 100f) } },
            onStepUp = { updateAndPreview(context) { it.copy(yFraction = (percent + 1).coerceAtMost(100) / 100f) } }
        )
    }
}

/** Depth and height of the pop, with a live preview. */
@Composable
fun ExtraButtonSizeControls() {
    val context = LocalContext.current
    val config by remember { ExtraButtonStore.load(context) }.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val widthRange = ExtraButtonConfig.MIN_WIDTH_DP..ExtraButtonConfig.MAX_WIDTH_DP
        InlineStepperSlider(
            title = "Depth",
            valueLabel = "${config.widthDp.roundToInt()} dp",
            value = config.widthDp,
            valueRange = widthRange,
            onValueChange = { v -> updateAndPreview(context) { it.copy(widthDp = v.roundToInt().toFloat()) } },
            onStepDown = { updateAndPreview(context) { it.copy(widthDp = (it.widthDp - 1f).coerceIn(widthRange)) } },
            onStepUp = { updateAndPreview(context) { it.copy(widthDp = (it.widthDp + 1f).coerceIn(widthRange)) } }
        )
        val heightRange = ExtraButtonConfig.MIN_HEIGHT_DP..ExtraButtonConfig.MAX_HEIGHT_DP
        InlineStepperSlider(
            title = "Height",
            valueLabel = "${config.heightDp.roundToInt()} dp",
            value = config.heightDp,
            valueRange = heightRange,
            onValueChange = { v -> updateAndPreview(context) { it.copy(heightDp = v.roundToInt().toFloat()) } },
            onStepDown = { updateAndPreview(context) { it.copy(heightDp = (it.heightDp - 2f).coerceIn(heightRange)) } },
            onStepUp = { updateAndPreview(context) { it.copy(heightDp = (it.heightDp + 2f).coerceIn(heightRange)) } }
        )
    }
}

/**
 * Icon Pop switch, the icon per press type, and (advanced) separate icons for "turned on" / "turned off".
 * [advancedHeader] lets the Nudge+ UI draw its own collapsible Advanced section around the on/off part.
 */
@Composable
fun ExtraButtonIconControls(
    settings: NudgeSettings,
    advancedSection: (@Composable (content: @Composable () -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val config by remember { ExtraButtonStore.load(context) }.collectAsState()
    val popupHidden by ExtraButtonStore.popupHidden.collectAsState()
    val seenIcons by ExtraButtonStore.seenIcons.collectAsState()
    var picking by remember { mutableStateOf<Pair<ExtraButtonTrigger, Boolean>?>(null) }
    val wantPopupHidden = config.enabled && config.showIcons

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Icon Pop",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (config.showIcons) {
                        "Pops out with what the press did (Do Not Disturb or flashlight) and hides your ROM's popup"
                    } else {
                        "Small pop while pressed; your ROM's popup stays"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = config.showIcons,
                onCheckedChange = { checked -> updateAndPreview(context) { it.copy(showIcons = checked) } }
            )
        }

        if (config.enabled && wantPopupHidden != popupHidden) {
            Text(
                text = if (wantPopupHidden) {
                    "Your ROM's popup still shows: hiding it needs Shizuku or root"
                } else {
                    "Your ROM's popup is still hidden: restoring it needs Shizuku or root"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        AnimatedVisibility(visible = config.showIcons) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (config.separateOnOff) "Icon when turned on" else "Icon per press",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (config.separateOnOff) {
                        "Shown when the press turned something on. Default shows what was turned on."
                    } else {
                        "Default shows what the press changed (Do Not Disturb or flashlight). " +
                            "A picked icon is shown instead, faded when the press turned something off."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (trigger in ExtraButtonTrigger.entries) {
                    TriggerIconRow(
                        trigger = trigger,
                        action = triggerActionLabel(trigger, settings),
                        iconId = config.triggerIcons[trigger],
                        seen = seenIcons[trigger]?.withOff(false),
                        onClick = { picking = trigger to false }
                    )
                }

                val onOff: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Separate on/off icons",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (config.separateOnOff) {
                                        "Pick one icon for turning on and one for turning off"
                                    } else {
                                        "Off: automatic, one icon per press, faded when something was turned off"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = config.separateOnOff,
                                onCheckedChange = { checked ->
                                    ExtraButtonStore.update(context) { it.copy(separateOnOff = checked) }
                                    ExtraButtonStore.preview(ExtraButtonTrigger.SINGLE, off = checked)
                                }
                            )
                        }
                        AnimatedVisibility(visible = config.separateOnOff) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Icon when turned off",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                for (trigger in ExtraButtonTrigger.entries) {
                                    TriggerIconRow(
                                        trigger = trigger,
                                        action = triggerActionLabel(trigger, settings),
                                        iconId = config.triggerOffIcons[trigger],
                                        seen = (seenIcons[trigger] ?: ExtraButtonIcon.DND_ON).withOff(true),
                                        onClick = { picking = trigger to true }
                                    )
                                }
                            }
                        }
                    }
                }
                if (advancedSection != null) {
                    advancedSection(onOff)
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    onOff()
                }
            }
        }
    }

    picking?.let { (trigger, off) ->
        val seen = seenIcons[trigger]
        PlusIconPickerSheet(
            title = if (config.separateOnOff) {
                "${trigger.label}: ${if (off) "turned off" else "turned on"}"
            } else {
                "${trigger.label} icon"
            },
            selectedId = if (off) config.triggerOffIcons[trigger] else config.triggerIcons[trigger],
            defaultIcon = defaultTriggerIcon(if (off) (seen ?: ExtraButtonIcon.DND_ON).withOff(true) else seen?.withOff(false)),
            defaultLabel = "Default",
            onPick = { id ->
                ExtraButtonStore.update(context) { c ->
                    if (off) {
                        c.copy(triggerOffIcons = if (id == null) c.triggerOffIcons - trigger else c.triggerOffIcons + (trigger to id))
                    } else {
                        c.copy(triggerIcons = if (id == null) c.triggerIcons - trigger else c.triggerIcons + (trigger to id))
                    }
                }
                ExtraButtonStore.preview(trigger, off = off)
                picking = null
            },
            onDismiss = { picking = null }
        )
    }
}

/** Shows the pop for 1.5 s with the single-press icon. */
@Composable
fun ExtraButtonPreviewButton(modifier: Modifier = Modifier) {
    TextButton(onClick = { ExtraButtonStore.preview(ExtraButtonTrigger.SINGLE) }, modifier = modifier) { Text("Preview") }
}

/**
 * Name of the assigned custom button, or null when none is set. Follows the rule the service uses to match it:
 * a button seen through Shizuku (`getevent -ql`) matches by scan code or by key name, and `getevent` prints known keys by
 * name (`KEY_F13`, …) with no scan code. (`NudgeSettings.customButtonTrigger` needs a scan code there, which made the card
 * show "No button set" for such buttons.)
 */
internal fun customButtonDisplayLabel(source: String, keyCode: Int, scanCode: Int, label: String): String? {
    val viaShizuku = source == TriggerSource.SHIZUKU_GETEVENT.name
    val assigned = if (viaShizuku) scanCode != 0 || label.isNotBlank() else keyCode != 0 || scanCode != 0
    if (!assigned) return null
    return label.takeIf { it.isNotBlank() }
        ?: if (keyCode != 0) "Key code $keyCode" else "Scan code $scanCode"
}

/** One press type: its icon (picked or Default), what the press does, and a tap opens the icon picker. */
@Composable
private fun TriggerIconRow(
    trigger: ExtraButtonTrigger,
    action: String,
    iconId: String?,
    seen: ExtraButtonIcon?,
    onClick: () -> Unit
) {
    val vector = PlusIcons.vector(iconId) ?: defaultTriggerIcon(seen)
    val iconLabel = iconId?.let { PlusIcons.label(it) } ?: when (seen) {
        ExtraButtonIcon.DND_ON -> "Default (Do Not Disturb)"
        ExtraButtonIcon.DND_OFF -> "Default (Do Not Disturb off)"
        ExtraButtonIcon.TORCH_ON -> "Default (flashlight)"
        ExtraButtonIcon.TORCH_OFF -> "Default (flashlight off)"
        null -> "Default"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = vector,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = trigger.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = "$action · $iconLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = "Change ${trigger.label.lowercase()} icon",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** What a press type does: a Nudge panel assigned in the Actions tab, or whatever the ROM maps to the button. */
private fun triggerActionLabel(trigger: ExtraButtonTrigger, settings: NudgeSettings): String = when {
    settings.enableDndToggle && settings.dndTrigger == trigger.hardwareTrigger -> "Nudge+: DND / Silent panel"
    settings.enableActionsPanel && settings.modesTrigger == trigger.hardwareTrigger -> "Nudge+: Actions panel"
    else -> "Your ROM's action"
}

/** The Default icon: what this press type changed last time, or a neutral icon before the first press. */
internal fun defaultTriggerIcon(seen: ExtraButtonIcon?): ImageVector = when (seen) {
    ExtraButtonIcon.DND_ON -> Icons.Rounded.DoNotDisturbOn
    ExtraButtonIcon.DND_OFF -> Icons.Rounded.DoNotDisturbOff
    ExtraButtonIcon.TORCH_ON -> Icons.Rounded.FlashlightOn
    ExtraButtonIcon.TORCH_OFF -> Icons.Rounded.FlashlightOff
    null -> Icons.Rounded.TouchApp
}
