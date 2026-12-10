package com.nudge.edge.ui.plus

/**
 * Parts of the upstream settings tabs and cards that the Nudge+ UI places on its own pages.
 *
 * The upstream composables (PopSetupTab, SliderHudTab, SystemTab, DndPanelCard, ActionsPanelCard, PersistentNudgesCard,
 * ModesPermissionsHeader) take an optional `plusParts: Set<PlusPart>?`. `null` (upstream's call) draws everything as
 * before; a set draws only those parts, without the card's own title and master switch (the Nudge+ page has a banner).
 * Every such check in an upstream file is marked `[nudge+]`. The mapping old place → new page is in docs/FORK-CHANGES.md.
 */
enum class PlusPart {
    // PopSetupTab (Edge Pop tab)
    POP_EDGE_SIDE, POP_STYLE, POP_TIMEOUT, POP_VOLUME, POP_POWER, POP_LANDSCAPE,

    // SliderHudTab (Slider HUD tab), volume slider
    HUD_WHEN_OFF, HUD_EDGE_SIDE, HUD_STYLE, HUD_THIN, HUD_SHOW_DELAY, HUD_COUNTER, HUD_PER_APP,
    HUD_AUTO_HIDE, HUD_POSITION, HUD_SIZE, HUD_TRIGGER_MODE, HUD_LANDSCAPE,

    // SliderHudTab, audio mixer card
    MIXER_LAYOUT, MIXER_CALL,

    // SystemTab (Settings tab)
    SYS_UPDATES, SYS_REQUIRED, SYS_PRIVILEGED, SYS_HAPTICS, SYS_LIGHT_MODE, SYS_ABOUT,

    // ModesPermissionsHeader (Actions tab)
    PERM_DND, PERM_NOTIF, PERM_POWER,

    // DndPanelCard (Actions tab)
    DND_MODE, DND_TRIGGER, DND_TIMEOUT, DND_POSITION, DND_LANDSCAPE, DND_SIZE, DND_LABELS,

    // ActionsPanelCard (Actions tab)
    ACTIONS_HOWTO, ACTIONS_TRIGGER, ACTIONS_TIMEOUT, ACTIONS_POSITION, ACTIONS_LANDSCAPE, ACTIONS_SIZE, ACTIONS_LABELS,
    ACTIONS_MODES,

    // PersistentNudgesCard (Actions tab)
    PN_SIZE, PN_LIST;

    /** True when this part is drawn: always in upstream's full layout (`parts == null`). */
    fun shownIn(parts: Set<PlusPart>?): Boolean = parts == null || this in parts

    companion object {
        /** True when any of [these] is drawn (for a container holding several parts). */
        fun anyShownIn(parts: Set<PlusPart>?, vararg these: PlusPart): Boolean =
            parts == null || these.any { it in parts }
    }
}
