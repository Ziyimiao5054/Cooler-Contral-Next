package dev.cooler.control.ui

import dev.cooler.control.brand.DeviceBrand
import dev.cooler.control.brand.DeviceFilter
import dev.cooler.control.brand.DiscoveredDevice
import dev.cooler.control.protocol.LightMode

/**
 * Everything the screen can ask the session to do.
 *
 * Kept as one object so the screen never touches Bluetooth or protocol types and stays
 * previewable. Every member has a no-op default, which is what previews and UI tests use.
 */
class CoolerActions(
    val startScan: () -> Unit = {},
    val stopScan: () -> Unit = {},
    val connect: (DiscoveredDevice) -> Unit = {},
    val disconnect: () -> Unit = {},
    val setFilter: (DeviceFilter) -> Unit = {},
    val setPower: (Boolean) -> Unit = {},
    val setGear: (Int) -> Unit = {},
    val setLevel: (Int) -> Unit = {},
    val setTempControl: (Boolean) -> Unit = {},
    val setTargetTemp: (Float) -> Unit = {},
    val setPowerTarget: (Float) -> Unit = {},
    val setVoltage: (Float) -> Unit = {},
    val setOverclock: (Boolean) -> Unit = {},
    val setFanPwm: (Int) -> Unit = {},
    val setTecPwm: (Int) -> Unit = {},
    val setLight: (Boolean) -> Unit = {},
    val setLightMode: (LightMode, Int?) -> Unit = { _, _ -> },
    val setBoost: (Boolean) -> Unit = {},
    val setOverheatLimit: (Float) -> Unit = {},
    val clearError: () -> Unit = {},
) {
    fun toggleBrand(brand: DeviceBrand) = setFilter(
        DeviceFilter(brands = setOf(brand)),
    )
}
