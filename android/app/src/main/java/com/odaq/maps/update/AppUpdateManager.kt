package com.odaq.maps.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.odaq.maps.BuildConfig
import com.odaq.maps.data.local.OdaqPreferences
import com.odaq.maps.data.model.AppLanguage
import com.odaq.maps.data.model.AppUpdateInfo
import com.odaq.maps.data.model.UpdateDownloadProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

enum class UpdateErrorCode {
    INSECURE_URL,
    HTTP_ERROR,
    NETWORK_ERROR,
    SDK_INCOMPATIBLE,
    MISSING_OR_INVALID_SHA256,
    DOWNLOAD_ALREADY_IN_PROGRESS,
    DOWNLOAD_FAILED,
    SHA256_MISMATCH,
    INSTALLER_UNAVAILABLE,
    CANCELLED
}

sealed class UpdateCheckResult {
    data object UpToDate : UpdateCheckResult()
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult()
    data class Error(val code: UpdateErrorCode, val detail: String = "") : UpdateCheckResult()
}

sealed class UpdateInstallResult {
    data object InstallerLaunched : UpdateInstallResult()
    data object NeedsUnknownSourcesPermission : UpdateInstallResult()
    data object AlreadyInProgress : UpdateInstallResult()
    data class Failed(val code: UpdateErrorCode, val detail: String = "") : UpdateInstallResult()
}

/**
 * F22: Pure JVM validator for update manifests, SHA-256 format, HTTPS, SDK compatibility,
 * and indeterminate vs known-size progress calculation.
 */
object UpdateManifestValidator {
    private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun isHttpsUrl(url: String): Boolean = url.trim().startsWith("https://", ignoreCase = true)

    fun isValidSha256Hex(sha256: String): Boolean = SHA256_HEX_REGEX.matches(sha256.trim())

    fun validateForDownload(info: AppUpdateInfo, deviceSdkInt: Int): UpdateErrorCode? {
        if (!isHttpsUrl(info.apkUrl)) return UpdateErrorCode.INSECURE_URL
        if (deviceSdkInt < info.minAndroidSdk) return UpdateErrorCode.SDK_INCOMPATIBLE
        if (!isValidSha256Hex(info.sha256)) return UpdateErrorCode.MISSING_OR_INVALID_SHA256
        return null
    }

    /**
     * Returns null percent when Content-Length is unknown (<= 0) so UI never fakes 100%.
     */
    fun computeProgress(bytesRead: Long, contentLength: Long): UpdateDownloadProgress {
        if (contentLength <= 0L) {
            return UpdateDownloadProgress(percent = null, bytesRead = bytesRead, totalBytes = null)
        }
        val pct = ((bytesRead * 100L) / contentLength).toInt().coerceIn(0, 100)
        return UpdateDownloadProgress(percent = pct, bytesRead = bytesRead, totalBytes = contentLength)
    }

    fun localizeError(code: UpdateErrorCode, detail: String, lang: AppLanguage): String {
        val tr = lang == AppLanguage.TURKISH
        val base = when (code) {
            UpdateErrorCode.INSECURE_URL -> if (tr) "Güncelleme bağlantısı güvenli HTTPS olmalıdır." else "Update URL must use HTTPS."
            UpdateErrorCode.HTTP_ERROR -> if (tr) "Sunucu hatası ($detail)." else "Server error ($detail)."
            UpdateErrorCode.NETWORK_ERROR -> if (tr) "Güncelleme sunucusuna ulaşılamadı." else "Could not reach update server."
            UpdateErrorCode.SDK_INCOMPATIBLE -> if (tr) "Bu sürüm cihazınızın Android sürümüyle uyumlu değil." else "This release requires a newer Android version."
            UpdateErrorCode.MISSING_OR_INVALID_SHA256 -> if (tr) "Geçerli SHA-256 doğrulama özeti eksik; kurulum engellendi." else "Missing or invalid SHA-256 digest; installation blocked."
            UpdateErrorCode.DOWNLOAD_ALREADY_IN_PROGRESS -> if (tr) "Güncelleme indirmesi zaten devam ediyor." else "An update download is already in progress."
            UpdateErrorCode.DOWNLOAD_FAILED -> if (tr) "Kurulum paketi indirilemedi." else "Failed to download update package."
            UpdateErrorCode.SHA256_MISMATCH -> if (tr) "Dosya bütünlük (SHA-256) doğrulaması başarısız; kurulum iptal edildi." else "SHA-256 verification failed; installation aborted."
            UpdateErrorCode.INSTALLER_UNAVAILABLE -> if (tr) "Sistem paket yükleyicisi açılamadı." else "Could not launch system package installer."
            UpdateErrorCode.CANCELLED -> if (tr) "İndirme iptal edildi." else "Download cancelled."
        }
        return base
    }
}

