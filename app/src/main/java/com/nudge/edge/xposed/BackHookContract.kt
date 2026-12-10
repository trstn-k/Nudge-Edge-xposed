package com.nudge.edge.xposed

/**
 * Shared between the Nudge app and the hook that runs inside SystemUI.
 * Keep this file free of Compose / app singletons: SystemUI loads it from the Nudge APK.
 *
 * Channel: Settings.Global
 *  - [KEY_CONFIG]    written by Nudge (needs WRITE_SECURE_SETTINGS), read + observed by SystemUI.
 *  - [KEY_LOG]       written by SystemUI (ring buffer, last [LOG_LINES] lines), shown in Nudge.
 *  - [KEY_HEARTBEAT] written by SystemUI when the hook is loaded, used for the "module active" status.
 *  - [KEY_COMMAND]   written by Nudge, observed by SystemUI: `restart:<epoch millis>` makes SystemUI
 *                    restart itself (it is persistent, so the system starts it again with the new hook code).
 *
 * Emergency off switch (root shell): `settings put global nudge_back_cfg 0`
 */
object BackHookContract {
    const val SYSTEMUI_PACKAGE = "com.android.systemui"
    const val KEY_CONFIG = "nudge_back_cfg"
    const val KEY_LOG = "nudge_back_log"
    const val KEY_HEARTBEAT = "nudge_back_hb"
    const val KEY_COMMAND = "nudge_back_cmd"
    const val COMMAND_RESTART = "restart"
    const val LOG_LINES = 50

    /**
     * 2: restart command, chevron/glow colors. 3: separate dark/light colors + theme rule.
     * 4: name fallbacks + per-feature status in the heartbeat (`f.<feature>=…`).
     * 5: status-bar brightness swipe (`br*` config keys). 6: brightness take-over sensitivity + over-the-bar position.
     * 7: a second package-ready call (other class loader) no longer overwrites an active status with "not supported".
     * 8: brightness pop spans the full screen width and stays put (only the bar level moves).
     * 9: brightness pop corner correction (`brcorner`, auto = the display's corner radius) with visible edge flares.
     * 10: `brcauto` + negative corner correction, pop depth (`brpop`), "below the status bar" pop grows from under it.
     * 11: pop depth may be shallower than the status bar (16 dp minimum); the bar thins to fit a shallow pop.
     */
    const val HOOK_VERSION = 11

    /** First hook version that understands [KEY_COMMAND]. */
    const val MIN_VERSION_RESTART_COMMAND = 2
}

/** Hook features that report their own status in the heartbeat. */
object HookFeatures {
    const val BACK = "back"
    const val BRIGHTNESS = "bright"
}

/**
 * How one hook feature is doing inside SystemUI, written to the heartbeat as `f.<feature>=<state>[:<detail>]`.
 *  - [State.ACTIVE]: everything resolved.
 *  - [State.PARTIAL]: works, but some optional parts were missing and use defaults ([detail] lists them).
 *  - [State.UNSUPPORTED]: required classes/methods/fields are missing on this ROM; the feature stays stock.
 */
data class HookFeatureStatus(val state: State, val detail: String = "") {
    enum class State(val wire: String) { ACTIVE("ok"), PARTIAL("partial"), UNSUPPORTED("unsupported") }

    fun encode(): String = state.wire + if (detail.isEmpty()) "" else ":" + clean(detail)

    companion object {
        /** The heartbeat is a `;`-separated `key=value` list: keep details free of those characters. */
        fun clean(text: String): String = text.replace(Regex("[;=\\n\\r]"), " ").trim().take(160)

        fun decode(raw: String?): HookFeatureStatus? {
            if (raw.isNullOrBlank()) return null
            val wire = raw.substringBefore(':')
            val state = State.entries.firstOrNull { it.wire == wire } ?: return null
            return HookFeatureStatus(state, raw.substringAfter(':', "").trim())
        }
    }
}

