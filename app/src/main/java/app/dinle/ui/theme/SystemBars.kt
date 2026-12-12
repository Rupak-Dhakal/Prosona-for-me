package app.dinle.ui.theme

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * v1.5.2 §2.3: dark status/navigation-bar icons on a light palette, light icons on a dark one. Follows the resolved
 * app theme, not the phone's setting, so Night or AMOLED on a light phone (and Paper on a dark one) stay readable.
 * Placed below `enableEdgeToEdge()`, so this wins over its system-based guess; the reader sets its own on top.
 */
@Composable
fun SystemBarsAppearance(light: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(light) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = light
        bars.isAppearanceLightNavigationBars = light
        onDispose { }
    }
}
