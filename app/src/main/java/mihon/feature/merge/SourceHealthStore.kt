package mihon.feature.merge

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File

/**
 * Yomikae: the last refresh failure of each entry, so a unified entry can say which of its
 * sources stopped answering ("Naver Webtoon: last refresh failed").
 *
 * Deliberately passive: nothing is checked on its own. The library update and the refresh of
 * a series page report what they already do; a success clears the entry. Only failures are
 * kept, so the file stays tiny.
 */
@Inject
@SingleIn(AppScope::class)
class SourceHealthStore(
    private val context: Context,
) {

    @Serializable
    data class Failure(val message: String, val at: Long)

    private val json = Json { ignoreUnknownKeys = true }
    private val file: File get() = File(context.filesDir, "translations/source_health.json")

    private val _failures = MutableStateFlow(load())
    val failures: StateFlow<Map<Long, Failure>> = _failures

    fun recordSuccess(mangaId: Long) {
        if (mangaId !in _failures.value) return
        change { it - mangaId }
    }

    fun recordFailure(mangaId: Long, message: String?) {
        val text = message?.lineSequence()?.firstOrNull()?.take(MAX_MESSAGE).orEmpty()
        change { it + (mangaId to Failure(text, System.currentTimeMillis())) }
    }

    @Synchronized
    private fun change(transform: (Map<Long, Failure>) -> Map<Long, Failure>) {
        _failures.update(transform)
        save(_failures.value)
    }

    private fun load(): Map<Long, Failure> {
        val f = file
        if (!f.exists()) return emptyMap()
        return runCatching { json.decodeFromString<Map<Long, Failure>>(f.readText()) }
            .onFailure { logcat(LogPriority.WARN, it) { "Unreadable source health" } }
            .getOrDefault(emptyMap())
    }

    private fun save(failures: Map<Long, Failure>) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(json.encodeToString(failures))
            if (!tmp.renameTo(file)) error("rename failed")
        }.onFailure { logcat(LogPriority.WARN, it) { "Cannot save source health" } }
    }

    private companion object {
        const val MAX_MESSAGE = 120
    }
}
