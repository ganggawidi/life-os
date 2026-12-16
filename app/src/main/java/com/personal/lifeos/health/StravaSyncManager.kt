package com.personal.lifeos.health

import android.net.Uri
import com.personal.lifeos.data.local.AppPreferences
import com.personal.lifeos.data.local.WearableActivityEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import kotlin.math.roundToInt

object StravaSyncManager {

    const val CALLBACK_HOST = "lifeos.local"
    const val REDIRECT_URI = "http://lifeos.local/strava"

    fun buildAuthorizeUrl(clientId: String): String {
        val encRedirect = URLEncoder.encode(REDIRECT_URI, "UTF-8")
        return "https://www.strava.com/oauth/mobile/authorize" +
            "?client_id=${clientId.trim()}" +
            "&redirect_uri=$encRedirect" +
            "&response_type=code" +
            "&approval_prompt=auto" +
            "&scope=read,activity:read_all"
    }

    suspend fun exchangeAuthCode(
        code: String,
        prefs: AppPreferences
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val clientId = prefs.getStravaClientId()
            val clientSecret = prefs.getStravaClientSecret()
            if (clientId.isBlank() || clientSecret.isBlank()) {
                throw IllegalStateException("Isi Client ID dan Client Secret Strava terlebih dahulu.")
            }

            val payload = "client_id=${URLEncoder.encode(clientId, "UTF-8")}" +
                "&client_secret=${URLEncoder.encode(clientSecret, "UTF-8")}" +
                "&code=${URLEncoder.encode(code, "UTF-8")}" +
                "&grant_type=authorization_code"

            val json = postForm("https://www.strava.com/oauth/token", payload)
            saveTokenResponse(json, prefs)
        }
    }

    suspend fun fetchRecentWatchActivities(
        prefs: AppPreferences,
        perPage: Int = 30
    ): Result<List<WearableActivityEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val token = getValidAccessToken(prefs)
            val url = "https://www.strava.com/api/v3/athlete/activities?per_page=$perPage"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
            }

            if (conn.responseCode !in 200..299) {
                val errBody = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                throw IllegalStateException("Strava API gagal (HTTP ${conn.responseCode}): ${errBody.take(120)}")
            }

            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONArray(raw)
            val out = mutableListOf<WearableActivityEntity>()

            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val idNum = obj.optLong("id", 0L)
                if (idNum == 0L) continue

                val name = obj.optString("name", "Olahraga Watch Fit 4").trim()
                val sportType = obj.optString("sport_type", obj.optString("type", "Workout")).trim()
                val durationSec = obj.optInt("moving_time", obj.optInt("elapsed_time", 0))
                val distanceM = obj.optDouble("distance", 0.0).takeIf { !it.isNaN() } ?: 0.0
                val startIso = obj.optString("start_date", "")
                val startMs = runCatching { Instant.parse(startIso).toEpochMilli() }
                    .getOrElse { System.currentTimeMillis() }

                val avgHr = if (obj.has("average_heartrate") && !obj.isNull("average_heartrate")) {
                    obj.optDouble("average_heartrate", 0.0).roundToInt().takeIf { it > 0 }
                } else null

                val maxHr = if (obj.has("max_heartrate") && !obj.isNull("max_heartrate")) {
                    obj.optDouble("max_heartrate", 0.0).roundToInt().takeIf { it > 0 }
                } else null

                // Strava summary memiliki kilojoules atau estimasi kalori berbasis durasi & HR
                val kj = if (obj.has("kilojoules") && !obj.isNull("kilojoules")) obj.optDouble("kilojoules", 0.0) else 0.0
                val explicitCal = obj.optDouble("calories", 0.0)
                val kcal = when {
                    explicitCal > 0.0 -> explicitCal.roundToInt()
                    kj > 0.0 -> kj.roundToInt() // konversi metabolisme mekanik ~1 kJ kerja ≈ 1 kkal terbakar
                    avgHr != null && durationSec > 0 -> ((durationSec / 60.0) * (avgHr * 0.065)).roundToInt()
                    else -> ((durationSec / 60.0) * 6.0).roundToInt()
                }

                out.add(
                    WearableActivityEntity(
                        id = "strava_$idNum",
                        title = translateSportTitle(name, sportType),
                        sportType = sportType,
                        durationSeconds = durationSec,
                        distanceMeters = distanceM,
                        caloriesKcal = kcal,
                        avgHeartRateBpm = avgHr,
                        maxHeartRateBpm = maxHr,
                        startedAtEpochMs = startMs,
                        source = "Watch Fit 4 · Strava"
                    )
                )
            }
            out
        }
    }

    fun extractCodeFromCallbackUri(uri: Uri?): String? {
        val u = uri ?: return null
        if (!u.host.equals(CALLBACK_HOST, ignoreCase = true)) return null
        return u.getQueryParameter("code")?.takeIf { it.isNotBlank() }
    }

    private fun getValidAccessToken(prefs: AppPreferences): String {
        val nowSec = System.currentTimeMillis() / 1000L
        val cachedAccess = prefs.getStravaAccessToken()
        val expiresAt = prefs.getStravaExpiresAtSec()
        if (cachedAccess.isNotBlank() && expiresAt > nowSec + 120L) {
            return cachedAccess
        }

        val clientId = prefs.getStravaClientId()
        val clientSecret = prefs.getStravaClientSecret()
        val refreshToken = prefs.getStravaRefreshToken()
        if (clientId.isBlank() || clientSecret.isBlank() || refreshToken.isBlank()) {
            throw IllegalStateException("Strava belum terhubung. Hubungkan akun Strava di tab Gym terlebih dahulu.")
        }

        val payload = "client_id=${URLEncoder.encode(clientId, "UTF-8")}" +
            "&client_secret=${URLEncoder.encode(clientSecret, "UTF-8")}" +
            "&grant_type=refresh_token" +
            "&refresh_token=${URLEncoder.encode(refreshToken, "UTF-8")}"

        val json = postForm("https://www.strava.com/oauth/token", payload)
        saveTokenResponse(json, prefs)
        return prefs.getStravaAccessToken()
    }

    private fun postForm(url: String, formBody: String): JSONObject {
        val bytes = formBody.toByteArray(Charsets.UTF_8)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Content-Length", bytes.size.toString())
        }
        conn.outputStream.use { it.write(bytes) }

        if (conn.responseCode !in 200..299) {
            val err = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            throw IllegalStateException("OAuth Strava gagal (${conn.responseCode}): ${err.take(140)}")
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        return JSONObject(body)
    }

    private fun saveTokenResponse(json: JSONObject, prefs: AppPreferences) {
        val access = json.optString("access_token", "")
        val refresh = json.optString("refresh_token", "")
        val expiresAt = json.optLong("expires_at", 0L)
        if (access.isBlank() || refresh.isBlank()) {
            throw IllegalStateException("Respons token Strava tidak lengkap.")
        }
        prefs.saveStravaTokens(accessToken = access, refreshToken = refresh, expiresAtSec = expiresAt)
    }

    private fun translateSportTitle(rawName: String, sportType: String): String {
        if (rawName.isNotBlank() && !rawName.equals("Workout", ignoreCase = true)) return rawName
        return when (sportType.lowercase()) {
            "weighttraining" -> "Latihan Beban (Watch Fit 4)"
            "run", "virtualrun" -> "Lari (Watch Fit 4)"
            "walk" -> "Jalan Kaki (Watch Fit 4)"
            "ride", "virtualride" -> "Bersepeda (Watch Fit 4)"
            "swim" -> "Renang (Watch Fit 4)"
            "hiit" -> "HIIT (Watch Fit 4)"
            else -> "Olahraga $sportType"
        }
    }
}
