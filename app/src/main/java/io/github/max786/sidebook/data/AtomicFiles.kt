package io.github.max786.sidebook.data

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Replaces the file in one step: after a crash or a flat battery the file holds either the old
 * content or the new content, never half of it.
 */
fun File.writeAtomically(write: (OutputStream) -> Unit) {
    val folder = parentFile ?: throw IOException("No folder for $this")
    if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Cannot create $folder")
    val temporary = File(folder, "$name.tmp")
    try {
        FileOutputStream(temporary).use { file ->
            val buffered = BufferedOutputStream(file)
            write(buffered)
            buffered.flush()
            file.fd.sync()
        }
        Files.move(temporary.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (failure: Throwable) {
        temporary.delete()
        throw failure
    }
}

fun File.writeTextAtomically(text: String) = writeAtomically { it.write(text.toByteArray()) }
