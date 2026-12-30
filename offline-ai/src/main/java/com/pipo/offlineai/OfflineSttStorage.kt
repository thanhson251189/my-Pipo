package com.pipo.offlineai

import android.content.Context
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
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.coroutineContext

enum class OfflineSttEngineType {
    WHISPER,
    TRANSDUCER,
}

data class OfflineSttPreset(
    val id: String,
    val name: String,
    val downloadUrl: String,
    val approxSizeMb: Int,
    val approxDiskMb: Int,
    val engineType: OfflineSttEngineType,
    val supportsEnglish: Boolean,
    val supportsVietnamese: Boolean,
    val summary: String,
    val recommended: Boolean = false,
)

data class InstalledSttModel(
    val id: String,
    val name: String,
    val dirPath: String,
    val sizeBytes: Long,
)

data class ResolvedSttFiles(
    val id: String,
    val engineType: OfflineSttEngineType,
    val vadModelPath: String,
    val tokensPath: String,
    val encoderPath: String,
    val decoderPath: String,
    val joinerPath: String?,
    val supportsEnglish: Boolean,
    val supportsVietnamese: Boolean,
)

object OfflineSttCatalog {
    const val SILERO_VAD_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"

    val presets: List<OfflineSttPreset> = listOf(
        OfflineSttPreset(
            id = "zipformer-vi-30m-int8",
            name = "Zipformer Tiếng Việt 30M (Chuẩn VN · Siêu nhanh)",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-zipformer-vi-30M-int8-2026-02-09.tar.bz2",
            approxSizeMb = 25,
            approxDiskMb = 33,
            engineType = OfflineSttEngineType.TRANSDUCER,
            supportsEnglish = false,
            supportsVietnamese = true,
            summary = "Nhận diện tiếng Việt chính xác hơn hẳn Whisper, rất nhẹ (~33 MB). Tự phối hợp với Whisper khi chuyển sang Tiếng Anh.",
            recommended = true,
        ),
        OfflineSttPreset(
            id = "whisper-base-multilingual",
            name = "Whisper Base (Tiếng Anh tốt · Song ngữ)",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2",
            approxSizeMb = 198,
            approxDiskMb = 160,
            engineType = OfflineSttEngineType.WHISPER,
            supportsEnglish = true,
            supportsVietnamese = true,
            summary = "Tốt cho Tiếng Anh và giọng bé song ngữ. Nói tiếng Việt nên cài kèm Zipformer 30M (app tự chọn theo ngôn ngữ nói). Sau giải nén giữ bản int8 (~160 MB).",
        ),
        OfflineSttPreset(
            id = "whisper-tiny-multilingual",
            name = "Whisper Tiny (Tiếng Anh nhẹ · Song ngữ)",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2",
            approxSizeMb = 111,
            approxDiskMb = 99,
            engineType = OfflineSttEngineType.WHISPER,
            supportsEnglish = true,
            supportsVietnamese = true,
            summary = "Tốt cho Tiếng Anh và nhẹ máy (~99 MB int8). Tiếng Việt kém hơn Zipformer; nên cài kèm Zipformer 30M để app tự chọn theo ngôn ngữ.",
        ),
    )

    fun presetById(id: String?): OfflineSttPreset? =
        if (id.isNullOrBlank()) null else presets.firstOrNull { it.id == id }
}

/** Downloads, prunes to int8, validates, and manages offline Sherpa-ONNX VAD and ASR models. */
object OfflineSttStorage {
    private const val TAG = "PipoOfflineAI"
    private const val ROOT_DIR = "offline-stt"
    private const val SHARED_DIR = "shared"
    private const val MODELS_DIR = "models"
    private const val VAD_FILE = "silero_vad.onnx"
    private const val MIN_VAD_BYTES = 100L * 1024L
    private const val MAX_REDIRECTS = 5
    private const val BUFFER_SIZE = 64 * 1024
    private const val PROGRESS_UPDATE_BYTES = 256L * 1024L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<TransferState>(TransferState.Idle)
    val state: StateFlow<TransferState> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var activeTempFiles: List<File> = emptyList()

