package io.github.max786.sidebook

import android.app.Application
import android.content.Context
import io.github.max786.sidebook.capture.CaptureControl
import io.github.max786.sidebook.data.Images
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.Previews
import io.github.max786.sidebook.data.SettingsStore
import io.github.max786.sidebook.export.NotebookFile
import io.github.max786.sidebook.export.Outbox
import io.github.max786.sidebook.export.PdfFile
import io.github.max786.sidebook.ink.PagePainter
import io.github.max786.sidebook.ui.Arrivals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class SidebookApp : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }

    override fun onCreate() {
        super.onCreate()
        // Starts reading the notes while the first screen is being built.
        graph.notes
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) graph.images.trim()
    }
}

/** Everything that lives as long as the app does. */
class AppGraph(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = SettingsStore(File(app.filesDir, "settings.json"), scope)
    val notes = NotesRepository(File(app.filesDir, "notes"), scope)
    val images = Images()

    /** Only for the main thread. It keeps the outlines of the ink, and two threads must not change them at the same time. */
    val painter by lazy { PagePainter(app) }
    val previews = Previews(File(app.cacheDir, "previews"), notes, images) { PagePainter(app) }
    val notebookFile = NotebookFile(notes, File(app.cacheDir, "incoming"))
    val capture = CaptureControl(settings)
    val arrivals = Arrivals()
    val outbox = Outbox(app, notes, notebookFile, PdfFile(notes, images, app.cacheDir) { PagePainter(app) })
}

val Context.graph: AppGraph get() = (applicationContext as SidebookApp).graph
