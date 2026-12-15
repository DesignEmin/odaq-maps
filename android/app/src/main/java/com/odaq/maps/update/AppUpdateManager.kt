package com.odaq.maps.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.odaq.maps.BuildConfig
import com.odaq.maps.data.model.AppUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

sealed class UpdateCheckResult {
    data object UpToDate : UpdateCheckResult()
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

sealed class UpdateInstallResult {
    data object InstallerLaunched : UpdateInstallResult()
    data object NeedsUnknownSourcesPermission : UpdateInstallResult()
    data class Failed(val reason: String) : UpdateInstallResult()
}

/**
 * Secure self-update manager for direct website APK distribution.
 * - Verifies HTTPS manifest and SHA-256 checksum of downloaded APK before install.
 * - Strictly respects Android's package installation security checks (never bypasses OS prompts).
 */
class AppUpdateManager(
    private val context: Context,
    private val httpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun checkForUpdate(manifestUrl: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (!manifestUrl.startsWith("https://")) {
            return@withContext UpdateCheckResult.Error("Güncelleme adresi HTTPS olmalıdır.")
        }
        runCatching {
            val req = Request.Builder()
                .url(manifestUrl)
                .header("User-Agent", BuildConfig.APP_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("HTTP ${resp.code}")
                }
                val info = json.decodeFromString<AppUpdateInfo>(resp.body?.string().orEmpty())
                if (info.versionCode > BuildConfig.VERSION_CODE) {
                    UpdateCheckResult.UpdateAvailable(info)
                } else {
                    UpdateCheckResult.UpToDate
                }
            }
        }.getOrElse { UpdateCheckResult.Error(it.message ?: "Bağlantı hatası") }
    }

    suspend fun downloadAndInstall(
        info: AppUpdateInfo,
        onProgress: (Int) -> Unit
    ): UpdateInstallResult = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return@withContext UpdateInstallResult.NeedsUnknownSourcesPermission
        }

        if (!info.apkUrl.startsWith("https://")) {
            return@withContext UpdateInstallResult.Failed("APK bağlantısı HTTPS olmalıdır.")
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "ODAQ-Maps-${info.versionName}.apk")

        val downloadOk = runCatching {
            val req = Request.Builder()
                .url(info.apkUrl)
                .header("User-Agent", BuildConfig.APP_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body ?: return@use false
                val total = body.contentLength().coerceAtLeast(1L)
                body.byteStream().use { input ->
                    apkFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var copied = 0L
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            copied += read
                            onProgress(((copied * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
                true
            }
        }.getOrDefault(false)

        if (!downloadOk || !apkFile.exists()) {
            return@withContext UpdateInstallResult.Failed("APK indirilemedi.")
        }

        // Verify SHA-256 integrity
        if (info.sha256.isNotBlank()) {
            val computed = sha256Of(apkFile)
            if (!computed.equals(info.sha256.trim(), ignoreCase = true)) {
                apkFile.delete()
                return@withContext UpdateInstallResult.Failed("SHA-256 doğrulaması başarısız! Kurulum iptal edildi.")
            }
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
        UpdateInstallResult.InstallerLaunched
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            var n: Int
            while (input.read(buf).also { n = it } != -1) {
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
