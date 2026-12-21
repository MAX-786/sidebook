package io.github.max786.sidebook.capture

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.overlay.StartSheet
import io.github.max786.sidebook.ui.theme.DarkColors
import io.github.max786.sidebook.ui.theme.LightColors
import io.github.max786.sidebook.ui.theme.SidebookTheme
import io.github.max786.sidebook.ui.theme.isDark

/** Opened with "Share" in a video app, or with the tile in the quick settings. A sheet over the video. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val video = SharedVideo.from(intent) ?: SharedVideo(null, PlayingVideo.find(this)?.title)
        setContent {
            val settings by graph.settings.state.collectAsStateWithLifecycle()
            SidebookTheme(if (settings.theme.isDark()) DarkColors else LightColors) {
                StartSheet(
                    video = video,
                    onClose = ::finish,
                    onStart = { target ->
                        startActivity(CaptureActivity.start(this, target))
                        finish()
                    },
                    onSaved = { where ->
                        Toast.makeText(this, "Saved in $where", Toast.LENGTH_SHORT).show()
                        finish()
                    },
                )
            }
        }
    }
}
