package com.nudge.edge.xposed

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.model.customAccentColor
import com.nudge.edge.model.hudColors
import com.nudge.edge.plus.PrivilegedAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Custom back-pop colors of one theme (advanced colors only); null = follow Nudge's colors. */
data class BackPopCustomColors(
    val bulge: Int? = null,
    val chevron: Int? = null,
    val glow: Int? = null
) {
    val isCustom: Boolean
        get() = bulge != null || chevron != null || glow != null
}

/**
 * Nudge-side settings for the back hook (kept out of NudgeSettings/DataStore to keep the upstream diff small).
 * Like Nudge's palettes, the custom colors are kept per theme.
 */
data class BackHookUiState(
    val enabled: Boolean = false,
    val protrusionDp: Float = BackHookConfig.DEFAULT_PROTRUSION_DP,
    val heightDp: Float = BackHookConfig.DEFAULT_HEIGHT_DP,
    val chevron: Boolean = true,
    val glow: Boolean = false,
    val darkColors: BackPopCustomColors = BackPopCustomColors(),
    val lightColors: BackPopCustomColors = BackPopCustomColors(),
    /** Status-bar brightness swipe (Nudge+); drawn in the back pop's colors. */
    val brightness: BrightnessSwipeConfig = BrightnessSwipeConfig()
) {
    fun customColors(light: Boolean): BackPopCustomColors = if (light) lightColors else darkColors

    fun withCustomColors(light: Boolean, transform: (BackPopCustomColors) -> BackPopCustomColors): BackHookUiState =
        if (light) copy(lightColors = transform(lightColors)) else copy(darkColors = transform(darkColors))

    /**
     * The pop follows the slider HUD of that theme: bulge = housing (simple: base color), glow = fill
     * (simple: accent), chevron = accent or automatic contrast. In advanced mode each can be picked.
     */
    fun resolvedColors(settings: NudgeSettings, light: Boolean): BackPopColors {
        val hud = settings.hudColors(light)
        val custom = if (settings.advancedColors) customColors(light) else BackPopCustomColors()
        return BackPopColors(
            bulge = custom.bulge ?: hud.housing,
            chevron = custom.chevron ?: settings.customAccentColor(light),
            glow = custom.glow ?: hud.fill
        )
    }

    fun toConfig(settings: NudgeSettings): BackHookConfig = BackHookConfig(
        enabled = enabled,
        protrusionDp = protrusionDp,
        heightDp = heightDp,
        chevron = chevron,
        glow = glow,
        dark = resolvedColors(settings, light = false),
        light = resolvedColors(settings, light = true),
        theme = when {
            settings.followSystemTheme -> BackHookConfig.THEME_SYSTEM
            settings.lightMode -> BackHookConfig.THEME_LIGHT
            else -> BackHookConfig.THEME_DARK
        },
        brightness = brightness.sanitized()
    )
}

/** What SystemUI reported about itself (Settings.Global heartbeat). */
data class BackHookHeartbeat(
    val timeMillis: Long,
    val framework: String,
    val hooks: String,
    val hookVersion: Int,
    /** Per-feature status (`f.<feature>=…`, hook version 4+). */
    val features: Map<String, HookFeatureStatus> = emptyMap()
) {
    /** Status of one [HookFeatures] feature. Older hooks only report their hooks: onDraw installed = back works. */
    fun feature(id: String): HookFeatureStatus? = features[id] ?: when {
        id != HookFeatures.BACK -> null
        "onDraw" in hooks -> HookFeatureStatus(HookFeatureStatus.State.ACTIVE)
        else -> HookFeatureStatus(HookFeatureStatus.State.UNSUPPORTED, "hooks: $hooks")
    }

    /** The heartbeat was written after the current boot, i.e. by the SystemUI that is running now (or recently). */
    val isFromCurrentBoot: Boolean
        get() = timeMillis >= System.currentTimeMillis() - SystemClock.elapsedRealtime() - 5_000L

    /** The running hook is older than the installed Nudge: a System UI restart loads the new code. */
    val isOutdated: Boolean
        get() = hookVersion < BackHookContract.HOOK_VERSION

    companion object {
        fun parse(raw: String?): BackHookHeartbeat? {
            if (raw.isNullOrBlank()) return null
            val map = raw.split(';').mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq > 0) part.substring(0, eq) to part.substring(eq + 1) else null
            }.toMap()
            val t = map["t"]?.toLongOrNull() ?: return null
            return BackHookHeartbeat(
                timeMillis = t,
                framework = map["fw"] ?: "?",
                hooks = map["hooks"] ?: "?",
                hookVersion = map["hook"]?.toIntOrNull() ?: 0,
                features = map.entries.mapNotNull { (k, v) ->
                    if (!k.startsWith("f.")) return@mapNotNull null
                    HookFeatureStatus.decode(v)?.let { k.removePrefix("f.") to it }
                }.toMap()
            )
        }
    }
}

