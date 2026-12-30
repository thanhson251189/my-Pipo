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

data class VietnameseVoiceSpeaker(
    val id: Int,
    val name: String,
    val isMale: Boolean = false,
)

data class VietnameseVoicePreset(
    val id: String,
    val name: String,
    val downloadUrl: String,
    val approxSizeMb: Int,
    val summary: String,
    val recommended: Boolean = false,
    val speakers: List<VietnameseVoiceSpeaker> = emptyList(),
)

data class InstalledVietnameseVoice(
    val id: String,
    val name: String,
    val dirPath: String,
    val sizeBytes: Long,
)

data class ResolvedVietnameseVoiceFiles(
    val id: String,
    val modelPath: String,
    val tokensPath: String,
    val lexiconPath: String,
    val ruleFstPath: String?,
)

object VietnameseVoiceCatalog {
    const val LEXICON_VI_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/lexicon-vi.txt"
    const val VIETNAMESE_TN_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vietnamese-tn.tar.bz2"

    val presets: List<VietnameseVoicePreset> = listOf(
        VietnameseVoicePreset(
            id = "cake5-v4-int8",
            name = "Cake 5 giọng Việt (Khuyên dùng)",
            downloadUrl = "https://github.com/thanhson251189/my-Pipo/releases/download/tts-voices-v1/vits-piper-vi_VN-cake5-v4-int8.tar.bz2",
            approxSizeMb = 15,
            summary = "1 gói có sẵn 5 giọng (Ngọc Lan, Minh Anh, Quang Huy, Thu Hà, Yến Nhi — MIT), rất rõ dấu; chọn Quang Huy + Bé trai hoặc Yến Nhi/Minh Anh + Bé robot dễ thương rất hợp Pipo.",
            recommended = true,
            speakers = listOf(
                VietnameseVoiceSpeaker(id = 0, name = "Ngọc Lan", isMale = false),
                VietnameseVoiceSpeaker(id = 1, name = "Minh Anh", isMale = false),
                VietnameseVoiceSpeaker(id = 2, name = "Quang Huy (Nam)", isMale = true),
                VietnameseVoiceSpeaker(id = 3, name = "Thu Hà", isMale = false),
                VietnameseVoiceSpeaker(id = 4, name = "Yến Nhi", isMale = false),
            ),
        ),
        VietnameseVoicePreset(
            id = "mailinh-int8",
            name = "Mai Linh (Trẻ trung, dịu)",
            downloadUrl = "https://github.com/thanhson251189/my-Pipo/releases/download/tts-voices-v1/vits-piper-vi_VN-mailinh-int8.tar.bz2",
            approxSizeMb = 14,
            summary = "Giọng nữ trẻ từ bộ Piper_checkpoint (MIT), trong và ấm; hợp phong cách Bé robot dễ thương.",
        ),
        VietnameseVoicePreset(
            id = "vais1000-medium-int8",
            name = "Piper VAIS-1000 int8",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-vi_VN-vais1000-medium-int8.tar.bz2",
            approxSizeMb = 21,
            summary = "Nhẹ (~21 MB), rõ dấu tiếng Việt, tối ưu tốt cho CPU điện thoại.",
        ),
        VietnameseVoicePreset(
            id = "vais1000-medium",
            name = "Piper VAIS-1000 đầy đủ",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-vi_VN-vais1000-medium.tar.bz2",
            approxSizeMb = 64,
            summary = "Chất lượng gốc đầy đủ (~64 MB), sắc nét hơn nhưng nặng và nạp chậm hơn.",
        ),
        VietnameseVoicePreset(
            id = "25hours-single-low-int8",
            name = "Piper 25h Single int8 (Nhẹ)",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-vi_VN-25hours_single-low-int8.tar.bz2",
            approxSizeMb = 20,
            summary = "Phong cách đọc trầm ấm, gọn nhẹ (~20 MB), phù hợp để thử tông khác.",
        ),
    )

    fun presetById(id: String?): VietnameseVoicePreset? =
        if (id.isNullOrBlank()) null else presets.firstOrNull { it.id == id }

    fun isSpeakerMale(voiceId: String?, speakerId: Int): Boolean =
        presetById(voiceId)?.speakers?.firstOrNull { it.id == speakerId }?.isMale == true
}

