package com.nudge.edge.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nudge.edge.data.SettingsRepository
import com.nudge.edge.model.HudColors
import com.nudge.edge.model.NudgeColorDefaults
import com.nudge.edge.model.NudgeSettings
import com.nudge.edge.model.PreviewTarget
import com.nudge.edge.model.hasCustomColors
import com.nudge.edge.model.hudColors
import com.nudge.edge.model.palette
import com.nudge.edge.model.resolvedEdgePopColor

/** Preset swatches offered by every color editor. */
private val ColorPresets: List<Int> = listOf(
    0xFF000000.toInt(), // black (stock housing / edge pop)
    0xFF1C1C1E.toInt(), // graphite
    0xFF2C2C2E.toInt(), // charcoal (stock track)
    0xFF3A3A3C.toInt(), // neutral grey
    0xFF636366.toInt(), // grey
    0xFFFFFFFF.toInt(), // white
    0x99000000.toInt(), // 60 % black
    0xFF0A84FF.toInt(), // blue
    0xFF64D2FF.toInt(), // teal
    0xFF30D158.toInt(), // green
    0xFFFF9F0A.toInt(), // orange
    0xFFFF453A.toInt(), // red
    0xFFBF5AF2.toInt()  // purple
)

/** A color row contributed by another feature (e.g. the back-gesture hook) to the advanced color list. */
@Immutable
data class ExtraColorSlot(
    val key: String,
    val title: String,
    val subtitle: String,
    /** Resolved color shown on the row. */
    val argb: Int,
    /** What "Default" resets to (shown when the user opens the editor without a custom color). */
    val defaultArgb: Int,
    val isCustom: Boolean,
    val onChange: (Int?) -> Unit
)

/** Optional additions to [ColorsCard] from other features. */
@Immutable
data class ColorCardExtras(
    /** Extra rows in advanced mode. */
    val advancedSlots: List<ExtraColorSlot> = emptyList(),
    /** What else the simple base / accent colors are applied to, e.g. "back bulge". */
    val baseAlsoColors: List<String> = emptyList(),
    val accentAlsoColors: List<String> = emptyList(),
    /** Called by "Reset all" in addition to resetting Nudge's own colors. */
    val onResetAll: () -> Unit = {}
)

private enum class HudColorSlot(val title: String, val subtitle: String) {
    HOUSING("Housing", "Notch around the slider"),
    TRACK("Track", "Empty part of the pill"),
    FILL("Fill", "Volume level"),
    ICON("Icon", "Icon and counter on the track"),
    ICON_ON_FILL("Icon on fill", "Icon and counter on the fill"),
    EDGE_POP("Edge pops", "Fill of the volume and power pops")
}

/**
 * Unified colors for the slider HUD and the edge pops (plus whatever [extras] adds).
 * Simple mode: base + accent, everything else derived. Advanced mode: every slot individually.
 */