/** Colors of the back pop for one theme. [chevron] null = automatic (see [BackHookConfig.autoChevronColor]). */
data class BackPopColors(
    val bulge: Int = 0xFF000000.toInt(),
    val chevron: Int? = null,
    val glow: Int = BackHookConfig.DEFAULT_GLOW_COLOR
)

data class BackHookConfig(
    val enabled: Boolean = false,
    val protrusionDp: Float = DEFAULT_PROTRUSION_DP,
    val heightDp: Float = DEFAULT_HEIGHT_DP,
    val chevron: Boolean = true,
    val glow: Boolean = false,
    val dark: BackPopColors = BackPopColors(),
    val light: BackPopColors = dark,
    /** Which set to draw: [THEME_DARK], [THEME_LIGHT], or [THEME_SYSTEM] (SystemUI's own night mode). */
    val theme: String = THEME_DARK,
    /** Status-bar brightness swipe; it draws in the back pop's colors. */
    val brightness: BrightnessSwipeConfig = BrightnessSwipeConfig()
) {
    fun serialize(): String =
        "v=4;en=${if (enabled) 1 else 0};" +
            "prot=$protrusionDp;h=$heightDp;chev=${if (chevron) 1 else 0};glow=${if (glow) 1 else 0};" +
            "theme=$theme;" + colors("", dark) + ";" + colors("l", light) + ";" + brightness.serialize()

    private fun colors(prefix: String, c: BackPopColors): String =
        "${prefix}color=${hex(c.bulge)};" +
            (c.chevron?.let { "${prefix}chevc=${hex(it)};" } ?: "") +
            "${prefix}glowc=${hex(c.glow)}"

    /** Colors for the given night-mode state of SystemUI. */
    fun colorsFor(systemIsLight: Boolean): BackPopColors = when (theme) {
        THEME_LIGHT -> light
        THEME_SYSTEM -> if (systemIsLight) light else dark
        else -> dark
    }

    companion object {
        const val DEFAULT_PROTRUSION_DP = 28f
        const val DEFAULT_HEIGHT_DP = 140f
        const val DEFAULT_GLOW_COLOR = 0xFFFFFFFF.toInt()
        const val MIN_PROTRUSION_DP = 8f
        const val MAX_PROTRUSION_DP = 80f   // the SystemUI panel window is 105 dp wide
        const val MIN_HEIGHT_DP = 60f
        const val MAX_HEIGHT_DP = 240f      // the SystemUI panel window is 268 dp tall

        const val THEME_DARK = "dark"
        const val THEME_LIGHT = "light"
        const val THEME_SYSTEM = "system"

        private fun hex(argb: Int) = Integer.toHexString(argb)

        /** Chevron color used when none is set: white on a dark (or mostly transparent) bulge, near-black otherwise. */
        fun autoChevronColor(bulgeColor: Int): Int {
            val alpha = (bulgeColor ushr 24) and 0xFF
            if (alpha < 110) return 0xFFFFFFFF.toInt()
            val luma = 0.299f * ((bulgeColor shr 16) and 0xFF) +
                0.587f * ((bulgeColor shr 8) and 0xFF) +
                0.114f * (bulgeColor and 0xFF)
            return if (luma < 150f) 0xFFFFFFFF.toInt() else 0xFF1C1C1E.toInt()
        }

        /** Tolerant parser: anything unparseable (null, "0", garbage) means "disabled". Reads v1-v4. */
        fun parse(raw: String?): BackHookConfig {
            if (raw.isNullOrBlank()) return BackHookConfig()
            val map = HashMap<String, String>()
            for (part in raw.split(';')) {
                val eq = part.indexOf('=')
                if (eq > 0) map[part.substring(0, eq).trim()] = part.substring(eq + 1).trim()
            }
            val defaults = BackHookConfig()
            fun color(key: String): Int? = map[key]?.let { runCatching { it.toLong(16).toInt() }.getOrNull() }
            fun colors(prefix: String) = BackPopColors(
                bulge = color("${prefix}color") ?: defaults.dark.bulge,
                chevron = color("${prefix}chevc"),
                glow = color("${prefix}glowc") ?: DEFAULT_GLOW_COLOR
            )
            val dark = colors("")
            return BackHookConfig(
                enabled = map["en"] == "1",
                protrusionDp = (map["prot"]?.toFloatOrNull() ?: defaults.protrusionDp)
                    .coerceIn(MIN_PROTRUSION_DP, MAX_PROTRUSION_DP),
                heightDp = (map["h"]?.toFloatOrNull() ?: defaults.heightDp)
                    .coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP),
                chevron = map["chev"]?.let { it == "1" } ?: defaults.chevron,
                glow = map["glow"]?.let { it == "1" } ?: defaults.glow,
                dark = dark,
                light = if (map.containsKey("lcolor")) colors("l") else dark,
                theme = when (map["theme"]) {
                    THEME_LIGHT -> THEME_LIGHT
                    THEME_SYSTEM -> THEME_SYSTEM
                    else -> THEME_DARK
                },
                brightness = BrightnessSwipeConfig.parse(map)
            )
        }
    }
}

