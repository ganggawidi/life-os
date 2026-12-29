package com.personal.lifeos.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.ai.DynamicWorkoutCoach
import com.personal.lifeos.ai.DynamicWorkoutPlan
import com.personal.lifeos.ai.GeminiClient
import com.personal.lifeos.data.CompletedSetInput
import com.personal.lifeos.data.GymRepository
import com.personal.lifeos.data.local.AppPreferences
import com.personal.lifeos.data.local.BodyMetricEntity
import com.personal.lifeos.data.local.DailyHealthSummaryEntity
import com.personal.lifeos.data.local.GymGoalEntity
import com.personal.lifeos.data.local.NutritionLogEntity
import com.personal.lifeos.data.local.TemplateExerciseCodec
import com.personal.lifeos.data.local.TemplateExerciseItem
import com.personal.lifeos.data.local.WearableActivityEntity
import com.personal.lifeos.data.local.WorkoutSessionEntity
import com.personal.lifeos.data.local.WorkoutSetEntity
import com.personal.lifeos.data.local.WorkoutTemplateEntity
import com.personal.lifeos.health.StravaSyncManager
import com.personal.lifeos.notification.GymRestTimerNotifier
import kotlinx.coroutines.Job
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class ActiveSetDraft(
    val setNumber: Int,
    val weightText: String,
    val repsText: String,
    val isDone: Boolean = false
)

data class ActiveExerciseDraft(
    val name: String,
    val targetRepsLabel: String,
    val previousHint: String,
    val sets: List<ActiveSetDraft>
)

data class ActiveWorkoutState(
    val templateId: String?,
    val routineName: String,
    val startedAtMs: Long,
    val elapsedSeconds: Int = 0,
    val restSecondsRemaining: Int = 0,
    val defaultRestSeconds: Int = 90,
    val exercises: List<ActiveExerciseDraft>
)

data class ExerciseProgressPoint(
    val dateEpochMs: Long,
    val maxWeightKg: Double,
    val bestOneRmKg: Double,
    val sessionVolumeKg: Double
)

data class GymUiState(
    val templates: List<WorkoutTemplateEntity> = emptyList(),
    val todayTemplates: List<WorkoutTemplateEntity> = emptyList(),
    val sessions: List<WorkoutSessionEntity> = emptyList(),
    val allSets: List<WorkoutSetEntity> = emptyList(),
    val bodyMetrics: List<BodyMetricEntity> = emptyList(),
    val goals: List<GymGoalEntity> = emptyList(),
    val todayHealth: DailyHealthSummaryEntity? = null,
    val dailyHealthHistory: List<DailyHealthSummaryEntity> = emptyList(),
    val wearableActivities: List<WearableActivityEntity> = emptyList(),
    val isStravaConnected: Boolean = false,
    val isSyncingStrava: Boolean = false,
    val savedStravaClientId: String = "",
    val savedStravaClientSecret: String = "",
    val sessionsThisWeek: Int = 0,
    val weeklyTargetSessions: Int = 4,
    val consecutiveWeekStreak: Int = 0,
    val trackedExerciseNames: List<String> = emptyList(),
    val selectedExerciseForChart: String = "",
    val selectedExercisePoints: List<ExerciseProgressPoint> = emptyList(),
    val activeWorkout: ActiveWorkoutState? = null,
    val dynamicPlan: DynamicWorkoutPlan? = null,
    val isGeneratingDynamicPlan: Boolean = false,
    val lastDynamicEquipment: String = "Full Gym",
    val todayNutritionLogs: List<NutritionLogEntity> = emptyList(),
    val todayCaloriesIntake: Int = 0,
    val todayProteinGrams: Int = 0,
    val dailyProteinTargetGrams: Int = 125,
    val feedbackMessage: String? = null
)

private data class GymLocalState(
    val selectedExercise: String = "",
    val activeWorkout: ActiveWorkoutState? = null,
    val dynamicPlan: DynamicWorkoutPlan? = null,
    val generatingDynamic: Boolean = false,
    val lastEquipment: String = "Full Gym",
    val syncingStrava: Boolean = false,
    val feedback: String? = null
)