enum class RestartOutcome {
    /** System UI restarted and reported back. */
    RESTARTED,

    /** The hook got the command but System UI did not report back in time. */
    UNCONFIRMED,

    /** Neither the hook nor Shizuku / root could do it: the user has to restart System UI or reboot. */
    MANUAL
}

/** Process-wide state shared by the back-gesture settings cards (they live on three different tabs). */
internal object BackHookStore {
    private const val PREFS = "nudge_back_hook"
    private const val SYSTEMUI_RESTART_TIMEOUT_MS = 10_000L

    private var stateFlow: MutableStateFlow<BackHookUiState>? = null
    private val _granted = MutableStateFlow(false)
    private val _heartbeat = MutableStateFlow<BackHookHeartbeat?>(null)

    @Volatile
    private var lastPushed: String? = null

    val granted: StateFlow<Boolean> = _granted.asStateFlow()
    val heartbeat: StateFlow<BackHookHeartbeat?> = _heartbeat.asStateFlow()

    private val _navMode = MutableStateFlow<Int?>(null)
    /** [NavigationMode] value, refreshed with the permission (on every resume of a back-gesture card). */
    val navMode: StateFlow<Int?> = _navMode.asStateFlow()

    fun state(context: Context): StateFlow<BackHookUiState> = ensure(context).asStateFlow()

    fun update(context: Context, transform: (BackHookUiState) -> BackHookUiState) {
        val flow = ensure(context)
        val next = transform(flow.value)
        if (next == flow.value) return
        flow.value = next
        save(context, next)
    }

    fun resetColors(context: Context, light: Boolean) =
        update(context) { state -> state.withCustomColors(light) { BackPopCustomColors() } }

    fun refreshPermission(context: Context) {
        _granted.value = hasWriteSecureSettings(context)
        _navMode.value = NavigationMode.current(context)
    }

    suspend fun refreshHeartbeat(context: Context) {
        val hb = withContext(Dispatchers.IO) {
            BackHookHeartbeat.parse(readGlobal(context, BackHookContract.KEY_HEARTBEAT))
        }
        _heartbeat.value = hb
    }

    /** Writes the config SystemUI observes, skipping writes that would not change anything. */
    suspend fun push(context: Context, config: BackHookConfig): Boolean = withContext(Dispatchers.IO) {
        if (!hasWriteSecureSettings(context)) return@withContext false
        val value = config.serialize()
        if (value == lastPushed) return@withContext true
        val ok = try {
            Settings.Global.putString(context.contentResolver, BackHookContract.KEY_CONFIG, value)
        } catch (_: Throwable) {
            false
        }
        if (ok) lastPushed = value
        ok
    }

    /**
     * Grants WRITE_SECURE_SETTINGS through Shizuku or root. Without access yet, this asks for it first (Shizuku's
     * permission prompt, or the root prompt); [onDone] runs once the grant was attempted.
     */
    fun grantPermission(context: Context, onDone: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        PrivilegedAccess.runWithAccess(appContext) {
            Thread {
                PrivilegedAccess.run(
                    "pm grant ${appContext.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}"
                )
                val ok = hasWriteSecureSettings(appContext)
                _granted.value = ok
                Handler(Looper.getMainLooper()).post { onDone(ok) }
            }.start()
        }
    }

