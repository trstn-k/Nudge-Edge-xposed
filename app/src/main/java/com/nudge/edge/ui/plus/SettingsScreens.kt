package com.nudge.edge.ui.plus

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SmartButton
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import com.nudge.edge.BuildConfig
import com.nudge.edge.extrabutton.ExtraButtonButtonRow
import com.nudge.edge.extrabutton.customButtonDisplayLabel
import com.nudge.edge.model.PreviewTarget
import com.nudge.edge.plus.PrivilegedAccess
import com.nudge.edge.ui.plus.components.PlusCard
import com.nudge.edge.ui.plus.components.PlusNote
import com.nudge.edge.ui.plus.components.PlusSwitchRow
import com.nudge.edge.ui.plus.components.RequirementRow
import com.nudge.edge.ui.plus.components.RowGroup
import com.nudge.edge.ui.plus.components.SectionHeader
import com.nudge.edge.ui.plus.components.SettingsRow
import com.nudge.edge.ui.settings.ColorsCard
import com.nudge.edge.ui.settings.FollowSystemThemeCard
import com.nudge.edge.ui.settings.ManageCloakedAppsDialog
import com.nudge.edge.ui.settings.ModesPermissionsHeader
import com.nudge.edge.ui.settings.SliderRow
import com.nudge.edge.ui.settings.SystemTab
import com.nudge.edge.xposed.BackHookStore
import com.nudge.edge.xposed.VectorModuleCard
import com.nudge.edge.xposed.rememberBackGestureColorExtras
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------------------------
// Appearance tab

@Composable
fun AppearanceScreen() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    PlusPage(preview = PreviewTarget.HUD) {
        SectionHeader("Theme")
        SystemParts(PlusPart.SYS_LIGHT_MODE)
        FollowSystemThemeCard(settings = s, repository = r)
        SectionHeader("Colors")
        ColorsCard(settings = s, repository = r, extras = rememberBackGestureColorExtras(s))
        SectionHeader("Edge pop style")
        PopParts(PlusPart.POP_STYLE)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Settings tab

@Composable
private fun SystemParts(vararg parts: PlusPart) {
    val env = LocalPlusEnv.current
    SystemTab(
        settings = env.settings,
        portraitAxisDp = env.portraitAxisDp,
        serviceActive = env.serviceActive,
        repository = env.repository,
        onOpenAccessibilitySettings = env.onOpenAccessibilitySettings,
        plusParts = parts.toSet()
    )
}

@Composable
private fun PermissionParts(vararg parts: PlusPart) {
    val env = LocalPlusEnv.current
    ModesPermissionsHeader(
        context = LocalContext.current,
        settings = env.settings,
        repository = env.repository,
        plusParts = parts.toSet()
    )
}

@Composable
fun PlusSettingsScreen() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val privileged by PrivilegedAccess.mode.collectAsState()
    val granted by BackHookStore.granted.collectAsState()
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    val dndReady = rememberDndReady(s)
    val buttonLabel = customButtonDisplayLabel(s.customButtonSource, s.customButtonKeyCode, s.customButtonScanCode, s.customButtonLabel)

    PlusPage {
        RowGroup {
            SettingsRow(
                icon = Icons.Rounded.Security,
                title = "Access",
                summary = buildString {
                    append(if (env.serviceActive) "Accessibility on" else "Accessibility off")
                    append(" · ")
                    append(
                        when (privileged) {
                            PrivilegedAccess.Mode.SHIZUKU -> "Shizuku"
                            PrivilegedAccess.Mode.ROOT -> "Root"
                            else -> "No Shizuku/root"
                        }
                    )
                },
                dimmed = !env.serviceActive,
                onClick = { env.nav.open(PlusRoutes.S_ACCESS) }
            )
            SettingsRow(
                icon = Icons.Rounded.Key,
                title = "Permissions",
                summary = if (dndReady) "DND access granted" else "DND access missing",
                onClick = { env.nav.open(PlusRoutes.S_PERMISSIONS) }
            )
            SettingsRow(
                icon = Icons.Rounded.SmartButton,
                title = "Hardware buttons",
                summary = "Custom button: ${buttonLabel ?: "none"} · ${s.simultaneousPressTimeoutMs} ms",
                onClick = { env.nav.open(PlusRoutes.S_BUTTONS) }
            )
            SettingsRow(
                icon = Icons.Rounded.Extension,
                title = "Xposed module",
                summary = when {
                    heartbeat?.isFromCurrentBoot == true && granted -> "Active"
                    heartbeat?.isFromCurrentBoot == true -> "Active · needs setup"
                    heartbeat != null -> "Not active since the last boot"
                    else -> "Not installed (optional, needs root + Vector)"
                },
                badge = "Xposed",
                onClick = { env.nav.open(PlusRoutes.S_XPOSED) }
            )
            SettingsRow(
                icon = Icons.Rounded.Vibration,
                title = "Haptics",
                summary = if (s.hapticsEnabled) "On" else "Off",
                onClick = { env.nav.open(PlusRoutes.S_HAPTICS) }
            )
            SettingsRow(
                icon = Icons.Rounded.VisibilityOff,
                title = "Cloaked apps",
                summary = when {
                    privileged == PrivilegedAccess.Mode.NONE -> "Needs Shizuku or root"
                    s.cloakedPackages.isEmpty() -> "None"
                    else -> "${s.cloakedPackages.size} hidden"
                },
                dimmed = privileged == PrivilegedAccess.Mode.NONE,
                onClick = { env.nav.open(PlusRoutes.S_CLOAKED) }
            )
            if (BuildConfig.ENABLE_UPDATER) {
                SettingsRow(
                    icon = Icons.Rounded.SystemUpdate,
                    title = "Updates",
                    summary = "Version ${BuildConfig.VERSION_NAME}",
                    onClick = { env.nav.open(PlusRoutes.S_UPDATES) }
                )
            }
            SettingsRow(
                icon = Icons.Rounded.Info,
                title = "About",
                summary = "Nudge+ ${BuildConfig.VERSION_NAME} · a fork of Nudge",
                onClick = { env.nav.open(PlusRoutes.S_ABOUT) }
            )
        }
    }
}

