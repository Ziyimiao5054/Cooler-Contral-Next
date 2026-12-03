@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
)

package dev.cooler.control.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.cooler.control.R
import dev.cooler.control.data.CoolerRanges
import dev.cooler.control.data.CoolerUiState
import dev.cooler.control.protocol.Capability
import kotlin.math.roundToInt

/** Gear number → Material Symbols "counter" glyph, one per segment. */
private val GEAR_ICONS = mapOf(
    1 to R.drawable.ic_gear_1,
    2 to R.drawable.ic_gear_2,
    3 to R.drawable.ic_gear_3,
)

/**
 * Step scale of a slider-style level control.
 *
 * The vendor UI labels only four stops (2–5 档) but the byte is continuous — every value the
 * captured app ever wrote is in this list.
 */
private val LEVEL_STEPS = listOf(40, 46, 52, 58, 64, 68, 72, 76, 80)

/**
 * 档位 + its override switch, as **one** card.
 *
 * The override (overclock on 燃冰, 破坏神 on 红魔) makes the firmware ignore the level byte, so the
 * selector is not merely disabled — it collapses with the theme's spatial motion, exactly like the
 * reference app's ambient level area appearing and disappearing. Keeping both rows in a single
 * `Surface` is what stops the card from splitting into two when the top half collapses.
 */
@Composable
internal fun GearSection(state: CoolerUiState, actions: CoolerActions) {
    val overclock = state.telemetry.overclock == true
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column {
            // The switch comes first: it decides whether the selector below is usable at all, and
            // hiding the selector then leaves the row in place instead of collapsing the card away.
            if (state.supports(Capability.OVERCLOCK)) {
                OverclockSwitch(state = state, actions = actions)
            }
            AnimatedVisibility(
                visible = !overclock,
                enter = expandVertically(spatial) + fadeIn(effects),
                exit = shrinkVertically(spatial) + fadeOut(effects),
            ) {
                GearSelector(state = state, actions = actions)
            }
        }
    }
}

/**
 * Slider-style level + its override switch (破坏神), same construction as [GearSection].
 */
@Composable
internal fun LevelSection(state: CoolerUiState, actions: CoolerActions) {
    val boost = state.telemetry.boost == true
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column {
            if (state.supports(Capability.BOOST)) {
                BoostSwitch(state = state, actions = actions)
            }
            AnimatedVisibility(
                visible = !boost,
                enter = expandVertically(spatial) + fadeIn(effects),
                exit = shrinkVertically(spatial) + fadeOut(effects),
            ) {
                LevelSlider(state = state, actions = actions)
            }
        }
    }
}

// ------------------------------------------------------------------ level rows

@Composable
private fun GearSelector(state: CoolerUiState, actions: CoolerActions) {
    val selected = state.telemetry.gear
    val gears = CoolerRanges.GEARS
    Column(Modifier.padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        ) {
            gears.forEachIndexed { index, gear ->
                ToggleButton(
                    checked = selected == gear,
                    onCheckedChange = { if (it) actions.setGear(gear) },
                    shapes = groupItemShapes(index, gears.size),
                    modifier = Modifier.weight(1f),
                    enabled = state.telemetry.powerOn != false,
                ) {
                    Icon(
                        painter = painterResource(GEAR_ICONS.getValue(gear)),
                        contentDescription = null,
                        modifier = Modifier.size(ToggleButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing))
                    Text("$gear 档", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun LevelSlider(state: CoolerUiState, actions: CoolerActions) {
    var dragging by remember { mutableStateOf(false) }
    val settled = LEVEL_STEPS.indexOf(state.telemetry.level).takeIf { it >= 0 }?.toFloat() ?: 0f
    var index by remember { mutableFloatStateOf(settled) }
    if (!dragging) index = settled
    val shown = (if (dragging) index else settled).roundToInt().coerceIn(0, LEVEL_STEPS.lastIndex)

    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("制冷档位", style = MaterialTheme.typography.bodyLarge)
            Text(
                "${shown + 1} / ${LEVEL_STEPS.size}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
            )
        }
        Slider(
            value = (if (dragging) index else settled).coerceIn(0f, LEVEL_STEPS.lastIndex.toFloat()),
            onValueChange = {
                dragging = true
                index = it
            },
            onValueChangeFinished = {
                dragging = false
                actions.setLevel(LEVEL_STEPS[index.roundToInt().coerceIn(0, LEVEL_STEPS.lastIndex)])
            },
            valueRange = 0f..LEVEL_STEPS.lastIndex.toFloat(),
            steps = LEVEL_STEPS.size - 2,
            enabled = state.telemetry.powerOn != false,
        )
    }
}

// --------------------------------------------------------------- switch rows

/**
 * Slider inside a card: title on the left, live value on the right, commit on release.
 *
 * Dragging is tracked locally so the device is written once per gesture instead of once per pixel.
 */
@Composable
internal fun SliderCard(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    format: (Float) -> String,
    commit: (Float) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf(value) }
    if (!dragging) local = value

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    format(if (dragging) local else value),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Slider(
                value = (if (dragging) local else value).coerceIn(range),
                onValueChange = {
                    dragging = true
                    local = it
                },
                onValueChangeFinished = {
                    dragging = false
                    commit(local)
                },
                valueRange = range,
                steps = steps,
                enabled = enabled,
            )
        }
    }
}

@Composable
private fun OverclockSwitch(state: CoolerUiState, actions: CoolerActions) {
    val on = state.telemetry.overclock == true
    SwitchRow(
        title = "超频",
        // Overclock pins the voltage stage; turning it off re-selects the default gear.
        detail = if (on) {
            "电压已提升，档位锁定"
        } else {
            "提升电压换取更强制冷，开启后档位锁定；关闭时回到 ${CoolerRanges.DEFAULT_GEAR} 档"
        },
        checked = on,
        onToggle = { actions.setOverclock(!on) },
    )
}

@Composable
private fun BoostSwitch(state: CoolerUiState, actions: CoolerActions) {
    val on = state.telemetry.boost == true
    SwitchRow(
        title = "破坏神模式",
        detail = if (on) "强制满功率，档位已锁定" else "短时拉满制冷，开启后档位锁定",
        checked = on,
        onToggle = { actions.setBoost(!on) },
    )
}

/** Full-width two-line row with a tick/cross switch — the reference app's switch row shape. */
@Composable
internal fun SwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = { onToggle() },
            thumbContent = {
                Icon(
                    imageVector = if (checked) Icons.Filled.Check else Icons.Filled.Close,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                )
            },
        )
    }
}

/** Lead / middle / trail geometry for a connected group; the seams are meant to touch. */
@Composable
private fun groupItemShapes(index: Int, count: Int): ToggleButtonShapes = when {
    count <= 1 || index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
    index == count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
}
