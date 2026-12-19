package com.personal.lifeos.ai

import com.personal.lifeos.data.local.BodyMetricEntity
import com.personal.lifeos.data.local.DailyHealthSummaryEntity
import com.personal.lifeos.data.local.WorkoutSessionEntity
import com.personal.lifeos.data.local.WorkoutSetEntity
import com.personal.lifeos.ui.util.Formatters
import kotlin.random.Random

object DynamicWorkoutCoach {

    private data class PoolExercise(
        val name: String,
        val pattern: String,
        val equipment: String, // GYM, DUMBBELL, BODYWEIGHT
        val baseSets: Int,
        val reps: String,
        val cue: String
    )

    private val EXERCISE_BANK = listOf(
        // PUSH
        PoolExercise("Barbell Bench Press", "PUSH_CHEST", "GYM", 3, "6-10", "Turunkan bar terkontrol ke dada bawah, jaga belikat rapat"),
        PoolExercise("Incline Dumbbell Press", "PUSH_CHEST", "DUMBBELL", 3, "8-12", "Sudut bangku 30 derajat untuk fokus dada atas"),
        PoolExercise("Flat Dumbbell Bench Press", "PUSH_CHEST", "DUMBBELL", 3, "8-12", "Rentang gerak penuh, dorong tanpa membenturkan dumbbell"),
        PoolExercise("Machine Chest Press", "PUSH_CHEST", "GYM", 3, "10-12", "Tahan 1 detik di kontraksi puncak"),
        PoolExercise("Cable Chest Fly", "PUSH_FLY", "GYM", 3, "12-15", "Siku sedikit menekuk, rasakan regangan dada"),
        PoolExercise("Push-Up Tempo Terkontrol", "PUSH_CHEST", "BODYWEIGHT", 4, "12-20", "Turun 2 detik, badan lurus dari bahu ke tumit"),
        PoolExercise("Decline / Pike Push-Up", "PUSH_SHOULDER", "BODYWEIGHT", 3, "10-15", "Fokus dada atas dan bahu depan"),
        PoolExercise("Seated Dumbbell Shoulder Press", "PUSH_SHOULDER", "DUMBBELL", 3, "8-10", "Jangan kunci siku penuh di atas"),
        PoolExercise("Overhead Barbell Press", "PUSH_SHOULDER", "GYM", 3, "6-10", "Kencangkan core dan glutes saat mendorong"),
        PoolExercise("Dumbbell Lateral Raise", "PUSH_SIDE_DELT", "DUMBBELL", 3, "12-15", "Angkat siku sejajar bahu tanpa ayunan pinggang"),
        PoolExercise("Cable Lateral Raise", "PUSH_SIDE_DELT", "GYM", 3, "12-15", "Tegangan konstan sepanjang gerakan"),
        PoolExercise("Tricep Rope Pushdown", "PUSH_TRICEP", "GYM", 3, "12-15", "Kunci siku di samping rusuk, buka tali di bawah"),
        PoolExercise("Overhead Dumbbell Tricep Extension", "PUSH_TRICEP", "DUMBBELL", 3, "10-12", "Regangkan long-head tricep secara penuh"),
        PoolExercise("Diamond / Bench Dips", "PUSH_TRICEP", "BODYWEIGHT", 3, "12-15", "Jaga bahu tetap turun menjauhi telinga"),

        // PULL
        PoolExercise("Wide-Grip Lat Pulldown", "PULL_VERTICAL", "GYM", 3, "8-12", "Tarik siku ke arah pinggang, busungkan dada"),
        PoolExercise("Neutral-Grip Pull-Up / Assisted", "PULL_VERTICAL", "BODYWEIGHT", 3, "6-12", "Mulai tarikan dengan menurunkan belikat"),
        PoolExercise("Seated Cable Row", "PULL_HORIZONTAL", "GYM", 3, "10-12", "Jepit belikat 1 detik di akhir tarikan"),
        PoolExercise("One-Arm Dumbbell Row", "PULL_HORIZONTAL", "DUMBBELL", 3, "10-12", "Tarik dumbbell mengarah ke saku celana"),
        PoolExercise("Chest-Supported Dumbbell Row", "PULL_HORIZONTAL", "DUMBBELL", 3, "10-12", "Eliminasi momentum punggung bawah"),
        PoolExercise("Inverted Bodyweight Row", "PULL_HORIZONTAL", "BODYWEIGHT", 3, "10-15", "Tarik dada menyentuh palang dengan tubuh lurus"),
        PoolExercise("Cable Face Pull", "PULL_REAR_DELT", "GYM", 3, "12-15", "Tarik ke arah dahi sambil rotasi eksternal bahu"),
        PoolExercise("Rear Delt Dumbbell Fly", "PULL_REAR_DELT", "DUMBBELL", 3, "12-15", "Fokus bahu belakang dan postur"),
        PoolExercise("Incline Dumbbell Curl", "PULL_BICEP", "DUMBBELL", 3, "10-12", "Siku tetap di belakang badan untuk stretch maksimal"),
        PoolExercise("Hammer Curl", "PULL_BICEP", "DUMBBELL", 3, "10-12", "Genggaman netral untuk brachialis & lengan bawah"),
        PoolExercise("EZ-Bar Bicep Curl", "PULL_BICEP", "GYM", 3, "8-12", "Hindari mengayun punggung"),

        // LEGS & CORE
        PoolExercise("Barbell Back Squat", "LEGS_QUAD", "GYM", 3, "6-10", "Lutut searah ujung kaki, turun minimal sejajar paha"),
        PoolExercise("Leg Press", "LEGS_QUAD", "GYM", 3, "10-12", "Jangan mengunci lutut di puncak dorongan"),
        PoolExercise("Goblet Squat", "LEGS_QUAD", "DUMBBELL", 3, "10-12", "Pegang dumbbell rapat di dada, dada tetap tegak"),
        PoolExercise("Bulgarian Split Squat", "LEGS_UNILATERAL", "DUMBBELL", 3, "8-10", "Condongkan badan sedikit ke depan untuk glutes & quad"),
        PoolExercise("Bodyweight Split Squat Tempo", "LEGS_QUAD", "BODYWEIGHT", 3, "12-15", "Turun perlahan 3 detik tiap repetisi"),
        PoolExercise("Romanian Deadlift (Barbell)", "LEGS_HAMSTRING", "GYM", 3, "8-10", "Dorong pinggul ke belakang, punggung netral"),
        PoolExercise("Dumbbell Romanian Deadlift", "LEGS_HAMSTRING", "DUMBBELL", 3, "10-12", "Rasakan tarikan hamstring, bar/dumbbell dekat tulang kering"),
        PoolExercise("Single-Leg Glute Bridge", "LEGS_HAMSTRING", "BODYWEIGHT", 3, "12-15", "Tahan kontraksi glutes 1 detik di atas"),
        PoolExercise("Seated / Lying Leg Curl", "LEGS_HAMSTRING", "GYM", 3, "10-15", "Kontrol fase negatif 2 detik"),
        PoolExercise("Standing Calf Raise", "LEGS_CALF", "DUMBBELL", 3, "15-20", "Jeda 1 detik di regangan bawah dan puncak atas"),
        PoolExercise("Hanging Leg Raise / Plank", "CORE", "BODYWEIGHT", 3, "12-15", "Kunci panggul agar punggung bawah tidak melengkung")
    )