@Composable
fun ColorsCard(
    settings: NudgeSettings,
    repository: SettingsRepository,
    extras: ColorCardExtras = ColorCardExtras()
) {
    var expandedSlot by rememberSaveable { mutableStateOf<String?>(null) }
    val resolved = settings.hudColors()
    val stock = HudColors.stock(settings.lightMode)
    val palette = settings.palette()
    val themeName = if (settings.lightMode) "Light Mode" else "Dark Mode"
    val hasCustom = settings.hasCustomColors || (settings.advancedColors && extras.advancedSlots.any { it.isCustom })
    val simplePreview = if (settings.enableVolumeSliderHud) PreviewTarget.HUD else PreviewTarget.POP_BOTH

    fun togglePreview(key: String, expanded: Boolean, target: PreviewTarget) {
        expandedSlot = if (expanded) null else key
        if (!expanded) repository.requestLivePreview(target, durationMs = 2500L)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Colors",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$themeName colors · ${if (hasCustom) "custom" else "stock"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (hasCustom) {
                    TextButton(
                        onClick = {
                            expandedSlot = null
                            repository.resetColors()
                            extras.onResetAll()
                        }
                    ) {
                        Text("Reset all")
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        expandedSlot = null
                        repository.setAdvancedColors(!settings.advancedColors)
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Advanced Colors",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (settings.advancedColors) {
                            "Every color picked individually"
                        } else {
                            "Off: one base and one accent color, the rest is derived"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = settings.advancedColors,
                    onCheckedChange = {
                        expandedSlot = null
                        repository.setAdvancedColors(it)
                    }
                )
            }

            Text(
                text = "Dark and Light Mode keep separate colors. You are editing the $themeName colors" +
                    if (settings.followSystemTheme) " (set by the system theme)." else "; switch Light Mode to edit the other set.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (!settings.advancedColors) {
                val baseKey = "simple_base"
                val baseExpanded = expandedSlot == baseKey
                ColorSlotRow(
                    title = "Base Color",
                    subtitle = (listOf("Housing", "edge pops") + extras.baseAlsoColors).joinToString(", ") +
                        ". Track and icons are derived from it.",
                    argb = resolved.housing,
                    isCustom = palette.baseColor != null,
                    expanded = baseExpanded,
                    alwaysShowSubtitle = true,
                    onClick = { togglePreview(baseKey, baseExpanded, simplePreview) }
                )
                AnimatedVisibility(
                    visible = baseExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    ColorEditor(
                        editorKey = baseKey,
                        argb = resolved.housing,
                        defaultArgb = stock.housing,
                        isCustom = palette.baseColor != null,
                        onColorChange = { repository.setBaseColor(it) },
                        onResetToDefault = { repository.setBaseColor(null) }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                val accentKey = "simple_accent"
                val accentExpanded = expandedSlot == accentKey
                ColorSlotRow(
                    title = "Accent Color",
                    subtitle = (listOf("Slider fill") + extras.accentAlsoColors).joinToString(", ") + ".",
                    argb = resolved.fill,
                    isCustom = palette.accentColor != null,
                    expanded = accentExpanded,
                    alwaysShowSubtitle = true,
                    onClick = { togglePreview(accentKey, accentExpanded, PreviewTarget.HUD) }
                )
                AnimatedVisibility(
                    visible = accentExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    ColorEditor(
                        editorKey = accentKey,
                        argb = resolved.fill,
                        defaultArgb = stock.fill,
                        isCustom = palette.accentColor != null,
                        onColorChange = { repository.setAccentColor(it) },
                        onResetToDefault = { repository.setAccentColor(null) }
                    )
                }

                DerivedPaletteRow(colors = resolved, edgePop = settings.resolvedEdgePopColor)
            } else {
                HudColorSlot.entries.forEachIndexed { index, slot ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                    val argb = when (slot) {
                        HudColorSlot.HOUSING -> resolved.housing
                        HudColorSlot.TRACK -> resolved.track
                        HudColorSlot.FILL -> resolved.fill
                        HudColorSlot.ICON -> resolved.icon
                        HudColorSlot.ICON_ON_FILL -> resolved.iconOnFill
                        HudColorSlot.EDGE_POP -> settings.resolvedEdgePopColor
                    }
                    val defaultArgb = when (slot) {
                        HudColorSlot.HOUSING -> stock.housing
                        HudColorSlot.TRACK -> stock.track
                        HudColorSlot.FILL -> stock.fill
                        HudColorSlot.ICON -> stock.icon
                        HudColorSlot.ICON_ON_FILL -> stock.iconOnFill
                        HudColorSlot.EDGE_POP -> NudgeColorDefaults.EDGE_POP
                    }
                    val isCustom = when (slot) {
                        HudColorSlot.HOUSING -> palette.hudHousingColor != null
                        HudColorSlot.TRACK -> palette.hudTrackColor != null
                        HudColorSlot.FILL -> palette.hudFillColor != null
                        HudColorSlot.ICON -> palette.hudIconColor != null
                        HudColorSlot.ICON_ON_FILL -> palette.hudIconOnFillColor != null
                        HudColorSlot.EDGE_POP -> palette.edgePopColor != null
                    }
                    val setter: (Int?) -> Unit = when (slot) {
                        HudColorSlot.HOUSING -> repository::setHudHousingColor
                        HudColorSlot.TRACK -> repository::setHudTrackColor
                        HudColorSlot.FILL -> repository::setHudFillColor
                        HudColorSlot.ICON -> repository::setHudIconColor
                        HudColorSlot.ICON_ON_FILL -> repository::setHudIconOnFillColor
                        HudColorSlot.EDGE_POP -> repository::setEdgePopColor
                    }
                    val previewTarget = if (slot == HudColorSlot.EDGE_POP) PreviewTarget.POP_BOTH else PreviewTarget.HUD
                    val expanded = expandedSlot == slot.name
                    ColorSlotRow(
                        title = slot.title,
                        subtitle = slot.subtitle,
                        argb = argb,
                        isCustom = isCustom,
                        expanded = expanded,
                        onClick = { togglePreview(slot.name, expanded, previewTarget) }
                    )
                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        ColorEditor(
                            editorKey = slot.name,
                            argb = argb,
                            defaultArgb = defaultArgb,
                            isCustom = isCustom,
                            onColorChange = { setter(it) },
                            onResetToDefault = { setter(null) }
                        )
                    }
                }
                extras.advancedSlots.forEach { slot ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    val key = "extra_${slot.key}"
                    val expanded = expandedSlot == key
                    ColorSlotRow(
                        title = slot.title,
                        subtitle = slot.subtitle,
                        argb = slot.argb,
                        isCustom = slot.isCustom,
                        expanded = expanded,
                        onClick = { expandedSlot = if (expanded) null else key }
                    )
                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        ColorEditor(
                            editorKey = key,
                            argb = slot.argb,
                            defaultArgb = slot.defaultArgb,
                            isCustom = slot.isCustom,
                            onColorChange = { slot.onChange(it) },
                            onResetToDefault = { slot.onChange(null) }
                        )
                    }
                }
            }
        }
    }
}

