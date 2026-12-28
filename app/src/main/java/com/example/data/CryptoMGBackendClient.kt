package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import com.example.domain.AppAnnouncement
import com.example.domain.AppFeedPayload
import com.example.domain.LicenseStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object CryptoMGConfig {
    const val SUPABASE_URL = "https://c--7cba941a-0fc9-4d77-9faa-759c000cbca8-prod.lovable.cloud"
    const val SUPABASE_ANON_KEY = "sb_publishable_yhYqWhkyhDwt-t_wTtvdkg_Nzlhn7ap"

    const val DEFAULT_CONTACT_LABEL = "Contacter Crypto MG pour obtenir une clé"
    const val DEFAULT_CONTACT_URL = "https://www.facebook.com/share/14vtMP4z2Em/?mibextid=wwXIfr"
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

    private fun applySupabaseHeaders(conn: HttpURLConnection) {
        val key = CryptoMGConfig.SUPABASE_ANON_KEY.trim()
        conn.setRequestProperty("apikey", key)
        if (!key.startsWith("sb_publishable_") && !key.startsWith("sb_secret_")) {
            conn.setRequestProperty("Authorization", "Bearer $key")
        }
    }

    suspend fun verifyAccessKey(rawCode: String): LicenseStatus = withContext(Dispatchers.IO) {
        val cleanCode = rawCode.trim().uppercase()
        if (cleanCode.isBlank()) {
            return@withContext LicenseStatus(isValid = false, message = "Veuillez saisir votre clé d'accès.")
        }

        runCatching {
            val endpoint = URL("${CryptoMGConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/verify-key")
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 12_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                applySupabaseHeaders(this)
            }

            val payload = JSONObject().apply {
                put("code", cleanCode)
                put("device_id", getDeviceId())
            }
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }

            val responseCode = conn.responseCode
            val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()

            val json = JSONObject(body)
            val isValid = json.optBoolean("valid", false)
            val expiresAt = json.optString("expires_at", "")
            val daysLeft = json.optInt("days_left", 0)
            val msg = json.optString(
                "message",
                if (isValid) "Clé activée avec succès ($daysLeft j restants)" else "Clé invalide ou expirée."
            )

            val result = LicenseStatus(
                isValid = isValid,
                code = cleanCode,
                expiresAt = expiresAt,
                daysLeft = daysLeft,
                message = msg
            )
            saveLicenseCache(result)
            result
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
            val endpoint = URL("${CryptoMGConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/app-feed")
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 12_000
                applySupabaseHeaders(this)
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val json = JSONObject(body)
            val list = mutableListOf<AppAnnouncement>()
            val arr = json.optJSONArray("announcements")
            if (arr != null) {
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
                            createdAt = item.optString("created_at", "")
                        )
                    )
                }
            }
            if (list.isEmpty()) list.add(fallbackAnnouncement)

            val contactLabel = json.optString("contact_label", CryptoMGConfig.DEFAULT_CONTACT_LABEL)
                .ifBlank { CryptoMGConfig.DEFAULT_CONTACT_LABEL }
            val contactUrl = json.optString("contact_url", CryptoMGConfig.DEFAULT_CONTACT_URL)
                .ifBlank { CryptoMGConfig.DEFAULT_CONTACT_URL }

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
