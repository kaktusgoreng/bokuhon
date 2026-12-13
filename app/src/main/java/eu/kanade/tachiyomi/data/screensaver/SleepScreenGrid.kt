package eu.kanade.tachiyomi.data.screensaver

import android.content.Context
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.util.system.OnyxScreenSaver
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetLibraryManga

/**
 * The sleep-screen grid: the twelve entries with the most unread chapters, covers only.
 */
object SleepScreenGrid {
    suspend fun update(context: Context, library: GetLibraryManga, covers: CoverCache) {
        val entries = runCatching { library.await().sortedByDescending { it.unreadCount } }
            .getOrDefault(emptyList())
        val files = entries
            .mapNotNull { covers.getCoverFile(it.manga.thumbnailUrl)?.takeIf { file -> file.isFile } }
            .take(12)
        logcat(LogPriority.DEBUG) { "Sleep grid: ${files.size}/${entries.size} covers cached" }

        if (files.isNotEmpty()) {
            OnyxScreenSaver.setGrid(context, files)
        }
    }
}
