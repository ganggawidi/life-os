package com.personal.lifeos.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale

enum class ExerciseVisualCategory(
    val muscleGroup: String,
    val formCues: List<String>
) {
    BENCH_PRESS(
        muscleGroup = "Dada (Pectoralis) & Trisep",
        formCues = listOf(
            "Tarik belikat ke belakang & rapatkan ke bangku sebelum mengangkat beban.",
            "Turunkan beban terkontrol ke garis tengah dada, siku membentuk sudut ~45°.",
            "Dorong naik lurus sambil menghembuskan napas tanpa mengangkat pinggul."
        )
    ),
    PUSHUP(
        muscleGroup = "Dada, Bahu Depan & Trisep",
        formCues = listOf(
            "Jaga tubuh lurus dari kepala hingga tumit (kencangkan otot perut).",
            "Turunkan dada mendekati lantai dengan siku mengarah 45° ke belakang.",
            "Dorong kembali hingga lengan lurus penuh secara terkontrol."
        )
    ),
    PULLUP_PULLDOWN(
        muscleGroup = "Punggung Lebar (Lats) & Bisep",
        formCues = listOf(
            "Mulai tarikan dengan menurunkan bahu/belikat (depress scapula).",
            "Arahkan siku turun ke arah pinggang, bukan menarik hanya dengan lengan.",
            "Tahan sejenak di puncak lalu lepaskan pelan hingga lengan lurus."
        )
    ),
    ROW(
        muscleGroup = "Punggung Tengah, Lats & Bahu Belakang",
        formCues = listOf(
            "Jaga punggung tetap netral/lurus, jangan membungkuk saat menarik beban.",
            "Tarik beban ke arah perut bawah/rusuk sambil merapatkan tulang belikat.",
            "Turunkan beban perlahan untuk merasakan peregangan otot punggung."
        )
    ),
    SHOULDER_PRESS(
        muscleGroup = "Bahu (Deltoid) & Trisep",
        formCues = listOf(
            "Kencangkan perut & bokong agar punggung bawah tidak melengkung berlebihan.",
            "Dorong beban vertikal tepat di atas kepala hingga lengan lurus.",
            "Turunkan terkontrol sampai sejajar dagu/telinga."
        )
    ),
    LATERAL_RAISE(
        muscleGroup = "Bahu Samping (Lateral Deltoid)",
        formCues = listOf(
            "Tekuk sedikit siku (~15°) dan angkat beban ke samping sejajar bahu.",
            "Hindari mengayun pinggang atau mengangkat bahu ke arah telinga.",
            "Turunkan pelan selama 2–3 detik untuk tegangan maksimal."
        )
    ),
    BICEP_CURL(
        muscleGroup = "Bisep (Lengan Depan)",
        formCues = listOf(
            "Kunci posisi siku tetap di sisi tubuh, jangan maju-mundur.",
            "Angkat beban dengan kontraksi penuh di puncak lalu turunkan perlahan.",
            "Hindari mengayun punggung untuk membantu angkatan."
        )
    ),
    TRICEP_EXT(
        muscleGroup = "Trisep (Lengan Belakang)",
        formCues = listOf(
            "Jaga lengan atas tetap diam/stabil sepanjang gerakan.",
            "Luruskan siku penuh di akhir gerakan untuk mengunci kontraksi trisep.",
            "Kembalikan beban perlahan tanpa kehilangan kontrol."
        )
    ),
    SQUAT(
        muscleGroup = "Paha Depan (Quads), Bokong & Core",
        formCues = listOf(
            "Buka kaki selebar bahu, jari kaki sedikit mengarah keluar.",
            "Turunkan pinggul ke belakang & bawah sambil menjaga dada tetap tegak.",
            "Dorong lantai dengan seluruh telapak kaki saat berdiri kembali."
        )
    ),
    DEADLIFT(
        muscleGroup = "Paha Belakang (Hamstring), Glutes & Punggung Bawah",
        formCues = listOf(
            "Jaga barbel/dumbbell tetap dekat menempel ke tulang kering & paha.",
            "Dorong pinggul ke belakang (hip hinge) dengan punggung lurus sempurna.",
            "Berdiri tegak dengan mengencangkan bokong di puncak, jangan hyperextend."
        )
    ),
    LUNGE_LEG(
        muscleGroup = "Paha Depan, Glutes & Keseimbangan",
        formCues = listOf(
            "Ambil langkah stabil dan turunkan lutut belakang mendekati lantai.",
            "Pastikan lutut depan sejajar dengan arah jari kaki (tidak roboh ke dalam).",
            "Dorong naik menggunakan tumit kaki depan."
        )
    ),
    CORE_PLANK(
        muscleGroup = "Otot Perut (Abs) & Stabilisator Core",
        formCues = listOf(
            "Kencangkan perut seolah menahan pukulan ringan, jangan biarkan pinggul turun.",
            "Atur napas teratur sepanjang durasi atau tiap repetisi.",
            "Jaga leher tetap netral sejajar tulang belakang."
        )
    ),
    CARDIO_RUN(
        muscleGroup = "Kardio, Jantung & Stamina",
        formCues = listOf(
            "Pertahankan postur tegak rileks dengan ayunan lengan seirama.",
            "Atur ritme napas konsisten sesuai zona detak jantung target.",
            "Lakukan pemanasan 5 menit & pendinginan di akhir sesi."
        )
    ),
    GENERAL_DUMBBELL(
        muscleGroup = "Kebugaran & Kekuatan Umum",
        formCues = listOf(
            "Gunakan beban yang memungkinkan teknik rapi di seluruh repetisi.",
            "Kontrol tempo turun (eksentrik) ~2 detik dan buang napas saat mendorong/menarik.",
            "Jaga stabilitas core & punggung tetap netral."
        )
    )
}

