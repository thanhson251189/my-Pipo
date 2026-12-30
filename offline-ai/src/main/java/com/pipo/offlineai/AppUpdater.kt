package com.pipo.offlineai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val TAG = "MyPipoUpdater"
const val DEFAULT_GITHUB_REPO = "thanhson251189/my-Pipo"
private const val AUTO_CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
private const val MAX_REDIRECTS = 5
private const val CONNECT_TIMEOUT_MS = 12_000
private const val READ_TIMEOUT_MS = 30_000
private const val DOWNLOAD_BUFFER_BYTES = 32 * 1024

private val updaterJson = Json { ignoreUnknownKeys = true }
private val sha256LineRegex = Regex("""(?i)\bsha-?256\s*[:=]\s*([0-9a-f]{64})\b""")
private val semverCoreRegex = Regex("""^\s*[vV]?(\d+(?:\.\d+)*)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?\s*$""")
private val unsafeFilenameRegex = Regex("""[^A-Za-z0-9._-]""")

@Serializable
private data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
private data class GitHubAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
)

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersion: String, val latestTag: String?) : UpdateState
    data class Available(val release: ReleaseInfo, val currentVersion: String) : UpdateState
    data class Downloading(val release: ReleaseInfo, val downloadedBytes: Long, val totalBytes: Long) : UpdateState
    data class ReadyToInstall(
        val release: ReleaseInfo,
        val apkFile: File,
        val needsInstallPermission: Boolean,
    ) : UpdateState
    data class Error(val message: String) : UpdateState
}

object UpdatePrefs {
    private const val PREFS = "pipo_app_updater"
    private const val KEY_AUTO_CHECK = "auto_check_updates"
    private const val KEY_LAST_CHECK = "last_checked_at"

    @Volatile
    private var initialized = false
    private val autoCheckFlow = MutableStateFlow(true)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAutoCheckEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_CHECK, true)

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
        initialized = true
        autoCheckFlow.value = enabled
    }

    fun observeAutoCheck(context: Context): StateFlow<Boolean> {
        if (!initialized) {
            autoCheckFlow.value = isAutoCheckEnabled(context)
            initialized = true
        }
        return autoCheckFlow.asStateFlow()
    }

    fun lastCheckedAt(context: Context): Long =
        prefs(context).getLong(KEY_LAST_CHECK, 0L)

    fun markCheckedNow(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
    }
}

/** Compares release tags like "v1.10", "1.2.1", or "1.2-beta" against the installed versionName. */
internal fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
    val latestMatch = semverCoreRegex.matchEntire(latestTag) ?: return false
    val currentMatch = semverCoreRegex.matchEntire(currentVersion) ?: return false
    val latestParts = latestMatch.groupValues[1].split(".").map { it.toLongOrNull() ?: return false }
    val currentParts = currentMatch.groupValues[1].split(".").map { it.toLongOrNull() ?: return false }
    val maxLen = maxOf(latestParts.size, currentParts.size)
    for (i in 0 until maxLen) {
        val l = latestParts.getOrElse(i) { 0L }
        val c = currentParts.getOrElse(i) { 0L }
        if (l != c) return l > c
    }
    val latestPre = latestMatch.groupValues[2]
    val currentPre = currentMatch.groupValues[2]
    if (latestPre.isEmpty() && currentPre.isNotEmpty()) return true
    if (latestPre.isNotEmpty() && currentPre.isEmpty()) return false
    return false
}

/** Keeps APK cache filenames flat and free of path traversal or unsupported characters. */
internal fun sanitizeApkName(name: String): String {
    val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
    val cleaned = unsafeFilenameRegex.replace(base, "_").trim('_', '.')
    if (cleaned.isEmpty()) return "my-pipo-update.apk"
    return if (cleaned.endsWith(".apk", ignoreCase = true)) cleaned else "$cleaned.apk"
}

