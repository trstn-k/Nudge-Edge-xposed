package com.nudge.edge.xposed

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.model.customAccentColor
import com.nudge.edge.model.hudColors
import com.nudge.edge.ui.settings.ColorCardExtras
import com.nudge.edge.ui.settings.ExtraColorSlot
import com.nudge.edge.ui.settings.InlineStepperSlider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/*
 * Back-gesture settings, split over the existing tabs:
 *  - Edge Pop tab:   [BackGestureToggleCard]           on/off
 *  - Slider HUD tab: [BackGestureShapeCard]            depth, height, chevron, glow
 *                    [rememberBackGestureColorExtras]  bulge / chevron / glow rows in the Colors card
 *  - Settings tab:   [VectorModuleCard]                module status, permission, debug log, restart
 * All of them share BackHookStore, and every one keeps SystemUI's config in sync while it is on screen.
 */

/** Edge Pop tab: turns the Nudge-style back gesture on or off. */
@Composable
fun BackGestureToggleCard(settings: NudgeSettings) {
    val context = LocalContext.current
    val state by remember { BackHookStore.state(context) }.collectAsState()
    val granted by BackHookStore.granted.collectAsState()
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    val navMode by BackHookStore.navMode.collectAsState()
    BackHookStatusEffect()
    BackHookSyncEffect(settings, state, granted)

    val feature = heartbeat?.feature(HookFeatures.BACK)
    val unsupported = feature?.state == HookFeatureStatus.State.UNSUPPORTED
    // Without the module (no root / Xposed) the switch would do nothing: explain instead. It can still be turned off.
    val available = heartbeat != null && !unsupported
    val setupHint = when {
        unsupported -> "Not supported on this ROM: ${feature?.detail.orEmpty().ifBlank { "System UI's back arrow wasn't found" }}"
        heartbeat == null -> "Needs root + Vector (Xposed module), set up in Settings tab → Vector Module. " +
            "Everything else works without it."
        !granted -> "Needs setup: Settings tab → Vector Module"
        heartbeat?.isFromCurrentBoot != true -> "Vector module not active: Settings tab → Vector Module"
        navMode != null && navMode != NavigationMode.GESTURE -> "Inactive: only works with gesture navigation"
        else -> null
    }
    val switchEnabled = available || state.enabled

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        onClick = { BackHookStore.update(context) { it.copy(enabled = !it.enabled) } },
        enabled = switchEnabled,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Back Gesture Pop",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Replace the system back arrow with an edge pop (Vector module)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (setupHint != null) {
                    Text(
                        text = setupHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = state.enabled,
                onCheckedChange = { checked -> BackHookStore.update(context) { it.copy(enabled = checked) } },
                enabled = switchEnabled
            )
        }
    }
}

