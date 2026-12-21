package com.hyperboost.engine.core

/**
 * Device-safe policy for Snapdragon 7 Gen 3 sessions.
 * This policy never writes CPU/GPU clocks or disables firmware thermal protection.
 * The returned Game Mode is applied only to an explicitly whitelisted game package.
 */
object Snapdragon7Gen3Policy {
    data class Assessment(
        val thermalTitle: String,
        val thermalAdvice: String,
        val frameTitle: String,
        val frameAdvice: String,
        val recommendedGameMode: String
    )

    /** Android PowerManager thermal status: 0 NONE, 1 LIGHT, 2 MODERATE, 3 SEVERE, 4+ CRITICAL. */
    fun recommendedGameMode(thermalStatus: Int?, preferredMode: String = "performance"): String {
        val preferred = preferredMode.takeIf { it in setOf("performance", "standard", "battery") } ?: "performance"
        return when (thermalStatus) {
            null, 0, 1, 2 -> preferred
            3 -> "standard"
            else -> "battery"
        }
    }

    fun assess(
        thermalStatus: Int?,
        fps: Float?,
        frametimeMs: Float?,
        onePercentLowFps: Float?,
        jankPercentage: Float?,
        preferredGameMode: String = "performance"
    ): Assessment {
        val (thermalTitle, thermalAdvice) = when (thermalStatus) {
            null -> "温控数据不可用" to "系统未提供热状态；保持设备固件温控接管，不执行温控绕过。"
            0 -> "温度状态正常" to "温控余量正常。白名单游戏可请求系统 Performance 模式。"
            1 -> "轻度温升" to "继续监测持续帧时间；保留系统动态调度和固件保护。"
            2 -> "温度正在升高" to "按系统热状态动态调整该游戏的 Game Mode，避免短时峰值换来持续降频。"
            3 -> "系统已进入严重热状态" to "该游戏自动回落到 Standard 模式，等待设备自行降温。"
            else -> "系统高温保护状态" to "该游戏自动切换到 Battery 模式；不关闭、不绕过固件温控。"
        }
        val frame = when {
            fps == null || frametimeMs == null -> "帧率数据不可用" to "没有可信的游戏帧数据时，不推测性能提升。"
            jankPercentage != null && jankPercentage >= 5f -> "帧时间波动需关注" to "当前帧抖动约 ${jankPercentage.toInt()}%；先定位游戏负载和温度瓶颈。"
            onePercentLowFps != null && onePercentLowFps < fps * 0.75f -> "低帧表现需关注" to "1% Low 明显低于平均帧率，优先改善持续稳定性。"
            else -> "帧表现暂时稳定" to "继续记录同一游戏场景的帧时间与温度，验证优化是否有效。"
        }
        return Assessment(
            thermalTitle = thermalTitle,
            thermalAdvice = thermalAdvice,
            frameTitle = frame.first,
            frameAdvice = frame.second,
            recommendedGameMode = recommendedGameMode(thermalStatus, preferredGameMode)
        )
    }
}
