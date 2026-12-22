package com.personal.lifeos

import com.personal.lifeos.ai.DynamicWorkoutCoach
import com.personal.lifeos.data.local.DailyHealthSummaryEntity
import com.personal.lifeos.data.local.GymCalculator
import com.personal.lifeos.data.local.TemplateExerciseCodec
import com.personal.lifeos.data.local.TemplateExerciseItem
import com.personal.lifeos.health.HuaweiHealthNotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymLogicTest {

    @Test
    fun calculatesEpleyOneRmAccurately() {
        // 60 kg x 10 reps => 60 * (1 + 10/30) = 80.0 kg
        assertEquals(80.0, GymCalculator.estimateOneRm(60.0, 10), 0.05)
        assertEquals(100.0, GymCalculator.estimateOneRm(100.0, 1), 0.01)
    }

    @Test
    fun calculatesStrengthAndCuttingGoalProgressCorrectly() {
        // Strength gain: 50 -> 80 kg, current 65 kg => 50%
        assertEquals(0.5f, GymCalculator.computeGoalProgress(50.0, 65.0, 80.0), 0.01f)
        assertFalse(GymCalculator.isGoalReached(50.0, 65.0, 80.0))
        assertTrue(GymCalculator.isGoalReached(50.0, 80.0, 80.0))

        // Body weight cutting: 78 -> 70 kg, current 74 kg => 50%
        assertEquals(0.5f, GymCalculator.computeGoalProgress(78.0, 74.0, 70.0), 0.01f)
        assertFalse(GymCalculator.isGoalReached(78.0, 74.0, 70.0))
        assertTrue(GymCalculator.isGoalReached(78.0, 69.8, 70.0))
    }

    @Test
    fun encodesAndDecodesWorkoutTemplateExercisesAndDays() {
        val list = listOf(
            TemplateExerciseItem("Bench Press", 4, "6-8"),
            TemplateExerciseItem("Incline Dumbbell", 3, "10-12")
        )
        val raw = TemplateExerciseCodec.encode(list)
        val parsed = TemplateExerciseCodec.decode(raw)

        assertEquals(2, parsed.size)
        assertEquals("Bench Press", parsed[0].name)
        assertEquals(4, parsed[0].targetSets)
        assertEquals("6-8", parsed[0].targetReps)

        val daysCsv = TemplateExerciseCodec.encodeScheduledDays(setOf(5, 1, 3))
        assertEquals("1,3,5", daysCsv)
        assertEquals(setOf(1, 3, 5), TemplateExerciseCodec.parseScheduledDays(daysCsv))
    }

    @Test
    fun parsesActualHuaweiHealthStepAndCalorieNotification() {
        val parsed = HuaweiHealthNotificationParser.parseStepSummary(
            packageName = "com.huawei.health",
            title = "2.278 langkah   96 kkal",
            body = "23% diselesaikan hari ini"
        )
        assertNotNull(parsed)
        assertEquals(2278, parsed!!.steps)
        assertEquals(96, parsed.caloriesKcal)
        assertEquals(23, parsed.goalPercent)
    }

    @Test
    fun parsesHuaweiHealthMultiMetricsSleepHrSpo2Stress() {
        val parsed = HuaweiHealthNotificationParser.parseMetrics(
            packageName = "com.huawei.health",
            title = "Laporan Tidur & Kesehatan",
            body = "Tidur 7 jam 15 mnt, Skor tidur 84, Istirahat 61 bpm, SpO2 98%, Stres 32, 3,45 km"
        )
        assertNotNull(parsed)
        assertEquals(435, parsed!!.sleepMinutes)
        assertEquals(84, parsed.sleepScore)
        assertEquals(61, parsed.restingHrBpm)
        assertEquals(98, parsed.spo2Percent)
        assertEquals(32, parsed.stressScore)
        assertEquals(3.45, parsed.distanceKm ?: 0.0, 0.01)
    }

    @Test
    fun dynamicWorkoutCoachGeneratesAdaptiveRoutine() {
        val lowSleepHealth = DailyHealthSummaryEntity(
            dateIso = "2026-12-19",
            steps = 3100,
            caloriesKcal = 120,
            sleepMinutes = 290, // < 5.5 hours -> triggers auto-deload
            stressScore = 74
        )
        val plan = DynamicWorkoutCoach.buildLocalSmartPlan(
            requestedFocus = "Auto (Rotasi & Recovery)",
            durationMinutes = 45,
            equipment = "Dumbbell",
            conditionNote = "",
            recentSessions = emptyList(),
            allSets = emptyList(),
            todayHealth = lowSleepHealth
        )
        assertTrue(plan.exercises.isNotEmpty())
        assertEquals(105, plan.defaultRestSeconds)
    }

    @Test
    fun parsesIndonesianHrStressAndOxygenWithoutSteps() {
        val parsed = HuaweiHealthNotificationParser.parseMetrics(
            packageName = "com.huawei.health",
            title = "Huawei Health",
            body = "Denyut jantung 68, Oksigen darah 99%, Tingkat stres 29"
        )
        assertNotNull(parsed)
        assertEquals(68, parsed!!.avgHrBpm)
        assertEquals(99, parsed.spo2Percent)
        assertEquals(29, parsed.stressScore)
    }
}