object BrightnessSwipeContract {
    /** First hook version with the brightness swipe. */
    const val MIN_HOOK_VERSION = 5

    /** First hook version that knows every current brightness option (6: `brtake`/`brcover`, 10: corner + depth,
     *  11: shallow pops). */
    const val OPTIONS_HOOK_VERSION = 11
}

/**
 * Status-bar brightness swipe. Config keys `br*` inside [BackHookConfig]; missing keys (older Nudge+) = defaults, so
 * the feature stays off until the app sends it.
 */
data class BrightnessSwipeConfig(
    val enabled: Boolean = false,
    /** Length of the brightness pill. */
    val lengthDp: Float = DEFAULT_LENGTH_DP,
    /** Thickness of the brightness pill. */
    val thicknessDp: Float = DEFAULT_THICKNESS_DP,
    /** 1 = dragging one pill length covers the whole range; 2 = half a length. */
    val sensitivity: Float = 1f,
    /** Touches that start this close to the left / right screen end are left alone. */
    val deadZoneLeftDp: Float = 0f,
    val deadZoneRightDp: Float = 0f,
    /** How long the pop stays after the finger lifts, before it eases out. */
    val hideDelayMs: Int = DEFAULT_HIDE_DELAY_MS,
    /** Also on the lock screen (off by default). */
    val onLockScreen: Boolean = false,
    /** How readily a sideways drag is taken over from the shade: 1 = past the touch slop and |dx| > 2·|dy|. */
    val takeover: Float = 1f,
    /** True: the pill sits over the status bar. False: just below it, so the finger doesn't cover it. */
    val coverStatusBar: Boolean = false,
    /** Corner correction: true = the side curves start at the display's corner radius ("Match screen corners"). */
    val cornerAuto: Boolean = true,
    /**
     * Manual corner correction (when [cornerAuto] is off): where the side curves leave the edge, measured from each
     * screen side. Negative values start them outside the screen.
     */
    val cornerInsetDp: Float = 0f,
    /** How deep the pop itself is, measured from its edge (screen top, or the bottom of the status bar). */
    val popDepthDp: Float = DEFAULT_POP_DEPTH_DP
) {

    fun serialize(): String =
        "br=${if (enabled) 1 else 0};brlen=$lengthDp;brth=$thicknessDp;brsens=$sensitivity;" +
            "brdzl=$deadZoneLeftDp;brdzr=$deadZoneRightDp;brhide=$hideDelayMs;brlock=${if (onLockScreen) 1 else 0};" +
            "brtake=$takeover;brcover=${if (coverStatusBar) 1 else 0};" +
            "brcauto=${if (cornerAuto) 1 else 0};brcorner=$cornerInsetDp;brpop=$popDepthDp"

    fun sanitized(): BrightnessSwipeConfig = copy(
        lengthDp = lengthDp.coerceIn(MIN_LENGTH_DP, MAX_LENGTH_DP),
        thicknessDp = thicknessDp.coerceIn(MIN_THICKNESS_DP, MAX_THICKNESS_DP),
        sensitivity = sensitivity.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY),
        deadZoneLeftDp = deadZoneLeftDp.coerceIn(0f, MAX_DEAD_ZONE_DP),
        deadZoneRightDp = deadZoneRightDp.coerceIn(0f, MAX_DEAD_ZONE_DP),
        hideDelayMs = hideDelayMs.coerceIn(MIN_HIDE_DELAY_MS, MAX_HIDE_DELAY_MS),
        takeover = takeover.coerceIn(MIN_TAKEOVER, MAX_TAKEOVER),
        cornerInsetDp = cornerInsetDp.coerceIn(MIN_CORNER_INSET_DP, MAX_CORNER_INSET_DP),
        popDepthDp = popDepthDp.coerceIn(MIN_POP_DEPTH_DP, MAX_POP_DEPTH_DP)
    )

    companion object {
        const val DEFAULT_LENGTH_DP = 200f
        const val MIN_LENGTH_DP = 120f
        const val MAX_LENGTH_DP = 320f
        const val DEFAULT_THICKNESS_DP = 26f
        const val MIN_THICKNESS_DP = 16f
        const val MAX_THICKNESS_DP = 44f
        const val MIN_SENSITIVITY = 0.5f
        const val MAX_SENSITIVITY = 3f
        const val MAX_DEAD_ZONE_DP = 120f
        const val DEFAULT_HIDE_DELAY_MS = 1000
        const val MIN_HIDE_DELAY_MS = 200
        const val MAX_HIDE_DELAY_MS = 4000
        const val MIN_TAKEOVER = 0.5f
        const val MAX_TAKEOVER = 2f
        const val MIN_CORNER_INSET_DP = -24f
        const val MAX_CORNER_INSET_DP = 80f
        const val DEFAULT_POP_DEPTH_DP = 40f
        const val MIN_POP_DEPTH_DP = 16f
        const val MAX_POP_DEPTH_DP = 96f

        fun parse(map: Map<String, String>): BrightnessSwipeConfig {
            val d = BrightnessSwipeConfig()
            return BrightnessSwipeConfig(
                enabled = map["br"] == "1",
                lengthDp = map["brlen"]?.toFloatOrNull() ?: d.lengthDp,
                thicknessDp = map["brth"]?.toFloatOrNull() ?: d.thicknessDp,
                sensitivity = map["brsens"]?.toFloatOrNull() ?: d.sensitivity,
                deadZoneLeftDp = map["brdzl"]?.toFloatOrNull() ?: d.deadZoneLeftDp,
                deadZoneRightDp = map["brdzr"]?.toFloatOrNull() ?: d.deadZoneRightDp,
                hideDelayMs = map["brhide"]?.toIntOrNull() ?: d.hideDelayMs,
                onLockScreen = map["brlock"] == "1",
                takeover = map["brtake"]?.toFloatOrNull() ?: d.takeover,
                coverStatusBar = map["brcover"] == "1",
                // Hook-version-9 apps sent no brcauto and brcorner=-1 for "auto".
                cornerAuto = map["brcauto"]?.let { it == "1" } ?: ((map["brcorner"]?.toFloatOrNull() ?: -1f) < 0f),
                cornerInsetDp = map["brcorner"]?.toFloatOrNull()
                    ?.takeIf { map.containsKey("brcauto") || it >= 0f } ?: d.cornerInsetDp,
                popDepthDp = map["brpop"]?.toFloatOrNull() ?: d.popDepthDp
            ).sanitized()
        }
    }
}

