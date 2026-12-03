@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
)

package dev.cooler.control.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.BackHandler
import android.os.Build
import dev.cooler.control.util.AppLog
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator

import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.cooler.control.brand.DeviceBrand
import dev.cooler.control.R
import dev.cooler.control.brand.DeviceFilter
import dev.cooler.control.brand.DiscoveredDevice
import dev.cooler.control.data.CoolerRanges
import dev.cooler.control.data.CoolerUiState
import dev.cooler.control.data.ThemeMode
import dev.cooler.control.data.formatTemp
import dev.cooler.control.data.formatUnit
import dev.cooler.control.protocol.Capability
import dev.cooler.control.protocol.ConnectionPhase
import dev.cooler.control.ui.theme.readableOn
import kotlin.math.roundToInt

private const val TAB_HOME = 0
private const val TAB_SETTINGS = 1

private val TAB_TITLES = listOf("散热控制", "设置")

/**
 * The whole UI: two tabs (散热控制 / 设置) plus the device picker as a **sub-page**.
 *
 * The picker is deliberately not a tab. Reaching it from the hero card reads as "drill in", so it
 * gets a back arrow and a back gesture that returns to 散热控制 — a third tab would make the same
 * screen look like a sibling destination and lose that affordance.
 *
 * No brand-specific branch anywhere: every control is gated on [CoolerUiState.supports].
 */
@Composable
fun CoolerScreen(
    state: CoolerUiState,
    actions: CoolerActions,
    appVersion: String = "",
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    dynamicColorEnabled: Boolean = true,
    onDynamicColorChange: (Boolean) -> Unit = {},
    overlayEnabled: Boolean = false,
    onOverlayChange: (Boolean) -> Unit = {},
    onExportLogs: () -> Unit = {},
    onOpenBluetoothSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(TAB_HOME) }
    var devicesOpen by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(selectedTab, devicesOpen) {
        AppLog.d("CoolerScreen", "tab=$selectedTab devicesOpen=$devicesOpen")
    }

    // One handler for both levels: close the picker first, then fall back to the home tab.
    var backProgress by remember { mutableFloatStateOf(0f) }

    /**
     * True when the picker is being closed *by the gesture itself*.
     *
     * The gesture already scaled the layer down; letting `AnimatedVisibility` play its own exit on
     * top of that reads as the same animation twice (the layer snaps back to full size first, then
     * shrinks again). In that case the layer is dropped without a second exit.
     */
    var closedByGesture by remember { mutableStateOf(false) }

    HandleBackOnSubPage(
        enabled = devicesOpen || selectedTab != TAB_HOME,
        onProgress = { backProgress = it },
        onCommitted = {
            closedByGesture = backProgress > 0f
            devicesOpen = false
            selectedTab = TAB_HOME
        },
        onCancelled = { backProgress = 0f },
    )

    val pageEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val pageSpatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val pickerScale = 1f - 0.10f * backProgress

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {

        // ---- base layer: the tabbed app, always at its final position -----------------------
        // It is *not* re-composed behind the gesture; it simply stays where it is. That is what
        // makes the predictive-back preview line up with the page that appears afterwards.
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { AnimatedTitle(TAB_TITLES[selectedTab]) },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                )
            },
            bottomBar = {
                AppNavigationBar(selected = selectedTab, onSelect = { selectedTab = it })
            },
            contentWindowInsets = WindowInsets.safeDrawing.only(
                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
            ),
        ) { padding ->
            val pageModifier = Modifier.fillMaxSize().padding(padding)
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    (fadeIn(pageEffects) + scaleIn(pageSpatial, initialScale = 0.92f))
                        .togetherWith(fadeOut(pageEffects) + scaleOut(pageSpatial, targetScale = 0.92f))
                },
                label = "tab",
            ) { tab ->
                when (tab) {
                    TAB_HOME -> HomePage(
                        state = state,
                        actions = actions,
                        modifier = pageModifier,
                        onGoToDevices = {
                            // Fresh gesture state every time the picker opens.
                            backProgress = 0f
                            closedByGesture = false
                            devicesOpen = true
                        },
                    )

                    else -> SettingsPage(
                        state = state,
                        actions = actions,
                        appVersion = appVersion,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        dynamicColorEnabled = dynamicColorEnabled,
                        onDynamicColorChange = onDynamicColorChange,
                        overlayEnabled = overlayEnabled,
                        onOverlayChange = onOverlayChange,
                        onExportLogs = onExportLogs,
                        modifier = pageModifier,
                    )
                }
            }
        }

        // ---- overlay layer: the device picker ------------------------------------------------
        // Its own scale/fade in and out. The base scaffold underneath is never animated, so the
        // page you return to cannot "fly in from somewhere else" — only this layer moves.
        AnimatedVisibility(
            visible = devicesOpen,
            enter = fadeIn(pageEffects) + scaleIn(pageSpatial, initialScale = 0.92f),
            // The gesture has already played the dismissal; only an explicit close (back arrow,
            // back key) gets an exit of its own.
            exit = if (closedByGesture) {
                ExitTransition.None
            } else {
                fadeOut(pageEffects) + scaleOut(pageSpatial, targetScale = 0.92f)
            },
        ) {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = pickerScale
                        scaleY = pickerScale
                        alpha = 1f - 0.35f * backProgress
                        transformOrigin = TransformOrigin.Center
                    },
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                topBar = {
                    LargeFlexibleTopAppBar(
                        title = { AnimatedTitle("选择设备") },
                        scrollBehavior = scrollBehavior,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                        navigationIcon = {
                            IconButton(onClick = { devicesOpen = false }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "返回散热控制",
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = actions.startScan) {
                                Icon(Icons.Filled.Search, contentDescription = "扫描附近设备")
                            }
                        },
                    )
                },
                contentWindowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                ),
            ) { padding ->
                DevicesPage(
                    state = state,
                    actions = actions,
                    onOpenBluetoothSettings = onOpenBluetoothSettings,
                    onBack = { devicesOpen = false },
                    modifier = Modifier.fillMaxSize().padding(padding),
                )
            }
        }
    }
}

