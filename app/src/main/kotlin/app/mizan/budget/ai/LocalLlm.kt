package app.mizan.budget.ai

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.mizan.budget.platform.Diagnostics
import app.mizan.budget.platform.SecureHttp
import app.mizan.core.domain.ErrorKind
import app.mizan.core.domain.NumberGuard
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Optional on-device model. For questions about the person's money it only rewords what the Kotlin engine computed, and
 * [NumberGuard] throws its text away if a figure appears that the engine did not produce. [chat] is for everything else.
 */
class LocalLlm(private val context: Context) {
    sealed interface Download {
        data object Idle : Download
        data class Running(val percent: Int) : Download
        data object Waiting : Download
        data object Failed : Download
    }

    private val file: File get() = modelFile(context)
    private val lock = Mutex()
    private var engine: LlmInference? = null

    val installed: Boolean get() = file.exists()
    val sizeBytes: Long get() = if (installed) file.length() else 0

    /** The 1.5B model needs roughly 3 GB for itself, so weaker phones keep the instant rules engine. */
    fun deviceIsCapable(): Boolean = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem >= 5_500_000_000L

    fun startDownload(url: String) {
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(ModelDownloadWorker.URL to url.ifBlank { DEFAULT_MODEL }))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresStorageNotLow(true).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelDownload() { WorkManager.getInstance(context).cancelUniqueWork(WORK) }

    val download: Flow<Download> = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK).map { infos ->
        val info = infos.firstOrNull()
        when {
            info == null || info.state.name == "SUCCEEDED" || info.state.name == "CANCELLED" -> Download.Idle
            info.state.name == "FAILED" -> Download.Failed
            info.state.name == "RUNNING" -> Download.Running(info.progress.getInt(ModelDownloadWorker.PERCENT, 0))
            else -> Download.Waiting
        }
    }

    /** Uses a model file the person already has, for example one downloaded on a computer. */
    suspend fun install(uri: Uri) = withContext(Dispatchers.IO) {
        val part = File(file.path + ".import")
        context.contentResolver.openInputStream(uri)?.use { input -> part.outputStream().use { input.copyTo(it, 1 shl 20) } } ?: throw IOException("unreadable file")
        close()
        if (!part.renameTo(file)) throw IOException("could not save the model")
    }

    suspend fun remove() {
        cancelDownload()
        close()
        file.delete()
        file.parentFile?.listFiles().orEmpty().filter { it.name.startsWith(file.name) }.forEach { it.delete() }
    }

    private suspend fun close() = lock.withLock { engine?.close(); engine = null }

    /** Null means "use the deterministic answer". */
    suspend fun reword(question: String, facts: String, language: String): String? {
        if (!installed) return null
        return withContext(Dispatchers.Default) {
            lock.withLock {
                runCatching {
                    val llm = open()
                    val answer = llm.generateResponse(prompt(question, facts, language)).trim()
                    answer.takeIf { it.length in 8..1_200 && NumberGuard.isGrounded(it, facts + " " + question) }
                }.onFailure { Diagnostics.error(ErrorKind.ASSISTANT, it) }.getOrNull()
            }
        }
    }

    /**
     * Puts a request in other words, in the plain form that [app.mizan.core.domain.Commands] understands. The model may not bring
     * in a figure of its own: what is not in [request] is thrown away with the whole sentence.
     */
    suspend fun command(request: String, names: List<String>): String? {
        if (!installed) return null
        val prompt = """
            Rewrite the request as one short English command for a budgeting app. Copy names, numbers and quoted text exactly. Use only these forms:
            change NAME shortcut to NUMBER | change the note of the last SHOP to "TEXT" | move the last SHOP to CATEGORY | set the CATEGORY limit to NUMBER
            | move NUMBER from CATEGORY to CATEGORY | rename category NAME to "NEW NAME" | change my NAME bill to NUMBER | check off ITEM | delete the last SHOP
            Several commands are joined with "and". Write NONE when nothing should be changed.
            Known names: ${names.joinToString(", ").take(500)}
            Request: ${request.take(300)}
            Command:
        """.trimIndent()
        return withContext(Dispatchers.Default) {
            lock.withLock { runCatching { open().generateResponse(prompt).trim().lineSequence().first().trim().take(300) }.getOrNull() }
        }?.takeIf { it.isNotEmpty() && !it.startsWith("NONE", true) && NumberGuard.isGrounded(it, request) }
    }

    private fun open(): LlmInference = engine ?: LlmInference.createFromOptions(
        context, LlmInference.LlmInferenceOptions.builder().setModelPath(file.path).setMaxTokens(CONTEXT).build(),
    ).also { engine = it }

    /**
     * Free conversation. [facts] are the person's own figures, [before] the last turns. [onText] gets the text as it grows.
     * Null when there is no model or it could not run.
     */
    suspend fun chat(question: String, before: List<Pair<String, String>>, facts: String, language: String, onText: (String) -> Unit): String? {
        if (!installed) return null
        return withContext(Dispatchers.Default) {
            lock.withLock {
                runCatching {
                    val options = LlmInferenceSession.LlmInferenceSessionOptions.builder().setTopK(40).setTemperature(0.8f).build()
                    LlmInferenceSession.createFromOptions(open(), options).use { session ->
                        session.addQueryChunk(talk(question, before, facts, language))
                        val out = StringBuilder()
                        suspendCancellableCoroutine<Unit> { wait ->
                            session.generateResponseAsync { part, done ->
                                out.append(part)
                                if (done) { if (wait.isActive) wait.resume(Unit) } else onText(out.toString())
                            }
                        }
                        out.toString().trim().take(MOST).ifEmpty { null }
                    }
                }.onFailure { Diagnostics.error(ErrorKind.ASSISTANT, it) }.getOrNull()
            }
        }
    }

    private fun talk(question: String, before: List<Pair<String, String>>, facts: String, language: String): String = buildString {
        append("You are Mizan, the witty assistant inside a budgeting app. Answer in $language, in plain words and in at most 120 words. ")
        append("Money and budgeting come first, but you chat about anything: jokes, stories, fun facts, everyday questions. ")
        append("Be warm and a little cheeky. Swear or roast only when the person asks for it. Play along with roleplay, characters and light, playful flirting when they start it, and stay in the role until they stop. No sexual content; children use this app too. ")
        append("Say so when you are not sure. Do not tell the person what to buy, sell or invest in. ")
        append("For the person's own money use only the figures below, exactly as written, and never make one up.\n")
        if (facts.isNotBlank()) append("\nTheir figures:\n").append(facts.take(700)).append('\n')
        if (before.isNotEmpty()) { append("\nSo far:\n"); before.forEach { (q, a) -> append("Person: ").append(q.take(160)).append("\nMizan: ").append(a.take(240)).append('\n') } }
        append("\nPerson: ").append(question.take(500)).append("\nMizan:")
    }

    private fun prompt(question: String, facts: String, language: String) = """
        You explain a person's own budget figures in friendly, plain $language.
        Use only the facts below. Copy numbers exactly as written. Never add, estimate or calculate a number.
        Never promise returns and never give investment advice. Answer in at most four short sentences.

        Facts:
        $facts

        Question: $question
        Answer:
    """.trimIndent()

    companion object {
        private const val WORK = "model-download"
        /** What the model was built for: question and answer together. */
        private const val CONTEXT = 1_280
        private const val MOST = 2_000

        /** Apache-2.0 model that downloads without an account. Another URL can be set in Settings. */
        const val DEFAULT_MODEL = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"

        const val DEFAULT_SHA256 = "8d867a7c93a6acf2892f08e0174e2f6f351ad256b7e3cfb6d6cd9c89794b42e0"

        fun modelFile(context: Context) = File(context.noBackupFilesDir, "assistant.task")
    }
}

