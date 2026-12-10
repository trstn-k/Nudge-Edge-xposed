package com.nudge.edge.ui.plus

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.nudge.edge.data.SettingsRepository
import com.nudge.edge.model.NudgeSettings
import kotlin.coroutines.cancellation.CancellationException

/*
 * Nudge+ settings UI: three tabs (Features, Appearance, Settings) and, like the Android Settings app, a list of
 * features where each row opens that feature's page. A small state-based back stack per tab (no navigation library):
 * system back and predictive back pop it, scroll positions survive going back, and tab + stacks survive rotation.
 */

enum class PlusTab(val label: String, val icon: ImageVector) {
    FEATURES("Features", Icons.Rounded.Widgets),
    APPEARANCE("Appearance", Icons.Rounded.Palette),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

/** Page routes. Feature pages live on the Features tab, `settings/…` pages on the Settings tab. */
object PlusRoutes {
    const val EDGE_POPS = "edge_pops"
    const val POP_VOLUME = "edge_pops/volume"
    const val POP_POWER = "edge_pops/power"
    const val POP_EXTRA = "edge_pops/extra"
    const val VOLUME_SLIDER = "volume_slider"
    const val AUDIO_MIXER = "audio_mixer"
    const val DND = "dnd"
    const val ACTIONS = "actions"
    const val NUDGES = "nudges"
    private const val NUDGE_PREFIX = "nudges/"
    const val BACK_GESTURE = "back_gesture"
    const val BRIGHTNESS = "brightness"

    const val S_ACCESS = "settings/access"
    const val S_PERMISSIONS = "settings/permissions"
    const val S_BUTTONS = "settings/buttons"
    const val S_XPOSED = "settings/xposed"
    const val S_HAPTICS = "settings/haptics"
    const val S_CLOAKED = "settings/cloaked"
    const val S_UPDATES = "settings/updates"
    const val S_ABOUT = "settings/about"

    fun nudge(id: String) = NUDGE_PREFIX + id
    fun nudgeId(route: String): String? = route.takeIf { it.startsWith(NUDGE_PREFIX) }?.removePrefix(NUDGE_PREFIX)

