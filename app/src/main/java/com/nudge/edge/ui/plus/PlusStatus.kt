package com.nudge.edge.ui.plus

import android.app.NotificationManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.plus.PrivilegedAccess
import com.nudge.edge.xposed.BackHookStore
import com.nudge.edge.xposed.HookFeatureStatus
import com.nudge.edge.xposed.HookFeatures
import com.nudge.edge.xposed.NavigationMode

/** Changes every time the screen resumes, so status read from the system (permissions, …) is read again. */
@Composable
fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    return tick
}

/** Do Not Disturb access, or Shizuku/root when "Use Shizuku/root for DND" is on. */
@Composable
fun rememberDndReady(settings: NudgeSettings): Boolean {
    val context = LocalContext.current
    val tick = rememberResumeTick()
    val privileged by PrivilegedAccess.mode.collectAsState()
    val policyAccess = remember(tick) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.isNotificationPolicyAccessGranted
    }
    return if (settings.useShizukuForDnd) privileged != PrivilegedAccess.Mode.NONE || policyAccess else policyAccess
}

/** Why a Vector-module feature can't work right now, or null when it can. */
data class XposedProblem(val text: String, val fixInSettings: Boolean)

@Composable
fun rememberXposedProblem(feature: String): XposedProblem? {
    val context = LocalContext.current
    remember { BackHookStore.state(context) }
    val granted by BackHookStore.granted.collectAsState()
    val heartbeat by BackHookStore.heartbeat.collectAsState()
    val navMode by BackHookStore.navMode.collectAsState()
    val status = heartbeat?.feature(feature)
    return when {
        status?.state == HookFeatureStatus.State.UNSUPPORTED ->
            XposedProblem("Not supported on this ROM" + status.detail.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty(), false)
        heartbeat == null -> XposedProblem("Needs root and the Vector (Xposed) module", true)
        !granted -> XposedProblem("Needs setup: grant access in Settings → Xposed module", true)
        heartbeat?.isFromCurrentBoot != true -> XposedProblem("Vector module not active since the last boot", true)
        feature == HookFeatures.BACK && navMode != null && navMode != NavigationMode.GESTURE ->
            XposedProblem("Only works with gesture navigation", false)
        else -> null
    }
}
