package com.nudge.edge.xposed

import android.content.Context
import android.content.Intent
import com.nudge.edge.service.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Opens the Vector (LSPosed) manager so the user can enable the module there. Modules can't be enabled from outside:
 * Vector keeps its own module list.
 *
 * Vector's manager usually runs "parasitically" inside com.android.shell; Vector's own action.sh opens it with
 * `am start -c <manager>.LAUNCH_MANAGER com.android.shell/.BugreportWarningActivity`, and Vector's system_server hook
 * redirects that intent (it matches on the category). That activity isn't exported, so the command needs shell rights
 * (Shizuku). Without Vector the same command would open the shell's bug-report warning, so it's only sent when the
 * Nudge hook has reported in at least once (= Vector is installed).
 */
internal object VectorManager {
    /** Standalone manager installs (development builds, older LSPosed). */
    private val STANDALONE_PACKAGES = listOf("org.matrix.vector.manager", "org.lsposed.manager")

    /** Vector 2.x, and LSPosed / Vector 1.x before the rename. */
    private val LAUNCH_CATEGORIES = listOf(
        "org.matrix.vector.manager.LAUNCH_MANAGER",
        "org.lsposed.manager.LAUNCH_MANAGER"
    )
    private const val HOST_ACTIVITY = "com.android.shell/.BugreportWarningActivity"

    enum class Result { OPENED, MANUAL }

    suspend fun open(context: Context, frameworkSeen: Boolean): Result {
        val pm = context.packageManager
        for (pkg in STANDALONE_PACKAGES) {
            val launch = runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull() ?: continue
            val started = runCatching {
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (started) return Result.OPENED
        }
        if (!frameworkSeen || !ShizukuManager.hasShizukuPermission()) return Result.MANUAL
        val output = withContext(Dispatchers.IO) {
            val categories = LAUNCH_CATEGORIES.joinToString(" ") { "-c $it" }
            ShizukuManager.runCommand("am start $categories $HOST_ACTIVITY 2>&1")
        }
        return if (output.contains("Starting", ignoreCase = true) && !output.contains("Error", ignoreCase = true)) {
            Result.OPENED
        } else {
            Result.MANUAL
        }
    }
}