/** Downloads, extracts, verifies, and manages offline Piper/VITS Vietnamese voice packs. */
object VietnameseVoiceStorage {
    private const val TAG = "PipoOfflineAI"
    private const val ROOT_DIR = "offline-tts"
    private const val SHARED_DIR = "shared"
    private const val VOICES_DIR = "voices"
    private const val LEXICON_FILE = "lexicon-vi.txt"
    private const val RULE_FST_FILE = "vietnamese_tn.fst"
    private const val TOKENS_FILE = "tokens.txt"
    private const val MIN_MODEL_BYTES = 1024L * 1024L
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

    @Volatile
    private var cachedLexiconWords: Set<String>? = null

    fun rootDir(context: Context): File = File(context.applicationContext.filesDir, ROOT_DIR).apply { mkdirs() }

    /**
     * Loads and caches lowercase words from the installed Vietnamese TTS lexicon so mixed
     * VI/EN sentences can route English words (missing from Piper's lexicon) to English TTS.
     */
    fun loadVietnameseLexiconWords(context: Context): Set<String> {
        cachedLexiconWords?.let { return it }
        val lexiconFile = File(sharedDir(context), LEXICON_FILE)
        if (!lexiconFile.isFile || lexiconFile.length() == 0L) return emptySet()
        return synchronized(this) {
            cachedLexiconWords?.let { return it }
            val loaded = runCatching {
                lexiconFile.useLines(Charsets.UTF_8) { lines ->
                    lines.mapNotNull { line ->
                        line.trimStart().substringBefore(' ').substringBefore('\t')
                            .lowercase(Locale.ROOT)
                            .takeIf { it.isNotEmpty() }
                    }.toHashSet()
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to read Vietnamese lexicon: ${e.javaClass.simpleName}")
            }.getOrDefault(emptySet())
            if (loaded.isNotEmpty()) cachedLexiconWords = loaded
            loaded
        }
    }

    private fun sharedDir(context: Context): File = File(rootDir(context), SHARED_DIR).apply { mkdirs() }

    private fun voicesDir(context: Context): File = File(rootDir(context), VOICES_DIR).apply { mkdirs() }

    private fun presetFor(id: String): VietnameseVoicePreset? =
        VietnameseVoiceCatalog.presets.firstOrNull { it.id == id }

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

    fun listInstalled(context: Context): List<InstalledVietnameseVoice> {
        val dir = voicesDir(context)
        return dir.listFiles()
            ?.filter { it.isDirectory && !it.name.endsWith(".tmp") }
            ?.mapNotNull { voiceDir ->
                val files = resolveInstalled(context, voiceDir.name) ?: return@mapNotNull null
                val totalBytes = voiceDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                val label = presetFor(voiceDir.name)?.name ?: files.id
                InstalledVietnameseVoice(
                    id = voiceDir.name,
                    name = label,
                    dirPath = voiceDir.absolutePath,
                    sizeBytes = totalBytes,
                )
            }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            .orEmpty()
    }

    fun resolveInstalled(context: Context, voiceId: String?): ResolvedVietnameseVoiceFiles? {
        if (voiceId.isNullOrBlank()) return null
        val safeId = sanitizeId(voiceId)
        val voiceDir = File(voicesDir(context), safeId)
        if (!voiceDir.isDirectory) return null
        val modelFile = voiceDir.listFiles()
            ?.firstOrNull { it.isFile && it.name.endsWith(".onnx", ignoreCase = true) && it.length() >= MIN_MODEL_BYTES }
            ?: return null
        val tokensFile = File(voiceDir, TOKENS_FILE)
        if (!tokensFile.isFile || tokensFile.length() == 0L) return null
        val shared = sharedDir(context)
        val lexiconFile = File(shared, LEXICON_FILE)
        if (!lexiconFile.isFile || lexiconFile.length() == 0L) return null
        val fstFile = File(shared, RULE_FST_FILE).takeIf { it.isFile && it.length() > 0L }
        return ResolvedVietnameseVoiceFiles(
            id = safeId,
            modelPath = modelFile.absolutePath,
            tokensPath = tokensFile.absolutePath,
            lexiconPath = lexiconFile.absolutePath,
            ruleFstPath = fstFile?.absolutePath,
        )
    }

    fun downloadPreset(context: Context, preset: VietnameseVoicePreset) {
        if (isBusy()) return
        val app = context.applicationContext
        activeJob = scope.launch {
            val safeId = sanitizeId(preset.id)
            val shared = sharedDir(app)
            val voiceTarget = File(voicesDir(app), safeId)
            val voiceTmpDir = File(voicesDir(app), "$safeId.tmp")
            val archiveTmp = File(rootDir(app), "$safeId.tar.bz2.part")
            val lexiconTarget = File(shared, LEXICON_FILE)
            val lexiconTmp = File(shared, "$LEXICON_FILE.part")
            val tnArchiveTmp = File(shared, "vietnamese-tn.tar.bz2.part")
            val tnTmpDir = File(shared, "tn.tmp")
            activeTempFiles = listOf(voiceTmpDir, archiveTmp, lexiconTmp, tnArchiveTmp, tnTmpDir)
            try {
                if (!lexiconTarget.isFile || lexiconTarget.length() == 0L) {
                    downloadFile(
                        url = VietnameseVoiceCatalog.LEXICON_VI_URL,
                        target = lexiconTmp,
                        label = "Đang tải từ điển tiếng Việt",
                    )
                    replaceFileAtomically(lexiconTmp, lexiconTarget)
                    cachedLexiconWords = null
                }

                val fstTarget = File(shared, RULE_FST_FILE)
                if (!fstTarget.isFile || fstTarget.length() == 0L) {
                    downloadFile(
                        url = VietnameseVoiceCatalog.VIETNAMESE_TN_URL,
                        target = tnArchiveTmp,
                        label = "Đang tải quy tắc đọc số/ngày",
                    )
                    tnTmpDir.deleteRecursively()
                    tnTmpDir.mkdirs()
                    extractTarBz2(tnArchiveTmp, tnTmpDir, includePredicate = { entry -> shouldExtractSharedEntry(entry) })
                    val extractedFst = tnTmpDir.listFiles()
                        ?.firstOrNull { it.isFile && it.name.equals(RULE_FST_FILE, ignoreCase = true) }
                    if (extractedFst != null && extractedFst.length() > 0L) {
                        replaceFileAtomically(extractedFst, fstTarget)
                    }
                    tnArchiveTmp.delete()
                    tnTmpDir.deleteRecursively()
                }

                downloadFile(
                    url = preset.downloadUrl,
                    target = archiveTmp,
                    label = "Đang tải ${preset.name}",
                )

                coroutineContext.ensureActive()
                _state.value = TransferState.Working("Đang giải nén ${preset.name}", null, 0L, null)
                voiceTmpDir.deleteRecursively()
                voiceTmpDir.mkdirs()
                extractTarBz2(archiveTmp, voiceTmpDir, includePredicate = { entry -> shouldExtractArchiveEntry(entry) })
                archiveTmp.delete()

                val hasModel = voiceTmpDir.listFiles()?.any {
                    it.isFile && it.name.endsWith(".onnx", ignoreCase = true) && it.length() >= MIN_MODEL_BYTES
                } == true
                val hasTokens = File(voiceTmpDir, TOKENS_FILE).let { it.isFile && it.length() > 0L }
                if (!hasModel || !hasTokens) {
                    throw IllegalStateException("Gói giọng tải về thiếu file .onnx hoặc tokens.txt.")
                }

                replaceDirAtomically(voiceTmpDir, voiceTarget)
                activateVoice(app, safeId, preset.name)
                _state.value = TransferState.Idle
            } catch (_: CancellationException) {
                activeTempFiles.forEach { it.deleteRecursively() }
                _state.value = TransferState.Idle
            } catch (e: Exception) {
                Log.w(TAG, "Vietnamese voice download failed for ${preset.id}: ${e.javaClass.simpleName}: ${e.message}")
                activeTempFiles.forEach { it.deleteRecursively() }
                _state.value = TransferState.Error("Không tải được gói giọng: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                activeTempFiles = emptyList()
                activeJob = null
            }
        }
    }

    fun selectVoice(context: Context, voiceId: String, displayName: String) {
        val app = context.applicationContext
        if (resolveInstalled(app, voiceId) == null) return
        activateVoice(app, sanitizeId(voiceId), displayName)
    }

    fun deleteVoice(context: Context, voiceId: String) {
        val app = context.applicationContext
        val safeId = sanitizeId(voiceId)
        val current = OfflineAiPrefs.read(app)
        if (current.activeViVoiceId == safeId) {
            SherpaVietnameseTtsEngine.unload()
            OfflineAiPrefs.update(app) {
                it.copy(activeViVoiceId = null, activeViVoiceName = null)
            }
        }
        val dir = File(voicesDir(app), safeId)
        if (dir.exists() && !dir.deleteRecursively()) {
            Log.w(TAG, "Failed to delete Vietnamese voice directory at ${dir.absolutePath}")
        }
    }

    private fun activateVoice(context: Context, voiceId: String, displayName: String) {
        val current = OfflineAiPrefs.read(context)
        if (current.activeViVoiceId != voiceId) {
            SherpaVietnameseTtsEngine.unload()
        }
        val speakers = VietnameseVoiceCatalog.presetById(voiceId)?.speakers.orEmpty()
        val safeSpeakerId = if (speakers.any { it.id == current.activeViSpeakerId }) current.activeViSpeakerId else 0
        OfflineAiPrefs.update(context) {
            it.copy(
                activeViVoiceId = voiceId,
                activeViVoiceName = displayName,
                activeViSpeakerId = safeSpeakerId,
            )
        }
        SherpaVietnameseTtsEngine.warmUpInBackground(context)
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
                "Chỉ hỗ trợ tải gói giọng qua HTTPS."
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
        throw IllegalStateException("Quá nhiều lần chuyển hướng khi tải gói giọng.")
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

    private suspend fun extractTarBz2(
        archiveFile: File,
        targetDir: File,
        includePredicate: (String) -> Boolean,
    ) {
        BufferedInputStream(archiveFile.inputStream()).use { buf ->
            BZip2CompressorInputStream(buf).use { bz ->
                TarArchiveInputStream(bz).use { tar ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val entry = tar.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val name = entry.name
                        if (!includePredicate(name)) continue
                        val outFile = resolveSafeArchiveTarget(targetDir, flattenEntryName(name))
                            ?: throw IllegalStateException("Tên file không an toàn trong gói tải về: $name")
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
            throw IllegalStateException("Không thể thay thế thư mục giọng cũ.")
        }
        if (!tmpDir.renameTo(targetDir)) {
            tmpDir.copyRecursively(targetDir, overwrite = true)
            tmpDir.deleteRecursively()
        }
    }

    internal fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.', '_').ifEmpty { "voice" }

    internal fun shouldExtractArchiveEntry(entryName: String): Boolean {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        if (normalized.isBlank() || normalized.contains("..")) return false
        val lower = normalized.lowercase(Locale.ROOT)
        // sherpa-onnx v2.0.4 uses lexicon-vi.txt instead of espeak-ng-data/.
        if (lower.contains("/espeak-ng-data/") || lower.startsWith("espeak-ng-data/")) return false
        val base = lower.substringAfterLast('/')
        return base.endsWith(".onnx") ||
            base.endsWith(".onnx.json") ||
            base.endsWith(".fst") ||
            base == TOKENS_FILE
    }

    internal fun shouldExtractSharedEntry(entryName: String): Boolean {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        if (normalized.isBlank() || normalized.contains("..")) return false
        return normalized.substringAfterLast('/').lowercase(Locale.ROOT).endsWith(".fst")
    }

    private fun flattenEntryName(entryName: String): String =
        entryName.replace('\\', '/').substringAfterLast('/')

    /** Prevents ZipSlip / path traversal when extracting tar archives. */
    internal fun resolveSafeArchiveTarget(targetDir: File, entryRelativePath: String): File? {
        if (entryRelativePath.isBlank()) return null
        val normalized = entryRelativePath.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.contains("..")) return null
        val canonicalBase = targetDir.canonicalFile
        val candidate = File(canonicalBase, normalized).canonicalFile
        val basePrefix = canonicalBase.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        return candidate.takeIf { it.path.startsWith(basePrefix) }
    }
}
