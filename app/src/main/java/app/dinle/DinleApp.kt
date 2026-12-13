package app.dinle

import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import app.dinle.playback.PlaybackEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DinleApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // v1.6 spec §4.1: PdfBox-Android reads its glyph lists and fonts from assets; this only keeps the AssetManager.
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(this)
        // PLAN §3.4: a crash mid-import must not leave half-copied models behind.
        container.appScope.launch { container.modelImporter.cleanStaging() }
        container.readingSessionTracker.start()
        // v1.3 spec §3.2: low priority, after the first screen has had its turn at the disk and the database.
        container.appScope.launch {
            delay(BACKFILL_DELAY_MS)
            // Spec §7: restore staging left behind by a process killed while a preview waited.
            runCatching { container.backupRepository.cleanStaging() }
                .onFailure { Log.w(TAG, "restore staging cleanup failed", it) }
            // v1.4 spec §4.2: a font import killed mid-copy leaves a partial file in cacheDir/font_import/.
            runCatching { container.customFontRepository.cleanTemp() }
                .onFailure { Log.w(TAG, "font import cleanup failed", it) }
            runCatching { container.contentHashBackfill.run() }
                .onFailure { Log.w(TAG, "content hash backfill failed", it) }
            // v1.5.0 spec §3.2: books the cast analyzer has not read yet (every book after the v4 → v5 migration).
            runCatching { container.castAnalysisBackfill.run() }
                .onFailure { Log.w(TAG, "cast analysis backfill failed", it) }
        }
    }

    /** PLAN §3.4 release trigger: free the native model under real memory pressure, unless it is speaking. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION") // still delivered to apps targeting 36 under real memory pressure
        val speaking = container.playback.state.value.status in PlaybackEngine.ACTIVE
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL && !speaking) {
            container.appScope.launch { container.engineManager.release() }
        }
    }

    private companion object {
        const val TAG = "DinleApp"
        const val BACKFILL_DELAY_MS = 5_000L
    }
}
