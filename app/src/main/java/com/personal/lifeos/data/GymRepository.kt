package com.personal.lifeos.data

import com.personal.lifeos.data.local.BodyMetricEntity
import com.personal.lifeos.data.local.DailyHealthSummaryEntity
import com.personal.lifeos.data.local.GymCalculator
import com.personal.lifeos.data.local.GymDao
import com.personal.lifeos.data.local.GymGoalEntity
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.data.local.NutritionLogEntity
import com.personal.lifeos.data.local.TemplateExerciseCodec
import com.personal.lifeos.data.local.TemplateExerciseItem
import com.personal.lifeos.data.local.WearableActivityEntity
import com.personal.lifeos.data.local.WorkoutSessionEntity
import com.personal.lifeos.data.local.WorkoutSetEntity
import com.personal.lifeos.data.local.WorkoutTemplateEntity
import com.personal.lifeos.sync.SyncTombstoneTracker
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class CompletedSetInput(
    val exerciseName: String,
    val setNumber: Int,
    val weightKg: Double,
    val reps: Int
)

class GymRepository(private val dao: GymDao) {

    val templates: Flow<List<WorkoutTemplateEntity>> = dao.observeTemplates()
    val sessions: Flow<List<WorkoutSessionEntity>> = dao.observeSessions()
    val allSets: Flow<List<WorkoutSetEntity>> = dao.observeAllSets()
    val bodyMetrics: Flow<List<BodyMetricEntity>> = dao.observeBodyMetrics()
    val goals: Flow<List<GymGoalEntity>> = dao.observeGoals()
    val dailyHealthSummaries: Flow<List<DailyHealthSummaryEntity>> = dao.observeDailyHealthSummaries()
    val wearableActivities: Flow<List<WearableActivityEntity>> = dao.observeWearableActivities()
    val nutritionLogs: Flow<List<NutritionLogEntity>> = dao.observeNutritionLogs()

    suspend fun ensureSeeded() {
        dao.insertTemplatesIgnore(LifeOsDatabase.DEFAULT_WORKOUT_TEMPLATES)
    }

