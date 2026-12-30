package com.pipo.offlineai

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class ModelCapabilities(
    val supportsVision: Boolean = false,
    val maxContextTokens: Int = LiteRtLmEngine.MAX_CONTEXT_TOKENS,
)

sealed interface EngineStatus {
    data object Idle : EngineStatus
    data object Loading : EngineStatus
    data class Ready(val backendLabel: String) : EngineStatus
    data class Error(val message: String) : EngineStatus
}

/** Singleton LiteRT-LM runner with KV-cache reuse, GPU RAM safety guard, streaming, and multimodal Vision. */
object LiteRtLmEngine : OfflineTextEngine {
    private const val TAG = "PipoOfflineAI"
    internal const val MAX_CONTEXT_TOKENS = 2048
    private const val CPU_THREADS = 4
    private const val MAX_SESSION_TURNS = 6
    private const val GPU_SAFE_MODEL_BYTES = 1100L * 1024L * 1024L
    private const val GPU_HIGH_RAM_DEVICE_BYTES = 10L * 1024L * 1024L * 1024L
    private const val WARMUP_MIN_AVAIL_RAM_BYTES = 1500L * 1024L * 1024L

    private val mutex = Mutex()
    private val warmupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var warmupJob: Job? = null
    private val _status = MutableStateFlow<EngineStatus>(EngineStatus.Idle)
    val status: StateFlow<EngineStatus> = _status.asStateFlow()
    private val _thinking = MutableStateFlow(false)
    val thinking: StateFlow<Boolean> = _thinking.asStateFlow()
    private val capabilitiesCache = ConcurrentHashMap<String, ModelCapabilities>()

    private var activeEngine: Engine? = null
    private var loadedModelPath: String? = null
    private var loadedAccelerator: Accelerator? = null
    private var activeBackendLabel: String = ""
    @Volatile private var gpuUnavailable: Boolean = false
    @Volatile private var pendingUnload: Boolean = false

    private var activeConversation: Conversation? = null
    private var activeSessionKey: String? = null
    private var activeSessionTurns: Int = 0

    override suspend fun generate(
        context: Context,
        request: GenerationRequest,
        onPartial: ((String) -> Unit)?,
    ): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val app = context.applicationContext
            val settings = OfflineAiPrefs.read(app)
            val modelPath = settings.activeModelPath
            if (!settings.enabled || modelPath.isNullOrBlank()) {
                return@withLock Result.failure(IllegalStateException("Offline AI is not enabled."))
            }
            val modelFile = File(modelPath)
            if (!modelFile.isFile) {
                val msg = "Không tìm thấy file model trên máy."
                _status.value = EngineStatus.Error(msg)
                return@withLock Result.failure(IllegalStateException(msg))
            }