/** Slider HUD tab: shape of the back-gesture pop. */
@Composable
fun BackGestureShapeCard(settings: NudgeSettings) {
    val context = LocalContext.current
    val state by remember { BackHookStore.state(context) }.collectAsState()
    val granted by BackHookStore.granted.collectAsState()
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    BackHookStatusEffect()
    BackHookSyncEffect(settings, state, granted)
    val unsupported = heartbeat?.feature(HookFeatures.BACK)?.state == HookFeatureStatus.State.UNSUPPORTED

    fun update(transform: (BackHookUiState) -> BackHookUiState) = BackHookStore.update(context, transform)
    val protRange = BackHookConfig.MIN_PROTRUSION_DP..BackHookConfig.MAX_PROTRUSION_DP
    val heightRange = BackHookConfig.MIN_HEIGHT_DP..BackHookConfig.MAX_HEIGHT_DP

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column {
                Text(
                    text = "Back Gesture Shape",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        heartbeat == null -> "Curve of the back-gesture pop (needs root + the Vector module)"
                        unsupported -> "Curve of the back-gesture pop (not supported on this ROM)"
                        state.enabled -> "Curve of the back-gesture pop"
                        else -> "Curve of the back-gesture pop (turned off in the Edge Pop tab)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            InlineStepperSlider(
                title = "Depth",
                valueLabel = "${state.protrusionDp.roundToInt()} dp",
                value = state.protrusionDp,
                valueRange = protRange,
                onValueChange = { v -> update { it.copy(protrusionDp = v.roundToInt().toFloat()) } },
                onStepDown = { update { it.copy(protrusionDp = (it.protrusionDp - 1f).coerceIn(protRange)) } },
                onStepUp = { update { it.copy(protrusionDp = (it.protrusionDp + 1f).coerceIn(protRange)) } }
            )
            InlineStepperSlider(
                title = "Height",
                valueLabel = "${state.heightDp.roundToInt()} dp",
                value = state.heightDp,
                valueRange = heightRange,
                onValueChange = { v -> update { it.copy(heightDp = v.roundToInt().toFloat()) } },
                onStepDown = { update { it.copy(heightDp = (it.heightDp - 5f).coerceIn(heightRange)) } },
                onStepUp = { update { it.copy(heightDp = (it.heightDp + 5f).coerceIn(heightRange)) } }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            SettingSwitchRow(
                title = "Chevron",
                subtitle = "Small arrow inside the pop",
                checked = state.chevron,
                onCheckedChange = { checked -> update { it.copy(chevron = checked) } }
            )
            SettingSwitchRow(
                title = "Glow",
                subtitle = "Soft glow along the pop's outline",
                checked = state.glow,
                onCheckedChange = { checked -> update { it.copy(glow = checked) } }
            )
        }
    }
}

/**
 * Slider HUD tab: the back-gesture rows of the unified Colors card. Simple mode needs no rows of its own
 * (base and accent already cover the pop), advanced mode gets bulge, chevron and glow.
 */
@Composable
fun rememberBackGestureColorExtras(settings: NudgeSettings): ColorCardExtras {
    val context = LocalContext.current
    val state by remember { BackHookStore.state(context) }.collectAsState()
    val granted by BackHookStore.granted.collectAsState()
    BackHookStatusEffect()
    BackHookSyncEffect(settings, state, granted)

    val light = settings.lightMode
    val hud = settings.hudColors()
    val custom = state.customColors(light)
    val resolved = state.resolvedColors(settings, light)
    val chevronDefault = settings.customAccentColor() ?: BackHookConfig.autoChevronColor(resolved.bulge)
    fun edit(transform: (BackPopCustomColors) -> BackPopCustomColors) =
        BackHookStore.update(context) { it.withCustomColors(light, transform) }

    return ColorCardExtras(
        advancedSlots = listOf(
            ExtraColorSlot(
                key = "back_bulge",
                title = "Back pop",
                subtitle = "Back-gesture pop (default: housing color)",
                argb = resolved.bulge,
                defaultArgb = hud.housing,
                isCustom = custom.bulge != null,
                onChange = { argb -> edit { it.copy(bulge = argb) } }
            ),
            ExtraColorSlot(
                key = "back_chevron",
                title = "Back chevron",
                subtitle = "Arrow inside the back pop (default: fill color, or automatic)",
                argb = resolved.chevron ?: BackHookConfig.autoChevronColor(resolved.bulge),
                defaultArgb = chevronDefault,
                isCustom = custom.chevron != null,
                onChange = { argb -> edit { it.copy(chevron = argb) } }
            ),
            ExtraColorSlot(
                key = "back_glow",
                title = "Back glow",
                subtitle = "Glow around the back pop (default: fill color)",
                argb = resolved.glow,
                defaultArgb = hud.fill,
                isCustom = custom.glow != null,
                onChange = { argb -> edit { it.copy(glow = argb) } }
            )
        ),
        baseAlsoColors = listOf("back pop"),
        accentAlsoColors = listOf("back chevron and glow"),
        onResetAll = { BackHookStore.resetColors(context, light) }
    )
}

