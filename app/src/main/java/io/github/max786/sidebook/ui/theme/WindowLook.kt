package io.github.max786.sidebook.ui.theme

import android.app.UiModeManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import io.github.max786.sidebook.data.ThemeChoice

/**
 * What Android draws around the app follows the theme of the app, which can be another one than that
 * of the device. A change does not restart the screen, so nothing that is being written gets lost.
 */
@Composable
fun WindowLook(theme: ThemeChoice, colors: SidebookColors) {
    val view = LocalView.current
    val context = LocalContext.current
    val window = LocalActivity.current?.window ?: return
    LaunchedEffect(window, colors) {
        window.setBackgroundDrawable(colors.desk.toArgb().toDrawable())
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = !colors.isDark
        bars.isAppearanceLightNavigationBars = !colors.isDark
    }
    // The start screen is drawn before the app runs, so Android has to know the choice as well.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LaunchedEffect(theme) {
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (theme) {
                ThemeChoice.System -> UiModeManager.MODE_NIGHT_AUTO
                ThemeChoice.Light -> UiModeManager.MODE_NIGHT_NO
                ThemeChoice.Dark -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }
}
