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
     */
    const val HOOK_VERSION = 4

    /** First hook version that understands [KEY_COMMAND]. */
    const val MIN_VERSION_RESTART_COMMAND = 2
}

/** Hook features that report their own status in the heartbeat. */
object HookFeatures {
    const val BACK = "back"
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
    val theme: String = THEME_DARK
) {
    fun serialize(): String =
        "v=3;en=${if (enabled) 1 else 0};" +
            "prot=$protrusionDp;h=$heightDp;chev=${if (chevron) 1 else 0};glow=${if (glow) 1 else 0};" +
            "theme=$theme;" + colors("", dark) + ";" + colors("l", light)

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

        /** Tolerant parser: anything unparseable (null, "0", garbage) means "disabled". Reads v1-v3. */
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
                }
            )
        }
    }
}
