package com.nudge.edge.ui.plus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.model.PreviewTarget
import com.nudge.edge.model.hudColors
import com.nudge.edge.model.resolvedEdgePopColor
import com.nudge.edge.ui.settings.DevicePreviewCanvas

/**
 * A Nudge+ page: optional live preview pinned at the top (it doesn't scroll away), then the scrolling content.
 * The scroll position is saveable, so it survives going back to this page and rotation.
 */
@Composable
fun PlusPage(
    preview: PreviewTarget? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (preview != null) PlusPreviewPane(preview)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(modifier = Modifier.height(4.dp))
            content()
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * The existing device preview (phone outline with edge pops and the slider), in the current colors. Shows [target]
 * highlighted, or whatever is being previewed right now; tapping a pop or the slider shows it on the real screen.
 */
@Composable
fun PlusPreviewPane(target: PreviewTarget) {
    val env = LocalPlusEnv.current
    val shown = if (env.livePreviewTarget != PreviewTarget.NONE) env.livePreviewTarget else target
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(196.dp)
    ) {
        DevicePreviewCanvas(
            settings = env.settings,
            previewTarget = shown,
            musicVolumeFraction = env.musicVolumeFraction,
            realScreenWidthDp = env.screenWidthDp,
            realScreenHeightDp = env.screenHeightDp,
            displayRotation = env.displayRotation,
            onPreviewTap = { t -> env.repository.requestLivePreview(t, durationMs = 1500L) },
            modifier = Modifier.padding(top = 6.dp),
            plusColors = PlusPreviewColors.of(env.settings)
        )
    }
}

/** Colors for the device preview: stock look, or the user's palette. */
data class PlusPreviewColors(
    val pop: Color,
    val housing: Color,
    val track: Color,
    val fill: Color,
    val icon: Color,
    val iconOnFill: Color
) {
    companion object {
        /** What DevicePreviewCanvas always drew before. */
        val STOCK = PlusPreviewColors(
            pop = Color.Black,
            housing = Color.Black,
            track = Color(0xFF2C2C2E),
            fill = Color.White,
            icon = Color.White,
            iconOnFill = Color(0xFF6E6E73)
        )

        fun of(settings: NudgeSettings): PlusPreviewColors {
            val hud = settings.hudColors()
            return PlusPreviewColors(
                pop = Color(settings.resolvedEdgePopColor),
                housing = Color(hud.housing),
                track = Color(hud.track),
                fill = Color(hud.fill),
                icon = Color(hud.icon),
                iconOnFill = Color(hud.iconOnFill)
            )
        }
    }
}
