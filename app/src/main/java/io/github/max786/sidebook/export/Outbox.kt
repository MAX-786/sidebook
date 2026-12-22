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
import android.util.Log
import androidx.core.content.FileProvider
import io.github.max786.sidebook.MainActivity
import io.github.max786.sidebook.data.NotesRepository
import io.github.max786.sidebook.data.shortened
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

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

    /** Makes a file in the cache. Files sent earlier are removed first. For [landscape], see [PdfFile.write]. */
    suspend fun make(
        format: Format,
        name: String,
        lessonIds: List<String>,
        landscape: Boolean? = null,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        folder.deleteRecursively()
        folder.mkdirs()
        val file = File(folder, "${fileName(name)}.${format.extension}")
        try {
            file.outputStream().use { output ->
                when (format) {
                    Format.Sidebook -> notebookFile.write(lessonIds, output, onProgress = onProgress)
                    Format.Pdf -> pdfFile.write(name, lessonIds.mapNotNull(notes::lesson), output, landscape, onProgress)
                }
            }
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
        file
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

    /** Sends a file from the notes under a name that says what it is. */
    suspend fun sendCopy(from: Context, file: File, name: String, mime: String): Boolean {
        val copy = withContext(Dispatchers.IO) {
            folder.deleteRecursively()
            folder.mkdirs()
            file.copyTo(File(folder, "${fileName(name)}.${file.extension}"), overwrite = true)
        }
        return send(from, copy, mime)
    }

    /** Writes everything into one file at the place the user picked. */
    suspend fun backUp(to: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val library = notes.ready()
            val output = context.contentResolver.openOutputStream(to, "wt") ?: throw IOException("Cannot write to $to")
            notebookFile.write(library.lessons.map { it.id }, output, library.notebooks.mapTo(HashSet()) { it.id })
            true
        } catch (failure: IOException) {
            Log.e("Sidebook", "Could not save the backup", failure)
            false
        }
    }

    /** Copies a file to the place the user picked. */
    suspend fun save(file: File, to: Uri) = withContext(Dispatchers.IO) {
        val output = context.contentResolver.openOutputStream(to, "wt") ?: throw IOException("Cannot write to $to")
        output.use { file.inputStream().use { input -> input.copyTo(it) } }
        Unit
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
        /** A name that every file system and messenger accepts. */
        fun fileName(name: String): String =
            name.map { if (it.isISOControl() || it in "\\/:*?\"<>|") ' ' else it }.joinToString("")
                .replace(Regex("\\s+"), " ").trim(' ', '.').shortened(80).trim().ifEmpty { "Notes" }
    }
}
