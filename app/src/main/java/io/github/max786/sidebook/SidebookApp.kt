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
import io.github.max786.sidebook.ui.kit.Notices
import io.github.max786.sidebook.update.NewVersions
import io.github.max786.sidebook.update.Origin
import io.github.max786.sidebook.update.SupportAsk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

    // Not the cache folder: Android empties that when storage gets low, also before the lessons have been added.
    private val incoming = File(app.noBackupFilesDir, "incoming")
    val notebookFile = NotebookFile(notes, incoming)
    val capture = CaptureControl(settings) { !notes.library.value.loaded || notes.lesson(it) != null }
    val arrivals = Arrivals()
    val newVersions = NewVersions(settings, scope, BuildConfig.VERSION_CODE, Origin.IS_PLAY) { Origin.newest() }
    val supportAsk = SupportAsk(settings, scope) { SupportAsk.capturesIn(notes.library.first { it.loaded }) }
    val outbox = Outbox(app, notes, notebookFile, PdfFile(notes, images, app.cacheDir) { PagePainter(app) })

    /** Here, so that work that goes on without a window can still tell how it ended. */
    val notices = Notices()

    init {
        // Listed right now, because the app may have been started by a file, which is unpacked into the same place.
        val leftovers = leftovers()
        scope.launch(Dispatchers.IO) { leftovers.forEach { it.deleteRecursively() } }
    }

    /** What nobody needs any more, for example because the app was ended while it opened or made a file. */
    private fun leftovers(): List<File> = buildList {
        addAll(incoming.listFiles().orEmpty())
        addAll(outbox.expired())
        addAll(app.cacheDir.listFiles { file -> file.name.startsWith(PdfFile.WORK_FOLDER) }.orEmpty())
        // Where files were opened and clips recorded before.
        add(File(app.cacheDir, "incoming"))
        addAll(File(app.cacheDir, "clips").listFiles().orEmpty())
    }
}

val Context.graph: AppGraph get() = (applicationContext as SidebookApp).graph
