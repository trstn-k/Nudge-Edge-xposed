package com.nudge.edge.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

enum class ShizukuStatus(val displayName: String) {
    NOT_INSTALLED("Not Installed"),
    NOT_RUNNING("Not Running"),
    PERMISSION_REQUIRED("Permission Required"),
    CONNECTED_AND_ACTIVE("Connected & Active")
}

data class ShizukuState(
    val isInstalled: Boolean = false,
    val isRunning: Boolean = false,
    val isPermissionGranted: Boolean = false
)

object ShizukuManager {
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE_PERMISSION = 1001
    // [nudge+] built from the app's package name instead of a hardcoded "com.nudge.edge"
    private var pkg = "com.nudge.edge"
    private val ACCESSIBILITY_SERVICE_COMPONENT get() = "$pkg/${NudgeAccessibilityService::class.java.name}"
    private val ACCESSIBILITY_SERVICE_SHORT get() =
        android.content.ComponentName(pkg, NudgeAccessibilityService::class.java.name).flattenToShortString()
    // [/nudge+]

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _status = MutableStateFlow(ShizukuStatus.NOT_RUNNING)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val _shizukuState = MutableStateFlow(ShizukuState())
    val shizukuState: StateFlow<ShizukuState> = _shizukuState.asStateFlow()

    @Volatile var isPowerButtonPhysicallyDown: Boolean = false
    @Volatile var lastPowerDownTimeMs: Long = 0L
    @Volatile var onPowerKeyLongPress: (() -> Unit)? = null
    @Volatile var onCustomHardwareKeyEvent: ((deviceName: String, scanCode: Int, isDown: Boolean, keyName: String?) -> Unit)? = null
    private var powerLongPressJob: Job? = null

