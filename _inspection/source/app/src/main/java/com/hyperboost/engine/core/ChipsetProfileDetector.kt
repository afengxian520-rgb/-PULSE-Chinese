package com.hyperboost.engine.core

/** Read-only SoC identification. Unknown or ambiguous chipsets are never guessed. */
data class ChipsetProfileInfo(
    val displayName: String,
    val isSnapdragon7Gen3: Boolean
)

object ChipsetProfileDetector {
    fun detect(manufacturer: String?, model: String?, hardware: String?): ChipsetProfileInfo {
        val mfr = manufacturer.orEmpty().trim()
        val soc = model.orEmpty().trim()
        val hw = hardware.orEmpty().trim()
        val all = listOf(mfr, soc, hw).filter { it.isNotBlank() }.joinToString(" ")
        val isSevenGenThree = Regex("SM7550(?:-AB)?|Snapdragon\\s*7\\s*Gen\\s*3", RegexOption.IGNORE_CASE)
            .containsMatchIn(all)
        return when {
            isSevenGenThree -> ChipsetProfileInfo("Qualcomm Snapdragon 7 Gen 3", true)
            all.isBlank() -> ChipsetProfileInfo("SoC 未知", false)
            else -> ChipsetProfileInfo(all.take(80), false)
        }
    }
}
