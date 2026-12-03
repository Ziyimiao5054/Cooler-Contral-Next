package dev.cooler.control.protocol

/**
 * Lighting effect a cooler can run.
 *
 * Brand-agnostic: implementations map it onto their own byte codes. [OFF] is modelled here too so a
 * single control can express "switch the light to X", including turning it off.
 */
enum class LightMode(val label: String) {
    RAINBOW("炫彩"),
    BREATHING("呼吸"),
    STEADY("常亮"),
    OFF("关闭"),
}