/** Settings tab, below Shizuku / Root: is the hook loaded, can Nudge talk to it, debug log, System UI restart. */
@Composable
fun VectorModuleCard(settings: NudgeSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by remember { BackHookStore.state(context) }.collectAsState()
    val granted by BackHookStore.granted.collectAsState()
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    val navMode by BackHookStore.navMode.collectAsState()
    BackHookStatusEffect()
    BackHookSyncEffect(settings, state, granted)

    var showLog by remember { mutableStateOf(false) }
    var confirmRestart by remember { mutableStateOf(false) }
    var restarting by remember { mutableStateOf(false) }
    var showManualRestart by remember { mutableStateOf(false) }
    var showVectorHelp by remember { mutableStateOf(false) }
    val appName = remember { context.applicationInfo.loadLabel(context.packageManager).toString() }

    val active = heartbeat?.isFromCurrentBoot == true
    val outdated = active && heartbeat?.isOutdated == true
    val statusText = when {
        heartbeat == null -> "Not detected"
        !active -> "Not active since the last boot"
        outdated -> "Active, older version: restart System UI"
        else -> "Connected & Active"
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Extension,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Vector Module",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active && !outdated) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            if (active) {
                HintText(
                    "Since ${formatTime(heartbeat!!.timeMillis)} · hooks: ${heartbeat!!.hooks} · ${heartbeat!!.framework}"
                )
                FeatureStatusLine(
                    name = "Back gesture",
                    status = heartbeat!!.feature(HookFeatures.BACK),
                    inactiveReason = if (navMode != null && navMode != NavigationMode.GESTURE) {
                        "inactive with 3-button / 2-button navigation"
                    } else null
                )
                FeatureStatusLine(
                    name = "Brightness swipe",
                    status = heartbeat!!.feature(HookFeatures.BRIGHTNESS)
                        ?: if (heartbeat!!.hookVersion < BrightnessSwipeContract.MIN_HOOK_VERSION) {
                            null
                        } else HookFeatureStatus(HookFeatureStatus.State.UNSUPPORTED, "no status")
                )
            } else {
                HintText(
                    "Enable $appName in the Vector app (scope: System UI), then tap Restart System UI. " +
                        "Needed for the back-gesture pop."
                )
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val result = VectorManager.open(context, frameworkSeen = heartbeat != null)
                            if (result == VectorManager.Result.MANUAL) showVectorHelp = true
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text("Open Vector", fontWeight = FontWeight.SemiBold)
                }
            }

            if (!granted) {
                HintText(
                    "Nudge+ needs WRITE_SECURE_SETTINGS to send settings to System UI. " +
                        "Without Shizuku or root: adb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
                )
                Button(
                    onClick = {
                        BackHookStore.grantPermission(context) { ok ->
                            toast(context, if (ok) "Permission granted" else "Grant failed")
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text("Grant via Shizuku/root", fontWeight = FontWeight.SemiBold)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            ActionRow(
                title = "Back-Gesture Debug Log",
                subtitle = "What the hook inside System UI reports",
                button = "View",
                enabled = true,
                onClick = { showLog = true }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            ActionRow(
                title = "Restart System UI",
                subtitle = if (restarting) "Restarting…" else "Loads a newly installed Nudge+ version",
                button = "Restart",
                enabled = !restarting,
                onClick = { confirmRestart = true }
            )
        }
    }

    if (showLog) {
        BackGestureLogDialog(onDismiss = { showLog = false })
    }
    if (showVectorHelp) {
        AlertDialog(
            onDismissRequest = { showVectorHelp = false },
            title = { Text("Open Vector") },
            text = {
                Text(
                    "$appName can't open Vector directly here. Open it from Vector's notification, or from your root " +
                        "manager (KernelSU / Magisk → Modules → Vector → action button). Then enable $appName, check " +
                        "that System UI is in its scope, come back and tap Restart System UI."
                )
            },
            confirmButton = { TextButton(onClick = { showVectorHelp = false }) { Text("OK") } }
        )
    }
    if (confirmRestart) {
        AlertDialog(
            onDismissRequest = { confirmRestart = false },
            title = { Text("Restart System UI?") },
            text = { Text("The status bar and navigation disappear for a moment while System UI restarts.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestart = false
                    restarting = true
                    scope.launch {
                        val outcome = BackHookStore.restartSystemUi(context)
                        restarting = false
                        when (outcome) {
                            RestartOutcome.RESTARTED -> toast(context, "System UI restarted")
                            RestartOutcome.UNCONFIRMED -> toast(context, "Restart requested, System UI has not reported back yet")
                            RestartOutcome.MANUAL -> showManualRestart = true
                        }
                    }
                }) { Text("Restart") }
            },
            dismissButton = { TextButton(onClick = { confirmRestart = false }) { Text("Cancel") } }
        )
    }
    if (showManualRestart) {
        AlertDialog(
            onDismissRequest = { showManualRestart = false },
            title = { Text("Restart System UI manually") },
            text = {
                Text(
                    "$appName could not restart System UI (the module is not active yet, and neither Shizuku nor root is available). " +
                        "Force-stop System UI from the Vector app ($appName module → scope list), or reboot the phone."
                )
            },
            confirmButton = { TextButton(onClick = { showManualRestart = false }) { Text("OK") } }
        )
    }
}

/** Refreshes permission + heartbeat whenever the screen resumes. */
@Composable
internal fun BackHookStatusEffect() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        BackHookStore.refreshPermission(context)
        tick++
        onPauseOrDispose { }
    }
    LaunchedEffect(tick) {
        BackHookStore.refreshHeartbeat(context)
    }
}