@Composable
internal fun AccessPage() {
    PlusPage {
        SystemParts(PlusPart.SYS_REQUIRED, PlusPart.SYS_PRIVILEGED)
    }
}

@Composable
internal fun PermissionsPage() {
    val context = LocalContext.current
    val granted by BackHookStore.granted.collectAsState()
    val privileged by PrivilegedAccess.mode.collectAsState()
    rememberResumeTick().let { remember(it) { BackHookStore.refreshPermission(context) } }
    PlusPage {
        PermissionParts(PlusPart.PERM_DND, PlusPart.PERM_NOTIF)
        SectionHeader("For the Xposed features")
        PlusCard {
            Text(text = if (granted) "Write secure settings: granted" else "Write secure settings: not granted")
            PlusNote(
                "Lets Nudge+ send the back-gesture and brightness-swipe settings to System UI. Only needed with " +
                    "the Vector module."
            )
            if (!granted) {
                Button(
                    onClick = {
                        BackHookStore.grantPermission(context) { ok ->
                            Toast.makeText(
                                context,
                                if (ok) "Permission granted" else "Couldn't grant it: is Shizuku or root available?",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    enabled = privileged != PrivilegedAccess.Mode.NONE
                ) {
                    Text(
                        when (privileged) {
                            PrivilegedAccess.Mode.ROOT -> "Grant with root"
                            else -> "Grant via Shizuku"
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun HardwareButtonsPage() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    PlusPage {
        SectionHeader("Custom button")
        PlusCard {
            ExtraButtonButtonRow(settings = s, repository = r, onOpenHardwareButtons = null)
            PlusNote(
                "One button shared by everything that can use it: the DND and Actions panel triggers and the " +
                    "extra button pop."
            )
        }
        SectionHeader("Both volume buttons")
        PlusCard {
            SliderRow(
                title = "Simultaneous Press Timeout",
                valueLabel = "${s.simultaneousPressTimeoutMs} ms",
                value = s.simultaneousPressTimeoutMs.toFloat(),
                valueRange = 1f..500f,
                onValueChange = { r.setSimultaneousPressTimeoutMs(it.roundToInt().toLong()) },
                onStepDown = { r.setSimultaneousPressTimeoutMs((s.simultaneousPressTimeoutMs - 5L).coerceAtLeast(1L)) },
                onStepUp = { r.setSimultaneousPressTimeoutMs((s.simultaneousPressTimeoutMs + 5L).coerceAtMost(500L)) }
            )
            PlusNote("How close together both volume buttons must be pressed to count as one shortcut.")
        }
        SectionHeader("Power button")
        PermissionParts(PlusPart.PERM_POWER)
    }
}

@Composable
internal fun XposedModulePage() {
    val env = LocalPlusEnv.current
    PlusPage {
        VectorModuleCard(env.settings)
    }
}

@Composable
internal fun HapticsPage() {
    PlusPage {
        SystemParts(PlusPart.SYS_HAPTICS)
        PlusNote("Each feature also has its own haptics switch on its page.")
    }
}

@Composable
internal fun CloakedAppsPage() {
    val env = LocalPlusEnv.current
    val s = env.settings
    val r = env.repository
    val privileged by PrivilegedAccess.mode.collectAsState()
    var open by remember { mutableStateOf(false) }
    PlusPage {
        PlusCard {
            Text("While a cloaked app is open, Nudge turns its accessibility service off, for apps that refuse to run when one is on (some banking apps). Nudge pauses in those apps.")
            PlusNote(if (s.cloakedPackages.isEmpty()) "No apps cloaked" else "${s.cloakedPackages.size} apps cloaked")
        }
        if (privileged == PrivilegedAccess.Mode.NONE) {
            RequirementRow(
                text = "Needs Shizuku or root",
                buttonLabel = "Set up",
                onClick = { env.nav.openOn(PlusTab.SETTINGS, PlusRoutes.S_ACCESS) }
            )
        } else {
            Button(onClick = { open = true }) { Text("Manage cloaked apps") }
        }
    }
    if (open) {
        ManageCloakedAppsDialog(
            cloakedPackages = s.cloakedPackages,
            onAddPackage = r::addCloakedPackage,
            onRemovePackage = r::removeCloakedPackage,
            onDismiss = { open = false }
        )
    }
}

@Composable
internal fun UpdatesPage() {
    PlusPage { SystemParts(PlusPart.SYS_UPDATES) }
}

@Composable
internal fun AboutPage() {
    PlusPage { SystemParts(PlusPart.SYS_ABOUT) }
}