@Composable
private fun AnimatedTitle(text: String) {
    // Same native effect spec as the page transition, so the two never fight each other.
    val titleEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    AnimatedContent(
        targetState = text,
        transitionSpec = { fadeIn(titleEffects).togetherWith(fadeOut(titleEffects)) },
        label = "title",
    ) { value ->
        Text(value, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// --------------------------------------------------------------------------- home

@Composable
private fun HomePage(
    state: CoolerUiState,
    actions: CoolerActions,
    modifier: Modifier,
    onGoToDevices: () -> Unit,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            // Tapping the card is how the picker is reached: no separate hint card, no button.
            StatusHeroCard(state = state, onClick = onGoToDevices)
        }

        if (!state.connected) {
            return@LazyColumn
        }

        if (!state.protocolIncluded) {
            item {
                SectionLabel("协议")
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        "本构建不包含 ${state.brand.displayName} 的协议实现。设备已连接，但无法下发控制指令。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            return@LazyColumn
        }

        // ---- 电源 -------------------------------------------------------------
        item { SectionLabel("电源") }
        item {
            PowerRow(state = state, actions = actions)
        }

        // ---- 档位（与超频 / 破坏神合成一张卡片）--------------------------------
        if (state.supports(Capability.GEAR)) {
            item { SectionLabel("档位") }
            item { GearSection(state = state, actions = actions) }
        }

        // Slider-style level, for devices whose "gear" is a continuous value with its own anchors.
        if (state.supports(Capability.LEVEL)) {
            item { SectionLabel("档位") }
            item { LevelSection(state = state, actions = actions) }
        }

        // ---- 温控 -------------------------------------------------------------
        if (state.supports(Capability.TEMP_CONTROL)) {
            item { SectionLabel("温控") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    SegmentedListItem(
                        shapes = ListItemDefaults.segmentedShapes(0, 2),
                        onClick = { actions.setTempControl(!(state.telemetry.tempControl ?: false)) },
                        supportingContent = { Text("由设备闭环维持目标温度") },
                        trailingContent = {
                            Switch(
                                checked = state.telemetry.tempControl ?: false,
                                onCheckedChange = null,
                                thumbContent = {
                                    Icon(
                                        imageVector = if (state.telemetry.tempControl == true) {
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
                        content = { Text("温度控制") },
                    )
                    SliderCard(
                        title = "目标温度",
                        value = state.telemetry.targetC ?: 15f,
                        range = CoolerRanges.TARGET_C_MIN..CoolerRanges.TARGET_C_MAX,
                        steps = 0,
                        enabled = state.telemetry.tempControl == true,
                        format = { String.format(java.util.Locale.US, "%.1f °C", it) },
                        commit = { actions.setTargetTemp(it) },
                    )
                }
            }
        }

        // ---- 功率闭环 ---------------------------------------------------------
        if (state.supports(Capability.POWER_LOOP)) {
            item { SectionLabel("功率") }
            item {
                SliderCard(
                    title = "目标功率",
                    value = state.telemetry.powerW ?: 0f,
                    range = CoolerRanges.POWER_MIN..(
                        if (state.telemetry.overclock == true) {
                            CoolerRanges.POWER_MAX_OVERCLOCK
                        } else {
                            CoolerRanges.POWER_MAX
                        }
                        ),
                    steps = 59,
                    enabled = state.telemetry.powerOn != false,
                    format = { String.format(java.util.Locale.US, "%.0f W", it) },
                    commit = { actions.setPowerTarget(it) },
                )
            }
        }

        // ---- 电压 -------------------------------------------------------------
        if (state.supports(Capability.OVERCLOCK) || state.telemetry.voltageSetpoint != null) {
            item { SectionLabel("电压") }
            item {
                SliderCard(
                    title = "设定电压",
                    value = state.telemetry.voltageSetpoint ?: 5f,
                    range = CoolerRanges.VOLTAGE_MIN..CoolerRanges.VOLTAGE_MAX,
                    steps = 0,
                    enabled = state.telemetry.powerOn != false,
                    format = { String.format(java.util.Locale.US, "%.1f V", it) },
                    commit = { actions.setVoltage(it) },
                )
            }
        }

        // ---- 风冷 / 制冷 ------------------------------------------------------
        if (state.supports(Capability.FAN_PWM) || state.supports(Capability.TEC_PWM)) {
            item { SectionLabel("风冷 / 制冷") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                    if (state.supports(Capability.FAN_PWM)) {
                        SliderCard(
                            title = "风扇 PWM",
                            value = (state.telemetry.fanPwm ?: 0).toFloat(),
                            range = CoolerRanges.PWM_MIN.toFloat()..CoolerRanges.PWM_MAX.toFloat(),
                            steps = 99,
                            enabled = true,
                            format = { String.format(java.util.Locale.US, "%.0f %%", it) },
                            commit = { actions.setFanPwm(it.roundToInt()) },
                        )
                    }
                    if (state.supports(Capability.TEC_PWM)) {
                        SliderCard(
                            title = "制冷 PWM",
                            value = (state.telemetry.tecPwm ?: 0).toFloat(),
                            range = CoolerRanges.PWM_MIN.toFloat()..CoolerRanges.PWM_MAX.toFloat(),
                            steps = 99,
                            enabled = true,
                            format = { String.format(java.util.Locale.US, "%.0f %%", it) },
                            commit = { actions.setTecPwm(it.roundToInt()) },
                        )
                    }
                }
            }
        }

        // ---- 灯效 -------------------------------------------------------------
        if (state.supports(Capability.LIGHT)) {
            item { SectionLabel("灯效") }
            item { LightSection(state = state, actions = actions) }
        }

        // ---- 过温保护 ---------------------------------------------------------
        if (state.supports(Capability.OVERHEAT_LIMIT)) {
            item { SectionLabel("保护") }
            item {
                SliderCard(
                    title = "过温阈值",
                    value = state.telemetry.overheatC ?: 65f,
                    range = CoolerRanges.OVERHEAT_C_MIN..CoolerRanges.OVERHEAT_C_MAX,
                    steps = 0,
                    enabled = true,
                    format = { String.format(java.util.Locale.US, "%.0f °C", it) },
                    commit = { actions.setOverheatLimit(it) },
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun PowerRow(state: CoolerUiState, actions: CoolerActions) {
    val on = state.telemetry.powerOn ?: false
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        onClick = { actions.setPower(!on) },
        supportingContent = { Text(if (on) "设备正在工作" else "设备处于待机") },
        trailingContent = {
            Switch(
                checked = on,
                onCheckedChange = null,
                thumbContent = {
                    Icon(
                        imageVector = if (on) Icons.Filled.Check else Icons.Filled.Close,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        },
        content = { Text("开关机") },
    )
}

// -------------------------------------------------------------------------- hero

@Composable
private fun StatusHeroCard(state: CoolerUiState, onClick: () -> Unit) {
    val connected = state.connected
    val container = if (connected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceBright
    }
    val content = if (connected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val muted = if (connected) {
        MaterialTheme.colorScheme.onPrimary.readableOn(container).copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    // Disconnected: a dashed outline instead of the filled primary card, so "not connected" reads
    // at a glance without turning the card into an error state.
    val heroShape = RoundedCornerShape(28.dp)
    // Hoisted out of the draw scope: MaterialTheme is only readable during composition.
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
    val dashedBorder = if (connected) {
        Modifier
    } else {
        Modifier.drawWithContent {
            drawContent()
            val outline = heroShape.createOutline(size, layoutDirection, this)
            val path = Path().apply { addOutline(outline) }
            drawPath(
                path = path,
                color = outlineColor,
                style = Stroke(
                    width = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(8.dp.toPx(), 6.dp.toPx()),
                    ),
                ),
            )
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(heroShape)
            .then(dashedBorder)
            .clickable(onClick = onClick),
        shape = heroShape,
        color = container,
        contentColor = content,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 188.dp)
                .padding(22.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Descriptors on top. The raw advertisement name is not shown: it is the same model
            // with different casing ("x8" vs "X8"), so only the brand and decoded model appear.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DescriptorChip(state.brand.displayName, content)
                state.model?.takeIf { it.isNotBlank() }?.let { model ->
                    DescriptorChip(model, content)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // "已连接" is the hero's largest element — the state, not the device, is the news.
                Text(
                    text = state.headline,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                )
                if (state.phase == ConnectionPhase.CONNECTING ||
                    state.phase == ConnectionPhase.HANDSHAKING
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = content,
                        trackColor = content.copy(alpha = 0.24f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    // Stats the device does not report are omitted, not shown as a dash: an empty
                    // "—" column on a device that has no such sensor is just noise.
                    StatBlock("冷端", formatTemp(state.telemetry.coldTempC), content, muted)
                    if (state.telemetry.hotTempC != null) {
                        StatBlock("热端", formatTemp(state.telemetry.hotTempC), content, muted)
                    }
                    if (state.telemetry.powerW != null) {
                        StatBlock("功率", formatUnit(state.telemetry.powerW, "W", 1), content, muted)
                    }
                    if (state.telemetry.coldTempC == null && state.telemetry.powerW == null) {
                        StatBlock("风扇", state.telemetry.fanRpm?.let { "$it RPM" } ?: "—", content, muted)
                    }
                }
            }
        }
    }
}

/**
 * Small hollow rounded-square label used for the brand and model descriptors.
 *
 * Outlined rather than filled so the hero card stays one visual block instead of three competing
 * containers, matching the reference app's chip treatment.
 */
@Composable
private fun DescriptorChip(text: String, contentColor: androidx.compose.ui.graphics.Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = androidx.compose.ui.graphics.Color.Transparent,
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.5f)),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun StatBlock(label: String, value: String, content: androidx.compose.ui.graphics.Color, muted: androidx.compose.ui.graphics.Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = muted)
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            color = content,
        )
    }
}

// ----------------------------------------------------------------------- devices

@Composable
private fun DevicesPage(
    state: CoolerUiState,
    actions: CoolerActions,
    onOpenBluetoothSettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    var query by rememberSaveable { mutableStateOf(state.filter.query) }

    LazyColumn(
        modifier = modifier,
        // No bottom bar on this sub-page, so the safe inset is the only thing to clear.
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Disconnect lives here now that the hero card is status-only: the picker is where the
        // user manages which cooler is attached.
        if (state.connected) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceBright,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                state.deviceName ?: "已连接",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                "当前已连接，断开后会忘记该设备",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = actions.disconnect) { Text("断开") }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    actions.setFilter(state.filter.copy(query = it))
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("按名称、型号或地址筛选") },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
            )
        }

        // Brand chips are generated from what the registry actually knows, never hard-coded.
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DeviceBrand.entries
                    .filter { it != DeviceBrand.UNKNOWN }
                    .forEach { brand ->
                        val selected = brand in state.filter.brands
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val next = if (selected) {
                                    state.filter.brands - brand
                                } else {
                                    state.filter.brands + brand
                                }
                                actions.setFilter(state.filter.copy(brands = next))
                            },
                            label = { Text(brand.displayName) },
                        )
                    }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (state.scanning) "扫描中… 共 ${state.devices.size} 台" else "共 ${state.devices.size} 台",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = if (state.scanning) actions.stopScan else actions.startScan) {
                    Text(if (state.scanning) "停止" else "扫描")
                }
            }
        }

        if (state.devices.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceBright,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("没有发现设备", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "确认散热器已开机、蓝牙已打开，并已授予扫描权限。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Zero horizontal padding so the button's label lines up with the copy
                        // above it instead of sitting 12 dp further in.
                        TextButton(
                            onClick = onOpenBluetoothSettings,
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Text("打开系统蓝牙设置")
                        }
                    }
                }
            }
        } else {
            items(state.devices, key = { it.address }) { device ->
                DeviceRow(
                    device = device,
                    // Picking a device closes the picker: the control page is where the result of
                    // that choice is visible.
                    onConnect = {
                        actions.connect(device)
                        onBack()
                    },
                )
            }
        }
    }
}

