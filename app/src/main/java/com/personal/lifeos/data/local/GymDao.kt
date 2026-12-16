package com.personal.lifeos.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface GymDao {

    // Templates
    @Query("SELECT * FROM workout_templates ORDER BY sortOrder ASC, createdAt ASC")
    fun observeTemplates(): Flow<List<WorkoutTemplateEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTemplatesIgnore(templates: List<WorkoutTemplateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: WorkoutTemplateEntity)

    @Query("DELETE FROM workout_templates WHERE id = :id")
    suspend fun deleteTemplateById(id: String)

    // Sessions & Sets
    @Query("SELECT * FROM workout_sessions ORDER BY performedAtEpochMs DESC")
    fun observeSessions(): Flow<List<WorkoutSessionEntity>>

    @Query("SELECT * FROM workout_sets ORDER BY performedAtEpochMs ASC, setNumber ASC")
    fun observeAllSets(): Flow<List<WorkoutSetEntity>>

    @Query("SELECT * FROM workout_sets WHERE sessionId = :sessionId ORDER BY setNumber ASC")
    suspend fun getSetsForSession(sessionId: String): List<WorkoutSetEntity>

    @Query("SELECT MAX(estimatedOneRmKg) FROM workout_sets WHERE LOWER(exerciseName) = LOWER(:exerciseName)")
    suspend fun getBestOneRmForExercise(exerciseName: String): Double?

    @Query("SELECT MAX(weightKg) FROM workout_sets WHERE LOWER(exerciseName) = LOWER(:exerciseName)")
    suspend fun getBestWeightForExercise(exerciseName: String): Double?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: WorkoutSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSets(sets: List<WorkoutSetEntity>)

    @Transaction
    suspend fun saveCompletedSessionWithSets(
        session: WorkoutSessionEntity,
        sets: List<WorkoutSetEntity>
    ) {
        insertSession(session)
        insertSets(sets)
    }

    @Query("DELETE FROM workout_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: String)

    // Body Metrics
    @Query("SELECT * FROM body_metrics ORDER BY recordedAtEpochMs DESC")
    fun observeBodyMetrics(): Flow<List<BodyMetricEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBodyMetric(metric: BodyMetricEntity)

    @Query("DELETE FROM body_metrics WHERE id = :id")
    suspend fun deleteBodyMetricById(id: String)

    // Gym Goals
    @Query("SELECT * FROM gym_goals ORDER BY isAchieved ASC, createdAt DESC")
    fun observeGoals(): Flow<List<GymGoalEntity>>

    @Query("SELECT * FROM gym_goals")
    suspend fun getGoalsSnapshot(): List<GymGoalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGoal(goal: GymGoalEntity)

    @Query("DELETE FROM gym_goals WHERE id = :id")
    suspend fun deleteGoalById(id: String)

    // Huawei Health Daily Steps & Calories
    @Query("SELECT * FROM daily_health_summaries ORDER BY dateIso DESC LIMIT 30")
    fun observeDailyHealthSummaries(): Flow<List<DailyHealthSummaryEntity>>

    @Query("SELECT * FROM daily_health_summaries WHERE dateIso = :dateIso LIMIT 1")
    suspend fun getDailyHealthByDate(dateIso: String): DailyHealthSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyHealthSummary(summary: DailyHealthSummaryEntity)

    // Watch Fit 4 / Strava Synced Workouts
    @Query("SELECT * FROM wearable_activities ORDER BY startedAtEpochMs DESC")
    fun observeWearableActivities(): Flow<List<WearableActivityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWearableActivities(items: List<WearableActivityEntity>)
}
