package com.hyperboost.engine.core

/** Read-only result of Android's per-package game-mode listing command. */
internal data class GameModeInfo(
    val currentMode: String,
    val availableModes: Set<String>
)

internal object GameModeOutputParser {
    private val currentPattern = Regex(
        """current mode:\s*(standard|performance|battery|custom|unsupported)""",
        RegexOption.IGNORE_CASE
    )
    private val availablePattern = Regex(
        """available game modes:\s*\[([^\]]*)\]""",
        RegexOption.IGNORE_CASE
    )

    fun parse(output: String): GameModeInfo? {
        val current = currentPattern.find(output)?.groupValues?.getOrNull(1)?.lowercase()
            ?: return null
        val modesText = availablePattern.find(output)?.groupValues?.getOrNull(1)
            ?: return null
        val available = modesText.split(',')
            .map { it.trim().lowercase() }
            .filter { it in setOf("standard", "performance", "battery", "custom", "unsupported") }
            .toSet()
        if (available.isEmpty()) return null
        return GameModeInfo(current, available)
    }
}