    fun title(route: String, settings: NudgeSettings): String = when (route) {
        EDGE_POPS -> "Edge Pops"
        POP_VOLUME -> "Volume buttons"
        POP_POWER -> "Power button"
        POP_EXTRA -> "Extra button"
        VOLUME_SLIDER -> "Volume Slider"
        AUDIO_MIXER -> "Audio Mixer"
        DND -> "DND / Silent Panel"
        ACTIONS -> "Actions Panel"
        NUDGES -> "Persistent Nudges"
        BACK_GESTURE -> "Back Gesture"
        BRIGHTNESS -> "Brightness Swipe"
        S_ACCESS -> "Access"
        S_PERMISSIONS -> "Permissions"
        S_BUTTONS -> "Hardware buttons"
        S_XPOSED -> "Xposed module"
        S_HAPTICS -> "Haptics"
        S_CLOAKED -> "Cloaked apps"
        S_UPDATES -> "Updates"
        S_ABOUT -> "About"
        else -> nudgeId(route)?.let { id ->
            val index = settings.persistentNudges.indexOfFirst { it.id == id }
            if (index >= 0) "Nudge ${index + 1}" else "Nudge"
        } ?: route
    }
}

/** Current tab and one back stack per tab. */
class PlusNavigator(
    initialTab: PlusTab = PlusTab.FEATURES,
    stacks: Map<PlusTab, List<String>> = emptyMap()
) {
    var tab by mutableStateOf(initialTab)
        private set
    private val stacks: Map<PlusTab, SnapshotStateList<String>> =
        PlusTab.entries.associateWith { t -> mutableStateListOf<String>().apply { addAll(stacks[t].orEmpty()) } }

    /** True when the last change opened a page (the new page slides in); false after going back or switching tabs. */
    var lastWasPush by mutableStateOf(false)
        private set

    fun stack(t: PlusTab = tab): List<String> = stacks.getValue(t)
    val current: String? get() = stacks.getValue(tab).lastOrNull()

    fun open(route: String) {
        stacks.getValue(tab).add(route)
        lastWasPush = true
    }

    /** Jumps to a page on another tab (e.g. a feature's requirement → Settings → Permissions). */
    fun openOn(target: PlusTab, route: String?) {
        tab = target
        stacks.getValue(target).apply {
            clear()
            if (route != null) add(route)
        }
        lastWasPush = route != null
    }

    fun select(t: PlusTab) {
        if (t == tab) {
            stacks.getValue(t).clear() // tapping the current tab goes back to its list
        }
        tab = t
        lastWasPush = false
    }

    val canGoBack: Boolean get() = stacks.getValue(tab).isNotEmpty() || tab != PlusTab.FEATURES

    /** Pops one page; at a tab's list, goes back to Features. Returns the state key that was left, if a page closed. */
    fun back(): String? {
        lastWasPush = false
        val s = stacks.getValue(tab)
        if (s.isNotEmpty()) {
            val key = keyFor(tab, s.last())
            s.removeAt(s.lastIndex)
            return key
        }
        if (tab != PlusTab.FEATURES) tab = PlusTab.FEATURES
        return null
    }

    companion object {
        fun keyFor(tab: PlusTab, route: String?) = "${tab.name}:${route ?: "root"}"

        val Saver = listSaver<PlusNavigator, String>(
            save = { nav -> listOf(nav.tab.name) + PlusTab.entries.map { t -> nav.stack(t).joinToString("|") } },
            restore = { saved ->
                val tab = runCatching { PlusTab.valueOf(saved[0]) }.getOrDefault(PlusTab.FEATURES)
                val stacks = PlusTab.entries.mapIndexed { i, t ->
                    t to saved.getOrNull(i + 1).orEmpty().split('|').filter { it.isNotBlank() }
                }.toMap()
                PlusNavigator(tab, stacks)
            }
        )
    }
}

/** What every Nudge+ screen needs, provided once by [PlusRoot]. */
class PlusEnv(
    val settings: NudgeSettings,
    val repository: SettingsRepository,
    val serviceActive: Boolean,
    val musicVolumeFraction: Float,
    val musicMaxVolume: Int,
    val portraitAxisDp: Float,
    val landscapeAxisDp: Float,
    val screenWidthDp: Float,
    val screenHeightDp: Float,
    val displayRotation: Int,
    val nav: PlusNavigator,
    val onOpenAccessibilitySettings: () -> Unit,
    /** What the app currently previews (a slider being dragged, …); NONE when idle. */
    val livePreviewTarget: com.nudge.edge.model.PreviewTarget
)

val LocalPlusEnv = compositionLocalOf<PlusEnv> { error("PlusEnv not provided") }

/** Root of the Nudge+ settings UI; MainScreen shows it in place of the four upstream tabs. */
@Composable
fun PlusRoot(
    settings: NudgeSettings,
    serviceActive: Boolean,
    repository: SettingsRepository,
    musicVolumeFraction: Float,
    musicMaxVolume: Int,
    portraitAxisDp: Float,
    landscapeAxisDp: Float,
    screenWidthDp: Float,
    screenHeightDp: Float,
    displayRotation: Int,
    livePreviewTarget: com.nudge.edge.model.PreviewTarget,
    onOpenAccessibilitySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val nav = rememberSaveable(saver = PlusNavigator.Saver) { PlusNavigator() }
    val env = PlusEnv(
        settings = settings,
        repository = repository,
        serviceActive = serviceActive,
        musicVolumeFraction = musicVolumeFraction,
        musicMaxVolume = musicMaxVolume,
        portraitAxisDp = portraitAxisDp,
        landscapeAxisDp = landscapeAxisDp,
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
        displayRotation = displayRotation,
        nav = nav,
        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
        livePreviewTarget = livePreviewTarget
    )
    // The System UI hook's config follows settings and colors app-wide, not only while a back-gesture card is shown.
    com.nudge.edge.xposed.PlusBackHookSync(settings)
    com.nudge.edge.extrabutton.ExtraButtonPopupEffect()

    CompositionLocalProvider(LocalPlusEnv provides env) {
        Surface(modifier = modifier, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(modifier = Modifier.fillMaxSize()) {
                PlusTopBar(nav = nav, settings = settings)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    PlusNavContent(nav)
                }
                NavigationBar {
                    PlusTab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = nav.tab == t,
                            onClick = { nav.select(t) },
                            icon = { Icon(imageVector = t.icon, contentDescription = t.label) },
                            label = {
                                Text(
                                    text = t.label,
                                    fontWeight = if (nav.tab == t) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlusTopBar(nav: PlusNavigator, settings: NudgeSettings) {
    val route = nav.current
    if (route == null) {
        val env = LocalPlusEnv.current
        if (nav.tab == PlusTab.FEATURES) {
            com.nudge.edge.ui.settings.DevicePreviewHeader(
                serviceActive = env.serviceActive,
                onStatusClick = env.onOpenAccessibilitySettings
            )
        } else {
            Text(
                text = nav.tab.label,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            )
        }
    } else {
        TopAppBar(
            title = {
                Text(
                    text = PlusRoutes.title(route, settings),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold
                )
            },
            navigationIcon = {
                IconButton(onClick = { nav.back() }) {
                    Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        )
    }
}

/**
 * The page of the current tab/route. Every page keeps its saveable state (scroll position, expanded sections) under
 * its own key while it is on the back stack. During a predictive back gesture the previous page is drawn underneath
 * and the current one shrinks towards the swipe, as Android's guidelines describe.
 */
@Composable
private fun PlusNavContent(nav: PlusNavigator) {
    val holder = rememberSaveableStateHolder()
    val tab = nav.tab
    val stack = nav.stack(tab)
    val route = stack.lastOrNull()
    val key = PlusNavigator.keyFor(tab, route)

    var backProgress by remember { mutableFloatStateOf(0f) }
    var fromLeft by remember { mutableStateOf(true) }
    PredictiveBackHandler(enabled = nav.canGoBack) { events ->
        try {
            events.collect { e ->
                backProgress = e.progress
                fromLeft = e.swipeEdge == BackEventCompat.EDGE_LEFT
            }
            nav.back()
        } catch (e: CancellationException) {
            // gesture cancelled: stay
        } finally {
            backProgress = 0f
        }
    }

    // A newly opened page starts offset and transparent in its very first frame, then slides in.
    val enter = remember(key) { Animatable(if (nav.lastWasPush) 1f else 0f) }
    LaunchedEffect(key) {
        enter.animateTo(0f, tween(durationMillis = 240, easing = FastOutSlowInEasing))
    }

    // Forget the saved state (scroll position, …) of pages that left the back stack, however they were closed.
    val provided = remember { mutableSetOf<String>() }
    val live = PlusTab.entries.flatMap { t -> listOf(PlusNavigator.keyFor(t, null)) + nav.stack(t).map { PlusNavigator.keyFor(t, it) } }.toSet()
    provided.add(key)
    LaunchedEffect(live) {
        val gone = provided - live
        gone.forEach { holder.removeState(it) }
        provided.removeAll(gone)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val peeking = backProgress > 0f && stack.isNotEmpty()
        if (peeking) {
            val previous = stack.getOrNull(stack.size - 2)
            val previousKey = PlusNavigator.keyFor(tab, previous)
            provided.add(previousKey)
            holder.SaveableStateProvider(previousKey) {
                PlusScreen(tab, previous)
            }
        }
        val corner = (28 * backProgress).dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (peeking) {
                        val s = 1f - 0.1f * backProgress
                        scaleX = s
                        scaleY = s
                        translationX = (if (fromLeft) 1f else -1f) * size.width * 0.05f * backProgress
                        shape = RoundedCornerShape(corner)
                        clip = true
                    } else {
                        translationX = enter.value * size.width * 0.12f
                        alpha = 1f - enter.value
                        shape = RectangleShape
                        clip = false
                    }
                }
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            holder.SaveableStateProvider(key) {
                PlusScreen(tab, route)
            }
        }
    }
}

/** Which screen a tab/route shows. */
@Composable
private fun PlusScreen(tab: PlusTab, route: String?) {
    when {
        route == null -> when (tab) {
            PlusTab.FEATURES -> FeaturesScreen()
            PlusTab.APPEARANCE -> AppearanceScreen()
            PlusTab.SETTINGS -> PlusSettingsScreen()
        }
        else -> PlusPageFor(route)
    }
}