/**
 * Brightness math shared by the hook and the tests: AOSP's gamma curve (settingslib BrightnessUtils, inlined in
 * SystemUI 17, so it's duplicated here) on SystemUI's 0..65535 slider scale, plus the relative drag mapping.
 */
object BrightnessMath {
    const val GAMMA_SPACE_MAX = 65535
    private const val R = 0.5f
    private const val A = 0.17883277f
    private const val B = 0.28466892f
    private const val C = 0.5599107f

    /** Slider position (0..[GAMMA_SPACE_MAX]) to linear brightness between [min] and [max]. */
    fun gammaToLinear(gamma: Int, min: Float, max: Float, disableGamma: Boolean = false): Float {
        val norm = gamma.coerceIn(0, GAMMA_SPACE_MAX) / GAMMA_SPACE_MAX.toFloat()
        if (disableGamma) return min + (max - min) * norm
        val ret = if (norm <= R) (norm / R) * (norm / R) else kotlin.math.exp((norm - C) / A) + B
        return min + (max - min) * (ret.coerceIn(0f, 12f) / 12f)
    }

    /** Linear brightness between [min] and [max] to a slider position. */
    fun linearToGamma(linear: Float, min: Float, max: Float, disableGamma: Boolean = false): Int {
        if (max <= min) return 0
        val norm = ((linear - min) / (max - min)).coerceIn(0f, 1f)
        if (disableGamma) return kotlin.math.round(norm * GAMMA_SPACE_MAX).toInt()
        val v = norm * 12f
        val ret = if (v <= 1f) kotlin.math.sqrt(v) * R else A * kotlin.math.ln(v - B) + C
        return kotlin.math.round(ret.coerceIn(0f, 1f) * GAMMA_SPACE_MAX).toInt()
    }

