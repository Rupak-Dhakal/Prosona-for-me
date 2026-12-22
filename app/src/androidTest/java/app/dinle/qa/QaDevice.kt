package app.dinle.qa

import android.app.LocaleManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.platform.app.InstrumentationRegistry
import app.dinle.DinleApp
import app.dinle.data.AppLanguage
import java.io.File

/** The emulator half of the suite. It changes the device's font scale and display size, and puts both back. */
internal object QaDevice {
    const val HOST: String = "emulator"
    const val SHOWS_ALERTS: Boolean = true

    /** The phone's own Naskh. */
    fun naskhFont(): File? = File("/system/fonts/NotoNaskhArabic-Regular.ttf").takeIf { it.exists() }

    private var fontScaleBefore: String = "null"

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    /** AGP pulls this directory to build/outputs/connected_android_test_additional_output after the run. */
    val outputDir: File by lazy {
        val pulled = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        (pulled?.let(::File) ?: File(instrumentation.targetContext.filesDir, "release-qa")).apply { mkdirs() }
    }

    val languages: List<String>
        get() = InstrumentationRegistry.getArguments().getString("langs").orEmpty().split(',').filter { it.isNotBlank() }

    /** The same narrow phone as on the JVM (360 dp wide), whatever the emulator's own screen is. */
    fun setUp() {
        fontScaleBefore = shell("settings get system font_scale").trim()
        shell("wm size 720x1480")
        shell("wm density 320")
    }

    fun configure(language: AppLanguage, fontScale: Float) {
        shell("settings put system font_scale $fontScale")
        val app = instrumentation.targetContext.applicationContext as DinleApp
        app.container.appLocaleController.apply(language)
        val deadline = System.currentTimeMillis() + 15_000
        while (true) {
            instrumentation.waitForIdleSync()
            val config = app.resources.configuration
            // A process without an Activity is not told its new language; the system's own record is what the next one gets.
            val chosen = if (Build.VERSION.SDK_INT >= 33) app.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags() else null
            val localeReady = chosen == null || AppLanguage.fromLanguageTags(chosen) == language
            if (localeReady && kotlin.math.abs(config.fontScale - fontScale) < 0.01f) return
            check(System.currentTimeMillis() < deadline) { "device did not switch to ${language.tag} at $fontScale: $config" }
            Thread.sleep(50)
        }
    }

    /** Never waits, so nothing can stop it halfway. */
    fun reset() {
        shell("wm size reset")
        shell("wm density reset")
        shell(if (fontScaleBefore.toFloatOrNull() == null) "settings delete system font_scale" else "settings put system font_scale $fontScaleBefore")
        (instrumentation.targetContext.applicationContext as DinleApp).container.appLocaleController.apply(AppLanguage.SYSTEM)
    }

    fun accessibilityFindings(rule: ComposeTestRule, root: SemanticsNodeInteraction): List<String> {
        if (Build.VERSION.SDK_INT < 34) return emptyList()
        rule.enableAccessibilityChecks()
        return try {
            root.tryPerformAccessibilityChecks()
            emptyList()
        } catch (e: Throwable) {
            // The framework reports a finding as an exception or as an assertion, depending on the check.
            listOf(e.message.orEmpty().lineSequence().take(8).joinToString(" "))
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { String(it.readBytes()) }
}
