package io.github.max786.sidebook.export

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import io.github.max786.sidebook.MainActivity
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.data.shortened
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

enum class Format(val extension: String, val mime: String) {
    /** A type no other app claims, so messengers send the file as it is instead of converting it. */
    Sidebook(NotebookFile.EXTENSION, "application/octet-stream"),
    Pdf("pdf", "application/pdf"),
}

/** Makes files and hands them to other apps, folders and printers. */
class Outbox(
    private val context: Context,
    private val notes: NotesRepository,
    private val notebookFile: NotebookFile,
    private val pdfFile: PdfFile,
) {
    private val folder = File(context.cacheDir, "shared")
    private val backup = Mutex()
    private val backingUp = MutableStateFlow(false)

    /** Set while [backUp] writes. */
    val isBackingUp: StateFlow<Boolean> = backingUp.asStateFlow()

    /** Makes a file in the cache. For [landscape], see [PdfFile.write]. */
    suspend fun make(
        format: Format,
        name: String,
        lessonIds: List<String>,
        landscape: Boolean? = null,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val file = newFile("${fileName(name)}.${format.extension}")
        try {
            file.outputStream().use { output ->
                when (format) {
                    Format.Sidebook -> notebookFile.write(lessonIds, output, onProgress = onProgress)
                    Format.Pdf -> pdfFile.write(name, lessonIds.mapNotNull(notes::lesson), output, landscape, onProgress)
                }
            }
        } catch (failure: Throwable) {
            file.parentFile?.deleteRecursively()
            throw failure
        }
        file
    }

    /**
     * A place for a file that another app will read. Some read it only later, so each file has a folder of
     * its own, where it stays for a day, or until the storage is needed for the next one.
     */
    private fun newFile(name: String): File {
        val old = if (context.cacheDir.usableSpace < PLENTY) folder.listFiles().orEmpty().toList() else expired()
        old.forEach { it.deleteRecursively() }
        return File(folder, "${newId()}/$name").apply { parentFile?.mkdirs() }
    }

    /** What was handed to other apps long ago. */
    fun expired(): List<File> {
        val limit = System.currentTimeMillis() - KEEP_MS
        return folder.listFiles().orEmpty().filter { it.lastModified() < limit }
    }

    /** Offers a file to messengers, mail and everything else that takes files. */
    fun send(from: Context, file: File, mime: String): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(file.name, uri)
        return try {
            // The app opens such files itself, but nobody sends one from here to here.
            val itself = arrayOf(ComponentName(from, MainActivity::class.java))
            from.startActivity(Intent.createChooser(intent, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, itself).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (failure: ActivityNotFoundException) {
            Log.w("Sidebook", "Nothing on this device takes files", failure)
            false
        }
    }

    /** Sends a file from the notes under a name that says what it is. False when no app takes it. */
    suspend fun sendCopy(from: Context, file: File, name: String, mime: String): Boolean {
        val copy = withContext(Dispatchers.IO) {
            val copy = newFile("${fileName(name)}.${file.extension}")
            try {
                file.copyTo(copy)
            } catch (failure: IOException) {
                copy.parentFile?.deleteRecursively()
                throw failure
            }
        }
        return send(from, copy, mime)
    }

    /** Writes everything into one file at the place the user picked. False when that fails. One backup after the other. */
    suspend fun backUp(to: Uri): Boolean = backup.withLock {
        backingUp.value = true
        try {
            val library = notes.ready()
            fill(to) { open -> open().use { notebookFile.write(library.lessons.map { it.id }, it, library.notebooks.mapTo(HashSet()) { it.id }) } }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Whoever keeps the file for the user can fail in ways of its own.
            Log.e("Sidebook", "Could not save the backup", failure)
            false
        } finally {
            backingUp.value = false
        }
    }

    /** Copies the file that [make] returns to the place the user picked, and returns it, too. */
    suspend fun save(to: Uri, onProgress: (Float) -> Unit, make: suspend () -> File): File = fill(to) { open ->
        val file = make()
        val total = file.length().coerceAtLeast(1)
        var written = 0L
        file.inputStream().use { input ->
            open().use { output ->
                input.copyWatched(output, coroutineContext) { count ->
                    written += count
                    onProgress(written.toFloat() / total)
                }
            }
        }
        file
    }

    /**
     * Fills the document that was made for the user. When [task] does not get to its end, the document is
     * removed, because it would look like a good one.
     */
    private suspend fun <T> fill(document: Uri, task: suspend (open: () -> OutputStream) -> T): T = withContext(Dispatchers.IO) {
        var isOpen = false
        try {
            task {
                val output = context.contentResolver.openOutputStream(document, "wt") ?: throw IOException("Cannot write to $document")
                isOpen = true
                output
            }
        } catch (failure: Throwable) {
            // The user can also have picked an older file. While it was not opened, it is as good as before.
            if (isOpen || isEmpty(document)) delete(document)
            throw failure
        }
    }

    private fun isEmpty(document: Uri): Boolean = try {
        context.contentResolver.query(document, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { it.moveToFirst() && !it.isNull(0) && it.getLong(0) == 0L } == true
    } catch (failure: Exception) {
        Log.w("Sidebook", "Could not look at $document", failure)
        false
    }

    private fun delete(document: Uri) {
        try {
            DocumentsContract.deleteDocument(context.contentResolver, document)
        } catch (failure: Exception) {
            Log.w("Sidebook", "Could not remove $document", failure)
        }
    }

    /** Prints a PDF with sheets that all lie the same way. */
    fun print(from: Context, pdf: File, landscape: Boolean) {
        val pages = PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { it.pageCount }
        val attributes = PrintAttributes.Builder()
            .setMediaSize(if (landscape) PrintAttributes.MediaSize.ISO_A4.asLandscape() else PrintAttributes.MediaSize.ISO_A4)
            .build()
        from.getSystemService(PrintManager::class.java).print(pdf.nameWithoutExtension, PdfPrint(pdf, pages), attributes)
    }

    /** Gives the finished PDF to the print dialog as it is. */
    private class PdfPrint(private val pdf: File, private val pages: Int) : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, signal: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
            if (signal.isCanceled) {
                callback.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder(pdf.name)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pages)
                .build()
            callback.onLayoutFinished(info, old == null)
        }

        override fun onWrite(ranges: Array<PageRange>, target: ParcelFileDescriptor, signal: CancellationSignal, callback: WriteResultCallback) {
            try {
                pdf.inputStream().use { input -> FileOutputStream(target.fileDescriptor).use { input.copyTo(it) } }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (failure: IOException) {
                Log.w("Sidebook", "Could not print", failure)
                callback.onWriteFailed(failure.message)
            }
        }
    }

    companion object {
        private const val KEEP_MS = 24L * 60 * 60 * 1000

        /** With less free storage than this, nothing is kept longer than it has to be. */
        private const val PLENTY = 1L shl 30

        /** A name that every file system and messenger accepts. */
        fun fileName(name: String): String =
            name.map { if (it.isISOControl() || it in "\\/:*?\"<>|") ' ' else it }.joinToString("")
                .replace(Regex("\\s+"), " ").trim(' ', '.').shortened(80).trim().ifEmpty { "Notes" }
    }
}
