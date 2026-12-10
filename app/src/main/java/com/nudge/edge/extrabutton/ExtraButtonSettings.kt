package com.nudge.edge.extrabutton

import androidx.compose.animation.AnimatedVisibility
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

/** Edge Pop tab: pop for the extra hardware button (personal build). */
@Composable
fun ExtraButtonPopCard(settings: NudgeSettings, repository: SettingsRepository) {
    val context = LocalContext.current
    val config by remember { ExtraButtonStore.load(context) }.collectAsState()
    val privileged by PrivilegedAccess.mode.collectAsState()
    val popupHidden by ExtraButtonStore.popupHidden.collectAsState()
    var scanning by remember { mutableStateOf(false) }

    // Icon mode replaces the ROM's own popup; everything else keeps it. Re-tried whenever Shizuku or root comes up.
    val wantPopupHidden = config.enabled && config.showIcons
    LaunchedEffect(wantPopupHidden, popupHidden, privileged) {
        if (wantPopupHidden != popupHidden && privileged != PrivilegedAccess.Mode.NONE) {
            val ok = withContext(Dispatchers.IO) { RomButtonPopup.apply(context, hide = wantPopupHidden) }
            if (ok) ExtraButtonStore.setPopupHidden(context, wantPopupHidden)
        }
    }

    fun update(transform: (ExtraButtonConfig) -> ExtraButtonConfig) = ExtraButtonStore.update(context, transform)
    fun updateAndPreview(transform: (ExtraButtonConfig) -> ExtraButtonConfig) {
        update(transform)
        ExtraButtonStore.preview()
    }

    val buttonLabel = customButtonDisplayLabel(
        source = settings.customButtonSource,
        keyCode = settings.customButtonKeyCode,
        scanCode = settings.customButtonScanCode,
        label = settings.customButtonLabel
    )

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
                        text = "Edge pop for an extra hardware button, like the OnePlus Plus Key",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { checked -> update { it.copy(enabled = checked) } }
                )
            }

            AnimatedVisibility(visible = config.enabled) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                                text = "Same button as the Custom Button triggers in the Actions tab",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (buttonLabel != null) {
                            TextButton(onClick = { repository.setCustomButton(keyCode = 0, scanCode = 0, label = "") }) {
                                Text("Clear")
                            }
                        }
                        OutlinedButton(onClick = { scanning = true }) { Text("Detect") }
                    }
                    if (privileged == PrivilegedAccess.Mode.NONE) {
                        Text(
                            text = "Neither Shizuku nor root is available. If your ROM handles the button itself, it can only be seen through Shizuku or root.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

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
                            onClick = { updateAndPreview { it.copy(side = EdgeSide.LEFT) } },
                            label = { Text("Left") }
                        )
                        FilterChip(
                            selected = config.side == EdgeSide.RIGHT,
                            onClick = { updateAndPreview { it.copy(side = EdgeSide.RIGHT) } },
                            label = { Text("Right") }
                        )
                    }

                    val percent = (config.yFraction * 100f).roundToInt()
                    InlineStepperSlider(
                        title = "Position",
                        valueLabel = "$percent% from top",
                        value = config.yFraction * 100f,
                        valueRange = 0f..100f,
                        onValueChange = { v -> updateAndPreview { it.copy(yFraction = v.roundToInt() / 100f) } },
                        onStepDown = { updateAndPreview { it.copy(yFraction = (percent - 1).coerceAtLeast(0) / 100f) } },
                        onStepUp = { updateAndPreview { it.copy(yFraction = (percent + 1).coerceAtMost(100) / 100f) } }
                    )
                    val widthRange = ExtraButtonConfig.MIN_WIDTH_DP..ExtraButtonConfig.MAX_WIDTH_DP
                    InlineStepperSlider(
                        title = "Depth",
                        valueLabel = "${config.widthDp.roundToInt()} dp",
                        value = config.widthDp,
                        valueRange = widthRange,
                        onValueChange = { v -> updateAndPreview { it.copy(widthDp = v.roundToInt().toFloat()) } },
                        onStepDown = { updateAndPreview { it.copy(widthDp = (it.widthDp - 1f).coerceIn(widthRange)) } },
                        onStepUp = { updateAndPreview { it.copy(widthDp = (it.widthDp + 1f).coerceIn(widthRange)) } }
                    )
                    val heightRange = ExtraButtonConfig.MIN_HEIGHT_DP..ExtraButtonConfig.MAX_HEIGHT_DP
                    InlineStepperSlider(
                        title = "Height",
                        valueLabel = "${config.heightDp.roundToInt()} dp",
                        value = config.heightDp,
                        valueRange = heightRange,
                        onValueChange = { v -> updateAndPreview { it.copy(heightDp = v.roundToInt().toFloat()) } },
                        onStepDown = { updateAndPreview { it.copy(heightDp = (it.heightDp - 2f).coerceIn(heightRange)) } },
                        onStepUp = { updateAndPreview { it.copy(heightDp = (it.heightDp + 2f).coerceIn(heightRange)) } }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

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
                            onCheckedChange = { checked -> updateAndPreview { it.copy(showIcons = checked) } }
                        )
                    }

                    if (wantPopupHidden != popupHidden) {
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

                    TextButton(
                        onClick = { ExtraButtonStore.preview() },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Preview") }
                }
            }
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
