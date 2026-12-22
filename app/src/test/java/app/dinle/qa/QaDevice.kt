package app.dinle.qa

import android.app.Application
import android.content.ComponentName
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.core.app.ApplicationProvider
import app.dinle.data.AppLanguage
import app.dinle.playback.PlaybackService
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

/** The Robolectric half of the suite: the same checks, without an emulator. Its twin is in src/androidTest. */
internal object QaDevice {
    const val HOST: String = "robolectric"
    /** An AlertDialog that raises the keyboard redraws forever here. */
    const val SHOWS_ALERTS: Boolean = false

    /** The Android font set Robolectric draws with. */
    fun naskhFont(): File? = File.createTempFile("naskh", ".ttf").apply {
        deleteOnExit()
        checkNotNull(ClassLoader.getSystemResourceAsStream("fonts/NotoNaskhArabic-Regular.ttf")) { "Robolectric's fonts moved" }
            .use { font -> outputStream().use { font.copyTo(it) } }
    }

    val outputDir: File by lazy { File(System.getProperty("releaseQa.out") ?: "build/release-qa", HOST).apply { mkdirs() } }

    val languages: List<String>
        get() = System.getProperty("releaseQa.langs").orEmpty().split(',').filter { it.isNotBlank() }

    /** Robolectric connects a service without its name, which Media3's controller does not survive: nothing here plays. */
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).declareComponentUnbindable(ComponentName(app, PlaybackService::class.java))
        // As with TalkBack on: the reading order is only worked out then.
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
    }

    fun configure(language: AppLanguage, fontScale: Float) {
        val tag = when (language) {
            // Android keeps Indonesian under its old code, as in values-in.
            AppLanguage.ID -> "in"
            // Without a region, "en" is answered with the en-XC pseudolocale some libraries ship.
            AppLanguage.EN -> "en-rUS"
            else -> language.tag!!
        }
        RuntimeEnvironment.setQualifiers("+$tag-${if (language == AppLanguage.AR) "ldrtl" else "ldltr"}")
        RuntimeEnvironment.setFontScale(fontScale)
    }

    fun reset() = configure(AppLanguage.EN, 1f)

    /** The Accessibility Test Framework reads a real accessibility tree, so it runs on the emulator only. */
    fun accessibilityFindings(rule: ComposeTestRule, root: SemanticsNodeInteraction): List<String> = emptyList()
}