    /**
     * Restarts System UI so Vector loads the installed Nudge hook code, without root:
     *  1. a running hook (v2+) restarts System UI itself when Nudge writes the restart command;
     *  2. otherwise Shizuku (shell) or root crashes System UI with `am crash`, and the system starts it again;
     *  3. otherwise the user has to do it (Vector or reboot).
     */
    suspend fun restartSystemUi(context: Context): RestartOutcome = withContext(Dispatchers.IO) {
        val hb = BackHookHeartbeat.parse(readGlobal(context, BackHookContract.KEY_HEARTBEAT))
        val shizuku = PrivilegedAccess.isAvailable
        val pidBefore = if (shizuku) systemUiPid() else null
        val hookCanRestart = hasWriteSecureSettings(context) && hb != null && hb.isFromCurrentBoot &&
            hb.hookVersion >= BackHookContract.MIN_VERSION_RESTART_COMMAND

        if (hookCanRestart) {
            val sentAt = System.currentTimeMillis()
            val sent = try {
                Settings.Global.putString(
                    context.contentResolver,
                    BackHookContract.KEY_COMMAND,
                    "${BackHookContract.COMMAND_RESTART}:$sentAt"
                )
            } catch (_: Throwable) {
                false
            }
            if (sent) {
                // No Shizuku / root fallback after this point: crashing a System UI that is already restarting
                // would only count towards the system's crash-loop rescue.
                val outcome = awaitRestart(context, sentAt, pidBefore)
                refreshHeartbeat(context)
                return@withContext outcome
            }
        }

        if (shizuku) {
            val sentAt = System.currentTimeMillis()
            PrivilegedAccess.run("am crash ${BackHookContract.SYSTEMUI_PACKAGE}")
            val outcome = awaitRestart(context, sentAt, pidBefore)
            refreshHeartbeat(context)
            return@withContext if (outcome == RestartOutcome.RESTARTED) outcome else RestartOutcome.MANUAL
        }
        RestartOutcome.MANUAL
    }