/** Small read-only strip showing what simple mode derives from the base and accent colors. */
@Composable
private fun DerivedPaletteRow(colors: HudColors, edgePop: Int) {
    val entries = listOf(
        "Housing" to colors.housing,
        "Track" to colors.track,
        "Icon" to colors.icon,
        "Fill" to colors.fill,
        "On fill" to colors.iconOnFill,
        "Pops" to edgePop
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        entries.forEach { (label, argb) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ColorSwatch(argb = argb, size = 22.dp)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun ColorSlotRow(
    title: String,
    subtitle: String,
    argb: Int,
    isCustom: Boolean,
    expanded: Boolean,
    alwaysShowSubtitle: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ColorSwatch(argb = argb, size = 30.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (isCustom) "${formatArgbHex(argb)} · custom" else "${formatArgbHex(argb)} · default",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (expanded || alwaysShowSubtitle) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    maxLines = if (alwaysShowSubtitle) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = if (expanded) "Collapse $title" else "Edit $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Immutable
private data class Hsva(val h: Float, val s: Float, val v: Float, val a: Float) {
    fun toArgb(): Int {
        val alpha = (a * 255f).toInt().coerceIn(0, 255)
        return android.graphics.Color.HSVToColor(alpha, floatArrayOf(h, s, v))
    }

    companion object {
        fun fromArgb(argb: Int): Hsva {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(argb, hsv)
            return Hsva(hsv[0], hsv[1], hsv[2], android.graphics.Color.alpha(argb) / 255f)
        }
    }
}

/**
 * Inline HSV + alpha editor. The HSV value is kept locally while the editor is open so that
 * hue/saturation are not lost when dragging through black, white or grey.
 */
@Composable
internal fun ColorEditor(
    editorKey: String,
    argb: Int,
    defaultArgb: Int,
    isCustom: Boolean,
    onColorChange: (Int) -> Unit,
    onResetToDefault: () -> Unit
) {
    var hsva by remember(editorKey) { mutableStateOf(Hsva.fromArgb(argb)) }
    var hexText by remember(editorKey) { mutableStateOf(formatArgbHex(argb)) }

    fun commit(next: Hsva) {
        hsva = next
        val out = next.toArgb()
        hexText = formatArgbHex(out)
        onColorChange(out)
    }

    fun setFromArgb(value: Int, updateText: Boolean = true) {
        hsva = Hsva.fromArgb(value)
        if (updateText) hexText = formatArgbHex(value)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SaturationValuePad(
            hue = hsva.h,
            saturation = hsva.s,
            value = hsva.v,
            onChange = { s, v -> commit(hsva.copy(s = s, v = v)) }
        )
        HueBar(
            hue = hsva.h,
            onChange = { h -> commit(hsva.copy(h = h)) }
        )
        AlphaBar(
            opaqueArgb = Hsva(hsva.h, hsva.s, hsva.v, 1f).toArgb(),
            alpha = hsva.a,
            onChange = { a -> commit(hsva.copy(a = a)) }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = hexText,
                onValueChange = { raw ->
                    val cleaned = raw.trim().uppercase().let { if (it.startsWith("#")) it else "#$it" }
                    if (cleaned.length <= 9) {
                        hexText = cleaned
                        parseArgbHex(cleaned)?.let { parsed ->
                            setFromArgb(parsed, updateText = false)
                            onColorChange(parsed)
                        }
                    }
                },
                label = { Text("Hex (#RRGGBB or #AARRGGBB)") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Ascii
                ),
                isError = parseArgbHex(hexText) == null,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    setFromArgb(defaultArgb)
                    onResetToDefault()
                },
                enabled = isCustom
            ) {
                Text("Default")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ColorPresets.forEach { preset ->
                val selected = preset == argb
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable {
                            setFromArgb(preset)
                            onColorChange(preset)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    ColorSwatch(argb = preset, size = 34.dp, selected = selected)
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Selected",
                            tint = if (isLightColor(preset)) Color.Black else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatch(
    argb: Int,
    size: androidx.compose.ui.unit.Dp,
    selected: Boolean = false
) {
    val outline = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Canvas(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .border(width = if (selected) 3.dp else 1.dp, color = outline, shape = CircleShape)
    ) {
        drawCheckerboard(cell = 5.dp.toPx())
        drawRect(color = Color(argb))
    }
}

@Composable
private fun SaturationValuePad(
    hue: Float,
    saturation: Float,
    value: Float,
    onChange: (Float, Float) -> Unit
) {
    val currentOnChange by rememberUpdatedState(onChange)
    val hueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                fun emit(pos: Offset) {
                    val s = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val v = 1f - (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    currentOnChange(s, v)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    emit(down.position)
                    down.consume()
                    drag(down.id) { change ->
                        emit(change.position)
                        change.consume()
                    }
                }
            }
    ) {
        drawRect(color = hueColor)
        drawRect(brush = Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f))))
        drawRect(brush = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black)))
        val thumb = Offset(saturation * size.width, (1f - value) * size.height)
        drawCircle(color = Color.Black.copy(alpha = 0.35f), radius = 11.dp.toPx(), center = thumb, style = Stroke(width = 4.dp.toPx()))
        drawCircle(color = Color.White, radius = 10.dp.toPx(), center = thumb, style = Stroke(width = 2.5.dp.toPx()))
    }
}

@Composable
private fun HueBar(
    hue: Float,
    onChange: (Float) -> Unit
) {
    val currentOnChange by rememberUpdatedState(onChange)
    val hueStops = remember {
        listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map {
            Color(android.graphics.Color.HSVToColor(floatArrayOf(it % 360f, 1f, 1f)))
        }
    }
    SliderBarCanvas(
        fraction = hue / 360f,
        onFraction = { currentOnChange((it * 360f).coerceIn(0f, 359.9f)) }
    ) {
        drawRect(brush = Brush.horizontalGradient(hueStops))
    }
}

@Composable
private fun AlphaBar(
    opaqueArgb: Int,
    alpha: Float,
    onChange: (Float) -> Unit
) {
    val currentOnChange by rememberUpdatedState(onChange)
    val opaque = Color(opaqueArgb)
    SliderBarCanvas(
        fraction = alpha,
        onFraction = { currentOnChange(it) }
    ) {
        drawCheckerboard(cell = 6.dp.toPx())
        drawRect(brush = Brush.horizontalGradient(listOf(opaque.copy(alpha = 0f), opaque)))
    }
}

@Composable
private fun SliderBarCanvas(
    fraction: Float,
    onFraction: (Float) -> Unit,
    drawTrack: DrawScope.() -> Unit
) {
    val currentOnFraction by rememberUpdatedState(onFraction)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .pointerInput(Unit) {
                fun emit(pos: Offset) {
                    currentOnFraction((pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    emit(down.position)
                    down.consume()
                    drag(down.id) { change ->
                        emit(change.position)
                        change.consume()
                    }
                }
            }
    ) {
        drawTrack()
        val thumbW = 6.dp.toPx()
        val x = (fraction.coerceIn(0f, 1f) * size.width).coerceIn(thumbW / 2f, size.width - thumbW / 2f)
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.35f),
            topLeft = Offset(x - thumbW / 2f - 1.dp.toPx(), 0f),
            size = Size(thumbW + 2.dp.toPx(), size.height),
            cornerRadius = CornerRadius(thumbW, thumbW)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(x - thumbW / 2f, 2.dp.toPx()),
            size = Size(thumbW, size.height - 4.dp.toPx()),
            cornerRadius = CornerRadius(thumbW, thumbW)
        )
    }
}

private fun DrawScope.drawCheckerboard(cell: Float) {
    val light = Color(0xFFE0E0E0)
    val dark = Color(0xFFA0A0A0)
    drawRect(color = light)
    if (cell <= 0f) return
    clipRect {
        var row = 0
        var y = 0f
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else cell
            while (x < size.width) {
                drawRect(color = dark, topLeft = Offset(x, y), size = Size(cell, cell))
                x += cell * 2f
            }
            y += cell
            row++
        }
    }
}

private fun isLightColor(argb: Int): Boolean {
    val r = android.graphics.Color.red(argb)
    val g = android.graphics.Color.green(argb)
    val b = android.graphics.Color.blue(argb)
    val a = android.graphics.Color.alpha(argb)
    if (a < 128) return true
    return (0.299 * r + 0.587 * g + 0.114 * b) > 160
}

internal fun formatArgbHex(argb: Int): String {
    val alpha = (argb ushr 24) and 0xFF
    return if (alpha == 0xFF) {
        String.format("#%06X", argb and 0xFFFFFF)
    } else {
        String.format("#%08X", argb)
    }
}

/** Accepts #RRGGBB or #AARRGGBB (the leading # is optional). Returns null for anything else. */
internal fun parseArgbHex(text: String): Int? {
    val digits = text.trim().removePrefix("#")
    if (digits.length != 6 && digits.length != 8) return null
    if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    val value = digits.toLong(16)
    return if (digits.length == 6) (0xFF000000L or value).toInt() else value.toInt()
}

/** Settings tab, under Light Mode: let the system's dark theme decide between Dark and Light Mode. */
@Composable
fun FollowSystemThemeCard(
    settings: NudgeSettings,
    repository: SettingsRepository
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        onClick = { repository.setFollowSystemTheme(!settings.followSystemTheme) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.BrightnessAuto,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "Follow System Theme",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (settings.followSystemTheme) {
                            "On: system is in ${if (settings.lightMode) "light" else "dark"} theme"
                        } else {
                            "Switch Light Mode with the system theme"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = settings.followSystemTheme,
                onCheckedChange = repository::setFollowSystemTheme
            )
        }
    }
}
