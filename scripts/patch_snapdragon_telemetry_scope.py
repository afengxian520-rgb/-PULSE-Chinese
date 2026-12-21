#!/usr/bin/env python3
from pathlib import Path
import argparse
p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
page=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine/ui/Snapdragon7Gen3PerformancePage.kt"
s=page.read_text(encoding="utf-8")
start=s.index("    val assessment = Snapdragon7Gen3Policy.assess(")
end=s.index("    Column(verticalArrangement",start)
block="""    // Thermal status and component temperatures are device-wide signals. Frame metrics are
    // attributed to a game only when the telemetry source identifies a package on the whitelist.
    val measuredGame = games.firstOrNull {
        it.packageName == telemetry.measuredPackage && it.isOptimized
    }
    val measuredGameWhitelisted = measuredGame != null
    val frameFps = telemetry.fps.takeIf { measuredGameWhitelisted }
    val frameTime = telemetry.frametimeMs.takeIf { measuredGameWhitelisted }
    val onePercentLow = telemetry.onePercentLowFps.takeIf { measuredGameWhitelisted }
    val jank = telemetry.jankPercentage.takeIf { measuredGameWhitelisted }
    val assessment = Snapdragon7Gen3Policy.assess(
        thermalStatus = telemetry.thermalStatus,
        fps = frameFps,
        frametimeMs = frameTime,
        onePercentLowFps = onePercentLow,
        jankPercentage = jank,
        preferredGameMode = measuredGame?.gameMode ?: "performance"
    )
    val modeLabel = when (assessment.recommendedGameMode) {
        "performance" -> "性能优先"
        "standard" -> "标准模式"
        "battery" -> "省电模式"
        else -> "系统默认"
    }
    val modeAdvice = when {
        !isProfileActive -> "芯片智能策略尚未启用。"
        measuredGame == null -> "当前没有正在采样的白名单游戏，暂不显示游戏模式建议。"
        else -> "当前白名单游戏建议模式：$modeLabel"
    }
    val frameSourceLabel = when {
        telemetry.frameSource.contains("surface", ignoreCase = true) -> "系统帧统计"
        telemetry.frameSource.contains("gfx", ignoreCase = true) -> "图形统计"
        telemetry.frameSource.contains("none", ignoreCase = true) || telemetry.frameSource == "n/a" -> "暂无帧数据"
        else -> "系统采样"
    }
    val whitelisted = games.count { it.isOptimized }
"""
s=s[:start]+block+s[end:]
s=s.replace("设备 CPU 温度：","整机处理器温度：")
s=s.replace("GPU 温度：","整机图形处理器温度：")
s=s.replace("电池：","电池温度：")
s=s.replace("CPU 频率实测：","整机处理器频率实测：")
s=s.replace("telemetry.frameSource","frameSourceLabel")
# The replacement above also changed the frameSourceLabel initializer. Restore its source reads.
s=s.replace("when {\\n        frameSourceLabel.contains", "when {\\n        telemetry.frameSource.contains")
s=s.replace("frameSourceLabel == \"n/a\"", "telemetry.frameSource == \"n/a\"")
s=s.replace('Text(assessment.frameTitle, color = TextPrimary, fontWeight = FontWeight.SemiBold)',
'''Text(
                    if (measuredGameWhitelisted) "已识别白名单游戏的帧率数据"
                    else "当前没有可归属到白名单游戏的帧率数据；不会用其他应用或视频的帧率冒充游戏数据。",
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(assessment.frameTitle, color = TextPrimary, fontWeight = FontWeight.SemiBold)''')

s=s.replace('Text("建议此游戏的运行模式：\${modeLabel}", color = NeonGreen, fontSize = 12.sp)',
            'Text(modeAdvice, color = NeonGreen, fontSize = 12.sp)')

page.write_text(s,encoding="utf-8")
print("Game FPS assessment now uses only measured whitelist-game data; device thermals are labeled system-wide.")