/** Parses GitHub's /releases/latest JSON payload and picks the best HTTPS .apk asset. */
internal fun parseLatestReleaseJson(
    jsonText: String,
    preferredAbi: String = "arm64-v8a",
): Result<ReleaseInfo> {
    val dto = runCatching { updaterJson.decodeFromString<GitHubReleaseDto>(jsonText) }
        .getOrElse { return Result.failure(IllegalArgumentException("Không đọc được dữ liệu phát hành từ GitHub: ${it.message}")) }

    if (dto.tagName.isBlank()) {
        return Result.failure(IllegalArgumentException("Bản phát hành trên GitHub thiếu tag phiên bản."))
    }

    val apkAssets = dto.assets.filter { asset ->
        asset.name.endsWith(".apk", ignoreCase = true) &&
            asset.browserDownloadUrl.startsWith("https://", ignoreCase = true)
    }
    if (apkAssets.isEmpty()) {
        return Result.failure(IllegalStateException("Bản ${dto.tagName} chưa đính kèm file .apk (HTTPS)."))
    }

    val chosen = apkAssets.maxBy { asset ->
        val lower = asset.name.lowercase()
        var score = 0
        if (preferredAbi.isNotBlank() && lower.contains(preferredAbi.lowercase())) score += 4
        if (lower.contains("release")) score += 2
        if (lower.contains("debug")) score -= 3
        score
    }

    val body = dto.body.orEmpty().trim()
    val sha256 = sha256LineRegex.find(body)?.groupValues?.get(1)?.lowercase()
    return Result.success(
        ReleaseInfo(
            tagName = dto.tagName.trim(),
            title = dto.name.ifBlank { dto.tagName }.trim(),
            notes = body,
            htmlUrl = dto.htmlUrl.trim(),
            apkName = sanitizeApkName(chosen.name),
            apkDownloadUrl = chosen.browserDownloadUrl.trim(),
            apkSizeBytes = chosen.size,
            expectedSha256 = sha256,
        ),
    )
}