object ExerciseVisualMatcher {
    fun resolve(exerciseName: String): ExerciseVisualCategory {
        val n = exerciseName.trim().lowercase(Locale.ROOT)
        return when {
            listOf("bench", "chest press", "incline press", "decline press", "chest fly", "pec deck", "dumbbell fly", "cable fly").any { n.contains(it) } ->
                ExerciseVisualCategory.BENCH_PRESS
            listOf("push up", "push-up", "pushup", "dip").any { n.contains(it) } ->
                ExerciseVisualCategory.PUSHUP
            listOf("pull up", "pull-up", "pullup", "chin up", "chin-up", "pulldown", "lat pull").any { n.contains(it) } ->
                ExerciseVisualCategory.PULLUP_PULLDOWN
            listOf("row", "face pull", "pullover", "back ext").any { n.contains(it) } ->
                ExerciseVisualCategory.ROW
            listOf("overhead press", "shoulder press", "military press", "arnold", "ohp").any { n.contains(it) } ->
                ExerciseVisualCategory.SHOULDER_PRESS
            listOf("lateral raise", "front raise", "rear delt", "shrug", "upright").any { n.contains(it) } ->
                ExerciseVisualCategory.LATERAL_RAISE
            listOf("curl", "bicep", "hammer").any { n.contains(it) } ->
                ExerciseVisualCategory.BICEP_CURL
            listOf("tricep", "pushdown", "skullcrusher", "skull crusher", "kickback", "overhead ext").any { n.contains(it) } ->
                ExerciseVisualCategory.TRICEP_EXT
            listOf("squat", "leg press", "hack").any { n.contains(it) } ->
                ExerciseVisualCategory.SQUAT
            listOf("deadlift", "rdl", "romanian", "hip thrust", "good morning", "kettlebell swing").any { n.contains(it) } ->
                ExerciseVisualCategory.DEADLIFT
            listOf("lunge", "split", "step up", "step-up", "leg ext", "leg curl", "calf").any { n.contains(it) } ->
                ExerciseVisualCategory.LUNGE_LEG
            listOf("plank", "crunch", "sit up", "sit-up", "leg raise", "ab ", "abs", "core", "russian twist", "mountain climber", "hanging knee").any { n.contains(it) } ->
                ExerciseVisualCategory.CORE_PLANK
            listOf("run", "lari", "treadmill", "cardio", "kardio", "jog", "bike", "cycling", "sepeda", "jump rope", "skipping", "hiit", "walk", "jalan", "elliptical").any { n.contains(it) } ->
                ExerciseVisualCategory.CARDIO_RUN
            else -> ExerciseVisualCategory.GENERAL_DUMBBELL
        }
    }
}