/** Keeps SystemUI's config in step with the back-gesture state and Nudge's colors. */
@Composable
internal fun BackHookSyncEffect(settings: NudgeSettings, state: BackHookUiState, granted: Boolean) {
    val context = LocalContext.current
    val config = remember(state, settings) { state.toConfig(settings) }
    LaunchedEffect(config, granted) {
        if (granted) BackHookStore.push(context, config)
    }
}

@Composable
internal fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    button: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Button(onClick = onClick, enabled = enabled, shape = CircleShape) { Text(button) }
    }
}

/** One hook feature as reported by SystemUI: active, active with defaults, or not supported on this ROM. */
@Composable
internal fun FeatureStatusLine(name: String, status: HookFeatureStatus?, inactiveReason: String? = null) {
    val (text, isProblem) = when {
        status == null -> "$name: no status yet (restart System UI)" to false
        status.state == HookFeatureStatus.State.UNSUPPORTED ->
            "$name: not supported on this ROM" + (if (status.detail.isNotBlank()) " (${status.detail})" else "") to true
        inactiveReason != null -> "$name: $inactiveReason" to false
        status.state == HookFeatureStatus.State.PARTIAL ->
            "$name: active; some parts use defaults (${status.detail.removePrefix("defaults for ")})" to false
        else -> "$name: active" to false
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** "Back-gesture debug log": what the hook inside SystemUI wrote to Settings.Global, with a copy button. */
@Composable
fun BackGestureLogDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("Loading…") }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        text = withContext(Dispatchers.IO) { buildLogReport(context) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Back-gesture debug log") },
        text = {
            SelectionContainer {
                Text(
                    text = text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Nudge+ back-gesture log", text))
                toast(context, "Log copied")
            }) { Text("Copy") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { tick++ }) { Text("Refresh") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

private fun buildLogReport(context: Context): String {
    val heartbeat = BackHookStore.readGlobal(context, BackHookContract.KEY_HEARTBEAT)
    val config = BackHookStore.readGlobal(context, BackHookContract.KEY_CONFIG)
    val log = BackHookStore.readGlobal(context, BackHookContract.KEY_LOG)
    return buildString {
        appendLine("now=${formatTime(System.currentTimeMillis())} app=${context.packageName} appHook=${BackHookContract.HOOK_VERSION}")
        appendLine("write_secure_settings=${BackHookStore.hasWriteSecureSettings(context)}")
        appendLine("heartbeat=${heartbeat ?: "<none>"}")
        appendLine("config=${config ?: "<none>"}")
        appendLine("---- SystemUI log (${BackHookContract.KEY_LOG}) ----")
        append(log?.takeIf { it.isNotBlank() } ?: "<empty: module not loaded in System UI yet>")
    }
}

private fun formatTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(millis))

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
