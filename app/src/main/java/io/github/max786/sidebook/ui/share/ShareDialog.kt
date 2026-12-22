package io.github.max786.sidebook.ui.share

import android.text.format.Formatter
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.export.Format
import io.github.max786.sidebook.graph
import io.github.max786.sidebook.ui.kit.ButtonKind
import io.github.max786.sidebook.ui.kit.LocalNotices
import io.github.max786.sidebook.ui.kit.SbButton
import io.github.max786.sidebook.ui.kit.SbDialog
import io.github.max786.sidebook.ui.kit.Segmented
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/** Sends, saves or prints lessons. */
@Composable
fun ShareDialog(name: String, lessons: List<Lesson>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val notices = LocalNotices.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val colors = Theme.colors
    var format by rememberSaveable { mutableStateOf(Format.Sidebook) }
    var work by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var problem by remember { mutableStateOf<String?>(null) }
    /** Path of the finished file while a place for it is chosen. Android can end the app behind that choice. */
    var ready by rememberSaveable { mutableStateOf<String?>(null) }
    var isShown by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { isShown = false } }
    val pages = lessons.sumOf { it.pages.size }
    val clips = lessons.sumOf { lesson -> lesson.pages.sumOf { page -> page.elements.count { it is Clip } } }
    val bytes by produceState<Long?>(null, lessons) { value = graph.notebookFile.sizeOf(lessons.map { it.id }) }

    fun start(ifItFails: String, scope: CoroutineScope, task: suspend () -> Unit) {
        progress = 0f
        problem = null
        work = scope.launch {
            try {
                task()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e("Sidebook", ifItFails, failure)
                // On a phone held sideways, this dialog would hide a message.
                if (isShown) problem = ifItFails else notices.show(ifItFails)
            } finally {
                work = null
            }
        }
    }

    suspend fun file(landscape: Boolean? = null): File = graph.outbox.make(format, name, lessons.map { it.id }, landscape) { progress = it }

    /** Makes the file, then hands it over. Android lets nothing open while another app is in front, so that waits until this one is back. */
    fun make(landscape: Boolean? = null, then: (File) -> Unit) =
        start("The file could not be made. The storage may be full.", scope) {
            val made = file(landscape)
            lifecycle.withResumed { then(made) }
        }

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mime)) { uri ->
        val made = ready?.let(::File)
        ready = null
        // It can take minutes, and goes on when a new page takes the place of this dialog.
        if (uri != null) start("The file could not be saved there.", graph.scope) {
            // Android can have emptied the cache in the meantime.
            val file = graph.outbox.save(uri, onProgress = { progress = it }) { made?.takeIf { it.exists() } ?: file() }
            notices.show("${file.name} saved")
            if (isShown) onDismiss()
        }
    }

    SbDialog(
        title = "Share $name",
        // A hand beside the dialog must not end the work. "Cancel" does.
        onDismiss = { if (work == null) onDismiss() },
        actions = {
            if (work != null) {
                SbButton("Cancel", { work?.cancel() }, kind = ButtonKind.Quiet)
            } else {
                val canMake = format == Format.Sidebook || pages > 0
                SbButton("Save", { make { ready = it.path; saveAs.launch(it.name) } }, kind = ButtonKind.Quiet, enabled = canMake)
                if (format == Format.Pdf) {
                    SbButton(
                        "Print",
                        {
                            val landscape = lessons.sumOf { lesson -> lesson.pages.count { it.isLandscape } } * 2 >= pages
                            make(landscape) { file ->
                                graph.outbox.print(context, file, landscape)
                                onDismiss()
                            }
                        },
                        kind = ButtonKind.Quiet,
                        enabled = canMake,
                    )
                }
                SbButton(
                    "Send",
                    {
                        make { file ->
                            if (graph.outbox.send(context, file, format.mime)) onDismiss() else problem = "No app on this device takes files."
                        }
                    },
                    enabled = canMake,
                )
            }
        },
    ) {
        Segmented(
            options = Format.entries,
            selected = format,
            onSelect = {
                if (work == null) {
                    format = it
                    problem = null
                }
            },
            label = { if (it == Format.Pdf) "PDF" else "Sidebook file" },
        )
        Column(Modifier.padding(top = 16.dp).heightIn(min = 112.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                work != null -> {
                    Text("Making the file", style = Type.bodySoft, color = colors.inkSoft)
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(colors.selected)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(colors.ink))
                    }
                }
                problem != null -> Text(problem.orEmpty(), style = Type.body)
                format == Format.Sidebook -> {
                    Text("For another phone or tablet with Sidebook. Everything can still be edited there, and clips still play.", style = Type.body)
                    bytes?.let { Text("About ${Formatter.formatShortFileSize(context, it)}", style = Type.bodySoft, color = colors.inkSoft) }
                }
                else -> {
                    Text("For reading and printing anywhere, on A4 sheets.", style = Type.body)
                    Text(
                        when (pages) {
                            0 -> "There are no pages yet."
                            1 -> "1 page."
                            else -> "$pages pages."
                        } + if (clips > 0) " Clips appear as pictures." else "",
                        style = Type.bodySoft,
                        color = colors.inkSoft,
                    )
                }
            }
        }
    }
}