@Composable
fun ExerciseIllustrationThumbnail(
    exerciseName: String,
    size: Dp = 56.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val category = ExerciseVisualMatcher.resolve(exerciseName)
    val figureColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val accentColor = Color(0xFF059669)

    Surface(
        modifier = modifier
            .size(size)
            .let { m -> if (onClick != null) m.clickable(onClick = onClick) else m },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawExercisePose(
                    category = category,
                    figureColor = figureColor,
                    equipmentColor = mutedColor,
                    accentColor = accentColor
                )
            }
        }
    }
}

@Composable
fun ExerciseGuideDialog(
    exerciseName: String,
    coachingCue: String = "",
    onDismiss: () -> Unit
) {
    val category = ExerciseVisualMatcher.resolve(exerciseName)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(exerciseName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Target: ${category.muscleGroup}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF059669)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExerciseIllustrationThumbnail(
                    exerciseName = exerciseName,
                    size = 156.dp
                )
                if (coachingCue.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Catatan AI: $coachingCue",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Panduan Bentuk Gerakan:",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    category.formCues.forEachIndexed { i, cue ->
                        Text(
                            text = "${i + 1}. $cue",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        }
    )
}

private fun DrawScope.drawExercisePose(
    category: ExerciseVisualCategory,
    figureColor: Color,
    equipmentColor: Color,
    accentColor: Color
) {
    val w = size.width
    val h = size.height
    val strokeW = (w * 0.085f).coerceIn(2.2f, 9f)
    val thinW = (w * 0.055f).coerceIn(1.5f, 6f)
    val headR = w * 0.095f

    fun p(x: Float, y: Float) = Offset(w * x, h * y)
    fun limb(a: Offset, b: Offset, c: Color = figureColor, sw: Float = strokeW) {
        drawLine(color = c, start = a, end = b, strokeWidth = sw, cap = StrokeCap.Round)
    }

    when (category) {
        ExerciseVisualCategory.BENCH_PRESS -> {
            // Bench
            limb(p(0.14f, 0.72f), p(0.84f, 0.72f), equipmentColor, thinW)
            limb(p(0.24f, 0.72f), p(0.24f, 0.88f), equipmentColor, thinW)
            limb(p(0.74f, 0.72f), p(0.74f, 0.88f), equipmentColor, thinW)
            // Lying figure
            drawCircle(figureColor, headR, p(0.24f, 0.58f))
            limb(p(0.32f, 0.62f), p(0.66f, 0.62f), accentColor) // Chest/torso
            limb(p(0.66f, 0.62f), p(0.80f, 0.66f))
            limb(p(0.80f, 0.66f), p(0.84f, 0.88f))
            // Arms pressing barbell upward
            limb(p(0.44f, 0.62f), p(0.44f, 0.30f))
            // Barbell
            limb(p(0.20f, 0.28f), p(0.68f, 0.28f), accentColor, thinW)
            drawCircle(accentColor, headR * 0.75f, p(0.20f, 0.28f))
            drawCircle(accentColor, headR * 0.75f, p(0.68f, 0.28f))
        }

        ExerciseVisualCategory.PUSHUP -> {
            // Floor
            limb(p(0.10f, 0.84f), p(0.90f, 0.84f), equipmentColor, thinW * 0.8f)
            // Angled body
            drawCircle(figureColor, headR, p(0.22f, 0.42f))
            limb(p(0.29f, 0.48f), p(0.58f, 0.62f), accentColor)
            limb(p(0.58f, 0.62f), p(0.84f, 0.80f))
            // Supporting arm
            limb(p(0.34f, 0.51f), p(0.30f, 0.82f))
        }

        ExerciseVisualCategory.PULLUP_PULLDOWN -> {
            // Overhead bar
            limb(p(0.14f, 0.16f), p(0.86f, 0.16f), equipmentColor, thinW)
            // Arms gripping bar
            limb(p(0.28f, 0.16f), p(0.36f, 0.38f))
            limb(p(0.72f, 0.16f), p(0.64f, 0.38f))
            limb(p(0.36f, 0.38f), p(0.50f, 0.42f), accentColor)
            limb(p(0.64f, 0.38f), p(0.50f, 0.42f), accentColor)
            // Head & torso & legs
            drawCircle(figureColor, headR, p(0.50f, 0.28f))
            limb(p(0.50f, 0.40f), p(0.50f, 0.66f), accentColor)
            limb(p(0.50f, 0.66f), p(0.42f, 0.86f))
            limb(p(0.50f, 0.66f), p(0.58f, 0.86f))
        }

        ExerciseVisualCategory.ROW -> {
            // Hinged torso rowing barbell
            drawCircle(figureColor, headR, p(0.30f, 0.30f))
            limb(p(0.36f, 0.36f), p(0.64f, 0.54f), accentColor) // Back highlighted
            // Legs
            limb(p(0.64f, 0.54f), p(0.58f, 0.72f))
            limb(p(0.58f, 0.72f), p(0.62f, 0.88f))
            limb(p(0.64f, 0.54f), p(0.74f, 0.88f))
            // Pulling arm + weight
            limb(p(0.44f, 0.42f), p(0.42f, 0.66f))
            drawCircle(accentColor, headR * 0.9f, p(0.42f, 0.70f))
        }

        ExerciseVisualCategory.SHOULDER_PRESS -> {
            drawCircle(figureColor, headR, p(0.50f, 0.36f))
            limb(p(0.50f, 0.46f), p(0.50f, 0.70f))
            limb(p(0.50f, 0.70f), p(0.40f, 0.90f))
            limb(p(0.50f, 0.70f), p(0.60f, 0.90f))
            // Arms pressing overhead
            limb(p(0.36f, 0.48f), p(0.28f, 0.36f), accentColor)
            limb(p(0.28f, 0.36f), p(0.30f, 0.18f), accentColor)
            limb(p(0.64f, 0.48f), p(0.72f, 0.36f), accentColor)
            limb(p(0.72f, 0.36f), p(0.70f, 0.18f), accentColor)
            limb(p(0.36f, 0.48f), p(0.64f, 0.48f), accentColor)
            // Barbell overhead
            limb(p(0.18f, 0.18f), p(0.82f, 0.18f), equipmentColor, thinW)
        }

        ExerciseVisualCategory.LATERAL_RAISE -> {
            drawCircle(figureColor, headR, p(0.50f, 0.24f))
            limb(p(0.50f, 0.34f), p(0.50f, 0.64f))
            limb(p(0.50f, 0.64f), p(0.40f, 0.88f))
            limb(p(0.50f, 0.64f), p(0.60f, 0.88f))
            // Arms raised sideways in T-shape
            limb(p(0.50f, 0.40f), p(0.18f, 0.38f), accentColor)
            limb(p(0.50f, 0.40f), p(0.82f, 0.38f), accentColor)
            drawCircle(accentColor, headR * 0.55f, p(0.16f, 0.38f))
            drawCircle(accentColor, headR * 0.55f, p(0.84f, 0.38f))
        }

        ExerciseVisualCategory.BICEP_CURL -> {
            drawCircle(figureColor, headR, p(0.48f, 0.22f))
            limb(p(0.48f, 0.32f), p(0.48f, 0.64f))
            limb(p(0.48f, 0.64f), p(0.42f, 0.88f))
            limb(p(0.48f, 0.64f), p(0.56f, 0.88f))
            // Curling arm
            limb(p(0.48f, 0.38f), p(0.46f, 0.56f), accentColor)
            limb(p(0.46f, 0.56f), p(0.66f, 0.44f), accentColor)
            drawCircle(accentColor, headR * 0.65f, p(0.68f, 0.42f))
        }

        ExerciseVisualCategory.TRICEP_EXT -> {
            // Cable/anchor at top right
            limb(p(0.76f, 0.14f), p(0.66f, 0.54f), equipmentColor, thinW * 0.7f)
            drawCircle(figureColor, headR, p(0.42f, 0.24f))
            limb(p(0.42f, 0.34f), p(0.44f, 0.64f))
            limb(p(0.44f, 0.64f), p(0.38f, 0.88f))
            limb(p(0.44f, 0.64f), p(0.54f, 0.88f))
            // Pushing down tricep arm
            limb(p(0.44f, 0.40f), p(0.50f, 0.54f), accentColor)
            limb(p(0.50f, 0.54f), p(0.66f, 0.60f), accentColor)
        }

        ExerciseVisualCategory.SQUAT -> {
            // Barbell across shoulders
            limb(p(0.24f, 0.32f), p(0.76f, 0.32f), equipmentColor, thinW)
            drawCircle(figureColor, headR, p(0.46f, 0.24f))
            limb(p(0.46f, 0.34f), p(0.60f, 0.58f)) // Angled torso
            // Bent squatting legs highlighted
            limb(p(0.60f, 0.58f), p(0.36f, 0.64f), accentColor)
            limb(p(0.36f, 0.64f), p(0.44f, 0.88f), accentColor)
            limb(p(0.60f, 0.58f), p(0.46f, 0.68f), accentColor)
            limb(p(0.46f, 0.68f), p(0.58f, 0.88f), accentColor)
        }

        ExerciseVisualCategory.DEADLIFT -> {
            drawCircle(figureColor, headR, p(0.32f, 0.30f))
            limb(p(0.38f, 0.36f), p(0.64f, 0.54f), accentColor) // Posterior chain
            limb(p(0.64f, 0.54f), p(0.56f, 0.72f), accentColor)
            limb(p(0.56f, 0.72f), p(0.62f, 0.88f))
            // Straight arms gripping floor barbell
            limb(p(0.42f, 0.40f), p(0.42f, 0.78f))
            drawCircle(accentColor, headR * 1.15f, p(0.42f, 0.78f), style = Stroke(width = thinW))
            drawCircle(accentColor, headR * 0.4f, p(0.42f, 0.78f))
        }

        ExerciseVisualCategory.LUNGE_LEG -> {
            drawCircle(figureColor, headR, p(0.50f, 0.22f))
            limb(p(0.50f, 0.32f), p(0.50f, 0.58f))
            // Front bent leg
            limb(p(0.50f, 0.58f), p(0.30f, 0.64f), accentColor)
            limb(p(0.30f, 0.64f), p(0.30f, 0.88f), accentColor)
            // Back trailing lunge leg
            limb(p(0.50f, 0.58f), p(0.68f, 0.76f), accentColor)
            limb(p(0.68f, 0.76f), p(0.84f, 0.86f))
        }

        ExerciseVisualCategory.CORE_PLANK -> {
            // Floor
            limb(p(0.10f, 0.80f), p(0.90f, 0.80f), equipmentColor, thinW * 0.8f)
            // Straight plank body
            drawCircle(figureColor, headR, p(0.20f, 0.54f))
            limb(p(0.28f, 0.58f), p(0.60f, 0.60f), accentColor) // Highlighted core
            limb(p(0.60f, 0.60f), p(0.86f, 0.76f))
            // Forearm support
            limb(p(0.32f, 0.60f), p(0.30f, 0.76f))
            limb(p(0.30f, 0.76f), p(0.18f, 0.76f))
        }

        ExerciseVisualCategory.CARDIO_RUN -> {
            drawCircle(figureColor, headR, p(0.58f, 0.22f))
            limb(p(0.56f, 0.32f), p(0.46f, 0.56f))
            // Dynamic arms
            limb(p(0.54f, 0.38f), p(0.72f, 0.46f), accentColor)
            limb(p(0.54f, 0.38f), p(0.36f, 0.48f))
            // Running legs
            limb(p(0.46f, 0.56f), p(0.66f, 0.68f), accentColor)
            limb(p(0.66f, 0.68f), p(0.58f, 0.88f), accentColor)
            limb(p(0.46f, 0.56f), p(0.30f, 0.72f))
            limb(p(0.30f, 0.72f), p(0.20f, 0.84f))
            // Motion lines
            val dashPath = Path().apply {
                moveTo(w * 0.14f, h * 0.34f)
                lineTo(w * 0.28f, h * 0.34f)
                moveTo(w * 0.10f, h * 0.46f)
                lineTo(w * 0.24f, h * 0.46f)
            }
            drawPath(dashPath, accentColor, style = Stroke(width = thinW * 0.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        ExerciseVisualCategory.GENERAL_DUMBBELL -> {
            drawCircle(figureColor, headR, p(0.50f, 0.22f))
            limb(p(0.50f, 0.32f), p(0.50f, 0.64f))
            limb(p(0.50f, 0.64f), p(0.40f, 0.88f))
            limb(p(0.50f, 0.64f), p(0.60f, 0.88f))
            // Arms holding dumbbells
            limb(p(0.50f, 0.38f), p(0.30f, 0.52f), accentColor)
            limb(p(0.50f, 0.38f), p(0.70f, 0.52f), accentColor)
            drawCircle(accentColor, headR * 0.6f, p(0.28f, 0.54f))
            drawCircle(accentColor, headR * 0.6f, p(0.72f, 0.54f))
        }
    }
}