    /**
     * Relative drag: starts at the current brightness and never jumps. Past either end the anchor moves with the
     * finger, so dragging back changes brightness right away.
     */
    class RelativeSlider(startGamma: Int, private var anchorX: Float, private val pxPerFullRange: Float) {
        var gamma: Int = startGamma.coerceIn(0, GAMMA_SPACE_MAX)
            private set
        private var startGamma = gamma

        /** New finger x; returns true when this move just hit 0 or the maximum (for a haptic tick). */
        fun moveTo(x: Float): Boolean {
            val before = gamma
            val raw = startGamma + ((x - anchorX) / pxPerFullRange * GAMMA_SPACE_MAX)
            gamma = when {
                raw >= GAMMA_SPACE_MAX -> { startGamma = GAMMA_SPACE_MAX; anchorX = x; GAMMA_SPACE_MAX }
                raw <= 0f -> { startGamma = 0; anchorX = x; 0 }
                else -> raw.toInt()
            }
            return gamma != before && (gamma == 0 || gamma == GAMMA_SPACE_MAX)
        }
    }

    /** Which way a status-bar drag is going, once it is past [slop]. */
    enum class Direction { UNDECIDED, HORIZONTAL, VERTICAL }

    /**
     * Horizontal only when clearly so; anything else that moved past the slop is left alone. [takeover] 1 means past
     * the slop and |dx| > 2·|dy|. Higher takes over sooner (shorter distance, steeper angle allowed, down to 45° at 2),
     * lower needs a longer and flatter drag.
     */
    fun classify(dx: Float, dy: Float, slop: Float, takeover: Float = 1f): Direction {
        val ax = kotlin.math.abs(dx)
        val ay = kotlin.math.abs(dy)
        val t = takeover.coerceIn(BrightnessSwipeConfig.MIN_TAKEOVER, BrightnessSwipeConfig.MAX_TAKEOVER)
        val distance = slop / t
        val ratio = (2f / t).coerceAtLeast(1f)
        return when {
            ax > distance && ax > ratio * ay -> Direction.HORIZONTAL
            ay > slop -> Direction.VERTICAL
            else -> Direction.UNDECIDED
        }
    }
}
