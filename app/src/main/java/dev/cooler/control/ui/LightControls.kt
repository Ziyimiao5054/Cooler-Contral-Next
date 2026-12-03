@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package dev.cooler.control.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.github.skydoves.colorpicker.compose.BrightnessSlider
import com.github.skydoves.colorpicker.compose.HsvColorPicker
import com.github.skydoves.colorpicker.compose.rememberColorPickerController
import dev.cooler.control.data.CoolerUiState
import dev.cooler.control.protocol.Capability
import dev.cooler.control.protocol.LightMode

/** Colour used when the user opens the picker without one having been reported yet. */
private const val FALLBACK_COLOR = 0x00D2FF

/**
 * The lighting block: one card whose switch sits on top and whose detail rows only exist while the
 * light is on.
 *
 * Collapsing (rather than disabling) the details follows the same rule as the gear/boost card: a
 * control that cannot do anything right now should not occupy space. The motion comes from the
 * theme's spatial/effects specs, like every other expand in this app.
 */
@Composable
internal fun LightSection(state: CoolerUiState, actions: CoolerActions) {
    val on = state.telemetry.lightOn == true
    val supportsColour = state.supports(Capability.LIGHT_COLOR)
    val mode = state.telemetry.lightMode

    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column {
            SwitchRow(
                title = "灯光",
                detail = "设备上的指示灯",
                checked = on,
                onToggle = { actions.setLight(!on) },
            )

            AnimatedVisibility(
                visible = on && supportsColour,
                enter = expandVertically(spatial) + fadeIn(effects),
                exit = shrinkVertically(spatial) + fadeOut(effects),
            ) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    ModeRow(
                        mode = mode,
                        enabled = on,
                        onPick = { picked -> actions.setLightMode(picked, state.telemetry.lightColor) },
                    )

                    // Breathing can run as a colour cycle or in one colour; steady uses one colour.
                    if (mode == LightMode.BREATHING) {
                        val fullColour = state.telemetry.lightColor == null
                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(0, 1),
                            onClick = {
                                actions.setLightMode(
                                    LightMode.BREATHING,
                                    if (fullColour) FALLBACK_COLOR else null,
                                )
                            },
                            supportingContent = {
                                Text(if (fullColour) "整条灯带轮流变色" else "呼吸单一颜色")
                            },
                            trailingContent = {
                                Switch(
                                    checked = fullColour,
                                    onCheckedChange = null,
                                    thumbContent = {
                                        Icon(
                                            imageVector = if (fullColour) {
                                                Icons.Filled.Check
                                            } else {
                                                Icons.Filled.Close
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(SwitchDefaults.IconSize),
                                        )
                                    },
                                )
                            },
                            content = { Text("全彩") },
                        )
                    }

                    val colourEditable = mode == LightMode.STEADY ||
                        (mode == LightMode.BREATHING && state.telemetry.lightColor != null)
                    if (colourEditable) {
                        var pickerOpen by remember { mutableStateOf(false) }
                        val current = state.telemetry.lightColor ?: FALLBACK_COLOR

                        SegmentedListItem(
                            shapes = ListItemDefaults.segmentedShapes(0, 1),
                            onClick = { pickerOpen = true },
                            supportingContent = { Text("点击选择颜色") },
                            trailingContent = { ColourSwatch(current) },
                            content = { Text("颜色") },
                        )

                        // Typing the hex is faster than dragging a wheel and makes a colour exactly
                        // reproducible. Applied as soon as six valid digits are present.
                        var hex by remember(current) { mutableStateOf("%06X".format(current)) }
                        OutlinedTextField(
                            value = hex,
                            onValueChange = { raw ->
                                val cleaned = raw.filter { it.isLetterOrDigit() }.uppercase().take(6)
                                hex = cleaned
                                if (cleaned.length == 6) {
                                    cleaned.toIntOrNull(16)?.let { rgb ->
                                        actions.setLightMode(mode ?: LightMode.STEADY, rgb)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("十六进制颜色") },
                            prefix = { Text("#") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.large,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                capitalization = KeyboardCapitalization.Characters,
                            ),
                        )

                        if (pickerOpen) {
                            ColourPickerDialog(
                                initial = current,
                                onDismiss = { pickerOpen = false },
                                onConfirm = { rgb ->
                                    pickerOpen = false
                                    actions.setLightMode(mode ?: LightMode.STEADY, rgb)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Effect picker: a dropdown, because these three are modes rather than a segmented quantity. */
@Composable
private fun ModeRow(mode: LightMode?, enabled: Boolean, onPick: (LightMode) -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        var menuOpen by remember { mutableStateOf(false) }
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(0, 1),
            onClick = { if (enabled) menuOpen = true },
            supportingContent = { Text("炫彩 / 呼吸 / 常亮") },
            trailingContent = {
                Text(
                    mode?.label ?: "—",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            content = { Text("灯效模式") },
        )
        // Anchored at the row's trailing edge so the popup opens toward the right.
        Box(Modifier.align(Alignment.BottomEnd).padding(top = 56.dp)) {
            DropdownMenu(
                expanded = menuOpen && enabled,
                onDismissRequest = { menuOpen = false },
                shape = MaterialTheme.shapes.large,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                listOf(LightMode.RAINBOW, LightMode.BREATHING, LightMode.STEADY).forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            menuOpen = false
                            onPick(option)
                        },
                        trailingIcon = {
                            if (mode == option) Icon(Icons.Filled.Check, contentDescription = null)
                        },
                        colors = MenuDefaults.itemColors(
                            trailingIconColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun ColourSwatch(argb: Int) {
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(Color(argb or 0xFF000000.toInt()))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}

/** HSV wheel + brightness slider inside a Material dialog. */
@Composable
private fun ColourPickerDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val controller = rememberColorPickerController()
    var picked by remember { mutableStateOf(Color(initial or 0xFF000000.toInt())) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text("选择颜色") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                HsvColorPicker(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    controller = controller,
                    onColorChanged = { envelope -> picked = envelope.color },
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrightnessSlider(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp),
                        controller = controller,
                    )
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(picked)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(picked.toArgb() and 0xFFFFFF) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
