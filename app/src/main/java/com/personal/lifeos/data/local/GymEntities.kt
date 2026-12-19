package com.personal.lifeos.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.math.roundToInt

@Entity(tableName = "workout_templates")
data class WorkoutTemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val scheduledDaysCsv: String = "", // 1=Senin .. 7=Minggu, misal "1,4"
    val exercisesEncoded: String = "", // baris "Nama Gerakan\tTargetSet\tTargetReps"
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

data class TemplateExerciseItem(
    val name: String,
    val targetSets: Int = 3,
    val targetReps: String = "8-12"
)

object TemplateExerciseCodec {
    fun decode(raw: String): List<TemplateExerciseItem> {
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val parts = line.split('\t')
            val name = parts.getOrNull(0)?.trim().orEmpty()
            if (name.isEmpty()) null
            else TemplateExerciseItem(
                name = name,
                targetSets = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 20) ?: 3,
                targetReps = parts.getOrNull(2)?.trim()?.ifBlank { "8-12" } ?: "8-12"
            )
        }
    }

    fun encode(items: List<TemplateExerciseItem>): String {
        return items
            .filter { it.name.isNotBlank() }
            .joinToString("\n") { item ->
                val cleanName = item.name.replace('\t', ' ').replace('\n', ' ').trim()
                val cleanReps = item.targetReps.replace('\t', ' ').replace('\n', ' ').trim().ifBlank { "8-12" }
                "$cleanName\t${item.targetSets.coerceIn(1, 20)}\t$cleanReps"
            }
    }

    fun parseScheduledDays(csv: String): Set<Int> {
        if (csv.isBlank()) return emptySet()
        return csv.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..7 }
            .toSet()
    }

    fun encodeScheduledDays(days: Set<Int>): String {
        return days.filter { it in 1..7 }.sorted().joinToString(",")
    }
}

@Entity(
    tableName = "workout_sessions",
    indices = [Index("performedAtEpochMs")]
)
data class WorkoutSessionEntity(
    @PrimaryKey val id: String,
    val templateId: String? = null,
    val routineName: String,
    val durationMinutes: Int,
    val totalVolumeKg: Double,
    val totalSets: Int,
    val prCount: Int = 0,
    val notes: String = "",
    val performedAtEpochMs: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

@Entity(
    tableName = "workout_sets",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId"), Index("exerciseName"), Index("performedAtEpochMs")]
)
data class WorkoutSetEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val exerciseName: String,
    val setNumber: Int,
    val weightKg: Double,
    val reps: Int,
    val estimatedOneRmKg: Double,
    val isPersonalRecord: Boolean = false,
    val performedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "body_metrics",
    indices = [Index("recordedAtEpochMs")]
)
data class BodyMetricEntity(
    @PrimaryKey val id: String,
    val weightKg: Double,
    val bodyFatPercent: Double? = null,
    val notes: String = "",
    val recordedAtEpochMs: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

@Entity(tableName = "gym_goals")
data class GymGoalEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String, // STRENGTH atau BODY
    val exerciseKey: String = "",
    val startValue: Double,
    val targetValue: Double,
    val currentValue: Double,
    val unit: String = "kg",
    val isAchieved: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

object GymCalculator {
    /**
     * Rumus Epley untuk estimasi 1-Rep Max (1RM): weight * (1 + reps / 30.0)
     */
    fun estimateOneRm(weightKg: Double, reps: Int): Double {
        if (weightKg <= 0.0 || reps <= 0) return 0.0
        if (reps == 1) return weightKg
        val raw = weightKg * (1.0 + reps.coerceAtMost(20) / 30.0)
        return (raw * 10.0).roundToInt() / 10.0
    }

    /**
     * Progres 0f..1f yang mendukung target naik (misal Bench Press 40 -> 80 kg)
     * maupun target turun/cutting (misal Berat Badan 78 -> 70 kg).
     */
    fun computeGoalProgress(start: Double, current: Double, target: Double): Float {
        val totalSpan = target - start
        if (kotlin.math.abs(totalSpan) < 0.001) return 1f
        val covered = current - start
        return (covered / totalSpan).toFloat().coerceIn(0f, 1f)
    }

    fun isGoalReached(start: Double, current: Double, target: Double): Boolean {
        return if (target >= start) current >= target else current <= target
    }
}

@Entity(tableName = "daily_health_summaries")
data class DailyHealthSummaryEntity(
    @PrimaryKey val dateIso: String, // yyyy-MM-dd
    val steps: Int,
    val caloriesKcal: Int,
    val goalPercent: Int = 0,
    val distanceKm: Double = 0.0,
    val sleepMinutes: Int = 0,
    val sleepScore: Int = 0,
    val restingHrBpm: Int = 0,
    val avgHrBpm: Int = 0,
    val spo2Percent: Int = 0,
    val stressScore: Int = 0,
    val source: String = "Huawei Health",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "wearable_activities",
    indices = [Index("startedAtEpochMs")]
)
data class WearableActivityEntity(
    @PrimaryKey val id: String, // e.g. "strava_123456789"
    val title: String,
    val sportType: String,
    val durationSeconds: Int,
    val distanceMeters: Double = 0.0,
    val caloriesKcal: Int = 0,
    val avgHeartRateBpm: Int? = null,
    val maxHeartRateBpm: Int? = null,
    val startedAtEpochMs: Long,
    val source: String = "Watch Fit 4 · Strava"
)

@Entity(
    tableName = "nutrition_logs",
    indices = [Index("dateIso"), Index("createdAtEpochMs")]
)
data class NutritionLogEntity(
    @PrimaryKey val id: String,
    val dateIso: String, // yyyy-MM-dd
    val foodName: String,
    val caloriesKcal: Int,
    val proteinGrams: Int,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)