/** Checks GitHub Releases for newer signed APKs, downloads them over HTTPS, and opens Android's installer. */
object AppUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    fun currentVersionName(context: Context): String = try {
        val pm = context.packageManager
        val info = pm.getPackageInfo(context.packageName, 0)
        info.versionName?.takeIf { it.isNotBlank() } ?: "0"
    } catch (e: Exception) {
        Log.w(TAG, "Unable to read installed versionName", e)
        "0"
    }

    fun checkInBackgroundIfDue(context: Context, repo: String = DEFAULT_GITHUB_REPO) {
        val app = context.applicationContext
        if (!UpdatePrefs.isAutoCheckEnabled(app)) return
        val elapsed = System.currentTimeMillis() - UpdatePrefs.lastCheckedAt(app)
        if (elapsed in 0 until AUTO_CHECK_INTERVAL_MS) return
        if (activeJob?.isActive == true) return
        checkForUpdates(app, repo = repo, silent = true)
    }

    fun checkForUpdates(
        context: Context,
        repo: String = DEFAULT_GITHUB_REPO,
        silent: Boolean = false,
    ) {
        val app = context.applicationContext
        if (activeJob?.isActive == true) return
        if (!silent) _state.value = UpdateState.Checking

        activeJob = scope.launch {
            val currentVersion = currentVersionName(app)
            val result = fetchLatestRelease(repo, currentVersion)
            UpdatePrefs.markCheckedNow(app)
            result.fold(
                onSuccess = { release ->
                    _state.value = if (isNewerVersion(release.tagName, currentVersion)) {
                        UpdateState.Available(release, currentVersion)
                    } else if (silent) {
                        UpdateState.Idle
                    } else {
                        UpdateState.UpToDate(currentVersion, release.tagName)
                    }
                },
                onFailure = { error ->
                    Log.w(TAG, "Update check failed (silent=$silent): ${error.message}", error)
                    _state.value = if (silent) {
                        UpdateState.Idle
                    } else {
                        UpdateState.Error(error.message ?: "Không kiểm tra được bản cập nhật.")
                    }
                },
            )
        }
    }

    fun downloadAndInstall(context: Context, release: ReleaseInfo) {
        val app = context.applicationContext
        activeJob?.cancel()
        activeJob = scope.launch {
            val updatesDir = File(app.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old -> old.delete() }
            val safeName = sanitizeApkName(release.apkName)
            val partFile = File(updatesDir, "$safeName.part")
            val finalFile = File(updatesDir, safeName)

            try {
                _state.value = UpdateState.Downloading(release, 0L, release.apkSizeBytes)
                downloadApk(release, partFile)
                verifyApkHeader(partFile)
                if (release.expectedSha256 != null) {
                    val actual = sha256Of(partFile)
                    if (!actual.equals(release.expectedSha256, ignoreCase = true)) {
                        partFile.delete()
                        throw IOException("Mã kiểm tra SHA-256 không khớp. Đã hủy cài đặt để an toàn.")
                    }
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                launchInstaller(app, release, finalFile)
            } catch (_: CancellationException) {
                partFile.delete()
                _state.value = UpdateState.Available(release, currentVersionName(app))
            } catch (e: Exception) {
                partFile.delete()
                Log.w(TAG, "APK download/verify failed: ${e.message}", e)
                _state.value = UpdateState.Error(e.message ?: "Tải bản cập nhật thất bại.")
            }
        }
    }

    fun cancelDownload() {
        activeJob?.cancel()
    }

    fun launchInstaller(context: Context, release: ReleaseInfo, apkFile: File) {
        val app = context.applicationContext
        if (!apkFile.exists() || apkFile.length() == 0L) {
            _state.value = UpdateState.Error("Không tìm thấy file APK đã tải. Hãy tải lại.")
            return
        }
        val needsPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !app.packageManager.canRequestPackageInstalls()
        if (needsPerm) {
            _state.value = UpdateState.ReadyToInstall(release, apkFile, needsInstallPermission = true)
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${app.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(settingsIntent) }
                .onFailure { Log.w(TAG, "Failed to open unknown app sources settings", it) }
            return
        }

        val uri = FileProvider.getUriForFile(app, "${app.packageName}.offlineai.updater", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        _state.value = UpdateState.ReadyToInstall(release, apkFile, needsInstallPermission = false)
        runCatching { app.startActivity(installIntent) }
            .onFailure {
                Log.w(TAG, "Failed to start package installer", it)
                _state.value = UpdateState.Error("Không mở được trình cài đặt Android: ${it.message}")
            }
    }

    private fun fetchLatestRelease(repo: String, currentVersion: String): Result<ReleaseInfo> {
        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
        var conn: HttpURLConnection? = null
        return try {
            conn = openHttpsConnection(apiUrl).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "MyPipo-Android/$currentVersion")
            }
            val code = conn.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val preferredAbi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
                    parseLatestReleaseJson(body, preferredAbi)
                }
                HttpURLConnection.HTTP_NOT_FOUND ->
                    Result.failure(IOException("Chưa có bản phát hành (Release) nào trên GitHub."))
                403, 429 ->
                    Result.failure(IOException("GitHub tạm giới hạn lượt kiểm tra (HTTP $code). Thử lại sau."))
                else ->
                    Result.failure(IOException("GitHub trả về lỗi HTTP $code."))
            }
        } catch (e: IOException) {
            Result.failure(IOException("Không kết nối được GitHub (kiểm tra mạng): ${e.message}", e))
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun downloadApk(release: ReleaseInfo, target: File) {
        var currentUrl = release.apkDownloadUrl
        repeat(MAX_REDIRECTS + 1) {
            val conn = openHttpsConnection(currentUrl)
            try {
                conn.instanceFollowRedirects = false
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "MyPipo-Android")
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IOException("GitHub chuyển hướng thiếu URL đích.")
                    val resolved = URL(URL(currentUrl), location).toString()
                    if (!resolved.startsWith("https://", ignoreCase = true)) {
                        throw IOException("Từ chối chuyển hướng không phải HTTPS.")
                    }
                    currentUrl = resolved
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IOException("Không tải được file APK (HTTP $code).")
                }
                val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                var downloaded = 0L
                var lastReportMs = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 150L || (total > 0 && downloaded >= total)) {
                                lastReportMs = now
                                _state.value = UpdateState.Downloading(release, downloaded, total)
                            }
                        }
                        output.flush()
                    }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Quá nhiều lần chuyển hướng khi tải file APK.")
    }

    private fun openHttpsConnection(urlString: String): HttpURLConnection {
        if (!urlString.startsWith("https://", ignoreCase = true)) {
            throw IOException("Chỉ chấp nhận tải qua HTTPS.")
        }
        return (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
        }
    }

    private fun verifyApkHeader(file: File) {
        if (file.length() < 4L) {
            file.delete()
            throw IOException("File APK tải về bị trống hoặc hỏng.")
        }
        val magic = ByteArray(4)
        file.inputStream().use { it.read(magic) }
        val isZip = magic[0] == 0x50.toByte() &&
            magic[1] == 0x4B.toByte() &&
            magic[2] == 0x03.toByte() &&
            magic[3] == 0x04.toByte()
        if (!isZip) {
            file.delete()
            throw IOException("File tải về không phải định dạng APK hợp lệ.")
        }
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(DOWNLOAD_BUFFER_BYTES)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
