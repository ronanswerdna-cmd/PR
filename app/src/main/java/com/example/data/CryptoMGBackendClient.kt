package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.example.domain.AppAnnouncement
import com.example.domain.AppFeedPayload
import com.example.domain.LicenseStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

object CryptoMGConfig {
    const val SUPABASE_URL = "https://lovable.cloud"
    const val SUPABASE_ANON_KEY = "sb_publishable_yhYqWhkyhDwt-t_wTtvdkg_Nzlhn7ap"

    const val DEFAULT_CONTACT_LABEL = "Contacter Crypto MG pour obtenir une clé"
    const val DEFAULT_CONTACT_URL = "https://t.me"
}

class CryptoMGBackendClient(private val context: Context) {

    private val prefs = context.getSharedPreferences("cryptomg_license_prefs", Context.MODE_PRIVATE)

    @SuppressLint("HardwareIds")
    fun getDeviceId(): String {
        return Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "unknown-device"
    }

    fun getSavedKeyCode(): String = prefs.getString("saved_key_code", "").orEmpty()

    fun getCachedLicenseStatus(): LicenseStatus {
        val code = getSavedKeyCode()
        val valid = prefs.getBoolean("license_valid", false)
        val expiresAt = prefs.getString("license_expires_at", "").orEmpty()
        val daysLeft = prefs.getInt("license_days_left", 0)
        val message = prefs.getString("license_message", "").orEmpty()
        return LicenseStatus(
            isValid = valid && code.isNotBlank(),
            code = code,
            expiresAt = expiresAt,
            daysLeft = daysLeft,
            message = message
        )
    }

    private fun saveLicenseCache(status: LicenseStatus) {
        prefs.edit()
            .putString("saved_key_code", status.code)
            .putBoolean("license_valid", status.isValid)
            .putString("license_expires_at", status.expiresAt)
            .putInt("license_days_left", status.daysLeft)
            .putString("license_message", status.message)
            .apply()
    }

    fun clearLicenseCache() {
        prefs.edit().clear().apply()
    }