    suspend fun saveTemplate(
        existingId: String?,
        name: String,
        scheduledDays: Set<Int>,
        exercises: List<TemplateExerciseItem>
    ) {
        val entity = WorkoutTemplateEntity(
            id = existingId ?: ("tpl_" + UUID.randomUUID().toString().take(8)),
            name = name.trim(),
            scheduledDaysCsv = TemplateExerciseCodec.encodeScheduledDays(scheduledDays),
            exercisesEncoded = TemplateExerciseCodec.encode(exercises),
            sortOrder = 50,
            isDirtyForSync = true
        )
        dao.upsertTemplate(entity)
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun deleteTemplate(id: String) {
        dao.deleteTemplateById(id)
        SyncTombstoneTracker.recordDeletion("workout_templates", id)
    }

    suspend fun recordCompletedWorkout(
        templateId: String?,
        routineName: String,
        durationMinutes: Int,
        completedSets: List<CompletedSetInput>,
        notes: String = ""
    ): WorkoutSessionEntity {
        val now = System.currentTimeMillis()
        val sessionId = UUID.randomUUID().toString()

        // Cache historical bests per exercise before this session to detect true new PRs
        val distinctExercises = completedSets.map { it.exerciseName.trim() }.distinct()
        val prevBestWeight = mutableMapOf<String, Double>()
        val prevBestOneRm = mutableMapOf<String, Double>()
        for (ex in distinctExercises) {
            val key = ex.lowercase()
            prevBestWeight[key] = dao.getBestWeightForExercise(ex) ?: 0.0
            prevBestOneRm[key] = dao.getBestOneRmForExercise(ex) ?: 0.0
        }

        var prCount = 0
        var totalVolume = 0.0
        val setEntities = mutableListOf<WorkoutSetEntity>()

        for (s in completedSets) {
            val key = s.exerciseName.trim().lowercase()
            val oneRm = GymCalculator.estimateOneRm(s.weightKg, s.reps)
            totalVolume += s.weightKg * s.reps

            val bestW = prevBestWeight[key] ?: 0.0
            val bestRm = prevBestOneRm[key] ?: 0.0
            val isNewPr = s.weightKg > 0.0 && (s.weightKg > bestW || oneRm > bestRm)
            if (isNewPr) {
                prCount++
                if (s.weightKg > bestW) prevBestWeight[key] = s.weightKg
                if (oneRm > bestRm) prevBestOneRm[key] = oneRm
            }

            setEntities.add(
                WorkoutSetEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    exerciseName = s.exerciseName.trim(),
                    setNumber = s.setNumber,
                    weightKg = s.weightKg,
                    reps = s.reps,
                    estimatedOneRmKg = oneRm,
                    isPersonalRecord = isNewPr,
                    performedAtEpochMs = now
                )
            )
        }

        val session = WorkoutSessionEntity(
            id = sessionId,
            templateId = templateId,
            routineName = routineName.trim().ifBlank { "Sesi Latihan" },
            durationMinutes = durationMinutes.coerceAtLeast(1),
            totalVolumeKg = totalVolume,
            totalSets = setEntities.size,
            prCount = prCount,
            notes = notes.trim(),
            performedAtEpochMs = now,
            isDirtyForSync = true
        )

        dao.saveCompletedSessionWithSets(session, setEntities)

        // Sinkronkan otomatis Gym Goals bertipe STRENGTH yang cocok dengan nama gerakan
        val goalsSnapshot = dao.getGoalsSnapshot()
        for (goal in goalsSnapshot) {
            if (goal.category == "STRENGTH" && goal.exerciseKey.isNotBlank()) {
                val matchedBest = prevBestWeight[goal.exerciseKey.trim().lowercase()]
                if (matchedBest != null && matchedBest > 0.0) {
                    val reached = GymCalculator.isGoalReached(goal.startValue, matchedBest, goal.targetValue)
                    dao.upsertGoal(
                        goal.copy(
                            currentValue = matchedBest,
                            isAchieved = reached,
                            isDirtyForSync = true
                        )
                    )
                }
            }
        }

        SyncTombstoneTracker.notifyMutation()
        return session
    }

    suspend fun deleteSession(sessionId: String) {
        dao.deleteSessionById(sessionId)
        SyncTombstoneTracker.recordDeletion("workout_sessions", sessionId)
    }

    suspend fun logBodyMetric(weightKg: Double, bodyFatPercent: Double?, notes: String) {
        val metric = BodyMetricEntity(
            id = UUID.randomUUID().toString(),
            weightKg = weightKg,
            bodyFatPercent = bodyFatPercent,
            notes = notes.trim(),
            recordedAtEpochMs = System.currentTimeMillis(),
            isDirtyForSync = true
        )
        dao.upsertBodyMetric(metric)

        // Sinkronkan otomatis Gym Goals bertipe BODY (berat badan)
        val goalsSnapshot = dao.getGoalsSnapshot()
        for (goal in goalsSnapshot) {
            if (goal.category == "BODY") {
                val reached = GymCalculator.isGoalReached(goal.startValue, weightKg, goal.targetValue)
                dao.upsertGoal(
                    goal.copy(
                        currentValue = weightKg,
                        isAchieved = reached,
                        isDirtyForSync = true
                    )
                )
            }
        }
    }

    suspend fun deleteBodyMetric(id: String) {
        dao.deleteBodyMetricById(id)
        SyncTombstoneTracker.recordDeletion("body_metrics", id)
    }