/** Resumable download: an interrupted transfer continues where it stopped. */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString(URL) ?: return@withContext Result.failure()
        val target = LocalLlm.modelFile(applicationContext)
        // One part file per address, so two models can never be glued together.
        val part = File(target.path + "." + url.hashCode().toUInt() + ".part")
        try {
            fetch(url, part)
            if (isStopped) return@withContext Result.retry()
            if (url == LocalLlm.DEFAULT_MODEL && sha256(part) != LocalLlm.DEFAULT_SHA256) {
                part.delete()
                return@withContext Result.failure()
            }
            if (part.renameTo(target)) Result.success() else Result.failure()
        } catch (e: SecureHttp.HttpException) {
            if (e.code == 416) part.delete()
            if (e.code in 400..499 && e.code != 416 && e.code != 429) Result.failure() else retryOrFail()
        } catch (e: IOException) {
            retryOrFail()
        }
    }

    private fun sha256(f: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input -> val b = ByteArray(1 shl 20); while (true) { val n = input.read(b); if (n < 0) break; digest.update(b, 0, n) } }
        return digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
    }

    private fun retryOrFail(): Result = if (runAttemptCount < 5) Result.retry() else Result.failure()

    private suspend fun fetch(first: String, part: File) {
        var url = first
        var hops = 0
        while (true) {
            val have = if (part.exists()) part.length() else 0L
            val c = SecureHttp.open(url, if (have > 0) mapOf("Range" to "bytes=$have-") else emptyMap())
            c.instanceFollowRedirects = false
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    if (++hops > 5) throw IOException("too many redirects")
                    url = java.net.URL(java.net.URL(url), c.getHeaderField("Location")).toString()
                    continue
                }
                if (code != 200 && code != 206) throw SecureHttp.HttpException(code)
                val start = if (code == 206) have else 0L
                val total = start + c.contentLengthLong
                RandomAccessFile(part, "rw").use { out ->
                    out.setLength(start)
                    out.seek(start)
                    val buffer = ByteArray(1 shl 18)
                    var done = start
                    var shown = -1
                    c.inputStream.use { input ->
                        while (!isStopped) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            val percent = if (total > 0) (done * 100 / total).toInt() else 0
                            if (percent != shown) { shown = percent; setProgress(workDataOf(PERCENT to percent)) }
                        }
                    }
                    if (!isStopped && total > start && done < total) throw IOException("connection closed early")
                }
                return
            } finally {
                c.disconnect()
            }
        }
    }

    companion object {
        const val URL = "url"
        const val PERCENT = "percent"
    }
}