    fun rootDir(context: Context): File = File(context.applicationContext.filesDir, ROOT_DIR).apply { mkdirs() }

    private fun sharedDir(context: Context): File = File(rootDir(context), SHARED_DIR).apply { mkdirs() }

    private fun modelsDir(context: Context): File = File(rootDir(context), MODELS_DIR).apply { mkdirs() }

    fun isBusy(): Boolean = _state.value is TransferState.Working

    fun clearError() {
        if (_state.value is TransferState.Error) {
            _state.value = TransferState.Idle
        }
    }

    fun cancelTransfer() {
        activeJob?.cancel()
        activeJob = null
        activeTempFiles.forEach { it.deleteRecursively() }
        activeTempFiles = emptyList()
        _state.value = TransferState.Idle
    }

    fun resolveVadPath(context: Context): String? {
        val vadFile = File(sharedDir(context), VAD_FILE)
        return vadFile.takeIf { it.isFile && it.length() >= MIN_VAD_BYTES }?.absolutePath
    }

    fun listInstalled(context: Context): List<InstalledSttModel> {
        val dir = modelsDir(context)
        return dir.listFiles()
            ?.filter { it.isDirectory && !it.name.endsWith(".tmp") }
            ?.mapNotNull { modelDir ->
                val preset = OfflineSttCatalog.presetById(modelDir.name) ?: return@mapNotNull null
                if (resolveModelFilesInDir(modelDir, preset.engineType) == null) return@mapNotNull null
                val totalBytes = modelDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                InstalledSttModel(
                    id = modelDir.name,
                    name = preset.name,
                    dirPath = modelDir.absolutePath,
                    sizeBytes = totalBytes,
                )
            }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            .orEmpty()
    }

    fun listInstalledIds(context: Context): Set<String> =
        listInstalled(context).mapTo(linkedSetOf()) { it.id }

    fun resolveInstalled(context: Context, preferredId: String?): ResolvedSttFiles? {
        val vadPath = resolveVadPath(context) ?: return null
        val safeId = preferredId?.takeIf { it.isNotBlank() }?.let(::sanitizeId) ?: return null
        val preset = OfflineSttCatalog.presetById(safeId) ?: return null
        val modelDir = File(modelsDir(context), safeId)
        val matched = resolveModelFilesInDir(modelDir, preset.engineType) ?: return null
        return ResolvedSttFiles(
            id = safeId,
            engineType = preset.engineType,
            vadModelPath = vadPath,
            tokensPath = matched.tokensPath,
            encoderPath = matched.encoderPath,
            decoderPath = matched.decoderPath,
            joinerPath = matched.joinerPath,
            supportsEnglish = preset.supportsEnglish,
            supportsVietnamese = preset.supportsVietnamese,
        )
    }