    private fun applySupabaseHeaders(conn: HttpURLConnection, deviceId: String? = null) {
        val key = CryptoMGConfig.SUPABASE_ANON_KEY.trim()
        conn.setRequestProperty("apikey", key)
        if (!key.startsWith("sb_publishable_") && !key.startsWith("sb_secret_")) {
            conn.setRequestProperty("Authorization", "Bearer $key")
        }
        if (!deviceId.isNullOrBlank()) {
            conn.setRequestProperty("x-device-id", deviceId)
        }
    }
    suspend fun verifyAccessKey(rawCode: String): LicenseStatus = withContext(Dispatchers.IO) {
        val cleanCode = rawCode.trim().uppercase()
        if (cleanCode.isBlank()) {
            return@withContext LicenseStatus(isValid = false, message = "Veuillez saisir votre clé d'accès.")
        }

        val currentDeviceId = getDeviceId()

        runCatching {
            val encodedCode = URLEncoder.encode(cleanCode, "UTF-8")
            val queryUrl = URL(
                "${CryptoMGConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/access_keys?code=eq.$encodedCode&select=*"
            )
            val conn = (queryUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/json")
                applySupabaseHeaders(this, currentDeviceId)
            }

            val responseCode = conn.responseCode
            val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()

            if (responseCode !in 200..299) {
                return@withContext LicenseStatus(
                    isValid = false,
                    code = cleanCode,
                    message = "Erreur serveur ($responseCode) : ${body.take(120)}"
                )
            }

            val array = JSONArray(body)
            if (array.length() == 0) {
                val invalid = LicenseStatus(isValid = false, code = cleanCode, message = "Clé introuvable.")
                saveLicenseCache(invalid)
                return@withContext invalid
            }

            val row = array.getJSONObject(0)
            val isActive = row.optBoolean("is_active", true)
            if (!isActive) {
                val blocked = LicenseStatus(isValid = false, code = cleanCode, message = "Cette clé a été désactivée.")
                saveLicenseCache(blocked)
                return@withContext blocked
            }

            val boundDevice = row.optString("device_id", "").takeIf { it.isNotBlank() && it != "null" }
            if (boundDevice != null && boundDevice != currentDeviceId) {
                val wrongDevice = LicenseStatus(
                    isValid = false,
                    code = cleanCode,
                    message = "Clé déjà utilisée sur un autre téléphone."
                )
                saveLicenseCache(wrongDevice)
                return@withContext wrongDevice
            }

            val expiresAtRaw = row.optString("expires_at", "")
            val daysLeft = runCatching {
                val exp = OffsetDateTime.parse(expiresAtRaw).toInstant()
                val now = Instant.now()
                if (exp.isBefore(now)) -1 else ChronoUnit.DAYS.between(now, exp).toInt().coerceAtLeast(1)
            }.getOrDefault(row.optInt("duration_days", 1))

            if (daysLeft < 0) {
                val expired = LicenseStatus(isValid = false, code = cleanCode, message = "Cette clé a expiré.")
                saveLicenseCache(expired)
                return@withContext expired
            }

            if (boundDevice == null) {
                val patchUrl = URL(
                    "${CryptoMGConfig.SUPABASE_URL.trimEnd('/')}/rest/v1/access_keys?code=eq.$encodedCode"
                )
                val patchConn = (patchUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("X-HTTP-Method-Override", "PATCH")
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Prefer", "return=minimal")
                    applySupabaseHeaders(this, currentDeviceId)
                }
                val patchBody = JSONObject().apply { put("device_id", currentDeviceId) }
                patchConn.outputStream.use { it.write(patchBody.toString().toByteArray(Charsets.UTF_8)) }
                patchConn.responseCode
                patchConn.disconnect()
            }

            val validStatus = LicenseStatus(
                isValid = true,
                code = cleanCode,
                expiresAt = expiresAtRaw.take(10),
                daysLeft = daysLeft,
                message = "Clé activée ($daysLeft j restants)"
            )
            saveLicenseCache(validStatus)
            validStatus
        }.getOrElse { err ->
            val cached = getCachedLicenseStatus()
            if (cached.isValid && cached.code == cleanCode) {
                cached.copy(message = "Mode hors-ligne · Clé valide (${cached.daysLeft} j restants)")
            } else {
                LicenseStatus(
                    isValid = false,
                    code = cleanCode,
                    message = "Erreur réseau : ${err.localizedMessage ?: "vérifiez votre connexion"}"
                )
            }
        }
    }
    suspend fun fetchAppFeed(): AppFeedPayload = withContext(Dispatchers.IO) {
        val fallbackAnnouncement = AppAnnouncement(
            id = "welcome-cryptomg",
            title = "Bienvenue sur PR Work — Crypto MG",
            message = "Connectez vos comptes PR.SOCIAL et Instagram, activez votre clé d'accès et lancez le travail en arrière-plan.",
            versionName = "1.0",
            apkDownloadUrl = null,
            isMandatory = false,
            createdAt = "Aujourd'hui"
        )

        runCatching {
            val base = CryptoMGConfig.SUPABASE_URL.trimEnd('/')
            val annUrl = URL("$base/rest/v1/app_announcements?select=*&order=created_at.desc&limit=10")
            val annConn = (annUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
                applySupabaseHeaders(this)
            }
            val annBody = annConn.inputStream.bufferedReader().use { it.readText() }
            annConn.disconnect()

            val list = mutableListOf<AppAnnouncement>()
            val arr = JSONArray(annBody)
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                list.add(
                    AppAnnouncement(
                        id = item.optString("id", "ann-$i"),
                        title = item.optString("title", "Nouveauté PR Work"),
                        message = item.optString("message", ""),
                        versionName = item.optString("version_name", ""),
                        apkDownloadUrl = item.optString("apk_download_url").takeIf { it.isNotBlank() && it != "null" },
                        isMandatory = item.optBoolean("is_mandatory", false),
                        createdAt = item.optString("created_at", "").take(10)
                    )
                )
            }
            if (list.isEmpty()) list.add(fallbackAnnouncement)

            var contactLabel = CryptoMGConfig.DEFAULT_CONTACT_LABEL
            var contactUrl = CryptoMGConfig.DEFAULT_CONTACT_URL
            runCatching {
                val setUrl = URL("$base/rest/v1/admin_settings?select=*&limit=1")
                val setConn = (setUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("Accept", "application/json")
                    applySupabaseHeaders(this)
                }
                val setBody = setConn.inputStream.bufferedReader().use { it.readText() }
                setConn.disconnect()
                val setArr = JSONArray(setBody)
                if (setArr.length() > 0) {
                    val obj = setArr.getJSONObject(0)
                    contactLabel = obj.optString("contact_label", contactLabel).ifBlank { contactLabel }
                    contactUrl = obj.optString("contact_url", contactUrl).ifBlank { contactUrl }
                }
            }

            AppFeedPayload(
                announcements = list,
                contactLabel = contactLabel,
                contactUrl = contactUrl
            )
        }.getOrElse {
            AppFeedPayload(
                announcements = listOf(fallbackAnnouncement),
                contactLabel = CryptoMGConfig.DEFAULT_CONTACT_LABEL,
                contactUrl = CryptoMGConfig.DEFAULT_CONTACT_URL
            )
        }
    }
}
