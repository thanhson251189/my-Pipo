package com.pipo.offlineai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.coroutineContext

data class InstalledModel(
    val name: String,
    val path: String,
    val sizeBytes: Long,
)

sealed interface TransferState {
    data object Idle : TransferState
    data class Working(
        val label: String,
        val progressPercent: Int?,
        val bytesDone: Long,
        val bytesTotal: Long?,
    ) : TransferState
    data class Error(val message: String) : TransferState
}

/** Manages local .litertlm model downloads, SAF imports, and deletion in app-private storage. */
object ModelStorage {
    private const val TAG = "PipoOfflineAI"
    private const val MODELS_DIR = "offline-models"
    private const val EXTENSION = ".litertlm"
    private const val MIN_MODEL_BYTES = 1024L * 1024L
    private const val MAX_REDIRECTS = 5
    private const val BUFFER_SIZE = 64 * 1024
    private const val PROGRESS_UPDATE_BYTES = 512L * 1024L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<TransferState>(TransferState.Idle)
    val state: StateFlow<TransferState> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var activeTempFile: File? = null

    fun modelsDir(context: Context): File = File(context.applicationContext.filesDir, MODELS_DIR).apply { mkdirs() }

    fun listInstalled(context: Context): List<InstalledModel> {
        val dir = modelsDir(context)
        return dir.listFiles()
            ?.filter { it.isFile && isSupportedModelFile(it.name) && it.length() >= MIN_MODEL_BYTES }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            ?.map { InstalledModel(name = it.name, path = it.absolutePath, sizeBytes = it.length()) }
            .orEmpty()
    }

    fun isBusy(): Boolean = _state.value is TransferState.Working

    fun clearError() {
        if (_state.value is TransferState.Error) {
            _state.value = TransferState.Idle
        }
    }

    fun cancelTransfer() {
        activeJob?.cancel()
        activeJob = null
        activeTempFile?.delete()
        activeTempFile = null
        _state.value = TransferState.Idle
    }

