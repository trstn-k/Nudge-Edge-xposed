package com.nudge.edge.xposed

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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.ui.settings.InlineStepperSlider
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Edge Pop tab (next to Back Gesture Pop): status-bar brightness swipe, a Vector-module feature (hook version 5+).
 * Its settings travel to System UI in the back-gesture config string; colors follow the back pop.
 */
@Composable
fun BrightnessSwipeCard(settings: NudgeSettings) {
    val context = LocalContext.current
    val state by remember { BackHookStore.state(context) }.collectAsState()
    val granted by BackHookStore.granted.collectAsState()
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    BackHookStatusEffect()
    BackHookSyncEffect(settings, state, granted)

    val config = state.brightness
    fun update(transform: (BrightnessSwipeConfig) -> BrightnessSwipeConfig) =
        BackHookStore.update(context) { it.copy(brightness = transform(it.brightness).sanitized()) }

    val feature = heartbeat?.feature(HookFeatures.BRIGHTNESS)
    val unsupported = feature?.state == HookFeatureStatus.State.UNSUPPORTED
    val hookTooOld = heartbeat != null && heartbeat!!.hookVersion < BrightnessSwipeContract.MIN_HOOK_VERSION
    val available = heartbeat != null && !unsupported
    val hint = when {
        unsupported -> "Not supported on this ROM: ${feature?.detail.orEmpty().ifBlank { "status bar not found" }}"
        heartbeat == null -> "Needs root + Vector (Xposed module), set up in Settings tab → Vector Module. " +
            "Everything else works without it."
        !granted -> "Needs setup: Settings tab → Vector Module"
        hookTooOld -> "Restart System UI once to load it: Settings tab → Vector Module → Restart"
        heartbeat?.isFromCurrentBoot != true -> "Vector module not active: Settings tab → Vector Module"
        heartbeat!!.hookVersion < BrightnessSwipeContract.OPTIONS_HOOK_VERSION ->
            "Restart System UI once to load take-over sensitivity and slider position: Settings tab → Vector Module → Restart"
        else -> null
    }
    val switchEnabled = available || config.enabled

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Status-Bar Brightness Swipe",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Swipe sideways along the status bar to change brightness; swiping down still " +
                            "opens the shade (Vector module)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hint != null) {
                        Text(text = hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { checked -> update { it.copy(enabled = checked) } },
                    enabled = switchEnabled
                )
            }

            AnimatedVisibility(visible = config.enabled) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    DpSlider("Slider length", config.lengthDp, BrightnessSwipeConfig.MIN_LENGTH_DP..BrightnessSwipeConfig.MAX_LENGTH_DP, 10f) { v ->
                        update { it.copy(lengthDp = v) }
                    }
                    DpSlider("Slider thickness", config.thicknessDp, BrightnessSwipeConfig.MIN_THICKNESS_DP..BrightnessSwipeConfig.MAX_THICKNESS_DP, 2f) { v ->
                        update { it.copy(thicknessDp = v) }
                    }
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
                    Text(
                        text = "How soon a sideways drag becomes a brightness swipe. Higher reacts to shorter, more " +
                            "diagonal drags; lower needs a longer, flatter drag and leaves more to the shade.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    BrightnessPositionChooser(
                        coverStatusBar = config.coverStatusBar,
                        onChange = { cover -> update { it.copy(coverStatusBar = cover) } }
                    )
                    DpSlider("Left dead zone", config.deadZoneLeftDp, 0f..BrightnessSwipeConfig.MAX_DEAD_ZONE_DP, 4f) { v ->
                        update { it.copy(deadZoneLeftDp = v) }
                    }
                    DpSlider("Right dead zone", config.deadZoneRightDp, 0f..BrightnessSwipeConfig.MAX_DEAD_ZONE_DP, 4f) { v ->
                        update { it.copy(deadZoneRightDp = v) }
                    }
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
                    SettingSwitchRow(
                        title = "Allow on lock screen",
                        subtitle = "Also when the device is locked",
                        checked = config.onLockScreen,
                        onCheckedChange = { checked -> update { it.copy(onLockScreen = checked) } }
                    )
                    Text(
                        text = "Colors follow the back-gesture pop (Slider HUD tab → Colors).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DpSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onChange: (Float) -> Unit
) {
    InlineStepperSlider(
        title = title,
        valueLabel = "${value.roundToInt()} dp",
        value = value,
        valueRange = range,
        onValueChange = { v -> onChange(((v / step).roundToInt() * step).coerceIn(range)) },
        onStepDown = { onChange((value - step).coerceIn(range)) },
        onStepUp = { onChange((value + step).coerceIn(range)) }
    )
}

/** "1.0× · normal" style label for the take-over sensitivity. */
internal fun takeoverLabel(value: Float): String {
    val word = when {
        value < 0.85f -> "later"
        value > 1.15f -> "sooner"
        else -> "normal"
    }
    return String.format(Locale.ROOT, "%.1f× · %s", value, word)
}

/** Where the brightness pill sits: below the status bar (default) or over it. */
@Composable
internal fun BrightnessPositionChooser(coverStatusBar: Boolean, onChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = "Slider position", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !coverStatusBar,
                onClick = { onChange(false) },
                label = { Text("Below the status bar") }
            )
            FilterChip(
                selected = coverStatusBar,
                onClick = { onChange(true) },
                label = { Text("Over the status bar") }
            )
        }
        Text(
            text = if (coverStatusBar) {
                "The pop covers the status bar; your finger may hide part of the slider."
            } else {
                "The slider sits just below the status bar, so your finger doesn't cover it."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