    fun buildAthleteContext(
        recentSessions: List<WorkoutSessionEntity>,
        allSets: List<WorkoutSetEntity>,
        todayHealth: DailyHealthSummaryEntity?,
        latestBody: BodyMetricEntity?
    ): String {
        val sb = StringBuilder()
        if (todayHealth != null) {
            sb.appendLine("- Data Huawei Health Hari Ini: Langkah ${todayHealth.steps}, Kalori ${todayHealth.caloriesKcal} kkal, Tidur ${todayHealth.sleepMinutes / 60}j ${todayHealth.sleepMinutes % 60}m (Skor ${todayHealth.sleepScore}), Resting HR ${todayHealth.restingHrBpm} bpm, SpO2 ${todayHealth.spo2Percent}%, Stres ${todayHealth.stressScore}.")
        }
        if (latestBody != null) {
            sb.appendLine("- Berat badan terkini: ${latestBody.weightKg} kg.")
        }
        if (recentSessions.isNotEmpty()) {
            sb.appendLine("- 4 Sesi Latihan Terakhir:")
            recentSessions.take(4).forEach { s ->
                sb.appendLine("  * ${Formatters.dateTime(s.performedAtEpochMs)}: ${s.routineName} (${s.durationMinutes} mnt, Vol ${s.totalVolumeKg.toInt()} kg)")
            }
        }
        val bestByEx = allSets.groupBy { it.exerciseName }
            .entries
            .take(12)
            .map { (name, list) ->
                val last = list.last()
                "$name (terakhir ${last.weightKg} kg x ${last.reps})"
            }
        if (bestByEx.isNotEmpty()) {
            sb.appendLine("- Acuan Beban Terakhir: ${bestByEx.joinToString(", ")}")
        }
        return sb.toString().trim()
    }