    private suspend fun awaitRestart(context: Context, sentAt: Long, pidBefore: String?): RestartOutcome {
        val deadline = SystemClock.elapsedRealtime() + SYSTEMUI_RESTART_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            delay(400L)
            if (pidBefore != null) {
                val now = systemUiPid()
                if (!now.isNullOrBlank() && now != pidBefore) return RestartOutcome.RESTARTED
            }
            val hb = BackHookHeartbeat.parse(readGlobal(context, BackHookContract.KEY_HEARTBEAT))
            if (hb != null && hb.timeMillis >= sentAt) return RestartOutcome.RESTARTED
        }
        return RestartOutcome.UNCONFIRMED
    }

    private fun systemUiPid(): String? =
        PrivilegedAccess.run("pidof ${BackHookContract.SYSTEMUI_PACKAGE}").trim().takeIf { it.isNotEmpty() }

    fun hasWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Blocking Settings.Global read (custom keys are readable without extra permissions). */
    fun readGlobal(context: Context, key: String): String? = try {
        Settings.Global.getString(context.contentResolver, key)
    } catch (_: Throwable) {
        null
    }

    @Synchronized
    private fun ensure(context: Context): MutableStateFlow<BackHookUiState> {
        stateFlow?.let { return it }
        return MutableStateFlow(load(context.applicationContext)).also { stateFlow = it }
    }

    private fun load(context: Context): BackHookUiState {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val d = BackHookUiState()
        fun color(key: String): Int? = if (p.contains(key)) p.getInt(key, 0) else null
        fun colors(prefix: String) = BackPopCustomColors(
            bulge = color("${prefix}bulge_color"),
            chevron = color("${prefix}chevron_color"),
            glow = color("${prefix}glow_color")
        )
        // Test build 1 stored a custom bulge color as "color" + "follow_pop_color" = false.
        val legacyBulge = if (!p.getBoolean("follow_pop_color", true)) color("color") else null
        val dark = colors("").let { if (it.bulge == null && legacyBulge != null) it.copy(bulge = legacyBulge) else it }
        return BackHookUiState(
            enabled = p.getBoolean("enabled", d.enabled),
            protrusionDp = p.getFloat("protrusion_dp", d.protrusionDp),
            heightDp = p.getFloat("height_dp", d.heightDp),
            chevron = p.getBoolean("chevron", d.chevron),
            glow = p.getBoolean("glow", d.glow),
            darkColors = dark,
            // Until the light set is saved once, it starts as a copy of the colors picked before.
            lightColors = if (p.getBoolean("light_colors_saved", false)) colors("light_") else dark,
            brightness = BrightnessSwipeConfig(
                enabled = p.getBoolean("plus_bright_enabled", false),
                lengthDp = p.getFloat("plus_bright_length_dp", BrightnessSwipeConfig.DEFAULT_LENGTH_DP),
                thicknessDp = p.getFloat("plus_bright_thickness_dp", BrightnessSwipeConfig.DEFAULT_THICKNESS_DP),
                sensitivity = p.getFloat("plus_bright_sensitivity", 1f),
                deadZoneLeftDp = p.getFloat("plus_bright_dead_left_dp", 0f),
                deadZoneRightDp = p.getFloat("plus_bright_dead_right_dp", 0f),
                hideDelayMs = p.getInt("plus_bright_hide_delay_ms", BrightnessSwipeConfig.DEFAULT_HIDE_DELAY_MS),
                onLockScreen = p.getBoolean("plus_bright_lock_screen", false),
                takeover = p.getFloat("plus_bright_takeover", 1f),
                coverStatusBar = p.getBoolean("plus_bright_cover_status_bar", false),
                // Saved by hook-version-9 builds: inset -1 = automatic, no separate switch yet.
                cornerAuto = p.getBoolean("plus_bright_corner_auto", p.getFloat("plus_bright_corner_inset_dp", -1f) < 0f),
                cornerInsetDp = p.getFloat("plus_bright_corner_inset_dp", 0f)
                    .let { if (!p.contains("plus_bright_corner_auto") && it < 0f) 0f else it },
                popDepthDp = p.getFloat("plus_bright_pop_depth_dp", BrightnessSwipeConfig.DEFAULT_POP_DEPTH_DP)
            ).sanitized()
        )
    }

    private fun save(context: Context, state: BackHookUiState) {
        val editor = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", state.enabled)
            .putFloat("protrusion_dp", state.protrusionDp)
            .putFloat("height_dp", state.heightDp)
            .putBoolean("chevron", state.chevron)
            .putBoolean("glow", state.glow)
            .putBoolean("light_colors_saved", true)
            .putBoolean("plus_bright_enabled", state.brightness.enabled)
            .putFloat("plus_bright_length_dp", state.brightness.lengthDp)
            .putFloat("plus_bright_thickness_dp", state.brightness.thicknessDp)
            .putFloat("plus_bright_sensitivity", state.brightness.sensitivity)
            .putFloat("plus_bright_dead_left_dp", state.brightness.deadZoneLeftDp)
            .putFloat("plus_bright_dead_right_dp", state.brightness.deadZoneRightDp)
            .putInt("plus_bright_hide_delay_ms", state.brightness.hideDelayMs)
            .putBoolean("plus_bright_lock_screen", state.brightness.onLockScreen)
            .putFloat("plus_bright_takeover", state.brightness.takeover)
            .putBoolean("plus_bright_cover_status_bar", state.brightness.coverStatusBar)
            .putFloat("plus_bright_corner_inset_dp", state.brightness.cornerInsetDp)
            .putBoolean("plus_bright_corner_auto", state.brightness.cornerAuto)
            .putFloat("plus_bright_pop_depth_dp", state.brightness.popDepthDp)
            .remove("follow_pop_color")
            .remove("color")
        fun putColor(key: String, value: Int?) {
            if (value == null) editor.remove(key) else editor.putInt(key, value)
        }
        for ((prefix, colors) in listOf("" to state.darkColors, "light_" to state.lightColors)) {
            putColor("${prefix}bulge_color", colors.bulge)
            putColor("${prefix}chevron_color", colors.chevron)
            putColor("${prefix}glow_color", colors.glow)
        }
        editor.apply()
    }
}

/** System navigation mode, read by the app (the back hook only does something with gesture navigation). */
object NavigationMode {
    const val THREE_BUTTON = 0
    const val TWO_BUTTON = 1
    const val GESTURE = 2

    /** [THREE_BUTTON], [TWO_BUTTON], [GESTURE], or null if the ROM doesn't say. Never throws. */
    fun current(context: Context): Int? {
        runCatching {
            val mode = android.provider.Settings.Secure.getInt(context.contentResolver, "navigation_mode", -1)
            if (mode in THREE_BUTTON..GESTURE) return mode
        }
        return runCatching {
            val res = android.content.res.Resources.getSystem()
            @Suppress("DiscouragedApi")
            val id = res.getIdentifier("config_navBarInteractionMode", "integer", "android")
            if (id != 0) res.getInteger(id).takeIf { it in THREE_BUTTON..GESTURE } else null
        }.getOrNull()
    }
}