    fun downloadPreset(context: Context, preset: ModelPreset) {
        if (isBusy()) return
        val app = context.applicationContext
        activeJob = scope.launch {
            val target = File(modelsDir(app), sanitizeFileName(preset.fileName))
            val tmp = File(modelsDir(app), "${target.name}.part")
            activeTempFile = tmp
            try {
                _state.value = TransferState.Working("Đang tải ${preset.name}", 0, 0L, null)
                val conn = openWithRedirects(preset.downloadUrl)
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        throw IllegalStateException("Máy chủ trả về HTTP $code")
                    }
                    val total = conn.contentLengthLong.takeIf { it > 0L }
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { output ->
                            copyWithProgress(input, output, total, "Đang tải ${preset.name}")
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                if (tmp.length() < MIN_MODEL_BYTES) {
                    throw IllegalStateException("File tải về quá nhỏ hoặc chưa đầy đủ.")
                }
                replaceAtomically(tmp, target)
                activateModel(app, target.absolutePath, preset.name)
                _state.value = TransferState.Idle
            } catch (_: CancellationException) {
                tmp.delete()
                _state.value = TransferState.Idle
            } catch (e: Exception) {
                Log.w(TAG, "Model download failed for ${preset.id}: ${e.javaClass.simpleName}: ${e.message}")
                tmp.delete()
                _state.value = TransferState.Error("Không tải được model: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                activeTempFile = null
                activeJob = null
            }
        }
    }

    fun importFromUri(context: Context, uri: Uri, displayName: String? = null) {
        if (isBusy()) return
        val app = context.applicationContext
        activeJob = scope.launch {
            var tmp: File? = null
            try {
                val rawName = displayName ?: queryDisplayName(app, uri) ?: "model$EXTENSION"
                if (!isSupportedModelFile(rawName)) {
                    _state.value = TransferState.Error("Chỉ hỗ trợ file có đuôi $EXTENSION.")
                    return@launch
                }
                val safeName = sanitizeFileName(rawName)
                val target = File(modelsDir(app), safeName)
                tmp = File(modelsDir(app), "$safeName.part")
                activeTempFile = tmp
                val total = queryFileSize(app, uri)
                _state.value = TransferState.Working("Đang nhập $safeName", 0, 0L, total)
                val input = app.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Không mở được file đã chọn.")
                input.use { src ->
                    tmp.outputStream().use { dst ->
                        copyWithProgress(src, dst, total, "Đang nhập $safeName")
                    }
                }
                if (tmp.length() < MIN_MODEL_BYTES) {
                    throw IllegalStateException("File model không hợp lệ (quá nhỏ).")
                }
                replaceAtomically(tmp, target)
                activateModel(app, target.absolutePath, safeName.removeSuffix(EXTENSION))
                _state.value = TransferState.Idle
            } catch (_: CancellationException) {
                tmp?.delete()
                _state.value = TransferState.Idle
            } catch (e: Exception) {
                Log.w(TAG, "Model import failed: ${e.javaClass.simpleName}: ${e.message}")
                tmp?.delete()
                _state.value = TransferState.Error("Không nhập được file: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                activeTempFile = null
                activeJob = null
            }
        }
    }

    fun selectModel(context: Context, path: String, displayName: String) {
        val file = File(path)
        if (!file.isFile) return
        activateModel(context.applicationContext, file.absolutePath, displayName)
    }

    fun deleteModel(context: Context, path: String) {
        val app = context.applicationContext
        val current = OfflineAiPrefs.read(app)
        if (current.activeModelPath == path) {
            LiteRtLmEngine.unload()
            OfflineAiPrefs.update(app) {
                it.copy(enabled = false, activeModelPath = null, activeModelName = null)
            }
        }
        val deleted = File(path).delete()
        if (!deleted && File(path).exists()) {
            Log.w(TAG, "Failed to delete model file at $path")
        }
    }

    private fun activateModel(context: Context, path: String, displayName: String) {
        val current = OfflineAiPrefs.read(context)
        if (current.activeModelPath != path) {
            LiteRtLmEngine.unload()
        }
        OfflineAiPrefs.update(context) {
            it.copy(enabled = true, activeModelPath = path, activeModelName = displayName)
        }
    }

    // HttpURLConnection does not always follow cross-host redirects (e.g. Hugging Face -> CDN).
    private fun openWithRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            val url = URL(currentUrl)
            require(url.protocol.equals("https", ignoreCase = true)) {
                "Chỉ hỗ trợ tải model qua HTTPS."
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "my-Pipo-Android")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect không có địa chỉ đích (HTTP $code)")
                }
                currentUrl = URL(url, location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Quá nhiều lần chuyển hướng khi tải model.")
    }

    private suspend fun copyWithProgress(
        input: InputStream,
        output: OutputStream,
        totalBytes: Long?,
        label: String,
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        var done = 0L
        var lastReported = 0L
        while (true) {
            coroutineContext.ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            done += read
            if (done - lastReported >= PROGRESS_UPDATE_BYTES) {
                lastReported = done
                val percent = totalBytes?.takeIf { it > 0L }?.let { ((done * 100L) / it).toInt().coerceIn(0, 99) }
                _state.value = TransferState.Working(label, percent, done, totalBytes)
            }
        }
        output.flush()
    }

    private fun replaceAtomically(tmp: File, target: File) {
        if (target.exists() && !target.delete()) {
            throw IllegalStateException("Không thể ghi đè file model cũ.")
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun queryFileSize(context: Context, uri: Uri): Long? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it > 0L } else null
        }

    internal fun sanitizeFileName(raw: String): String {
        val base = raw.replace('\\', '/').substringAfterLast('/').trim()
        val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.', '_')
        val withFallback = cleaned.ifEmpty { "model$EXTENSION" }
        return if (withFallback.lowercase(Locale.ROOT).endsWith(EXTENSION)) withFallback else "$withFallback$EXTENSION"
    }

    internal fun isSupportedModelFile(name: String): Boolean {
        val lower = name.trim().lowercase(Locale.ROOT)
        return lower.endsWith(EXTENSION) && lower.length > EXTENSION.length
    }

    internal fun formatSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.0f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
            else -> "$safe B"
        }
    }
}