@Composable
private fun DeviceRow(device: DiscoveredDevice, onConnect: () -> Unit) {
    val subtitle = buildString {
        append(device.brand.displayName)
        device.match?.model?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
        device.match?.firmware?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
        if (!device.supported) append(" · 无协议实现")
    }
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        onClick = onConnect,
        supportingContent = {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${device.rssi} dBm",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    device.address,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        content = { Text(device.name.ifBlank { "未知设备" }) },
    )
}

// ---------------------------------------------------------------------- settings

@Composable
private fun SettingsPage(
    state: CoolerUiState,
    actions: CoolerActions,
    appVersion: String,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColorEnabled: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    overlayEnabled: Boolean,
    onOverlayChange: (Boolean) -> Unit,
    onExportLogs: () -> Unit,
    modifier: Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionLabel("外观") }
        item {
            // Same pattern as the reference app: the row opens a dropdown instead of stretching
            // three connected buttons across the width. A three-way choice is a menu, not a
            // segmented control that has to fight for its labels on a narrow screen.
            Box(Modifier.fillMaxWidth()) {
                var themeMenuOpen by remember { mutableStateOf(false) }
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(0, 1),
                    onClick = { themeMenuOpen = true },
                    supportingContent = { Text("跟随系统设置，或强制使用深色 / 浅色") },
                    trailingContent = {
                        Text(
                            themeMode.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    content = { Text("深色模式") },
                )
                Box(Modifier.align(Alignment.BottomEnd).padding(top = 56.dp)) {
                    DropdownMenu(
                        expanded = themeMenuOpen,
                        onDismissRequest = { themeMenuOpen = false },
                        shape = MaterialTheme.shapes.large,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label) },
                                onClick = {
                                    themeMenuOpen = false
                                    onThemeModeChange(mode)
                                },
                                trailingIcon = {
                                    if (themeMode == mode) {
                                        Icon(Icons.Filled.Check, contentDescription = null)
                                    }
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
        item {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(0, 1),
                onClick = { onDynamicColorChange(!dynamicColorEnabled) },
                supportingContent = { Text("Android 12 及以上由壁纸取色") },
                trailingContent = {
                    Switch(
                        checked = dynamicColorEnabled,
                        onCheckedChange = null,
                        thumbContent = {
                            Icon(
                                imageVector = if (dynamicColorEnabled) Icons.Filled.Check else Icons.Filled.Close,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        },
                    )
                },
                content = { Text("跟随系统取色") },
            )
        }

        item { SectionLabel("悬浮窗") }
        item {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(0, 1),
                onClick = { onOverlayChange(!overlayEnabled) },
                supportingContent = { Text("在其它应用之上显示冷端、热端与功率") },
                trailingContent = {
                    Switch(
                        checked = overlayEnabled,
                        onCheckedChange = null,
                        thumbContent = {
                            Icon(
                                imageVector = if (overlayEnabled) Icons.Filled.Check else Icons.Filled.Close,
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        },
                    )
                },
                content = { Text("显示悬浮窗") },
            )
        }

        item { SectionLabel("日志与反馈") }
        item {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(0, 1),
                onClick = onExportLogs,
                supportingContent = { Text("包含会话状态、收发记录与崩溃报告") },
                trailingContent = { Text("导出", style = MaterialTheme.typography.labelLarge) },
                content = { Text("导出日志") },
            )
        }

        item { SectionLabel("关于") }
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceBright,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("散热器控制", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "版本 $appVersion",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (state.protocolIncluded) "本构建包含已注册的设备协议" else "本构建不含任何厂商协议实现",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text(
                        "连接逻辑复用自同项目的 BLE 实现；各品牌协议的实现不随本仓库分发。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------- components

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
    )
}

@Composable
private fun AppNavigationBar(selected: Int, onSelect: (Int) -> Unit) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
        modifier = Modifier.navigationBarsPadding(),
    ) {
        NavigationBarItem(
            selected = selected == TAB_HOME,
            onClick = { onSelect(TAB_HOME) },
            icon = { Icon(Icons.Filled.Home, contentDescription = null) },
            label = { Text(TAB_TITLES[TAB_HOME]) },
        )
        NavigationBarItem(
            selected = selected == TAB_SETTINGS,
            onClick = { onSelect(TAB_SETTINGS) },
            icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
            label = { Text(TAB_TITLES[TAB_SETTINGS]) },
        )
    }
}

/**
 * Back on a sub-page returns to the home tab instead of finishing the activity.
 *
 * API 34+ gets [PredictiveBackHandler] so the gesture previews the destination; older releases get
 * a plain [BackHandler], because the predictive API only produces progress callbacks there.
 */
@Composable
private fun HandleBackOnSubPage(
    enabled: Boolean,
    onProgress: (Float) -> Unit,
    onCommitted: () -> Unit,
    onCancelled: () -> Unit,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        PredictiveBackHandler(enabled = enabled) { progress ->
            AppLog.d("CoolerScreen", "predictive back: start")
            try {
                progress.collect { event -> onProgress(event.progress) }
                AppLog.d("CoolerScreen", "predictive back: committed")
                onCommitted()
            } catch (cancellation: CancellationException) {
                AppLog.d("CoolerScreen", "predictive back: cancelled")
                onCancelled()
                throw cancellation
            }
        }
    } else {
        BackHandler(enabled = enabled) {
            AppLog.d("CoolerScreen", "back: legacy handler")
            onCommitted()
        }
    }
}