    suspend fun saveGoal(
        title: String,
        category: String, // STRENGTH atau BODY
        exerciseKey: String,
        startValue: Double,
        currentValue: Double,
        targetValue: Double,
        unit: String = "kg"
    ) {
        val reached = GymCalculator.isGoalReached(startValue, currentValue, targetValue)
        dao.upsertGoal(
            GymGoalEntity(
                id = UUID.randomUUID().toString(),
                title = title.trim(),
                category = category,
                exerciseKey = exerciseKey.trim(),
                startValue = startValue,
                targetValue = targetValue,
                currentValue = currentValue,
                unit = unit,
                isAchieved = reached,
                isDirtyForSync = true
            )
        )
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun deleteGoal(id: String) {
        dao.deleteGoalById(id)
        SyncTombstoneTracker.recordDeletion("gym_goals", id)
    }

    suspend fun updateTodayHuaweiHealthSteps(
        steps: Int,
        caloriesKcal: Int,
        goalPercent: Int
    ) {
        updateTodayHuaweiHealthMetrics(
            steps = steps,
            caloriesKcal = caloriesKcal,
            goalPercent = goalPercent,
            trustExactSteps = true
        )
    }

    suspend fun updateTodayHuaweiHealthMetrics(
        steps: Int? = null,
        caloriesKcal: Int? = null,
        goalPercent: Int? = null,
        distanceKm: Double? = null,
        sleepMinutes: Int? = null,
        sleepScore: Int? = null,
        restingHrBpm: Int? = null,
        avgHrBpm: Int? = null,
        spo2Percent: Int? = null,
        stressScore: Int? = null,
        trustExactSteps: Boolean = true
    ) {
        val todayIso = LocalDate.now(ZoneId.systemDefault()).toString()
        val prev = dao.getDailyHealthByDate(todayIso)

        val resolvedSteps = when {
            steps == null -> prev?.steps ?: 0
            trustExactSteps -> steps
            else -> maxOf(prev?.steps ?: 0, steps)
        }
        val resolvedCal = when {
            caloriesKcal == null || (caloriesKcal == 0 && (prev?.caloriesKcal ?: 0) > 0 && !trustExactSteps) -> prev?.caloriesKcal ?: 0
            caloriesKcal > 0 || prev == null -> caloriesKcal
            else -> prev.caloriesKcal
        }
        val resolvedPct = goalPercent?.takeIf { it > 0 } ?: (prev?.goalPercent ?: 0)
        val resolvedDist = distanceKm?.takeIf { it > 0.0 } ?: (prev?.distanceKm ?: 0.0)
        val resolvedSleepMin = sleepMinutes?.takeIf { it > 0 } ?: (prev?.sleepMinutes ?: 0)
        val resolvedSleepScore = sleepScore?.takeIf { it > 0 } ?: (prev?.sleepScore ?: 0)
        val resolvedRestHr = restingHrBpm?.takeIf { it > 0 } ?: (prev?.restingHrBpm ?: 0)
        val resolvedAvgHr = avgHrBpm?.takeIf { it > 0 } ?: (prev?.avgHrBpm ?: 0)
        val resolvedSpo2 = spo2Percent?.takeIf { it > 0 } ?: (prev?.spo2Percent ?: 0)
        val resolvedStress = stressScore?.takeIf { it > 0 } ?: (prev?.stressScore ?: 0)

        dao.upsertDailyHealthSummary(
            DailyHealthSummaryEntity(
                dateIso = todayIso,
                steps = resolvedSteps,
                caloriesKcal = resolvedCal,
                goalPercent = resolvedPct,
                distanceKm = resolvedDist,
                sleepMinutes = resolvedSleepMin,
                sleepScore = resolvedSleepScore,
                restingHrBpm = resolvedRestHr,
                avgHrBpm = resolvedAvgHr,
                spo2Percent = resolvedSpo2,
                stressScore = resolvedStress,
                source = "Huawei Health",
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun saveWearableActivities(items: List<WearableActivityEntity>) {
        if (items.isNotEmpty()) {
            dao.upsertWearableActivities(items)
        }
    }

    suspend fun addNutritionLog(foodName: String, caloriesKcal: Int, proteinGrams: Int) {
        val todayIso = LocalDate.now(ZoneId.systemDefault()).toString()
        dao.upsertNutritionLog(
            NutritionLogEntity(
                id = UUID.randomUUID().toString(),
                dateIso = todayIso,
                foodName = foodName.trim().ifBlank { "Makanan" },
                caloriesKcal = caloriesKcal.coerceAtLeast(0),
                proteinGrams = proteinGrams.coerceAtLeast(0)
            )
        )
    }

    suspend fun deleteNutritionLog(id: String) {
        dao.deleteNutritionLogById(id)
    }
}