    fun downloadPreset(context: Context, preset: OfflineSttPreset) {
        if (isBusy()) return
        val app = context.applicationContext
        activeJob = scope.launch {
            val safeId = sanitizeId(preset.id)
            val shared = sharedDir(app)
            val vadTarget = File(shared, VAD_FILE)
            val vadTmp = File(shared, "$VAD_FILE.part")
            val archiveTmp = File(rootDir(app), "$safeId.tar.bz2.part")
            val stageDir = File(modelsDir(app), "$safeId.tmp")
            val targetDir = File(modelsDir(app), safeId)
            activeTempFiles = listOf(vadTmp, archiveTmp, stageDir)
            try {
                if (!vadTarget.isFile || vadTarget.length() < MIN_VAD_BYTES) {
                    downloadFile(
                        url = OfflineSttCatalog.SILERO_VAD_URL,
                        target = vadTmp,
                        label = "Đang tải bộ phát hiện giọng nói (Silero VAD)",
                    )
                    if (vadTmp.length() < MIN_VAD_BYTES) {
                        throw IllegalStateException("File Silero VAD tải về không hợp lệ.")
                    }
                    replaceFileAtomically(vadTmp, vadTarget)
                }

                downloadFile(
                    url = preset.downloadUrl,
                    target = archiveTmp,
                    label = "Đang tải ${preset.name}",
                )

                coroutineContext.ensureActive()
                _state.value = TransferState.Working("Đang giải nén ${preset.name}", null, 0L, null)
                stageDir.deleteRecursively()
                stageDir.mkdirs()
                extractTarBz2(archiveTmp, stageDir)
                archiveTmp.delete()

                // Remove larger fp32 copies when quantized int8 siblings exist to save phone storage.
                pruneFp32Duplicates(stageDir)

                if (resolveModelFilesInDir(stageDir, preset.engineType) == null) {
                    throw IllegalStateException("Gói model tải về thiếu encoder, decoder hoặc tokens.txt.")
                }

                replaceDirAtomically(stageDir, targetDir)
                activateModel(app, safeId, preset.name)
                _state.value = TransferState.Idle
            } catch (_: CancellationException) {
                activeTempFiles.forEach { it.deleteRecursively() }
                _state.value = TransferState.Idle
            } catch (e: Exception) {
                Log.w(TAG, "Offline STT download failed for ${preset.id}: ${e.javaClass.simpleName}: ${e.message}")
                activeTempFiles.forEach { it.deleteRecursively() }
                _state.value = TransferState.Error("Không tải được gói nghe offline: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                activeTempFiles = emptyList()
                activeJob = null
            }
        }
    }

    fun selectModel(context: Context, modelId: String, displayName: String) {
        val app = context.applicationContext
        if (resolveInstalled(app, modelId) == null) return
        activateModel(app, sanitizeId(modelId), displayName)
    }

    fun deleteModel(context: Context, modelId: String) {
        val app = context.applicationContext
        val safeId = sanitizeId(modelId)
        val current = OfflineAiPrefs.read(app)
        if (current.activeSttModelId == safeId) {
            TwoWayVoiceController.stop()
            SherpaOfflineSttEngine.unloadAsync()
            OfflineAiPrefs.update(app) {
                it.copy(activeSttModelId = null, activeSttModelName = null)
            }
        }
        val dir = File(modelsDir(app), safeId)
        if (dir.exists() && !dir.deleteRecursively()) {
            Log.w(TAG, "Failed to delete offline STT model directory at ${dir.absolutePath}")
        }
    }

    private fun activateModel(context: Context, modelId: String, displayName: String) {
        val current = OfflineAiPrefs.read(context)
        if (current.activeSttModelId != modelId) {
            SherpaOfflineSttEngine.unloadAsync()
        }
        OfflineAiPrefs.update(context) {
            it.copy(
                activeSttModelId = modelId,
                activeSttModelName = displayName,
                offlineSttEnabled = true,
            )
        }
        SherpaOfflineSttEngine.warmUpInBackground(context)
    }

    private suspend fun downloadFile(url: String, target: File, label: String) {
        target.parentFile?.mkdirs()
        _state.value = TransferState.Working(label, 0, 0L, null)
        val conn = openWithRedirects(url)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Máy chủ trả về HTTP $code")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L }
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    copyWithProgress(input, output, total, label)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openWithRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            val url = URL(currentUrl)
            require(url.protocol.equals("https", ignoreCase = true)) {
                "Chỉ hỗ trợ tải gói nghe offline qua HTTPS."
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
        throw IllegalStateException("Quá nhiều lần chuyển hướng khi tải gói nghe offline.")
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

    private suspend fun extractTarBz2(archiveFile: File, targetDir: File) {
        BufferedInputStream(archiveFile.inputStream()).use { buf ->
            BZip2CompressorInputStream(buf).use { bz ->
                TarArchiveInputStream(bz).use { tar ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val entry = tar.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val name = entry.name
                        if (!isSafeArchiveEntry(name)) {
                            throw IllegalStateException("Tên file không an toàn trong gói tải về: $name")
                        }
                        if (!shouldExtractSttEntry(name)) continue
                        val baseName = name.replace('\\', '/').substringAfterLast('/')
                        val outFile = File(targetDir, baseName)
                        val canonicalBase = targetDir.canonicalFile.path.let {
                            if (it.endsWith(File.separator)) it else it + File.separator
                        }
                        if (!outFile.canonicalFile.path.startsWith(canonicalBase)) {
                            throw IllegalStateException("Đường dẫn giải nén vượt khỏi thư mục đích: $name")
                        }
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out ->
                            tar.copyTo(out, BUFFER_SIZE)
                        }
                    }
                }
            }
        }
    }

    private fun replaceFileAtomically(tmp: File, target: File) {
        target.parentFile?.mkdirs()
        if (target.exists() && !target.delete()) {
            throw IllegalStateException("Không thể ghi đè file cũ: ${target.name}")
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun replaceDirAtomically(tmpDir: File, targetDir: File) {
        if (targetDir.exists() && !targetDir.deleteRecursively()) {
            throw IllegalStateException("Không thể thay thế thư mục model cũ.")
        }
        if (!tmpDir.renameTo(targetDir)) {
            tmpDir.copyRecursively(targetDir, overwrite = true)
            tmpDir.deleteRecursively()
        }
    }

    internal data class MatchedSttFiles(
        val tokensPath: String,
        val encoderPath: String,
        val decoderPath: String,
        val joinerPath: String?,
    )

    internal fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.', '_').ifEmpty { "stt" }

    internal fun isSafeArchiveEntry(entryName: String): Boolean {
        val normalized = entryName.replace('\\', '/')
        if (normalized.isBlank() || normalized.startsWith("/")) return false
        return normalized.split('/').none { it == ".." }
    }

    internal fun shouldExtractSttEntry(entryName: String): Boolean {
        if (!isSafeArchiveEntry(entryName)) return false
        val lower = entryName.replace('\\', '/').lowercase(Locale.ROOT)
        if (lower.contains("/test_wavs/") || lower.startsWith("test_wavs/")) return false
        val base = lower.substringAfterLast('/')
        if (base.endsWith(".wav") || base.endsWith(".md") || base.endsWith(".sh")) return false
        if (base.endsWith(".txt")) return base.endsWith("tokens.txt")
        return base.endsWith(".onnx") || base.endsWith(".model")
    }

    internal fun pruneFp32Duplicates(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        val int8Files = files.filter { it.name.endsWith(".int8.onnx", ignoreCase = true) }
        for (int8 in int8Files) {
            val fp32Name = int8.name.substring(0, int8.name.length - ".int8.onnx".length) + ".onnx"
            val fp32 = files.firstOrNull { it.name.equals(fp32Name, ignoreCase = true) }
            if (fp32 != null && fp32.exists() && !fp32.delete()) {
                Log.w(TAG, "Could not delete duplicate fp32 STT file: ${fp32.name}")
            }
        }
    }

    internal fun resolveModelFilesInDir(dir: File, engineType: OfflineSttEngineType): MatchedSttFiles? {
        if (!dir.isDirectory) return null
        val files = dir.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()
        fun pickOnnx(keyword: String): File? = files
            .filter {
                val lower = it.name.lowercase(Locale.ROOT)
                lower.endsWith(".onnx") && lower.contains(keyword)
            }
            .sortedBy { if (it.name.endsWith(".int8.onnx", ignoreCase = true)) 0 else 1 }
            .firstOrNull()

        val tokens = files.firstOrNull { it.name.lowercase(Locale.ROOT).endsWith("tokens.txt") } ?: return null
        val encoder = pickOnnx("encoder") ?: return null
        val decoder = pickOnnx("decoder") ?: return null
        val joiner = if (engineType == OfflineSttEngineType.TRANSDUCER) {
            pickOnnx("joiner") ?: return null
        } else {
            null
        }
        return MatchedSttFiles(
            tokensPath = tokens.absolutePath,
            encoderPath = encoder.absolutePath,
            decoderPath = decoder.absolutePath,
            joinerPath = joiner?.absolutePath,
        )
    }
}