            _thinking.value = true
            try {
                val engine = ensureEngineLocked(app, modelFile, settings.accelerator)
                val reply = runChatTurnWithGpuFallbackLocked(app, modelFile, settings.accelerator, engine, request, onPartial)

                if (request.sessionKey != null && activeConversation != null) {
                    activeSessionTurns += 1
                } else {
                    closeConversationLocked()
                }

                if (reply.isBlank()) {
                    Result.failure(IllegalStateException("Model returned an empty reply."))
                } else {
                    Result.success(reply)
                }
            } catch (ce: CancellationException) {
                closeConversationLocked()
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Inference failed: ${e.javaClass.simpleName}: ${e.message}")
                closeConversationLocked()
                _status.value = EngineStatus.Error("Lỗi khi chạy model: ${e.javaClass.simpleName}")
                Result.failure(e)
            } finally {
                _thinking.value = false
            }
        }
    }

    override suspend fun generateWithImage(
        context: Context,
        systemPrompt: String,
        userPrompt: String,
        imageBytes: ByteArray,
        maxTokens: Int,
    ): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val app = context.applicationContext
            val settings = OfflineAiPrefs.read(app)
            val modelPath = settings.activeModelPath
            if (!settings.enabled || modelPath.isNullOrBlank()) {
                return@withLock Result.failure(IllegalStateException("Offline AI is not enabled."))
            }
            val modelFile = File(modelPath)
            if (!modelFile.isFile) {
                return@withLock Result.failure(IllegalStateException("Model file not found."))
            }
            val caps = inspectModel(modelPath)
            if (!caps.supportsVision) {
                return@withLock Result.failure(UnsupportedOperationException("Active model does not support vision."))
            }

            _thinking.value = true
            try {
                // Free the chat KV-cache before allocating image buffers in RAM.
                closeConversationLocked()
                val engine = ensureEngineLocked(app, modelFile, settings.accelerator)
                val config = ConversationConfig(
                    systemInstruction = Contents.of(systemPrompt),
                    samplerConfig = SamplerConfig(
                        topK = 40,
                        topP = 0.9,
                        temperature = 0.5,
                        seed = 0,
                    ),
                    maxOutputToken = maxTokens.coerceIn(32, 320),
                    extraContext = mapOf("enable_thinking" to false),
                    thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
                )
                val t0 = System.currentTimeMillis()
                val message = Message.user(
                    Contents.of(
                        Content.ImageBytes(imageBytes),
                        Content.Text(userPrompt),
                    )
                )
                val reply = engine.createConversation(config).use { conversation ->
                    val out = StringBuilder()
                    conversation.sendMessageAsync(message).collect { chunk ->
                        out.append(extractText(chunk))
                    }
                    out.toString().trim()
                }
                val elapsedMs = System.currentTimeMillis() - t0
                if (reply.isBlank()) {
                    Log.w(TAG, "Vision returned an empty reply on $activeBackendLabel in ${elapsedMs}ms")
                    Result.failure(IllegalStateException("Vision returned an empty reply."))
                } else {
                    Log.i(TAG, "Vision generated ${reply.length} chars on $activeBackendLabel in ${elapsedMs}ms")
                    Result.success(reply)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Vision inference failed: ${e.javaClass.simpleName}: ${e.message}")
                Result.failure(e)
            } finally {
                _thinking.value = false
            }
        }
    }

    override fun supportsVision(context: Context): Boolean {
        val path = OfflineAiPrefs.read(context.applicationContext).activeModelPath ?: return false
        return if (File(path).isFile) inspectModel(path).supportsVision else false
    }

    override fun resetConversation() {
        if (mutex.tryLock()) {
            try {
                closeConversationLocked()
            } finally {
                mutex.unlock()
            }
        } else {
            // Defer close safely without blocking the UI thread if inference is currently running.
            activeSessionKey = null
            activeSessionTurns = MAX_SESSION_TURNS
        }
    }

    /** Preloads the active model off the main thread after startup when enough RAM is free. */
    fun warmUpInBackground(context: Context, delayMs: Long = 1500L) {
        val app = context.applicationContext
        val settings = OfflineAiPrefs.read(app)
        val modelPath = settings.activeModelPath
        if (!settings.enabled || modelPath.isNullOrBlank()) return
        if (activeEngine != null && loadedModelPath == modelPath && loadedAccelerator == settings.accelerator) return
        if (warmupJob?.isActive == true) return
        val modelFile = File(modelPath)
        if (!modelFile.isFile) return

        warmupJob = warmupScope.launch {
            try {
                if (delayMs > 0L) delay(delayMs)
                val mem = memoryInfo(app)
                if (mem != null && (mem.lowMemory || mem.availMem < WARMUP_MIN_AVAIL_RAM_BYTES)) {
                    Log.i(TAG, "Skipping background pre-warm: low available RAM (${mem.availMem / (1024 * 1024)} MB)")
                    return@launch
                }
                mutex.withLock {
                    val latest = OfflineAiPrefs.read(app)
                    val latestPath = latest.activeModelPath ?: return@withLock
                    if (!latest.enabled || latestPath != modelPath) return@withLock
                    if (activeEngine != null && loadedModelPath == latestPath && loadedAccelerator == latest.accelerator) {
                        return@withLock
                    }
                    ensureEngineLocked(app, File(latestPath), latest.accelerator)
                    Log.i(TAG, "Background pre-warm completed on $activeBackendLabel")
                }
            } catch (_: CancellationException) {
                // Cancelled by unload or shutdown.
            } catch (e: Exception) {
                Log.w(TAG, "Background pre-warm failed: ${e.javaClass.simpleName}")
            } finally {
                warmupJob = null
            }
        }
    }

    override fun unload() {
        warmupJob?.cancel()
        warmupJob = null
        if (mutex.tryLock()) {
            try {
                pendingUnload = false
                unloadLocked()
            } finally {
                mutex.unlock()
            }
        } else {
            // Defer close until the in-flight JNI inference/warm-up releases the mutex.
            pendingUnload = true
            activeSessionKey = null
            activeSessionTurns = MAX_SESSION_TURNS
            warmupScope.launch {
                mutex.withLock {
                    if (pendingUnload) {
                        pendingUnload = false
                        unloadLocked()
                    }
                }
            }
        }
    }

    private fun unloadLocked() {
        closeConversationLocked()
        val toClose = activeEngine
        activeEngine = null
        loadedModelPath = null
        loadedAccelerator = null
        activeBackendLabel = ""
        _status.value = EngineStatus.Idle
        runCatching { toClose?.close() }.onFailure {
            Log.w(TAG, "Failed to close LiteRT-LM engine: ${it.javaClass.simpleName}")
        }
    }

    fun inspectModel(modelPath: String): ModelCapabilities {
        capabilitiesCache[modelPath]?.let { return it }
        val file = File(modelPath)
        if (!file.isFile) return ModelCapabilities()
        val caps = runCatching {
            ModelInfo.from(modelPath).use { info ->
                val maxCtx = info.maxContextTokens().takeIf { it > 0 } ?: MAX_CONTEXT_TOKENS
                ModelCapabilities(
                    supportsVision = info.inputModalities().vision,
                    maxContextTokens = maxCtx,
                )
            }
        }.onFailure { e ->
            Log.w(TAG, "ModelInfo inspection failed (${e.javaClass.simpleName}); using text defaults.")
        }.getOrElse {
            ModelCapabilities(supportsVision = looksLikeVisionModelName(file.name))
        }
        capabilitiesCache[modelPath] = caps
        return caps
    }

    // Large q8 models double their RAM footprint under OpenCL/Mali GPU drivers and trigger lmkd on 8 GB phones.
    internal fun shouldAllowGpu(modelSizeBytes: Long, totalRamBytes: Long): Boolean {
        if (totalRamBytes > 0L && totalRamBytes < GPU_HIGH_RAM_DEVICE_BYTES && modelSizeBytes > GPU_SAFE_MODEL_BYTES) {
            return false
        }
        return true
    }

    private fun looksLikeVisionModelName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("-vl") || lower.contains("vlm") || lower.contains("gemma-4")
    }

    private fun memoryInfo(context: Context): ActivityManager.MemoryInfo? = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@runCatching null
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        info
    }.getOrNull()

    private fun totalRamBytes(context: Context): Long = memoryInfo(context)?.totalMem ?: 0L

    private fun createChatConversationLocked(
        engine: Engine,
        request: GenerationRequest,
        maxHistory: Int,
    ): Conversation {
        val trimmedHistory = if (maxHistory > 0) request.history.takeLast(maxHistory) else emptyList()
        val initialMessages = trimmedHistory.flatMap { turn ->
            listOf(Message.user(turn.user), Message.model(turn.assistant))
        }
        val config = ConversationConfig(
            systemInstruction = Contents.of(request.systemPrompt),
            initialMessages = initialMessages,
            samplerConfig = SamplerConfig(
                topK = 40,
                topP = 0.9,
                temperature = request.temperature.toDouble().coerceIn(0.0, 2.0),
                seed = 0,
            ),
            maxOutputToken = request.maxTokens.coerceIn(32, 512),
            // Disable reasoning traces on Qwen3 / thinking models so Pipo replies fast.
            extraContext = mapOf("enable_thinking" to false),
            thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
        )
        return engine.createConversation(config)
    }

    private fun storeConversationLocked(conversation: Conversation, sessionKey: String?) {
        activeConversation = conversation
        activeSessionKey = sessionKey
        activeSessionTurns = 0
    }

    private fun closeConversationLocked() {
        val toClose = activeConversation
        activeConversation = null
        activeSessionKey = null
        activeSessionTurns = 0
        runCatching { toClose?.close() }.onFailure {
            Log.w(TAG, "Failed to close conversation: ${it.javaClass.simpleName}")
        }
    }

    private suspend fun runTurnLocked(
        conversation: Conversation,
        userMessage: String,
        onPartial: ((String) -> Unit)?,
    ): String {
        val t0 = System.currentTimeMillis()
        val out = StringBuilder()
        conversation.sendMessageAsync(userMessage).collect { chunk ->
            val delta = extractText(chunk)
            if (delta.isNotEmpty()) {
                out.append(delta)
                onPartial?.invoke(out.toString())
            }
        }
        val reply = out.toString().trim()
        val elapsedMs = System.currentTimeMillis() - t0
        if (reply.isBlank()) {
            Log.w(TAG, "Model returned an empty reply on $activeBackendLabel in ${elapsedMs}ms")
        } else {
            Log.i(TAG, "Generated ${reply.length} chars on $activeBackendLabel in ${elapsedMs}ms")
        }
        return reply
    }

    private suspend fun runChatTurnWithGpuFallbackLocked(
        app: Context,
        modelFile: File,
        accelerator: Accelerator,
        initialEngine: Engine,
        request: GenerationRequest,
        onPartial: ((String) -> Unit)?,
    ): String {
        val canReuse = request.sessionKey != null &&
            activeConversation?.isAlive == true &&
            activeSessionKey == request.sessionKey &&
            activeSessionTurns < MAX_SESSION_TURNS

        return try {
            if (canReuse) {
                try {
                    Log.i(TAG, "Reusing conversation turn=${activeSessionTurns + 1} on $activeBackendLabel")
                    runTurnLocked(activeConversation!!, request.userMessage, onPartial)
                } catch (ce: CancellationException) {
                    closeConversationLocked()
                    throw ce
                } catch (e: Exception) {
                    if (activeBackendLabel == "GPU") throw e
                    // One clean retry on a fresh session recovers from KV-cache overflow or stale native handle.
                    Log.w(TAG, "Reused conversation failed (${e.javaClass.simpleName}); retrying fresh session")
                    closeConversationLocked()
                    val fresh = createChatConversationLocked(initialEngine, request, maxHistory = 1)
                    val text = runTurnLocked(fresh, request.userMessage, onPartial)
                    storeConversationLocked(fresh, request.sessionKey)
                    text
                }
            } else {
                closeConversationLocked()
                val fresh = createChatConversationLocked(initialEngine, request, maxHistory = request.history.size)
                val text = runTurnLocked(fresh, request.userMessage, onPartial)
                storeConversationLocked(fresh, request.sessionKey)
                text
            }
        } catch (ce: CancellationException) {
            closeConversationLocked()
            throw ce
        } catch (e: Exception) {
            if (activeBackendLabel != "GPU") throw e
            // Some Android devices pass initialize() on GPU and only fail OpenCL during the first inference.
            Log.w(TAG, "GPU inference failed (${e.javaClass.simpleName}: ${e.message}); falling back to CPU.")
            gpuUnavailable = true
            unloadLocked()
            val cpuEngine = ensureEngineLocked(app, modelFile, Accelerator.CPU)
            activeBackendLabel = "CPU (fallback)"
            _status.value = EngineStatus.Ready(activeBackendLabel)
            val fresh = createChatConversationLocked(cpuEngine, request, maxHistory = request.history.size)
            val text = runTurnLocked(fresh, request.userMessage, onPartial)
            storeConversationLocked(fresh, request.sessionKey)
            text
        }
    }

    private fun ensureEngineLocked(context: Context, modelFile: File, accelerator: Accelerator): Engine {
        val modelPath = modelFile.absolutePath
        val existing = activeEngine
        if (existing != null && loadedModelPath == modelPath && loadedAccelerator == accelerator) {
            pendingUnload = false
            return existing
        }
        pendingUnload = false
        unloadLocked()
        _status.value = EngineStatus.Loading
        Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
        val cacheDir = context.cacheDir.absolutePath
        val caps = inspectModel(modelPath)
        val contextLimit = minOf(MAX_CONTEXT_TOKENS, caps.maxContextTokens.coerceAtLeast(256))
        val ramBytes = totalRamBytes(context)

        if (accelerator == Accelerator.GPU && !gpuUnavailable) {
            if (shouldAllowGpu(modelFile.length(), ramBytes)) {
                try {
                    return openAndStore(modelPath, accelerator, Backend.GPU(), caps, contextLimit, cacheDir, "GPU", useGpu = true)
                } catch (e: Exception) {
                    Log.w(TAG, "GPU backend failed (${e.javaClass.simpleName}: ${e.message}); falling back to CPU.")
                }
            } else {
                Log.i(TAG, "Skipping GPU for ${modelFile.length() / (1024 * 1024)} MB model on ${ramBytes / (1024 * 1024)} MB RAM device; using CPU.")
            }
        }

        val label = when {
            accelerator == Accelerator.GPU && gpuUnavailable -> "CPU (fallback)"
            accelerator == Accelerator.GPU && !shouldAllowGpu(modelFile.length(), ramBytes) -> "CPU (an toàn RAM)"
            accelerator == Accelerator.GPU -> "CPU (fallback)"
            else -> "CPU"
        }
        return try {
            openAndStore(
                modelPath = modelPath,
                accelerator = accelerator,
                backend = Backend.CPU(threadCount = CPU_THREADS),
                caps = caps,
                contextLimit = contextLimit,
                cacheDir = cacheDir,
                label = label,
                useGpu = false,
            )
        } catch (e: Exception) {
            val msg = "Không khởi tạo được model (${e.javaClass.simpleName})."
            _status.value = EngineStatus.Error(msg)
            throw e
        }
    }

    private fun openAndStore(
        modelPath: String,
        accelerator: Accelerator,
        backend: Backend,
        caps: ModelCapabilities,
        contextLimit: Int,
        cacheDir: String,
        label: String,
        useGpu: Boolean,
    ): Engine {
        val visionBackend = if (caps.supportsVision) {
            if (useGpu) Backend.GPU() else Backend.CPU(threadCount = CPU_THREADS)
        } else {
            null
        }
        val engine = Engine(
            EngineConfig(
                modelPath = modelPath,
                backend = backend,
                visionBackend = visionBackend,
                maxNumTokens = contextLimit,
                maxNumImages = if (caps.supportsVision) 1 else null,
                cacheDir = cacheDir,
            )
        )
        val t0 = System.currentTimeMillis()
        try {
            engine.initialize()
        } catch (e: Exception) {
            runCatching { engine.close() }
            throw e
        }
        Log.i(TAG, "Model ready on $label (ctx=$contextLimit, vision=${caps.supportsVision}) in ${System.currentTimeMillis() - t0}ms")
        activeEngine = engine
        loadedModelPath = modelPath
        loadedAccelerator = accelerator
        activeBackendLabel = label
        _status.value = EngineStatus.Ready(label)
        return engine
    }

    private fun extractText(message: Message): String {
        val parts = message.contents.contents.filterIsInstance<Content.Text>()
        return if (parts.isNotEmpty()) {
            // Preserve leading/trailing spaces on streamed token chunks; caller trims the full reply.
            parts.joinToString("") { it.text }
        } else {
            message.toString()
        }
    }
}