/**
 * F22: Secure, single-flight self-update manager:
 * - Single-flight Mutex prevents duplicate concurrent downloads on double-tap or recomposition.
 * - Mandatory 64-hex SHA-256 verification (never skipped when blank).
 * - Atomic temp file (.part) -> SHA-256 verify -> rename -> old APK cleanup; cleans partial files on error/cancel.
 * - Reports indeterminate progress (percent = null) when Content-Length is unknown.
 * - Handles Unknown Sources permission return seamlessly via persisted verified APK metadata.
 */
class AppUpdateManager(
    private val context: Context,
    httpClient: OkHttpClient,
    private val prefs: OdaqPreferences? = null
) {
    private val secureClient: OkHttpClient = httpClient.newBuilder()
        .followSslRedirects(false)
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val downloadMutex = Mutex()

    suspend fun checkForUpdate(manifestUrl: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (!UpdateManifestValidator.isHttpsUrl(manifestUrl)) {
            return@withContext UpdateCheckResult.Error(UpdateErrorCode.INSECURE_URL)
        }
        runCatching {
            val req = Request.Builder()
                .url(manifestUrl)
                .header("User-Agent", BuildConfig.APP_USER_AGENT)
                .build()
            secureClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext UpdateCheckResult.Error(UpdateErrorCode.HTTP_ERROR, "HTTP ${resp.code}")
                }
                val info = json.decodeFromString<AppUpdateInfo>(resp.body?.string().orEmpty())
                if (info.versionCode > BuildConfig.VERSION_CODE) {
                    UpdateCheckResult.UpdateAvailable(info)
                } else {
                    UpdateCheckResult.UpToDate
                }
            }
        }.getOrElse {
            UpdateCheckResult.Error(UpdateErrorCode.NETWORK_ERROR, it.message.orEmpty())
        }
    }

    suspend fun downloadAndInstall(
        info: AppUpdateInfo,
        onProgress: (UpdateDownloadProgress) -> Unit
    ): UpdateInstallResult = withContext(Dispatchers.IO) {
        if (!downloadMutex.tryLock()) {
            return@withContext UpdateInstallResult.AlreadyInProgress
        }
        try {
            val validationError = UpdateManifestValidator.validateForDownload(info, Build.VERSION.SDK_INT)
            if (validationError != null) {
                return@withContext UpdateInstallResult.Failed(validationError)
            }

            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val finalApk = File(updatesDir, "odaq-update-${info.versionCode}.apk")
            val partApk = File(updatesDir, "odaq-update-${info.versionCode}.apk.part")

            // Reuse already-downloaded APK ONLY if it strictly matches the mandatory SHA-256
            val alreadyVerified = finalApk.exists() &&
                finalApk.length() > 0L &&
                sha256Of(finalApk).equals(info.sha256.trim(), ignoreCase = true)

            if (!alreadyVerified) {
                finalApk.delete()
                partApk.delete()
                val downloadOk = try {
                    val req = Request.Builder()
                        .url(info.apkUrl)
                        .header("User-Agent", BuildConfig.APP_USER_AGENT)
                        .build()
                    secureClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val body = resp.body ?: return@use false
                        val contentLength = body.contentLength()
                        body.byteStream().use { input ->
                            partApk.outputStream().use { output ->
                                val buffer = ByteArray(16 * 1024)
                                var copied = 0L
                                var read: Int
                                while (input.read(buffer).also { read = it } != -1) {
                                    output.write(buffer, 0, read)
                                    copied += read
                                    onProgress(UpdateManifestValidator.computeProgress(copied, contentLength))
                                }
                                output.flush()
                            }
                        }
                        copiedNonZero(partApk)
                    }
                } catch (ce: CancellationException) {
                    partApk.delete()
                    throw ce
                } catch (_: Throwable) {
                    partApk.delete()
                    false
                }

                if (!downloadOk || !partApk.exists()) {
                    partApk.delete()
                    return@withContext UpdateInstallResult.Failed(UpdateErrorCode.DOWNLOAD_FAILED)
                }

                // Mandatory SHA-256 verification BEFORE atomic rename or install
                val computed = sha256Of(partApk)
                if (!computed.equals(info.sha256.trim(), ignoreCase = true)) {
                    partApk.delete()
                    return@withContext UpdateInstallResult.Failed(UpdateErrorCode.SHA256_MISMATCH)
                }

                if (!partApk.renameTo(finalApk)) {
                    partApk.copyTo(finalApk, overwrite = true)
                    partApk.delete()
                }
                // Prune older cached APK files
                updatesDir.listFiles()?.forEach { f ->
                    if (f.name != finalApk.name) f.delete()
                }
            }

            // Now check Android Unknown Sources permission after verifying the APK
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                prefs?.pendingUpdateApkPath = finalApk.absolutePath
                prefs?.pendingUpdateSha256 = info.sha256.trim()
                val opened = runCatching {
                    val permIntent = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(permIntent)
                }.isSuccess
                return@withContext if (opened) {
                    UpdateInstallResult.NeedsUnknownSourcesPermission
                } else {
                    UpdateInstallResult.Failed(UpdateErrorCode.INSTALLER_UNAVAILABLE)
                }
            }

            prefs?.pendingUpdateApkPath = null
            prefs?.pendingUpdateSha256 = null
            launchInstaller(finalApk)
        } finally {
            downloadMutex.unlock()
        }
    }

    /**
     * F22: Resumes installation when the user returns from Android's Unknown Sources settings screen.
     * Re-verifies mandatory SHA-256 before launching installer.
     */
    suspend fun resumePendingInstallIfAuthorized(): UpdateInstallResult? = withContext(Dispatchers.IO) {
        val path = prefs?.pendingUpdateApkPath ?: return@withContext null
        val expectedSha = prefs?.pendingUpdateSha256 ?: return@withContext null
        val file = File(path)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return@withContext null
        }

        prefs?.pendingUpdateApkPath = null
        prefs?.pendingUpdateSha256 = null

        if (!file.exists() || !UpdateManifestValidator.isValidSha256Hex(expectedSha)) {
            file.delete()
            return@withContext UpdateInstallResult.Failed(UpdateErrorCode.SHA256_MISMATCH)
        }
        val actual = sha256Of(file)
        if (!actual.equals(expectedSha, ignoreCase = true)) {
            file.delete()
            return@withContext UpdateInstallResult.Failed(UpdateErrorCode.SHA256_MISMATCH)
        }
        launchInstaller(file)
    }

    fun clearCachedUpdates(): Boolean {
        prefs?.pendingUpdateApkPath = null
        prefs?.pendingUpdateSha256 = null
        val dir = File(context.cacheDir, "updates")
        return if (!dir.exists()) true else dir.listFiles().orEmpty().all { it.delete() }
    }

    private fun launchInstaller(apkFile: File): UpdateInstallResult {
        return runCatching {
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
        }.getOrElse {
            UpdateInstallResult.Failed(UpdateErrorCode.INSTALLER_UNAVAILABLE, it.message.orEmpty())
        }
    }

    private fun copiedNonZero(file: File): Boolean = file.exists() && file.length() > 0L

    companion object {
        fun sha256Of(file: File): String {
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
}