private data class WearableBundle(
    val dailyHealth: List<DailyHealthSummaryEntity>,
    val activities: List<WearableActivityEntity>,
    val stravaConnected: Boolean
)

class GymViewModel(
    private val repository: GymRepository,
    private val prefs: AppPreferences,
    private val appContext: Context
) : ViewModel() {

    private val local = MutableStateFlow(GymLocalState())
    private var workoutTickerJob: Job? = null

    private val wearableFlow = combine(
        repository.dailyHealthSummaries,
        repository.wearableActivities,
        prefs.stravaConnected
    ) { d, w, c -> WearableBundle(d, w, c) }

    val uiState: StateFlow<GymUiState> = combine(
        combine(repository.templates, repository.sessions, repository.allSets) { t, s, st -> Triple(t, s, st) },
        combine(repository.bodyMetrics, repository.goals, repository.nutritionLogs) { b, g, n -> Triple(b, g, n) },
        wearableFlow,
        local
    ) { coreTriple, bodyGoalsNutr, wearable, loc ->
        val (templates, sessions, sets) = coreTriple
        val (bodyList, goalList, nutritionList) = bodyGoalsNutr
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayIso = today.toString()
        val todayDow = today.dayOfWeek.value // 1=Mon .. 7=Sun

        val todayScheduled = templates.filter { tpl ->
            TemplateExerciseCodec.parseScheduledDays(tpl.scheduledDaysCsv).contains(todayDow)
        }

        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)

        // Gabungkan tanggal aktif dari sesi log manual + sesi olahraga Watch Fit 4 (Strava)
        val allWorkoutTimestamps = sessions.map { it.performedAtEpochMs } +
            wearable.activities.map { it.startedAtEpochMs }

        val distinctWorkoutDaysThisWeek = allWorkoutTimestamps
            .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            .filter { !it.isBefore(weekStart) && !it.isAfter(weekEnd) }
            .distinct()
            .size

        val manualSessionsThisWeek = sessions.count { s ->
            val d = Instant.ofEpochMilli(s.performedAtEpochMs).atZone(zone).toLocalDate()
            !d.isBefore(weekStart) && !d.isAfter(weekEnd)
        }
        val sessionsInWeek = maxOf(manualSessionsThisWeek, distinctWorkoutDaysThisWeek)

        val sessionWeekStarts = allWorkoutTimestamps.map { ms ->
            Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        }.toSet()

        var streak = 0
        var cursorWeek = if (sessionWeekStarts.contains(weekStart)) weekStart else weekStart.minusWeeks(1)
        while (sessionWeekStarts.contains(cursorWeek)) {
            streak++
            cursorWeek = cursorWeek.minusWeeks(1)
        }

        val scheduledDaysCount = templates
            .flatMap { TemplateExerciseCodec.parseScheduledDays(it.scheduledDaysCsv) }
            .toSet()
            .size
            .takeIf { it > 0 } ?: 4

        val distinctEx = sets.map { it.exerciseName }.distinct()
        val chosenEx = loc.selectedExercise.takeIf { distinctEx.contains(it) }
            ?: distinctEx.firstOrNull().orEmpty()

        val chartPoints = if (chosenEx.isEmpty()) {
            emptyList()
        } else {
            sets.filter { it.exerciseName.equals(chosenEx, ignoreCase = true) }
                .groupBy { it.sessionId }
                .map { (_, sessionSets) ->
                    ExerciseProgressPoint(
                        dateEpochMs = sessionSets.first().performedAtEpochMs,
                        maxWeightKg = sessionSets.maxOf { it.weightKg },
                        bestOneRmKg = sessionSets.maxOf { it.estimatedOneRmKg },
                        sessionVolumeKg = sessionSets.sumOf { it.weightKg * it.reps }
                    )
                }
                .sortedBy { it.dateEpochMs }
        }

        GymUiState(
            templates = templates,
            todayTemplates = todayScheduled,
            sessions = sessions,
            allSets = sets,
            bodyMetrics = bodyList,
            goals = goalList,
            todayHealth = wearable.dailyHealth.firstOrNull { it.dateIso == todayIso },
            dailyHealthHistory = wearable.dailyHealth,
            wearableActivities = wearable.activities,
            isStravaConnected = wearable.stravaConnected,
            isSyncingStrava = loc.syncingStrava,
            savedStravaClientId = prefs.getStravaClientId(),
            savedStravaClientSecret = prefs.getStravaClientSecret(),
            sessionsThisWeek = sessionsInWeek,
            weeklyTargetSessions = scheduledDaysCount,
            consecutiveWeekStreak = streak,
            trackedExerciseNames = distinctEx,
            selectedExerciseForChart = chosenEx,
            selectedExercisePoints = chartPoints,
            activeWorkout = loc.activeWorkout,
            dynamicPlan = loc.dynamicPlan,
            isGeneratingDynamicPlan = loc.generatingDynamic,
            lastDynamicEquipment = loc.lastEquipment,
            todayNutritionLogs = nutritionList.filter { it.dateIso == todayIso },
            todayCaloriesIntake = nutritionList.filter { it.dateIso == todayIso }.sumOf { it.caloriesKcal },
            todayProteinGrams = nutritionList.filter { it.dateIso == todayIso }.sumOf { it.proteinGrams },
            dailyProteinTargetGrams = ((bodyList.firstOrNull()?.weightKg ?: 70.0) * 1.8).toInt().coerceIn(80, 260),
            feedbackMessage = loc.feedback
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GymUiState())

    init {
        restoreActiveWorkoutDraftIfAny()
    }

    fun clearFeedback() {
        local.value = local.value.copy(feedback = null)
    }

    fun selectExerciseForChart(name: String) {
        local.value = local.value.copy(selectedExercise = name)
    }

    fun startWorkoutFromTemplate(template: WorkoutTemplateEntity) {
        val currentSets = uiState.value.allSets
        val templateItems = TemplateExerciseCodec.decode(template.exercisesEncoded)
            .ifEmpty { listOf(TemplateExerciseItem("Latihan Utama", 3, "10")) }

        val drafts = templateItems.map { item ->
            buildExerciseDraft(item.name, item.targetSets, item.targetReps, currentSets)
        }

        val nextWorkout = ActiveWorkoutState(
            templateId = template.id,
            routineName = template.name,
            startedAtMs = System.currentTimeMillis(),
            exercises = drafts
        )
        local.value = local.value.copy(activeWorkout = nextWorkout)
        persistActiveWorkoutDraft(nextWorkout)
        ensureWorkoutTickerRunning()
    }

    fun startQuickEmptyWorkout(name: String = "Latihan Bebas") {
        val nextWorkout = ActiveWorkoutState(
            templateId = null,
            routineName = name,
            startedAtMs = System.currentTimeMillis(),
            exercises = emptyList()
        )
        local.value = local.value.copy(activeWorkout = nextWorkout)
        persistActiveWorkoutDraft(nextWorkout)
        ensureWorkoutTickerRunning()
    }

    fun addExerciseToActiveWorkout(exerciseName: String) {
        val active = local.value.activeWorkout ?: return
        val clean = exerciseName.trim()
        if (clean.isEmpty()) return
        val draft = buildExerciseDraft(clean, 3, "8-12", uiState.value.allSets)
        val updated = active.copy(exercises = active.exercises + draft)
        local.value = local.value.copy(activeWorkout = updated)
        persistActiveWorkoutDraft(updated)
    }

    fun addSetToActiveExercise(exerciseIndex: Int) {
        val active = local.value.activeWorkout ?: return
        val exList = active.exercises.toMutableList()
        val ex = exList.getOrNull(exerciseIndex) ?: return
        val prevSet = ex.sets.lastOrNull()
        val nextSet = ActiveSetDraft(
            setNumber = ex.sets.size + 1,
            weightText = prevSet?.weightText ?: "",
            repsText = prevSet?.repsText ?: "10",
            isDone = false
        )
        exList[exerciseIndex] = ex.copy(sets = ex.sets + nextSet)
        val updated = active.copy(exercises = exList)
        local.value = local.value.copy(activeWorkout = updated)
        persistActiveWorkoutDraft(updated)
    }

    fun updateActiveSetInput(exerciseIndex: Int, setIndex: Int, weightText: String? = null, repsText: String? = null) {
        val active = local.value.activeWorkout ?: return
        val exList = active.exercises.toMutableList()
        val ex = exList.getOrNull(exerciseIndex) ?: return
        val setList = ex.sets.toMutableList()
        val s = setList.getOrNull(setIndex) ?: return

        setList[setIndex] = s.copy(
            weightText = weightText ?: s.weightText,
            repsText = repsText ?: s.repsText
        )
        exList[exerciseIndex] = ex.copy(sets = setList)
        val updated = active.copy(exercises = exList)
        local.value = local.value.copy(activeWorkout = updated)
        persistActiveWorkoutDraft(updated)
    }

    fun toggleActiveSetDone(exerciseIndex: Int, setIndex: Int) {
        val active = local.value.activeWorkout ?: return
        val exList = active.exercises.toMutableList()
        val ex = exList.getOrNull(exerciseIndex) ?: return
        val setList = ex.sets.toMutableList()
        val s = setList.getOrNull(setIndex) ?: return

        val nowDone = !s.isDone
        setList[setIndex] = s.copy(isDone = nowDone)
        exList[exerciseIndex] = ex.copy(sets = setList)

        val nextRest = if (nowDone) active.defaultRestSeconds else active.restSecondsRemaining
        val updated = active.copy(
            exercises = exList,
            restSecondsRemaining = nextRest
        )
        local.value = local.value.copy(activeWorkout = updated)
        persistActiveWorkoutDraft(updated)
        if (nowDone) {
            GymRestTimerNotifier.showCountdown(appContext, nextRest, active.routineName)
        }
    }

    fun adjustRestTimer(deltaSeconds: Int) {
        val active = local.value.activeWorkout ?: return
        val next = (active.restSecondsRemaining + deltaSeconds).coerceAtLeast(0)
        local.value = local.value.copy(activeWorkout = active.copy(restSecondsRemaining = next))
        if (next > 0) {
            GymRestTimerNotifier.showCountdown(appContext, next, active.routineName)
        } else {
            GymRestTimerNotifier.cancel(appContext)
        }
    }

    fun setDefaultRestDuration(seconds: Int) {
        val active = local.value.activeWorkout ?: return
        local.value = local.value.copy(
            activeWorkout = active.copy(
                defaultRestSeconds = seconds,
                restSecondsRemaining = seconds
            )
        )
        GymRestTimerNotifier.showCountdown(appContext, seconds, active.routineName)
    }

    fun skipRestTimer() {
        val active = local.value.activeWorkout ?: return
        local.value = local.value.copy(activeWorkout = active.copy(restSecondsRemaining = 0))
        GymRestTimerNotifier.cancel(appContext)
    }

    fun cancelActiveWorkout() {
        workoutTickerJob?.cancel()
        GymRestTimerNotifier.cancel(appContext)
        prefs.saveActiveWorkoutDraftJson("")
        local.value = local.value.copy(activeWorkout = null)
    }

    fun finishActiveWorkout() {
        val active = local.value.activeWorkout ?: return
        val completedInputs = mutableListOf<CompletedSetInput>()
        for (ex in active.exercises) {
            var num = 1
            for (s in ex.sets) {
                val reps = s.repsText.toIntOrNull() ?: 0
                val weight = s.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0
                if (s.isDone && reps > 0) {
                    completedInputs.add(
                        CompletedSetInput(
                            exerciseName = ex.name,
                            setNumber = num++,
                            weightKg = weight,
                            reps = reps
                        )
                    )
                }
            }
        }

        if (completedInputs.isEmpty()) {
            local.value = local.value.copy(feedback = "Centang minimal 1 set selesai sebelum menyimpan latihan.")
            return
        }

        val durationMin = ((active.elapsedSeconds / 60).coerceAtLeast(1))
        workoutTickerJob?.cancel()
        GymRestTimerNotifier.cancel(appContext)
        prefs.saveActiveWorkoutDraftJson("")
        local.value = local.value.copy(activeWorkout = null)

        viewModelScope.launch {
            val saved = repository.recordCompletedWorkout(
                templateId = active.templateId,
                routineName = active.routineName,
                durationMinutes = durationMin,
                completedSets = completedInputs
            )
            val prMsg = if (saved.prCount > 0) " (${saved.prCount} PR Baru!)" else ""
            local.value = local.value.copy(
                feedback = "Latihan tersimpan: ${saved.totalSets} set · Volume ${saved.totalVolumeKg.toInt()} kg$prMsg"
            )
        }
    }

    // Template, Body & Goal CRUD
    fun saveTemplate(existingId: String?, name: String, scheduledDays: Set<Int>, exercises: List<TemplateExerciseItem>) {
        viewModelScope.launch {
            repository.saveTemplate(existingId, name, scheduledDays, exercises)
        }
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch { repository.deleteTemplate(id) }
    }

    fun deleteSession(id: String) {
        viewModelScope.launch { repository.deleteSession(id) }
    }

    fun logBodyWeight(weightKg: Double, bodyFatPercent: Double?, notes: String) {
        viewModelScope.launch {
            repository.logBodyMetric(weightKg, bodyFatPercent, notes)
            local.value = local.value.copy(feedback = "Berat badan ${weightKg} kg tersimpan.")
        }
    }

    fun deleteBodyMetric(id: String) {
        viewModelScope.launch { repository.deleteBodyMetric(id) }
    }

    fun saveGoal(
        title: String,
        category: String,
        exerciseKey: String,
        startValue: Double,
        currentValue: Double,
        targetValue: Double
    ) {
        viewModelScope.launch {
            repository.saveGoal(title, category, exerciseKey, startValue, currentValue, targetValue)
        }
    }

    fun deleteGoal(id: String) {
        viewModelScope.launch { repository.deleteGoal(id) }
    }

    // Huawei Watch Fit 4 / Strava Sync Actions
    fun saveStravaConfig(clientId: String, clientSecret: String, optionalRefreshToken: String) {
        prefs.saveStravaClientConfig(clientId, clientSecret, optionalRefreshToken)
        if (optionalRefreshToken.isNotBlank()) {
            syncStravaActivitiesNow()
        }
    }

    fun handleStravaOAuthCode(code: String) {
        local.value = local.value.copy(syncingStrava = true)
        viewModelScope.launch {
            val exchanged = StravaSyncManager.exchangeAuthCode(code, prefs)
            exchanged.onSuccess {
                val pulled = StravaSyncManager.fetchRecentWatchActivities(prefs)
                pulled.onSuccess { list ->
                    repository.saveWearableActivities(list)
                    local.value = local.value.copy(
                        syncingStrava = false,
                        feedback = "Strava terhubung! ${list.size} aktivitas Watch Fit 4 berhasil ditarik."
                    )
                }.onFailure { err ->
                    local.value = local.value.copy(
                        syncingStrava = false,
                        feedback = "Strava terhubung, namun gagal tarik aktivitas: ${err.message}"
                    )
                }
            }.onFailure { err ->
                local.value = local.value.copy(
                    syncingStrava = false,
                    feedback = "Gagal menghubungkan Strava: ${err.message}"
                )
            }
        }
    }

    fun syncStravaActivitiesNow() {
        if (local.value.syncingStrava) return
        local.value = local.value.copy(syncingStrava = true)
        viewModelScope.launch {
            val res = StravaSyncManager.fetchRecentWatchActivities(prefs)
            res.onSuccess { list ->
                repository.saveWearableActivities(list)
                local.value = local.value.copy(
                    syncingStrava = false,
                    feedback = "Berhasil menyinkronkan ${list.size} aktivitas dari Watch Fit 4 (Strava)."
                )
            }.onFailure { err ->
                local.value = local.value.copy(
                    syncingStrava = false,
                    feedback = err.message ?: "Gagal sinkronisasi Strava."
                )
            }
        }
    }

    fun disconnectStrava() {
        prefs.disconnectStrava()
        local.value = local.value.copy(feedback = "Koneksi Strava diputuskan.")
    }

    fun rescanHuaweiHealthNotification() {
        val triggered = com.personal.lifeos.notification.BankNotificationListenerService.rescanActiveNow(appContext)
        local.value = local.value.copy(
            feedback = if (triggered) {
                "Memindai ulang bar notifikasi aktif Huawei Health..."
            } else {
                "Menyambungkan ulang pendeteksi notifikasi. Pastikan notifikasi langkah Huawei Health aktif."
            }
        )
    }

    fun saveManualHuaweiMetrics(
        steps: Int?,
        caloriesKcal: Int?,
        distanceKm: Double?,
        sleepMinutes: Int?,
        sleepScore: Int?,
        restingHrBpm: Int?,
        spo2Percent: Int?,
        stressScore: Int?
    ) {
        viewModelScope.launch {
            repository.updateTodayHuaweiHealthMetrics(
                steps = steps,
                caloriesKcal = caloriesKcal,
                distanceKm = distanceKm,
                sleepMinutes = sleepMinutes,
                sleepScore = sleepScore,
                restingHrBpm = restingHrBpm,
                spo2Percent = spo2Percent,
                stressScore = stressScore,
                trustExactSteps = true
            )
            local.value = local.value.copy(feedback = "Data kesehatan Huawei Health diperbarui.")
        }
    }

    fun generateDynamicWorkoutPlan(
        focus: String,
        durationMinutes: Int,
        equipment: String,
        conditionNote: String
    ) {
        if (local.value.generatingDynamic) return
        local.value = local.value.copy(generatingDynamic = true, lastEquipment = equipment)

        viewModelScope.launch {
            val st = uiState.value
            val apiKey = prefs.geminiApiKey.value
            val orKey = prefs.openRouterApiKey.value
            val provider = prefs.aiProvider.value
            val orModel = prefs.openRouterModel.value
            val contextStr = DynamicWorkoutCoach.buildAthleteContext(
                recentSessions = st.sessions,
                allSets = st.allSets,
                todayHealth = st.todayHealth,
                latestBody = st.bodyMetrics.firstOrNull()
            )

            val aiAttempt = if (apiKey.isNotBlank() || orKey.isNotBlank()) {
                GeminiClient.generateDynamicWorkout(
                    apiKey = apiKey,
                    focus = focus,
                    durationMinutes = durationMinutes,
                    equipment = equipment,
                    conditionNote = conditionNote,
                    athleteHistoryContext = contextStr,
                    provider = provider,
                    openRouterApiKey = orKey,
                    openRouterModel = orModel
                )
            } else {
                Result.failure(IllegalStateException("Offline / tanpa API Key"))
            }

            val plan = aiAttempt.getOrElse {
                DynamicWorkoutCoach.buildLocalSmartPlan(
                    requestedFocus = focus,
                    durationMinutes = durationMinutes,
                    equipment = equipment,
                    conditionNote = conditionNote,
                    recentSessions = st.sessions,
                    allSets = st.allSets,
                    todayHealth = st.todayHealth
                )
            }

            local.value = local.value.copy(
                generatingDynamic = false,
                dynamicPlan = plan,
                feedback = if (plan.isAiGenerated) {
                    "Materi latihan dinamis selesai disusun oleh AI Coach."
                } else {
                    "Materi latihan dinamis disusun otomatis dari histori & recovery lokal."
                }
            )
        }
    }

    fun swapDynamicExerciseAt(index: Int) {
        val plan = local.value.dynamicPlan ?: return
        if (index !in plan.exercises.indices) return
        val existingNames = plan.exercises.map { it.name }.toSet()
        val replacement = DynamicWorkoutCoach.swapSingleExercise(
            currentName = plan.exercises[index].name,
            equipment = local.value.lastEquipment,
            existingNames = existingNames
        ) ?: return
        val updated = plan.exercises.toMutableList()
        updated[index] = replacement
        local.value = local.value.copy(dynamicPlan = plan.copy(exercises = updated))
    }

    fun startWorkoutFromDynamicPlan(plan: DynamicWorkoutPlan) {
        val historical = uiState.value.allSets
        val drafts = plan.exercises.map { ex ->
            val base = buildExerciseDraft(ex.name, ex.sets, ex.targetReps, historical)
            val recWeightStr = if (ex.recommendedWeightKg > 0.0) formatKg(ex.recommendedWeightKg) else null
            val cueHint = buildString {
                if (ex.coachingCue.isNotBlank()) append(ex.coachingCue).append(" · ")
                append(base.previousHint)
            }
            base.copy(
                previousHint = cueHint,
                sets = if (recWeightStr != null) {
                    base.sets.map { it.copy(weightText = recWeightStr) }
                } else base.sets
            )
        }

        val nextWorkout = ActiveWorkoutState(
            templateId = null,
            routineName = plan.routineTitle,
            startedAtMs = System.currentTimeMillis(),
            defaultRestSeconds = plan.defaultRestSeconds,
            exercises = drafts
        )
        local.value = local.value.copy(activeWorkout = nextWorkout)
        persistActiveWorkoutDraft(nextWorkout)
        ensureWorkoutTickerRunning()
    }

    fun addNutritionLog(foodName: String, caloriesKcal: Int, proteinGrams: Int) {
        viewModelScope.launch {
            repository.addNutritionLog(foodName, caloriesKcal, proteinGrams)
            local.value = local.value.copy(feedback = "Asupan nutrisi tercatat (+${proteinGrams}g protein).")
        }
    }

    fun deleteNutritionLog(id: String) {
        viewModelScope.launch {
            repository.deleteNutritionLog(id)
        }
    }

    private fun persistActiveWorkoutDraft(state: ActiveWorkoutState) {
        runCatching {
            val exArr = JSONArray()
            for (ex in state.exercises) {
                val setArr = JSONArray()
                for (st in ex.sets) {
                    setArr.put(
                        JSONObject()
                            .put("n", st.setNumber)
                            .put("w", st.weightText)
                            .put("r", st.repsText)
                            .put("d", st.isDone)
                    )
                }
                exArr.put(
                    JSONObject()
                        .put("name", ex.name)
                        .put("repLabel", ex.targetRepsLabel)
                        .put("hint", ex.previousHint)
                        .put("sets", setArr)
                )
            }
            val root = JSONObject()
                .put("templateId", state.templateId ?: "")
                .put("routineName", state.routineName)
                .put("startedAtMs", state.startedAtMs)
                .put("defaultRest", state.defaultRestSeconds)
                .put("exercises", exArr)
            prefs.saveActiveWorkoutDraftJson(root.toString())
        }
    }

    private fun restoreActiveWorkoutDraftIfAny() {
        val raw = prefs.getActiveWorkoutDraftJson()
        if (raw.isBlank()) return
        runCatching {
            val root = JSONObject(raw)
            val started = root.optLong("startedAtMs", 0L)
            // Abaikan draft yang lebih tua dari 12 jam
            if (started <= 0L || System.currentTimeMillis() - started > 12L * 3_600_000L) {
                prefs.saveActiveWorkoutDraftJson("")
                return
            }
            val exArr = root.optJSONArray("exercises") ?: JSONArray()
            val exList = buildList {
                for (i in 0 until exArr.length()) {
                    val eo = exArr.optJSONObject(i) ?: continue
                    val sArr = eo.optJSONArray("sets") ?: JSONArray()
                    val sets = buildList {
                        for (j in 0 until sArr.length()) {
                            val so = sArr.optJSONObject(j) ?: continue
                            add(
                                ActiveSetDraft(
                                    setNumber = so.optInt("n", j + 1),
                                    weightText = so.optString("w", ""),
                                    repsText = so.optString("r", "10"),
                                    isDone = so.optBoolean("d", false)
                                )
                            )
                        }
                    }
                    add(
                        ActiveExerciseDraft(
                            name = eo.optString("name", "Latihan"),
                            targetRepsLabel = eo.optString("repLabel", "8-12"),
                            previousHint = eo.optString("hint", ""),
                            sets = sets
                        )
                    )
                }
            }
            val elapsed = ((System.currentTimeMillis() - started) / 1000L).toInt().coerceAtLeast(0)
            val restored = ActiveWorkoutState(
                templateId = root.optString("templateId").takeIf { it.isNotBlank() },
                routineName = root.optString("routineName", "Sesi Latihan"),
                startedAtMs = started,
                elapsedSeconds = elapsed,
                defaultRestSeconds = root.optInt("defaultRest", 90),
                exercises = exList
            )
            local.value = local.value.copy(activeWorkout = restored)
            ensureWorkoutTickerRunning()
        }
    }

    private fun buildExerciseDraft(
        name: String,
        targetSets: Int,
        targetReps: String,
        historicalSets: List<WorkoutSetEntity>
    ): ActiveExerciseDraft {
        val matching = historicalSets.filter { it.exerciseName.equals(name, ignoreCase = true) }
        val lastSet = matching.lastOrNull()
        val bestWeight = matching.maxOfOrNull { it.weightKg }

        val hint = if (lastSet != null && bestWeight != null) {
            "Terakhir: ${formatKg(lastSet.weightKg)} kg × ${lastSet.reps} · PR: ${formatKg(bestWeight)} kg"
        } else {
            "Belum ada riwayat beban"
        }

        val defaultW = lastSet?.weightKg?.let { formatKg(it) } ?: ""
        val defaultR = lastSet?.reps?.toString()
            ?: targetReps.substringBefore('-').filter { it.isDigit() }.ifEmpty { "10" }

        val sets = (1..targetSets.coerceAtLeast(1)).map { idx ->
            ActiveSetDraft(
                setNumber = idx,
                weightText = defaultW,
                repsText = defaultR,
                isDone = false
            )
        }
        return ActiveExerciseDraft(
            name = name,
            targetRepsLabel = targetReps,
            previousHint = hint,
            sets = sets
        )
    }

    private fun ensureWorkoutTickerRunning() {
        workoutTickerJob?.cancel()
        workoutTickerJob = viewModelScope.launch {
            while (true) {
                delay(1_000L)
                val active = local.value.activeWorkout ?: break
                val prevRest = active.restSecondsRemaining
                val nextRest = (prevRest - 1).coerceAtLeast(0)
                if (prevRest == 1 && nextRest == 0) {
                    vibrateRestFinished()
                    GymRestTimerNotifier.showRestFinishedAlert(appContext, active.routineName)
                }
                local.value = local.value.copy(
                    activeWorkout = active.copy(
                        elapsedSeconds = active.elapsedSeconds + 1,
                        restSecondsRemaining = nextRest
                    )
                )
            }
        }
    }

    private fun vibrateRestFinished() {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 350, 150, 450), -1))
        }
    }

    companion object {
        fun formatKg(value: Double): String {
            return if (value % 1.0 == 0.0) {
                value.toInt().toString()
            } else {
                String.format(java.util.Locale.US, "%.1f", value)
            }
        }
    }

    class Factory(private val app: LifeOsApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GymViewModel(app.gymRepository, app.preferences, app.applicationContext) as T
        }
    }
}
