package com.personal.lifeos.health

data class ParsedHuaweiHealthMetrics(
    val steps: Int? = null,
    val caloriesKcal: Int? = null,
    val goalPercent: Int? = null,
    val distanceKm: Double? = null,
    val sleepMinutes: Int? = null,
    val sleepScore: Int? = null,
    val restingHrBpm: Int? = null,
    val avgHrBpm: Int? = null,
    val spo2Percent: Int? = null,
    val stressScore: Int? = null
) {
    fun hasAnyMetric(): Boolean =
        steps != null || caloriesKcal != null || distanceKm != null ||
            sleepMinutes != null || sleepScore != null ||
            restingHrBpm != null || avgHrBpm != null ||
            spo2Percent != null || stressScore != null
}

// Backward-compatible alias untuk unit test yang ada
data class ParsedHuaweiHealthStepSummary(
    val steps: Int,
    val caloriesKcal: Int,
    val goalPercent: Int
)

object HuaweiHealthNotificationParser {

    private val HUAWEI_PACKAGES = setOf(
        "com.huawei.health",
        "com.hihonor.health"
    )

    private val STEPS_REGEX = Regex(
        pattern = "([0-9][0-9.,]*)\\s*(?:langkah|steps?)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val CALORIES_REGEX = Regex(
        pattern = "([0-9][0-9.,]*)\\s*(?:kkal|kcal|kal|cal)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val DISTANCE_REGEX = Regex(
        pattern = "([0-9]+(?:[.,][0-9]{1,2})?)\\s*km\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val SPO2_REGEX = Regex(
        pattern = "(?:spo2|oksigen(?:\\s*darah)?|oxygen)[^0-9]{0,12}(\\d{2,3})\\s*%|(\\d{2,3})\\s*%\\s*(?:spo2|oksigen)",
        option = RegexOption.IGNORE_CASE
    )

    private val PERCENT_REGEX = Regex(
        pattern = "(\\d{1,3})\\s*%"
    )

    private val SLEEP_HM_REGEX = Regex(
        pattern = "(\\d{1,2})\\s*(?:jam|j|hrs?|h)\\s*(\\d{1,2})\\s*(?:menit|mnt|mins?|m)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val SLEEP_HOURS_ONLY_REGEX = Regex(
        pattern = "(?:tidur|sleep)[^0-9]{0,15}(\\d{1,2}(?:[.,]\\d)?)\\s*(?:jam|hrs?|h)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val SLEEP_SCORE_REGEX = Regex(
        pattern = "(?:skor\\s*tidur|sleep\\s*score|kualitas\\s*tidur)[^0-9]{0,10}(\\d{2,3})\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val RESTING_HR_REGEX = Regex(
        pattern = "(?:istirahat|resting)[^0-9]{0,18}(\\d{2,3})\\s*(?:bpm|denyut)?",
        option = RegexOption.IGNORE_CASE
    )

    private val HR_REGEX = Regex(
        pattern = "(?:(\\d{2,3})\\s*(?:bpm|denyut(?:/mnt)?)|(?:detak\\s*jantung|denyut\\s*jantung|heart\\s*rate)[^0-9]{0,12}(\\d{2,3}))",
        option = RegexOption.IGNORE_CASE
    )

    private val STRESS_REGEX = Regex(
        pattern = "(?:tingkat\\s*)?(?:stres|stress)[^0-9]{0,14}(\\d{1,2})\\b",
        option = RegexOption.IGNORE_CASE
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
        val full = parseMetrics(packageName, title, body) ?: return null
        val st = full.steps ?: return null
        return ParsedHuaweiHealthStepSummary(
            steps = st,
            caloriesKcal = full.caloriesKcal ?: 0,
            goalPercent = full.goalPercent ?: 0
        )
    }

    fun parseMetrics(
        packageName: String,
        title: String,
        body: String
    ): ParsedHuaweiHealthMetrics? {
        if (!isHuaweiHealthPackage(packageName)) return null
        val combined = "$title $body"
            .replace('\u00A0', ' ')
            .replace('\n', ' ')
            .trim()
        if (combined.isBlank()) return null

        val steps = STEPS_REGEX.find(combined)
            ?.groupValues?.getOrNull(1)
            ?.replace(".", "")
            ?.replace(",", "")
            ?.toIntOrNull()
            ?.takeIf { it in 0..200_000 }

        val cal = CALORIES_REGEX.find(combined)
            ?.groupValues?.getOrNull(1)
            ?.replace(".", "")
            ?.replace(",", "")
            ?.toIntOrNull()
            ?.takeIf { it in 0..20_000 }

        val distKm = DISTANCE_REGEX.find(combined)
            ?.groupValues?.getOrNull(1)
            ?.replace(',', '.')
            ?.toDoubleOrNull()
            ?.takeIf { it in 0.01..500.0 }

        val spo2Match = SPO2_REGEX.find(combined)
        val spo2 = (spo2Match?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: spo2Match?.groupValues?.getOrNull(2)?.toIntOrNull())
            ?.takeIf { it in 70..100 }

        // Goal percent (pastikan bukan angka SpO2)
        val pct = if (steps != null) {
            PERCENT_REGEX.findAll(combined)
                .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
                .firstOrNull { spo2 == null || it != spo2 }
                ?.coerceIn(0, 999)
        } else null

        var sleepMins: Int? = null
        val hm = SLEEP_HM_REGEX.find(combined)
        if (hm != null && (combined.contains("tidur", ignoreCase = true) || combined.contains("sleep", ignoreCase = true))) {
            val h = hm.groupValues[1].toIntOrNull() ?: 0
            val m = hm.groupValues[2].toIntOrNull() ?: 0
            val total = h * 60 + m
            if (total in 30..1080) sleepMins = total
        } else {
            val hOnly = SLEEP_HOURS_ONLY_REGEX.find(combined)
                ?.groupValues?.getOrNull(1)
                ?.replace(',', '.')
                ?.toDoubleOrNull()
            if (hOnly != null && hOnly in 0.5..18.0) {
                sleepMins = (hOnly * 60.0).toInt()
            }
        }

        val sleepScore = SLEEP_SCORE_REGEX.find(combined)
            ?.groupValues?.getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it in 10..100 }

        val restingHr = RESTING_HR_REGEX.find(combined)
            ?.groupValues?.getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it in 35..140 }

        val hrMatch = HR_REGEX.find(combined)
        val anyHr = (hrMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: hrMatch?.groupValues?.getOrNull(2)?.toIntOrNull())
            ?.takeIf { it in 35..220 }

        val stress = STRESS_REGEX.find(combined)
            ?.groupValues?.getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it in 1..99 }

        val result = ParsedHuaweiHealthMetrics(
            steps = steps,
            caloriesKcal = cal,
            goalPercent = pct,
            distanceKm = distKm,
            sleepMinutes = sleepMins,
            sleepScore = sleepScore,
            restingHrBpm = restingHr,
            avgHrBpm = if (restingHr != null && anyHr == restingHr) null else anyHr,
            spo2Percent = spo2,
            stressScore = stress
        )
        return result.takeIf { it.hasAnyMetric() }
    }
}