    /**
     * Generator dinamis lokal cerdas (0 ms / offline fallback) berbasis rotasi sesi, recovery Huawei Health, & progressive overload.
     */
    fun buildLocalSmartPlan(
        requestedFocus: String,
        durationMinutes: Int,
        equipment: String,
        conditionNote: String,
        recentSessions: List<WorkoutSessionEntity>,
        allSets: List<WorkoutSetEntity>,
        todayHealth: DailyHealthSummaryEntity?
    ): DynamicWorkoutPlan {
        val lowRecovery = (todayHealth?.sleepMinutes in 1..330) ||
            ((todayHealth?.stressScore ?: 0) >= 70) ||
            conditionNote.contains("pegal", ignoreCase = true) ||
            conditionNote.contains("lelah", ignoreCase = true) ||
            conditionNote.contains("capek", ignoreCase = true)

        val resolvedFocus = if (requestedFocus.startsWith("Auto", ignoreCase = true)) {
            val lastRoutine = recentSessions.firstOrNull()?.routineName?.lowercase().orEmpty()
            when {
                lastRoutine.contains("push") || lastRoutine.contains("dada") -> "Pull (Punggung & Bicep)"
                lastRoutine.contains("pull") || lastRoutine.contains("punggung") -> "Legs & Core"
                lastRoutine.contains("leg") || lastRoutine.contains("kaki") -> "Upper Body"
                else -> "Push (Dada, Bahu & Tricep)"
            }
        } else requestedFocus

        val equipFilter: (PoolExercise) -> Boolean = when {
            equipment.contains("Bodyweight", ignoreCase = true) -> { ex -> ex.equipment == "BODYWEIGHT" }
            equipment.contains("Dumbbell", ignoreCase = true) -> { ex -> ex.equipment == "DUMBBELL" || ex.equipment == "BODYWEIGHT" }
            else -> { _ -> true }
        }

        val focusLower = resolvedFocus.lowercase()
        val matchingPool = EXERCISE_BANK.filter(equipFilter).filter { ex ->
            when {
                focusLower.contains("push") -> ex.pattern.startsWith("PUSH")
                focusLower.contains("pull") -> ex.pattern.startsWith("PULL")
                focusLower.contains("leg") || focusLower.contains("lower") -> ex.pattern.startsWith("LEGS") || ex.pattern == "CORE"
                focusLower.contains("upper") -> ex.pattern.startsWith("PUSH") || ex.pattern.startsWith("PULL")
                else -> true
            }
        }.ifEmpty { EXERCISE_BANK.filter(equipFilter) }

        val targetCount = when {
            durationMinutes <= 30 -> 4
            durationMinutes <= 45 -> 5
            else -> 6
        }

        // Kelompokkan per pola gerakan lalu ambil variasi secara dinamis agar tidak monoton
        val picked = matchingPool
            .groupBy { it.pattern }
            .values
            .map { group -> group[Random.nextInt(group.size)] }
            .shuffled()
            .take(targetCount)

        val dynamicExercises = picked.map { item ->
            val hist = allSets.filter { it.exerciseName.equals(item.name, ignoreCase = true) }
            val lastWeight = hist.lastOrNull()?.weightKg ?: 0.0
            val nextWeight = when {
                item.equipment == "BODYWEIGHT" || lastWeight <= 0.0 -> 0.0
                lowRecovery -> ((lastWeight * 0.9) * 2.0).toInt() / 2.0
                else -> lastWeight + 2.5
            }
            val setsCount = if (lowRecovery) (item.baseSets - 1).coerceAtLeast(2) else item.baseSets
            DynamicExercisePlan(
                name = item.name,
                sets = setsCount,
                targetReps = item.reps,
                recommendedWeightKg = nextWeight,
                restSeconds = if (lowRecovery) 105 else 90,
                coachingCue = item.cue
            )
        }

        val recoverySummary = if (lowRecovery) {
            "Volume disesuaikan lebih ringan (auto-deload) mengikuti sinyal recovery/kondisi fisik Anda hari ini."
        } else {
            "Rotasi gerakan segar dengan target Progressive Overload (+2.5 kg pada gerakan berbeban)."
        }

        return DynamicWorkoutPlan(
            routineTitle = "Sesi Dinamis: $resolvedFocus",
            coachSummary = recoverySummary,
            estimatedMinutes = durationMinutes,
            defaultRestSeconds = if (lowRecovery) 105 else 90,
            exercises = dynamicExercises,
            isAiGenerated = false
        )
    }

    fun swapSingleExercise(currentName: String, equipment: String, existingNames: Set<String>): DynamicExercisePlan? {
        val current = EXERCISE_BANK.firstOrNull { it.name.equals(currentName, ignoreCase = true) }
        val equipAllowed: (PoolExercise) -> Boolean = when {
            equipment.contains("Bodyweight", ignoreCase = true) -> { ex -> ex.equipment == "BODYWEIGHT" }
            equipment.contains("Dumbbell", ignoreCase = true) -> { ex -> ex.equipment == "DUMBBELL" || ex.equipment == "BODYWEIGHT" }
            else -> { _ -> true }
        }
        val candidates = EXERCISE_BANK.filter(equipAllowed).filter {
            it.name !in existingNames && (current == null || it.pattern.take(4) == current.pattern.take(4))
        }.ifEmpty {
            EXERCISE_BANK.filter(equipAllowed).filter { it.name != currentName }
        }
        val chosen = candidates.randomOrNull() ?: return null
        return DynamicExercisePlan(
            name = chosen.name,
            sets = chosen.baseSets,
            targetReps = chosen.reps,
            recommendedWeightKg = 0.0,
            restSeconds = 90,
            coachingCue = chosen.cue
        )
    }
}
