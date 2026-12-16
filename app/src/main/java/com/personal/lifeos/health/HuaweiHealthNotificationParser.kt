package com.personal.lifeos.health

data class ParsedHuaweiHealthStepSummary(
    val steps: Int,
    val caloriesKcal: Int,
    val goalPercent: Int
)

object HuaweiHealthNotificationParser {

    private val HUAWEI_PACKAGES = setOf(
        "com.huawei.health"
    )

    private val STEPS_REGEX = Regex(
        pattern = "([0-9][0-9.,]*)\\s*(?:langkah|steps?)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val CALORIES_REGEX = Regex(
        pattern = "([0-9][0-9.,]*)\\s*(?:kkal|kcal|kal|cal)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val PERCENT_REGEX = Regex(
        pattern = "(\\d{1,3})\\s*%"
    )

    fun isHuaweiHealthPackage(packageName: String): Boolean =
        HUAWEI_PACKAGES.contains(packageName.trim().lowercase())

    fun isStravaPackage(packageName: String): Boolean =
        packageName.trim().equals("com.strava", ignoreCase = true)

    fun parseStepSummary(
        packageName: String,
        title: String,
        body: String
    ): ParsedHuaweiHealthStepSummary? {
        if (!isHuaweiHealthPackage(packageName)) return null
        val combined = "$title $body".replace('\u00A0', ' ').trim()
        if (combined.isBlank()) return null

        val stepsMatch = STEPS_REGEX.find(combined) ?: return null
        val steps = stepsMatch.groupValues[1].replace(".", "").replace(",", "").toIntOrNull()
            ?: return null
        if (steps < 0) return null

        val cal = CALORIES_REGEX.find(combined)
            ?.groupValues?.getOrNull(1)
            ?.replace(".", "")
            ?.replace(",", "")
            ?.toIntOrNull() ?: 0

        val pct = PERCENT_REGEX.find(combined)
            ?.groupValues?.getOrNull(1)
            ?.toIntOrNull() ?: 0

        return ParsedHuaweiHealthStepSummary(
            steps = steps,
            caloriesKcal = cal.coerceAtLeast(0),
            goalPercent = pct.coerceIn(0, 999)
        )
    }
}
