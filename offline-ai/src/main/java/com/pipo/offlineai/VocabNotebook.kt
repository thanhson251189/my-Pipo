package com.pipo.offlineai

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VocabNote(
    val id: Long,
    val prompt: String,
    val reply: String,
    val savedAtMs: Long,
)

/** Local-only notebook storing English Tutor corrections and vocabulary explanations. */
object VocabNotebook {
    private const val PREFS_NAME = "pipo_offline_vocab"
    private const val KEY_ENTRIES = "entries_tsv"
    private const val MAX_NOTES = 50

    private val _notes = MutableStateFlow<List<VocabNote>>(emptyList())
    @Volatile
    private var loaded = false

    fun observe(context: Context): StateFlow<List<VocabNote>> {
        ensureLoaded(context.applicationContext)
        return _notes.asStateFlow()
    }

    fun read(context: Context): List<VocabNote> {
        ensureLoaded(context.applicationContext)
        return _notes.value
    }

    fun save(context: Context, prompt: String, reply: String, nowMs: Long = System.currentTimeMillis()) {
        val cleanPrompt = prompt.trim().take(200)
        val cleanReply = reply.trim().take(400)
        if (cleanPrompt.isEmpty() || cleanReply.length < 12) return

        val app = context.applicationContext
        synchronized(this) {
            ensureLoaded(app)
            val current = _notes.value
            val latest = current.firstOrNull()
            if (latest != null &&
                latest.prompt.equals(cleanPrompt, ignoreCase = true) &&
                latest.reply == cleanReply
            ) {
                return
            }
            val nextId = (current.maxOfOrNull { it.id } ?: 0L) + 1L
            val next = (listOf(VocabNote(nextId, cleanPrompt, cleanReply, nowMs)) + current).take(MAX_NOTES)
            persistLocked(app, next)
        }
    }

    fun delete(context: Context, id: Long) {
        val app = context.applicationContext
        synchronized(this) {
            ensureLoaded(app)
            val next = _notes.value.filterNot { it.id == id }
            persistLocked(app, next)
        }
    }

    fun clear(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            ensureLoaded(app)
            persistLocked(app, emptyList())
        }
    }

    private fun ensureLoaded(app: Context) {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    val raw = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getString(KEY_ENTRIES, "")
                        .orEmpty()
                    _notes.value = decodeNotes(raw)
                    loaded = true
                }
            }
        }
    }

    private fun persistLocked(app: Context, notes: List<VocabNote>) {
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_ENTRIES, encodeNotes(notes))
            .apply()
        _notes.value = notes
    }

    // Simple escaped TSV keeps serialization zero-dependency and directly JVM-testable.
    internal fun encodeNotes(notes: List<VocabNote>): String =
        notes.joinToString("\n") { n ->
            listOf(n.id.toString(), n.savedAtMs.toString(), escape(n.prompt), escape(n.reply)).joinToString("\t")
        }

    internal fun decodeNotes(raw: String): List<VocabNote> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 4) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            val savedAt = parts[1].toLongOrNull() ?: return@mapNotNull null
            val prompt = unescape(parts[2])
            val reply = unescape(parts[3])
            if (prompt.isEmpty() || reply.isEmpty()) null else VocabNote(id, prompt, reply, savedAt)
        }.toList()
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\t", "\\t").replace("\r", "").replace("\n", "\\n")

    private fun unescape(s: String): String = buildString(s.length) {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'n' -> append('\n')
                    't' -> append('\t')
                    '\\' -> append('\\')
                    else -> { append(ch); append(s[i + 1]) }
                }
                i += 2
            } else {
                append(ch)
                i += 1
            }
        }
    }
}