    private var getEventJob: Job? = null
    @Volatile private var getEventProcess: Process? = null // [nudge+] destroyed on stop (root keeps it alive otherwise)

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        checkStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        checkStatus()
    }

    private var pendingAction: (() -> Unit)? = null

    private val requestPermissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQUEST_CODE_PERMISSION) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            if (granted) {
                _status.value = ShizukuStatus.CONNECTED_AND_ACTIVE
                _shizukuState.value = ShizukuState(isInstalled = true, isRunning = true, isPermissionGranted = true)
                startInputEventMonitoring()
                val action = pendingAction
                pendingAction = null
                action?.invoke()
            } else {
                _status.value = ShizukuStatus.PERMISSION_REQUIRED
                _shizukuState.value = ShizukuState(isInstalled = true, isRunning = true, isPermissionGranted = false)
                pendingAction = null
            }
        }
    }

    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        pkg = context.packageName // [nudge+] package name for shell commands
        com.nudge.edge.plus.PrivilegedAccess.init(context) // [nudge+] Shizuku → root → none

        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(requestPermissionResultListener)
        }
        checkStatus(context)
    }

    fun checkStatus(context: Context? = null) {
        var isInstalled = _shizukuState.value.isInstalled
        val pm = context?.packageManager
        if (pm != null) {
            isInstalled = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(SHIZUKU_PACKAGE, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(SHIZUKU_PACKAGE, 0)
                }
            }.isSuccess

            if (!isInstalled) {
                _status.value = ShizukuStatus.NOT_INSTALLED
                _shizukuState.value = ShizukuState(isInstalled = false, isRunning = false, isPermissionGranted = false)
                if (!com.nudge.edge.plus.PrivilegedAccess.isRoot) stopInputEventMonitoring() // [nudge+] root keeps monitoring
                return
            }
        }

        if (!Shizuku.pingBinder()) {
            _status.value = ShizukuStatus.NOT_RUNNING
            _shizukuState.value = ShizukuState(isInstalled = isInstalled, isRunning = false, isPermissionGranted = false)
            if (!com.nudge.edge.plus.PrivilegedAccess.isRoot) stopInputEventMonitoring() // [nudge+] root keeps monitoring
            return
        }

        val granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        if (granted) {
            _status.value = ShizukuStatus.CONNECTED_AND_ACTIVE
            _shizukuState.value = ShizukuState(isInstalled = true, isRunning = true, isPermissionGranted = true)
            startInputEventMonitoring()
        } else {
            _status.value = ShizukuStatus.PERMISSION_REQUIRED
            _shizukuState.value = ShizukuState(isInstalled = true, isRunning = true, isPermissionGranted = false)
            if (!com.nudge.edge.plus.PrivilegedAccess.isRoot) stopInputEventMonitoring() // [nudge+] root keeps monitoring
        }
    }

    // [nudge+] both mean "privileged commands can run" (Shizuku or root), see PrivilegedAccess
    fun isShizukuAvailable(): Boolean = com.nudge.edge.plus.PrivilegedAccess.isAvailable

    fun hasShizukuPermission(): Boolean = com.nudge.edge.plus.PrivilegedAccess.isAvailable
    // [/nudge+]

    fun startInputEventMonitoring() {
        if (getEventJob?.isActive == true) return
        if (!com.nudge.edge.plus.PrivilegedAccess.isAvailable) return // [nudge+] Shizuku or root

        getEventJob = scope.launch(Dispatchers.IO) {
            runCatching {
                // [nudge+] Shizuku or root process
                val process = com.nudge.edge.plus.PrivilegedAccess.newProcess("getevent -ql") ?: return@runCatching
                getEventProcess = process
                // [/nudge+]
                val reader = BufferedReader(InputStreamReader(process.inputStream))
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val l = line ?: continue
                    if (l.contains("KEY_POWER")) {
                        if (l.contains("DOWN")) {
                            isPowerButtonPhysicallyDown = true
                            lastPowerDownTimeMs = SystemClock.uptimeMillis()
                            powerLongPressJob?.cancel()
                            powerLongPressJob = scope.launch {
                                delay(500L)
                                if (isPowerButtonPhysicallyDown) {
                                    onPowerKeyLongPress?.invoke()
                                }
                            }
                        } else if (l.contains("UP")) {
                            isPowerButtonPhysicallyDown = false
                            powerLongPressJob?.cancel()
                        }
                    }
                    val parts = l.trim().split(Regex("""\s+"""))
                    if (parts.size >= 4 && parts[1] == "EV_KEY") {
                        val dev = parts[0].removeSuffix(":")
                        val keyName = parts[2]
                        val isDown = parts[3].equals("DOWN", ignoreCase = true) || parts[3] == "1"
                        if (keyName != "KEY_POWER" && keyName != "KEY_VOLUMEUP" && keyName != "KEY_VOLUMEDOWN") {
                            val scan = if (keyName.startsWith("0x", ignoreCase = true)) {
                                keyName.substring(2).toIntOrNull(16) ?: 0
                            } else {
                                0
                            }
                            onCustomHardwareKeyEvent?.invoke(dev, scan, isDown, keyName)
                        }
                    }
                }
                process.waitFor()
            }
        }
    }

    fun stopInputEventMonitoring() {
        powerLongPressJob?.cancel()
        powerLongPressJob = null
        getEventJob?.cancel()
        getEventJob = null
        getEventProcess?.let { runCatching { it.destroy() } } // [nudge+] stop the getevent process too
        getEventProcess = null // [nudge+]
        isPowerButtonPhysicallyDown = false
    }

    fun requestPermission(context: Context? = null) {
        if (Shizuku.pingBinder()) {
            runCatching {
                Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
            }
            return
        }
        if (context != null) {
            when (_status.value) {
                ShizukuStatus.NOT_INSTALLED -> {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                }
                ShizukuStatus.NOT_RUNNING -> {
                    val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(launchIntent) }
                    } else {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(intent) }
                    }
                }
                else -> {}
            }
        }
    }

    fun runWithShizuku(context: Context, action: () -> Unit) {
        if (com.nudge.edge.plus.PrivilegedAccess.runWithoutShizuku(context, action)) return // [nudge+] root when Shizuku isn't running
        if (!Shizuku.pingBinder()) {
            requestPermission(context)
            return
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            pendingAction = action
            runCatching {
                Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
            }
        }
    }

    fun grantAccessibilityOnlyViaShizuku(context: Context, onComplete: (() -> Unit)? = null) {
        runWithShizuku(context) {
            scope.launch {
                val current = runCommand("settings get secure enabled_accessibility_services")
                if (!current.contains(ACCESSIBILITY_SERVICE_COMPONENT) && !current.contains(ACCESSIBILITY_SERVICE_SHORT)) {
                    val updated = if (current.isBlank() || current == "null") {
                        ACCESSIBILITY_SERVICE_COMPONENT
                    } else {
                        "$current:$ACCESSIBILITY_SERVICE_COMPONENT"
                    }
                    runCommand("settings put secure enabled_accessibility_services \"$updated\"")
                }
                runCommand("settings put secure accessibility_enabled 1")
                withContext(Dispatchers.Main) {
                    onComplete?.invoke()
                }
            }
        }
    }

    fun grantBatteryOptimizationOnlyViaShizuku(context: Context, onComplete: (() -> Unit)? = null) {
        runWithShizuku(context) {
            scope.launch {
                runCommand("dumpsys deviceidle whitelist +$pkg") // [nudge+] package name
                runCommand("cmd appops set $pkg RUN_IN_BACKGROUND allow") // [nudge+] package name
                runCommand("cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow") // [nudge+] package name
                withContext(Dispatchers.Main) {
                    onComplete?.invoke()
                }
            }
        }
    }

    fun grantDndAccessOnlyViaShizuku(context: Context, onComplete: (() -> Unit)? = null) {
        runWithShizuku(context) {
            scope.launch {
                runCommand("cmd notification allow_dnd $pkg") // [nudge+] package name
                runCommand("cmd appops set $pkg ACCESS_NOTIFICATION_POLICY allow") // [nudge+] package name
                withContext(Dispatchers.Main) {
                    onComplete?.invoke()
                }
            }
        }
    }

    fun grantNotificationsOnlyViaShizuku(context: Context, onComplete: (() -> Unit)? = null) {
        runWithShizuku(context) {
            scope.launch {
                runCommand("pm grant $pkg android.permission.POST_NOTIFICATIONS") // [nudge+] package name
                runCommand("cmd appops set $pkg POST_NOTIFICATION allow") // [nudge+] package name
                withContext(Dispatchers.Main) {
                    onComplete?.invoke()
                }
            }
        }
    }

    fun grantPowerTriggerOnlyViaShizuku(context: Context, onComplete: (() -> Unit)? = null) {
        runWithShizuku(context) {
            scope.launch {
                runCommand("settings put secure voice_interaction_service $pkg/com.nudge.edge.service.NudgeVoiceInteractionService") // [nudge+] package name
                runCommand("settings put secure assistant $pkg/com.nudge.edge.service.NudgeVoiceInteractionService") // [nudge+] package name
                withContext(Dispatchers.Main) {
                    onComplete?.invoke()
                }
            }
        }
    }

    fun grantRequiredPermissions(context: Context? = null, onComplete: (() -> Unit)? = null) {
        grantAllPermissionsViaShizuku(context, onComplete)
    }

    fun grantAllPermissionsViaShizuku(context: Context? = null, onComplete: (() -> Unit)? = null) {
        startInputEventMonitoring()
        scope.launch {
            val autoGrantCommands = listOf(
                "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS", // [nudge+] package name
                "pm grant $pkg android.permission.POST_NOTIFICATIONS", // [nudge+] package name
                "cmd notification allow_dnd $pkg", // [nudge+] package name
                "appops set $pkg ACCESS_NOTIFICATION_POLICY allow", // [nudge+] package name
                "settings put secure voice_interaction_service $pkg/com.nudge.edge.service.NudgeVoiceInteractionService", // [nudge+] package name
                "settings put secure assistant $pkg/com.nudge.edge.service.NudgeVoiceInteractionService", // [nudge+] package name
                "dumpsys deviceidle whitelist +$pkg", // [nudge+] package name
                "cmd deviceidle whitelist +$pkg", // [nudge+] package name
                "cmd appops set $pkg RUN_IN_BACKGROUND allow", // [nudge+] package name
                "cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow", // [nudge+] package name
                "cmd appops set $pkg SYSTEM_ALERT_WINDOW allow" // [nudge+] package name
            )
            for (cmd in autoGrantCommands) {
                runCommand(cmd)
            }
            val current = runCommand("settings get secure enabled_accessibility_services")
            if (!current.contains(ACCESSIBILITY_SERVICE_COMPONENT) && !current.contains(ACCESSIBILITY_SERVICE_SHORT)) {
                val updated = if (current.isBlank() || current == "null") {
                    ACCESSIBILITY_SERVICE_SHORT
                } else {
                    "$current:$ACCESSIBILITY_SERVICE_SHORT"
                }
                runCommand("settings put secure enabled_accessibility_services '$updated'")
            }
            runCommand("settings put secure accessibility_enabled 1")
            withContext(Dispatchers.Main) {
                onComplete?.invoke()
            }
        }
    }

    // [nudge+] Shizuku or root, see PrivilegedAccess
    fun runCommand(cmd: String): String = com.nudge.edge.plus.PrivilegedAccess.run(cmd)
    // [/nudge+]

    fun enableAccessibility(context: Context): Boolean {

        var success = runCatching {
            val cr = context.contentResolver
            val existing = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            if (!existing.contains(ACCESSIBILITY_SERVICE_COMPONENT) && !existing.contains(ACCESSIBILITY_SERVICE_SHORT)) {
                val updated = if (existing.isBlank()) ACCESSIBILITY_SERVICE_SHORT else "$existing:$ACCESSIBILITY_SERVICE_SHORT"
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, updated)
            }
            Settings.Secure.putString(cr, Settings.Secure.ACCESSIBILITY_ENABLED, "1")
            true
        }.getOrDefault(false)

        if (com.nudge.edge.plus.PrivilegedAccess.isAvailable) { // [nudge+] Shizuku or root
            val current = runCommand("settings get secure enabled_accessibility_services")
            if (!current.contains(ACCESSIBILITY_SERVICE_COMPONENT) && !current.contains(ACCESSIBILITY_SERVICE_SHORT)) {
                val updated = if (current.isBlank() || current == "null") {
                    ACCESSIBILITY_SERVICE_SHORT
                } else {
                    "$current:$ACCESSIBILITY_SERVICE_SHORT"
                }
                runCommand("settings put secure enabled_accessibility_services '$updated'")
            }
            runCommand("settings put secure accessibility_enabled 1")
            success = true
        }
        return success
    }

    fun disableAccessibility(context: Context): Boolean {
        var success = runCatching {
            val cr = context.contentResolver
            val existing = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            val remaining = existing.split(":")
                .filterNot { it.contains(pkg) } // [nudge+] package name
                .joinToString(":")
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, remaining)
            if (remaining.isBlank()) {
                Settings.Secure.putString(cr, Settings.Secure.ACCESSIBILITY_ENABLED, "0")
            }
            true
        }.getOrDefault(false)

        if (com.nudge.edge.plus.PrivilegedAccess.isAvailable) { // [nudge+] Shizuku or root
            val current = runCommand("settings get secure enabled_accessibility_services")
            val remaining = current.split(":")
                .filterNot { it.contains(pkg) } // [nudge+] package name
                .joinToString(":")
            runCommand("settings put secure enabled_accessibility_services '$remaining'")
            if (remaining.isBlank()) {
                runCommand("settings put secure accessibility_enabled 0")
            }
            success = true
        }
        return success
    }

    fun getForegroundPackageViaShizuku(): String? {
        val windowOut = runCommand("dumpsys window displays")
        if (windowOut.isNotBlank()) {
            val focusRegex = Regex("""mCurrentFocus=Window\{[a-f0-9]+\s+[^\s]+\s+([a-zA-Z0-9_.]+)/""")
            val m = focusRegex.find(windowOut)
            if (m != null) {
                val pkg = m.groupValues[1]
                if (pkg.isNotBlank() && pkg != "null") return pkg
            }
        }
        val out = runCommand("dumpsys activity activities")
        if (out.isBlank()) return null

        val match = Regex("""(?:mResumedActivity|topResumedActivity)=ActivityRecord\{[a-f0-9]+\s+[^\s]+\s+([a-zA-Z0-9_.]+)/""").find(out)
            ?: Regex("""(?:mResumedActivity|topResumedActivity):\s+ActivityRecord\{[a-f0-9]+\s+[^\s]+\s+([a-zA-Z0-9_.]+)/""").find(out)
            ?: Regex("""([a-zA-Z0-9_.]+)/[a-zA-Z0-9_.]*""").find(out)
        return match?.groupValues?.getOrNull(1)
    }
}
